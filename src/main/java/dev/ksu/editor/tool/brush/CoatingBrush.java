package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.ToolParameter;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import static dev.ksu.editor.tool.brush.BrushOptions.*;

/** Recolour the original occupied voxels. Exposure and masks are evaluated at each reflected destination. */
public final class CoatingBrush {
    public static final ToolParameter.Choice MODE = new ToolParameter.Choice("coat_mode","depth","depth","surface");
    public static final ToolParameter<?>[] OPTIONS = {MODE, FORM, STRENGTH, FEATHER, MIN_SLOPE, MAX_SLOPE, MIRROR};
    private final BrushPlanner brush;

    CoatingBrush(BrushPlanner brush) { this.brush = brush; }

    void run() {
        boolean surface = brush.mode.equals("surface");
        brush.visitVolume(source -> brush.copies(source,(dest,bits) -> {
            brush.read(dest);
            if (brush.world.isAirBlock(dest) || !brush.filter(dest,dest) || surface && !exposed(dest)) return;
            IBlockState material = brush.material(source);
            if (material != null) brush.placeCell(dest,bits,material,null,false);
        }));
    }

    private boolean exposed(BlockPos pos) {
        for (EnumFacing side : EnumFacing.VALUES) {
            BlockPos neighbor = pos.offset(side);
            if (neighbor.getY() < 0 || neighbor.getY() >= brush.world.getHeight()) return true;
            brush.read(neighbor);
            if (brush.world.isAirBlock(neighbor)) return true;
        }
        return false;
    }
}
