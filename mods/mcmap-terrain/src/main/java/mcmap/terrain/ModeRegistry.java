package mcmap.terrain;

import java.util.Map;
import java.util.function.Function;

/** The ID is part of the save format. A factory must return fresh mode state. */
final class ModeRegistry {
    static final String BATTLE_ROYALE = "battle_royale";
    static final String DEATHMATCH = "deathmatch";
    static final String DEMOLITION = "demolition";
    private static final Map<String, Function<GameSession, MatchMode>> MODES =
        Map.of(BATTLE_ROYALE, BattleRoyaleMode::new, DEATHMATCH, DeathmatchMode::new,
            DEMOLITION, DemolitionMode::new);

    static boolean supports(String id) {
        return id != null && MODES.containsKey(id);
    }

    static MatchMode create(GameSession session) {
        return MODES.get(session.config.mode()).apply(session);
    }
}
