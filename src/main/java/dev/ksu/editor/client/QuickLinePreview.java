package dev.ksu.editor.client;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.*;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** The original two-click tool previews the shape sweep used by the server. */
final class QuickLinePreview {
    private BlockPos first, last;
    private BrushShape shape;
    private int diameter;
    private long budget;
    private Box clip;
    private boolean invalid;
    private Set<BlockPos> cells = Collections.emptySet();

    void draw(EditorModel model, BlockPreview blocks, BlockPos target, Vec3d camera) {
        BlockPos a = model.anchor == null ? target : model.anchor;
        if (a == null) return;
        BlockPos b = target == null ? a : target;
        int size = model.settings().get(ToolParameters.DIAMETER);
        long detail = BlockPreview.budget();
        BrushShape selected = BrushShape.of(model.settings());
        if (shape != selected || !a.equals(first) || !b.equals(last) || diameter != size || clip != model.selection || budget != detail) {
            shape = selected;
            first = a;
            last = b;
            diameter = size;
            clip = model.selection;
            budget = detail;
            invalid = !Footprints.lineAllowed(a, b, model.limits);
            cells = Collections.emptySet();
            if (!invalid && Math.max(Math.abs(a.getX() - b.getX()), Math.abs(a.getZ() - b.getZ())) <= detail) {
                Set<BlockPos> result = new LinkedHashSet<>();
                try {
                    Footprints.visitLine(a, b, size, shape, clip, p -> {
                        if (p.getY() < 0 || p.getY() > 255) throw new PathTool.Rejected(PathTool.Problem.RANGE);
                        if (result.size() >= detail || PreviewConfig.lowMemory()) throw new BlockPreview.Full();
                        result.add(p);
                    });
                    cells = result;
                } catch (BlockPreview.Full full) { /* Draw the segment for oversized previews. */ }
                catch (PathTool.Rejected outsideWorld) { invalid = true; }
            }
        }
        blocks.draw(cells, model.material, model.mask, model.maskBlocks, model.settings().get(dev.ksu.editor.tool.ToolParameters.FILL_ONLY), a, camera);
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        int color = invalid ? 0xff6058 : 0xffc55f;
        PathOverlay.vertex(buf, new Vec3d(a).add(.5, .5, .5), camera, color);
        PathOverlay.vertex(buf, new Vec3d(b).add(.5, .5, .5), camera, color);
        Tessellator.getInstance().draw();
        WorldOverlay.outline(new Box(a, a), camera, 1f, .7f, .33f);
    }
}
