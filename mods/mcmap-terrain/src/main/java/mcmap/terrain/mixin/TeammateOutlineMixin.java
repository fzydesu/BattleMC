package mcmap.terrain.mixin;

import mcmap.terrain.ArenaClientHud;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
abstract class TeammateOutlineMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("RETURN"), cancellable = true)
    private void mcmap$addTeammateOutline(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (!result.getReturnValueZ() && ArenaClientHud.highlightTeammate(entity)) {
            result.setReturnValue(true);
        }
    }
}
