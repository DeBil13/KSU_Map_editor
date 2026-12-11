package dev.ksu.editor.network;

import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.brush.BrushOptions;
import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.shape.ShapeVolume;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Visual hints only. A peer never receives an editable session or a copy of its owner's model. */
public final class EditorView {
    private static final int MAX_DISPLAY_POINTS = 64;
    public final Vec3d camera;
    public final java.util.List<Vec3d> path;
    public final Tool tool;
    public final BlockPos cursor;
    public final ShapeVolume selection, footprint;
    public final int cone;
    public final String mode;

    public EditorView(Vec3d camera, Tool tool, String mode, BlockPos cursor, ShapeVolume selection, ShapeVolume footprint, int cone, java.util.List<Vec3d> line) {
        int count = Math.min(MAX_DISPLAY_POINTS,line.size());
        java.util.List<Vec3d> sampled = new java.util.ArrayList<>(count);
        for (int i=0; i<count; i++)
            sampled.add(line.get(count == 1 ? 0 : (int)((long)i*(line.size()-1)/(count-1))));
        this.path = java.util.Collections.unmodifiableList(sampled);
        this.camera = camera;
        this.tool = tool;
        this.mode = mode;
        this.cursor = cursor;
        this.selection = selection;
        this.footprint = footprint;
        this.cone = cone;
    }

    public BlockPos chunkTarget() {
        return new BlockPos(camera.x,Math.min(255,camera.y),camera.z);
    }

    static void write(ByteBuf out, EditorView v) {
        out.writeBoolean(v != null);
        if (v == null) return;
        out.writeDouble(v.camera.x).writeDouble(v.camera.y).writeDouble(v.camera.z);
        out.writeByte(v.tool.ordinal());
        if (v.tool.brush) out.writeByte(BrushOptions.operation(v.tool).choices.indexOf(v.mode));
        out.writeBoolean(v.cursor != null);
        if (v.cursor != null) out.writeLong(v.cursor.toLong());
        writeShape(out,v.selection);
        writeShape(out,v.footprint);
        out.writeByte(v.cone).writeByte(v.path.size());
        for (Vec3d point : v.path) out.writeDouble(point.x).writeDouble(point.y).writeDouble(point.z);
    }

    static EditorView read(ByteBuf in) {
        if (!in.readBoolean()) return null;
        Vec3d camera = new Vec3d(in.readDouble(),in.readDouble(),in.readDouble());
        if (!Double.isFinite(camera.x) || !Double.isFinite(camera.y) || !Double.isFinite(camera.z) || camera.y < 0 || camera.y > 258)
            throw new IllegalArgumentException("Invalid editor camera");
        Tool tool = Tool.values()[in.readUnsignedByte()];
        String mode = tool.brush ? BrushOptions.operation(tool).choices.get(in.readUnsignedByte()) : null;
        BlockPos cursor = in.readBoolean() ? BlockPos.fromLong(in.readLong()) : null;
        ShapeVolume selection = readShape(in), footprint = readShape(in);
        int cone = in.readByte();
        if (cone < -1 || cone > 1) throw new IllegalArgumentException("Invalid cone direction");
        int count = in.readUnsignedByte();
        if (count > MAX_DISPLAY_POINTS) throw new IllegalArgumentException("Invalid path detail");
        java.util.List<Vec3d> points = new java.util.ArrayList<>(count);
        for (int i=0; i<count; i++) {
            Vec3d point = new Vec3d(in.readDouble(),in.readDouble(),in.readDouble());
            if (!(Math.abs(point.x)<=3.1e7 && Math.abs(point.z)<=3.1e7 && Math.abs(point.y)<=4096))
                throw new IllegalArgumentException("Invalid display point");
            points.add(point);
        }
        return new EditorView(camera,tool,mode,cursor,selection,footprint,cone,points);
    }

    private static void writeShape(ByteBuf out, ShapeVolume s) {
        out.writeBoolean(s != null);
        if (s == null) return;
        out.writeByte(s.shape.ordinal()).writeByte(s.axis);
        out.writeLong(s.x0).writeLong(s.y0).writeLong(s.z0);
        out.writeLong(s.x1).writeLong(s.y1).writeLong(s.z1);
    }

    private static ShapeVolume readShape(ByteBuf in) {
        if (!in.readBoolean()) return null;
        BrushShape shape = BrushShape.values()[in.readUnsignedByte()];
        int axis = in.readUnsignedByte();
        long x0 = in.readLong(), y0 = in.readLong(), z0 = in.readLong();
        long x1 = in.readLong(), y1 = in.readLong(), z1 = in.readLong();
        // A block coordinate plus the largest representable tool radius fits in this range.
        long bound = 2L * Integer.MAX_VALUE + 2;
        if (x0 < -bound || y0 < -bound || z0 < -bound || x1 > bound || y1 > bound || z1 > bound
                || x0 > x1 || y0 > y1 || z0 > z1) throw new IllegalArgumentException("Invalid shape bounds");
        return new ShapeVolume(shape,axis,x0,y0,z0,x1,y1,z1);
    }
}
