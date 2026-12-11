package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Limits;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/** Per-gesture values. An unchanged palette or schematic collection is referenced by revision. */
public final class BrushDab {
    public long seed, revision;
    public boolean heldRepeat;
    public BrushAssets upload;
    public EnumFacing face = EnumFacing.UP;
    public BlockPos pivot;
    public int biome = 1;

    public void write(ByteBuf buf) {
        buf.writeLong(seed).writeLong(revision).writeByte(face.getIndex()).writeInt(biome).writeBoolean(heldRepeat).writeBoolean(pivot != null);
        if (pivot != null) buf.writeLong(pivot.toLong());
        buf.writeBoolean(upload != null);
        if (upload != null) upload.write(buf);
    }

    public static BrushDab read(ByteBuf buf, Limits limits) {
        BrushDab dab = new BrushDab();
        dab.seed = buf.readLong();
        dab.revision = buf.readLong();
        int index = buf.readUnsignedByte();
        if (index >= EnumFacing.VALUES.length || dab.revision < 0) throw new IllegalArgumentException("brush header");
        dab.face = EnumFacing.VALUES[index];
        dab.biome = buf.readInt();
        dab.heldRepeat = buf.readBoolean();
        if (buf.readBoolean()) dab.pivot = BlockPos.fromLong(buf.readLong());
        if (buf.readBoolean()) {
            int start = buf.readerIndex();
            dab.upload = BrushAssets.read(buf, limits);
            if (limits.exceeds(Limits.ASSET_BYTES, (long)buf.readerIndex()-start)) throw new IllegalArgumentException("brush resource bytes");
        }
        return dab;
    }
}
