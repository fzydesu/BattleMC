package mcmap.terrain.mixin;

import mcmap.terrain.ArenaClientZone;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LevelRenderer.class)
abstract class ZoneRendererMixin {
    @Redirect(method = "renderWorldBorder", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;getWorldBorder()Lnet/minecraft/world/level/border/WorldBorder;"))
    private WorldBorder mcmap$renderArenaZone(ClientLevel level) {
        return ArenaClientZone.forRendering(level);
    }
}
