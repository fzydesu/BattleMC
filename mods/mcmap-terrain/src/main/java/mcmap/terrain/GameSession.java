package mcmap.terrain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Shared in-memory state. A new session is allocated for each successful start or restore. */
final class GameSession {
    final String id;
    final int mapId;
    final CoreConfig config;
    final boolean testing;
    final Map<UUID, Participant> participants = new LinkedHashMap<>();
    final MatchWorldRules rules = new MatchWorldRules();
    final MatchMode mode;
    private final Runnable dirty;
    String ratingTable = "";
    int ticks;
    boolean shrinkGlow;
    private Kill firstKill;
    private Kill longestKill;

    GameSession(String id, int mapId, CoreConfig config, boolean testing, boolean glow, Runnable dirty) {
        this.id = id;
        this.mapId = mapId;
        this.config = config;
        this.testing = testing;
        this.shrinkGlow = glow;
        this.dirty = dirty;
        ticks = -config.countdownTicks();
        mode = ModeRegistry.create(this);
    }

    void changed() {
        dirty.run();
    }

    ArenaLobby.Phase phase() {
        return ticks < 0 ? ArenaLobby.Phase.COUNTDOWN : ArenaLobby.Phase.LIVE;
    }

    void applyRules(ServerLevel level) {
        rules.apply(level.getServer(), config.teams(), mode.allowFriendlyFire());
        changed();
    }

    MatchMode.Result tick(ServerLevel level) {
        if (!rules.applied()) applyRules(level);
        mode.tick(level);
        if (ticks >= 0 && !testing) {
            MatchMode.Result result = mode.result();
            if (result != null) return result;
        }
        ticks++;
        if (ticks % 20 == 0) changed();
        return null;
    }

    boolean isDowned(ServerPlayer player) {
        var participant = participants.get(player.getUUID());
        return participant != null && !participant.eliminated && participant.downed.active();
    }

    private record Kill(String attacker, String victim, double distance) {
        private CompoundTag save() {
            var tag = new CompoundTag();
            tag.putString("Attacker", attacker);
            tag.putString("Victim", victim);
            tag.putDouble("Distance", distance);
            return tag;
        }

        private static Kill load(CompoundTag tag) {
            return new Kill(tag.getString("Attacker"), tag.getString("Victim"), tag.getDouble("Distance"));
        }
    }

    void recordKill(UUID killerId, Participant victim, double distance) {
        Participant killer = participants.get(killerId);
        if (killer == null || killer == victim || (!killer.team.isEmpty() && killer.team.equals(victim.team))) {
            return;
        }
        killer.kills++;
        var kill = new Kill(killer.name, victim.name, distance);
        if (firstKill == null) {
            firstKill = kill;
        }
        if (longestKill == null || distance > longestKill.distance()) {
            longestKill = kill;
        }
    }

    ArenaBroadcast.Round snapshot(String phase, String winner) {
        var rows = new ArrayList<ArenaBroadcast.Player>();
        participants.forEach((uuid, p) -> rows.add(new ArenaBroadcast.Player(uuid, p.name, p.team, p.kills,
            p.eliminated ? "out" : p.downed.active() ? "down" : "alive")));
        return new ArenaBroadcast.Round(id, phase, ticks, winner, rows, List.of());
    }

    void showRoundHonors(ServerPlayer player, Participant participant, int highestKills) {
        String name = player.getGameProfile().getName();
        if (highestKills > 0 && participant.kills == highestKills) {
            ArenaKillIcons.show(player, ArenaKillIcons.Honor.KILL_LEADER);
        }
        if (firstKill != null && firstKill.attacker().equals(name)) {
            ArenaKillIcons.show(player, ArenaKillIcons.Honor.FIRST_KILL);
        }
        if (longestKill != null && longestKill.attacker().equals(name)) {
            ArenaKillIcons.show(player, ArenaKillIcons.Honor.LONGEST_KILL);
        }
    }

    Map<String, Integer> killScores() {
        var scores = new LinkedHashMap<String, Integer>();
        for (Participant participant : participants.values()) {
            if (!participant.name.isEmpty()) {
                scores.put((participant.eliminated ? "§8× " : "§a● ") + participant.name, participant.kills);
            }
        }
        return scores;
    }

    Component aliveRoster() {
        var names = participants.values().stream().filter(participant -> !participant.eliminated)
            .map(participant -> participant.name).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        return ArenaMessages.component("round_alive_list", names.size(), String.join("、", names));
    }

    Component matchSummary(String result) {
        String top = killScores().entrySet().stream()
            .filter(entry -> entry.getValue() > 0)
            .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER)))
            .limit(3)
            .map(entry -> ArenaMessages.text("round_kill_entry", entry.getKey(), entry.getValue()))
            .collect(Collectors.joining(" · "));
        int seconds = Math.max(0, ticks / 20);
        return Component.literal(ArenaMessages.text("round_summary", result,
            formattedTime(seconds), participants.size(), top.isEmpty() ? ArenaMessages.text("round_no_kills") : top,
            firstKill == null ? ArenaMessages.text("round_no_highlight")
                : ArenaMessages.text("round_first_kill", firstKill.attacker(), firstKill.victim()),
            longestKill == null ? ArenaMessages.text("round_no_highlight")
                : ArenaMessages.text("round_longest_kill", longestKill.attacker(), longestKill.victim(),
                    String.format(Locale.ROOT, "%.1f", longestKill.distance()))));
    }

    static String formattedTime(int seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    void save(CompoundTag root) {
        root.putString("Mode", config.mode());
        if (!ratingTable.isEmpty()) root.putString("RatingTable", ratingTable);
        root.putInt("MapId", mapId);
        root.putString("SessionConfig", config.encode());
        root.putBoolean("Test", testing);
        root.putInt("Ticks", ticks);
        rules.save(root);
        mode.save(root);
        if (firstKill != null) {
            root.put("FirstKill", firstKill.save());
        }
        if (longestKill != null) {
            root.put("LongestKill", longestKill.save());
        }
        ListTag players = new ListTag();
        participants.forEach((id, participant) -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("Player", id);
            row.putString("Team", participant.team);
            row.putString("Name", participant.name);
            row.putInt("Kills", participant.kills);
            row.putBoolean("Eliminated", participant.eliminated);
            row.putBoolean("Entered", participant.entered);
            row.putBoolean("Airborne", participant.airborne);
            row.putInt("Offline", participant.offlineTicks);
            if (participant.respawnAt >= 0) row.putInt("RespawnAt", participant.respawnAt);
            participant.downed.save(row);
            if (participant.deathPosition != null) {
                row.putDouble("DeathX", participant.deathPosition.x);
                row.putDouble("DeathY", participant.deathPosition.y);
                row.putDouble("DeathZ", participant.deathPosition.z);
            }
            players.add(row);
        });
        root.put("Players", players);
    }

    static GameSession load(CompoundTag root, String id, Runnable dirty) {
        // Pre-1.1 rounds always used the original rules, irrespective of next-round config.
        CoreConfig config = root.contains("SessionConfig")
            ? CoreConfig.decode(root.getString("SessionConfig")) : CoreConfig.DEFAULTS;
        if (root.contains("Mode") && !config.mode().equals(root.getString("Mode"))) {
            throw new IllegalArgumentException("Inconsistent saved match mode");
        }
        var match = new GameSession(id, root.getInt("MapId"), config, root.getBoolean("Test"),
            root.getBoolean("ShrinkGlow"), dirty);
        match.ticks = root.getInt("Ticks");
        match.ratingTable = root.getString("RatingTable");
        match.rules.load(root);
        if (root.contains("FirstKill", Tag.TAG_COMPOUND)) {
            match.firstKill = Kill.load(root.getCompound("FirstKill"));
        }
        if (root.contains("LongestKill", Tag.TAG_COMPOUND)) {
            match.longestKill = Kill.load(root.getCompound("LongestKill"));
        }
        for (Tag entry : root.getList("Players", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            var participant = new Participant(row.getString("Team"), row.getString("Name"));
            participant.kills = row.getInt("Kills");
            participant.eliminated = row.getBoolean("Eliminated");
            participant.entered = row.getBoolean("Entered");
            participant.airborne = row.getBoolean("Airborne");
            participant.offlineTicks = row.getInt("Offline");
            if (row.contains("RespawnAt")) participant.respawnAt = row.getInt("RespawnAt");
            participant.downed.load(row);
            if (row.contains("DeathY", Tag.TAG_DOUBLE)) {
                participant.deathPosition = new Vec3(row.getDouble("DeathX"), row.getDouble("DeathY"), row.getDouble("DeathZ"));
            }
            match.participants.put(row.getUUID("Player"), participant);
        }
        match.mode.load(root);
        return match;
    }
}
