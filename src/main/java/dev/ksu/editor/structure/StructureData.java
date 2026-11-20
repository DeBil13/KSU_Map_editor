package dev.ksu.editor.structure;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;

/** Immutable snapshot in classic schematic order: X fastest, then Z, then Y. */
public final class StructureData {
    public final int width, height, length;
    private final char[] blocks;
    private final BitSet skipped;

    public StructureData(int width, int height, int length, char[] blocks) {
        this(width, height, length, blocks, new BitSet());
    }

    public StructureData(int width, int height, int length, char[] blocks, BitSet skipped) {
        if (volume(width, height, length) != blocks.length || skipped.length() > blocks.length)
            throw new IllegalArgumentException("volume");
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

    public static char encode(IBlockState state) {
        Block block = state.getBlock();
        int id = Block.getIdFromBlock(block);
        if (id < 0 || id > 4095) throw new IllegalArgumentException("block id");
        int metadata = block.getMetaFromState(state);
        if (metadata < 0 || metadata > 15) throw new IllegalArgumentException("block metadata");
        return (char) ((id << 4) | metadata);
    }

    public static IBlockState decode(char code) {
        int id = code >>> 4;
        Block block = Block.getBlockById(id);
        if (block == null || Block.getIdFromBlock(block) != id) throw new IllegalArgumentException("unknown block " + id);
        IBlockState state = block.getStateFromMeta(code & 15);
        if (encode(state) != code) throw new IllegalArgumentException("unknown variant " + (int) code);
        return state;
    }

    public int size() { return blocks.length; }
    public boolean skipped(int index) { return skipped.get(index); }
    public int skippedCount() { return skipped.cardinality(); }
    public char code(int index) { return blocks[index]; }
    public int index(int x, int y, int z) { return (y * length + z) * width + x; }
    public BlockPos offset(int i) { return new BlockPos(i % width, i / (width * length), i / width % length); }
    public Box bounds(BlockPos anchor) { return new Box(anchor, anchor.add(width - 1, height - 1, length - 1)); }

    public StructureData transformed(Orientation orientation) {
        if (orientation.isIdentity()) return this;
        int[] dims = orientation.dimensions(width, height, length);
        char[] result = new char[volume(dims[0], dims[1], dims[2])];
        BitSet omitted = new BitSet();
        Map<Character, Character> palette = new HashMap<>();
        for (int i = 0; i < blocks.length; i++) {
            BlockPos pos = orientation.offset(offset(i), width, height, length);
            int dest = (pos.getY() * dims[2] + pos.getZ()) * dims[0] + pos.getX();
            if (skipped.get(i)) omitted.set(dest);
            else result[dest] = palette.computeIfAbsent(blocks[i], key -> encode(orientation.state(decode(key))));
        }
        return new StructureData(dims[0], dims[1], dims[2], result, omitted);
    }

    public boolean sameBlocks(StructureData other) {
        return width == other.width && length == other.length && height == other.height
                && Arrays.equals(blocks, other.blocks) && skipped.equals(other.skipped);
    }

    public void write(ByteBuf buf) {
        buf.writeInt(width).writeInt(height).writeInt(length);
        for (char block : blocks) buf.writeShort(block);
        byte[] mask = skipped.toByteArray();
        buf.writeInt(mask.length).writeBytes(mask);
    }

    public static StructureData read(ByteBuf buf) {
        return read(buf, Limits.UNLIMITED);
    }

    public static StructureData read(ByteBuf buf, Limits limits) {
        int x = buf.readInt(), y = buf.readInt(), z = buf.readInt();
        int count = volume(x, y, z);
        if (limits.exceeds(Limits.VOLUME, count) || buf.readableBytes() < (long) count * 2 + 4) throw new IllegalArgumentException("truncated structure");
        char[] blocks = new char[count];
        for (int i = 0; i < count; i++) blocks[i] = (char) buf.readUnsignedShort();
        int maskSize = buf.readInt();
        if (maskSize < 0 || maskSize > (count + 7L) / 8 || maskSize > buf.readableBytes()) throw new IllegalArgumentException("skip mask");
        byte[] mask = new byte[maskSize];
        buf.readBytes(mask);
        return new StructureData(x, y, z, blocks, BitSet.valueOf(mask));
    }
}
