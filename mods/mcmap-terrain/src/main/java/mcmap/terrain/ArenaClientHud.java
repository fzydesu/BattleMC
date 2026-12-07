package mcmap.terrain;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "mcmap_terrain", value = Dist.CLIENT)
public final class ArenaClientHud {
    private static final int MAX_ROWS = 4;
    private static List<Display.ItemDisplay> nearby = List.of();
    private static Display.ItemDisplay selection;
    private static LocalPlayer lastPlayer;

    private ArenaClientHud() {}

    public static boolean highlightTeammate(Entity entity) {
        var player = Minecraft.getInstance().player;
        return inMatch(player) && entity instanceof Player teammate && teammate != player && teammate.isAlive()
            && !teammate.isSpectator() && player.getTeam() != null && player.getTeam() == teammate.getTeam();
    }

    static boolean inMatch(LocalPlayer player) {
        return player != null && !player.isSpectator() && player.getScoreboard().getObjective(ArenaScoreboard.OBJECTIVE) != null;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var player = Minecraft.getInstance().player;
        boolean changedPlayer = player != lastPlayer;
        if (changedPlayer || !inMatch(player)) {
            nearby = List.of();
            selection = null;
            lastPlayer = player;
        }
        if (inMatch(player) && (player.tickCount % 4 == 0 || changedPlayer)) {
            nearby = LootPickup.nearby(player);
            if (selection != null && !nearby.contains(selection)) selection = null;
        }
    }

    static boolean cycleLoot(int direction) {
        if (nearby.size() < 2) return false;
        selection = nearby.get(Math.floorMod(selectedIndex() + direction, nearby.size()));
        return true;
    }

    static Display.ItemDisplay selectedLoot(LocalPlayer player) {
        if (lastPlayer != player || nearby.isEmpty()) {
            var current = LootPickup.nearby(player);
            return current.isEmpty() ? null : current.get(0);
        }
        return nearby.get(selectedIndex());
    }

    private static int selectedIndex() {
        return selection == null ? 0 : Math.max(0, nearby.indexOf(selection));
    }

    @Mod.EventBusSubscriber(modid = "mcmap_terrain", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Overlays {
        @SubscribeEvent
        public static void register(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("round_controls", (forge, graphics, partialTick, width, height) -> {
                var mc = Minecraft.getInstance();
                if (!mc.options.hideGui && mc.screen == null && inMatch(mc.player)) {
                    renderLoot(graphics, width, height);
                }
            });
        }
    }

    private static void renderLoot(GuiGraphics gui, int screenWidth, int screenHeight) {
        if (nearby.isEmpty()) {
            return;
        }
        var mc = Minecraft.getInstance();
        int selected = selectedIndex();
        int start = (selected / MAX_ROWS) * MAX_ROWS;
        int end = Math.min(start + MAX_ROWS, nearby.size());
        int x = screenWidth / 2 + 56;
        int y = Math.max(0, Math.min(screenHeight / 2 + 11, screenHeight - 37 - (end - start) * 21));
        int width = Math.min(180, screenWidth - x - 6);
        if (width < 45) {
            return;
        }
        gui.fill(x, y, x + width, y + 16, 0xED171C20);
        gui.fill(x, y, x + 2, y + 16, 0xFFF0C365);
        String title = ArenaClientControls.heldUseHasPriority(mc.player)
            ? ArenaMessages.text("loot_nearby_interact_only")
            : ArenaMessages.text("loot_nearby_key", mc.options.keyUse.getTranslatedKeyMessage().getString());
        gui.drawString(mc.font, mc.font.plainSubstrByWidth(title, width - 12), x + 6, y + 4, 0xFFF5D590);
        y += 17;
        for (int index = start; index < end; index++) {
            ItemStack stack = nearby.get(index).getSlot(0).get();
            boolean highlighted = index == selected;
            gui.fill(x, y, x + width, y + 20, highlighted ? 0xEF403622 : 0xDB171C20);
            if (highlighted) gui.fill(x, y, x + 2, y + 20, 0xFFF0C365);
            String label = stack.getHoverName().getString();
            if (stack.getCount() > 1) {
                label += " ×" + stack.getCount();
            }
            gui.drawString(mc.font, mc.font.plainSubstrByWidth(label, width - 12), x + 6, y + 6, 0xFFF1F2F4);
            y += 21;
        }
        if (nearby.size() > 1) {
            gui.fill(x, y, x + width, y + 14, 0xED171C20);
            String hint = ArenaMessages.text("loot_cycle_key", selected + 1, nearby.size());
            gui.drawString(mc.font, mc.font.plainSubstrByWidth(hint, width - 12), x + 6, y + 3, 0xFFF5D590);
        }
    }
}
