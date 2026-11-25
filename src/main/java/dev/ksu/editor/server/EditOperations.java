package dev.ksu.editor.server;

import dev.ksu.editor.tool.shape.BrushShape;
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
        for (int id : r.maskBlocks) {
            Block block = Block.getBlockById(id);
            if (block == null || Block.getIdFromBlock(block) != id) throw new EditFailure(Result.INVALID);
        }
        ChangeSet changes = new ChangeSet();
        try {
            planner.plan(player, clip, r, changes);
        } catch (PathTool.Rejected shape) {
            if (shape.reason == PathTool.Problem.EMPTY) throw new EditFailure(Result.NO_CHANGE);
            throw new EditFailure(shape.reason == PathTool.Problem.RANGE ? Result.RANGE : Result.LIMIT);
        }
        return changes;
    }

    private static void line(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        if (LineStroke.INSTANCE.editsNodes(r.settings)) {
            path(player, clip, r, out);
            return;
        }
        if (!Footprints.lineAllowed(r.a, r.b, ServerRules.current())) throw new EditFailure(Result.LIMIT);
        IBlockState fill = material(player, r);
        Footprints.visitLine(r.a, r.b, r.settings.get(DIAMETER), BrushShape.of(r.settings), clip, p -> place(player, clip, r, out, p, fill));
    }

    private static void path(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        Limits limits = ServerRules.current();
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
    }

    private static IBlockState material(EntityPlayerMP player, EditRequest r) {
        IBlockState fill = Block.BLOCK_STATE_IDS.getByValue(r.material);
        if (!ServerRules.current().blocks.material(fill)) throw new EditFailure(Result.MATERIAL);
        return fill;
    }

    private static void place(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out, BlockPos p, IBlockState fill) {
        ChangeSet.checkLocation(player, p);
        if (r.settings.get(FILL_ONLY) && !player.world.isAirBlock(p)) return;
        if (accepts(r, player.world.getBlockState(p))) out.add(player, clip, p, fill);
    }

    private static boolean accepts(EditRequest r, IBlockState before) {
        return r.mask.accepts(Block.getIdFromBlock(before.getBlock()), r.maskBlocks);
    }

    private static void terrain(EntityPlayerMP player, Box clip, EditRequest r, ChangeSet out) {
        TerrainStroke.visit(player.getServerWorld(), r.settings, ServerRules.current(), r.a, clip, r.mask, r.maskBlocks,
                pos -> ChangeSet.checkLocation(player, pos), (pos, state) -> out.add(player, clip, pos, state));
    }

    private EditOperations() {}
}
