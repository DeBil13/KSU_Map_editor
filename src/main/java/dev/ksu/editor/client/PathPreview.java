package dev.ksu.editor.client;

import dev.ksu.editor.tool.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Objects;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

final class PathPreview {
    private PathDraft source;
    private BlockPos cursor;
    private Tool tool;
    private long revision = -1;
    private int width, height, depth;
    private Box clip;
    private PathTool.Problem centerError;
    private boolean curveOnly;
    private long detailBudget;
    List<Vec3d> line = Collections.emptyList();
    Set<BlockPos> centers = Collections.emptySet(), blocks = Collections.emptySet();
    PathTool.Problem error;
    boolean simplified;

    void update(PathDraft draft, ToolSettings settings, Box selection) {
        update(draft, settings, selection, null);
    }

    void update(PathDraft draft, ToolSettings settings, Box selection, BlockPos endpoint) {
        PathTool shape = settings.tool.path;
        int w = settings.get(shape.width), h = settings.get(shape.height), d = settings.get(shape.depth);
        long detail = BlockPreview.budget();
        boolean geometryChanged = source != draft || revision != draft.revision || detailBudget != detail || !Objects.equals(cursor, endpoint);
        if (!geometryChanged && width == w && height == h && depth == d && clip == selection) return;
        if (geometryChanged) {
            source = draft;
            tool = settings.tool;
            cursor = endpoint;
            revision = draft.revision;
            detailBudget = detail;
            line = shape.vertices(draft.knots, draft.closed);
            if (endpoint != null) {
                line = new ArrayList<>(line);
                line.add(new Vec3d(endpoint).add(.5, .5, .5));
            }
            centerError = null;
            centers = Collections.emptySet();
            curveOnly = false;
            try {
                shape.checkNodeCount(draft.knots.size() + (endpoint == null ? 0L : 1L), settings.limits);
                centers = shape.sample(line, settings.limits, (p, size) -> {
                    if (size > detail) throw new BlockPreview.Full();
                });
            } catch (BlockPreview.Full full) { curveOnly = true; }
            catch (PathTool.Rejected e) { centerError = e.reason; }
        }
        width = w;
        height = h;
        depth = d;
        clip = selection;
        error = h == 0 && d == 0 ? PathTool.Problem.EMPTY : centerError;
        simplified = curveOnly;
        blocks = Collections.emptySet();
        if (error == null && !curveOnly) {
            Set<BlockPos> visible = new LinkedHashSet<>();
            try {
                shape.visitBlocks(centers, settings, clip, settings.limits, p -> {
                    if (visible.size() >= detail) throw new BlockPreview.Full();
                    visible.add(p);
                });
                blocks = visible;
            } catch (BlockPreview.Full full) { simplified = true; }
            catch (PathTool.Rejected e) { error = e.reason; }
        }
    }

    String errorKey() {
        if (error == PathTool.Problem.EMPTY) return "ksu.pen.empty";
        return error == PathTool.Problem.RANGE ? "ksu.result.range" : "ksu." + tool.id + ".limit";
    }
}
