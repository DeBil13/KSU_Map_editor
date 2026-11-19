package dev.ksu.editor.network;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.Tool;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

/** Fixed-size payloads. An edit describes a gesture, never an arbitrary list of block writes. */
public final class EditRequest implements IMessage {
    public enum Action { OPEN, CLOSE, APPLY, CLEAR, UNDO, REDO, VIEW }

    public Action action;
    public long session;
    public Tool tool;
    public BlockPos a = BlockPos.ORIGIN, b = BlockPos.ORIGIN;
    public int radius = 3, step = 1, level, diameter = 1, material, maskBlock;
    public Mask mask = Mask.OFF;

    public EditRequest() {}
    public EditRequest(Action action, long session) {
        this.action = action;
        this.session = session;
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeByte(action.ordinal()).writeLong(session);
        if (action == Action.VIEW) buf.writeLong(a.toLong()).writeByte(radius);
        if (action == Action.APPLY) {
            buf.writeByte(tool.ordinal()).writeLong(a.toLong()).writeLong(b.toLong())
                .writeByte(radius).writeByte(step).writeShort(level).writeByte(diameter)
                .writeInt(material).writeByte(mask.ordinal()).writeInt(maskBlock);
        }
    }

    @Override public void fromBytes(ByteBuf buf) {
        int code = buf.readUnsignedByte();
        action = code < Action.values().length ? Action.values()[code] : null;
        session = buf.readLong();
        if (action == Action.VIEW) {
            a = BlockPos.fromLong(buf.readLong());
            radius = buf.readUnsignedByte();
        }
        if (action == Action.APPLY) {
            code = buf.readUnsignedByte();
            tool = code < Tool.values().length ? Tool.values()[code] : null;
            a = BlockPos.fromLong(buf.readLong());
            b = BlockPos.fromLong(buf.readLong());
            radius = buf.readUnsignedByte();
            step = buf.readUnsignedByte();
            level = buf.readShort();
            diameter = buf.readUnsignedByte();
            material = buf.readInt();
            code = buf.readUnsignedByte();
            mask = code < Mask.values().length ? Mask.values()[code] : null;
            maskBlock = buf.readInt();
        }
    }
}
