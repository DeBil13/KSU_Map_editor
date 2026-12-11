package dev.ksu.editor.structure;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;
import java.io.IOException;
import java.util.Collections;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;

/** Immutable snapshot in classic schematic order: X fastest, then Z, then Y. */
public final class StructureData {
    public final int width, height, length;
    private final int[] blocks;
    private final BitSet skipped;
    private final Map<Integer, NBTTagCompound> tiles;

    public StructureData(int width, int height, int length, char[] blocks) {
        this(width, height, length, blocks, new BitSet());
    }

    public StructureData(int width, int height, int length, char[] blocks, BitSet skipped) {
        this(width, height, length, blocks, skipped, Collections.emptyMap());
    }

    public StructureData(int width, int height, int length, char[] blocks, BitSet skipped, Map<Integer, NBTTagCompound> tiles) {
        this(width,height,length,widen(blocks),skipped,tiles);
    }

    private static int[] widen(char[] values) {
        int[] result = new int[values.length];
        for (int i=0;i<values.length;i++) result[i]=values[i];
        return result;
    }

    public StructureData(int width,int height,int length,int[] blocks,BitSet skipped,Map<Integer,NBTTagCompound> tiles) {
        if (volume(width, height, length) != blocks.length || skipped.length() > blocks.length)
            throw new IllegalArgumentException("volume");
        this.tiles = new HashMap<>();
        for (Map.Entry<Integer, NBTTagCompound> entry : tiles.entrySet()) {
            int index = entry.getKey();
            if (index < 0 || index >= blocks.length || skipped.get(index)) throw new IllegalArgumentException("tile index");
            NBTTagCompound tag = entry.getValue();
            if (!tag.hasKey("id", 8)) throw new IllegalArgumentException("tile id");
            this.tiles.put(index, at(tag, BlockPos.ORIGIN));
        }
        this.width = width;
        this.height = height;
        this.length = length;
        this.blocks = blocks.clone();
        this.skipped = (BitSet) skipped.clone();
        for (int i = skipped.nextSetBit(0); i >= 0; i = skipped.nextSetBit(i + 1))
            if (blocks[i] != 0) throw new IllegalArgumentException("skipped block");
    }

    public static int volume(int x, int y, int z) {
        if (x < 1 || y < 1 || z < 1 || y > 256 || (long) x * z > Integer.MAX_VALUE / y) throw new IllegalArgumentException("volume");
        return x * y * z;
    }

    public static int encode(IBlockState state) {
        Block block = state.getBlock();
        int id = Block.getIdFromBlock(block);
        if (id < 0 || id > Integer.MAX_VALUE >>> 4) throw new IllegalArgumentException("block id");
        int metadata = block.getMetaFromState(state);
        if (metadata < 0 || metadata > 15) throw new IllegalArgumentException("block metadata");
        return (id << 4) | metadata;
    }

    public static IBlockState decode(int code) {
        int id = code >>> 4;
        Block block = Block.getBlockById(id);
        if (block == null || Block.getIdFromBlock(block) != id) throw new IllegalArgumentException("unknown block " + id);
        IBlockState state = block.getStateFromMeta(code & 15);
        if (encode(state) != code) throw new IllegalArgumentException("unknown variant " + code);
        return state;
    }

    /** Optional material on a tool request. The same registry-ID/metadata pair is used by structures. */
    public static IBlockState material(int code) {
        if (code < 0) return null;
        try { return decode(code); }
        catch (IllegalArgumentException | IndexOutOfBoundsException invalid) { return null; }
    }

    public static NBTTagCompound at(NBTTagCompound tag, BlockPos position) {
        if (tag == null) return null;
        NBTTagCompound copy = tag.copy();
        copy.setInteger("x", position.getX());
        copy.setInteger("y", position.getY());
        copy.setInteger("z", position.getZ());
        return copy;
    }

    public NBTTagCompound tile(int index) {
        NBTTagCompound tag = tiles.get(index);
        return tag == null ? null : tag.copy();
    }

    public StructureData without(BitSet cells) {
        if (cells.isEmpty()) return this;
        int[] copy = blocks.clone();
        BitSet holes = (BitSet)skipped.clone();
        holes.or(cells);
        Map<Integer,NBTTagCompound> kept = new HashMap<>(tiles);
        for (int i=cells.nextSetBit(0); i>=0; i=cells.nextSetBit(i+1)) {
            copy[i] = 0;
            kept.remove(i);
        }
        return new StructureData(width,height,length,copy,holes,kept);
    }

    public int size() { return blocks.length; }
    public boolean skipped(int index) { return skipped.get(index); }
    public int skippedCount() { return skipped.cardinality(); }
    public int code(int index) { return blocks[index]; }
    public int index(int x, int y, int z) { return (y * length + z) * width + x; }
    public BlockPos offset(int i) { return new BlockPos(i % width, i / (width * length), i / width % length); }
    public Box bounds(BlockPos anchor) { return new Box(anchor, anchor.add(width - 1, height - 1, length - 1)); }

    public StructureData transformed(Orientation orientation) {
        if (orientation.isIdentity()) return this;
        int[] dims = orientation.dimensions(width, height, length);
        int[] result = new int[volume(dims[0], dims[1], dims[2])];
        BitSet omitted = new BitSet();
        Map<Integer, NBTTagCompound> moved = new HashMap<>();
        Map<Integer, Integer> palette = new HashMap<>();
        for (int i = 0; i < blocks.length; i++) {
            BlockPos pos = orientation.offset(offset(i), width, height, length);
            int dest = (pos.getY() * dims[2] + pos.getZ()) * dims[0] + pos.getX();
            int code = skipped.get(i) ? -1 : palette.computeIfAbsent(blocks[i], key -> {
                try { return (int)encode(orientation.state(decode(key))); }
                catch (RuntimeException unsupported) { return -1; }
            });
            if (code < 0) omitted.set(dest);
            else {
                result[dest] = code;
                if (tiles.containsKey(i)) {
                    try { moved.put(dest,MicroTiles.transform(tiles.get(i),orientation)); }
                    catch (RuntimeException unsupported) { omitted.set(dest); result[dest]=0; }
                }
            }
        }
        return new StructureData(dims[0], dims[1], dims[2], result, omitted, moved);
    }

    public boolean sameBlocks(StructureData other) {
        return width == other.width && length == other.length && height == other.height
                && Arrays.equals(blocks, other.blocks) && skipped.equals(other.skipped) && tiles.equals(other.tiles);
    }

    public void write(ByteBuf buf) {
        boolean wide = Arrays.stream(blocks).anyMatch(code -> code > 65535);
        buf.writeInt(wide ? -width : width).writeInt(height).writeInt(length);
        for (int block : blocks) {
            if (wide) buf.writeInt(block); else buf.writeShort(block);
        }
        byte[] mask = skipped.toByteArray();
        buf.writeInt(mask.length).writeBytes(mask);
        buf.writeInt(tiles.size());
        for (Map.Entry<Integer, NBTTagCompound> entry : tiles.entrySet()) {
            buf.writeInt(entry.getKey());
            int header = buf.writerIndex();
            buf.writeInt(0);
            try { CompressedStreamTools.write(entry.getValue(), new ByteBufOutputStream(buf)); }
            catch (IOException ex) { throw new IllegalArgumentException("tile data", ex); }
            buf.setInt(header, buf.writerIndex() - header - 4);
        }
    }

    public static StructureData read(ByteBuf buf) {
        return read(buf, Limits.UNLIMITED);
    }

    public static StructureData read(ByteBuf buf, Limits limits) {
        return read(buf, limits, false);
    }

    public static StructureData readImport(ByteBuf buf, Limits limits) {
        return read(buf, limits, true);
    }

    private static StructureData read(ByteBuf buf, Limits limits, boolean imported) {
        int x = buf.readInt(), y = buf.readInt(), z = buf.readInt();
        boolean wide = x < 0;
        if (wide) x = -x;
        int stride = wide ? 4 : 2;
        int count = volume(x, y, z);
        if (limits.exceeds(Limits.VOLUME, count) || buf.readableBytes() < (long) count * stride + 4) throw new IllegalArgumentException("truncated structure");
        // Blocks/Data arrays and tile compounds are also present in the uncompressed file.
        long contentBytes = (long)stride * count;
        if (imported && limits.exceeds(Limits.FILE_BYTES, contentBytes)) throw new IllegalArgumentException("import size");
        int[] blocks = new int[count];
        for (int i = 0; i < count; i++) blocks[i] = wide ? buf.readInt() : buf.readUnsignedShort();
        int maskSize = buf.readInt();
        if (maskSize < 0 || maskSize > (count + 7L) / 8 || maskSize > buf.readableBytes()) throw new IllegalArgumentException("skip mask");
        byte[] mask = new byte[maskSize];
        buf.readBytes(mask);
        int tileCount = buf.readInt();
        if (tileCount < 0 || tileCount > count || tileCount > buf.readableBytes() / 8) throw new IllegalArgumentException("tile count");
        Map<Integer, NBTTagCompound> tiles = new HashMap<>();
        for (int i = 0; i < tileCount; i++) {
            int index = buf.readInt(), length = buf.readInt();
            if (index < 0 || index >= count || tiles.containsKey(index) || length < 1 || length > buf.readableBytes())
                throw new IllegalArgumentException("invalid tile entry");
            // A network compound has three extra bytes for the root type and empty name.
            contentBytes += Math.max(0, length - 3);
            if (imported && limits.exceeds(Limits.FILE_BYTES, contentBytes)) throw new IllegalArgumentException("import size");
            ByteBuf bytes = buf.readSlice(length);
            try {
                tiles.put(index, CompressedStreamTools.read(new ByteBufInputStream(bytes), new NBTSizeTracker(1024L + 128L * length)));
            } catch (IOException ex) { throw new IllegalArgumentException("invalid tile NBT", ex); }
            if (bytes.isReadable()) throw new IllegalArgumentException("trailing tile data");
        }
        return new StructureData(x, y, z, blocks, BitSet.valueOf(mask), tiles);
    }
}
