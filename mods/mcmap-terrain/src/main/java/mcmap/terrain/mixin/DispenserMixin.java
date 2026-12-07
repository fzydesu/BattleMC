package mcmap.terrain.mixin;

import mcmap.terrain.TerrainMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({DispenserBlock.class, DropperBlock.class})
abstract class DispenserMixin {
    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void mcmapStopOriginalDispenser(ServerLevel level, BlockPos pos, CallbackInfo callback) {
        if (TerrainMod.denyDispensing(level, pos)) {
            callback.cancel();
        }
    }
}
