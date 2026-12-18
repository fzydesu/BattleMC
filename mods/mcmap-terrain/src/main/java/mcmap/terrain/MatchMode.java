package mcmap.terrain;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraftforge.event.entity.living.LivingDamageEvent;

/** One instance per session. prepare may reject admission before any player is changed. */
interface MatchMode {
    record Result(String message, String winner) {}

    /** Override both hooks for modes with solo admission or automatic assignment. */
    default List<ServerPlayer> roster(ServerLevel level, CoreConfig config) {
        return TeamManager.roster(level.getServer(), config);
    }

    default String teamId(ServerPlayer player) {
        return player.getTeam().getName();
    }

    default String testTeam(ServerPlayer player) { return ""; }

    default boolean allowFriendlyFire() { return true; }

    String prepare(ServerLevel level, List<ServerPlayer> roster);
    void tick(ServerLevel level);
    void onDeath(ServerPlayer player, DamageSource source);
    Result result();
    void close();
    void save(CompoundTag root);
    void load(CompoundTag root);

    default void onDamage(LivingDamageEvent event, ServerPlayer player) {}
    default boolean startRescue(ServerPlayer player, Entity target) { return false; }
    default boolean canOpenAirdrop(ServerPlayer player, BlockPos pos) { return false; }
    default boolean limitsWeapons(ServerPlayer player) { return false; }
    default String redeploy(ServerLevel level, ServerPlayer player, Vec2 requested) {
        return "round_redeploy_unavailable";
    }
}
