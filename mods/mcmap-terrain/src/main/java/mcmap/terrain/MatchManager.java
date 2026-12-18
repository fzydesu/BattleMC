package mcmap.terrain;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec2;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import static mcmap.terrain.PlayerManager.hasPlayConnection;
import static mcmap.terrain.PlayerManager.returnAfterMatch;

/** Overworld-owned service. Only this class owns the active session and the save slot. */
final class MatchManager extends SavedData {
    private static final String SAVE_KEY = "mcmap_match";
    private final RatingBook ratings = new RatingBook();
    final PlayerRooms room = new PlayerRooms();
    private final PlayerManager players = new PlayerManager();
    private CoreConfig next = CoreConfig.DEFAULTS;
    private boolean initialized;
    private GameSession session;
    private boolean finishing;
    private boolean shrinkGlow;
    private String roundId = UUID.randomUUID().toString();
    private ArenaBroadcast.Round lastResult;

    static MatchManager get(ServerLevel level) {
        var manager = level.getServer().overworld().getDataStorage()
            .computeIfAbsent(MatchManager::load, MatchManager::new, SAVE_KEY);
        if (!manager.initialized) {
            manager.initialized = true;
            manager.reload(CoreConfig.path());
        }
        return manager;
    }

    boolean reload(Path file) {
        try {
            next = CoreConfig.read(file);
            return true;
        } catch (Exception error) {
            TerrainMod.LOGGER.error("Invalid mcmap-core.json, keeping previous rules", error);
            return false;
        }
    }

    ArenaLobby.Phase phase(ServerLevel level) {
        if (finishing) return ArenaLobby.Phase.FINISHING;
        return session == null ? ArenaLobby.phase(level) : session.phase();
    }

    private boolean ranked(ServerLevel level) {
        return level.getServer().isDedicatedServer() && level.getServer().usesAuthentication()
            && (session == null ? next.ranked() : !session.ratingTable.isEmpty());
    }

    String rating(ServerLevel level, UUID player, boolean previous) {
        String mode = session == null ? next.mode() : session.config.mode();
        var table = RatingBook.key(RatingBook.month().minusMonths(previous ? 1 : 0), mode);
        String info = player == null ? ratings.top(table) : table + "  " + ratings.score(table, player).display();
        return (ranked(level) ? "排位 · " : "休闲局不计分 · ") + info;
    }

    String status(ServerLevel level) {
        var current = session == null ? next : session.config;
        int map = session == null ? ArenaLobby.score(level.getScoreboard(), "#selected") : session.mapId;
        return "phase=" + phase(level) + " mode=" + current.mode() + " map=" + map
            + " minimumTeams=" + current.minimumTeams() + " countdown=" + current.countdownSeconds()
            + " ranked=" + ranked(level) + " grace=" + current.disconnectGraceSeconds()
            + (session == null ? "" : " id=" + session.id + " ticks=" + session.ticks
                + " players=" + session.participants.size() + " test=" + session.testing);
    }

    boolean chooseMode(String id) {
        if (isActive() || !ModeRegistry.supports(id)) return false;
        next = next.withMode(id);
        return true;
    }

    boolean isActive() { return session != null; }
    boolean isTesting() { return session != null && session.testing; }
    boolean shrinkGlow() { return shrinkGlow; }

    void setShrinkGlow(boolean enabled) {
        shrinkGlow = enabled;
        if (session != null) session.shrinkGlow = enabled;
        setDirty();
    }

    String start(ServerLevel level, ServerPlayer operator, boolean test) {
        if (isActive()) {
            return ArenaMessages.text(isTesting() ? "round_already_testing" : "round_already_active");
        }
        if (phase(level) != ArenaLobby.Phase.READY) {
            return ArenaMessages.text("round_prepare_first");
        }
        if (test && (operator == null || !operator.isAlive())) return ArenaMessages.text("round_test_require_player");

        var candidate = new GameSession(UUID.randomUUID().toString(),
            ArenaLobby.score(level.getScoreboard(), "#prepared"), next, test, shrinkGlow, this::setDirty);
        var roster = test ? List.of(operator) : candidate.mode.roster(level, next);
        for (var player : roster) {
            candidate.participants.put(player.getUUID(), new Participant(
                test ? candidate.mode.testTeam(player) : candidate.mode.teamId(player), player.getGameProfile().getName()));
        }
        String error = candidate.mode.prepare(level, roster);
        if (error != null) return error;

        if (!test && ranked(level)) candidate.ratingTable = RatingBook.key(RatingBook.month(), next.mode());
        session = candidate;
        roundId = session.id;
        lastResult = null;
        setDirty();
        roster.forEach(players::admit);
        ArenaLobby.clearDrops(level);
        session.applyRules(level);
        return null;
    }

    void tick(ServerLevel level) {
        if (players.tick(level)) setDirty();
        if (session == null || finishing) return;
        var outcome = session.tick(level);
        if (outcome != null) finish(level, outcome.message(), outcome.winner());
    }

    void finish(ServerLevel level, String message) {
        finish(level, message, null);
    }

    // null winner means administrative cancellation. Empty string means a completed draw.
    private void finish(ServerLevel level, String message, String winner) {
        if (session == null || finishing) return;
        finishing = true;
        var ended = session;
        boolean completed = winner != null;
        try {
            lastResult = ended.snapshot(completed ? "finished" : "cancelled", completed ? winner : "");
            var online = level.getServer().getPlayerList();
            var summary = ended.matchSummary(message);
            int highest = ended.participants.values().stream().mapToInt(p -> p.kills).max().orElse(0);
            ended.mode.close();
            ended.rules.restore(level.getServer());
            for (var entry : ended.participants.entrySet()) {
                var player = online.getPlayer(entry.getKey());
                if (hasPlayConnection(player) && player.isAlive()) {
                    returnAfterMatch(level, player, message);
                    if (completed) ended.showRoundHonors(player, entry.getValue(), highest);
                } else {
                    players.defer(entry.getKey());
                }
            }
            if (completed && ranked(level)) ratings.finish(level, ended, winner);
            session = null;
            setDirty();
            ArenaLobby.reset(level);
            online.broadcastSystemMessage(summary, false);
        } finally {
            finishing = false;
        }
    }

    String voiceRoom(ServerPlayer player) {
        return session == null || session.ticks < 0 ? TeamManager.VOICE_LOBBY
            : TeamManager.room(session.participants.get(player.getUUID()), player.isSpectator());
    }

    boolean limitsWeapons(ServerPlayer player) {
        return session != null && session.mode.limitsWeapons(player);
    }

    boolean isDowned(ServerPlayer player) {
        return session != null && session.isDowned(player);
    }

    boolean canOpenAirdrop(ServerPlayer player, BlockPos pos) {
        return session != null && session.mode.canOpenAirdrop(player, pos);
    }

    void reconcileHealthOnLogin(ServerPlayer player) {
        var participant = session == null ? null : session.participants.get(player.getUUID());
        if (participant == null || participant.eliminated) ArenaHealth.leave(player);
    }

    void onDamage(LivingDamageEvent event, ServerPlayer player) {
        if (session != null && !finishing) session.mode.onDamage(event, player);
    }

    void onDeath(ServerPlayer player, DamageSource source) {
        if (session != null && !finishing) session.mode.onDeath(player, source);
    }

    boolean startRescue(ServerPlayer player, Entity target) {
        return session != null && session.mode.startRescue(player, target);
    }

    String redeploy(ServerLevel level, ServerPlayer player, Vec2 requested) {
        return session == null ? "round_redeploy_unavailable" : session.mode.redeploy(level, player, requested);
    }

    Component aliveRoster() {
        return session == null ? ArenaMessages.component("round_alive_idle") : session.aliveRoster();
    }

    ArenaBroadcast.Round broadcast(ServerLevel level) {
        if (session != null) return session.snapshot(session.ticks < 0 ? "countdown" : "live", "");
        var roster = new ArrayList<ArenaBroadcast.Player>();
        for (var player : level.getServer().getPlayerList().getPlayers()) {
            var team = player.getTeam();
            if (team != null && next.teams().contains(team.getName())) {
                roster.add(new ArenaBroadcast.Player(player.getUUID(), player.getGameProfile().getName(),
                    team.getName(), 0, "ready"));
            }
        }
        if (lastResult != null) {
            return new ArenaBroadcast.Round(roundId, lastResult.phase(), lastResult.ticks(),
                lastResult.winner(), lastResult.players(), roster);
        }
        return new ArenaBroadcast.Round(roundId, "lobby", 0, "", roster, roster);
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        root.putInt("CoreVersion", 1);
        root.putString("BroadcastId", roundId);
        if (lastResult != null) root.putString("BroadcastResult", ArenaBroadcast.JSON.toJson(lastResult));
        root.putBoolean("Active", isActive());
        root.putBoolean("Test", isTesting());
        root.putBoolean("ShrinkGlow", shrinkGlow);
        players.save(root);
        ratings.save(root);
        if (session != null) session.save(root);
        return root;
    }

    static MatchManager load(CompoundTag root) {
        var match = new MatchManager();
        match.shrinkGlow = root.getBoolean("ShrinkGlow");
        match.players.load(root);
        match.ratings.load(root);
        if (root.contains("BroadcastId")) match.roundId = root.getString("BroadcastId");
        if (!root.getBoolean("Active") && root.contains("BroadcastResult")) {
            try {
                match.lastResult = ArenaBroadcast.JSON.fromJson(root.getString("BroadcastResult"), ArenaBroadcast.Round.class);
            } catch (RuntimeException error) {
                TerrainMod.LOGGER.warn("Invalid saved broadcast result", error);
            }
        }
        if (root.getBoolean("Active")) {
            match.session = GameSession.load(root, match.roundId, match::setDirty);
            if (!root.contains("CoreVersion")) match.setDirty();
        }
        return match;
    }
}
