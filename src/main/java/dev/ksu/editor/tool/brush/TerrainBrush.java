package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Limits;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import static dev.ksu.editor.tool.ToolParameters.*;

/** Directional sculpting uses the hit face. Height-field operations use an unchanged neighborhood. */
final class TerrainBrush {
    private final BrushPlanner brush;
    private final Set<BlockPos> transferred = new HashSet<>();
    TerrainBrush(BrushPlanner brush) { this.brush = brush; }

    void face(BlockPos point, double distance) {
        EnumFacing face = brush.dab.face;
        int depth = brush.footprint.depth(distance);
        int search = Math.min(brush.limits.bound(Limits.SEARCH, brush.footprint.radius), brush.footprint.radius);
        BlockPos skin = skin(point,face,search);
        if (skin == null) return;
        boolean paint = brush.mode.equals("paint");
        boolean outward = brush.mode.equals("extrude") || paint && brush.settings.get(FILL_ONLY);
        int length = paint ? depth : layers(distance);
        EnumFacing direction = outward ? face : face.getOpposite();
        IBlockState soil = brush.surface.state(skin);
        for (int i=0; i<length; i++) {
            BlockPos dest = skin.offset(direction, outward ? i + 1 : i);
            if (dest.getY() < 0 || dest.getY() > 255) break;
            IBlockState before = brush.surface.state(dest);
            boolean air = brush.world.isAirBlock(dest);
            if (outward != air) break;
            IBlockState fill = paint ? brush.material(dest) : outward ? soil : Blocks.AIR.getDefaultState();
            if (paint && fill == null) continue;
            brush.block(dest, fill, null, false, paint ? dest : skin, skin);
        }
    }

    private BlockPos skin(BlockPos point, EnumFacing normal, int search) {
        if (normal.getAxis() == EnumFacing.Axis.Y) search = Math.min(search,255);
        for (long offset=0; offset<=search; offset++) {
            int d = (int)offset;
            BlockPos near = point.offset(normal,d);
            if (exposed(near,normal)) return near;
            if (d != 0) {
                near = point.offset(normal.getOpposite(),d);
                if (exposed(near,normal)) return near;
            }
        }
        return null;
    }

    private boolean exposed(BlockPos p, EnumFacing normal) {
        if (p.getY() < 0 || p.getY() > 255) return false;
        brush.read(p);
        if (brush.world.isAirBlock(p)) return false;
        BlockPos outside = p.offset(normal);
        if (outside.getY() < 0 || outside.getY() > 255) return true;
        brush.read(outside);
        return brush.world.isAirBlock(outside);
    }

    private int layers(double distance) {
        int step = brush.settings.get(STEP);
        return brush.footprint.flat ? step : Math.min(step,brush.footprint.depth(distance));
    }

    void column(BlockPos ground, double distance) {
        IBlockState soil = brush.surface.state(ground);
        if (brush.mode.equals("melt")) {
            Material m = soil.getMaterial();
            if (m == Material.ICE || m == Material.PACKED_ICE)
                brush.block(ground, Blocks.WATER.getDefaultState(),null,false,ground,ground);
            else if (m == Material.CRAFTED_SNOW || m == Material.SNOW)
                brush.block(ground, m == Material.CRAFTED_SNOW ? Blocks.SNOW_LAYER.getDefaultState() : Blocks.AIR.getDefaultState(),
                        null,false,ground,ground);
            return;
        }
        if (brush.mode.equals("slide")) { slide(ground,soil); return; }
        int step = Math.min(256,layers(distance));
        int delta;
        switch (brush.mode) {
            case "raise": delta = step; break;
            case "lower": delta = -step; break;
            case "level":
                int target = FIXED.equals(brush.settings.get(HEIGHT_SOURCE)) ? brush.settings.get(HEIGHT) : brush.request.a.getY();
                int limit = Math.min(step,brush.limits.bound(Limits.LEVEL_STEP,255));
                delta = clamp(target-ground.getY(),limit);
                break;
            default: delta = relief(ground,step);
        }
        for (int i=0; i<Math.abs(delta); i++) {
            BlockPos pos = delta > 0 ? ground.up(i+1) : ground.down(i);
            if (pos.getY() < 0 || pos.getY() > 255) break;
            IBlockState before = brush.surface.state(pos);
            if (BrushSurface.ground(before) == (delta > 0)) break;
            brush.block(pos,delta > 0 ? soil : Blocks.AIR.getDefaultState(),null,false,ground,ground);
        }
    }

    private int relief(BlockPos ground, int step) {
        int h = ground.getY(), sum = h*4, lowest = h, highest = h;
        for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++) {
            if (x == 0 && z == 0) continue;
            int neighbor = brush.surface.nearby(ground.add(x,0,z),h);
            sum += (x == 0 || z == 0 ? 2 : 1) * neighbor;
            lowest = Math.min(lowest,neighbor);
            highest = Math.max(highest,neighbor);
        }
        int mean = Math.round(sum/16f);
        if (brush.mode.equals("deposit")) return Math.min(step,Math.max(0,mean-h));
        if (brush.mode.equals("erode")) {
            // A steep drainage edge cuts faster; a local low point receives sediment.
            if (h-lowest > 1) return -Math.min(step,(h-lowest)/2);
            return h == lowest && highest > h+1 ? Math.min(step,Math.max(1,mean-h)) : 0;
        }
        return clamp(mean-h,step);
    }

    private void slide(BlockPos source, IBlockState soil) {
        if (brush.settings.get(FILL_ONLY) || soil.getBlock().hasTileEntity(soil)) return;
        BlockPos low = source;
        for (EnumFacing dir : EnumFacing.HORIZONTALS) {
            BlockPos adjacent = source.offset(dir);
            if (brush.footprint.distance((long)adjacent.getX()-brush.request.a.getX(),
                    (long)adjacent.getZ()-brush.request.a.getZ()) > brush.footprint.radius) continue;
            int y = brush.surface.height(adjacent);
            if (y >= 0 && y < low.getY()-1) low = new BlockPos(adjacent.getX(),y,adjacent.getZ());
        }
        if (low == source) return;
        BlockPos dest = low.up();
        brush.copies(source,(from,bits) -> {
            BlockPos to = brush.reflect(dest,bits);
            if (to == null || brush.clip != null && !brush.clip.contains(to) || transferred.contains(from) || transferred.contains(to)) return;
            IBlockState fromState = brush.surface.state(from);
            brush.read(to);
            if (fromState.getBlock().hasTileEntity(fromState) || !BrushSurface.ground(fromState) || !brush.world.isAirBlock(to)
                    || !brush.filter(from,from)) return;
            if (!brush.limits.blocks.editable(fromState) || !brush.limits.blocks.editable(brush.surface.state(to))) throw new BrushPlanner.Restricted();
            brush.plan.blocks.put(from,new BrushPlan.Cell(Blocks.AIR.getDefaultState(),null,false));
            brush.plan.blocks.put(to,new BrushPlan.Cell(fromState,null,false));
            transferred.add(from);
            transferred.add(to);
            brush.plan.checkSize(brush.limits);
        });
    }

    private static int clamp(int delta, int limit) { return Math.max(-limit,Math.min(limit,delta)); }
}
