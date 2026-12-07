package mcmap.terrain;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

final class ArenaDowned {
    static final int BLEED_TICKS = 25 * 20;
    static final int RESCUE_TICKS = 4 * 20;
    static final double RESCUE_RANGE_SQUARED = 9;
    private static final AttributeModifier CRAWL_SPEED = new AttributeModifier(
        UUID.fromString("eb79a67c-0dfc-4cc9-a2d9-869399c3fc49"), "Broville downed speed",
        -0.8, AttributeModifier.Operation.MULTIPLY_TOTAL);

    boolean used;
    int deadline;
    UUID attacker;
    double distance;
    UUID rescuer;
    int rescueProgress;

    boolean active() {
        return deadline > 0;
    }

    void start(int now, UUID attacker, double distance) {
        used = true;
        deadline = now + BLEED_TICKS;
        this.attacker = attacker;
        this.distance = distance;
    }

    void resetRescue() {
        rescuer = null;
        rescueProgress = 0;
    }

    void recover(ServerPlayer player) {
        clearPose(player);
        deadline = 0;
        attacker = null;
        resetRescue();
    }

    static void applyPose(ServerPlayer player) {
        player.setForcedPose(Pose.SWIMMING);
        player.setSprinting(false);
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && !speed.hasModifier(CRAWL_SPEED)) {
            speed.addTransientModifier(CRAWL_SPEED);
        }
    }

    static void clearPose(ServerPlayer player) {
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.hasModifier(CRAWL_SPEED)) {
            speed.removeModifier(CRAWL_SPEED.getId());
            if (player.getForcedPose() == Pose.SWIMMING) {
                player.setForcedPose(null);
            }
        }
    }

    void save(CompoundTag row) {
        row.putBoolean("DownUsed", used);
        row.putInt("DownDeadline", deadline);
        if (attacker != null) {
            row.putUUID("DownAttacker", attacker);
            row.putDouble("DownDistance", distance);
        }
    }

    void load(CompoundTag row) {
        used = row.getBoolean("DownUsed");
        deadline = row.getInt("DownDeadline");
        attacker = row.hasUUID("DownAttacker") ? row.getUUID("DownAttacker") : null;
        distance = row.getDouble("DownDistance");
    }
}
