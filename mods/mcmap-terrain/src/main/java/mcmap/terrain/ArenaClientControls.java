package mcmap.terrain;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = "mcmap_terrain", value = Dist.CLIENT)
public final class ArenaClientControls {
    private static boolean pickedThisPress;

    private ArenaClientControls() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        var mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.END && mc.player != null && LobbyScreen.KEY.consumeClick() && mc.screen == null)
            LobbyScreen.send(LobbyPanel.Action.OPEN,"");
        if (event.phase == TickEvent.Phase.START && !Minecraft.getInstance().options.keyUse.isDown()) {
            pickedThisPress = false;
        }
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        var mc = Minecraft.getInstance();
        if (mc.screen == null && !mc.options.hideGui && ArenaClientHud.inMatch(mc.player) && Screen.hasAltDown()
                && event.getScrollDelta() != 0 && ArenaClientHud.cycleLoot(event.getScrollDelta() > 0 ? -1 : 1)) {
            event.setCanceled(true);
        }
    }

    public static boolean tryUseKey() {
        var player = Minecraft.getInstance().player;
        if (player != null && heldUseHasPriority(player)) return false;
        if (pickedThisPress) return true;
        pickedThisPress = tryPickup(true);
        return pickedThisPress;
    }

    static boolean heldUseHasPriority(Player player) {
        return LootPickup.useBeforePickup(player.getMainHandItem()) || LootPickup.useBeforePickup(player.getOffhandItem());
    }

    public static boolean tryInteractKey(int key, int scanCode) {
        var mc = Minecraft.getInstance();
        if (InputConstants.isKeyDown(mc.getWindow().getWindow(), GLFW.GLFW_KEY_F3)) return false;
        if (key != GLFW.GLFW_KEY_F) {
            var pressed = InputConstants.getKey(key, scanCode);
            boolean interact = false;
            for (var binding : mc.options.keyMappings) {
                if (binding.getName().equals("key.tacz.interact.desc")) {
                    interact = binding.isActiveAndMatches(pressed);
                    break;
                }
            }
            if (!interact) return false;
        }
        return tryPickup(false);
    }

    private static boolean tryPickup(boolean respectBlockInteraction) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (!ArenaClientHud.inMatch(player) || mc.screen != null || mc.getOverlay() != null || player.isShiftKeyDown()) return false;
        if (respectBlockInteraction && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            var state = player.level().getBlockState(hit.getBlockPos());
            var block = state.getBlock();
            if (state.getMenuProvider(player.level(), hit.getBlockPos()) != null || block instanceof DoorBlock
                    || block instanceof TrapDoorBlock || block instanceof ButtonBlock || block instanceof LeverBlock) return false;
        }
        var selected = ArenaClientHud.selectedLoot(player);
        if (selected == null) return false;
        ArenaNetwork.CHANNEL.sendToServer(new ArenaNetwork.Pickup(selected.getId()));
        return true;
    }
}
