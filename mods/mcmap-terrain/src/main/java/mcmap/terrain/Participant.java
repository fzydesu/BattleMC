package mcmap.terrain;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.phys.Vec3;

final class Participant {
    final String team;
    String name;
    int kills;
    final ArenaDowned downed = new ArenaDowned();
    boolean eliminated;
    boolean entered;
    boolean airborne;
    int offlineTicks;
    int respawnAt = -1;
    Vec3 deathPosition;
    ServerPlayer hudPlayer;
    ServerPlayer borderSentTo;
    MobEffectInstance appliedGlow;

    Participant(String team, String name) {
        this.team = team;
        this.name = name;
    }
}
