package dev.ksu.editor.client;

import dev.ksu.editor.tool.*;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import static dev.ksu.editor.tool.PenStroke.PEN_WIDTH;
import static dev.ksu.editor.tool.PenStroke.PEN_HEIGHT;

final class PenPreview {
    private long revision = -1;
    private int width, height;
    private Box clip;
    private PenStroke.Problem centerError;
    List<Vec3d> line = Collections.emptyList();
    Set<BlockPos> centers = Collections.emptySet(), blocks = Collections.emptySet();
    PenStroke.Problem error;

    void update(PenDraft draft, ToolSettings settings, Box selection) {
        int w = settings.get(PEN_WIDTH), h = settings.get(PEN_HEIGHT);
        boolean geometryChanged = revision != draft.revision;
        if (!geometryChanged && width == w && height == h && clip == selection) return;
        if (geometryChanged) {
            revision = draft.revision;
            line = BezierPath.flatten(draft.knots, draft.closed);
            centerError = null;
            try { centers = PenStroke.centers(line); }
            catch (PenStroke.Rejected e) { centers = Collections.emptySet(); centerError = e.reason; }
        }
        width = w;
        height = h;
        clip = selection;
        error = centerError;
        blocks = Collections.emptySet();
        if (error == null) {
            try { blocks = PenStroke.blocks(centers, w, h, clip); }
            catch (PenStroke.Rejected e) { error = e.reason; }
        }
    }

    String errorKey() { return error == PenStroke.Problem.RANGE ? "ksu.result.range" : "ksu.pen.limit"; }
}
