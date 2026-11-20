package dev.ksu.editor.client;

import dev.ksu.editor.tool.*;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import static dev.ksu.editor.tool.PenStroke.PEN_WIDTH;
import static dev.ksu.editor.tool.PenStroke.PEN_HEIGHT;
import static dev.ksu.editor.tool.PenStroke.PEN_DEPTH;

final class PenPreview {
    private long revision = -1;
    private int width, height, depth;
    private Box clip;
    private PenStroke.Problem centerError;
    List<Vec3d> line = Collections.emptyList();
    Set<BlockPos> centers = Collections.emptySet(), blocks = Collections.emptySet();
    PenStroke.Problem error;
    boolean simplified;

    void update(PenDraft draft, ToolSettings settings, Box selection) {
        int w = settings.get(PEN_WIDTH), h = settings.get(PEN_HEIGHT), d = settings.get(PEN_DEPTH);
        boolean geometryChanged = revision != draft.revision;
        if (!geometryChanged && width == w && height == h && depth == d && clip == selection) return;
        if (geometryChanged) {
            revision = draft.revision;
            line = BezierPath.flatten(draft.knots, draft.closed);
            centerError = null;
            try { centers = PenStroke.centers(line, settings.limits); }
            catch (PenStroke.Rejected e) { centers = Collections.emptySet(); centerError = e.reason; }
        }
        width = w;
        height = h;
        depth = d;
        clip = selection;
        error = centerError;
        simplified = false;
        blocks = Collections.emptySet();
        if (error == null) {
            Minecraft mc = Minecraft.getMinecraft();
            long detail = Math.max(1L, (long) mc.displayWidth * mc.displayHeight / 16);
            Set<BlockPos> visible = new LinkedHashSet<>();
            try {
                PenStroke.visitBlocks(centers, w, h, d, clip, settings.limits, p -> {
                    if (visible.size() >= detail) throw new PreviewFull();
                    visible.add(p);
                });
                blocks = visible;
            } catch (PreviewFull full) { simplified = true; }
            catch (PenStroke.Rejected e) { error = e.reason; }
        }
    }

    /** Very large previews draw the Bézier path; the server still receives and validates the complete stroke. */
    private static final class PreviewFull extends RuntimeException {
        PreviewFull() { super(null, null, false, false); }
    }

    String errorKey() {
        if (error == PenStroke.Problem.EMPTY) return "ksu.pen.empty";
        return error == PenStroke.Problem.RANGE ? "ksu.result.range" : "ksu.pen.limit";
    }
}
