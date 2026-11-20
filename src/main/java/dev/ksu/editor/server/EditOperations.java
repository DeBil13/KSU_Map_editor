package dev.ksu.editor.server;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.*;
import static dev.ksu.editor.tool.ToolParameters.*;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** Server-side planners describe a change set. Validation, application and history are shared. */
final class EditOperations {
    private interface Planner {
        void plan(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet changes);
    }
    private static final Map<Tool, Planner> PLANNERS = new EnumMap<>(Tool.class);
    static {
        PLANNERS.put(Tool.PEN, EditOperations::path);
        PLANNERS.put(Tool.LINE, EditOperations::line);
        PLANNERS.put(Tool.RAISE, EditOperations::terrain);
        PLANNERS.put(Tool.LOWER, EditOperations::terrain);
        PLANNERS.put(Tool.LEVEL, EditOperations::terrain);
    }

    static ChangeSet plan(EntityPlayerMP player, Box clip, EditRequest r) {
        Planner planner = PLANNERS.get(r.settings.tool);
        if (planner == null || r.mask == null || !r.settings.ready()) throw new EditFailure(Result.INVALID);
        if (r.mask != Mask.OFF && (r.maskBlock < 0 || r.maskBlock > 4095
                || Block.getIdFromBlock(Block.getBlockById(r.maskBlock)) != r.maskBlock))
            throw new EditFailure(Result.INVALID);
        ChangeSet changes = new ChangeSet();
        planner.plan(player, clip, r, changes);
        return changes;
    }

    private static void line(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        if (LineStroke.INSTANCE.editsNodes(r.settings)) {
            path(player, clip, r, out);
            return;
        }
        if (!Footprints.lineAllowed(r.a, r.b, ServerRules.current())) throw new EditFailure(Result.LIMIT);
        IBlockState fill = material(player, r);
        Footprints.visitLine(r.a, r.b, r.settings.get(DIAMETER), clip, p -> place(player, clip, r, out, p, fill));
    }

    private static void path(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        Limits limits = ServerRules.current();
        try {
            if (r.profile != null) {
                IBlockState fill = material(player, r);
                r.profile.visit(r.settings, limits, clip, p -> ChangeSet.checkLocation(player, p),
                        p -> place(player, clip, r, out, p, fill));
                return;
            }
            Set<BlockPos> centers = r.penCenters;
            if (r.settings.tool == Tool.LINE) {
                int nodes = r.linePath.size() - (r.lineClosed ? 1 : 0);
                if (nodes < (r.lineClosed ? 3 : 2)) throw new EditFailure(Result.INVALID);
                LineStroke.INSTANCE.checkNodeCount(nodes, limits);
                centers = r.settings.tool.path.sample(r.linePath, limits, (p, count) -> ChangeSet.checkLocation(player, p));
            } else if (r.penPath.isEmpty()) {
                if (centers.isEmpty() || limits.exceeds(Limits.CENTERS, centers.size())) throw new EditFailure(Result.INVALID);
                for (BlockPos center : centers) ChangeSet.checkLocation(player, center);
            } else {
                centers = PenStroke.centers(r.penPath, limits, (p, count) -> ChangeSet.checkLocation(player, p));
            }
            IBlockState fill = material(player, r);
            r.settings.tool.path.visitBlocks(centers, r.settings, clip, limits, p -> place(player, clip, r, out, p, fill));
        } catch (PathTool.Rejected shape) {
            if (shape.reason == PathTool.Problem.EMPTY) throw new EditFailure(Result.NO_CHANGE);
            throw new EditFailure(shape.reason == PathTool.Problem.RANGE ? Result.RANGE : Result.LIMIT);
        }
    }

    private static IBlockState material(EntityPlayerMP player, EditRequest r) {
        WorldServer world = player.getServerWorld();
        IBlockState fill = Block.BLOCK_STATE_IDS.getByValue(r.material);
        if (!LineMaterial.canPlace(fill, world, r.a)) throw new EditFailure(Result.MATERIAL);
        return fill;
    }

    private static void place(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out, BlockPos p, IBlockState fill) {
        ChangeSet.checkLocation(player, p);
        if (accepts(r, player.world.getBlockState(p))) out.add(player, clip, p, fill);
    }

    private static boolean accepts(EditRequest r, IBlockState before) {
        return r.mask.accepts(Block.getIdFromBlock(before.getBlock()), r.maskBlock);
    }

    private static void terrain(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        ToolSettings settings = r.settings;
        int radius = settings.get(RADIUS);
        boolean leveling = settings.tool == Tool.LEVEL;
        int targetY = r.a.getY(), step = 0;
        if (leveling) {
            if (FIXED.equals(settings.get(HEIGHT_SOURCE))) targetY = settings.get(HEIGHT);
        } else step = settings.get(STEP) * (settings.tool == Tool.RAISE ? 1 : -1);
        int levelStep = ServerRules.current().bound(Limits.LEVEL_STEP, player.world.getHeight());
        long minX = clip == null ? -radius : Math.max(-radius, clip.min.getX() - r.a.getX());
        long maxX = clip == null ? radius : Math.min(radius, clip.max.getX() - r.a.getX());
        for (long dx = minX; dx <= maxX; dx++) {
            long half = (long) Math.sqrt((long) radius * radius - dx * dx);
            long minZ = clip == null ? -half : Math.max(-half, clip.min.getZ() - r.a.getZ());
            long maxZ = clip == null ? half : Math.min(half, clip.max.getZ() - r.a.getZ());
            for (long dz = minZ; dz <= maxZ; dz++) {
                BlockPos center = r.a.add(dx, 0, dz);
                ChangeSet.checkLocation(player, center);
                BlockPos top = surface(player.getServerWorld(), center);
                if (top == null) continue;
                IBlockState soil = player.world.getBlockState(top);
                if (!accepts(r, soil)) continue;
                int delta = leveling ? Math.max(-levelStep, Math.min(levelStep, targetY - top.getY())) : step;
                shapeColumn(player, clip, out, top, soil, delta);
            }
        }
    }

    // Nearest exposed solid surface to the clicked altitude, also usable on cave floors.
    private static BlockPos surface(WorldServer world, BlockPos center) {
        int search = ServerRules.current().bound(Limits.SEARCH, world.getHeight() - 1);
        for (int d = 0; d <= search; d++) {
            BlockPos above = center.up(d);
            if (isSurface(world, above)) return above;
            BlockPos below = center.down(d);
            if (d > 0 && isSurface(world, below)) return below;
        }
        return null;
    }

    private static boolean isSurface(WorldServer world, BlockPos pos) {
        if (pos.getY() < 0 || pos.getY() >= world.getHeight()) return false;
        IBlockState ground = world.getBlockState(pos);
        return ground.getMaterial().isSolid() && !world.getBlockState(pos.up()).getMaterial().isSolid();
    }

    private static void shapeColumn(EntityPlayerMP player, Box clip, ChangeSet out,
                                    BlockPos top, IBlockState soil, int delta) {
        if (delta > 0 && !LineMaterial.canPlace(soil, player.world, top)) return;
        for (int i = 0; i < Math.abs(delta); i++) {
            BlockPos p = delta > 0 ? top.up(i + 1) : top.down(i);
            if (p.getY() < 0 || p.getY() >= player.world.getHeight()) break;
            IBlockState old = player.world.getBlockState(p);
            if (delta > 0 && old.getMaterial().isSolid() || delta < 0 && !old.getMaterial().isSolid()) break;
            out.add(player, clip, p, delta > 0 ? soil : Blocks.AIR.getDefaultState());
        }
    }

    private EditOperations() {}
}
