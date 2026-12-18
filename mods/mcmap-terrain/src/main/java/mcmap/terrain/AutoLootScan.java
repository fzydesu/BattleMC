package mcmap.terrain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandFunction;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class AutoLootScan {
    static final ResourceLocation PLACE_POINT = ResourceLocation.tryBuild("mcmap_lobby", "map/auto_point");
    static final ResourceLocation SPAWN_LOOT = ResourceLocation.tryBuild("mcmap_b", "internal/spawn_point");
    private static final int CHUNKS_IN_FLIGHT = 24;
    private static final int CHUNKS_PER_TICK = 12;
    private static final long WORK_BUDGET_NS = 5_000_000;
    private static final TicketType<ChunkPos> SCAN_TICKET =
        TicketType.create("mcmap_loot_scan", Comparator.comparingLong(ChunkPos::toLong), 12);

    private final ArenaTerrain.Bounds bounds;
    private final double logMissChance;
    private final double indoorAcceptance;
    private final double outdoorAcceptance;
    private final RandomSource random = RandomSource.create();
    private final List<ChunkWork> loading = new ArrayList<>();
    private final long totalChunks;
    private int chunkX;
    private int chunkZ;
    private long completedChunks;

    private static final class ChunkWork {
        final ArenaChunkTicket ticket;
        List<Vec3> candidates;
        int placed;
        int waitingTicks;

        ChunkWork(ArenaChunkTicket ticket) {
            this.ticket = ticket;
        }
    }

    AutoLootScan(ArenaTerrain.Bounds bounds, double indoorProbability, double outdoorProbability) {
        this.bounds = bounds;
        double probability = Math.max(indoorProbability, outdoorProbability);
        logMissChance = Math.log1p(-probability);
        indoorAcceptance = indoorProbability / probability;
        outdoorAcceptance = outdoorProbability / probability;
        chunkX = bounds.minX() >> 4;
        chunkZ = bounds.minZ() >> 4;
        totalChunks = ((bounds.maxX() >> 4) - chunkX + 1L) * ((bounds.maxZ() >> 4) - chunkZ + 1);
    }

    boolean tick(ServerLevel level, ArenaTerrain arena) {
        long deadline = System.nanoTime() + WORK_BUDGET_NS;
        while (loading.size() < CHUNKS_IN_FLIGHT && chunkZ <= (bounds.maxZ() >> 4)) {
            loading.add(new ChunkWork(new ArenaChunkTicket(level, new ChunkPos(chunkX, chunkZ))));
            if (chunkX++ == (bounds.maxX() >> 4)) {
                chunkX = bounds.minX() >> 4;
                chunkZ++;
            }
        }

        int worked = 0;
        for (var iterator = loading.iterator(); iterator.hasNext() && worked < CHUNKS_PER_TICK;) {
            if (worked > 0 && System.nanoTime() >= deadline) {
                break;
            }
            ChunkWork work = iterator.next();
            if (work.candidates == null) {
                LevelChunk chunk = work.ticket.poll();
                if (chunk == null) {
                    continue;
                }
                work.candidates = findCandidates(level, chunk);
                worked++;
            }
            if (!work.candidates.isEmpty()) {
                ChunkPos pos = work.ticket.pos;
                if (!entitiesReady(level, pos)) {
                    if (++work.waitingTicks > 200) {
                        throw new IllegalStateException("Entities did not load in arena chunk " + pos);
                    }
                    continue;
                }
                placeCandidates(level, arena, work, deadline);
                worked++;
                if (work.placed < work.candidates.size()) {
                    continue;
                }
            }
            work.ticket.release();
            iterator.remove();
            completedChunks++;
        }
        return completedChunks == totalChunks;
    }

    static boolean entitiesReady(ServerLevel level, ChunkPos pos) {
        if (level.areEntitiesLoaded(pos.toLong())) return true;
        level.getChunkSource().addRegionTicket(SCAN_TICKET, pos, 2, pos, true);
        return false;
    }

    String progress() {
        return completedChunks + "/" + totalChunks;
    }

    void close() {
        loading.forEach(work -> work.ticket.release());
        loading.clear();
    }

    private List<Vec3> findCandidates(ServerLevel level, LevelChunk chunk) {
        int chunkX = chunk.getPos().x;
        int chunkZ = chunk.getPos().z;
        int xStart = Math.max(bounds.minX(), chunkX << 4);
        int zStart = Math.max(bounds.minZ(), chunkZ << 4);
        int width = Math.min(bounds.maxX(), (chunkX << 4) + 15) - xStart + 1;
        int depth = Math.min(bounds.maxZ(), (chunkZ << 4) + 15) - zStart + 1;
        int columns = width * depth;
        var map = ArenaTerrain.get(level).maps.active();
        int bottom = map == null ? level.getMinBuildHeight() : map.origin().y();
        int height = map == null ? level.getHeight() - 2 : map.size().y() - 1;
        int volume = columns * height;
        var positions = new ArrayList<Vec3>();
        for (int index = nextGap(volume); index < volume; index += 1 + nextGap(volume - index - 1)) {
            int column = index % columns;
            BlockPos floor = new BlockPos(xStart + column % width,
                bottom + index / columns, zStart + column / width);
            Vec3 feet = lootSurface(level, chunk, floor);
            if (feet != null) {
                double acceptance = isIndoors(chunk, BlockPos.containing(feet)) ? indoorAcceptance : outdoorAcceptance;
                if (acceptance == 1 || random.nextDouble() < acceptance) {
                    positions.add(feet);
                }
            }
        }
        return positions;
    }

    static Vec3 lootSurface(ServerLevel level, LevelChunk chunk, BlockPos floor) {
        var state = chunk.getBlockState(floor);
        if (state.isAir() || !state.getFluidState().isEmpty()) {
            return null;
        }
        var block = state.getBlock();
        if (!(block instanceof CarpetBlock || block instanceof SlabBlock || block instanceof StairBlock)
                && !state.isFaceSturdy(level, floor, Direction.UP)) {
            return null;
        }
        var shape = state.getCollisionShape(level, floor);
        if (shape.isEmpty()) {
            return null;
        }
        var feet = new Vec3(floor.getX() + 0.5, floor.getY() + shape.max(Direction.Axis.Y), floor.getZ() + 0.5);
        AABB lootSpace = new AABB(feet.x - 0.24, feet.y + 0.01, feet.z - 0.24,
            feet.x + 0.24, feet.y + 0.65, feet.z + 0.24);
        return level.getFluidState(BlockPos.containing(feet)).isEmpty()
            && !level.getBlockCollisions(null, lootSpace).iterator().hasNext() ? feet : null;
    }

    static boolean isIndoors(LevelChunk chunk, BlockPos feet) {
        // A roof directly overhead covers the point. The heightmap excludes leaf blocks.
        return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, feet.getX(), feet.getZ()) > feet.getY();
    }

    private void placeCandidates(ServerLevel level, ArenaTerrain arena, ChunkWork work, long deadline) {
        var functions = level.getServer().getFunctions();
        CommandFunction placePoint = functions.get(PLACE_POINT).orElseThrow();
        CommandSourceStack source = functions.getGameLoopSender().withLevel(level);
        do {
            Vec3 feet = work.candidates.get(work.placed++);
            boolean alreadyRegistered = !level.getEntitiesOfClass(Marker.class,
                AABB.ofSize(feet, 1.8, 1.8, 1.8), marker -> marker.getTags().contains("mcb_point")).isEmpty();
            if (!alreadyRegistered && !arena.maps.hasMarker(BlockPos.containing(feet))) {
                arena.placeLootPoint(functions, placePoint, source.withPosition(feet));
            }
        } while (work.placed < work.candidates.size() && System.nanoTime() < deadline);
    }

    private int nextGap(int remaining) {
        // Cap the gap at the end of the chunk so very small rates cannot overflow an index.
        return (int) Math.min(remaining, Math.log1p(-random.nextDouble()) / logMissChance);
    }
}
