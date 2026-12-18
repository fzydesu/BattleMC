package mcmap.terrain;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.scores.Scoreboard;

/** Adapter for the legacy lobby datapack. The mode never queries its scoreboard. */
final class ArenaLobby {
    static final BlockPos START_SIGN = new BlockPos(1218, 70, 808);
    private static final int CLEAN_RADIUS = 32;
    private static final ResourceLocation STOP_LOOT = ResourceLocation.tryBuild("mcmap_b", "round/stop");

    enum Phase { LOBBY, PREPARING, READY, COUNTDOWN, LIVE, FINISHING, RESETTING, PAUSED }

    static int score(Scoreboard board, String key) {
        var objective = board.getObjective("mcb_lobby");
        return objective != null && board.hasPlayerScore(key, objective)
            ? board.getOrCreatePlayerScore(key, objective).getScore() : 0;
    }

    static Phase phase(ServerLevel level) {
        var arena = ArenaTerrain.get(level);
        var board = level.getScoreboard();
        if (arena.maps.busy() && !arena.nativeRestoring()) {
            if (arena.maps.paused()) return Phase.PAUSED;
            return arena.maps.restoring() ? Phase.RESETTING : Phase.PREPARING;
        }
        var active = arena.maps.active();
        if (active != null && active.number() != score(board, "#selected")) return Phase.LOBBY;
        return phase(arena.phaseCode(), arena.lootPhase(), score(board, "#loading"),
            score(board, "#selected"), score(board, "#prepared"));
    }

    static Phase phase(int terrain, int loot, int loading, int selected, int prepared) {
        if (terrain == 4) return Phase.PAUSED;
        if (terrain == 3) return Phase.RESETTING;
        if (loading != 0 || loot == 2) return Phase.PREPARING;
        if (terrain == 2 && loot == 3 && selected > 0 && selected == prepared) return Phase.READY;
        return Phase.LOBBY;
    }

    static void clearDrops(ServerLevel level) {
        var arena = ArenaTerrain.get(level);
        if (arena.isOpen()) ArenaRoundDrops.get(level).clear(level, arena.bounds(), START_SIGN, CLEAN_RADIUS);
    }

    static void reset(ServerLevel level) {
        var arena = ArenaTerrain.get(level);
        clearDrops(level);
        arena.clearLoot(level);
        arena.requestReset();
        var functions = level.getServer().getFunctions();
        functions.get(STOP_LOOT).ifPresent(function -> functions.execute(function,
            functions.getGameLoopSender().withLevel(level)));
    }
}
