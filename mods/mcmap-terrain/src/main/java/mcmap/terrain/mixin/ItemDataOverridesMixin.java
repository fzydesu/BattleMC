package mcmap.terrain.mixin;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.util.Map;
import mcmap.terrain.ArenaItemConfig;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tacz.guns.util.ResourceScanner", remap = false)
abstract class ItemDataOverridesMixin {
    @Inject(method = "scanDirectory(Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/resources/FileToIdConverter;Lcom/google/gson/Gson;)Ljava/util/Map;",
        at = @At("RETURN"), remap = false)
    private static void mcmap$applyItemOverrides(ResourceManager resources, FileToIdConverter converter, Gson gson,
            CallbackInfoReturnable<Map<ResourceLocation, JsonElement>> result) {
        ArenaItemConfig.apply(converter, result.getReturnValue());
    }
}
