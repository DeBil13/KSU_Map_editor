package dev.ksu.editor.client;

import dev.ksu.editor.tool.*;
import static dev.ksu.editor.tool.ToolParameters.*;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.GLU;

/** Unprojects the actual viewport, including the current FOV, GUI scale and camera rotation. */
final class WorldOverlay {
    private final FloatBuffer modelview = BufferUtils.createFloatBuffer(16);
    private final FloatBuffer projection = BufferUtils.createFloatBuffer(16);
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);
    private final FloatBuffer vector = BufferUtils.createFloatBuffer(3);
    private Vec3d origin;
    private final StructureGhost ghost = new StructureGhost();
    final PenAxes axes = new PenAxes();
    PenAxes.Axis highlightedAxis;
    private final PenOverlay penOverlay = new PenOverlay();
    private final Limits limits;
    WorldOverlay(Limits limits) { this.limits = limits; }
    RayTraceResult hover;
    BlockPos inspected;

    RayTraceResult pick(int pixelX, int pixelY) {
        if (origin == null) return null;
        Vec3d near = unproject(pixelX, pixelY, 0);
        Vec3d far = unproject(pixelX, pixelY, 0.9f);
        if (near == null || far == null) return null;
        World world = Minecraft.getMinecraft().world;
        Vec3d direction = far.subtract(near).normalize();
        if (direction.equals(Vec3d.ZERO)) return null;
        double distance = limits.get(Limits.PICK);
        double remaining = distance == 0 ? Double.POSITIVE_INFINITY : distance;
        // Vanilla limits the iterations in a single rayTraceBlocks call. Walk loaded chunks in short spans.
        while (remaining > 0 && world.isBlockLoaded(new BlockPos(near.x, 0, near.z), false)) {
            double step = Math.min(remaining, 16);
            Vec3d end = near.add(direction.scale(step));
            RayTraceResult hit = world.rayTraceBlocks(near, end, false, true, false);
            if (hit != null) return hit;
            if ((end.y < 0 && direction.y <= 0) || (end.y >= world.getHeight() && direction.y >= 0)
                    || !world.getWorldBorder().contains(new BlockPos(end))) break;
            near = end;
            remaining -= step;
        }
        return null;
    }

    Vec3d project(Vec3d world) {
        if (origin == null) return null;
        Vec3d p = world.subtract(origin);
        if (!GLU.gluProject((float) p.x, (float) p.y, (float) p.z, modelview, projection, viewport, vector)) return null;
        return new Vec3d(vector.get(0), vector.get(1), vector.get(2));
    }

    Vec3d unproject(int x, int y, float depth) {
        if (origin == null) return null;
        if (!GLU.gluUnProject(x, y, depth, modelview, projection, viewport, vector)) return null;
        return origin.add(vector.get(0), vector.get(1), vector.get(2));
    }

    void render(EditorScreen screen) {
        Minecraft mc = Minecraft.getMinecraft();
        RenderManager rm = mc.getRenderManager();
        origin = new Vec3d(rm.viewerPosX, rm.viewerPosY, rm.viewerPosZ);
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelview);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projection);
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        boolean look = screen.camera != null && screen.camera.looking;
        int x = look ? mc.displayWidth / 2 : Mouse.getX(), y = look ? mc.displayHeight / 2 : Mouse.getY();
        boolean pointing = look || screen.inView(x * screen.width / mc.displayWidth,
                screen.height - 1 - y * screen.height / mc.displayHeight);
        hover = pointing ? pick(x, y) : null;
        if (pointing) inspected = hover == null ? null : hover.getBlockPos();
        EditorModel m = screen.model;
        if (m.pen.editing()) {
            if (!Display.isActive()) m.pen.cancelDrag();
            else if (EditorKeys.held(EditorKeys.APPLY)) screen.penInput.drag(x, y);
            else screen.penInput.release(x, y);
        }
        BlockPos target = m.target(hover);

        GlStateManager.pushMatrix();
        GlStateManager.translate(-origin.x, -origin.y, -origin.z);
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.depthMask(false);
        GlStateManager.glLineWidth(2);
        if (m.selection != null) outline(m.selection, 0.25f, 0.84f, 0.76f);
        if (m.placement != null) {
            Placement p = m.placement;
            ghost.draw(p);
            if (p.canMove()) outline(p.shape.bounds(p.origin), 0.42f, 1f, 0.53f);
            else outline(p.shape.bounds(p.origin), 1f, 0.31f, 0.28f);
            if (target != null && p.canMove()) nib(hover.getBlockPos().offset(hover.sideHit), 1);
        } else ghost.clear();
        if (m.placement == null && target != null) {
            outline(new Box(target, target), 1f, 0.78f, 0.39f);
            if (m.pick == EditorModel.Pick.NONE) {
                if (m.tool.brush && m.tool.parameters.contains(RADIUS)) ring(target, m.settings().get(RADIUS));
                if (m.tool == Tool.SELECT && m.anchor != null) outline(new Box(m.anchor, target), 1f, 0.78f, 0.39f);
                if (m.tool == Tool.LINE) {
                    nib(target, m.settings().get(DIAMETER));
                    if (m.anchor != null) segment(m.anchor, target);
                }
            }
        }
        if (m.anchor != null) {
            if (m.tool == Tool.LINE) nib(m.anchor, m.settings().get(DIAMETER));
            else outline(new Box(m.anchor, m.anchor), 1f, 0.65f, 0.28f);
        }
        GlStateManager.popMatrix();
        if (m.penActive()) {
            m.stroke.update(m.pen, m.settings(), m.selection);
            float scale = (float) mc.displayWidth / screen.width;
            axes.update(this, m.pen.selectedPoint(), scale);
            highlightedAxis = m.pen.editing() ? screen.penInput.activeAxis() : pointing && !look ? axes.pick(x, y) : null;
            penOverlay.draw(m, origin, scale, axes, highlightedAxis);
        } else penOverlay.clear();
        GlStateManager.glLineWidth(1);
        GlStateManager.depthMask(true);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.color(1, 1, 1, 1);
    }

    private static void nib(BlockPos p, int diameter) {
        int low = -(diameter - 1) / 2, high = diameter / 2;
        outline(new Box(p.add(low, low, low), p.add(high, high, high)), 1f, 0.7f, 0.33f);
    }

    private static void outline(Box box, float r, float g, float b) {
        AxisAlignedBB bb = new AxisAlignedBB(box.min, box.max.add(1, 1, 1)).grow(0.007);
        RenderGlobal.drawSelectionBoundingBox(bb, r, g, b, 0.95f);
    }

    private static void ring(BlockPos p, int radius) {
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(GL11.GL_LINE_STRIP, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i <= 64; i++) {
            double a = Math.PI * 2 * i / 64;
            buf.pos(p.getX() + 0.5 + Math.cos(a) * (radius + 0.5), p.getY() + 1.025,
                    p.getZ() + 0.5 + Math.sin(a) * (radius + 0.5)).color(255, 197, 95, 225).endVertex();
        }
        Tessellator.getInstance().draw();
    }

    private static void segment(BlockPos a, BlockPos b) {
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        buf.pos(a.getX() + 0.5, a.getY() + 0.5, a.getZ() + 0.5).color(255, 197, 95, 240).endVertex();
        buf.pos(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5).color(255, 197, 95, 240).endVertex();
        Tessellator.getInstance().draw();
    }
}
