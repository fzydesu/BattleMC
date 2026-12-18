package mcmap.terrain;

import net.minecraft.resources.ResourceLocation;
import java.util.UUID;
import java.util.Map;
import java.util.HashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

final class ArenaNetwork {
    private static final String VERSION = "4";
    static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        new ResourceLocation("mcmap_terrain", "controls"), () -> VERSION, VERSION::equals, VERSION::equals);

    record Roster(Map<UUID, Boolean> friendly) {
        static Roster forPlayer(GameSession game, UUID self) {
            Map<UUID, Boolean> flags = new HashMap<>();
            var p = game.participants.get(self);
            if (p != null) game.participants.forEach((id, member) -> {
                if (!id.equals(self)) flags.put(id, !p.team.isEmpty() && p.team.equals(member.team));
            });
            return new Roster(Map.copyOf(flags));
        }
    }

    record Pickup(int entityId) {}
    record Zone(boolean active, double x, double z, double width) {}

    private ArenaNetwork() {}

    static void register() {
        CHANNEL.messageBuilder(Roster.class, 2, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((roster, buf) -> {
                buf.writeVarInt(roster.friendly().size());
                roster.friendly().forEach((id, flag) -> buf.writeUUID(id).writeBoolean(flag));
            })
            .decoder(buf -> {
                int count = buf.readVarInt();
                if (count < 0 || count > 65535) throw new IllegalArgumentException("Invalid roster size");
                Map<UUID, Boolean> flags = new HashMap<>();
                for (int i = 0; i < count; i++) flags.put(buf.readUUID(), buf.readBoolean());
                return new Roster(Map.copyOf(flags));
            })
            .consumerMainThread((roster, supplier) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ArenaClientHud.roster(roster))).add();
        CHANNEL.messageBuilder(Pickup.class, 0, NetworkDirection.PLAY_TO_SERVER)
            .encoder((pickup, buffer) -> buffer.writeVarInt(pickup.entityId()))
            .decoder(buffer -> new Pickup(buffer.readVarInt()))
            .consumerMainThread((pickup, supplier) -> {
                var player = supplier.get().getSender();
                if (player != null) LootPickup.takeNearby(player, pickup.entityId());
            }).add();
        CHANNEL.messageBuilder(Zone.class, 1, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((zone, buffer) -> {
                buffer.writeBoolean(zone.active());
                if (zone.active()) {
                    buffer.writeDouble(zone.x());
                    buffer.writeDouble(zone.z());
                    buffer.writeDouble(zone.width());
                }
            })
            .decoder(buffer -> buffer.readBoolean()
                ? new Zone(true, buffer.readDouble(), buffer.readDouble(), buffer.readDouble())
                : new Zone(false, 0, 0, 0))
            .consumerMainThread((zone, supplier) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ArenaClientZone.update(zone))).add();
    }

    static void sendRoster(ServerPlayer player, GameSession game) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
            game == null ? new Roster(Map.of()) : Roster.forPlayer(game, player.getUUID()));
    }

    static void sendZone(ServerPlayer player, WorldBorder border) {
        var zone = border == null ? new Zone(false, 0, 0, 0)
            : new Zone(true, border.getCenterX(), border.getCenterZ(), border.getSize());
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), zone);
    }
}
