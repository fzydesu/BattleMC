package mcmap.terrain.mixin;

import mcmap.terrain.ArenaClientControls;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class NearbyPickupMixin {
    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void mcmap$pickupWithUseKey(CallbackInfo info) {
        if (ArenaClientControls.tryUseKey()) info.cancel();
    }
}
