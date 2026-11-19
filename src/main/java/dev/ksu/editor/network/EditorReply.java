package dev.ksu.editor.network;

import dev.ksu.editor.tool.Box;
import io.netty.buffer.ByteBuf;
import java.util.Locale;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

public final class EditorReply implements IMessage {
    public enum Result {
        OPENED, CLOSED, DENIED, SELECTED, CLEARED, CHANGED, UNDONE, REDONE,
        NO_CHANGE, INVALID, LIMIT, RANGE, UNLOADED, PROTECTED, CONFLICT, EMPTY, BUSY, MATERIAL;
        public String key() { return "ksu.result." + name().toLowerCase(Locale.ROOT); }
    }

    public Result result;
    public long session;
    public int dimension, count, undo, redo, reach;
    public Box selection;

    public EditorReply() {}
    public EditorReply(Result result, long session, int dimension) {
        this.result = result;
        this.session = session;
        this.dimension = dimension;
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeByte(result.ordinal()).writeLong(session).writeInt(dimension).writeInt(count)
            .writeByte(undo).writeByte(redo).writeBoolean(selection != null);
        if (result == Result.OPENED) buf.writeShort(reach);
        if (selection != null) buf.writeLong(selection.min.toLong()).writeLong(selection.max.toLong());
    }

    @Override public void fromBytes(ByteBuf buf) {
        result = Result.values()[buf.readUnsignedByte()];
        session = buf.readLong();
        dimension = buf.readInt();
        count = buf.readInt();
        undo = buf.readUnsignedByte();
        redo = buf.readUnsignedByte();
        boolean hasSelection = buf.readBoolean();
        if (result == Result.OPENED) reach = buf.readUnsignedShort();
        if (hasSelection) selection = new Box(BlockPos.fromLong(buf.readLong()), BlockPos.fromLong(buf.readLong()));
    }
}
