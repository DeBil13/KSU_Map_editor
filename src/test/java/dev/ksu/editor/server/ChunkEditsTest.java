package dev.ksu.editor.server;

import dev.ksu.editor.tool.BiomeColumns;
import java.io.*;
import java.lang.reflect.Method;
import java.util.Arrays;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.*;
import net.minecraft.network.play.server.SPacketChunkData;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.chunk.storage.AnvilChunkLoader;
import net.minecraft.world.storage.WorldInfo;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ChunkEditsTest {
    @Rule public TemporaryFolder files = new TemporaryFolder();
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    private static final class ChunkWorld extends World {
        Chunk chunk;
        ChunkWorld() {
            super(null,new WorldInfo(new NBTTagCompound()),new WorldProviderSurface(),null,false);
            chunk = new Chunk(this,-1,1);
        }
        @Override protected IChunkProvider createChunkProvider() { return null; }
        @Override protected boolean isChunkLoaded(int x,int z,boolean empty) { return x == -1 && z == 1; }
        @Override public Chunk getChunk(int x,int z) { assertEquals(-1,x); assertEquals(1,z); return chunk; }
        @Override public boolean checkLight(BlockPos pos) { return true; }
        @Override public int getHeight() { return 256; }
    }

    private static final class Provider extends net.minecraft.world.gen.ChunkProviderServer {
        final ChunkWorld world = new ChunkWorld();
        final java.util.Map<Integer,Chunk> loaded = new java.util.HashMap<>();
        final java.util.Set<Integer> released = new java.util.HashSet<>();
        Runnable diskRead;
        Provider() { super(null,null,null); }
        @Override public Chunk getLoadedChunk(int x,int z) { return loaded.get(x); }
        @Override public boolean chunkExists(int x,int z) { return loaded.containsKey(x); }
        @Override public Chunk loadChunk(int x,int z,Runnable callback) {
            diskRead = callback;
            return null;
        }
        @Override public Chunk provideChunk(int x,int z) { return loaded.computeIfAbsent(x,key -> new Chunk(world,key,z)); }
        @Override public void queueUnload(Chunk chunk) { released.add(chunk.x); }
    }

    @Test public void coldEditsWaitForIoAndReleaseOnlyTheirUnwatchedChunks() {
        Provider provider = new Provider();
        provider.provideChunk(0,0);
        EditChunks job = new EditChunks(provider,chunk -> chunk.x != 2,null);
        BlockPos first = new BlockPos(16,64,0);
        job.need(first,new dev.ksu.editor.tool.Box(BlockPos.ORIGIN,first.east(16)));
        assertFalse(job.advance(pos -> {}));
        assertFalse(job.advance(pos -> {}));
        assertFalse(provider.chunkExists(1,0));
        provider.provideChunk(1,0);
        provider.diskRead.run();
        for (int i=0; i<10 && !job.advance(pos -> {}); i++)
            if (provider.diskRead != null) { provider.diskRead.run(); provider.diskRead = null; }
        assertTrue(job.advance(pos -> {}));
        assertTrue(provider.chunkExists(2,0));
        job.close();
        assertEquals(java.util.Collections.singleton(1),provider.released);

        EditChunks cancelled = new EditChunks(provider,chunk -> true,null);
        cancelled.need(first.east(32),null);
        assertFalse(cancelled.advance(pos -> {}));
        cancelled.close();
        provider.provideChunk(3,0);
        provider.diskRead.run();
        assertTrue(provider.released.contains(3));
    }

    @Test public void attachedStatesTilesAndBiomesSurvivePacketAndAnvilRoundTrips() throws Exception {
        ChunkWorld world = new ChunkWorld();
        BlockPos origin = new BlockPos(-14,64,17);
        IBlockState[] expected = {
                Blocks.VINE.getStateFromMeta(4), Blocks.BROWN_MUSHROOM.getDefaultState(),
                Blocks.LADDER.getStateFromMeta(4), Blocks.TORCH.getStateFromMeta(3),
                Blocks.CARPET.getStateFromMeta(7), Blocks.TALLGRASS.getStateFromMeta(1),
                Blocks.OAK_DOOR.getStateFromMeta(5), Blocks.OAK_DOOR.getStateFromMeta(9),
                Blocks.DOUBLE_PLANT.getStateFromMeta(4), Blocks.DOUBLE_PLANT.getStateFromMeta(8),
                Blocks.CHEST.getStateFromMeta(2)
        };
        TileEntityChest chest = new TileEntityChest();
        chest.setCustomName("Retained content");
        BlockRestore batch = new BlockRestore(world,tile -> assertTrue(tile instanceof TileEntityChest));
        BlockPos[] positions = new BlockPos[expected.length];
        for (int i=0; i<expected.length; i++) {
            BlockPos pos = origin.south(i);
            if (i == 7 || i == 9) pos = positions[i-1].up();
            positions[i] = pos;
            batch.state(pos,new BlockSnapshot(expected[i],i == 10 ? chest.writeToNBT(new NBTTagCompound()) : null));
        }
        for (BlockPos pos : positions) {
            if (Arrays.asList(positions).contains(pos.down())) continue;
            batch.state(pos.down(),new BlockSnapshot(Blocks.STONE.getDefaultState(),null));
        }
        batch.finish();
        int[] ids = BiomeColumns.snapshot(world.chunk);
        ids[18] = 201;
        BiomeColumns.install(world.chunk,ids);
        assertTrue(world.chunk.needsSaving(false));
        SPacketChunkData packet = new SPacketChunkData(world.chunk,65535);
        Chunk seen = new Chunk(world,-1,1);
        seen.read(packet.getReadBuffer(),packet.getExtractedSize(),true);
        for (int i=0;i<expected.length;i++) assertSame(expected[i],seen.getBlockState(positions[i]));
        assertArrayEquals(ids,BiomeColumns.snapshot(seen));

        AnvilChunkLoader loader = new AnvilChunkLoader(files.getRoot(),null);
        Method write = AnvilChunkLoader.class.getDeclaredMethod("writeChunkToNBT",Chunk.class,World.class,NBTTagCompound.class);
        Method read = AnvilChunkLoader.class.getDeclaredMethod("readChunkFromNBT",World.class,NBTTagCompound.class);
        write.setAccessible(true);
        read.setAccessible(true);
        NBTTagCompound tag = new NBTTagCompound();
        write.invoke(loader,world.chunk,world,tag);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CompressedStreamTools.writeCompressed(tag,bytes);
        NBTTagCompound saved = CompressedStreamTools.readCompressed(new ByteArrayInputStream(bytes.toByteArray()));
        world.chunk = (Chunk)read.invoke(loader,world,saved);
        loader.loadEntities(world,saved,world.chunk);
        for (int i=0;i<expected.length;i++) assertSame(expected[i],world.getBlockState(positions[i]));
        assertEquals("Retained content",((TileEntityChest)world.getTileEntity(positions[10])).getName());
        assertArrayEquals(ids,BiomeColumns.snapshot(world.chunk));

        BlockSnapshot[] original = new BlockSnapshot[positions.length];
        for (int i=0;i<positions.length;i++) original[i] = BlockSnapshot.capture(world,positions[i]);
        for (IBlockState replacement : new IBlockState[]{Blocks.PLANKS.getDefaultState(),Blocks.AIR.getDefaultState()}) {
            BlockRestore edit = new BlockRestore(world,tile -> fail("Unexpected replacement tile"));
            for (BlockPos pos : positions) edit.state(pos,new BlockSnapshot(replacement,null));
            edit.finish();
            for (BlockPos pos : positions) assertSame(replacement,world.getBlockState(pos));
            BlockRestore undo = new BlockRestore(world,tile -> assertTrue(tile instanceof TileEntityChest));
            for (int i=0;i<positions.length;i++) undo.state(positions[i],original[i]);
            undo.finish();
            for (int i=0;i<positions.length;i++) assertTrue(original[i].same(BlockSnapshot.capture(world,positions[i])));
        }
    }
}
