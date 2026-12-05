package dev.ksu.editor.network;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.structure.*;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

public final class EditorReply implements IMessage {
    public enum Result {
        OPENED, CLOSED, DENIED, SELECTED, CLEARED, CHANGED, UNDONE, REDONE,
        NO_CHANGE, INVALID, LIMIT, RANGE, UNLOADED, PROTECTED, CONFLICT, EMPTY, BUSY, MATERIAL,
        NO_SELECTION, NO_CLIP, BLOCK_DATA, STALE, ORIENTATION, STAGED, COPIED, EXPORT_READY, CANCELLED, MASKED, WRITE_FAILED, MEMORY;
        public String key() { return "ksu.result." + name().toLowerCase(Locale.ROOT); }
    }

    public Result result;
    public long session, resumeToken;
    public int dimension, count, undo, redo;
    public Limits limits = Limits.UNLIMITED;
    public Box selection;
    public int stage, skipped;
    public boolean clipboard;
    public StructureData data;
    public StructureAction operation;
    public BlockPos anchor, failureAt;

    public EditorReply() {}
    public EditorReply(Result result, long session, int dimension) {
        this.result = result;
        this.session = session;
        this.dimension = dimension;
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeByte(result.ordinal()).writeLong(session).writeInt(dimension).writeInt(count)
            .writeInt(undo).writeInt(redo).writeBoolean(selection != null);
        buf.writeBoolean(clipboard).writeInt(stage);
        if (result == Result.CONFLICT || result == Result.WRITE_FAILED) {
            buf.writeBoolean(failureAt != null);
            if (failureAt != null) buf.writeLong(failureAt.toLong());
        }
        if (result == Result.CHANGED || result == Result.NO_CHANGE) {
            buf.writeInt(skipped).writeBoolean(data != null);
            if (data != null) data.write(buf);
        }
        if (result == Result.STAGED) {
            buf.writeByte(operation.ordinal()).writeLong(anchor.toLong());
            data.write(buf);
        } else if (result == Result.EXPORT_READY || result == Result.COPIED) data.write(buf);
        if (result == Result.OPENED) { buf.writeLong(resumeToken); limits.write(buf); }
        if (selection != null) buf.writeLong(selection.min.toLong()).writeLong(selection.max.toLong())
                .writeByte(selection.volume.shape.ordinal()).writeByte(selection.volume.axis);
    }

    @Override public void fromBytes(ByteBuf buf) { read(buf, Limits.UNLIMITED); }

    public void read(ByteBuf buf, Limits policy) {
        result = Result.values()[buf.readUnsignedByte()];
        session = buf.readLong();
        dimension = buf.readInt();
        count = buf.readInt();
        undo = buf.readInt();
        redo = buf.readInt();
        boolean hasSelection = buf.readBoolean();
        clipboard = buf.readBoolean();
        stage = buf.readInt();
        if ((result == Result.CONFLICT || result == Result.WRITE_FAILED) && buf.readBoolean())
            failureAt = BlockPos.fromLong(buf.readLong());
        if (result == Result.CHANGED || result == Result.NO_CHANGE) {
            skipped = buf.readInt();
            if (buf.readBoolean()) data = StructureData.read(buf,policy);
        }
        if (result == Result.STAGED) {
            operation = StructureAction.values()[buf.readUnsignedByte()];
            anchor = BlockPos.fromLong(buf.readLong());
            data = StructureData.read(buf, policy);
        } else if (result == Result.EXPORT_READY || result == Result.COPIED) data = StructureData.read(buf, policy);
        if (result == Result.OPENED) { resumeToken = buf.readLong(); limits = Limits.read(buf); }
        if (hasSelection) selection = new Box(BlockPos.fromLong(buf.readLong()), BlockPos.fromLong(buf.readLong()),
                BrushShape.values()[buf.readUnsignedByte()], buf.readUnsignedByte());
    }
}
