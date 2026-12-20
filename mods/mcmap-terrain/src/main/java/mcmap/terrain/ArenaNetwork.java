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
    private static final String VERSION = "6";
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
    record Zone(boolean active, double x, double z, double width, double depth) {
        Zone(boolean active, double x, double z, double width) {
            this(active, x, z, width, width);
        }

        static Zone fixed(ArenaTerrain.Bounds bounds) {
            return new Zone(true, bounds.centerX(), bounds.centerZ(),
                bounds.maxX() - bounds.minX() + 1, bounds.maxZ() - bounds.minZ() + 1);
        }
    }

    private ArenaNetwork() {}

    static void register() {
        CHANNEL.messageBuilder(LobbyPanel.Request.class, 3, NetworkDirection.PLAY_TO_SERVER)
            .encoder((r,b) -> b.writeEnum(r.action()).writeUtf(r.name(),16))
            .decoder(b -> new LobbyPanel.Request(b.readEnum(LobbyPanel.Action.class),b.readUtf(16)))
            .consumerMainThread((r,ctx) -> {
                var player = ctx.get().getSender();
                if (player != null) LobbyPanel.handle(player,r,false);
            }).add();
        CHANNEL.messageBuilder(LobbyPanel.State.class, 4, NetworkDirection.PLAY_TO_CLIENT)
            .encoder((s,b) -> {
                b.writeBoolean(s.open()); b.writeBoolean(s.picker()); b.writeBoolean(s.manager()); b.writeBoolean(s.host());
                b.writeBoolean(s.active()); b.writeBoolean(s.pending()); b.writeBoolean(s.solo());
                b.writeBoolean(s.busy()); b.writeUtf(s.mode()); b.writeUtf(s.map()); b.writeUtf(s.phase());
                b.writeUtf(s.team()); b.writeUtf(s.notice());
            })
            .decoder(b -> new LobbyPanel.State(b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readBoolean(),
                b.readBoolean(),b.readBoolean(),b.readBoolean(),b.readUtf(),b.readUtf(),b.readUtf(),b.readUtf(),b.readUtf()))
            .consumerMainThread((s,ctx) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> LobbyScreen.accept(s))).add();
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
                    // Keep the existing square border packet unchanged.
                    if (zone.depth() != zone.width()) buffer.writeDouble(zone.depth());
                }
            })
            .decoder(buffer -> {
                if (!buffer.readBoolean()) return new Zone(false, 0, 0, 0);
                double x = buffer.readDouble(), z = buffer.readDouble(), width = buffer.readDouble();
                return new Zone(true, x, z, width, buffer.isReadable() ? buffer.readDouble() : width);
            })
            .consumerMainThread((zone, supplier) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ArenaClientZone.update(zone))).add();
    }

    static void sendRoster(ServerPlayer player, GameSession game) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
            game == null ? new Roster(Map.of()) : Roster.forPlayer(game, player.getUUID()));
    }

    static void sendArena(ServerPlayer player, ArenaTerrain.Bounds bounds) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), Zone.fixed(bounds));
    }

    static void sendZone(ServerPlayer player, WorldBorder border) {
        var zone = border == null ? new Zone(false, 0, 0, 0)
            : new Zone(true, border.getCenterX(), border.getCenterZ(), border.getSize());
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), zone);
    }
}
