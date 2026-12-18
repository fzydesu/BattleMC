package mcmap.terrain;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;

/** Written in the same SavedData as the session. Only settled matches enter the book. */
final class RatingBook {
    static final int PLACEMENTS = 5;
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    static YearMonth month() { return YearMonth.now(ZONE); }

    record Score(String name, int value, int games, int wins) {
        String display() {
            return games < PLACEMENTS ? "定级 " + games + "/" + PLACEMENTS
                : "Rating " + value + " · " + wins + " 胜 / " + games + " 场";
        }
    }

    private final Map<String, Map<UUID, Score>> tables = new HashMap<>();
    private String lastMatch = "";

    static String key(YearMonth month, String mode) { return month + "/" + mode; }

    Score score(String table, UUID id) {
        return tables.getOrDefault(table, Map.of()).getOrDefault(id, new Score("", 1000, 0, 0));
    }

    String top(String table) {
        String rows = tables.getOrDefault(table, Map.of()).values().stream()
            .filter(score -> score.games >= PLACEMENTS)
            .sorted(Comparator.comparingInt(Score::value).reversed().thenComparing(Score::name))
            .limit(10).map(score -> score.name + " " + score.value).collect(Collectors.joining(" · "));
        return table + "  " + (rows.isEmpty() ? "暂无已定级玩家" : rows);
    }

    Map<UUID, Integer> settle(GameSession game, String winner) {
        var changes = new LinkedHashMap<UUID, Integer>();
        if (game.testing || winner == null || game.ratingTable.isEmpty() || lastMatch.equals(game.id)) return changes;
        Map<String, java.util.IntSummaryStatistics> teams = new HashMap<>();
        game.participants.forEach((id, p) -> teams.computeIfAbsent(p.team, k -> new java.util.IntSummaryStatistics())
            .accept(score(game.ratingTable, id).value));
        if (teams.size() < 2 || teams.containsKey("") || (!winner.isEmpty() && !teams.containsKey(winner))) return changes;
        var table = tables.computeIfAbsent(game.ratingTable, k -> new HashMap<>());
        game.participants.forEach((id, p) -> {
            var old = score(game.ratingTable, id);
            double own = teams.get(p.team).getAverage();
            double delta = 0;
            for (var team : teams.entrySet()) {
                if (team.getKey().equals(p.team)) continue;
                double expected = 1.0 / (1 + Math.pow(10, (team.getValue().getAverage() - own) / 400));
                double result = winner.equals(p.team) ? 1 : winner.equals(team.getKey()) ? 0 : .5;
                delta += result - expected;
            }
            int k = old.games < PLACEMENTS ? 48 : 24;
            int change = (int)Math.round(delta * k / (teams.size() - 1));
            boolean quit = p.offlineTicks >= game.config.disconnectGraceTicks();
            if (quit) change = Math.min(0, change);
            int value = Math.max(0, old.value + change);
            table.put(id, new Score(p.name, value, old.games + 1, old.wins + (!quit && winner.equals(p.team) ? 1 : 0)));
            changes.put(id, value - old.value);
        });
        lastMatch = game.id;
        return changes;
    }

    void finish(ServerLevel level, GameSession game, String winner) {
        settle(game, winner).forEach((id, change) -> {
            var player = level.getServer().getPlayerList().getPlayer(id);
            var score = score(game.ratingTable, id);
            if (PlayerManager.hasPlayConnection(player)) player.sendSystemMessage(Component.literal(
                game.ratingTable + "  " + score.display() + (score.games < PLACEMENTS ? ""
                : " (" + (change > 0 ? "+" : "") + change + ")")));
        });
    }

    void save(CompoundTag root) {
        root.putString("LastRatedMatch", lastMatch);
        var entries = new ListTag();
        tables.forEach((key, table) -> table.forEach((id, score) -> {
            var row = new CompoundTag();
            row.putString("Table", key);
            row.putUUID("Id", id);
            row.putString("Name", score.name);
            row.putInt("Rating", score.value);
            row.putInt("Games", score.games);
            row.putInt("Wins", score.wins);
            entries.add(row);
        }));
        root.put("Ratings", entries);
    }

    void load(CompoundTag root) {
        lastMatch = root.getString("LastRatedMatch");
        for (Tag t : root.getList("Ratings", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)t;
            tables.computeIfAbsent(row.getString("Table"), key -> new HashMap<>()).put(row.getUUID("Id"),
                new Score(row.getString("Name"), row.getInt("Rating"), row.getInt("Games"), row.getInt("Wins")));
        }
    }
}
