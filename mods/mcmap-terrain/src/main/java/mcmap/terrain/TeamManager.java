package mcmap.terrain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.Scoreboard;

/** Scoreboard teams are resolved once at admission. Live play uses the frozen roster. */
final class TeamManager {
    static final String VOICE_LOBBY = "lobby";
    static final String VOICE_SPECTATORS = "spectators";
    static final Map<String, String> NAMES = Map.of(
        "mcb_red", "team_red", "mcb_yellow", "team_yellow", "mcb_blue", "team_blue", "mcb_green", "team_green");

    static Map<String, String> voiceRooms() {
        var rooms = new LinkedHashMap<>(NAMES);
        rooms.put(VOICE_LOBBY, "voice_lobby");
        rooms.put(VOICE_SPECTATORS, "voice_spectators");
        return Map.copyOf(rooms);
    }

    static String name(String id) {
        return NAMES.containsKey(id) ? ArenaMessages.text(NAMES.get(id)) : id;
    }

    static List<ServerPlayer> roster(MinecraftServer server, CoreConfig config) {
        return server.getPlayerList().getPlayers().stream()
            .filter(ServerPlayer::isAlive)
            .filter(player -> player.getTeam() != null && config.teams().contains(player.getTeam().getName()))
            .toList();
    }

    static String room(Participant member, boolean spectator) {
        if (member == null) return VOICE_LOBBY;
        if (member.eliminated || spectator) return VOICE_SPECTATORS;
        return member.team.isEmpty() ? VOICE_LOBBY : member.team;
    }
}
