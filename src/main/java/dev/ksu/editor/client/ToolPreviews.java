package dev.ksu.editor.client;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolParameters;
import java.util.EnumMap;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** Per-editor dispatch. Tools can share a renderer or register their own without changing the world render loop. */
final class ToolPreviews {
    interface Renderer {
        void draw(EditorScreen screen, BlockPos target, Vec3d camera, float scale);
    }

    private final EnumMap<Tool, Renderer> renderers = new EnumMap<>(Tool.class);
    private final BlockPreview blocks = new BlockPreview();
    private final QuickLinePreview quick = new QuickLinePreview();
    private final PathPreview aiming = new PathPreview();

    ToolPreviews() {
        for (Tool tool : Tool.values()) {
            if (tool.brush && tool.parameters.contains(ToolParameters.RADIUS)) register(tool, ToolPreviews::brush);
            if (tool.path != null) register(tool, this::path);
        }
        register(Tool.SELECT, ToolPreviews::selection);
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

    private static void selection(EditorScreen screen, BlockPos target, Vec3d camera, float scale) {
        BlockPos anchor = screen.model.anchor;
        if (anchor == null) return;
        if (target != null) WorldOverlay.outline(new Box(anchor, target), camera, 1f, .78f, .39f);
        WorldOverlay.outline(new Box(anchor, anchor), camera, 1f, .65f, .28f);
    }

    private static void brush(EditorScreen screen, BlockPos target, Vec3d camera, float scale) {
        if (target == null) return;
        double radius = screen.model.settings().get(ToolParameters.RADIUS) + .5;
        Vec3d p = new Vec3d(target).add(.5, 1.025, .5).subtract(camera);
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= 64; i++) {
            double a = Math.PI * 2 * i / 64;
            buf.pos(p.x + Math.cos(a) * radius, p.y, p.z + Math.sin(a) * radius).color(255, 197, 95, 225).endVertex();
        }
        Tessellator.getInstance().draw();
    }
}
