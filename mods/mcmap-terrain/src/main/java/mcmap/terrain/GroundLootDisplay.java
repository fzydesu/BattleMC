package mcmap.terrain;

import net.minecraft.network.chat.contents.LiteralContents;
import net.minecraft.world.entity.Display;

public final class GroundLootDisplay {
    private static final String PRIMARY_MARKER = "mcmap:loot";
    static final String EXTRA_MARKER = "mcmap:loot_extra";

    private GroundLootDisplay() {}

    public static boolean isPrimary(Display.ItemDisplay display) {
        return PRIMARY_MARKER.equals(marker(display));
    }

    public static int renderLimitSquared(Display.ItemDisplay display) {
        return switch (marker(display)) {
            case PRIMARY_MARKER -> 32 * 32;
            case EXTRA_MARKER -> 6 * 6;
            default -> 0;
        };
    }

    private static String marker(Display.ItemDisplay display) {
        var name = display.getCustomName();
        return name != null && name.getContents() instanceof LiteralContents literal ? literal.text() : "";
    }
}
