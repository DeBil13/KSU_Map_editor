package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath;
import dev.ksu.editor.tool.BezierPath.Knot;
import dev.ksu.editor.tool.PathTool;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.*;
import org.lwjgl.opengl.GL11;

final class PathOverlay {
    static void draw(EditorModel m, PathPreview preview, BlockPreview blocks, Vec3d cameraOrigin, float scale, PathAxes axes, PathAxes.Axis active) {
        PathDraft draft = m.draft();
        if (draft.knots.isEmpty()) { blocks.clear(); return; }
        BlockPos anchor = new BlockPos(draft.knots.get(0).point);
        blocks.draw(preview.blocks, m.material, m.mask, m.maskBlocks, m.settings().get(dev.ksu.editor.tool.ToolParameters.FILL_ONLY), anchor, cameraOrigin);
        GlStateManager.pushMatrix();
        GlStateManager.translate(anchor.getX() - cameraOrigin.x, anchor.getY() - cameraOrigin.y, anchor.getZ() - cameraOrigin.z);

        GlStateManager.disableDepth();
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        Vec3d origin = new Vec3d(anchor);
        buf.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        int pathColor = preview.error == null ? 0x52e5ec : 0xff6058;
        for (Vec3d point : preview.line) vertex(buf, point, origin, pathColor);
        Tessellator.getInstance().draw();

        axes.draw(origin, PathTool.snapStep(m.settings()), active);
        GL11.glPointSize(4 * scale);
        buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
        for (Knot knot : draft.knots) vertex(buf, knot.point, origin, 0xe9ffff);
        Tessellator.getInstance().draw();
        if (draft.selected >= 0) {
            Vec3d p = draft.knots.get(draft.selected).point;
            if (!draft.extruding() && m.tool.path.tangents) drawHandles(buf, draft, p, origin, scale);
            GL11.glPointSize(6 * scale);
            buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
            vertex(buf, p, origin, 0xffdf63);
            Tessellator.getInstance().draw();
        }
        GL11.glPointSize(1);
        GlStateManager.enableDepth();
        GlStateManager.popMatrix();
    }

    private static void drawHandles(BufferBuilder buf, PathDraft draft, Vec3d p, Vec3d origin, float scale) {
        Vec3d in = BezierPath.handle(draft.knots, draft.closed, draft.selected, false);
        Vec3d out = BezierPath.handle(draft.knots, draft.closed, draft.selected, true);
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        vertex(buf, in, origin, 0xffab65); vertex(buf, p, origin, 0xffab65);
        vertex(buf, p, origin, 0xa9ea82); vertex(buf, out, origin, 0xa9ea82);
        Tessellator.getInstance().draw();
        GL11.glPointSize(5 * scale);
        buf.begin(GL11.GL_POINTS, DefaultVertexFormats.POSITION_COLOR);
        vertex(buf, in, origin, 0xffab65); vertex(buf, out, origin, 0xa9ea82);
        Tessellator.getInstance().draw();
    }

    static void vertex(BufferBuilder buf, Vec3d v, Vec3d origin, int color) {
        buf.pos(v.x - origin.x, v.y - origin.y, v.z - origin.z)
                .color(color >> 16, (color >> 8) & 255, color & 255, 255).endVertex();
    }

}
