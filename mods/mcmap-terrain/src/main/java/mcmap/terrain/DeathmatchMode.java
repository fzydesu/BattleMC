package mcmap.terrain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Free-for-all. Lobby colours remain available for the next team mode. */
final class DeathmatchMode extends TeamRound {
    DeathmatchMode(GameSession game) { super(game); }

    @Override public List<ServerPlayer> roster(ServerLevel level, CoreConfig config) {
        return level.players().stream().filter(p -> p.isAlive() && !p.isSpectator()).toList();
    }

    @Override public String teamId(ServerPlayer player) { return ""; }
    @Override public String testTeam(ServerPlayer player) { return ""; }
    @Override public boolean allowFriendlyFire() { return true; }
    @Override boolean respawns() { return true; }
    @Override int duration() { return timers.deathmatchSeconds() * 20; }

    @Override public String prepare(ServerLevel level, List<ServerPlayer> roster) {
        if (roster.size() < (game.testing ? 1 : 2)) return "个人死亡竞赛至少需要两名非旁观玩家";
        var arena = ArenaTerrain.get(level);
        var map = arena.maps.active();
        var district = District.get(game.mapId);
        var points = new ArrayList<BlockPos>();
        if (map != null) {
            map.spawns().forEach(p -> points.add(map.absolute(p)));
            map.markers().stream().limit(64).forEach(p -> points.add(map.absolute(p)));
        } else if (district != null) {
            for (int i=0; i<6; i++) points.add(district.point(level,i));
        }
        var body = roster.get(0).getDimensions(Pose.STANDING);
        int wanted = Math.max(8, roster.size()*2);
        for (int i=0; i<points.size()+64 && bases.size()<wanted; i++) {
            int grid = i-points.size();
            var point = grid<0 ? points.get(i) : surface(level,arena.bounds(),
                ((grid*5%8)+.5)/8, (((grid*5/8)%8)+.5)/8);
            var safe = floor(level,point,body);
            if (safe != null && bases.values().stream().noneMatch(p -> p.distSqr(safe)<16)) {
                String key = "spawn"+bases.size();
                bases.put(key,safe);
                sides.add(key);
            }
        }
        return bases.size()<roster.size() ? "战区可用出生点不足，请减少人数或更换地图" : null;
    }

    @Override BlockPos spawn(ServerLevel level, ServerPlayer player, Participant member) {
        var rivals = level.players().stream().filter(other -> {
            var p=game.participants.get(other.getUUID());
            return other!=player && p!=null && p.entered && !p.eliminated && other.isAlive();
        }).map(ServerPlayer::blockPosition).toList();
        var points = new ArrayList<>(bases.values());
        java.util.Collections.rotate(points,level.getRandom().nextInt(points.size()));
        points.sort(Comparator.<BlockPos>comparingDouble(pos -> rivals.stream()
            .mapToDouble(pos::distSqr).min().orElse(0)).reversed());
        for (var point : points) {
            var safe=floor(level,point,player.getDimensions(Pose.STANDING));
            if (safe!=null && rivals.stream().noneMatch(p -> p.distSqr(safe)<4)) return safe;
        }
        return null;
    }

    @Override void equip(ServerLevel level, ServerPlayer player) {
        var inventory = player.getInventory();
        var held = player.getMainHandItem();
        String previous = ArenaWeapons.isGun(held) ? held.getTag().getString("GunId") : "";
        if (previous.isEmpty()) {
            for (var stack:inventory.items) if (ArenaWeapons.isGun(stack)) {
                previous=stack.getTag().getString("GunId");
                break;
            }
        }
        var kit = ArenaTerrain.get(level).loot(level).deathmatchKit(level.getRandom(),previous);
        player.stopUsingItem();
        player.closeContainer();
        for (int i=0;i<inventory.getContainerSize();i++) {
            var stack=inventory.getItem(i);
            if (ArenaWeapons.isGun(stack) || stack.hasTag() && stack.getTag().contains("AmmoId")
                    || stack.is(Items.WOODEN_SWORD)) inventory.setItem(i, ItemStack.EMPTY);
        }
        var displaced=player.getMainHandItem();
        inventory.setItem(inventory.selected,kit.get(0));
        if (!displaced.isEmpty()) inventory.placeItemBackInInventory(displaced);
        for (int i=1;i<kit.size();i++) inventory.placeItemBackInInventory(kit.get(i));
        inventory.setChanged();
        player.inventoryMenu.broadcastChanges();
    }

    @Override void onKill(ServerPlayer killer) {
        equip(killer.serverLevel(),killer);
        killer.displayClientMessage(Component.literal("§a击杀 +1  §f").append(killer.getMainHandItem().getHoverName()),true);
    }

    @Override void update(ServerLevel level) {
        if (game.testing && remaining() <= 0) {
            for (var p : game.participants.values()) if (p.respawnAt >= 0) p.respawnAt -= game.ticks;
            game.ticks = 0;
            game.changed();
        }
    }

    @Override String title() {
        var first = game.participants.values().stream().max(Comparator.comparingInt(p -> p.kills));
        return "个人死亡竞赛 · 目标 " + timers.scoreLimit()
            + first.filter(p -> p.kills>0).map(p -> "  领先 " + p.name + " " + p.kills).orElse("");
    }

    @Override public Result result() {
        int best=-1, active=0;
        String winner="";
        for (var p : game.participants.values()) {
            if (p.eliminated && p.respawnAt<0) continue;
            active++;
            if (p.kills>best) { best=p.kills; winner=p.name; }
            else if (p.kills==best) winner="";
        }
        if (active>=2 && best<timers.scoreLimit() && remaining()>0) return null;
        return new Result(winner.isEmpty() ? ArenaMessages.text("round_draw") : "个人死亡竞赛获胜者 · "+winner+"（"+best+" 击杀）",winner);
    }
}
