package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Box;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.block.BlockBush;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/** Enumerate shape cells before testing the material at each destination or support. */
final class PaintBrush {
    private final BrushPlanner brush;
    private final BrushRegion region;
    private final EnumFacing axis;
    private final Box clip;
    private final boolean onBlocks;
    private final TreeBrush trees;

    PaintBrush(BrushPlanner brush) {
        this.brush = brush;
        trees = brush.mode.equals("tree") ? new TreeBrush(brush) : null;
        region = brush.region;
        axis = EnumFacing.getFacingFromAxis(EnumFacing.AxisDirection.POSITIVE,brush.dab.face.getAxis());
        // A source outside the selection can reflect to a destination inside it.
        clip = brush.previewWindow != null ? brush.previewWindow : brush.axes == 0 ? brush.clip : null;
        onBlocks = brush.mode.equals("paint") && brush.settings.get(BrushOptions.PAINT_ON_BLOCKS);
    }

    void run() {
        if (region.center.getY() < 0 || region.center.getY() > 255) return;
        brush.footprint.visit(region.center,axis,clip,this::column);
        if (brush.mode.equals("paint") && !onBlocks) checkPaintedSupports();
    }

    // The first placement check sees the original terrain. Another cell of a volume stroke may replace the soil.
    private void checkPaintedSupports() {
        List<BlockPos> plants = new ArrayList<>();
        brush.plan.blocks.forEach((pos,cell) -> {
            if (cell.state.getBlock() instanceof BlockBush && brush.plan.blocks.containsKey(pos.down())) plants.add(pos);
        });
        plants.sort(Comparator.comparingInt(BlockPos::getY));
        for (BlockPos pos : plants) {
            BlockPos below = pos.down();
            BrushPlan.Cell support = brush.plan.blocks.get(below);
            if (support == null) continue;
            BlockBush plant = (BlockBush)brush.plan.blocks.get(pos).state.getBlock();
            if (!support.state.getBlock().canSustainPlant(support.state,brush.world,below,EnumFacing.UP,plant))
                brush.plan.blocks.remove(pos);
        }
    }

    private void column(BlockPos point,double distance) {
        brush.sample();
        int normal = region.axis;
        long center = BrushFootprint.coordinate(point,normal);
        long low = region.low(distance), high = region.high(distance);
        if (normal == 1) {
            low = Math.max(low,-center);
            high = Math.min(high,255-center);
        }
        if (clip != null) {
            low = Math.max(low,BrushFootprint.coordinate(clip.min,normal)-center);
            high = Math.min(high,BrushFootprint.coordinate(clip.max,normal)-center);
        }
        for (long offset = low; offset <= high; offset++) {
            brush.sample();
            BlockPos dest = BrushFootprint.position(point.getX()+offset*axis.getXOffset(),
                    point.getY()+offset*axis.getYOffset(),point.getZ()+offset*axis.getZOffset());
            double edge = distance;
            if (brush.footprint.form.equals("sphere")) edge = Math.hypot(distance,offset);
            else if (brush.footprint.form.equals("cube")) edge = Math.max(distance,Math.abs(offset));
            if (!brush.hit(dest,edge)) continue;
            if (trees != null) {
                trees.plantAt(dest);
            } else if (onBlocks) {
                BlockPos support = dest.offset(brush.dab.face.getOpposite());
                if (support.getY() >= 0 && support.getY() <= 255) brush.paintOnSurface(dest,support);
            } else {
                brush.block(dest,brush.mode.equals("erase") ? net.minecraft.init.Blocks.AIR.getDefaultState() : brush.material(dest),null,false,dest,dest);
            }
        }
    }
}
