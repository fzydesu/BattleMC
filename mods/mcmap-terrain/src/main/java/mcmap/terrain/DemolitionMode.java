package mcmap.terrain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;

/** One attack/defence round. Sites are virtual and never damage the map. */
final class DemolitionMode extends TeamRound {
    final List<BlockPos> sites = new ArrayList<>();
    int active = -1;
    private int deadline;
    private boolean cancelled;
    private UUID actor;
    private int progress;
    private int channelSite = -1;
    private int lastTest = -1;

    DemolitionMode(GameSession game) { super(game); }

    @Override int minimum() { return 2; }
    @Override int maximum() { return 2; }
    @Override public String prepare(ServerLevel level, List<ServerPlayer> roster) {
        var error = super.prepare(level, roster);
        if (error != null) return error;
        var arena = ArenaTerrain.get(level);
        var map = arena.maps.active();
        var district = District.get(game.mapId);
        var points = district != null ? List.of(district.point(level,4),district.point(level,5))
            : map != null && !map.sites().isEmpty()
            ? map.sites().stream().map(map::absolute).toList()
            : List.of(surface(level, arena.bounds(), .27, .73), surface(level, arena.bounds(), .73, .27));
        for (var point : points) {
            var site = floor(level, point, roster.get(0).getDimensions(Pose.STANDING));
            if (site == null || sites.stream().anyMatch(p -> p.distSqr(site) <= 36)) {
                return "请设置一个或两个可以站立且间隔大于 6 格的目标点 sites";
            }
            sites.add(site);
        }
        return null;
    }

    @Override int duration() {
        return (active < 0 ? timers.demolitionSeconds() : timers.objectiveSeconds()) * 20;
    }
    @Override int remaining() { return (active < 0 ? duration() : deadline) - game.ticks; }
    private static String label(int index) { return index == 0 ? "A" : "B"; }
    @Override String title() {
        return "爆破  " + TeamManager.name(sides.get(0)) + "攻 · " + TeamManager.name(sides.get(1))
            + "守  " + (active < 0 ? "争夺目标" : label(active) + " 已激活");
    }

    @Override void update(ServerLevel level) {
        if (remaining() <= 0 || cancelled) {
            if (game.testing) {
                if (lastTest < 0) {
                    lastTest = game.ticks;
                    tell(level, cancelled ? "解除成功" : active >= 0 ? "目标达成" : "本轮超时");
                }
                if (game.ticks - lastTest >= 60) {
                    active = lastTest = -1;
                    cancelled = false;
                    deadline = 0;
                    progress = 0;
                    actor = null;
                    game.ticks = 0;
                    for (var p : game.participants.values()) {
                        p.eliminated = false;
                        p.respawnAt = -1;
                        p.entered = false;
                    }
                    game.changed();
                }
            }
            return;
        }
        if (game.ticks % 10 == 0) {
            for (int i = 0; i < sites.size(); i++) {
                if (active >= 0 && active != i) continue;
                var site = sites.get(i);
                level.sendParticles(active < 0 ? ParticleTypes.END_ROD : ParticleTypes.FLAME,
                    site.getX() + .5, site.getY() + .35, site.getZ() + .5, 6, .6, .16, .6, .01);
            }
        }
        ServerPlayer selected = null;
        int index = -1;
        String side = sides.get(active < 0 ? 0 : 1);
        for (var entry : game.participants.entrySet()) {
            var p = entry.getValue();
            var player = p.hudPlayer;
            if (p.eliminated || !p.entered || player == null || !player.isAlive() || player.isSpectator()
                    || player.serverLevel() != level) continue;
            boolean allowed = game.testing || p.team.equals(side);
            int near = active < 0 ? 0 : active;
            if (active < 0 && sites.size() == 2 && distance(player, 1) < distance(player, 0)) near = 1;
            double dist = distance(player, near);
            if (allowed && dist <= 9 && player.isShiftKeyDown()
                    && (selected == null || entry.getKey().equals(actor))) {
                selected = player;
                index = near;
            } else if (game.ticks % 10 == 0) {
                var pos = sites.get(near);
                String instruction = allowed ? (active < 0 ? "潜行激活" : "潜行解除") : "保护目标";
                player.displayClientMessage(Component.literal(instruction + " · " + label(near) + "  "
                    + bearing(player,pos) + "  " + (int)Math.ceil(Math.sqrt(dist)) + " 格"), true);
            }
        }
        if (selected == null) {
            progress = 0;
            actor = null;
            return;
        }
        if (!selected.getUUID().equals(actor) || channelSite != index) progress = 0;
        actor = selected.getUUID();
        channelSite = index;
        int need = (active < 0 ? timers.activateSeconds() : timers.cancelSeconds()) * 20;
        if (++progress % 4 == 1) selected.displayClientMessage(Component.literal(
            label(index) + (active < 0 ? " 激活 " : " 解除 ") + progress * 100 / need + "%"), true);
        if (progress < need) return;
        progress = 0;
        actor = null;
        if (active < 0) {
            active = index;
            deadline = game.ticks + duration();
            tell(level, label(active) + " 已激活，" + (game.testing ? "继续潜行可解除" : "防守方可在目标点潜行解除"));
        } else {
            cancelled = true;
        }
        game.changed();
    }

    private static String bearing(ServerPlayer p, BlockPos target) {
        double dx = target.getX()+.5-p.getX(), dz = target.getZ()+.5-p.getZ();
        if (dx*dx+dz*dz <= 9) return "目标区域";
        double angle = Math.atan2(-dx,dz) - Math.toRadians(p.getYRot());
        return List.of("↑","↗","→","↘","↓","↙","←","↖").get(Math.floorMod((int)Math.round(angle*4/Math.PI),8));
    }

    private double distance(ServerPlayer player, int i) {
        return player.position().distanceToSqr(Vec3.atBottomCenterOf(sites.get(i)));
    }

    private void tell(ServerLevel level, String message) {
        for (var p : game.participants.values()) {
            if (p.hudPlayer != null) p.hudPlayer.sendSystemMessage(Component.literal(message));
        }
    }

    @Override public Result result() {
        var attack = sides.get(0);
        var defence = sides.get(1);
        if (cancelled) return victory(defence);
        if (active >= 0) return remaining() <= 0 || !inPlay(defence) ? victory(attack) : null;
        if (!inPlay(attack) && !inPlay(defence)) return victory("");
        if (remaining() <= 0 || !inPlay(attack)) return victory(defence);
        return !inPlay(defence) ? victory(attack) : null;
    }

    @Override public void save(CompoundTag root) {
        super.save(root);
        root.putLongArray("Sites", sites.stream().mapToLong(BlockPos::asLong).toArray());
        root.putInt("ActiveSite", active);
        root.putInt("SiteEnd", deadline);
        root.putBoolean("Disarmed", cancelled);
    }

    @Override public void load(CompoundTag root) {
        super.load(root);
        for (long pos : root.getLongArray("Sites")) sites.add(BlockPos.of(pos));
        active = root.getInt("ActiveSite");
        deadline = root.getInt("SiteEnd");
        cancelled = root.getBoolean("Disarmed");
        // A continuous hold cannot span a disconnect or restart.
    }
}
