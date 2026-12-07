package mcmap.terrain;

import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

final class TaczMagazines {
    record Magazine(String ammo, int capacity) {
        int supplySize() {
            return capacity > 0 ? capacity : 60;
        }
    }

    private record Access(Method index, Method data, Method ammo, Method capacity, Method reload, Method feed) {}

    private static final Access ACCESS = findAccess();

    private TaczMagazines() {}

    static boolean isRegistered(String gunId) {
        if (ACCESS == null) {
            return false;
        }
        try {
            return ((Optional<?>) ACCESS.index().invoke(null, ResourceLocation.tryParse(gunId))).isPresent();
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.error("Could not locate TaCZ gun {}", gunId, error);
            return false;
        }
    }

    static Magazine find(String gunId) {
        if (ACCESS == null) {
            return null;
        }
        try {
            var entry = (Optional<?>) ACCESS.index().invoke(null, ResourceLocation.tryParse(gunId));
            if (entry.isEmpty()) {
                return null;
            }
            Object gun = ACCESS.data().invoke(entry.get());
            Object reload = ACCESS.reload().invoke(gun);
            Enum<?> feed = reload == null ? null : (Enum<?>) ACCESS.feed().invoke(reload);
            var ammo = (ResourceLocation) ACCESS.ammo().invoke(gun);
            int capacity = (int) ACCESS.capacity().invoke(gun);
            if (feed != null && (feed.name().equals("INVENTORY") || feed.name().equals("FUEL"))) {
                capacity = 0;
            }
            return ammo != null ? new Magazine(ammo.toString(), Math.max(0, capacity)) : null;
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.error("Could not read TaCZ magazine for {}", gunId, error);
            return null;
        }
    }

    private static Access findAccess() {
        try {
            var api = Class.forName("com.tacz.guns.api.TimelessAPI");
            var index = api.getMethod("getCommonGunIndex", ResourceLocation.class);
            var data = Class.forName("com.tacz.guns.resource.index.CommonGunIndex").getMethod("getGunData");
            var gun = data.getReturnType();
            var reload = gun.getMethod("getReloadData");
            return new Access(index, data, gun.getMethod("getAmmoId"), gun.getMethod("getAmmoAmount"),
                reload, reload.getReturnType().getMethod("getType"));
        } catch (ClassNotFoundException error) {
            return null;
        } catch (ReflectiveOperationException | LinkageError error) {
            TerrainMod.LOGGER.warn("TaCZ magazine data is unavailable", error);
            return null;
        }
    }
}
