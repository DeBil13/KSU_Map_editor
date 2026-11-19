package dev.ksu.editor.network;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.structure.*;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Map;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

/** Gestures and bounded structure snapshots. The server plans every world write. */
public final class EditRequest implements IMessage {
    public enum Action { OPEN, CLOSE, APPLY, CLEAR, UNDO, REDO, VIEW, STRUCTURE }

    public Action action;
    public long session;
    public ToolSettings settings;
    public Set<BlockPos> penCenters = Collections.emptySet();
    public BlockPos a = BlockPos.ORIGIN, b = BlockPos.ORIGIN;
    public int viewDistance, material, maskBlock;
    public StructureAction operation;
    public int stage;
    public Orientation orientation = Orientation.IDENTITY;
    public StructureData data;
    public Mask mask = Mask.OFF;

    public EditRequest() {}
    public EditRequest(Action action, long session) {
        this.action = action;
        this.session = session;
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeByte(action.ordinal()).writeLong(session);
        if (action == Action.STRUCTURE) {
            buf.writeByte(operation.ordinal());
            if (operation == StructureAction.CONFIRM || operation == StructureAction.CANCEL) buf.writeInt(stage);
            if (operation == StructureAction.CONFIRM) {
                buf.writeLong(a.toLong());
                orientation.write(buf);
            }
            if (operation == StructureAction.IMPORT) data.write(buf);
        }
        if (action == Action.VIEW) buf.writeLong(a.toLong()).writeByte(viewDistance);
        if (action == Action.APPLY) {
            buf.writeByte(settings.tool.ordinal()).writeLong(a.toLong()).writeLong(b.toLong())
                .writeInt(material).writeByte(mask.ordinal()).writeInt(maskBlock);
            PacketBuffer packet = new PacketBuffer(buf);
            if (settings.tool == Tool.PEN) writePen(packet);
            packet.writeVarInt(settings.tool.parameters.size());
            for (ToolParameter<?> parameter : settings.tool.parameters) {
                packet.writeString(parameter.id);
                packet.writeString(settings.format(parameter));
            }
        }
    }

    @Override public void fromBytes(ByteBuf buf) {
        int code = buf.readUnsignedByte();
        action = code < Action.values().length ? Action.values()[code] : null;
        session = buf.readLong();
        if (action == Action.STRUCTURE) {
            try {
                code = buf.readUnsignedByte();
                if (code >= StructureAction.values().length) return;
                operation = StructureAction.values()[code];
                if (operation == StructureAction.CONFIRM || operation == StructureAction.CANCEL) stage = buf.readInt();
                if (operation == StructureAction.CONFIRM) {
                    a = BlockPos.fromLong(buf.readLong());
                    orientation = Orientation.read(buf);
                }
                if (operation == StructureAction.IMPORT) data = StructureData.read(buf);
            } catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
                operation = null;
            }
        }
        if (action == Action.VIEW) {
            a = BlockPos.fromLong(buf.readLong());
            viewDistance = buf.readUnsignedByte();
        }
        if (action == Action.APPLY) {
            settings = null;
            try {
                code = buf.readUnsignedByte();
                if (code >= Tool.values().length) return;
                Tool tool = Tool.values()[code];
                a = BlockPos.fromLong(buf.readLong());
                b = BlockPos.fromLong(buf.readLong());
                material = buf.readInt();
                code = buf.readUnsignedByte();
                if (code >= Mask.values().length) return;
                mask = Mask.values()[code];
                maskBlock = buf.readInt();
                PacketBuffer packet = new PacketBuffer(buf);
                if (tool == Tool.PEN) penCenters = readPen(packet);
                settings = readSettings(tool, packet);
            } catch (RuntimeException invalid) {
                settings = null;
            }
        }
    }

    // One five-byte entry per occupied center cell, independent of the number of editable knots.
    // A continuous stroke of at most BLOCKS distinct cells can span at most BLOCKS - 1 on either axis.
    private void writePen(PacketBuffer packet) {
        if (penCenters.isEmpty() || penCenters.size() > Limits.BLOCKS) throw new IllegalArgumentException("stroke size");
        packet.writeVarInt(penCenters.size());
        for (BlockPos p : penCenters) {
            int dx = p.getX() - a.getX(), dz = p.getZ() - a.getZ();
            if (Math.abs(dx) >= Limits.BLOCKS || Math.abs(dz) >= Limits.BLOCKS || p.getY() < 0 || p.getY() > 255)
                throw new IllegalArgumentException("stroke coordinates");
            packet.writeShort(dx).writeByte(p.getY()).writeShort(dz);
        }
    }

    private Set<BlockPos> readPen(PacketBuffer packet) {
        int count = packet.readVarInt();
        if (count < 1 || count > Limits.BLOCKS || packet.readableBytes() < count * 5)
            throw new IllegalArgumentException("stroke size");
        Set<BlockPos> centers = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            int dx = packet.readShort(), y = packet.readUnsignedByte(), dz = packet.readShort();
            BlockPos p = new BlockPos(a.getX() + dx, y, a.getZ() + dz);
            if (Math.abs(dx) >= Limits.BLOCKS || Math.abs(dz) >= Limits.BLOCKS || (i == 0 && !p.equals(a)) || !centers.add(p))
                throw new IllegalArgumentException("stroke coordinates");
        }
        return centers;
    }

    private static ToolSettings readSettings(Tool tool, PacketBuffer packet) {
        if (packet.readVarInt() != tool.parameters.size()) return null;
        Map<String, ToolParameter<?>> remaining = new HashMap<>();
        for (ToolParameter<?> p : tool.parameters) remaining.put(p.id, p);
        ToolSettings result = new ToolSettings(tool);
        for (int i = 0; i < tool.parameters.size(); i++) {
            ToolParameter<?> p = remaining.remove(packet.readString(ToolParameter.MAX_TOKEN_LENGTH));
            if (p == null) return null;
            result.parse(p, packet.readString(ToolParameter.MAX_TOKEN_LENGTH));
        }
        return !packet.isReadable() && result.ready() ? result : null;
    }
}
