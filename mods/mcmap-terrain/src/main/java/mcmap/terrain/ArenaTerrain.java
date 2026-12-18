package mcmap.terrain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandFunction;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.ServerFunctionManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

final class ArenaTerrain extends SavedData {
    final ArenaMaps maps = new ArenaMaps(this);
    private static final String AUTO_LOOT_TAG = "mcb_auto";
    private static final int RESTORE_LIMIT_PER_TICK = 1024;
    private static final int RESTORE_CHUNKS_IN_FLIGHT = 16;
    private static final long RESTORE_BUDGET_NS = 5_000_000;
    private static final int RESTORE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE
        | Block.UPDATE_SUPPRESS_DROPS;

    private enum Phase { IDLE, ACTIVE, RESTORING, PAUSED }

    private record Snapshot(BlockState state, CompoundTag entityData) {}

    private record RestoreBatch(ChunkPos chunk, ArrayDeque<BlockPos> positions) {}

    record Bounds(int minX, int minZ, int maxX, int maxZ) {
        boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }

        double centerX() {
            return (minX + (double) maxX + 1) / 2;
        }

        double centerZ() {
            return (minZ + (double) maxZ + 1) / 2;
        }
    }

    private final Map<BlockPos, Snapshot> changes = new LinkedHashMap<>();
    private Phase phase = Phase.IDLE;
    private int minX;
    private int minZ;
    private int maxX;
    private int maxZ;
    private ArrayDeque<RestoreBatch> restoreQueue;
    private final Map<ArenaChunkTicket, ArrayDeque<BlockPos>> restoreLoads = new LinkedHashMap<>();
    private boolean applyingSnapshot;
    private String failure = "";
    private UUID lootGeneration;
    private boolean lootReady;
    private double indoorPointRatePercent = 1.0;
    private double outdoorPointRatePercent = 0.30;
    private AutoLootScan lootScan;
    private ArenaLoot roundLoot;

    ArenaLoot loot(ServerLevel level) {
        return roundLoot == null ? ArenaLoot.get(level) : roundLoot;
    }
    private boolean placingLoot;

    static ArenaTerrain get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(tag -> load(level, tag), ArenaTerrain::new,
            "mcmap_terrain");
    }

    boolean isOpen() {
        return phase != Phase.IDLE;
    }

    Bounds bounds() {
        return new Bounds(minX, minZ, maxX, maxZ);
    }

    int lootPhase() {
        if (lootScan != null) {
            return 2;
        }
        if (lootReady) {
            return 3;
        }
        return lootGeneration == null ? 1 : 4;
    }

    double indoorPointRatePercent() {
        return indoorPointRatePercent;
    }

    double outdoorPointRatePercent() {
        return outdoorPointRatePercent;
    }

    void setAutoPointRates(double indoor, double outdoor) {
        indoorPointRatePercent = indoor;
        outdoorPointRatePercent = outdoor;
        setDirty();
    }

    boolean startLootScan(ServerLevel level) {
        var functions = level.getServer().getFunctions();
        if (phase != Phase.ACTIVE || lootScan != null
                || functions.get(AutoLootScan.PLACE_POINT).isEmpty() || functions.get(AutoLootScan.SPAWN_LOOT).isEmpty()) {
            return false;
        }
        clearLoot(level);
        roundLoot = ArenaLoot.get(level).withProfile(maps.active() == null ? null : maps.active().loot());
        lootGeneration = UUID.randomUUID();
        var settings = get(level.getServer().overworld());
        var map = maps.active();
        double indoor = map != null && map.indoorPercent() != null ? map.indoorPercent() : settings.indoorPointRatePercent;
        double outdoor = map != null && map.outdoorPercent() != null ? map.outdoorPercent() : settings.outdoorPointRatePercent;
        lootReady = indoor == 0 && outdoor == 0;
        if (!lootReady) {
            lootScan = new AutoLootScan(bounds(), indoor / 100, outdoor / 100);
        }
        setDirty();
        return true;
    }

    void clearLoot(ServerLevel level) {
        if (lootGeneration == null) {
            return;
        }
        if (lootScan != null) {
            lootScan.close();
            lootScan = null;
        }
        lootGeneration = null;
        roundLoot = null;
        lootReady = false;
        var expired = new ArrayList<Entity>();
        for (Entity entity : level.getAllEntities()) {
            if (entity.getTags().contains(AUTO_LOOT_TAG)) {
                expired.add(entity);
            }
        }
        expired.forEach(Entity::discard);
        setDirty();
    }

    boolean prepareLootEntity(Entity entity) {
        var tags = entity.getTags();
        if (placingLoot && (tags.contains("mcb_auto_point") || tags.contains("mcb_loot")
                || tags.contains("mcb_pickup"))) {
            entity.addTag(AUTO_LOOT_TAG);
            entity.addTag(lootGeneration.toString());
        }
        return !tags.contains(AUTO_LOOT_TAG)
            || (lootGeneration != null && tags.contains(lootGeneration.toString()));
    }

    void addRoundDisplay(ServerLevel level, Entity entity) {
        if (lootGeneration != null) {
            entity.addTag(AUTO_LOOT_TAG);
            entity.addTag(lootGeneration.toString());
            level.addFreshEntity(entity);
        }
    }

    int phaseCode() {
        if (maps.paused() || phase == Phase.PAUSED) return 4;
        if (maps.busy()) return 3;
        return switch (phase) {
            case IDLE -> 1;
            case ACTIVE -> 2;
            case RESTORING -> 3;
            case PAUSED -> 4;
        };
    }

    boolean contains(BlockPos pos) {
        return isOpen() && pos.getX() >= minX && pos.getX() <= maxX
            && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    boolean isApplyingSnapshot() {
        return applyingSnapshot || maps.writing();
    }

    boolean isRestoring() {
        return nativeRestoring() || maps.busy();
    }

    boolean nativeRestoring() {
        return phase == Phase.RESTORING || phase == Phase.PAUSED;
    }

    void begin(int x1, int z1, int x2, int z2) {
        minX = Math.min(x1, x2);
        minZ = Math.min(z1, z2);
        maxX = Math.max(x1, x2);
        maxZ = Math.max(z1, z2);
        phase = Phase.ACTIVE;
        setDirty();
    }

    void capture(ServerLevel level, BlockPos pos, BlockState previous) {
        if (phase != Phase.ACTIVE || changes.containsKey(pos)) {
            return;
        }
        BlockEntity entity = level.getBlockEntity(pos);
        changes.put(pos.immutable(), new Snapshot(previous,
            entity == null ? null : entity.saveWithFullMetadata()));
        setDirty();
    }

    int requestReset() {
        int pending = changes.size();
        if (phase == Phase.RESTORING) {
            return pending;
        }
        maps.beforeReset(changes.keySet());
        phase = pending == 0 ? Phase.IDLE : Phase.RESTORING;
        restoreQueue = null;
        failure = "";
        setDirty();
        return pending;
    }

    void tick(ServerLevel level) {
        maps.tick(level);
        if (lootScan != null) {
            tickLoot(level);
        }
        if (phase != Phase.RESTORING) {
            return;
        }
        long deadline = System.nanoTime() + RESTORE_BUDGET_NS;
        if (restoreQueue == null) {
            var byChunk = new LinkedHashMap<ChunkPos, ArrayDeque<BlockPos>>();
            for (BlockPos pos : changes.keySet()) {
                byChunk.computeIfAbsent(new ChunkPos(pos), chunk -> new ArrayDeque<>()).addLast(pos);
            }
            restoreQueue = new ArrayDeque<>(byChunk.size());
            byChunk.forEach((chunk, positions) -> restoreQueue.addLast(new RestoreBatch(chunk, positions)));
        }

        int restored = 0;
        applyingSnapshot = true;
        try {
            while (restoreLoads.size() < RESTORE_CHUNKS_IN_FLIGHT && !restoreQueue.isEmpty()) {
                RestoreBatch batch = restoreQueue.removeFirst();
                restoreLoads.put(new ArenaChunkTicket(level, batch.chunk()), batch.positions());
            }
            for (var iterator = restoreLoads.entrySet().iterator(); iterator.hasNext();) {
                if (restored >= RESTORE_LIMIT_PER_TICK || (restored > 0 && System.nanoTime() >= deadline)) {
                    break;
                }
                var entry = iterator.next();
                if (entry.getKey().poll() == null) {
                    continue;
                }
                var positions = entry.getValue();
                do {
                    BlockPos pos = positions.getFirst();
                    restore(level, pos, changes.get(pos));
                    changes.remove(pos);
                    positions.removeFirst();
                    restored++;
                } while (!positions.isEmpty() && restored < RESTORE_LIMIT_PER_TICK && System.nanoTime() < deadline);
                if (positions.isEmpty()) {
                    entry.getKey().release();
                    iterator.remove();
                }
            }
        } catch (RuntimeException exception) {
            clearRestorePlan();
            phase = Phase.PAUSED;
            failure = exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
            TerrainMod.LOGGER.error("Could not reset arena terrain; the snapshot is retained", exception);
            setDirty();
        } finally {
            applyingSnapshot = false;
        }
        if (restored > 0) {
            setDirty();
        }
        if (changes.isEmpty()) {
            finish();
        }
    }

    private void tickLoot(ServerLevel level) {
        try {
            if (lootScan.tick(level, this)) {
                lootScan = null;
                lootReady = true;
                setDirty();
            }
        } catch (RuntimeException exception) {
            lootScan.close();
            lootScan = null;
            TerrainMod.LOGGER.error("Could not finish scanning arena loot points", exception);
        }
    }

    void placeLootPoint(ServerFunctionManager functions, CommandFunction point, CommandSourceStack source) {
        placingLoot = true;
        try {
            functions.execute(point, source);
        } finally {
            placingLoot = false;
        }
    }

    String status() {
        if (maps.busy() && !nativeRestoring() && lootScan == null) return maps.status();
        if (lootScan != null) {
            return ArenaMessages.text("terrain_load_progress", lootScan.progress());
        }
        return switch (phase) {
            case IDLE -> ArenaMessages.text("terrain_idle");
            case ACTIVE -> ArenaMessages.text("terrain_active", minX, maxX, minZ, maxZ, changes.size());
            case RESTORING -> ArenaMessages.text("terrain_restoring", changes.size());
            case PAUSED -> ArenaMessages.text("terrain_paused", changes.size(), failure);
        };
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        maps.save(root);
        root.putString("Phase", phase.name());
        root.putIntArray("Bounds", new int[] {minX, minZ, maxX, maxZ});
        root.putString("Failure", failure);
        root.putBoolean("DoubledPointRates", true);
        root.putDouble("IndoorPointRatePercent", indoorPointRatePercent);
        root.putDouble("OutdoorPointRatePercent", outdoorPointRatePercent);
        if (lootGeneration != null) {
            root.putUUID("LootGeneration", lootGeneration);
            if (roundLoot != null) root.put("RoundLoot", roundLoot.save(new CompoundTag()));
            root.putBoolean("LootReady", lootReady);
        }
        ListTag data = new ListTag();
        for (var entry : changes.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putLong("Pos", entry.getKey().asLong());
            row.put("State", NbtUtils.writeBlockState(entry.getValue().state()));
            if (entry.getValue().entityData() != null) {
                row.put("BlockEntity", entry.getValue().entityData());
            }
            data.add(row);
        }
        root.put("Changes", data);
        return root;
    }

    private static ArenaTerrain load(ServerLevel level, CompoundTag root) {
        ArenaTerrain arena = new ArenaTerrain();
        arena.maps.load(root);
        int[] bounds = root.getIntArray("Bounds");
        if (bounds.length == 4) {
            arena.minX = bounds[0];
            arena.minZ = bounds[1];
            arena.maxX = bounds[2];
            arena.maxZ = bounds[3];
            arena.phase = Phase.valueOf(root.getString("Phase"));
        }
        arena.failure = root.getString("Failure");
        double rateMultiplier = root.getBoolean("DoubledPointRates") ? 1 : 2;
        arena.indoorPointRatePercent = readRate(root, "IndoorPointRatePercent", arena.indoorPointRatePercent, rateMultiplier);
        arena.outdoorPointRatePercent = readRate(root, "OutdoorPointRatePercent", arena.outdoorPointRatePercent, rateMultiplier);
        if (rateMultiplier != 1) {
            arena.setDirty();
        }
        if (root.hasUUID("LootGeneration")) {
            arena.lootGeneration = root.getUUID("LootGeneration");
            if (root.contains("RoundLoot")) arena.roundLoot = ArenaLoot.load(root.getCompound("RoundLoot"));
            arena.lootReady = root.getBoolean("LootReady");
        }
        var lookup = level.registryAccess().lookupOrThrow(Registries.BLOCK);
        ListTag data = root.getList("Changes", Tag.TAG_COMPOUND);
        for (int i = 0; i < data.size(); i++) {
            CompoundTag row = data.getCompound(i);
            BlockState state = NbtUtils.readBlockState(lookup, row.getCompound("State"));
            CompoundTag entityData = row.contains("BlockEntity", Tag.TAG_COMPOUND)
                ? row.getCompound("BlockEntity") : null;
            arena.changes.put(BlockPos.of(row.getLong("Pos")), new Snapshot(state, entityData));
        }
        return arena;
    }

    private static double readRate(CompoundTag root, String key, double fallback, double multiplier) {
        double rate = root.getDouble(key);
        return root.contains(key, Tag.TAG_ANY_NUMERIC) && rate >= 0 && rate <= 100 ? Math.min(100, rate * multiplier) : fallback;
    }

    private static void restore(ServerLevel level, BlockPos pos, Snapshot snapshot) {
        BlockState original = snapshot.state();
        if (level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel
                && barrel.getPersistentData().getBoolean(ArenaAirdrops.CRATE_TAG)) {
            barrel.clearContent();
        }
        if (level.getBlockState(pos) != original && !level.setBlock(pos, original, RESTORE_FLAGS)) {
            throw new IllegalStateException("Could not restore block at " + pos.toShortString());
        }
        if (snapshot.entityData() != null) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity == null) {
                throw new IllegalStateException("Missing restored block entity at " + pos.toShortString());
            }
            entity.load(snapshot.entityData().copy());
            entity.getPersistentData().remove(ArenaChestLoot.FILLED);
            entity.setChanged();
            level.sendBlockUpdated(pos, original, original, Block.UPDATE_CLIENTS);
        }
    }

    private void finish() {
        phase = Phase.IDLE;
        clearRestorePlan();
        setDirty();
        TerrainMod.LOGGER.info("Arena terrain reset complete");
    }

    private void clearRestorePlan() {
        restoreLoads.keySet().forEach(ArenaChunkTicket::release);
        restoreLoads.clear();
        restoreQueue = null;
    }
}
