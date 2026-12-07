package mcmap.terrain;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.network.NetworkHooks;

final class ArenaKillIcons {
    private static final String MOD_ID = "gd656killicon";
    private static final String VERSION = "1.3.2-1.20.1-forge";
    private static final String PACKAGE = "org.mods.gd656killicon.";
    private static final ResourceLocation CHANNEL = ResourceLocation.tryBuild(MOD_ID, "main");

    private record Transport(Constructor<?> newPacket, Method sendToPlayer) {}

    private static Transport transport;

    enum Honor {
        KILL_LEADER("mcmap_kill_leader"),
        FIRST_KILL("mcmap_first_kill"),
        LONGEST_KILL("mcmap_longest_kill");

        final String id;

        Honor(String id) {
            this.id = id;
        }

        String messageKey() {
            return "gd_honor_" + id.substring("mcmap_".length());
        }
    }

    private ArenaKillIcons() {}

    static void setup(FMLCommonSetupEvent event) {
        ModList.get().getModContainerById(MOD_ID).ifPresent(mod -> {
            if (VERSION.equals(mod.getModInfo().getVersion().toString())) {
                event.enqueueWork(ArenaKillIcons::register);
            }
        });
    }

    private static void register() {
        // GD656 1.3.2 exposes these classes in its release JAR. Keep the integration optional.
        try {
            Class<?> condition = Class.forName(PACKAGE + "common.honor.ConditionType");
            Class<?> definition = Class.forName(PACKAGE + "common.honor.HonorDefinition");
            Class<?> registry = Class.forName(PACKAGE + "common.honor.HonorRegistry");
            Class<?> packet = Class.forName(PACKAGE + "network.packet.HonorPacket");
            Class<?> network = Class.forName(PACKAGE + "network.NetworkHandler");
            var sender = new Transport(packet.getConstructor(String.class),
                network.getMethod("sendToPlayer", Object.class, ServerPlayer.class));
            var create = definition.getConstructor(String.class, condition, String.class,
                String.class, String.class, String.class, int.class);
            Object manual = condition.getField("CONDITIONAL").get(null);
            Method register = registry.getMethod("register", definition);
            for (Honor honor : Honor.values()) {
                // An empty predicate never awards these outside the match's settlement.
                register.invoke(null, create.newInstance(honor.id, manual, "",
                    ArenaMessages.text(honor.messageKey()), ArenaMessages.text(honor.messageKey() + "_desc"), null, 1));
            }
            transport = sender;
            TerrainMod.LOGGER.info("Registered BattleMC round honors for GD656Killicon {}", VERSION);
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.warn("Could not register GD656Killicon round honors", error);
        }
    }

    static void show(ServerPlayer player, Honor honor) {
        Transport sender = transport;
        if (sender == null || player.connection == null) {
            return;
        }
        var connection = player.connection.connection;
        if (!connection.isMemoryConnection()) {
            var remote = NetworkHooks.getConnectionData(connection);
            if (remote == null || !remote.getChannels().containsKey(CHANNEL)
                    || !remote.getModList().contains("mcmap_terrain")) {
                return;
            }
        }
        try {
            sender.sendToPlayer().invoke(null, sender.newPacket().newInstance(honor.id), player);
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.warn("Could not deliver GD656Killicon honor {}", honor.id, error);
        }
    }
}
