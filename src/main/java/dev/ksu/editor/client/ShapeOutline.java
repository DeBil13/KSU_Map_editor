package dev.ksu.editor.client;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.shape.ShapeVolume;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** Constant-detail wire outline, including when a voxel preview exceeds the display budget. */
final class ShapeOutline {
    static void draw(ShapeVolume v, Vec3d camera, float red, float green, float blue) {
        draw(v, 0, camera, red, green, blue);
    }

    static void draw(ShapeVolume v, int coneDirection, Vec3d camera, float red, float green, float blue) {
        AxisAlignedBB box = new AxisAlignedBB(v.x0, v.y0, v.z0, v.x1 + 1, v.y1 + 1, v.z1 + 1)
                .offset(-camera.x, -camera.y, -camera.z);
        if (v.shape == BrushShape.CUBE || v.shape == BrushShape.SQUARE) {
            RenderGlobal.drawSelectionBoundingBox(box.grow(.007), red, green, blue, .95f);
            return;
        }
        Vec3d c = box.getCenter();
        double[] center = {c.x, c.y, c.z};
        double[] radius = {(box.maxX - box.minX) / 2, (box.maxY - box.minY) / 2, (box.maxZ - box.minZ) / 2};
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        for (int axis = 0; axis < 3; axis++) {
            if (v.shape == BrushShape.CYLINDER && axis != v.axis) continue;
            int sides = v.shape == BrushShape.CYLINDER ? 2 : 1;
            for (int side = 0; side < sides; side++) {
                double offset = sides == 1 ? 0 : side * 2 - 1;
                if (coneDirection != 0 && offset == coneDirection) continue;
                buf.begin(GL11.GL_LINE_LOOP, DefaultVertexFormats.POSITION_COLOR);
                for (int i = 0; i < 64; i++)
                    vertex(buf, center, radius, axis, offset, i * Math.PI / 32, red, green, blue);
                tess.draw();
            }
            if (sides == 2) {
                buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                for (int i = 0; i < 4; i++) for (int end = -1; end <= 1; end += 2) {
                    if (coneDirection != 0 && end == coneDirection) {
                        buf.pos(center[0] + (axis == 0 ? end*radius[0] : 0),
                                center[1] + (axis == 1 ? end*radius[1] : 0),
                                center[2] + (axis == 2 ? end*radius[2] : 0)).color(red, green, blue, .95f).endVertex();
                    } else vertex(buf, center, radius, axis, end, i * Math.PI / 2, red, green, blue);
                }
                tess.draw();
            }
        }
    }

    private static void vertex(BufferBuilder buf, double[] center, double[] radius, int axis, double offset,
                               double angle, float red, float green, float blue) {
        double u = Math.cos(angle), v = Math.sin(angle);
        double x = axis == 0 ? offset : axis == 1 ? v : u;
        double y = axis == 1 ? offset : axis == 2 ? v : u;
        double z = axis == 2 ? offset : axis == 0 ? v : u;
        buf.pos(center[0] + radius[0] * x, center[1] + radius[1] * y, center[2] + radius[2] * z)
                .color(red, green, blue, .95f).endVertex();
    }
    private ShapeOutline() {}
}
