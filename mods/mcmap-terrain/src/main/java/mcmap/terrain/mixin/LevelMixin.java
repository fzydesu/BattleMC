package mcmap.terrain.mixin;

import mcmap.terrain.TerrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
abstract class LevelMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
        at = @At("HEAD"), cancellable = true)
    private void mcmapCaptureBlock(BlockPos pos, BlockState next, int flags, int recursionLeft,
                                   CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof ServerLevel level && TerrainMod.beforeBlockChange(level, pos, next)) {
            result.setReturnValue(false);
        }
    }

    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
        at = @At("HEAD"), cancellable = true)
    private void mcmapProtectContainer(BlockPos pos, boolean drop, Entity breaker, int recursionLeft,
                                       CallbackInfoReturnable<Boolean> result) {
        if ((Object) this instanceof ServerLevel level && TerrainMod.denyDestruction(level, pos)) {
            result.setReturnValue(false);
        }
    }
}
