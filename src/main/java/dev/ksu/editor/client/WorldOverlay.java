package dev.ksu.editor.client;

import dev.ksu.editor.EditorLog;

import dev.ksu.editor.tool.*;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.RenderManager;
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
    final SelectionHandles handles = new SelectionHandles();
    final PathAxes axes = new PathAxes();
    PathAxes.Axis highlightedAxis;
    private final ToolPreviews previews = new ToolPreviews();
    private final Limits limits;
    private Tool loggedTool;
    private BlockPos loggedTarget;
    private long loggedRevision;
    private Placement loggedPlacement;
    private String loggedHint;
    private long nextPreviewLog;
    private String lastPreviewWarning;
    WorldOverlay(Limits limits) { this.limits = limits; }
    void close() { previews.close(); }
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
            RayTraceResult hit = world.rayTraceBlocks(near, end, true, false, false);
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
        if (handles.dragging()) {
            if (!Display.isActive() || m.placement == null && m.tool != Tool.SELECT) handles.cancel();
            else {
                handles.drag(this, x, y);
                if (!EditorKeys.held(EditorKeys.APPLY)) handles.release(m);
            }
        }
        if (m.editingPath()) {
            if (!Display.isActive()) m.cancelPathDrag();
            else if (screen.pathInput.held()) screen.pathInput.drag(x, y, pointing);
            else screen.pathInput.release(x, y, pointing);
        }
        BlockPos target = m.target(hover);

        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        GlStateManager.depthMask(false);
        GlStateManager.glLineWidth(2);
        if (m.selection != null) outline(handles.displayed(m.selection), origin, 0.25f, 0.84f, 0.76f);
        if (m.placement != null) {
            Placement p = m.placement;
            boolean allowed = p.kind.usesSource() || m.mask == dev.ksu.editor.tool.Mask.OFF || m.mask.accepts(
                    mc.world.getBlockState(p.shape.bounds(p.origin)
                            .contactCell(p.normal()).offset(p.normal().getOpposite())),m.maskBlocks);
            if (allowed) ghost.draw(p, origin, m.structureFillOnly(),
                    m.preferences.settings(Tool.SELECT).get(dev.ksu.editor.tool.ToolParameters.INCLUDE_AIR));
            if (p.canMove() && allowed) outline(p.shape.bounds(p.origin), origin, 0.42f, 1f, 0.53f);
            else outline(p.shape.bounds(p.origin), origin, 1f, 0.31f, 0.28f);
            if (target != null && p.canMove()) {
                BlockPos at = hover.getBlockPos().offset(hover.sideHit);
                outline(new Box(at, at), origin, 1f, .7f, .33f);
            }
        } else ghost.clear();
        float scale = (float) mc.displayWidth / screen.width;
        axes.update(this, m.pathActive() && !m.draft().extruding() ? m.draft().selectedPoint() : null, scale);
        highlightedAxis = m.editingPath() ? screen.pathInput.activeAxis() : pointing && !look ? axes.pick(x, y) : null;
        if (m.placement == null && target != null) outline(new Box(target, target), origin, 1f, .78f, .39f);
        previews.draw(screen, target, origin, scale);
        String hint = screen.brushPreviewHint;
        boolean warning = "ksu.brush.preview.memory".equals(hint) || "ksu.brush.preview.restricted".equals(hint)
                || "ksu.result.limit".equals(hint) || "ksu.result.range".equals(hint);
        if (warning && !hint.equals(lastPreviewWarning)) EditorLog.warning("preview/"+m.tool.id,hint,null);
        lastPreviewWarning = warning ? hint : null;
        if (EditorLog.debugEnabled()) {
            long now = System.nanoTime();
            boolean changed = !java.util.Objects.equals(loggedTarget,target) || loggedRevision != m.settings().revision()
                    || loggedPlacement != m.placement || !java.util.Objects.equals(loggedHint,hint);
            if (loggedTool != m.tool || changed && now - nextPreviewLog >= 0) {
                loggedTarget = target;
                loggedPlacement = m.placement;
                loggedHint = hint;
                loggedRevision = m.settings().revision();
                loggedTool = m.tool;
                nextPreviewLog = now + 1_000_000_000L;
                EditorLog.debug("preview/"+m.tool.id,"Target="+target+" placement="+(m.placement != null)+" status="+(hint == null ? "ready" : hint));
            }
        }
        screen.highlightContext(origin);
        handles.drawAxes(m, this, origin, scale, x, y);
        GlStateManager.glLineWidth(1);
        GlStateManager.depthMask(true);
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.color(1, 1, 1, 1);
    }

    static void outline(Box box, Vec3d camera, float r, float g, float b) {
        ShapeOutline.draw(box.volume, camera, r, g, b);
    }
}
