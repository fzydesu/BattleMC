package mcmap.terrain;

import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.border.WorldBorder;

public final class ArenaClientZone {
    private static final WorldBorder DISPLAY = new WorldBorder();
    private static WeakReference<ClientLevel> level = new WeakReference<>(null);

    private ArenaClientZone() {}

    static void update(ArenaNetwork.Zone zone) {
        var current = zone.active() ? Minecraft.getInstance().level : null;
        level = new WeakReference<>(current);
        if (current != null) {
            DISPLAY.setCenter(zone.x(), zone.z());
            DISPLAY.setSize(zone.width());
        }
    }

    public static WorldBorder forRendering(ClientLevel current) {
        return level.get() == current ? DISPLAY : current.getWorldBorder();
    }
}
