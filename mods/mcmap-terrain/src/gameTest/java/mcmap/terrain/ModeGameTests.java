package mcmap.terrain;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("mcmap_terrain")
@PrefixGameTestTemplate(false)
public class ModeGameTests {
    @GameTest(template = "empty")
    public static void profilesAndRoster(GameTestHelper h) {
        var original = new ArenaLoot();
        var copy = original.withProfile(new LootProfile(85.0, List.of(38,26,8,13,5,10),
            List.of(8,22,35,35), Map.of("minecraft:wooden_sword", 0)));
        h.assertTrue(original.dropPercent() == 78 && original.weights(true)[0] == 34, "leaked map settings");
        h.assertTrue(copy.dropPercent() == 85 && copy.weights(true)[0] == 38 && copy.weights(false)[2] == 35
            && copy.weight("minecraft:wooden_sword") == 0, "map profile");
        for (var weights : List.of(List.of(1), List.of(0,0,0,0), List.of(-1,1,1,1))) {
            try {
                new LootProfile(null, null, weights, null);
                h.fail("accepted bad tier weights");
            } catch (IllegalArgumentException expected) {}
        }
        var game = new GameSession("teams", 2, CoreConfig.DEFAULTS, false, false, () -> {});
        var self = UUID.randomUUID();
        var ally = UUID.randomUUID();
        var other = UUID.randomUUID();
        game.participants.put(self, new Participant("mcb_blue", "self"));
        game.participants.put(ally, new Participant("mcb_blue", "ally"));
        game.participants.put(other, new Participant("mcb_red", "other"));
        h.assertTrue(ArenaNetwork.Roster.forPlayer(game, self).friendly().equals(Map.of(ally,true,other,false)),
            "frozen roster");
        h.succeed();
    }

    private static GameSession session(GameTestHelper h, String mode, ServerPlayer a, ServerPlayer b) {
        var game = new GameSession("teams", 2, CoreConfig.DEFAULTS.withMode(mode), false, false, () -> {});
        game.participants.put(a.getUUID(), new Participant("mcb_red", "Red"));
        game.participants.put(b.getUUID(), new Participant(mode.equals(ModeRegistry.DEATHMATCH) ? "mcb_red" : "mcb_blue", "Blue"));
        String error = game.mode.prepare(h.getLevel(), List.of(a,b));
        h.assertTrue(error == null, "prepare " + error);
        game.ticks = 0;
        game.mode.tick(h.getLevel());
        return game;
    }

    private static void checkBoundary(GameTestHelper h, GameSession game, ServerPlayer player) {
        var level = h.getLevel();
        var bounds = ArenaTerrain.get(level).bounds();
        var world = level.getWorldBorder();
        double size = world.getSize(), x = world.getCenterX(), z = world.getCenterZ();
        var zone = ArenaNetwork.Zone.fixed(bounds);
        h.assertTrue(zone.width() == 32 && zone.depth() == 32 && zone.x() - 16 == bounds.minX()
            && zone.z() + 16 == bounds.maxZ() + 1, "incorrect inclusive edges");
        var member = game.participants.get(player.getUUID());
        h.assertTrue(member.borderSentTo == player, "missing fixed border");
        double y = player.getY();
        for (int dx : new int[]{-1, 0, 1}) for (int dz : new int[]{-1, 0, 1}) {
            if (dx == 0 && dz == 0) continue;
            player.teleportTo(zone.x() + dx * 16.25, y, zone.z() + dz * 16.25);
            game.mode.tick(level);
            h.assertTrue(Math.abs(player.getX() - (zone.x() + dx * 15.5)) < .01
                && Math.abs(player.getZ() - (zone.z() + dz * 15.5)) < .01, "incorrect return from edge");
        }
        h.assertTrue(world.getSize() == size && world.getCenterX() == x && world.getCenterZ() == z,
            "changed global border");
    }

    private static GameSession resume(GameSession game) {
        var tag = new CompoundTag();
        game.save(tag);
        game.mode.close();
        return GameSession.load(tag, game.id, () -> {});
    }

    @GameTest(template = "empty", batch = "mode_cycle", timeoutTicks = 500)
    public static void bothTeamModes(GameTestHelper h) {
        var level = h.getLevel();
        var arena = ArenaTerrain.get(level);
        var origin = level.getSharedSpawnPos().offset(-128, 24, 0);
        for (var pos : BlockPos.betweenClosed(origin, origin.offset(31, 0, 31))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
        }
        arena.begin(origin.getX(), origin.getZ(), origin.getX()+31, origin.getZ()+31);
        var a = CoreGameTests.join(level, "ModeRed");
        var b = CoreGameTests.join(level, "ModeBlue");
        var dm = session(h, ModeRegistry.DEATHMATCH, a, b);
        checkBoundary(h, dm, a);
        h.assertTrue(dm.mode.teamId(a).isEmpty() && dm.mode.allowFriendlyFire(), "FFA admission");
        h.assertTrue(!ArenaNetwork.Roster.forPlayer(dm,a.getUUID()).friendly().get(b.getUUID()), "former allies");
        h.assertTrue(dm.mode.roster(level,dm.config).containsAll(List.of(a,b)), "no lobby team required");
        h.assertTrue(a.distanceTo(b)>1, "separate spawns");
        var damage = new net.minecraftforge.event.entity.living.LivingDamageEvent(b,level.damageSources().playerAttack(a),4);
        dm.mode.onDamage(damage,b);
        h.assertTrue(!damage.isCanceled(), "former allies damage");
        a.getInventory().setItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));
        var source = level.damageSources().playerAttack(a);
        dm.mode.onDeath(b, source);
        dm.mode.onDeath(b, source);
        h.assertTrue(a.getMainHandItem().is(net.minecraft.world.item.Items.WOODEN_SWORD),
            "kill must replace weapon even in Forge without gun packs");
        h.assertTrue(a.getInventory().contains(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND)),
            "preserve nonweapon inventory");
        var previous = dm.participants.get(a.getUUID());
        dm = resume(dm);
        h.assertTrue(previous.borderSentTo == null, "stale border");
        h.assertTrue(dm.participants.get(a.getUUID()).kills == 1 && dm.mode.result() == null, "score once");
        dm.ticks = 59;
        dm.mode.tick(level);
        h.assertTrue(b.isSpectator(), "respawn too soon");
        dm.ticks = 60;
        dm.mode.tick(level);
        h.assertTrue(!b.isSpectator() && arena.contains(b.blockPosition()) && b.getHealth() == 100, "respawn");
        h.assertTrue(dm.participants.get(b.getUUID()).borderSentTo == b, "missing respawn border");
        dm.participants.get(a.getUUID()).kills = 30;
        h.assertTrue("Red".equals(dm.mode.result().winner()), "score limit");
        dm.participants.get(a.getUUID()).kills = 0;
        dm.ticks = 480 * 20;
        h.assertTrue(dm.mode.result().winner().isEmpty(), "tied at time");
        dm.mode.close();
        var demo = session(h, ModeRegistry.DEMOLITION, a, b);
        checkBoundary(h, demo, a);
        var mode = (DemolitionMode)demo.mode;
        var site = mode.sites.get(1);
        a.teleportTo(site.getX()+.5,site.getY(),site.getZ()+.5);
        b.teleportTo(site.getX()+.5,site.getY(),site.getZ()+.5);
        b.setShiftKeyDown(true);
        for (int i=0;i<65;i++) { demo.ticks++; mode.tick(level); }
        h.assertTrue(mode.active == -1, "defender activated");
        b.setShiftKeyDown(false);
        a.setShiftKeyDown(true);
        for (int i=0;i<59;i++) { demo.ticks++; mode.tick(level); }
        a.setShiftKeyDown(false);
        mode.tick(level);
        a.setShiftKeyDown(true);
        for (int i=0;i<59;i++) { demo.ticks++; mode.tick(level); }
        h.assertTrue(mode.active == -1, "interruption did not reset progress");
        mode.tick(level);
        h.assertTrue(mode.active == 1 && mode.remaining() == 700, "site B");
        demo = resume(demo);
        mode = (DemolitionMode)demo.mode;
        mode.onDeath(a, level.damageSources().playerAttack(b));
        h.assertTrue(mode.active == 1 && mode.result() == null, "activated objective must continue");
        int now = demo.ticks;
        demo.ticks += 700;
        h.assertTrue("mcb_red".equals(mode.result().winner()), "objective timeout");
        demo.ticks = now;
        b.setShiftKeyDown(true);
        for (int i=0;i<100;i++) { demo.ticks++; mode.tick(level); }
        h.assertTrue(mode.result() != null && "mcb_blue".equals(mode.result().winner()), "defence");
        mode.close();
        level.getServer().getPlayerList().remove(a);
        level.getServer().getPlayerList().remove(b);
        arena.requestReset();
        h.succeedWhen(() -> h.assertTrue(!arena.isOpen(), "waiting for reset"));
    }
}
