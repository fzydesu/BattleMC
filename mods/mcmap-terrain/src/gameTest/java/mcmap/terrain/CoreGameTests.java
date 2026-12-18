package mcmap.terrain;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.scores.Team;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("mcmap_terrain")
@PrefixGameTestTemplate(false)
public class CoreGameTests {
    @GameTest(template = "empty")
    public static void preparation(GameTestHelper h) {
        h.assertTrue(ArenaLobby.phase(2, 3, 0, 2, 2) == ArenaLobby.Phase.READY, "ready");
        h.assertTrue(ArenaLobby.phase(2, 3, 0, 1, 2) != ArenaLobby.Phase.READY, "wrong map");
        h.assertTrue(ArenaLobby.phase(2, 3, 0, 0, 0) != ArenaLobby.Phase.READY, "missing selection");
        h.assertTrue(ArenaLobby.phase(2, 3, 2, 1, 1) == ArenaLobby.Phase.PREPARING, "polling");
        h.assertTrue(ArenaLobby.phase(3, 3, 0, 2, 2) == ArenaLobby.Phase.RESETTING, "reset");
        h.assertTrue(ArenaLobby.phase(4, 3, 0, 2, 2) == ArenaLobby.Phase.PAUSED, "paused");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void settings(GameTestHelper h) {
        var cfg = new CoreConfig("battle_royale", 2, 15, 2, List.of("mcb_red", "mcb_blue"));
        h.assertTrue(CoreConfig.decode(cfg.encode()).equals(cfg), "config round trip");
        h.assertTrue(cfg.countdownTicks() == 40 && cfg.disconnectGraceTicks() == 300, "timers");
        for (String bad : List.of(cfg.encode().replace("battle_royale", "unknown"),
                cfg.encode().replace("mcb_blue", "mcb_red"), "{}", "null")) {
            boolean rejected = false;
            try { CoreConfig.decode(bad); } catch (RuntimeException e) { rejected = true; }
            h.assertTrue(rejected, "accepted " + bad);
        }
        var game = new GameSession("settings", 5, cfg, false, false, () -> {});
        var tag = new CompoundTag();
        game.save(tag);
        var copy = GameSession.load(tag, "settings", () -> {});
        h.assertTrue(copy.mapId == 5 && copy.config.equals(cfg) && copy.ticks == -40, "locked rules");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void legacyRound(GameTestHelper h) {
        var tag = new CompoundTag();
        tag.putBoolean("Active", true);
        tag.putBoolean("ShrinkGlow", true);
        tag.putInt("Ticks", 400);
        tag.putInt("Width", 384);
        var player = new CompoundTag();
        player.putUUID("Player", UUID.randomUUID());
        player.putString("Team", "mcb_blue");
        player.putString("Name", "Blue");
        player.putInt("Kills", 3);
        player.putBoolean("DownUsed", true);
        player.putInt("DownDeadline", 620);
        var roster = new ListTag();
        roster.add(player);
        tag.put("Players", roster);
        var pending = new ListTag();
        var offline = new CompoundTag();
        offline.putUUID("Player", UUID.randomUUID());
        pending.add(offline);
        tag.put("PendingReturn", pending);
        var match = MatchManager.load(tag);
        var saved = match.save(new CompoundTag());
        h.assertTrue(saved.getString("Mode").equals("battle_royale") && match.shrinkGlow(), "legacy mode");
        var restored = MatchManager.load(saved);
        var frame = restored.broadcast(h.getLevel());
        h.assertTrue(frame.phase().equals("live") && frame.id().equals(saved.getString("BroadcastId")), "round ID");
        h.assertTrue(frame.players().get(0).state().equals("down") && frame.players().get(0).kills() == 3, "roster");
        h.assertTrue(saved.getList("PendingReturn", Tag.TAG_COMPOUND).equals(pending), "offline returns");
        h.assertTrue(restored.save(new CompoundTag()).equals(saved), "second load must be stable");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void offlineGrace(GameTestHelper h) {
        var game = new GameSession("offline", 1, new CoreConfig("battle_royale", 1, 1, 2,
            List.of("mcb_red", "mcb_blue")), false, false, () -> {});
        var member = new Participant("mcb_blue", "Offline");
        game.participants.put(UUID.randomUUID(), member);
        game.ticks = 0;
        var state = new CompoundTag();
        state.putInt("Width", 384);
        game.mode.load(state);
        for (int i = 0; i < 19; i++) game.mode.tick(h.getLevel());
        h.assertTrue(!member.eliminated && member.offlineTicks == 19, "early timeout");
        game.mode.tick(h.getLevel());
        h.assertTrue(member.eliminated, "disconnect grace expired");
        game.mode.close();
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void scaledZone(GameTestHelper h) {
        int[] times = {0, 120, 210, 300, 360, 420, 480, 540, 600, 660, 720, 780, 840};
        int[] expected = {48, 48, 40, 32, 32, 25, 18, 18, 14, 10, 10, 5, 0};
        for (int i = 0; i < times.length; i++) {
            h.assertTrue(BattleRoyaleZone.circleWidth(48, times[i]) == expected[i], "Tide Court " + times[i]);
        }
        for (int width : new int[] {1, 17, 48, 128, 384, 768}) {
            var bounds = new ArenaTerrain.Bounds(-10, 100, width - 11, width + 99);
            var centers = BattleRoyaleZone.randomCircleCenters(bounds, width, net.minecraft.util.RandomSource.create(95L));
            for (int i = 0; i < BattleRoyaleZone.SHRINKS.length; i++) {
                int[] stage = BattleRoyaleZone.SHRINKS[i];
                double margin = (BattleRoyaleZone.circleWidth(width, stage[0])
                    - BattleRoyaleZone.circleWidth(width, stage[1])) / 2;
                var delta = centers.get(i + 1).subtract(centers.get(i));
                h.assertTrue(margin > 0 && Math.abs(delta.x) <= margin + 1e-8
                    && Math.abs(delta.z) <= margin + 1e-8, "nested safe zones " + width);
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void scoringAndZone(GameTestHelper h) {
        var game = new GameSession("test", 1, CoreConfig.DEFAULTS, false, false, () -> {});
        var red = new Participant("mcb_red", "Red");
        var blue = new Participant("mcb_blue", "Blue");
        UUID id = UUID.randomUUID();
        game.participants.put(id, red);
        game.participants.put(UUID.randomUUID(), blue);
        h.assertTrue(game.mode.result() == null, "premature win");
        game.recordKill(id, red, 10);
        h.assertTrue(red.kills == 0, "team score");
        game.recordKill(id, blue, 10);
        blue.eliminated = true;
        h.assertTrue(red.kills == 1 && game.mode.result().winner().equals("mcb_red"), "winner");
        h.assertTrue(TeamManager.room(blue, false).equals("spectators"), "spectator channel");
        red.eliminated = true;
        h.assertTrue(game.mode.result().winner().isEmpty(), "draw");
        int[] times = {0, 120, 210, 300, 480, 660, 840};
        int[] widths = {384, 384, 320, 256, 144, 80, 0};
        for (int i = 0; i < times.length; i++) {
            h.assertTrue(BattleRoyaleZone.circleWidth(384, times[i]) == widths[i], "zone " + times[i]);
        }
        h.succeed();
    }

    // Real server player list and packet listeners, with outbound traffic discarded locally.
    static ServerPlayer join(ServerLevel level, String name) {
        var server = level.getServer();
        var player = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), name));
        var connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    private static void prepare(GameTestHelper h) {
        var level = h.getLevel();
        var board = level.getScoreboard();
        var lobby = board.getObjective("mcb_lobby");
        if (lobby == null) lobby = board.addObjective("mcb_lobby", ObjectiveCriteria.DUMMY,
            Component.literal("lobby"), ObjectiveCriteria.RenderType.INTEGER);
        board.getOrCreatePlayerScore("#selected", lobby).setScore(2);
        board.getOrCreatePlayerScore("#prepared", lobby).setScore(2);
        var arena = ArenaTerrain.get(level);
        var pos = h.absolutePos(BlockPos.ZERO);
        arena.begin(pos.getX() - 8, pos.getZ() - 8, pos.getX() + 8, pos.getZ() + 8);
        arena.setAutoPointRates(0, 0);
        h.assertTrue(arena.startLootScan(level), "missing datapack entry points");
    }

    @GameTest(template = "empty", timeoutTicks = 240)
    public static void consecutiveRounds(GameTestHelper h) {
        var level = h.getLevel();
        var board = level.getScoreboard();
        var first = MatchManager.get(level);
        var server = level.getServer();
        var oldDifficulty = server.getWorldData().getDifficulty();
        var regen = server.getGameRules().getBoolean(GameRules.RULE_NATURAL_REGENERATION);
        var red = board.addPlayerTeam("mcb_red");
        red.setAllowFriendlyFire(false);
        var blue = board.addPlayerTeam("mcb_blue");
        var a = join(level, "AlphaRed");
        board.addPlayerToTeam(a.getScoreboardName(), red);
        h.assertTrue(first.start(level, a, true) != null, "unprepared map");
        prepare(h);
        h.assertTrue(first.start(level, null, false) != null && !first.isActive(), "single team");
        var b = join(level, "AlphaBlue");
        board.addPlayerToTeam(b.getScoreboardName(), blue);
        h.assertTrue(first.start(level, null, false) == null, "start");
        var initial = first.save(new CompoundTag());
        level.getDataStorage().set("mcmap_match", MatchManager.load(initial));
        var manager = MatchManager.get(level);
        h.assertTrue(manager.broadcast(level).equals(first.broadcast(level)), "resumed countdown");
        try {
            var file = Files.createTempFile("alpha-core", ".json");
            Files.writeString(file, new CoreConfig("battle_royale", 2, 10, 2, List.of("mcb_red", "mcb_blue")).encode());
            h.assertTrue(manager.reload(file), "settings reload");
            Files.delete(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        h.assertTrue(manager.status(level).contains("countdown=5 "), "hot reload affected active round");
        h.assertTrue(manager.start(level, a, true) != null, "double start");
        var frame = manager.broadcast(level);
        h.assertTrue(frame.phase().equals("countdown") && frame.players().size() == 2, "countdown roster");
        h.assertTrue(manager.voiceRoom(a).equals("lobby") && a.getMaxHealth() == 100, "countdown state");
        h.assertTrue(red.isAllowFriendlyFire() && red.getNameTagVisibility() == Team.Visibility.NEVER, "rules");
        var block = h.absolutePos(new BlockPos(1, 1, 1));
        var original = level.getBlockState(block);
        ArenaTerrain.get(level).capture(level, block, original);
        level.setBlockAndUpdate(block, Blocks.GLASS.defaultBlockState());
        h.runAfterDelay(105, () -> {
            h.assertTrue(manager.phase(level) == ArenaLobby.Phase.LIVE, "countdown elapsed");
            h.assertTrue(manager.voiceRoom(a).equals("mcb_red") && manager.limitsWeapons(a), "live");
            var saved = manager.save(new CompoundTag());
            h.assertTrue(saved.getList("Players", Tag.TAG_COMPOUND).getCompound(0).getBoolean("Entered"), "deployed");
            h.assertTrue(MatchManager.load(saved).broadcast(level).equals(manager.broadcast(level)), "live restore");
            manager.onDeath(b, b.damageSources().generic());
        });
        h.runAfterDelay(120, () -> {
            h.assertTrue(!manager.isActive() && manager.phase(level) == ArenaLobby.Phase.LOBBY, "reset");
            h.assertTrue(level.getBlockState(block).equals(original), "restored block");
            h.assertTrue(!red.isAllowFriendlyFire() && red.getNameTagVisibility() == Team.Visibility.ALWAYS, "team restored");
            h.assertTrue(server.getWorldData().getDifficulty() == oldDifficulty
                && server.getGameRules().getBoolean(GameRules.RULE_NATURAL_REGENERATION) == regen, "world restored");
            var result = MatchManager.load(manager.save(new CompoundTag())).broadcast(level);
            h.assertTrue(result.phase().equals("finished") && result.winner().equals("mcb_red"), "result persisted");
            prepare(h);
            h.assertTrue(manager.start(level, a, true) == null && manager.isTesting(), "second start");
            h.assertTrue(manager.broadcast(level).ticks() == -40, "next round config");
            h.assertTrue(!manager.broadcast(level).id().equals(frame.id()), "unique IDs");
        });
        h.runAfterDelay(165, () -> {
            h.assertTrue(manager.isTesting() && manager.phase(level) == ArenaLobby.Phase.LIVE, "solo stays live");
            manager.finish(level, "done");
            h.assertTrue(manager.broadcast(level).phase().equals("cancelled"), "cancelled round");
            server.getPlayerList().remove(a);
            server.getPlayerList().remove(b);
            h.succeedWhen(() -> h.assertTrue(!ArenaTerrain.get(level).isOpen(), "waiting for terrain reset"));
        });
    }
}
