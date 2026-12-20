package mcmap.terrain;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** Per-world job queue. All world access happens on the server thread, at most one tile per tick. */
final class ArenaMaps {
    enum Action { EXPORT, VALIDATE, LOAD, RESTORE, RESET, SCAN }
    static final class Draft {
        BlockPos first;
        BlockPos second;
        final List<BlockPos> spawns = new ArrayList<>();
        final List<BlockPos> markers = new ArrayList<>();
    }

    final Map<UUID, Draft> drafts = new HashMap<>();
    private final ArenaTerrain arena;
    private MapRegistry registry;
    private MapDefinition active;
    private final HashSet<BlockPos> markers = new HashSet<>();
    private MapDefinition target;
    private Action action;
    private int[] indices;
    private boolean placing;
    private int cursor;
    private final List<String> hashes = new ArrayList<>();
    private final Map<ChunkPos, ArenaChunkTicket> tickets = new HashMap<>();
    // Keep a bounded prefix of preflight results, never across two jobs.
    private final Map<Integer, MapRegistry.CheckedTile> decoded = new HashMap<>();
    private long decodedBytes;
    private long writes;
    private long compared;
    private Path staging;
    private String failure = "";
    private boolean writing;
    private boolean resumeScan;
    private boolean startedPlacement;
    private String last = "";

    ArenaMaps(ArenaTerrain arena) { this.arena = arena; }

    MapRegistry registry(ServerLevel level) throws IOException {
        if (registry == null) {
            registry = new MapRegistry(level);
            try {
                registry.reload(level);
            } catch (Exception invalid) {
                TerrainMod.LOGGER.warn("Invalid map registry, keeping A-F enabled. Fix maps and use /mcmap map reload", invalid);
                last = "注册失败 " + invalid.getMessage();
            }
        }
        return registry;
    }

    MapDefinition active() { return active; }
    boolean hasMarker(BlockPos point) { return markers.contains(point); }
    private void bind(MapDefinition map) {
        active = map;
        markers.clear();
        if (map != null) map.markers().forEach(point -> markers.add(map.absolute(point)));
    }
    boolean busy() { return action != null; }
    boolean paused() { return !failure.isEmpty(); }
    boolean writing() { return writing; }
    boolean scanning() { return action == Action.SCAN; }
    boolean restoring() { return action == Action.RESTORE || action == Action.RESET; }
    boolean locks(BlockPos pos) {
        return target != null && startedPlacement && !scanning() && target.index(pos) >= 0;
    }

    static void score(ServerLevel level, String key, int value) {
        var board = level.getScoreboard();
        var lobby = board.getObjective("mcb_lobby");
        if (lobby == null) throw new IllegalStateException("缺少大厅数据包 mcb_lobby");
        board.getOrCreatePlayerScore(key, lobby).setScore(value);
    }

    void start(ServerLevel level, Action next, MapDefinition map) throws IOException {
        if (busy() || arena.isOpen() || MatchManager.get(level).isActive()) {
            throw new IllegalStateException("请先等待当前任务完成或重置已加载地图");
        }
        map.checkWorld(level);
        if (next == Action.LOAD) {
            if (!map.enabled()) throw new IllegalArgumentException("地图未启用");
            var functions = level.getServer().getFunctions();
            if (functions.get(AutoLootScan.PLACE_POINT).isEmpty() || functions.get(AutoLootScan.SPAWN_LOOT).isEmpty()) {
                throw new IllegalStateException("缺少大厅或物资数据包");
            }
            score(level, "#prepared", 0);
            score(level, "#selected", map.number());
            score(level, "#loading", 3);
        }
        if (next == Action.EXPORT) staging = registry(level).staging(map);
        schedule(next, map, IntStream.range(0, map.tileCount()).toArray());
    }

    void beforeReset(Collection<BlockPos> changes) {
        if (active == null || busy()) return;
        int[] dirty = changes.stream().mapToInt(active::index).filter(i -> i >= 0).distinct().sorted().toArray();
        if (dirty.length > 0) schedule(Action.RESTORE, active, dirty);
        bind(null);
    }

    private void schedule(Action next, MapDefinition map, int[] tiles) {
        startedPlacement = false;
        action = next;
        target = map;
        indices = tiles;
        restart();
    }

    void restart() {
        release();
        failure = "";
        placing = false;
        cursor = 0;
        hashes.clear();
        decoded.clear();
        decodedBytes = 0;
        writes = compared = 0;
        arena.setDirty();
    }

    String progress() {
        if (!busy() || paused()) return "";
        if (scanning() && arena.lootPhase()!=3) return "扫描物资";
        return (scanning() ? "布点 " : placing ? "放置 " : "校验 ") + cursor + "/"
            + (scanning() ? target.markers().size() : indices.length);
    }

    String status() {
        if (!busy()) return active == null ? "IDLE " + last : "READY " + active.id();
        return (paused() ? "PAUSED " : "") + action + " " + target.id()
            + (placing ? " 放置 " : action == Action.EXPORT ? " 导出 " : scanning() ? " 布点 " : " 校验 ")
            + cursor + "/" + (scanning() ? target.markers().size() : indices.length) + (paused() ? " " + failure : "");
    }

    void tick(ServerLevel level) {
        if (!busy() || paused() || arena.nativeRestoring()) return;
        try {
            if (scanning()) {
                if (resumeScan) {
                    resumeScan = false;
                    if (arena.lootPhase() != 3) {
                        cursor = 0;
                        beginScan(level);
                    }
                }
                long until = System.nanoTime() + 3_000_000L;
                for (int i = 0; i < 16 && scanning(); i++) {
                    int before = cursor;
                    scan(level);
                    if (paused() || cursor == before || System.nanoTime() >= until) break;
                }
                return;
            }
            if (cursor == 0) target.checkWorld(level);
            var files = registry(level);
            if (!placing && action != Action.EXPORT) {
                long until = System.nanoTime() + 4000000L;
                do {
                    var tile = target.tile(indices[cursor]);
                    var check = files.read(level, target, tile, null);
                    hashes.add(check.hash());
                    if (action != Action.VALIDATE && decoded.size() < 16
                            && decodedBytes + check.nbtBytes() <= 16L * 1024 * 1024) {
                        decoded.put(cursor, check);
                        decodedBytes += check.nbtBytes();
                    }
                    cursor++;
                } while (cursor < indices.length && System.nanoTime() < until);
                if (cursor == indices.length) {
                    if (action == Action.VALIDATE) complete(level);
                    else {
                        placing = true;
                        startedPlacement = true;
                        cursor = 0;
                        arena.setDirty();
                    }
                }
                return;
            }
            var tile = target.tile(indices[cursor]);
            if (!tilesReady(level)) return;
            try {
                if (action == Action.EXPORT) {
                    MapRegistry.capture(level, staging, tile);
                } else {
                    var checked = files.read(level, target, tile, decoded.remove(cursor));
                    if (!hashes.get(cursor).equals(checked.hash())) throw new IOException("校验后结构有变化 " + tile.file());
                    writing = true;
                    writes += MapRegistry.place(level, tile, checked);
                    compared += (long) tile.size().getX() * tile.size().getY() * tile.size().getZ();
                }
            } finally {
                writing = false;
            }
            if (++cursor < indices.length) return;
            release();
            if (action == Action.EXPORT) files.publish(staging, target);
            if (action == Action.LOAD) {
                var min = target.origin().pos();
                var max = target.end();
                arena.begin(min.getX(), min.getZ(), max.getX(), max.getZ());
                bind(target);
                action = Action.SCAN;
                placing = false;
                cursor = 0;
                arena.setDirty();
                beginScan(level);
                return;
            }
            complete(level);
        } catch (Exception ex) {
            release();
            decoded.clear();
            failure = String.valueOf(ex.getMessage());
            TerrainMod.LOGGER.error("Map job failed: {}", status(), ex);
            if (action == Action.EXPORT || action == Action.VALIDATE || (!startedPlacement && action != Action.RESTORE)) {
                if (action == Action.LOAD && level.getScoreboard().getObjective("mcb_lobby") != null) score(level, "#loading", 0);
                last = action + " " + target.id() + " 失败 " + failure;
                clear();
                announce(level, last);
            } else {
                arena.setDirty();
                announce(level, status() + "，修复后点击加载地图重试");
            }
        }
    }

    private void beginScan(ServerLevel level) {
        for (String key : List.of("#auto", "#scan")) score(level, key, 0);
        var board = level.getScoreboard();
        var objective = board.getObjective("mcb_test");
        if (objective != null) {
            board.getOrCreatePlayerScore("$rolled", objective).setScore(0);
            board.getOrCreatePlayerScore("$spawned", objective).setScore(0);
        }
        if (!arena.startLootScan(level)) throw new IllegalStateException("物资扫描未能启动");
    }

    private void scan(ServerLevel level) throws IOException {
        if (arena.lootPhase() == 2) return;
        if (arena.lootPhase() != 3) throw new IllegalStateException("物资扫描中断");
        if (cursor < target.markers().size()) {
            var point = target.absolute(target.markers().get(cursor));
            var chunk = new ChunkPos(point);
            if (ticket(level, chunk).poll() == null) return;
            if (!AutoLootScan.entitiesReady(level, chunk)) {
                if (ticket(level, chunk).expired()) throw new IOException("点位区块实体加载超时 " + chunk);
                return;
            }
            var functions = level.getServer().getFunctions();
            arena.placeLootPoint(functions, functions.get(AutoLootScan.SPAWN_LOOT).orElseThrow(),
                functions.getGameLoopSender().withLevel(level).withPosition(Vec3.atBottomCenterOf(point)));
            release();
            cursor++;
            arena.setDirty();
            return;
        }
        score(level, "#scan", 3);
        score(level, "#selected", target.number());
        score(level, "#prepared", target.number());
        score(level, "#loading", 0);
        complete(level);
    }

    void retry(ServerLevel level) {
        if (!paused()) throw new IllegalStateException("没有已暂停的结构任务");
        if (scanning()) {
            beginScan(level);
        }
        restart();
    }

    private ArenaChunkTicket ticket(ServerLevel level, ChunkPos pos) {
        return tickets.computeIfAbsent(pos, key -> new ArenaChunkTicket(level, key));
    }

    // Prefetch adjacent tiles while preserving the deterministic single-tile write order.
    private boolean tilesReady(ServerLevel level) {
        var needed = new HashSet<ChunkPos>();
        boolean ready = true;
        for (int i = cursor; i < Math.min(cursor + 4, indices.length); i++) {
            var tile = target.tile(indices[i]);
            var min = tile.start();
            var max = min.offset(tile.size()).offset(-1, -1, -1);
            for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
                for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                    var pos = new ChunkPos(x, z);
                    needed.add(pos);
                    var load = ticket(level, pos);
                    load.refresh();
                    if (i == cursor && load.poll() == null) ready = false;
                }
            }
        }
        tickets.entrySet().removeIf(entry -> {
            if (needed.contains(entry.getKey())) return false;
            entry.getValue().release();
            return true;
        });
        return ready;
    }

    void release() {
        tickets.values().forEach(ArenaChunkTicket::release);
        tickets.clear();
    }

    private void complete(ServerLevel level) {
        last = (scanning() ? "READY" : action.name()) + " " + target.id() + " 完成，结构数 " + indices.length
            + (compared == 0 ? "" : "，模板写入 " + writes + "/" + compared);
        String notice = target.name() + (scanning() ? " 已就绪" : restoring() ? " 已恢复" : " 已完成");
        clear();
        announce(level, notice);
    }

    private static void announce(ServerLevel level, String message) {
        TerrainMod.LOGGER.info("BattleMC {}", message);
        level.getServer().getPlayerList().broadcastSystemMessage(Component.literal("[BattleMC] " + message), false);
    }

    private void clear() {
        release();
        target = null;
        action = null;
        staging = null;
        indices = null;
        hashes.clear();
        decoded.clear();
        decodedBytes = 0;
        placing = false;
        failure = "";
        arena.setDirty();
    }

    // Revalidate and replay from tile zero after a restart. Block-only placement is idempotent.
    void save(CompoundTag root) {
        if (active != null) root.putByteArray("ActiveMap", MapDefinition.JSON.toJson(active).getBytes(StandardCharsets.UTF_8));
        if (!busy() || action == Action.EXPORT || action == Action.VALIDATE) return;
        root.putString("MapAction", action.name());
        root.putByteArray("MapTarget", MapDefinition.JSON.toJson(target).getBytes(StandardCharsets.UTF_8));
        root.putIntArray("MapTiles", indices);
        root.putString("MapFailure", failure);
        root.putBoolean("MapStarted", startedPlacement);
        root.putInt("MapCursor", cursor);
    }

    void load(CompoundTag root) {
        if (root.contains("ActiveMap")) bind(MapDefinition.JSON.fromJson(new String(root.getByteArray("ActiveMap"), StandardCharsets.UTF_8), MapDefinition.class));
        if (!root.contains("MapAction")) return;
        action = Action.valueOf(root.getString("MapAction"));
        target = MapDefinition.JSON.fromJson(new String(root.getByteArray("MapTarget"), StandardCharsets.UTF_8), MapDefinition.class);
        indices = root.getIntArray("MapTiles");
        failure = root.getString("MapFailure");
        startedPlacement = root.getBoolean("MapStarted");
        resumeScan = scanning();
        if (scanning()) cursor = root.getInt("MapCursor");
    }
}
