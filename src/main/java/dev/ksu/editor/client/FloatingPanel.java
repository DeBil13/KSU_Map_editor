package dev.ksu.editor.client;

import dev.ksu.editor.KsuEditor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.common.config.Configuration;

final class FloatingPanel extends Gui {
    static final int HEADER = 15, FOOTER = 16, MARGIN = 4, ROW = 15;
    private static final int TEXT = 0xffe4ebe9, DIM = 0xffa1adae, AMBER = 0xffefc082;
    final String id;
    int x, y, w, h;
    boolean folded;
    private double u, v;
    private int cursor;
    private final List<Cell> cells = new ArrayList<>();
    private String title;

    FloatingPanel(String id, int width, double u, double v, boolean folded, Configuration cfg) {
        this.id = id;
        this.w = cfg.getInt("width", id, width, 78, 192, "");
        this.u = cfg.getFloat("x", id, (float) u, 0, 1, "");
        this.v = cfg.getFloat("y", id, (float) v, 0, 1, "");
        this.folded = cfg.getBoolean("folded", id, folded, "");
    }

    void save(Configuration cfg) {
        cfg.get(id, "width", w).set(w);
        cfg.get(id, "x", u).set(u);
        cfg.get(id, "y", v).set(v);
        cfg.get(id, "folded", folded).set(folded);
    }

    void begin(String title) {
        this.title = title;
        cells.clear();
        cursor = HEADER + 3;
    }

    void button(String text, String tip, boolean selected, Runnable action) {
        add(3, cursor, w - 6, text, tip, selected, action, null);
        cursor += ROW;
    }

    void tool(String id, String text, String tip, boolean selected, Runnable action) {
        add(3, cursor, w - 6, text, tip, selected, action,
                new ResourceLocation(KsuEditor.ID, "textures/gui/tools/" + id + ".png"));
        cursor += ROW;
    }

    void pair(String left, String right, Runnable a, Runnable b, String tipA, String tipB) {
        int half = (w - 7) / 2;
        add(3, cursor, half, left, tipA, false, a, null);
        add(half + 4, cursor, w - 7 - half, right, tipB, false, b, null);
        cursor += ROW;
    }

    void stepper(String text, Runnable less, Runnable more, String tip) {
        add(3, cursor, w - 37, text, tip, false, null, null);
        add(w - 32, cursor, 14, "−", tip, false, less, null);
        add(w - 17, cursor, 14, "+", tip, false, more, null);
        cursor += ROW;
    }

    private void add(int left, int top, int width, String text, String tip, boolean selected, Runnable action, ResourceLocation icon) {
        cells.add(new Cell(left, top, width, text, tip, selected, action, icon));
    }

    void layout(int screenW, int screenH) {
        h = folded ? HEADER : cursor + 2;
        x = MARGIN + (int) Math.round(u * availableX(screenW));
        y = MARGIN + (int) Math.round(v * availableY(screenH));
    }

    void move(int left, int top, int screenW, int screenH) {
        u = MathHelper.clamp((left - MARGIN) / (double) Math.max(1, availableX(screenW)), 0, 1);
        v = MathHelper.clamp((top - MARGIN) / (double) Math.max(1, availableY(screenH)), 0, 1);
        layout(screenW, screenH);
    }

    private int availableX(int width) { return Math.max(0, width - w - 2 * MARGIN); }
    private int availableY(int height) { return Math.max(0, height - FOOTER - h - 2 * MARGIN); }

    boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    boolean isEdge(int mx, int my) { return !folded && mx >= x + w - 3 && my >= y + HEADER; }

    String tooltip(int mx, int my) {
        if (!contains(mx, my)) return "";
        if (my < y + HEADER) return EditorDesk.tr("ksu.ui.drag");
        if (isEdge(mx, my)) return EditorDesk.tr("ksu.ui.resize");
        Cell c = cell(mx, my);
        return c == null ? "" : c.tip;
    }

    void clickCell(int mx, int my) {
        Cell c = cell(mx, my);
        if (c != null && c.action != null) c.action.run();
    }

    private Cell cell(int mx, int my) {
        if (!folded) for (Cell c : cells) if (c.contains(mx - x, my - y)) return c;
        return null;
    }

    void draw(int mx, int my, boolean onTopAtMouse) {
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer font = mc.fontRenderer;
        drawRect(x + 1, y + 2, x + w + 1, y + h + 2, 0x55000000);
        drawRect(x, y, x + w, y + h, 0xee172427);
        drawRect(x, y, x + w, y + HEADER, 0xfa233336);
        drawRect(x, y, x + 2, y + HEADER, 0xff83bab2);
        font.drawString(font.trimStringToWidth(title, w - 22), x + 6, y + 4, TEXT);
        font.drawString(folded ? "+" : "−", x + w - 11, y + 4, DIM);
        if (folded) return;
        for (Cell c : cells) {
            int left = x + c.left, top = y + c.top;
            boolean hover = onTopAtMouse && c.contains(mx - x, my - y) && c.action != null;
            if (c.action != null) drawRect(left, top, left + c.w, top + ROW - 1,
                    hover ? 0xff41514b : c.selected ? 0xff364a45 : 0xe32a383a);
            if (c.selected) drawRect(left, top, left + 2, top + ROW - 1, AMBER);
            int tx = left + 4;
            if (c.icon != null) {
                GlStateManager.color(1, 1, 1, 1);
                mc.getTextureManager().bindTexture(c.icon);
                drawModalRectWithCustomSizedTexture(tx, top + 2, 0, 0, 10, 10, 10, 10);
                tx += 14;
            }
            String label = font.trimStringToWidth(c.text, Math.max(1, left + c.w - tx - 2));
            font.drawString(label, tx, top + 3, c.selected ? AMBER : c.action == null ? DIM : TEXT);
        }
    }

    private static final class Cell {
        final int left, top, w;
        final String text, tip;
        final boolean selected;
        final Runnable action;
        final ResourceLocation icon;
        Cell(int left, int top, int w, String text, String tip, boolean selected, Runnable action, ResourceLocation icon) {
            this.left = left; this.top = top; this.w = w;
            this.text = text; this.tip = tip; this.selected = selected; this.action = action; this.icon = icon;
        }
        boolean contains(int x, int y) { return x >= left && x < left + w && y >= top && y < top + ROW - 1; }
    }
}
