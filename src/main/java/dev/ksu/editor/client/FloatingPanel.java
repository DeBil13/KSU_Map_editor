package dev.ksu.editor.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.common.config.Configuration;

final class FloatingPanel extends Gui {
    static final int HEADER = 11, FOOTER = 14, MARGIN = 2, MIN_WIDTH = 62, MAX_WIDTH = 192;
    private static final int ROW = 13, GRID = 15, PAD = 2;
    final String id;
    int x, y, w, h;
    boolean folded, floating, open;
    private double u, v;
    private int cursor, gridCount, lastScreenHeight, scroll, maxScroll;
    private String title;
    private final List<Cell> cells = new ArrayList<>();

    FloatingPanel(String id, int width, boolean right, boolean folded, Configuration cfg) {
        this.id = id;
        open = cfg.getBoolean("open", id, "tools".equals(id) || "options".equals(id), "");
        boolean legacy = cfg.hasKey(id, "x") && !cfg.hasKey(id, "floating");
        w = cfg.getInt("width", id, width, minimumWidth(), MAX_WIDTH, "");
        u = cfg.getFloat("x", id, right ? 1 : 0, 0, 1, "");
        v = cfg.getFloat("y", id, 0, 0, 1, "");
        this.folded = cfg.getBoolean("folded", id, folded, "");
        // 0.1.0 saved even untouched panels. Re-dock its defaults and keep custom positions and sizes.
        boolean oldDefault = u == ("tools".equals(id) ? 0 : 1) && v == ("mask".equals(id) ? 1 : 0);
        floating = cfg.getBoolean("floating", id, legacy && !oldDefault, "");
        if (!floating && (id.equals("tools") || id.equals("options")) && w == 82) w = width;
        if (legacy && w == ("tools".equals(id) ? 90 : 112)) w = width;
    }

    int minimumWidth() { return "tools".equals(id) ? 29 : MIN_WIDTH; }

    void scroll(int direction) { scroll = MathHelper.clamp(scroll+direction*ROW,0,maxScroll); }

    void save(Configuration cfg) {
        cfg.get(id, "open", open).set(open);
        cfg.get(id, "width", w).set(w);
        cfg.get(id, "x", u).set(u);
        cfg.get(id, "y", v).set(v);
        cfg.get(id, "folded", folded).set(folded);
        cfg.get(id, "floating", floating).set(floating);
    }

    void begin(String title) {
        this.title = title;
        cells.clear();
        cursor = HEADER + PAD;
        gridCount = 0;
    }

    void tile(String icon, ItemStack stack, String tip, boolean selected, Runnable action) {
        int columns = Math.max(1, (w - PAD * 2) / GRID);
        add(PAD + gridCount % columns * GRID, cursor + gridCount / columns * GRID, GRID - 1, GRID - 1,
                "", icon, stack, tip, selected, action);
        gridCount++;
    }

    private void finishGrid() {
        int columns = Math.max(1, (w - PAD * 2) / GRID);
        cursor += (gridCount + columns - 1) / columns * GRID;
        gridCount = 0;
    }

    void row(String value, String icon, ItemStack stack, String tip, boolean selected, Runnable action) {
        finishGrid();
        add(PAD, cursor, w - 2 * PAD, ROW - 1, value, icon, stack, tip, selected, action);
        cursor += ROW;
    }

    void stepper(String label, String value, Runnable edit, Runnable less, Runnable more, String tip) {
        finishGrid();
        int available = w-2*PAD-2*ROW;
        int valueWidth = Math.max(14,available/2);
        int labelWidth = available-valueWidth;
        add(PAD,cursor,labelWidth,ROW-1,label,null,ItemStack.EMPTY,tip,false,edit);
        int minus = PAD+labelWidth;
        add(minus,cursor,ROW-1,ROW-1,"","actions/minus",ItemStack.EMPTY,tip,false,less);
        add(minus+ROW,cursor,valueWidth,ROW-1,value,null,ItemStack.EMPTY,tip,false,edit);
        add(w-PAD-ROW,cursor,ROW-1,ROW-1,"","actions/plus",ItemStack.EMPTY,tip,false,more);
        cursor += ROW;
    }

    private void add(int left, int top, int width, int height, String text, String icon, ItemStack stack,
                     String tip, boolean selected, Runnable action) {
        cells.add(new Cell(left, top, width, height, text, icon, stack, tip, selected, action));
    }

    void layout(int width, int height, boolean right, int dockY) {
        finishGrid();
        int nextHeight = folded ? HEADER : cursor + 1;
        int available = Math.max(HEADER+ROW+2,height-FOOTER-2*MARGIN);
        maxScroll = Math.max(0,nextHeight-available);
        scroll = Math.min(scroll,maxScroll);
        nextHeight = Math.min(nextHeight,available);
        if (floating && nextHeight != h && lastScreenHeight == height) {
            int travel = height - FOOTER - nextHeight - 2 * MARGIN;
            v = MathHelper.clamp((y - MARGIN) / (double) Math.max(1, travel), 0, 1);
        }
        h = nextHeight;
        lastScreenHeight = height;
        x = MARGIN + (floating ? (int) Math.round(u * availableX(width)) : right ? availableX(width) : 0);
        y = MARGIN + (floating ? (int) Math.round(v * availableY(height)) : Math.min(dockY - MARGIN, availableY(height)));
    }

    void move(int left, int top, int width, int height) {
        floating = true;
        u = MathHelper.clamp((left - MARGIN) / (double) Math.max(1, availableX(width)), 0, 1);
        v = MathHelper.clamp((top - MARGIN) / (double) Math.max(1, availableY(height)), 0, 1);
        layout(width, height, false, MARGIN);
    }

    private int availableX(int width) { return Math.max(0, width - w - 2 * MARGIN); }
    private int availableY(int height) { return Math.max(0, height - FOOTER - h - 2 * MARGIN); }
    boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    boolean isEdge(int mx, int my) { return !folded && mx >= x + w - 2 && my >= y + HEADER; }

    String tooltip(int mx, int my) {
        if (my < y + HEADER) {
            if (mx >= x + w - 11) return EditorDesk.tr("ksu.window.close");
            if (mx >= x + w - 22) return EditorDesk.tr("ksu.window.fold");
            return EditorDesk.tr("ksu.ui.drag");
        }
        if (isEdge(mx, my)) return EditorDesk.tr("ksu.ui.resize");
        Cell c = cell(mx, my);
        return c == null ? "" : c.tip;
    }

    void clickCell(int mx, int my) {
        Cell c = cell(mx, my);
        if (c != null && c.action != null) c.action.run();
    }

    void context(java.util.function.Function<Runnable,WorldContext> factory) {
        cells.get(cells.size()-1).context = factory;
    }

    WorldContext contextAt(int mx,int my,Runnable close) {
        Cell c = cell(mx,my);
        return c == null || c.context == null ? null : c.context.apply(close);
    }

    private Cell cell(int mx, int my) {
        if (!folded) for (Cell c : cells) if (visibleCell(c) && c.contains(mx-x,my-y+scroll)) return c;
        return null;
    }

    private boolean visibleCell(Cell c) {
        return c.top-scroll >= HEADER && c.top+c.h-scroll <= h;
    }

    void draw(int mx, int my, boolean onTopAtMouse) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        drawRect(x, y, x + w, y + h, EditorArt.PANEL);
        drawRect(x, y, x + w, y + HEADER, EditorArt.HEADER);
        drawRect(x, y + HEADER - 1, x + w, y + HEADER, EditorArt.RULE);
        String tab = font.trimStringToWidth(title, w - 26);
        drawRect(x + 1, y + 1, x + 6 + font.getStringWidth(tab), y + HEADER - 1, EditorArt.TAB);
        font.drawString(tab, x + 3, y + 1, EditorArt.TEXT);
        EditorArt.icon(folded ? "actions/expand" : "actions/collapse", x + w - 22, y, 10, true);
        EditorArt.icon("actions/exit", x + w - 11, y, 10, true);
        if (folded) return;
        if (maxScroll > 0) {
            int bar = Math.max(5,(h-HEADER)*(h-HEADER)/(h-HEADER+maxScroll));
            int barY = y+HEADER+(h-HEADER-bar)*scroll/maxScroll;
            drawRect(x+w-2,barY,x+w,barY+bar,EditorArt.ACCENT);
        }
        for (Cell c : cells) {
            if (!visibleCell(c)) continue;
            int left = x + c.left, top = y + c.top-scroll;
            boolean hovered = onTopAtMouse && c.contains(mx - x, my - y+scroll) && c.action != null;
            if (c.action != null || c.text.isEmpty())
                drawRect(left, top, left + c.w, top + c.h, hovered ? EditorArt.HOVER : c.selected ? EditorArt.ACTIVE
                        : c.icon != null ? EditorArt.TILE : EditorArt.SLOT);
            if (c.selected) drawRect(left, top + c.h - 1, left + c.w, top + c.h, EditorArt.ACCENT);
            int size = c.h - 2;
            int imageX = c.text.isEmpty() ? left + (c.w - size) / 2 : left + 1;
            int textX = left + 2;
            if (c.icon != null || !c.stack.isEmpty()) {
                if (c.icon != null) EditorArt.icon(c.icon, imageX, top + 1, size, c.action != null || !c.text.isEmpty());
                else EditorArt.item(c.stack, imageX, top + 1, size, false);
                textX = imageX + size + 3;
            }
            if (!c.text.isEmpty()) {
                String label = font.trimStringToWidth(c.text, Math.max(1, left + c.w - textX - 1));
                font.drawString(label, textX, top + 2, c.action == null ? EditorArt.MUTED : EditorArt.TEXT);
            }
        }
    }

    private static final class Cell {
        final int left, top, w, h;
        java.util.function.Function<Runnable,WorldContext> context;
        final String text, icon, tip;
        final ItemStack stack;
        final boolean selected;
        final Runnable action;

        Cell(int left, int top, int w, int h, String text, String icon, ItemStack stack,
             String tip, boolean selected, Runnable action) {
            this.left = left; this.top = top; this.w = w; this.h = h;
            this.text = text; this.icon = icon; this.stack = stack;
            this.tip = tip; this.selected = selected; this.action = action;
        }

        boolean contains(int x, int y) { return x >= left && x < left + w && y >= top && y < top + h; }
    }
}
