package dev.ksu.editor.tool.brush;

import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

import static dev.ksu.editor.tool.brush.BrushOptions.*;

/** One synchronous morphological pass over the original voxel surface. Writes go only to the plan. */
public final class SculptBrush {
    public static final ToolParameter.Choice MODE = new ToolParameter.Choice("sculpt_mode","polish","polish","grow","carve");
    public static final ToolParameter.Choice FORM = new ToolParameter.Choice("brush_form","sphere",
            BrushOptions.FORM.choices.toArray(new String[0]));
    public static final ToolParameter.Toggle PRESERVE = new ToolParameter.Toggle("sculpt_preserve",true) {
        @Override public boolean visible(ToolSettings s) { return mode(s,"polish"); }
    };
    public static final ToolParameter.Choice MATERIAL = new ToolParameter.Choice("sculpt_material","surface","surface","active") {
        @Override public boolean visible(ToolSettings s) { return !mode(s,"carve"); }
    };
    public static final ToolParameter<?>[] OPTIONS = {MODE,FORM,STRENGTH,FEATHER,PRESERVE,MATERIAL,MIRROR,dev.ksu.editor.tool.ToolParameters.FILL_ONLY};

    private final BrushPlanner brush;
    private final boolean polish, carve, preserve, useActive;
    private final IBlockState active;
    private final IBlockState[] neighbors = new IBlockState[6];
    private final Long2ObjectOpenHashMap<IBlockState> samples = new Long2ObjectOpenHashMap<>();

    SculptBrush(BrushPlanner brush) {
        this.brush = brush;
        polish = brush.mode.equals("polish");
        carve = brush.mode.equals("carve");
        preserve = brush.settings.get(PRESERVE);
        useActive = brush.settings.get(MATERIAL).equals("active");
        active = useActive && !carve ? StructureData.material(brush.request.material) : null;
        if (useActive && !carve && (!donor(active) || !brush.limits.blocks.material(active)))
            throw new BrushPlanner.Restricted();
    }

    void run() {
        brush.visitVolume(source -> brush.copies(source,(dest,bits) -> sculpt(dest)));
    }

    private IBlockState read(BlockPos pos) {
        long key = pos.toLong();
        IBlockState value = samples.get(key);
        if (value == null) {
            value = brush.surface.state(pos);
            // The untouched world remains authoritative when the working set crosses this window.
            if (samples.size() >= 16384) samples.clear();
            samples.put(key,value);
        }
        return value;
    }

    private static boolean donor(IBlockState state) {
        return state != null && BrushSurface.ground(state) && !state.getBlock().hasTileEntity(state);
    }

    private void sculpt(BlockPos pos) {
        IBlockState before = read(pos);
        boolean empty = before.getBlock() == Blocks.AIR;
        if (!brush.request.mask.accepts(before,brush.request.maskBlocks) || !empty && !donor(before)) return;
        if (carve && empty || brush.mode.equals("grow") && !empty) return;
        int solidFaces = 0, faceMask = 0;
        for (EnumFacing face : EnumFacing.VALUES) {
            IBlockState neighbor = neighbor(pos.offset(face),before);
            neighbors[face.ordinal()] = neighbor;
            if (BrushSurface.ground(neighbor)) {
                solidFaces++;
                faceMask |= 1 << face.getIndex();
            }
        }
        if (empty ? solidFaces == 0 : solidFaces == 6) return;
        if (polish && !smooth(pos,before,empty,solidFaces,faceMask)) return;
        IBlockState next = empty ? (useActive ? active : surfaceMaterial()) : Blocks.AIR.getDefaultState();
        if (next != null) brush.placeCell(pos,0,next,null,false);
    }

    private IBlockState neighbor(BlockPos pos,IBlockState boundary) {
        // Extend the boundary value at build height, so the edge of the world is not a cut surface.
        return pos.getY()<0 || pos.getY()>255 ? boundary : read(pos);
    }

    private boolean smooth(BlockPos pos,IBlockState before,boolean empty,int solidFaces,int faceMask) {
        // EnumFacing indices are paired down/up, north/south and west/east.
        int negativeFaces = (1 << EnumFacing.DOWN.getIndex()) | (1 << EnumFacing.NORTH.getIndex()) | (1 << EnumFacing.WEST.getIndex());
        boolean opposite = (faceMask & (faceMask >> 1) & negativeFaces) != 0;
        if (empty && solidFaces == 1 || !empty && preserve && opposite) return false;
        int occupied = solidFaces;
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) {
            if (Math.abs(x)+Math.abs(y)+Math.abs(z)<=1) continue;
            if (BrushSurface.ground(neighbor(pos.add(x,y,z),before))) occupied++;
        }
        // Opposing banks and a third supporting face close the seam of touching solids.
        if (empty) return occupied >= 14 || opposite && solidFaces >= 3 && occupied >= 10;
        return occupied <= (preserve ? 10 : 12);
    }

    /** Vote on complete states, including metadata. Registry state breaks ties independently of traversal. */
    private IBlockState surfaceMaterial() {
        IBlockState best = null;
        int votes = 0;
        for (IBlockState candidate : neighbors) {
            if (!donor(candidate) || !brush.limits.blocks.material(candidate)) continue;
            int count = 0;
            for (IBlockState neighbor : neighbors) if (candidate == neighbor) count++;
            if (count > votes || count == votes && StructureData.encode(candidate)<StructureData.encode(best)) {
                best = candidate;
                votes = count;
            }
        }
        return best;
    }
}
