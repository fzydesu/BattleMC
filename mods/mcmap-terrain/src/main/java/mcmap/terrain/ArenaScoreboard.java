package mcmap.terrain;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetScorePacket;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

final class ArenaScoreboard {
    static final String OBJECTIVE = "mcb_round_kills";
    private record Viewer(ServerGamePacketListenerImpl connection, int slot, Map<String, Integer> scores) {}

    private final GameSession game;
    ArenaScoreboard(GameSession game) { this.game = game; }

    private final Objective objective = new Scoreboard().addObjective(OBJECTIVE, ObjectiveCriteria.DUMMY,
        Component.literal(ArenaMessages.text("round_sidebar_title")), ObjectiveCriteria.RenderType.INTEGER);
    private final Map<UUID, Viewer> viewers = new HashMap<>();

    void show(ServerPlayer player, Map<String, Integer> scores) {
        String title = ArenaMessages.text("round_sidebar_title");
        if (!title.equals(objective.getDisplayName().getString())) {
            objective.setDisplayName(Component.literal(title));
            var update = new ClientboundSetObjectivePacket(objective, 2);
            viewers.values().forEach(viewer -> viewer.connection().send(update));
        }
        Viewer previous = viewers.get(player.getUUID());
        if (previous != null && previous.connection() != player.connection) {
            previous = null;
        }
        int slot = sidebarSlot(player);
        if (previous == null) {
            ArenaNetwork.sendRoster(player, game);
            player.connection.send(new ClientboundSetObjectivePacket(objective, 0));
        } else if (previous.slot() != slot) {
            restoreSlot(player, previous.slot());
        }
        if (previous == null || previous.slot() != slot) {
            player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, objective));
        }
        Map<String, Integer> oldScores = previous == null ? Map.of() : previous.scores();
        if (oldScores.equals(scores) && previous != null && previous.slot() == slot) {
            return;
        }
        for (String name : oldScores.keySet()) {
            if (!scores.containsKey(name)) {
                player.connection.send(new ClientboundSetScorePacket(ServerScoreboard.Method.REMOVE, objective.getName(), name, 0));
            }
        }
        scores.forEach((name, kills) -> {
            if (!kills.equals(oldScores.get(name))) {
                player.connection.send(new ClientboundSetScorePacket(ServerScoreboard.Method.CHANGE, objective.getName(), name, kills));
            }
        });
        viewers.put(player.getUUID(), new Viewer(player.connection, slot, scores));
    }

    void hide(ServerPlayer player) {
        Viewer viewer = viewers.remove(player.getUUID());
        if (viewer != null && viewer.connection() == player.connection) {
            ArenaNetwork.sendRoster(player, null);
            player.connection.send(new ClientboundSetObjectivePacket(objective, 1));
            restoreSlot(player, viewer.slot());
        }
    }

    void clear() {
        viewers.clear();
    }

    private static int sidebarSlot(ServerPlayer player) {
        var team = player.getTeam();
        int color = team == null ? -1 : team.getColor().getId();
        return color < 0 ? Scoreboard.DISPLAY_SLOT_SIDEBAR : Scoreboard.DISPLAY_SLOT_TEAMS_SIDEBAR_START + color;
    }

    private static void restoreSlot(ServerPlayer player, int slot) {
        Objective original = player.getScoreboard().getDisplayObjective(slot);
        player.connection.send(new ClientboundSetDisplayObjectivePacket(slot, original));
    }
}
