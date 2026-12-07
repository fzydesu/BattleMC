package mcmap.terrain;

import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;

final class ArenaChunkTicket {
    private static final int LOAD_TIMEOUT_TICKS = 600;
    private static final TicketType<ChunkPos> TICKET = TicketType.create("mcmap_arena_load",
        Comparator.comparingLong(ChunkPos::toLong), LOAD_TIMEOUT_TICKS + 1);

    final ChunkPos pos;
    private final ServerLevel level;
    private final int requestedAt;
    private final CompletableFuture<LevelChunk> loading;

    ArenaChunkTicket(ServerLevel level, ChunkPos pos) {
        this.level = level;
        this.pos = pos;
        requestedAt = level.getServer().getTickCount();
        var chunks = level.getChunkSource();
        chunks.addRegionTicket(TICKET, pos, 0, pos);
        LevelChunk ready = chunks.getChunkNow(pos.x, pos.z);
        // Off-thread, getChunkFuture queues the request on the server instead of waiting on it.
        loading = ready != null ? CompletableFuture.completedFuture(ready)
            : CompletableFuture.supplyAsync(() -> chunks.getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true),
                Util.backgroundExecutor()).thenCompose(future -> future)
                .thenApply(result -> result.map(chunk -> (LevelChunk) chunk, failure -> {
                    throw new IllegalStateException("Arena chunk did not load: " + pos + " (" + failure + ")");
                }));
    }

    LevelChunk poll() {
        LevelChunk chunk = loading.getNow(null);
        if (chunk == null && level.getServer().getTickCount() - requestedAt >= LOAD_TIMEOUT_TICKS) {
            throw new IllegalStateException("Arena chunk did not load: " + pos);
        }
        return chunk;
    }

    void release() {
        level.getChunkSource().removeRegionTicket(TICKET, pos, 0, pos);
    }
}
