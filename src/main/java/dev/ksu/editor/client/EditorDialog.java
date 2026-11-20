package dev.ksu.editor.client;

import dev.ksu.editor.structure.SchematicIO;
import dev.ksu.editor.structure.StructureAction;
import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.BezierPath.Knot;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.ToolParameter.IntRange;
import dev.ksu.editor.tool.PathTool;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.input.Keyboard;

/** Local modal. Mouse and keyboard stay here until the user accepts or cancels. */
final class EditorDialog extends Gui {
    enum Mode { BOUNDS, POSITION, KNOT, SECTION, OPEN, SAVE }
    private static final int ROW = 13, VISIBLE = 6;
    private final Minecraft mc = Minecraft.getMinecraft();
    private final FontRenderer font = mc.fontRenderer;
    private final EditorModel model;
    private final Runnable close;
    private final SchematicLibrary library;
    private final StructureData export;
    private final int width;
    private final Mode mode;
    private final GuiTextField[] fields;
    private List<String> files = Collections.emptyList();
    private int x, y, focused, first;
    private boolean blocksOnly;
    private String error = "";

    EditorDialog(Mode mode, EditorModel model, BlockPos fallback, StructureData export, Runnable close) {
        this.mode = mode;
        width = coordinates() ? 284 : 218;
        this.model = model;
        this.export = export;
        this.close = close;
        library = new SchematicLibrary(mc.gameDir.toPath(), model.limits);
        fields = new GuiTextField[mode == Mode.BOUNDS ? 6 : coordinates() ? 3 : 1];
        for (int i = 0; i < fields.length; i++) {
            GuiTextField field = new GuiTextField(i, font, 0, 0, coordinates() ? 55 : width - 16, 13);
            field.setMaxStringLength(mode == Mode.KNOT ? 32 : coordinates() ? 9 : 128);
            if (mode == Mode.SECTION) {
                field.setMaxStringLength(10);
                field.setValidator(value -> value.matches("[0-9]*"));
            } else if (mode == Mode.KNOT) field.setValidator(value -> value.matches("[0-9eE+.,-]*"));
            else if (coordinates()) field.setValidator(value -> value.matches("-?[0-9]*"));
            fields[i] = field;
        }
        if (mode == Mode.SECTION) {
            Knot knot = model.draft().knots.get(model.draft().selected);
            Integer[] sizes = {knot.width, knot.height, knot.depth};
            for (int i = 0; i < sizes.length; i++) fields[i].setText(sizes[i] == null ? "" : sizes[i].toString());
        } else if (mode == Mode.KNOT) {
            Vec3d p = model.draft().selectedPoint();
            fields[0].setText(Double.toString(p.x));
            fields[1].setText(Double.toString(p.y));
            fields[2].setText(Double.toString(p.z));
        } else if (coordinates()) {
            Box box = model.selection;
            for (int row = 0; row < fields.length / 3; row++) {
                BlockPos point = mode == Mode.POSITION ? model.placement.origin : box == null ? fallback : row == 0 ? box.min : box.max;
                fields[3 * row].setText(Integer.toString(point.getX()));
                fields[3 * row + 1].setText(Integer.toString(point.getY()));
                fields[3 * row + 2].setText(Integer.toString(point.getZ()));
            }
        } else if (mode == Mode.OPEN) {
            try { files = library.list(); }
            catch (IOException ex) { error = tr("ksu.fs.io"); }
        } else fields[0].setText("selection.schematic");
        focus(0);
    }

    private static String tr(String key) { return EditorDesk.tr(key); }
    private boolean coordinates() { return mode == Mode.SECTION || mode == Mode.POSITION || mode == Mode.BOUNDS || mode == Mode.KNOT; }
    private int height() { return mode == Mode.OPEN ? 184 : mode == Mode.BOUNDS ? 112 : coordinates() ? 94 : 82; }

    void layout(int w, int h) {
        x = (w - width) / 2;
        y = (h - height()) / 2;
        for (int i = 0; i < fields.length; i++) {
            fields[i].x = x + (coordinates() ? 34 + (i % 3) * 85 : 8);
            fields[i].y = y + 36 + i / 3 * 18;
        }
    }

    private void focus(int index) {
        focused = index;
        for (int i = 0; i < fields.length; i++) fields[i].setFocused(i == index);
        fields[index].setCursorPositionEnd();
        fields[index].setSelectionPos(0);
    }

    void tick() { fields[focused].updateCursorCounter(); }

    void key(char typed, int code) {
        if (code == Keyboard.KEY_ESCAPE) { close.run(); return; }
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) { accept(); return; }
        if (code == Keyboard.KEY_TAB) { focus(Math.floorMod(focused + (GuiScreen.isShiftKeyDown() ? -1 : 1), fields.length)); return; }
        GuiTextField field = fields[focused];
        if (coordinates() && mode != Mode.SECTION && (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN)) {
            int step = (code == Keyboard.KEY_UP ? 1 : -1) * (GuiScreen.isShiftKeyDown() ? 16 : 1);
            try {
                if (mode == Mode.KNOT) {
                    double grid = PathTool.snapStep(model.settings());
                    field.setText(Double.toString(decimal(field) + step * (grid == 0 ? 1 : grid)));
                } else field.setText(Integer.toString(Math.addExact(Integer.parseInt(field.getText()), step)));
            }
            catch (ArithmeticException | NumberFormatException ignored) { return; }
            focus(focused);
        } else field.textboxKeyTyped(typed, code);
        error = "";
    }

    private void stepField(int index, int delta) {
        GuiTextField field = fields[index];
        boolean vertical = index % 3 == 1;
        try {
            if (mode == Mode.SECTION) {
                IntRange parameter = dimension(index);
                int value = NumberButtons.adjust(field.getText(), model.settings().get(parameter), delta,
                        parameter.min, model.settings().maximum(parameter));
                field.setText(Integer.toString(value));
            } else if (mode == Mode.KNOT) {
                double value = field.getText().isEmpty() ? 0 : decimal(field);
                if (!Double.isFinite(value)) throw new NumberFormatException();
                double min = vertical ? 0 : -30000000, max = vertical ? 256 : 30000000;
                field.setText(Double.toString(Math.max(min, Math.min(Math.nextDown(max), value + delta))));
            } else {
                int value = NumberButtons.adjust(field.getText(), 0, delta, vertical ? 0 : -30000000,
                        vertical ? 255 : 30000000);
                field.setText(Integer.toString(value));
            }
            error = "";
        } catch (NumberFormatException ex) {
            error = tr(mode == Mode.SECTION ? "ksu.section.invalid" : mode == Mode.KNOT ? "ksu.pen.coordsError" : "ksu.fs.coords");
        }
        focus(index);
    }

    private IntRange dimension(int index) {
        PathTool path = model.tool.path;
        return index == 0 ? path.width : index == 1 ? path.height : path.depth;
    }

    void scroll(int delta) {
        if (mode == Mode.OPEN) first = MathHelper.clamp(first + delta, 0, Math.max(0, files.size() - VISIBLE));
    }

    void click(int mx, int my, int button) {
        if (button != 0) return;
        int dx = mx - x, dy = my - y;
        if (dx < 0 || dx >= width || dy < 0 || dy >= height()) return;
        if (dy < 14 && dx >= width - 15) { close.run(); return; }
        if (dy >= height() - 20 && dy < height() - 4 && dx >= width - 86 && dx < width - 8) { accept(); return; }
        for (int i = 0; i < fields.length; i++) {
            GuiTextField field = fields[i];
            int sign = coordinates() ? NumberButtons.direction(field, mx, my) : 0;
            if (sign != 0) { stepField(i, sign * NumberButtons.step()); return; }
            if (mx >= field.x && mx < field.x + field.width && my >= field.y && my < field.y + field.height) {
                if (focused != i) focus(i);
                else field.mouseClicked(mx, my, button);
                return;
            }
        }
        if (mode == Mode.OPEN && dy >= 52 && dy < 67) {
            blocksOnly = !blocksOnly;
            error = "";
            return;
        }
        if (mode == Mode.OPEN && dy >= 71 && dy < 71 + VISIBLE * ROW) {
            int index = first + (dy - 71) / ROW;
            if (index < files.size()) { fields[0].setText(files.get(index)); error = ""; }
        }
    }

    private BlockPos point(int index) {
        int px = Integer.parseInt(fields[index].getText());
        int py = Integer.parseInt(fields[index + 1].getText());
        int pz = Integer.parseInt(fields[index + 2].getText());
        if (Math.abs((long) px) > 30000000 || py < 0 || py > 255 || Math.abs((long) pz) > 30000000)
            throw new NumberFormatException();
        return new BlockPos(px, py, pz);
    }

    private static double decimal(GuiTextField field) {
        return Double.parseDouble(field.getText().replace(',', '.'));
    }

    private Vec3d knotPosition() {
        double px = decimal(fields[0]), py = decimal(fields[1]), pz = decimal(fields[2]);
        Vec3d point = new Vec3d(px, py, pz);
        if (!PathTool.inWorld(point)) throw new NumberFormatException();
        return point;
    }

    private Integer size(int i, IntRange parameter) {
        String text = fields[i].getText();
        if (text.isEmpty()) return null;
        int value = Integer.parseInt(text);
        if (!model.settings().accepts(parameter, value)) throw new NumberFormatException();
        return value;
    }

    private void accept() {
        if (model.pending) return;
        try {
            switch (mode) {
                case BOUNDS: model.bounds(point(0), point(3)); break;
                case SECTION:
                    PathTool shape = model.tool.path;
                    model.draft().sectionSelected(size(0, shape.width), size(1, shape.height), size(2, shape.depth));
                    break;
                case KNOT: model.draft().positionSelected(knotPosition()); break;
                case POSITION: model.placement.origin = point(0); break;
                case OPEN: model.structure(StructureAction.IMPORT, library.load(fields[0].getText(), blocksOnly)); break;
                case SAVE: model.note("ksu.files.saved", library.save(fields[0].getText(), export)); break;
            }
            close.run();
        } catch (NumberFormatException ex) { error = tr(mode == Mode.SECTION ? "ksu.section.invalid" : mode == Mode.KNOT ? "ksu.pen.coordsError" : "ksu.fs.coords"); }
        catch (SchematicIO.Problem ex) { error = tr("ksu.fs." + ex.key); }
        catch (IOException ex) { error = tr("ksu.fs.io"); }
    }

    String draw(int mx, int my, int w, int h) {
        drawRect(0, 0, w, h, 0x62000000);
        drawRect(x - 1, y - 1, x + width + 1, y + height() + 1, EditorArt.RULE);
        drawRect(x, y, x + width, y + height(), 0xff191c22);
        drawRect(x, y, x + width, y + 14, EditorArt.TAB);
        font.drawString(tr("ksu.dialog." + mode.name().toLowerCase(Locale.ROOT)), x + 6, y + 3, EditorArt.TEXT);
        EditorArt.icon("actions/exit", x + width - 14, y + 1, 12, true);
        if (coordinates()) {
            for (int i = 0; i < 3; i++) font.drawString(mode == Mode.SECTION ? tr("ksu.section." + i) : "XYZ".substring(i, i + 1), fields[i].x, y + 22, EditorArt.MUTED);
            if (mode == Mode.BOUNDS) {
                font.drawString("A", x + 7, y + 38, EditorArt.TEXT);
                font.drawString("B", x + 7, y + 56, EditorArt.TEXT);
            }
        } else font.drawString("schematics/", x + 8, y + 22, EditorArt.MUTED);
        for (GuiTextField field : fields) {
            field.drawTextBox();
            if (coordinates()) NumberButtons.draw(field, font, mx, my);
        }
        if (mode == Mode.SECTION) {
            for (int i = 0; i < fields.length; i++) {
                GuiTextField field = fields[i];
                if (field.getText().isEmpty() && !field.isFocused())
                    font.drawString(model.settings().format(dimension(i)), field.x + 4, field.y + 3, EditorArt.MUTED);
            }
            if (error.isEmpty()) font.drawString(tr("ksu.section.inherit"), x + 7, y + 57, EditorArt.MUTED);
        }
        if (mode == Mode.OPEN) {
            drawRect(x + 8, y + 52, x + width - 8, y + 67, blocksOnly ? EditorArt.ACTIVE : EditorArt.SLOT);
            EditorArt.icon(blocksOnly ? "actions/confirm" : "actions/closed", x + 10, y + 53, 12, true);
            font.drawString(tr("ksu.files.blocksOnly"), x + 26, y + 55, EditorArt.TEXT);
            if (files.isEmpty()) font.drawString(tr("ksu.files.empty"), x + 8, y + 74, EditorArt.MUTED);
            for (int i = 0; i < VISIBLE && first + i < files.size(); i++) {
                String name = files.get(first + i);
                int top = y + 71 + i * ROW;
                drawRect(x + 8, top, x + width - 8, top + ROW - 1,
                        name.equals(fields[0].getText()) ? EditorArt.ACTIVE : EditorArt.SLOT);
                font.drawString(font.trimStringToWidth(name, width - 23), x + 11, top + 2, EditorArt.TEXT);
            }
        }
        int bottom = y + height();
        font.drawString(font.trimStringToWidth(error, width - 12), x + 7, bottom - 32, 0xffff9292);
        drawRect(x + width - 86, bottom - 20, x + width - 8, bottom - 4, EditorArt.TAB);
        EditorArt.icon("actions/confirm", x + width - 84, bottom - 18, 12, true);
        font.drawString(tr("ksu.dialog.ok"), x + width - 68, bottom - 16, EditorArt.TEXT);
        if (mode == Mode.OPEN && my >= y + 52 && my < y + 67 && mx >= x + 8 && mx < x + width - 8)
            return tr("ksu.files.blocksOnlyTip");
        return error;
    }
}
