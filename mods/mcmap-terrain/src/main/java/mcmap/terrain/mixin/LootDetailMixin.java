package mcmap.terrain.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import mcmap.terrain.GroundLootDisplay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// The datapack lays each primary item flat (+90 degrees around X).
// Far from pickup range draw a depth-tested diamond in that same local XY plane.
@Mixin(DisplayRenderer.ItemDisplayRenderer.class)
abstract class LootDetailMixin {
    @Inject(method = "renderInner(Lnet/minecraft/world/entity/Display$ItemDisplay;Lnet/minecraft/world/entity/Display$ItemDisplay$ItemRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V",
            at = @At("HEAD"), cancellable = true)
    private void mcmap$lowDetail(Display.ItemDisplay display, Display.ItemDisplay.ItemRenderState state,
            PoseStack pose, MultiBufferSource buffers, int light, float tick, CallbackInfo callback) {
        if (!GroundLootDisplay.isPrimary(display)
                || display.position().distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()) <= 36) return;
        var vertices = buffers.getBuffer(RenderType.debugQuads());
        var matrix = pose.last().pose();
        vertices.vertex(matrix, -.28f, 0, 0).color(255, 189, 56, 215).endVertex();
        vertices.vertex(matrix, 0, .28f, 0).color(255, 240, 164, 230).endVertex();
        vertices.vertex(matrix, .28f, 0, 0).color(255, 189, 56, 215).endVertex();
        vertices.vertex(matrix, 0, -.28f, 0).color(255, 240, 164, 230).endVertex();
        callback.cancel();
    }
}
