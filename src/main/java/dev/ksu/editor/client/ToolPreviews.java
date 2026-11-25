package dev.ksu.editor.client;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolParameters;
import java.util.EnumMap;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/** Per-editor dispatch. Tools can share a renderer or register their own without changing the world render loop. */
final class ToolPreviews {
    interface Renderer {
        void draw(EditorScreen screen, BlockPos target, Vec3d camera, float scale);
    }

    private final EnumMap<Tool, Renderer> renderers = new EnumMap<>(Tool.class);
    private final SelectionHighlight selected = new SelectionHighlight();
    private final TerrainPreview terrain = new TerrainPreview();
    private final BlockPreview blocks = new BlockPreview();
    private final QuickLinePreview quick = new QuickLinePreview();
    private final PathPreview aiming = new PathPreview();

    ToolPreviews() {
        for (Tool tool : Tool.values()) {
            if (tool.brush && tool.parameters.contains(ToolParameters.RADIUS)) register(tool, (screen, target, camera, scale) -> terrain.draw(screen.model, blocks, target, camera));
            if (tool.path != null) register(tool, this::path);
        }
        register(Tool.SELECT, this::selection);
        register(Tool.LINE, (screen, target, camera, scale) -> {
            if (screen.model.pathActive()) path(screen, target, camera, scale);
            else quick.draw(screen.model, blocks, target, camera);
        });
    }

    void register(Tool tool, Renderer renderer) { renderers.put(tool, renderer); }

    void draw(EditorScreen screen, BlockPos target, Vec3d camera, float scale) {
        EditorModel m = screen.model;
        Renderer renderer = renderers.get(m.tool);
        if (m.placement != null || renderer == null) { blocks.clear(); return; }
        renderer.draw(screen, m.pick == EditorModel.Pick.NONE ? target : null, camera, scale);
    }

    private void path(EditorScreen screen, BlockPos target, Vec3d camera, float scale) {
        EditorModel m = screen.model;
        PathDraft draft = m.draft();
        boolean aim = !m.tool.path.tangents && draft.knots.size() == 1 && !draft.editing() && target != null;
        PathPreview preview = aim ? aiming : m.stroke;
        preview.update(draft, m.settings(), m.selection, aim ? target : null);
        PathOverlay.draw(m, preview, blocks, camera, scale, screen.worldOverlay.axes, screen.worldOverlay.highlightedAxis);
    }

    private void selection(EditorScreen screen, BlockPos target, Vec3d camera, float scale) {
        EditorModel model = screen.model;
        SelectionHandles handles = screen.worldOverlay.handles;
        if (model.anchor != null && target != null) {
            Box draft = BrushShape.of(model.settings()).selection(model.anchor, target);
            selected.draw(draft, target, camera);
            WorldOverlay.outline(draft, camera, 1f, .78f, .39f);
        } else if (model.selection != null) {
            selected.draw(handles.displayed(model.selection), target, camera);
            handles.draw(screen, camera, scale);
        }
        if (model.anchor != null) WorldOverlay.outline(new Box(model.anchor, model.anchor), camera, 1f, .65f, .28f);
    }

}
