package dev.ksu.editor.client;

import dev.ksu.editor.tool.*;
import dev.ksu.editor.tool.shape.BrushShape;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

final class TerrainPreview {
    private BlockPos anchor;
    private Box selection;
    private ToolSettings settings;
    private long revision, tick, budget;
    private Mask mask;
    private Set<Integer> sample;
    private Set<BlockPos> cells = Collections.emptySet();

    void draw(EditorModel m, BlockPreview blocks, BlockPos target, Vec3d camera) {
        if (target == null) return;
        World world = Minecraft.getMinecraft().world;
        long detail = BlockPreview.budget(), now = world.getTotalWorldTime() / 5;
        ToolSettings current = m.settings();
        if (!target.equals(anchor) || current != settings || revision != current.revision() || selection != m.selection
                || tick != now || detail != budget || mask != m.mask || sample != m.maskBlocks) {
            anchor = target; settings = current; revision = current.revision(); selection = m.selection;
            tick = now; budget = detail; mask = m.mask; sample = m.maskBlocks;
            cells = Collections.emptySet();
            int radius = current.get(ToolParameters.RADIUS);
            // Each column can trigger a vertical surface search. Use the outline for very large brushes.
            long surfaceProbes = 1L + 2L * m.limits.bound(Limits.SEARCH, world.getHeight() - 1);
            if ((2L * radius + 1) <= Math.sqrt(detail * 16.0 / surfaceProbes)) {
                Set<BlockPos> result = new LinkedHashSet<>();
                try {
                    TerrainStroke.visit(world, current, m.limits, target, selection, mask, sample,
                            p -> { if (!world.isBlockLoaded(p, false)) throw new BlockPreview.Full(); },
                            (p, state) -> {
                                if (result.size() >= detail) throw new BlockPreview.Full();
                                result.add(p);
                            });
                    cells = result;
                } catch (BlockPreview.Full large) { /* Keep the footprint visible. */ }
            }
        }
        blocks.draw(cells, m.material, Mask.OFF, m.maskBlocks, m.settings().get(dev.ksu.editor.tool.ToolParameters.FILL_ONLY), target, camera);
        int radius = current.get(ToolParameters.RADIUS);
        BrushShape shape = BrushShape.of(current);
        ShapeOutline.draw(shape.footprint(target, radius), camera, 1f, .77f, .37f);
    }
}
