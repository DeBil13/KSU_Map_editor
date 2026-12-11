package dev.ksu.editor.server;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.tool.Box;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.world.gen.ChunkProviderServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

/** Temporary server-side loads. Disk I/O can yield through Forge's chunk loader. */
final class EditChunks {
    static final class Missing extends RuntimeException {
        final BlockPos position;
        Missing(BlockPos position) { super(null,null,false,false); this.position = position.toImmutable(); }
    }

    final EditRequest request;
    private final ChunkProviderServer provider;
    private final Predicate<Chunk> canUnload;
    private final Set<ChunkPos> owned = new HashSet<>();
    private BlockPos required;
    private Box range;
    private int x,z;
    private boolean reading, ready, closed;

    EditChunks(WorldServer world,EditRequest request) {
        this(world.getChunkProvider(),chunk -> world.getPlayerChunkMap().getEntry(chunk.x,chunk.z) == null
                && !world.getPersistentChunks().containsKey(chunk.getPos()), request);
    }

    EditChunks(ChunkProviderServer provider, Predicate<Chunk> canUnload, EditRequest request) {
        this.provider = provider;
        this.canUnload = canUnload;
        this.request = request;
    }

    void need(BlockPos pos, Box batch) {
        required = pos;
        if (batch != null && batch.contains(pos)) {
            range = batch;
            x = range.min.getX() >> 4;
            z = range.min.getZ() >> 4;
        }
    }

    boolean advance(Consumer<BlockPos> checkRange) {
        if (required != null) {
            checkRange.accept(required);
            int cx = required.getX() >> 4, cz = required.getZ() >> 4;
            if (reading && !ready) return false;
            if (!provider.chunkExists(cx,cz)) {
                if (!reading) {
                    reading = true;
                    provider.loadChunk(cx,cz,() -> {
                        ready = true;
                        Chunk loaded = provider.getLoadedChunk(cx,cz);
                        if (loaded != null) acquired(loaded);
                    });
                    return false;
                }
                acquired(provider.provideChunk(cx,cz));
            }
            reading = ready = false;
            required = null;
        }
        // Bulk rectangular operations would otherwise restart their plan once per missing chunk.
        long start = System.nanoTime();
        while (range != null) {
            int cx = x, cz = z;
            BlockPos sample = new BlockPos(Math.max(range.min.getX(),cx << 4),range.min.getY(),Math.max(range.min.getZ(),cz << 4));
            if (++z > (range.max.getZ() >> 4)) { z = range.min.getZ() >> 4; x++; }
            if (x > (range.max.getX() >> 4)) range = null;
            if (!provider.chunkExists(cx,cz)) {
                required = sample;
                return false;
            }
            if (System.nanoTime()-start >= 1000000L) return false;
        }
        return true;
    }

    private void acquired(Chunk chunk) {
        if (closed) release(chunk);
        else owned.add(chunk.getPos());
    }

    private void release(Chunk chunk) {
        if (canUnload.test(chunk))
            provider.queueUnload(chunk);
    }

    void close() {
        closed = true;
        for (ChunkPos pos : owned) {
            Chunk chunk = provider.getLoadedChunk(pos.x,pos.z);
            if (chunk != null) release(chunk);
        }
        owned.clear();
    }
}
