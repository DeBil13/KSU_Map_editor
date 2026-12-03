package dev.ksu.editor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.math.Vec3d;

/** Camera-facing handles anchored at the selected world knot, including in top-down views. */
final class ExtrusionGizmo {
    private static final int START = 8, TIP = 32;

    static ExtrusionHandle hit(double x, double y) {
        for (ExtrusionHandle h : ExtrusionHandle.values()) {
            double along = x * h.dx + y * h.dy;
            double across = x * h.dy - y * h.dx;
            if (along >= START - 2 && along <= TIP + 3 && Math.abs(across) <= 5) return h;
        }
        return null;
    }

    static int delta(ExtrusionHandle h, double x, double y) {
        return (int) Math.round((x * h.dx + y * h.dy) / 6);
    }

    static ExtrusionHandle pick(WorldOverlay view, Vec3d knot, int x, int y, double scale) {
        Vec3d p = view.project(knot);
        if (p == null || p.z < 0 || p.z >= 1) return null;
        return hit((x - p.x) / scale, (p.y - y) / scale);
    }

    static void draw(EditorModel model, WorldOverlay view, FontRenderer font, int width, int height, int mx, int my) {
        PathDraft draft = model.draft();
        Vec3d p = view.project(draft.selectedPoint());
        if (p == null || p.z < 0 || p.z >= 1) return;
        Minecraft mc = Minecraft.getMinecraft();
        int x = (int) Math.round(p.x * width / mc.displayWidth);
        int y = height - 1 - (int) Math.round(p.y * height / mc.displayHeight);
        ExtrusionHandle active = draft.editing() ? draft.draggedHandle() : hit(mx - x, my - y);
        for (ExtrusionHandle h : ExtrusionHandle.values()) {
            int color = h == active ? 0xffffea96 : 0xff000000 | h.color;
            for (int d = START; d <= TIP; d++) {
                int half = d < TIP - 6 ? 1 : (TIP - d) / 2 + 1;
                int cx = x + h.dx * d, cy = y + h.dy * d;
                int w = Math.abs(h.dy) * half, t = Math.abs(h.dx) * half;
                Gui.drawRect(cx - w, cy - t, cx + w + 1, cy + t + 1, color);
            }
            int value = h.value(model.settings(), draft.localExtrusion() ? draft.knots.get(draft.selected) : null);
            String label = EditorDesk.tr("ksu.extrude." + h.id) + " " + value;
            font.drawStringWithShadow(label, x + h.dx * TIP + 5, y + h.dy * TIP - 4, color);
        }
    }

    private ExtrusionGizmo() {}
}
