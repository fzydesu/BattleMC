package mcmap.terrain.mixin;

import mcmap.terrain.GroundLootDisplay;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityRenderer.class)
abstract class GroundLootRendererMixin {
    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void mcmap$cullGroundLoot(Entity entity, Frustum frustum, double x, double y, double z,
                                     CallbackInfoReturnable<Boolean> result) {
        if (!(entity instanceof Display.ItemDisplay display)) return;
        int limit = GroundLootDisplay.renderLimitSquared(display);
        if (limit == 0) return;
        if (display.distanceToSqr(x, y, z) > limit) {
            result.setReturnValue(false);
        } else if (display.noCulling) {
            // Displays generated before the datapack update have no culling bounds.
            double dx = display.getX();
            double dy = display.getY();
            double dz = display.getZ();
            if (!frustum.isVisible(new AABB(dx - 1.25, dy - 0.5, dz - 1.25, dx + 1.25, dy + 1.25, dz + 1.25))) {
                result.setReturnValue(false);
            }
        }
    }
}
