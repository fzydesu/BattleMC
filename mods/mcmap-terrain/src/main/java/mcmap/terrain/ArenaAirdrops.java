package mcmap.terrain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

final class ArenaAirdrops {
    private static final int[] RELEASE_SECONDS = {180, 540};
    static final String CRATE_TAG = "McmapAirdrop";
    private final List<BlockPos> landed = new ArrayList<>();

    boolean contains(BlockPos pos) {
        return landed.contains(pos);
    }

    void clear() {
        landed.clear();
    }

    long[] save() {
        return landed.stream().mapToLong(BlockPos::asLong).toArray();
    }

    void load(long[] positions) {
        for (long position : positions) {
            landed.add(BlockPos.of(position));
        }
    }

    BlockPos release(ServerLevel level, ArenaTerrain arena, int seconds, int startingWidth, Vec3 safeCenter) {
        if (landed.size() >= RELEASE_SECONDS.length || seconds < RELEASE_SECONDS[landed.size()]) {
            return null;
        }
        var bounds = arena.bounds();
        double radius = Math.max(0, BattleRoyaleZone.circleWidth(startingWidth, seconds + 120) / 2 - 3);
        var random = level.getRandom();
        var map = arena.maps.active();
        if (map!=null && map.format()==2) {
            // A canopy can be 200 blocks above the street. Place crates beside reachable pickups.
            var shuffled = new ArrayList<>(map.markers());
            java.util.Collections.shuffle(shuffled,new java.util.Random(random.nextLong()));
            for (var marker:shuffled) for (var direction:Direction.Plane.HORIZONTAL) {
                var pos=map.absolute(marker).relative(direction);
                if (Math.abs(pos.getX()+.5-safeCenter.x)>radius || Math.abs(pos.getZ()+.5-safeCenter.z)>radius
                        || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())
                        || !level.getBlockState(pos.below()).isFaceSturdy(level,pos.below(),Direction.UP)
                        || landed.contains(pos)) continue;
                if (placeCrate(level,arena,random,pos)) return pos;
            }
            return null;
        }
        BlockPos waterFallback = null;
        for (int attempt = 0; attempt < 16; attempt++) {
            var pos = findPosition(level, bounds, random, safeCenter, radius, attempt < 10 ? Math.min(24, radius / 2) : 1);
            if (pos == null) {
                continue;
            }
            var support = pos.below();
            if (level.getFluidState(support).is(FluidTags.WATER)) {
                if (waterFallback == null) {
                    waterFallback = pos;
                }
            } else if (level.getFluidState(support).isEmpty()
                    && level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)
                    && placeCrate(level, arena, random, pos)) {
                return pos;
            }
        }
        return waterFallback != null && placeCrate(level, arena, random, waterFallback) ? waterFallback : null;
    }

    private BlockPos findPosition(ServerLevel level, ArenaTerrain.Bounds bounds, RandomSource random,
            Vec3 center, double radius, double minimumDistance) {
        int x = (int) Math.floor(center.x + (random.nextDouble() * 2 - 1) * radius);
        int z = (int) Math.floor(center.z + (random.nextDouble() * 2 - 1) * radius);
        var pos = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        if (!bounds.contains(pos) || level.isOutsideBuildHeight(pos.above(2))
                || !level.isEmptyBlock(pos) || !level.isEmptyBlock(pos.above())
                || landed.stream().anyMatch(other -> other.distSqr(pos) < minimumDistance * minimumDistance)) {
            return null;
        }
        return pos;
    }

    private boolean placeCrate(ServerLevel level, ArenaTerrain arena, RandomSource random, BlockPos pos) {
        if (!level.setBlockAndUpdate(pos, Blocks.BARREL.defaultBlockState())
                || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) {
            return false;
        }
        var contents = ArenaTerrain.get(level).loot(level).airdrop(random);
        for (int slot = 0; slot < contents.size(); slot++) {
            barrel.setItem(slot, contents.get(slot));
        }
        barrel.setCustomName(ArenaMessages.component("round_airdrop_container"));
        barrel.getPersistentData().putBoolean(CRATE_TAG, true);
        barrel.setChanged();
        highlight(level, arena, pos);
        landed.add(pos);
        return true;
    }

    private static void highlight(ServerLevel level, ArenaTerrain arena, BlockPos pos) {
        var marker = EntityType.BLOCK_DISPLAY.create(level);
        if (marker == null) {
            return;
        }
        var data = new CompoundTag();
        data.put("block_state", NbtUtils.writeBlockState(Blocks.GOLD_BLOCK.defaultBlockState()));
        data.putFloat("view_range", 8);
        data.putInt("glow_color_override", 0xFFD24A);
        marker.load(data);
        marker.moveTo(pos.getX(), pos.getY() + 1, pos.getZ());
        marker.setGlowingTag(true);
        arena.addRoundDisplay(level, marker);
    }
}
