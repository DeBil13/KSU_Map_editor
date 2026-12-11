package dev.ksu.editor.structure;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.tool.Limits;
import java.util.Collections;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.io.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import net.minecraft.block.BlockLever;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.*;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

public class StructureTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    @Test public void extendedRegistryIdsSurviveClipboardTransfer() {
        int code = (5400 << 4) | 13;
        StructureData data = new StructureData(2,1,1,new int[]{0,code},new BitSet(),java.util.Collections.emptyMap());
        ByteBuf packet = Unpooled.buffer();
        try {
            data.write(packet);
            assertEquals(code,StructureData.read(packet).code(1));
        } finally { packet.release(); }
    }

    @Test public void sampledMaskDistinguishesVariantsOfOneBlock() {
        net.minecraft.block.state.IBlockState red = Blocks.WOOL.getStateFromMeta(14);
        java.util.Set<Integer> sample = java.util.Collections.singleton(dev.ksu.editor.tool.Mask.sample(red));
        assertTrue(dev.ksu.editor.tool.Mask.ONLY.accepts(red,sample));
        assertFalse(dev.ksu.editor.tool.Mask.ONLY.accepts(Blocks.WOOL.getStateFromMeta(4),sample));
        assertSame(red,dev.ksu.editor.tool.Mask.state(sample.iterator().next()));
    }

    @Test public void shapedExportDistinguishesSkippedCornersFromSelectedAir() throws Exception {
        BitSet skipped = new BitSet();
        skipped.set(0);
        StructureData source = new StructureData(2, 1, 2, new char[]{0, 0, 16, 16}, skipped);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        SchematicIO.write(source, file);
        StructureData loaded = SchematicIO.read(new ByteArrayInputStream(file.toByteArray()));
        assertTrue(source.sameBlocks(loaded));
        assertFalse(loaded.skipped(1));
        assertEquals(1, loaded.transformed(Orientation.IDENTITY.rotate(0, 1)).skippedCount());
    }

    @Test public void allSignedAxisTransformsAreBijectionsOfAnAsymmetricBox() {
        ArrayDeque<Orientation> queue = new ArrayDeque<>();
        Set<Integer> seen = new HashSet<>();
        queue.add(Orientation.IDENTITY);
        while (!queue.isEmpty()) {
            Orientation transform = queue.remove();
            ByteBuf buf = Unpooled.buffer();
            int code;
            try { transform.write(buf); code = buf.readUnsignedMedium(); } finally { buf.release(); }
            if (!seen.add(code)) continue;
            int[] size = transform.dimensions(2, 3, 4);
            Set<BlockPos> positions = new HashSet<>();
            for (int x = 0; x < 2; x++) for (int y = 0; y < 3; y++) for (int z = 0; z < 4; z++) {
                BlockPos pos = transform.offset(new BlockPos(x, y, z), 2, 3, 4);
                assertTrue(pos.getX() >= 0 && pos.getX() < size[0] && pos.getY() >= 0 && pos.getY() < size[1]
                        && pos.getZ() >= 0 && pos.getZ() < size[2]);
                assertTrue(positions.add(pos));
            }
            for (int axis = 0; axis < 3; axis++) {
                queue.add(transform.rotate(axis, 1));
                queue.add(transform.mirror(axis));
            }
        }
        assertEquals(48, seen.size());
    }

    @Test public void directionalBlocksFollowTheGeometry() {
        Orientation yaw = Orientation.IDENTITY.rotate(1, 1);
        IBlockState stair = Blocks.OAK_STAIRS.getDefaultState().withProperty(BlockStairs.FACING, EnumFacing.NORTH);
        assertEquals(EnumFacing.EAST, yaw.state(stair).getValue(BlockStairs.FACING));
        assertEquals(BlockStairs.EnumHalf.TOP, Orientation.IDENTITY.mirror(1).state(stair).getValue(BlockStairs.HALF));
        IBlockState log = Blocks.LOG.getDefaultState().withProperty(BlockLog.LOG_AXIS, BlockLog.EnumAxis.Y);
        assertEquals(BlockLog.EnumAxis.Z, Orientation.IDENTITY.rotate(0, 1).state(log).getValue(BlockLog.LOG_AXIS));
        assertEquals(BlockLog.EnumAxis.X, Orientation.IDENTITY.rotate(2, 1).state(log).getValue(BlockLog.LOG_AXIS));
        IBlockState lever = Blocks.LEVER.getDefaultState().withProperty(BlockLever.FACING, BlockLever.EnumOrientation.UP_Z);
        assertEquals(BlockLever.EnumOrientation.SOUTH, Orientation.IDENTITY.rotate(0, 1).state(lever).getValue(BlockLever.FACING));
        try { Orientation.IDENTITY.rotate(2, 1).state(stair); fail("sideways stairs are not a block state"); }
        catch (IllegalArgumentException expected) { }
    }

    @Test public void transferAndClassicSchematicPreserveDimensionsCornersAndColours() throws Exception {
        char red = (char) StructureData.encode(Blocks.WOOL.getStateFromMeta(14));
        char blue = (char) StructureData.encode(Blocks.WOOL.getStateFromMeta(11));
        StructureData data = new StructureData(3, 1, 2, new char[]{red, 0, blue, 0, red, blue});
        StructureData rotated = data.transformed(Orientation.IDENTITY.rotate(1, 1));
        assertEquals(2, rotated.width);
        assertEquals(3, rotated.length);
        assertEquals(red, rotated.code(rotated.index(1, 0, 0)));
        assertTrue(data.sameBlocks(rotated.transformed(Orientation.IDENTITY.rotate(1, -1))));

        ByteArrayOutputStream file = new ByteArrayOutputStream();
        SchematicIO.write(data, file);
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(file.toByteArray())))) {
            assertEquals(10, in.readUnsignedByte());
            assertEquals("Schematic", in.readUTF());
        }
        NBTTagCompound root = CompressedStreamTools.readCompressed(new ByteArrayInputStream(file.toByteArray()));
        assertEquals("Alpha", root.getString("Materials"));
        assertArrayEquals(new byte[]{14, 0, 11, 0, 14, 11}, root.getByteArray("Data"));
        assertTrue(data.sameBlocks(SchematicIO.read(new ByteArrayInputStream(file.toByteArray()))));

        ByteBuf buf = Unpooled.buffer();
        try {
            EditRequest request = new EditRequest(EditRequest.Action.STRUCTURE, 873);
            request.operation = StructureAction.IMPORT;
            request.data = data;
            request.toBytes(buf);
            EditRequest received = new EditRequest();
            received.fromBytes(buf);
            assertTrue(data.sameBlocks(received.data));
            request.operation = StructureAction.CONFIRM;
            request.a = new BlockPos(-74, 122, 18);
            request.stage = 42;
            request.orientation = Orientation.IDENTITY.rotate(1, 1);
            request.toBytes(buf);
            received.fromBytes(buf);
            assertEquals(42, received.stage);
            assertEquals(request.a, received.a);
            assertTrue(rotated.sameBlocks(data.transformed(received.orientation)));
            assertEquals(0, buf.readableBytes());
        } finally { buf.release(); }
    }

    @Test public void importsForeignNumericIdsInBothNibblesOfAddBlocks() throws Exception {
        NBTTagCompound root = new NBTTagCompound(), mapping = new NBTTagCompound();
        root.setShort("Width", (short) 3); root.setShort("Height", (short) 1); root.setShort("Length", (short) 1);
        root.setByteArray("Blocks", new byte[]{0x23, (byte) 0xab, 0x23});
        root.setByteArray("AddBlocks", new byte[]{0x51, 0x01});
        root.setByteArray("Data", new byte[]{14, 0, 11});
        mapping.setShort("minecraft:wool", (short) 0x123);
        mapping.setShort("minecraft:stone", (short) 0x5ab);
        root.setTag("SchematicaMapping", mapping);
        StructureData imported = read(root);
        assertSame(Blocks.WOOL.getStateFromMeta(14), StructureData.decode(imported.code(0)));
        assertSame(Blocks.STONE.getDefaultState(), StructureData.decode(imported.code(1)));
        assertSame(Blocks.WOOL.getStateFromMeta(11), StructureData.decode(imported.code(2)));
        mapping.removeTag("minecraft:stone");
        mapping.setShort("missing:stone", (short) 0x5ab);
        try { read(root); fail("missing block silently imported"); }
        catch (SchematicIO.Problem ex) { assertEquals("unknown", ex.key); }
    }

    @Test public void largeSchematicsHonorNegotiatedVolumeAndImportByteLimits() throws Exception {
        int width = 90, length = 100;
        StructureData shape = new StructureData(width, 1, length, new char[width * length]);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        SchematicIO.write(shape, file);
        byte[] data = file.toByteArray();
        assertTrue(shape.sameBlocks(SchematicIO.read(new ByteArrayInputStream(data), false, Limits.UNLIMITED)));
        Limits small = new Limits(Collections.singletonMap(
                Limits.VOLUME, 8999L));
        assertEquals("size", assertThrows(SchematicIO.Problem.class, () -> SchematicIO.read(new ByteArrayInputStream(data),
                false, small)).key);
        Limits fewBytes = new Limits(Collections.singletonMap(
                Limits.FILE_BYTES, 9000L));
        assertEquals("size", assertThrows(SchematicIO.Problem.class, () -> SchematicIO.read(new ByteArrayInputStream(data),
                false, fewBytes)).key);
        assertThrows(IllegalArgumentException.class, () -> StructureData.volume(Integer.MAX_VALUE, 256, Integer.MAX_VALUE));
    }

    @Test public void rejectsMalformedDimensionsAndArraysBeforePlacement() throws Exception {
        NBTTagCompound root = new NBTTagCompound();
        root.setShort("Width", (short) 32767); root.setShort("Height", (short) 256); root.setShort("Length", (short) 32767);
        try { read(root); fail(); } catch (SchematicIO.Problem ex) { assertEquals("size", ex.key); }
        root.setShort("Width", (short) 1); root.setShort("Height", (short) 1); root.setShort("Length", (short) 1);
        root.setByteArray("Blocks", new byte[]{1});
        try { read(root); fail(); } catch (SchematicIO.Problem ex) { assertEquals("format", ex.key); }
        root.setByteArray("Data", new byte[]{0});
        NBTTagList tiles = new NBTTagList(); tiles.appendTag(new NBTTagCompound()); root.setTag("TileEntities", tiles);
        try { read(root); fail(); } catch (SchematicIO.Problem ex) { assertEquals("format", ex.key); }
    }

    @Test public void blocksOnlyImportPreservesTilePositionsThroughNetworkAndTransforms() throws Exception {
        NBTTagCompound root = new NBTTagCompound(), tile = new NBTTagCompound();
        root.setShort("Width", (short) 3); root.setShort("Height", (short) 1); root.setShort("Length", (short) 1);
        root.setByteArray("Blocks", new byte[]{54, 35, 0});
        root.setByteArray("Data", new byte[]{2, 14, 0});
        tile.setInteger("x", 0); tile.setInteger("y", 0); tile.setInteger("z", 0);
        NBTTagList tiles = new NBTTagList(); tiles.appendTag(tile); root.setTag("TileEntities", tiles);
        NBTTagList entities = new NBTTagList(); entities.appendTag(new NBTTagCompound()); root.setTag("Entities", entities);
        try { read(root); fail(); } catch (SchematicIO.Problem ex) { assertEquals("entities", ex.key); }
        StructureData filtered = read(root, true);
        assertEquals(1, filtered.skippedCount());
        assertTrue(filtered.skipped(0));
        assertFalse(filtered.skipped(2)); // Actual air still clears its destination.
        ByteBuf buffer = Unpooled.buffer();
        try {
            filtered.write(buffer);
            StructureData rotated = StructureData.read(buffer).transformed(Orientation.IDENTITY.mirror(0));
            assertTrue(rotated.skipped(2));
            assertFalse(rotated.skipped(0));
            assertSame(Blocks.WOOL.getStateFromMeta(14), StructureData.decode(rotated.code(1)));
            assertEquals(0, buffer.readableBytes());
        } finally { buffer.release(); }
        root.removeTag("TileEntities");
        assertTrue(read(root, true).skipped(0)); // A chest is protected even without a saved tag.
    }

    @Test public void schematicAndNetworkPreserveTileDataAndRotatedPositions() throws Exception {
        NBTTagCompound root = new NBTTagCompound(), chest = new NBTTagCompound();
        root.setShort("Width", (short) 2); root.setShort("Height", (short) 1); root.setShort("Length", (short) 1);
        root.setByteArray("Blocks", new byte[]{54, 53}); root.setByteArray("Data", new byte[]{2, 0});
        chest.setString("id", "Chest");
        chest.setInteger("x", 0); chest.setInteger("y", 0); chest.setInteger("z", 0);
        chest.setString("CustomName", "Supplies");
        NBTTagList tiles = new NBTTagList(); tiles.appendTag(chest); root.setTag("TileEntities", tiles);
        StructureData source = read(root);
        assertEquals("minecraft:chest", source.tile(0).getString("id"));
        StructureData mirrored = source.transformed(Orientation.IDENTITY.mirror(0));
        assertNull(mirrored.tile(0));
        assertEquals("Supplies", mirrored.tile(1).getString("CustomName"));
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        SchematicIO.write(mirrored, file);
        StructureData restored = SchematicIO.read(new ByteArrayInputStream(file.toByteArray()));
        assertTrue(mirrored.sameBlocks(restored));
        ByteBuf wire = Unpooled.buffer();
        try {
            restored.write(wire);
            assertTrue(mirrored.sameBlocks(StructureData.read(wire)));
            assertFalse(wire.isReadable());
        } finally { wire.release(); }
    }

    private static StructureData read(NBTTagCompound root) throws IOException {
        return read(root, false);
    }

    private static StructureData read(NBTTagCompound root, boolean blocksOnly) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CompressedStreamTools.writeCompressed(root, bytes);
        return SchematicIO.read(new ByteArrayInputStream(bytes.toByteArray()), blocksOnly);
    }
}
