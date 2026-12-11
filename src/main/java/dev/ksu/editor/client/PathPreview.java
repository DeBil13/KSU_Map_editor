package dev.ksu.editor.client;

import dev.ksu.editor.tool.shape.BrushShape;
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
    private BrushShape brushShape;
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
    StrokeProfile profile;

    void update(PathDraft draft, ToolSettings settings, Box selection) {
        update(draft, settings, selection, null);
    }

    void update(PathDraft draft, ToolSettings settings, Box selection, BlockPos endpoint) {
        PathTool shape = settings.tool.path;
        int w = settings.get(shape.width), h = settings.get(shape.height), d = settings.get(shape.depth);
        long detail = BlockPreview.budget();
        boolean geometryChanged = source != draft || revision != draft.revision || detailBudget != detail || !Objects.equals(cursor, endpoint);
        BrushShape currentShape = BrushShape.of(settings);
        if (!geometryChanged && currentShape == brushShape && width == w && height == h && depth == d && clip == selection) return;
        brushShape = currentShape;
        if (draft.knots.stream().anyMatch(BezierPath.Knot::local)) {
            source = draft;
            revision = draft.revision;
            detailBudget = detail;
            tool = settings.tool;
            cursor = endpoint;
            width = w;
            height = h;
            depth = d;
            clip = selection;
            List<BezierPath.Knot> knots = draft.knots;
            if (endpoint != null) {
                knots = new ArrayList<>(knots);
                knots.add(new BezierPath.Knot(new Vec3d(endpoint).add(.5,.5,.5)));
            }
            profile = StrokeProfile.from(knots, draft.closed, settings);
            line = profile.line;
            blocks = Collections.emptySet();
            centers = Collections.emptySet();
            error = null;
            simplified = false;
            Set<BlockPos> visible = new LinkedHashSet<>();
            long[] sampled = {0};
            try {
                profile.visit(settings, settings.limits, clip, p -> {
                    if (++sampled[0] > detail || PreviewConfig.lowMemory()) throw new BlockPreview.Full();
                }, p -> {
                    if (visible.size() >= detail || PreviewConfig.lowMemory()) throw new BlockPreview.Full();
                    visible.add(p);
                });
                blocks = visible;
            } catch (BlockPreview.Full full) { simplified = true; }
            catch (PathTool.Rejected rejected) { error = rejected.reason; }
            return;
        }
        profile = null;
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
                    if (size > detail || PreviewConfig.lowMemory()) throw new BlockPreview.Full();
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
                    if (visible.size() >= detail || PreviewConfig.lowMemory()) throw new BlockPreview.Full();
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
