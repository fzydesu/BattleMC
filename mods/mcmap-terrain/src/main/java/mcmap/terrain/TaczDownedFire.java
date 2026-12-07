package mcmap.terrain;

import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;

final class TaczDownedFire {
    private TaczDownedFire() {}

    static void register() {
        if (!ModList.get().isLoaded("tacz")) {
            return;
        }
        try {
            for (String name : new String[]{"GunShootEvent", "GunFireEvent"}) {
                var type = Class.forName("com.tacz.guns.api.event.common." + name).asSubclass(Event.class);
                var getShooter = type.getMethod("getShooter");
                MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, type, event -> {
                    try {
                        if (event.isCancelable() && getShooter.invoke(event) instanceof ServerPlayer player
                                && TerrainMod.isDowned(player)) {
                            event.setCanceled(true);
                        }
                    } catch (ReflectiveOperationException error) {
                        throw new IllegalStateException("Cannot inspect TaCZ shooter", error);
                    }
                });
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.warn("Could not register TaCZ round combat rules", error);
        }
    }
}
