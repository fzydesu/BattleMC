package mcmap.terrain.mixin;

import mcmap.terrain.TerrainMod;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({ItemFrame.class, AbstractMinecart.class, Boat.class})
abstract class LootEntityMixin {
    @Inject(method = "hurt", at = @At("HEAD"), cancellable = true)
    private void mcmapProtectLootEntity(DamageSource source, float amount, CallbackInfoReturnable<Boolean> result) {
        if (TerrainMod.isProtectedLootEntity((Entity) (Object) this)) {
            result.setReturnValue(false);
        }
    }
}
