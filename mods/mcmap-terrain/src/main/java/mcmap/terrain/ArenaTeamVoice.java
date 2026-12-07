package mcmap.terrain;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.CreateGroupEvent;
import de.maxhenkel.voicechat.api.events.EntitySoundPacketEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.LeaveGroupEvent;
import de.maxhenkel.voicechat.api.events.LocationalSoundPacketEvent;
import de.maxhenkel.voicechat.api.events.SoundPacketEvent;
import de.maxhenkel.voicechat.api.events.StaticSoundPacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

@ForgeVoicechatPlugin
public final class ArenaTeamVoice implements VoicechatPlugin {
    private static final Map<String, String> ROOM_NAMES = Map.of(
        "mcb_red", "team_red", "mcb_yellow", "team_yellow", "mcb_blue", "team_blue", "mcb_green", "team_green",
        ArenaMatch.VOICE_LOBBY, "voice_lobby", ArenaMatch.VOICE_SPECTATORS, "voice_spectators");

    private volatile VoicechatServerApi startedApi;
    private volatile Map<UUID, Group> assignedRooms = Map.of();
    private volatile boolean managing;
    private VoicechatServerApi roomApi;
    private Map<String, Group> rooms = Map.of();

    @Override
    public String getPluginId() {
        return "mcmap_terrain";
    }

    @Override
    public void initialize(VoicechatApi api) {
        MinecraftForge.EVENT_BUS.addListener(this::tick);
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(VoicechatServerStartedEvent.class, event -> startedApi = event.getVoicechat());
        registration.registerEvent(VoicechatServerStoppedEvent.class, event -> {
            managing = false;
            startedApi = null;
            assignedRooms = Map.of();
        });
        registration.registerEvent(CreateGroupEvent.class, event -> {
            if (managing && event.getConnection() != null) {
                event.cancel();
            }
        });
        registration.registerEvent(LeaveGroupEvent.class, event -> {
            if (managing) {
                event.cancel();
            }
        });
        registration.registerEvent(JoinGroupEvent.class, event -> {
            if (managing && !sameGroup(groupFor(assignedRooms, event.getConnection()), event.getGroup())) {
                event.cancel();
            }
        });
        registration.registerEvent(StaticSoundPacketEvent.class, this::filterSound);
        registration.registerEvent(EntitySoundPacketEvent.class, this::filterSound);
        registration.registerEvent(LocationalSoundPacketEvent.class, this::filterSound);
    }

    private void tick(TickEvent.ServerTickEvent event) {
        var api = startedApi;
        var server = event.getServer();
        if (event.phase != TickEvent.Phase.END || api == null || !server.isDedicatedServer()) {
            return;
        }
        managing = true;
        if (api != roomApi) {
            var newRooms = new HashMap<String, Group>();
            ROOM_NAMES.forEach((key, message) -> newRooms.put(key, api.groupBuilder()
                .setName(ArenaMessages.text(message))
                .setType(Group.Type.ISOLATED)
                .setPersistent(true)
                .setHidden(true)
                .build()));
            roomApi = api;
            rooms = Map.copyOf(newRooms);
            TerrainMod.LOGGER.info("BattleMC team voice initialized with {} isolated rooms", rooms.size());
        }
        var match = ArenaMatch.get(server.overworld());
        var assignments = new HashMap<UUID, Group>();
        for (var player : server.getPlayerList().getPlayers()) {
            assignments.put(player.getUUID(), rooms.getOrDefault(match.voiceRoom(player), rooms.get(ArenaMatch.VOICE_LOBBY)));
        }
        assignedRooms = Map.copyOf(assignments);
        assignments.forEach((player, room) -> {
            var connection = api.getConnectionOf(player);
            if (connection != null && connection.isInstalled() && !sameGroup(room, connection.getGroup())) {
                connection.setGroup(room);
            }
        });
    }

    private void filterSound(SoundPacketEvent<?> event) {
        if (managing) {
            var assignments = assignedRooms;
            if (!SoundPacketEvent.SOURCE_GROUP.equals(event.getSource())
                    || !sameGroup(groupFor(assignments, event.getSenderConnection()), groupFor(assignments, event.getReceiverConnection()))) {
                event.cancel();
            }
        }
    }

    private static Group groupFor(Map<UUID, Group> assignments, VoicechatConnection connection) {
        return connection == null ? null : assignments.get(connection.getPlayer().getUuid());
    }

    private static boolean sameGroup(Group first, Group second) {
        return first != null && second != null && first.getId().equals(second.getId());
    }
}
