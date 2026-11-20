package dev.ksu.editor.network;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.server.ServerRules;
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

    @Override public void fromBytes(ByteBuf buf) { read(buf, ServerRules.current()); }

    public void read(ByteBuf buf, Limits limits) {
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
                if (operation == StructureAction.IMPORT) data = StructureData.read(buf, limits);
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
                if (tool == Tool.PEN) penCenters = readPen(packet, limits);
                settings = readSettings(tool, packet);
            } catch (RuntimeException invalid) {
                settings = null;
            }
        }
    }

    // Packed world positions retain the full Minecraft coordinate range across transfer frames.
    private void writePen(PacketBuffer packet) {
        if (penCenters.isEmpty()) throw new IllegalArgumentException("stroke size");
        packet.writeVarInt(penCenters.size());
        for (BlockPos p : penCenters) {
            if (p.getY() < 0 || p.getY() > 255) throw new IllegalArgumentException("stroke coordinates");
            packet.writeLong(p.toLong());
        }
    }

    private Set<BlockPos> readPen(PacketBuffer packet, Limits limits) {
        int count = packet.readVarInt();
        if (count < 1 || limits.exceeds(Limits.CENTERS, count) || count > packet.readableBytes() / Long.BYTES)
            throw new IllegalArgumentException("stroke size");
        Set<BlockPos> centers = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            BlockPos p = BlockPos.fromLong(packet.readLong());
            if (p.getY() < 0 || p.getY() > 255 || (i == 0 && !p.equals(a)) || !centers.add(p))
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
