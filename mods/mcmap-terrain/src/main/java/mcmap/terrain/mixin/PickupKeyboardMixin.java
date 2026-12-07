package mcmap.terrain.mixin;

import mcmap.terrain.ArenaClientControls;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class PickupKeyboardMixin {
    @Unique private int mcmap$pickupKey = GLFW.GLFW_KEY_UNKNOWN;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void mcmap$pickupWithKeyboard(long window, int key, int scanCode, int action, int modifiers, CallbackInfo info) {
        if (window != Minecraft.getInstance().getWindow().getWindow()) return;
        if (action == GLFW.GLFW_PRESS && ArenaClientControls.tryInteractKey(key, scanCode)) {
            mcmap$pickupKey = key;
            info.cancel();
        } else if (key == mcmap$pickupKey) {
            if (action == GLFW.GLFW_REPEAT) info.cancel();
            else if (action == GLFW.GLFW_RELEASE) mcmap$pickupKey = GLFW.GLFW_KEY_UNKNOWN;
        }
    }
}
