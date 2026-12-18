package mcmap.terrain.mixin;

import com.mojang.authlib.GameProfile;
import java.net.SocketAddress;
import mcmap.terrain.PlayerRooms;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerList.class)
abstract class RoomAccessMixin {
    @Inject(method = "canPlayerLogin", at = @At("HEAD"), cancellable = true)
    private void mcmap$checkInvite(SocketAddress address, GameProfile profile, CallbackInfoReturnable<Component> result) {
        if (!PlayerRooms.invited(((PlayerList)(Object)this).getServer(), profile.getName())) {
            result.setReturnValue(Component.literal("请让房主先使用 /mcmap room invite 玩家名"));
        }
    }
}
