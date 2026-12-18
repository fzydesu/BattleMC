package mcmap.terrain;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** Player lifecycle that survives the end of an individual session. */
final class PlayerManager {
    private final Set<UUID> pendingReturn = new LinkedHashSet<>();

    void admit(ServerPlayer player) {
        pendingReturn.remove(player.getUUID());
        clearInventory(player);
        ArenaHealth.enter(player);
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
    }

    void defer(UUID id) {
        pendingReturn.add(id);
    }

    boolean tick(ServerLevel level) {
        int before = pendingReturn.size();
        if (!pendingReturn.isEmpty()) {
            var players = level.getServer().getPlayerList();
            for (ServerPlayer player : List.copyOf(players.getPlayers())) {
                if (pendingReturn.contains(player.getUUID()) && hasPlayConnection(player)) {
                    player = respawnIfNeeded(player);
                    if (!player.isAlive()) {
                        continue;
                    }
                    returnAfterMatch(level, player, ArenaMessages.text("round_over"));
                    pendingReturn.remove(player.getUUID());
                }
            }
        }
        return pendingReturn.size() != before;
    }

    void save(CompoundTag root) {
        ListTag returning = new ListTag();
        pendingReturn.forEach(id -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("Player", id);
            returning.add(row);
        });
        root.put("PendingReturn", returning);
    }

    void load(CompoundTag root) {
        for (Tag entry : root.getList("PendingReturn", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            pendingReturn.add(row.getUUID("Player"));
        }
    }

    static boolean hasPlayConnection(ServerPlayer player) {
        return player != null && player.connection != null && player.connection.player == player
            && player.connection.isAcceptingMessages();
    }

    static ServerPlayer respawnIfNeeded(ServerPlayer player) {
        if (player.isDeadOrDying()) {
            var connection = player.connection;
            // The vanilla handler also replaces the connection's player reference used on logout.
            connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            return connection.player;
        }
        return player;
    }

    private static void sendToLobby(ServerLevel level, ServerPlayer player) {
        player.setCamera(player);
        var worldData = level.getLevelData();
        var spawn = new BlockPos(worldData.getXSpawn(), worldData.getYSpawn(), worldData.getZSpawn());
        EntityDimensions body = player.getDimensions(Pose.STANDING);
        Vec3 destination = ArenaPositions.findLobbyFloor(level, spawn, body);
        if (destination == null) {
            destination = ArenaPositions.findLobbyFloor(level, ArenaLobby.START_SIGN, body);
        }
        player.setGameMode(GameType.ADVENTURE);
        if (destination != null) {
            player.teleportTo(level, destination.x, destination.y, destination.z, worldData.getSpawnAngle(), 0);
            player.setDeltaMovement(Vec3.ZERO);
            player.hurtMarked = true;
            player.fallDistance = 0;
        } else {
            player.sendSystemMessage(Component.literal(ArenaMessages.text("round_lobby_spawn_missing")));
        }
        ArenaNetwork.sendZone(player, null);
    }

    static void clearInventory(ServerPlayer player) {
        var inventory = player.getInventory();
        inventory.clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        // Closing a crafting menu returns its inputs, so clear again after closing.
        player.closeContainer();
        inventory.clearContent();
        player.inventoryMenu.broadcastChanges();
    }

    static void returnAfterMatch(ServerLevel level, ServerPlayer player, String result) {
        ArenaDowned.clearPose(player);
        clearInventory(player);
        ArenaHealth.leave(player);
        sendToLobby(level, player);
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
        player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(result)));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(ArenaMessages.text("round_result_title"))));
        player.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.MASTER, 0.65f, 1.0f);
    }

}
