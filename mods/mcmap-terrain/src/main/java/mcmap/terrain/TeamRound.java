package mcmap.terrain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;

/** Ground-based modes share admission, spawn checks, loadout, HUD and reconnect rules. */
abstract class TeamRound implements MatchMode {
    final GameSession game;
    final CoreConfig.Timers timers;
    final List<String> sides = new ArrayList<>();
    final Map<String, BlockPos> bases = new LinkedHashMap<>();
    private final List<ItemStack> kit = new ArrayList<>();
    private final ArenaScoreboard sidebar;
    private final ServerBossEvent bar = new ServerBossEvent(Component.empty(), BossEvent.BossBarColor.BLUE,
        BossEvent.BossBarOverlay.PROGRESS);

    TeamRound(GameSession game) {
        this.game = game;
        sidebar = new ArenaScoreboard(game);
        timers = game.config.timers();
    }

    @Override public boolean allowFriendlyFire() { return false; }
    @Override public String testTeam(ServerPlayer player) { return game.config.teams().get(0); }
    @Override public boolean limitsWeapons(ServerPlayer player) {
        var p = game.participants.get(player.getUUID());
        return p != null && p.entered && !p.eliminated;
    }

    @Override public String prepare(ServerLevel level, List<ServerPlayer> roster) {
        for (var name : game.config.teams()) {
            if (game.participants.values().stream().anyMatch(p -> name.equals(p.team))) sides.add(name);
        }
        if (game.testing && sides.size() == 1) sides.add(game.config.teams().get(1));
        if (!game.testing && sides.size() < minimum()) return "请至少组织 " + minimum() + " 支队伍";
        if (sides.size() > maximum()) return "爆破模式需要恰好两支队伍";
        var arena = ArenaTerrain.get(level);
        var map = arena.maps.active();
        var bounds = arena.bounds();
        var body = roster.get(0).getDimensions(Pose.STANDING);
        for (int i = 0; i < sides.size(); i++) {
            if (game.testing && i > 0) break;
            var district = District.get(game.mapId);
            var point = district != null ? district.point(level,i) : map != null && map.spawns().size() >= sides.size()
                ? map.absolute(map.spawns().get(i * map.spawns().size() / sides.size()))
                : surface(level, bounds, (i == 0 || i == 3) ? .15 : .85, (i == 0 || i == 2) ? .15 : .85);
            var safe = floor(level, point, body);
            if (safe == null || bases.containsValue(safe)) return "没有独立、安全的出生点，请检查地图 spawns";
            bases.put(sides.get(i), safe);
        }
        kit.addAll(arena.loot(level).starter(level.getRandom()));
        return null;
    }

    BlockPos spawn(ServerLevel level, ServerPlayer player, Participant p) {
        return floor(level, bases.get(p.team), player.getDimensions(Pose.STANDING));
    }

    void equip(ServerLevel level, ServerPlayer player) {
        for (var item : kit) player.getInventory().add(item.copy());
        if (!kit.isEmpty() && ArenaWeapons.isGun(kit.get(0)))
            player.sendSystemMessage(Component.literal("§e初始武器已发放 · 先按 R 装填弹药，再开火"));
    }

    void onKill(ServerPlayer killer) {}

    int minimum() { return game.config.minimumTeams(); }
    int maximum() { return game.config.teams().size(); }
    boolean respawns() { return game.testing; }

    static BlockPos surface(ServerLevel level, ArenaTerrain.Bounds bounds, double x, double z) {
        int bx = bounds.minX() + (int)((bounds.maxX() - bounds.minX()) * x);
        int bz = bounds.minZ() + (int)((bounds.maxZ() - bounds.minZ()) * z);
        level.getChunk(bx >> 4, bz >> 4);
        return new BlockPos(bx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), bz);
    }

    static BlockPos floor(ServerLevel level, BlockPos point, EntityDimensions body) {
        var arena = ArenaTerrain.get(level);
        var feet = ArenaPositions.findLobbyFloor(level, point, body);
        if (feet == null) return null;
        var pos = BlockPos.containing(feet);
        var map = arena.maps.active();
        return arena.contains(pos) && (map == null || map.index(pos) >= 0) ? pos : null;
    }

    @Override public void tick(ServerLevel level) {
        var scores = game.ticks % 10 == 0 ? game.killScores() : null;
        var players = level.getServer().getPlayerList();
        for (var row : game.participants.entrySet()) {
            var id = row.getKey();
            var p = row.getValue();
            var player = players.getPlayer(id);
            if (!PlayerManager.hasPlayConnection(player)) {
                if (p.hudPlayer != null) bar.removePlayer(p.hudPlayer);
                p.hudPlayer = null;
                p.borderSentTo = null;
                if (!game.testing && game.ticks >= 0 && ++p.offlineTicks == game.config.disconnectGraceTicks()) {
                    p.eliminated = true;
                    p.respawnAt = -1;
                    game.changed();
                }
                continue;
            }
            player = PlayerManager.respawnIfNeeded(player);
            if (!player.isAlive()) continue;
            p.offlineTicks = 0;
            if (p.hudPlayer != player) {
                if (p.hudPlayer != null) bar.removePlayer(p.hudPlayer);
                p.hudPlayer = player;
                bar.addPlayer(player);
                sidebar.show(player, game.killScores());
            } else if (scores != null) sidebar.show(player, scores);
            if (game.ticks < 0) continue;
            if (p.respawnAt >= 0 && game.ticks >= p.respawnAt) {
                p.respawnAt = -1;
                p.eliminated = false;
                p.entered = false;
                game.changed();
            }
            if (p.eliminated) {
                if (!player.isSpectator()) player.setGameMode(GameType.SPECTATOR);
                if (p.respawnAt >= 0 && game.ticks % 10 == 0) {
                    player.displayClientMessage(Component.literal("重返战区 " + seconds(p.respawnAt - game.ticks) + " 秒"), true);
                }
                continue;
            }
            var bounds = ArenaTerrain.get(level).bounds();
            boolean outside = p.entered && player.serverLevel() == level && !bounds.contains(player.blockPosition());
            if (outside) {
                player.displayClientMessage(Component.literal("§e已到达战区边界"), true);
                confine(level, player, bounds);
            }
            if (!p.entered || player.serverLevel() != level || !bounds.contains(player.blockPosition())) {
                var destination = spawn(level, player, p);
                if (destination == null) {
                    p.eliminated = true;
                    player.setGameMode(GameType.SPECTATOR);
                    player.sendSystemMessage(Component.literal("出生点被阻挡，已转为旁观"));
                    game.changed();
                    continue;
                }
                player.stopRiding();
                player.setCamera(player);
                player.setGameMode(GameType.ADVENTURE);
                p.borderSentTo = null;
                float yaw = (float)Math.toDegrees(Math.atan2(destination.getX()+.5-bounds.centerX(),
                    bounds.centerZ()-destination.getZ()-.5));
                player.teleportTo(level, destination.getX() + .5, destination.getY(), destination.getZ() + .5, yaw, 0);
                player.setDeltaMovement(Vec3.ZERO);
                player.fallDistance = 0;
                if (!p.entered) {
                    PlayerManager.clearInventory(player);
                    ArenaHealth.enter(player);
                    player.setHealth(player.getMaxHealth());
                    player.getInventory().selected = 0;
                    equip(level, player);
                    player.inventoryMenu.broadcastChanges();
                    p.entered = true;
                    game.changed();
                }
            }
            if (p.borderSentTo != player) {
                ArenaNetwork.sendArena(player, bounds);
                p.borderSentTo = player;
            }
            if (game.ticks % 10 == 0) {
                ArenaHealth.restoreHunger(player);
                ArenaWeapons.enforce(player);
            }
        }
        if (game.ticks >= 0) update(level);
        if (game.ticks % 10 == 0) {
            int left = game.ticks < 0 ? -game.ticks : remaining();
            int total = game.ticks < 0 ? game.config.countdownTicks() : duration();
            String text = (game.testing ? "练习 · " : "") + title() + "  " + GameSession.formattedTime(seconds(left));
            bar.setName(Component.literal(text));
            bar.setProgress(Math.max(0, Math.min(1, left / (float) total)));
        }
    }

    // Walks and knockback just past an edge slide back inside, keeping height, view and kit.
    // A blocked edge or a distant teleport falls through to the checked team spawn above.
    private static void confine(ServerLevel level, ServerPlayer player, ArenaTerrain.Bounds bounds) {
        Vec3 from = player.position();
        double x = net.minecraft.util.Mth.clamp(from.x, bounds.minX() + .5, bounds.maxX() + .5);
        double z = net.minecraft.util.Mth.clamp(from.z, bounds.minZ() + .5, bounds.maxZ() + .5);
        if (Math.abs(x - from.x) > 4 || Math.abs(z - from.z) > 4
                || !level.noCollision(player, player.getBoundingBox().move(x - from.x, 0, z - from.z))) return;
        player.stopRiding();
        Vec3 velocity = player.getDeltaMovement();
        player.teleportTo(level, x, from.y, z, player.getYRot(), player.getXRot());
        player.setDeltaMovement(x == from.x ? velocity.x : 0, velocity.y, z == from.z ? velocity.z : 0);
        player.hurtMarked = true;
    }

    private static int seconds(int ticks) { return Math.max(0, (ticks + 19) / 20); }
    abstract String title();
    abstract int duration();
    int remaining() { return duration() - game.ticks; }
    void update(ServerLevel level) {}

    @Override public void onDamage(LivingDamageEvent event, ServerPlayer target) {
        var p = game.participants.get(target.getUUID());
        if (p == null) return;
        if (game.ticks < 0 || !p.entered || p.eliminated) event.setCanceled(true);
        if (event.getSource().getEntity() instanceof ServerPlayer attacker && attacker != target) {
            var other = game.participants.get(attacker.getUUID());
            if (other == null || !other.entered || other.eliminated || game.allies(other, p)) event.setCanceled(true);
        }
    }

    @Override public void onDeath(ServerPlayer player, DamageSource source) {
        var p = game.participants.get(player.getUUID());
        if (game.ticks < 0 || p == null || p.eliminated || !p.entered) return;
        if (source.getEntity() instanceof ServerPlayer killer) {
            var attacker = game.participants.get(killer.getUUID());
            if (attacker != null && attacker.entered && !attacker.eliminated
                    && game.recordKill(killer.getUUID(), p, killer.distanceTo(player))) onKill(killer);
        }
        p.eliminated = true;
        if (respawns()) p.respawnAt = game.ticks + timers.respawnSeconds() * 20;
        game.changed();
    }

    boolean inPlay(String team) {
        for (var p : game.participants.values()) {
            if (team.equals(p.team) && (!p.eliminated || p.respawnAt >= 0)) return true;
        }
        return false;
    }

    Result victory(String team) {
        return new Result(team.isEmpty() ? ArenaMessages.text("round_draw")
            : ArenaMessages.text("round_winner", TeamManager.name(team)), team);
    }

    @Override public void close() {
        bar.removeAllPlayers();
        for (var p : game.participants.values()) {
            if (PlayerManager.hasPlayConnection(p.borderSentTo)) ArenaNetwork.sendZone(p.borderSentTo, null);
            p.borderSentTo = null;
            if (PlayerManager.hasPlayConnection(p.hudPlayer)) sidebar.hide(p.hudPlayer);
        }
        sidebar.clear();
    }

    @Override public void save(CompoundTag root) {
        var locations = new CompoundTag();
        bases.forEach((team, pos) -> locations.putLong(team, pos.asLong()));
        root.put("Bases", locations);
        root.putString("Sides", String.join(",", sides));
        var items = new ListTag();
        for (var item : kit) items.add(item.save(new CompoundTag()));
        root.put("Starter", items);
    }

    @Override public void load(CompoundTag root) {
        sides.addAll(List.of(root.getString("Sides").split(",")));
        var locations = root.getCompound("Bases");
        for (String team : locations.getAllKeys()) bases.put(team, BlockPos.of(locations.getLong(team)));
        for (var tag : root.getList("Starter", Tag.TAG_COMPOUND)) kit.add(ItemStack.of((CompoundTag) tag));
    }
}
