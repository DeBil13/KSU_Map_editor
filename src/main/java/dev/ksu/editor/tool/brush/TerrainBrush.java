package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Limits;
import java.util.HashMap;
import java.util.Map;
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
    private final Map<BlockPos,Integer> neighbors = new HashMap<>();
    private Integer cursorLevel;
    TerrainBrush(BrushPlanner brush) { this.brush = brush; }

    void face(BlockPos point, double distance) {
        EnumFacing face = brush.dab.face;
        int depth = brush.footprint.depth(distance);

        boolean outward = brush.mode.equals("raise");
        int search = brush.limits.bound(Limits.SEARCH, depth);
        BlockPos skin = skin(point,face,search,outward);
        if (skin == null) return;
        int length = layers(distance);
        EnumFacing direction = outward ? face : face.getOpposite();
        IBlockState soil = brush.surface.state(skin);
        for (int i=0; i<length; i++) {
            BlockPos dest = skin.offset(direction, outward ? i + 1 : i);
            if (dest.getY() < 0 || dest.getY() > 255 || !brush.region.contains(dest)) break;
            brush.read(dest);
            boolean air = brush.world.isAirBlock(dest);
            if (outward != air) break;
            brush.block(dest,outward ? soil : Blocks.AIR.getDefaultState(),null,false,skin,skin);
        }
    }

    private BlockPos skin(BlockPos point, EnumFacing normal, int search, boolean outward) {
        if (normal.getAxis() == EnumFacing.Axis.Y) search = Math.min(search,255);
        for (long offset=0; offset<=search; offset++) {
            int d = (int)offset;
            BlockPos near = point.offset(normal,d);
            if (brush.region.contains(outward ? near.offset(normal) : near) && exposed(near,normal)) return near;
            if (d != 0) {
                near = point.offset(normal.getOpposite(),d);
                if (brush.region.contains(outward ? near.offset(normal) : near) && exposed(near,normal)) return near;
            }
        }
        return null;
    }

    private boolean exposed(BlockPos p, EnumFacing normal) {
        if (p.getY() < 0 || p.getY() > 255) return false;
        brush.read(p);
        if (brush.world.isAirBlock(p) || !matches(p)) return false;
        BlockPos outside = p.offset(normal);
        if (outside.getY() < 0 || outside.getY() > 255) return true;
        brush.read(outside);
        return brush.world.isAirBlock(outside) || !matches(outside);
    }

    private int layers(double distance) {
        int step = brush.settings.get(STEP);
        return brush.footprint.flat ? step : Math.min(step,brush.footprint.depth(distance));
    }

    int height(BlockPos point, double distance) {
        int y = brush.region.center.getY();
        boolean canAdd = !brush.mode.equals("lower");
        int min = (int)Math.max(0, (long)y + brush.region.low(distance) - (canAdd ? 1 : 0));
        int max = (int)Math.min(255, (long)y + brush.region.high(distance));
        if (brush.mode.equals("level") && FIXED.equals(brush.settings.get(HEIGHT_SOURCE))) {
            int goal = brush.settings.get(HEIGHT);
            min = Math.min(min,goal);
            max = Math.max(max,goal);
        }
        return brush.surface.height(point,min,max);
    }

    void column(BlockPos ground, double distance) {
        IBlockState soil = brush.surface.state(ground);
        if (BrushOptions.thawing(brush.settings)) {
            Material m = soil.getMaterial();
            if (m == Material.ICE || m == Material.PACKED_ICE)
                brush.block(ground, Blocks.WATER.getDefaultState(),null,false,ground,ground);
            else if (m == Material.CRAFTED_SNOW || m == Material.SNOW)
                brush.block(ground, m == Material.CRAFTED_SNOW ? Blocks.SNOW_LAYER.getDefaultState() : Blocks.AIR.getDefaultState(),
                        null,false,ground,ground);
            return;
        }
        if (brush.mode.equals("smooth") && brush.settings.get(BrushOptions.SMOOTH_EFFECT).equals("transport")) { transferDownhill(ground,soil); return; }
        int step = Math.min(256,layers(distance));
        int delta;
        switch (brush.mode) {
            case "raise": delta = step; break;
            case "lower": delta = -step; break;
            case "level":
                if (cursorLevel == null) {
                    if (FIXED.equals(brush.settings.get(HEIGHT_SOURCE))) cursorLevel = brush.settings.get(HEIGHT);
                    else if (brush.request.mask == dev.ksu.editor.tool.Mask.OFF) cursorLevel = brush.request.a.getY();
                    else cursorLevel = height(brush.request.a,0);
                }
                if (cursorLevel < 0) return;
                delta = cursorLevel-ground.getY();
                int limit = brush.limits.bound(Limits.LEVEL_STEP,255);
                if (BrushOptions.instantLevel(brush.settings)) {
                    if (Math.abs(delta) > limit) throw new dev.ksu.editor.tool.PathTool.Rejected(dev.ksu.editor.tool.PathTool.Problem.LIMIT);
                } else delta = clamp(delta,Math.min(step,limit));
                break;
            case "smooth":
                delta = brush.settings.get(BrushOptions.SMOOTH_EFFECT).equals("average")
                        ? clamp(smoothedHeight(ground) - ground.getY(),step) : relief(ground,step);
                break;
            default: throw new IllegalStateException(brush.mode);
        }
        for (int i=0; i<Math.abs(delta); i++) {
            BlockPos pos = delta > 0 ? ground.up(i+1) : ground.down(i);
            if (pos.getY() < 0 || pos.getY() > 255 || !brush.mode.equals("level") && !brush.region.contains(pos)) break;
            IBlockState before = brush.surface.state(pos);
            if (BrushSurface.ground(before) == (delta > 0)) break;
            brush.block(pos,delta > 0 ? soil : Blocks.AIR.getDefaultState(),null,false,ground,ground);
        }
    }

    private int smoothedHeight(BlockPos ground) {
        int span = Math.min(brush.settings.get(BrushOptions.SMOOTHING), Math.max(1,brush.footprint.radius));
        double sum = 0, weights = 0;
        for (long x = -span; x <= span; x++) for (long z = -span; z <= span; z++) {
            brush.sample();
            BlockPos near = BrushFootprint.position(ground.getX()+x, brush.request.a.getY(), ground.getZ()+z);
            int h = neighbors.computeIfAbsent(near, key -> {
                int reach = Math.min(255,Math.max(1, brush.footprint.radius));
                return brush.surface.height(key, key.getY()-reach, key.getY()+reach);
            });
            if (h < 0 || !matches(new BlockPos(near.getX(),h,near.getZ()))) continue;
            double weight = (span+1.0-Math.abs(x)) * (span+1.0-Math.abs(z));
            sum += weight * h;
            weights += weight;
        }
        return weights == 0 ? ground.getY() : (int)Math.round(sum/weights);
    }

    private boolean matches(BlockPos pos) {
        return brush.request.mask.accepts(brush.surface.state(pos),brush.request.maskBlocks);
    }

    private int relief(BlockPos ground, int step) {
        int h = ground.getY(), sum = h*4, weights = 4, lowest = h, highest = h;
        for (int x=-1; x<=1; x++) for (int z=-1; z<=1; z++) {
            if (x == 0 && z == 0) continue;
            BlockPos near = ground.add(x,0,z);
            int neighbor = brush.surface.nearby(near,h);
            if (!matches(new BlockPos(near.getX(),neighbor,near.getZ()))) continue;
            int weight = x == 0 || z == 0 ? 2 : 1;
            sum += weight * neighbor;
            weights += weight;
            lowest = Math.min(lowest,neighbor);
            highest = Math.max(highest,neighbor);
        }
        int mean = Math.round(sum/(float)weights);
        if (brush.settings.get(BrushOptions.SMOOTH_EFFECT).equals("basins")) return Math.min(step,Math.max(0,mean-h));
        // A steep drainage edge cuts faster; a local low point receives sediment.
        if (h-lowest > 1) return -Math.min(step,(h-lowest)/2);
        return h == lowest && highest > h+1 ? Math.min(step,Math.max(1,mean-h)) : 0;
    }

    private void transferDownhill(BlockPos source, IBlockState soil) {
        if (brush.settings.get(FILL_ONLY) || soil.getBlock().hasTileEntity(soil)) return;
        BlockPos low = source;
        for (EnumFacing dir : EnumFacing.HORIZONTALS) {
            BlockPos adjacent = source.offset(dir);
            if (brush.footprint.distance((long)adjacent.getX()-brush.request.a.getX(),
                    (long)adjacent.getZ()-brush.request.a.getZ()) > brush.footprint.boundary) continue;
            int y = height(adjacent, brush.region.distance(adjacent));
            if (y >= 0 && y < low.getY()-1 && matches(new BlockPos(adjacent.getX(),y,adjacent.getZ()))) low = new BlockPos(adjacent.getX(),y,adjacent.getZ());
        }
        if (low == source || !brush.region.contains(source) || !brush.region.contains(low.up())) return;
        BlockPos dest = low.up();
        brush.copies(source,(from,bits) -> {
            BlockPos to = brush.reflect(dest,bits);
            if (to == null || brush.clip != null && !brush.clip.contains(to) || transferred.contains(from) || transferred.contains(to)) return;
            IBlockState fromState = brush.surface.state(from);
            brush.read(to);
            if (fromState.getBlock().hasTileEntity(fromState) || !BrushSurface.ground(fromState) || !brush.world.isAirBlock(to)
                    || !brush.filter(from,from)) return;
            if (!brush.limits.blocks.editable(fromState) || !brush.limits.blocks.editable(brush.surface.state(to))) throw new BrushPlanner.Restricted();
            brush.plan.block(from,new BrushPlan.Cell(Blocks.AIR.getDefaultState(),null,false));
            brush.plan.block(to,new BrushPlan.Cell(fromState,null,false));
            transferred.add(from);
            transferred.add(to);
            brush.plan.checkSize(brush.limits);
        });
    }

    private static int clamp(int delta, int limit) { return Math.max(-limit,Math.min(limit,delta)); }
}
