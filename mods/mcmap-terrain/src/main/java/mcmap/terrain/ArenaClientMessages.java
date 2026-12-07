package mcmap.terrain;

import com.google.gson.JsonObject;
import java.util.Map;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "mcmap_terrain", value = Dist.CLIENT)
public final class ArenaClientMessages {
    private static Map<String, String> applied;

    private ArenaClientMessages() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || applied == ArenaMessages.current()) {
            return;
        }
        applied = ArenaMessages.current();
        if (ModList.get().isLoaded("gd656killicon")) {
            updateBrovillePreset();
        }
    }

    private static void updateBrovillePreset() {
        try {
            var manager = Class.forName("org.mods.gd656killicon.client.config.ElementConfigManager");
            Object preset = manager.getMethod("getPreset", String.class).invoke(null, "91001");
            if (preset == null) {
                return;
            }
            var getConfig = preset.getClass().getMethod("getConfig", String.class);
            var feed = (JsonObject) getConfig.invoke(preset, "subtitle/kill_feed");
            if (feed != null) {
                for (String kind : new String[]{"normal", "headshot", "explosion", "crit", "assist"}) {
                    feed.addProperty("format_" + kind, ArenaMessages.text("gd_feed_" + kind));
                }
            }
            var honors = (JsonObject) getConfig.invoke(preset, "kill_icon/honor");
            if (honors != null) {
                for (ArenaKillIcons.Honor honor : ArenaKillIcons.Honor.values()) {
                    honors.addProperty("format_" + honor.id, ArenaMessages.text(honor.messageKey()));
                }
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.warn("Could not apply configured GD656Killicon captions", error);
        }
    }
}
