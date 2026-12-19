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
    private final long requestedTime = System.nanoTime();

    // Fast game loops can advance hundreds of ticks before asynchronous disk reads finish.
    boolean expired() {
        return level.getServer().getTickCount() - requestedAt >= LOAD_TIMEOUT_TICKS
            && System.nanoTime() - requestedTime >= 10_000_000_000L;
    }
    private final CompletableFuture<LevelChunk> loading;

    ArenaChunkTicket(ServerLevel level, ChunkPos pos) {
        this.level = level;
        this.pos = pos;
        renewedAt = requestedAt = level.getServer().getTickCount();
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

    // Keep an in-flight ticket alive until both timeout conditions are met.
    // Fast servers can otherwise evict a prefetched chunk while IO is still pending.
    private int renewedAt;

    void refresh() {
        int tick = level.getServer().getTickCount();
        if (tick - renewedAt >= LOAD_TIMEOUT_TICKS / 3) {
            level.getChunkSource().addRegionTicket(TICKET, pos, 0, pos);
            renewedAt = tick;
        }
    }

    LevelChunk poll() {
        refresh();
        LevelChunk chunk = loading.getNow(null);
        if (chunk == null && expired()) {
            throw new IllegalStateException("Arena chunk did not load: " + pos);
        }
        return chunk;
    }

    void release() {
        level.getChunkSource().removeRegionTicket(TICKET, pos, 0, pos);
    }
}
