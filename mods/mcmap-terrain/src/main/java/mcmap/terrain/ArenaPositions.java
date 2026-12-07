package mcmap.terrain;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ArenaPositions {
    private static final int DROP_HEIGHT = 80;
    private static final int MIN_CLEAR_DROP = 12;
    private static final int DROP_SEARCH_RADIUS = 32;
    private static final int LOBBY_SEARCH_RADIUS = 8;
    private static final int[] LOBBY_HEIGHT_OFFSETS = {0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5, 6, -6};

    private ArenaPositions() {}

    static Vec3 findDrop(ServerLevel level, ArenaTerrain.Bounds bounds, EntityDimensions body) {
        return findDrop(level, bounds, body, BlockPos.containing(bounds.centerX(), 0, bounds.centerZ()), DROP_SEARCH_RADIUS);
    }

    static Vec3 randomDrop(ServerLevel level, ArenaTerrain.Bounds bounds, EntityDimensions body, Iterable<Vec3> used) {
        RandomSource random = level.getRandom();
        int width = bounds.maxX() - bounds.minX() + 1;
        int depth = bounds.maxZ() - bounds.minZ() + 1;
        int margin = Math.min(12, Math.min(width, depth) / 8);
        double separation = Math.min(width, depth) / 7.0;
        Vec3 fallback = null;
        for (int attempt = 0; attempt < 18; attempt++) {
            int x = bounds.minX() + margin + random.nextInt(width - 2 * margin);
            int z = bounds.minZ() + margin + random.nextInt(depth - 2 * margin);
            Vec3 candidate = findDrop(level, bounds, body, new BlockPos(x, 0, z), 2);
            if (candidate == null) {
                continue;
            }
            boolean separated = true;
            for (Vec3 other : used) {
                if (Math.hypot(candidate.x - other.x, candidate.z - other.z) < separation) {
                    separated = false;
                    break;
                }
            }
            if (separated) {
                return candidate;
            }
            fallback = candidate;
        }
        return fallback != null ? fallback : findDrop(level, bounds, body);
    }

    private static Vec3 findDrop(ServerLevel level, ArenaTerrain.Bounds bounds, EntityDimensions body,
            BlockPos center, int radius) {
        for (BlockPos column : BlockPos.spiralAround(center, radius, Direction.EAST, Direction.SOUTH)) {
            int x = column.getX();
            int z = column.getZ();
            if (x < bounds.minX() || x > bounds.maxX() || z < bounds.minZ() || z > bounds.maxZ()) {
                continue;
            }
            Vec3 candidate = dropAbove(level, body, x + 0.5, z + 0.5);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    static Vec3 dropAbove(ServerLevel level, EntityDimensions body, double x, double z) {
        int top = surfaceHeight(level, body.makeBoundingBox(x, 0, z));
        int y = Math.min(top + DROP_HEIGHT, level.getMaxBuildHeight() - Mth.ceil(body.height) - 1);
        Vec3 candidate = new Vec3(x, y, z);
        return isDropClearAbove(level, candidate, body, top) ? candidate : null;
    }

    static boolean isDropClear(ServerLevel level, Vec3 drop, EntityDimensions body) {
        int top = surfaceHeight(level, body.makeBoundingBox(drop));
        return isDropClearAbove(level, drop, body, top);
    }

    private static boolean isDropClearAbove(ServerLevel level, Vec3 drop, EntityDimensions body, int top) {
        if (drop.y - top < MIN_CLEAR_DROP || drop.y + body.height > level.getMaxBuildHeight()) {
            return false;
        }
        AABB path = body.makeBoundingBox(drop.x, top, drop.z).expandTowards(0, drop.y - top, 0);
        return level.getWorldBorder().isWithinBounds(path) && !level.getBlockCollisions(null, path).iterator().hasNext();
    }

    private static int surfaceHeight(ServerLevel level, AABB footprint) {
        int top = level.getMinBuildHeight();
        for (int x = Mth.floor(footprint.minX); x <= Mth.floor(footprint.maxX); x++) {
            for (int z = Mth.floor(footprint.minZ); z <= Mth.floor(footprint.maxZ); z++) {
                // Level#getHeight falls back to the minimum build height on an unloaded chunk.
                var chunk = level.getChunk(x >> 4, z >> 4);
                top = Math.max(top, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) + 1);
            }
        }
        return top;
    }

    static Vec3 findLobbyFloor(ServerLevel level, BlockPos origin, EntityDimensions body) {
        for (BlockPos column : BlockPos.spiralAround(origin, LOBBY_SEARCH_RADIUS, Direction.EAST, Direction.SOUTH)) {
            int x = column.getX();
            int z = column.getZ();
            if (!level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) {
                continue;
            }
            level.getChunk(x >> 4, z >> 4);
            for (int dy : LOBBY_HEIGHT_OFFSETS) {
                Vec3 feet = Vec3.atBottomCenterOf(new BlockPos(x, origin.getY() + dy, z));
                if (canStand(level, feet, body)) {
                    return feet;
                }
            }
        }
        return null;
    }

    private static boolean canStand(ServerLevel level, Vec3 feet, EntityDimensions body) {
        BlockPos pos = BlockPos.containing(feet);
        BlockPos floor = pos.below();
        return !level.isOutsideBuildHeight(floor) && feet.y + body.height < level.getMaxBuildHeight()
            && level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
            && level.getFluidState(pos).isEmpty() && !level.getFluidState(floor).is(FluidTags.LAVA)
            && !level.getBlockCollisions(null, body.makeBoundingBox(feet)).iterator().hasNext();
    }
}
