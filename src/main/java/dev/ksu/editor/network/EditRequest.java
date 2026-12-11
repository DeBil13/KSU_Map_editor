package dev.ksu.editor.network;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.PenStroke;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.LineStroke;
import dev.ksu.editor.tool.PathTool;
import dev.ksu.editor.tool.StrokeProfile;
import dev.ksu.editor.server.ServerRules;
import dev.ksu.editor.structure.*;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Map;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import dev.ksu.editor.tool.brush.BrushAssets;
import dev.ksu.editor.tool.brush.BrushDab;

/** Gestures and bounded structure snapshots. The server plans every world write. */
public final class EditRequest implements IMessage {
    public enum Action { OPEN, CLOSE, APPLY, CLEAR, UNDO, REDO, VIEW, STRUCTURE, RESIZE, CENTER, WATCH, FILL }

    public Action action;
    public long session;
    public ToolSettings settings;
    public StrokeProfile profile;
    public List<Vec3d> linePath = Collections.emptyList();
    public boolean lineClosed;
    public List<Vec3d> penPath = Collections.emptyList();
    public Set<BlockPos> penCenters = Collections.emptySet();
    public BlockPos a = BlockPos.ORIGIN, b = BlockPos.ORIGIN;
    public int viewDistance, material;
    public EditorView view;
    public Set<Integer> maskBlocks = Collections.emptySet();
    public StructureAction operation;
    public net.minecraft.util.EnumFacing face;
    public int faceOffset;
    public List<BrushAssets.Material> palette = Collections.emptyList();
    public BrushDab dab;
    public boolean fillOnly, includeAir;
    public net.minecraft.util.EnumFacing placementFace = net.minecraft.util.EnumFacing.UP;
    public int stage;
    public Orientation orientation = Orientation.IDENTITY;
    public StructureData data;
    public Mask mask = Mask.OFF;

    public EditRequest() {}
    public EditRequest(Action action, long session) {
        this.action = action;
        this.session = session;
    }

    public EditTransfer.Kind transferKind() {
        if (action == Action.FILL) return EditTransfer.Kind.BRUSH;
        if (action == Action.STRUCTURE && operation == StructureAction.IMPORT) return EditTransfer.Kind.IMPORT;
        if (action == Action.APPLY && settings != null && settings.tool.brush) return EditTransfer.Kind.BRUSH;
        if (action == Action.APPLY && settings != null && profile != null) return EditTransfer.Kind.PROFILE;
        if (action == Action.APPLY && settings != null && settings.tool == Tool.PEN) return EditTransfer.Kind.PEN;
        if (action == Action.APPLY && settings != null && settings.tool == Tool.LINE && LineStroke.INSTANCE.editsNodes(settings))
            return EditTransfer.Kind.LINE;
        return null;
    }

    public void setLineGeometry(List<Vec3d> path, boolean closed) {
        linePath = path;
        lineClosed = closed;
        a = new BlockPos(path.get(0));
        b = new BlockPos(path.get(path.size() - (closed ? 2 : 1)));
    }

    public void setPenGeometry(List<Vec3d> path, Set<BlockPos> cachedCells, Limits limits) {
        a = new BlockPos(path.get(0));
        penPath = Collections.emptyList();
        penCenters = cachedCells;
        if (!cachedCells.isEmpty()) return;
        // A vertex occupies the space of three packed cells. Keep both encodings within the host's transfer budget.
        if (limits.exceeds(Limits.CENTERS, 3L * path.size())) penCenters = PenStroke.centers(path, limits);
        else penPath = path;
    }

    @Override public void toBytes(ByteBuf buf) {
        buf.writeByte(action.ordinal()).writeLong(session);
        if (action == Action.FILL) {
            buf.writeInt(material).writeBoolean(fillOnly);
            writeMask(buf);
            BrushAssets.writeMaterials(buf,palette);
        }
        if (action == Action.STRUCTURE) {
            buf.writeByte(operation.ordinal());
            if (operation == StructureAction.CONFIRM || operation == StructureAction.CANCEL) buf.writeInt(stage);
            if (operation == StructureAction.CONFIRM) {
                buf.writeLong(a.toLong());
                orientation.write(buf);
                buf.writeBoolean(fillOnly).writeBoolean(includeAir).writeByte(placementFace.getIndex());
                writeMask(buf);
            }
            if (operation == StructureAction.IMPORT) data.write(buf);
        }
        if (action == Action.CENTER) buf.writeLong(a.toLong());
        if (action == Action.RESIZE) buf.writeByte(face.getIndex()).writeInt(faceOffset);
        if (action == Action.VIEW) {
            buf.writeLong(a.toLong()).writeByte(viewDistance);
            EditorView.write(buf,view);
        }
        if (action == Action.APPLY) {
            buf.writeByte(settings.tool.ordinal()).writeLong(a.toLong()).writeLong(b.toLong())
                .writeInt(material);
            writeMask(buf);
            PacketBuffer packet = new PacketBuffer(buf);
            if (settings.tool.brush) dab.write(packet);
            if (profile != null) {
                packet.writeVarInt(-1);
                profile.write(packet);
            } else if (settings.tool == Tool.PEN) writePen(packet);
            else if (settings.tool == Tool.LINE) writeLine(packet);
            packet.writeVarInt(settings.tool.parameters.size());
            for (ToolParameter<?> parameter : settings.tool.parameters) {
                packet.writeString(parameter.id);
                packet.writeString(settings.format(parameter));
            }
        }
    }

    public String operationName() {
        if (settings != null && settings.tool.brush) {
            String mode = settings.get(dev.ksu.editor.tool.brush.BrushOptions.operation(settings.tool));
            return settings.tool.id+"/"+mode;
        }
        if (operation != null && action == Action.STRUCTURE) return action+"/"+operation;
        return settings == null ? action.name() : settings.tool.id;
    }

    public boolean isBrushPress() {
        return action == Action.APPLY && settings != null && settings.tool.brush && dab != null && !dab.heldRepeat;
    }

    @Override public void fromBytes(ByteBuf buf) { read(buf, ServerRules.current()); }

    public void read(ByteBuf buf, Limits limits) {
        int code = buf.readUnsignedByte();
        action = code < Action.values().length ? Action.values()[code] : null;
        session = buf.readLong();
        if (action == Action.FILL) {
            material = buf.readInt(); fillOnly = buf.readBoolean();
            readMask(buf);
            if (limits.exceeds(Limits.ASSET_BYTES,buf.readableBytes())) throw new IllegalArgumentException("fill palette size");
            palette = BrushAssets.readMaterials(buf,limits);
        }
        if (action == Action.STRUCTURE) {
            try {
                code = buf.readUnsignedByte();
                if (code >= StructureAction.values().length) return;
                operation = StructureAction.values()[code];
                if (operation == StructureAction.CONFIRM || operation == StructureAction.CANCEL) stage = buf.readInt();
                if (operation == StructureAction.CONFIRM) {
                    a = BlockPos.fromLong(buf.readLong());
                    orientation = Orientation.read(buf);
                    fillOnly = buf.readBoolean();
                    includeAir = buf.readBoolean();
                    placementFace = net.minecraft.util.EnumFacing.VALUES[buf.readUnsignedByte()];
                    readMask(buf);
                }
                if (operation == StructureAction.IMPORT) data = StructureData.readImport(buf, limits);
            } catch (IllegalArgumentException | IndexOutOfBoundsException malformed) {
                operation = null;
            }
        }
        if (action == Action.CENTER) a = BlockPos.fromLong(buf.readLong());
        if (action == Action.RESIZE && buf.readableBytes() == 5) {
            int index = buf.readUnsignedByte();
            if (index < net.minecraft.util.EnumFacing.VALUES.length) face = net.minecraft.util.EnumFacing.VALUES[index];
            faceOffset = buf.readInt();
        }
        if (action == Action.VIEW) {
            a = BlockPos.fromLong(buf.readLong());
            viewDistance = buf.readUnsignedByte();
            try { view = EditorView.read(buf); }
            catch (IllegalArgumentException | IndexOutOfBoundsException invalid) { action = null; }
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
                readMask(buf);
                PacketBuffer packet = new PacketBuffer(buf);
                if (tool.brush) dab = BrushDab.read(packet,limits);
                profile = null;
                if (tool.path != null) {
                    int offset = packet.readerIndex();
                    if (packet.readVarInt() == -1) {
                        profile = StrokeProfile.read(packet, tool, limits);
                        if (!a.equals(new BlockPos(profile.line.get(0))) ||
                                !b.equals(new BlockPos(profile.line.get(profile.line.size()-1)))) throw new IllegalArgumentException("profile endpoints");
                    } else {
                        packet.readerIndex(offset);
                        if (tool == Tool.PEN) readPen(packet, limits);
                        else readLine(packet, limits);
                    }
                }
                settings = readSettings(tool, packet);
                if (tool == Tool.LINE && settings != null && LineStroke.INSTANCE.editsNodes(settings) == (profile == null && linePath.isEmpty()))
                    settings = null;
            } catch (RuntimeException invalid) {
                settings = null;
            }
        }
    }

    private void writeLine(PacketBuffer packet) {
        if (!LineStroke.INSTANCE.editsNodes(settings)) { packet.writeVarInt(0); return; }
        if (linePath.isEmpty()) {
            // Two-endpoint callers can still submit an ordinary straight segment.
            packet.writeVarInt(2);
            packet.writeBoolean(false);
            writePoint(packet, new Vec3d(a).add(.5, .5, .5));
            writePoint(packet, new Vec3d(b).add(.5, .5, .5));
            return;
        }
        int count = linePath.size() - (lineClosed ? 1 : 0);
        packet.writeVarInt(count);
        packet.writeBoolean(lineClosed);
        for (int i = 0; i < count; i++) writePoint(packet, linePath.get(i));
    }

    private void readLine(PacketBuffer packet, Limits limits) {
        linePath = Collections.emptyList();
        lineClosed = false;
        int count = packet.readVarInt();
        if (count == 0) return;
        boolean closed = packet.readBoolean();
        LineStroke.INSTANCE.checkNodeCount(count, limits);
        if (count < (closed ? 3 : 2) || count > packet.readableBytes() / (3 * Double.BYTES))
            throw new IllegalArgumentException("line node count");
        List<Vec3d> path = new ArrayList<>(count);
        for (int i = 0; i < count; i++) path.add(readPoint(packet));
        if (!a.equals(new BlockPos(path.get(0))) || !b.equals(new BlockPos(path.get(count - 1))))
            throw new IllegalArgumentException("line endpoints");
        if (closed) path.add(path.get(0));
        linePath = path;
        lineClosed = closed;
    }

    private static void writePoint(PacketBuffer packet, Vec3d p) {
        packet.writeDouble(p.x).writeDouble(p.y).writeDouble(p.z);
    }

    private static Vec3d readPoint(PacketBuffer packet) {
        Vec3d p = new Vec3d(packet.readDouble(), packet.readDouble(), packet.readDouble());
        if (!PathTool.inWorld(p)) throw new IllegalArgumentException("path coordinate");
        return p;
    }

    // Packed world positions retain the full Minecraft coordinate range across transfer frames.
    private void writePen(PacketBuffer packet) {
        if (!penPath.isEmpty()) {
            packet.writeVarInt(0);
            packet.writeVarInt(penPath.size());
            for (Vec3d p : penPath) writePoint(packet, p);
            return;
        }
        if (penCenters.isEmpty()) throw new IllegalArgumentException("stroke size");
        packet.writeVarInt(penCenters.size());
        for (BlockPos p : penCenters) {
            if (p.getY() < 0 || p.getY() > 255) throw new IllegalArgumentException("stroke coordinates");
            packet.writeLong(p.toLong());
        }
    }

    private void readPen(PacketBuffer packet, Limits limits) {
        penCenters = Collections.emptySet();
        penPath = Collections.emptyList();
        int count = packet.readVarInt();
        if (count == 0) { readPenPath(packet, limits); return; }
        if (count < 1 || limits.exceeds(Limits.CENTERS, count) || count > packet.readableBytes() / Long.BYTES)
            throw new IllegalArgumentException("stroke size");
        Set<BlockPos> centers = new LinkedHashSet<>();
        for (int i = 0; i < count; i++) {
            BlockPos p = BlockPos.fromLong(packet.readLong());
            if (p.getY() < 0 || p.getY() > 255 || (i == 0 && !p.equals(a)) || !centers.add(p))
                throw new IllegalArgumentException("stroke coordinates");
        }
        penCenters = centers;
    }

    // Long strokes can be represented by the flattened path without allocating one client entry per cell.
    private void readPenPath(PacketBuffer packet, Limits limits) {
        int count = packet.readVarInt();
        if (count < 2 || limits.exceeds(Limits.CENTERS, 3L * count) || count > packet.readableBytes() / (3 * Double.BYTES))
            throw new IllegalArgumentException("pen path length");
        List<Vec3d> path = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Vec3d p = readPoint(packet);
            if (i == 0 && !new BlockPos(p).equals(a)) throw new IllegalArgumentException("pen path coordinate");
            path.add(p);
        }
        penPath = path;
    }

    private void writeMask(ByteBuf buf) {
        buf.writeByte(mask.ordinal()).writeInt(maskBlocks.size());
        for (int id : maskBlocks) buf.writeInt(id);
    }

    private void readMask(ByteBuf buf) {
        int code = buf.readUnsignedByte(), count = buf.readInt();
        if (code >= Mask.values().length || count < 0 || count > buf.readableBytes()/4)
            throw new IllegalArgumentException("mask");
        mask = Mask.values()[code];
        Set<Integer> ids = new LinkedHashSet<>();
        for (int i=0; i<count; i++) {
            int id = buf.readInt();
            if (!ids.add(id)) throw new IllegalArgumentException("mask block");
        }
        maskBlocks = Collections.unmodifiableSet(ids);
    }

    private static ToolSettings readSettings(Tool tool, PacketBuffer packet) {
        int count = packet.readVarInt();
        if (count < 0 || count > tool.parameters.size()) return null;
        Map<String, ToolParameter<?>> remaining = new HashMap<>();
        for (ToolParameter<?> p : tool.parameters) remaining.put(p.id, p);
        ToolSettings result = new ToolSettings(tool);
        for (int i = 0; i < count; i++) {
            ToolParameter<?> p = remaining.remove(packet.readString(ToolParameter.MAX_TOKEN_LENGTH));
            if (p == null) return null;
            result.parse(p, packet.readString(ToolParameter.MAX_TOKEN_LENGTH));
        }
        remaining.remove(dev.ksu.editor.tool.ToolParameters.INCLUDE_AIR.id);
        remaining.remove(dev.ksu.editor.tool.ToolParameters.FILL_SOURCE.id);
        remaining.remove(dev.ksu.editor.tool.brush.BrushOptions.FACE_ANCHOR.id);
        remaining.remove(BrushShape.PARAMETER.id);
        remaining.remove(dev.ksu.editor.tool.ToolParameters.FILL_ONLY.id);
        return remaining.isEmpty() && !packet.isReadable() && result.ready() ? result : null;
    }
}
