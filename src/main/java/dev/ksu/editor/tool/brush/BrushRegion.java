package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import java.util.function.BooleanSupplier;
import java.util.function.BiConsumer;
import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.shape.ShapeVolume;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import static dev.ksu.editor.tool.ToolParameters.*;
import static dev.ksu.editor.tool.brush.BrushOptions.*;

/** The occupied cells of a single dab. Offsets are measured along the positive world axis. */
public final class BrushRegion {
    final BrushFootprint footprint;
    public final BlockPos center;
    public final int axis, coneDirection;

    public BrushRegion(ToolSettings settings, BlockPos target, EnumFacing hit) {
        footprint = new BrushFootprint(settings.get(form(settings.tool)), settings.get(RADIUS));
        boolean directional = settings.tool == Tool.SCULPT || mode(settings,"tree") || mode(settings,"erase") || mode(settings,"paint") || mode(settings,"extrude") || mode(settings,"inset");
        EnumFacing face = directional ? hit : EnumFacing.UP;
        axis = face.getAxis().ordinal();
        boolean adding = mode(settings,"grow") || mode(settings,"raise") || mode(settings,"extrude") || mode(settings,"paint") && settings.get(PAINT_ON_BLOCKS);
        // A single layer applied outwards occupies the adjacent cell, including a radius-zero dab.
        boolean surfaceLayer = adding && (footprint.flat || footprint.radius == 0);
        boolean faceAnchor = mode(settings, "paint") && settings.get(FACE_ANCHOR);
        center = surfaceLayer || faceAnchor ? target.offset(face) : target;
        int sign = face.getAxisDirection().getOffset();
        coneDirection = footprint.form.equals("cone") ? (directional && !adding ? -sign : sign) : 0;
    }

    int low(double distance) { return coneDirection > 0 ? 0 : 1 - footprint.depth(distance); }
    int high(double distance) { return coneDirection < 0 ? 0 : footprint.depth(distance) - 1; }

    double distance(BlockPos p) {
        long x = (long)p.getX() - center.getX(), y = (long)p.getY() - center.getY(), z = (long)p.getZ() - center.getZ();
        return footprint.distance(axis == 0 ? y : x, axis == 2 ? y : z);
    }

    public boolean contains(BlockPos p) {
        double d = distance(p);
        long h = BrushFootprint.coordinate(p,axis) - BrushFootprint.coordinate(center,axis);
        return d <= footprint.radius && h >= low(d) && h <= high(d);
    }

    double candidateCells(dev.ksu.editor.tool.Box clip) {
        ShapeVolume v = outline();
        long x0 = v.x0, x1 = v.x1, y0 = Math.max(0,v.y0), y1 = Math.min(255,v.y1), z0 = v.z0, z1 = v.z1;
        if (clip != null) {
            x0 = Math.max(x0,clip.min.getX()); x1 = Math.min(x1,clip.max.getX());
            y0 = Math.max(y0,clip.min.getY()); y1 = Math.min(y1,clip.max.getY());
            z0 = Math.max(z0,clip.min.getZ()); z1 = Math.min(z1,clip.max.getZ());
        }
        return (double)Math.max(0,x1-x0+1)*Math.max(0,y1-y0+1)*Math.max(0,z1-z0+1);
    }

    /** Visit the voxel surface as differences between adjacent runs along the brush normal. */
    public void visitFaces(BiConsumer<BlockPos,EnumFacing> visit) {
        BooleanSupplier columns = surfaceColumns(visit);
        while (columns.getAsBoolean()) { /* Synchronous shortcut for small shells. */ }
    }

    BooleanSupplier surfaceColumns(BiConsumer<BlockPos,EnumFacing> visit) {
        if (center.getY()<0 || center.getY()>255) return () -> false;
        EnumFacing normal = EnumFacing.getFacingFromAxis(EnumFacing.AxisDirection.POSITIVE,EnumFacing.Axis.values()[axis]);
        // A side of a horizontally oriented cube can span the whole diameter in one column.
        // Advance by one exposed voxel face so these runs can also yield between frames.
        return new BooleanSupplier() {
            final BooleanSupplier columns = footprint.columns(center,normal,null,this::begin);
            BlockPos base;
            int bottom, top, face;
            long height, coveredLow, coveredHigh;

            private void begin(BlockPos point,double distance) {
                base = point;
                bottom = bottom(point,distance);
                top = top(point,distance);
                face = 0;
                height = bottom;
                prepareSide();
            }

            private void prepareSide() {
                if (face >= EnumFacing.VALUES.length) return;
                EnumFacing side = EnumFacing.VALUES[face];
                coveredLow = 0;
                coveredHigh = -1;
                if (side.getAxis()==normal.getAxis()) return;
                BlockPos neighbor = base.offset(side);
                double d = distance(neighbor);
                if (neighbor.getY()>=0 && neighbor.getY()<=255 && d<=footprint.radius) {
                    coveredLow = bottom(neighbor,d);
                    coveredHigh = top(neighbor,d);
                }
            }

            public boolean getAsBoolean() {
                if (base == null) {
                    if (!columns.getAsBoolean()) return false;
                    if (base == null) return true;
                }
                while (face < EnumFacing.VALUES.length) {
                    EnumFacing side = EnumFacing.VALUES[face];
                    if (side.getAxis()==normal.getAxis()) {
                        int h = side==normal ? top : bottom;
                        face++;
                        prepareSide();
                        visit.accept(base.offset(normal,h),side);
                        return true;
                    }
                    if (height>=coveredLow && height<=coveredHigh) height = coveredHigh+1;
                    if (height<=top) {
                        visit.accept(base.offset(normal,(int)height++),side);
                        return true;
                    }
                    face++;
                    height = bottom;
                    prepareSide();
                }
                base = null;
                return true;
            }
        };
    }

    private int bottom(BlockPos p,double d) { return axis == 1 ? Math.max(low(d),-p.getY()) : low(d); }
    private int top(BlockPos p,double d) { return axis == 1 ? Math.min(high(d),255-p.getY()) : high(d); }

    public ShapeVolume outline() {
        long r = footprint.radius, lo = low(0), hi = high(0);
        BrushShape shape = footprint.square ? BrushShape.CUBE
                : footprint.form.equals("sphere") ? BrushShape.SPHERE : BrushShape.CYLINDER;
        return new ShapeVolume(shape, axis, center.getX() + (axis == 0 ? lo : -r),
                center.getY() + (axis == 1 ? lo : -r), center.getZ() + (axis == 2 ? lo : -r),
                center.getX() + (axis == 0 ? hi : r), center.getY() + (axis == 1 ? hi : r),
                center.getZ() + (axis == 2 ? hi : r));
    }
}
