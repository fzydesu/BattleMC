package mcmap.terrain;

import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.border.WorldBorder;

public final class ArenaClientZone {
    // This border is used exclusively by the renderer. Never mutate the world's actual border.
    private static final class DisplayBorder extends WorldBorder {
        private double depth;
        @Override public double getMinZ() { return getCenterZ() - depth / 2; }
        @Override public double getMaxZ() { return getCenterZ() + depth / 2; }
    }

    private static final DisplayBorder DISPLAY = new DisplayBorder();
    private static WeakReference<ClientLevel> level = new WeakReference<>(null);

    private ArenaClientZone() {}

    static void update(ArenaNetwork.Zone zone) {
        var current = zone.active() ? Minecraft.getInstance().level : null;
        level = new WeakReference<>(current);
        if (current != null) {
            DISPLAY.depth = zone.depth();
            DISPLAY.setCenter(zone.x(), zone.z());
            DISPLAY.setSize(zone.width());
        }
    }

    public static WorldBorder forRendering(ClientLevel current) {
        return level.get() == current ? DISPLAY : current.getWorldBorder();
    }
}
