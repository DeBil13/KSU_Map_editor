package dev.ksu.editor.client;

import dev.ksu.editor.structure.SchematicIO;
import dev.ksu.editor.structure.SchematicImport;
import java.util.Map;
import dev.ksu.editor.structure.StructureAction;
import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.PathTool;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.world.biome.Biome;
import net.minecraft.util.ResourceLocation;
import net.minecraft.item.ItemStack;
import java.util.ArrayList;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.input.Keyboard;
import dev.ksu.editor.tool.brush.BrushAssets;

/** File pickers and coordinate drafts share a movable window and explicit confirmation. */
final class EditorDialog extends DeskDialog {
    enum Mode { CENTER, BOUNDS, POSITION, KNOT, OPEN, SAVE, BRUSH_MODE, BRUSH_SHAPE, BRUSH_TREE, BRUSH_FILE, BRUSH_MATERIAL, BRUSH_ENTRY, BRUSH_ITEM, BRUSH_BIOME, PALETTE_OPEN, PALETTE_SAVE }
    private static final int ROW = 13, VISIBLE = 6;
    private final Minecraft mc = Minecraft.getMinecraft();
    private final FontRenderer font = mc.fontRenderer;
    private final EditorModel model;
    private final Runnable close;
    private final SchematicLibrary library;
    private final StructureData export;
    private final int width;
    private final Mode mode;
    private final Box region;
    private final BlockPos placementOrigin;
    private final long draftRevision;
    private final GuiTextField[] fields;
    private List<String> files = Collections.emptyList();
    private int focused, first;
    private boolean blocksOnly;
    private String error = "";
    private SchematicImport review;
    private List<String> missingRows;
    private int firstMissing;

    EditorDialog(Mode mode, EditorModel model, BlockPos fallback, StructureData export, Runnable close) {
        this.mode = mode;
        width = coordinates() ? 146 : 200;
        this.model = model;
        region = model.selection;
        placementOrigin = model.placement == null ? null : model.placement.origin;
        draftRevision = model.pathActive() ? model.draft().revision : -1;
        this.export = export;
        this.close = close;
        library = new SchematicLibrary(mc.gameDir.toPath(), model.limits);
        fields = new GuiTextField[mode == Mode.BOUNDS ? 6 : coordinates() ? 3 : 1];
        for (int i = 0; i < fields.length; i++) {
            GuiTextField field = new GuiTextField(i, font, 0, 0, coordinates() ? 55 : width - 16, 13);
            field.setMaxStringLength(mode == Mode.KNOT ? 32 : coordinates() ? 9 : 128);
            if (mode == Mode.KNOT) field.setValidator(value -> value.matches("[0-9eE+.,-]*"));
            else if (coordinates()) field.setValidator(value -> value.matches("-?[0-9]*"));
            fields[i] = field;
        }
        if (mode == Mode.KNOT) {
            Vec3d p = model.draft().selectedPoint();
            fields[0].setText(Double.toString(p.x));
            fields[1].setText(Double.toString(p.y));
            fields[2].setText(Double.toString(p.z));
        } else if (coordinates()) {
            Box box = model.selection;
            for (int row = 0; row < fields.length / 3; row++) {
                BlockPos point = mode == Mode.POSITION ? model.placement.center() : mode == Mode.CENTER ? box.centerCell() : box == null ? fallback : model.corner(box,row != 0);
                fields[3 * row].setText(Integer.toString(point.getX()));
                fields[3 * row + 1].setText(Integer.toString(point.getY()));
                fields[3 * row + 2].setText(Integer.toString(point.getZ()));
            }
        } else if (fileList()) {
            try { files = library.list(); }
            catch (IOException ex) { error = tr("ksu.fs.io"); }
        } else if (palette()) {
            files = model.preferences.brushPaletteNames();
        } else if (mode == Mode.BRUSH_BIOME) {
            files = new ArrayList<>();
            for (Biome biome : Biome.REGISTRY) {
                if (dev.ksu.editor.tool.BiomeColumns.supports(Biome.getIdForBiome(biome))) files.add(Biome.REGISTRY.getNameForObject(biome).toString());
            }
            Collections.sort(files);
            Biome current = Biome.getBiome(model.brush.biome);
            if (current != null) fields[0].setText(Biome.REGISTRY.getNameForObject(current).toString());
        } else fields[0].setText("selection.schematic");
        focus(0);
        if (words()) focusInput(false);
    }

    private static String tr(String key) { return EditorDesk.tr(key); }
    private boolean coordinates() { return mode == Mode.CENTER || mode == Mode.POSITION || mode == Mode.BOUNDS || mode == Mode.KNOT; }
    boolean current() {
        if (mode == Mode.KNOT) return model.pathActive() && model.draft().revision == draftRevision;
        if (mode == Mode.POSITION) return model.placement != null && model.placement.origin.equals(placementOrigin);
        if (mode == Mode.CENTER || mode == Mode.BOUNDS) return model.selection == region;
        return true;
    }
    private boolean fileList() { return mode == Mode.OPEN || mode == Mode.BRUSH_FILE; }
    private boolean palette() { return mode == Mode.PALETTE_OPEN || mode == Mode.PALETTE_SAVE; }
    private boolean browsing() { return fileList() || mode == Mode.BRUSH_BIOME || palette(); }
    int panelWidth() { return width; }
    int panelHeight() { return browsing() ? 184 : coordinates() ? 55 + fields.length*18 : 82; }
    boolean takesKey(char ch,int code) {
        if (review != null && (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER)) return true;
        return super.takesKey(ch,code) || input && mode == Mode.KNOT && (ch == 'e' || ch == 'E');
    }
    boolean words() { return !coordinates(); }
    void focusInput(boolean active) {
        super.focusInput(active);
        fields[focused].setFocused(active);
    }

    void positionFields() {
        for (int i = 0; i < fields.length; i++) {
            fields[i].x = left + (coordinates() ? 49 : 8);
            fields[i].y = top + (coordinates() ? 18+i*18 : 36);
        }
    }

    private void focus(int index) {
        input = true;
        focused = index;
        for (int i = 0; i < fields.length; i++) fields[i].setFocused(i == index);
        fields[index].setCursorPositionEnd();
        fields[index].setSelectionPos(0);
    }

    void tick() { fields[focused].updateCursorCounter(); }

    void key(char typed, int code) {
        if (code == Keyboard.KEY_ESCAPE) { close.run(); return; }
        if (review != null) return;
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) { accept(); return; }
        if (code == Keyboard.KEY_TAB) { focus(Math.floorMod(focused + (GuiScreen.isShiftKeyDown() ? -1 : 1), fields.length)); return; }
        GuiTextField field = fields[focused];
        if (coordinates() && (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN)) {
            int step = (code == Keyboard.KEY_UP ? 1 : -1) * (GuiScreen.isShiftKeyDown() ? 16 : NumberButtons.step());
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
            if (mode == Mode.KNOT) {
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
            error = tr(mode == Mode.KNOT ? "ksu.pen.coordsError" : "ksu.fs.coords");
        }
        focus(index);
    }

    void scroll(int delta) {
        if (review != null) {
            firstMissing = MathHelper.clamp(firstMissing + delta,0,Math.max(0,missingRows.size()-VISIBLE));
            return;
        }
        if (browsing()) first = MathHelper.clamp(first + delta, 0, Math.max(0, files.size() - VISIBLE));
    }

    void click(int mx, int my, int button) {
        if (button != 0) return;
        int dx = mx - left, dy = my - top;
        if (dx < 0 || dx >= width || dy < 0 || dy >= panelHeight()) return;
        if (dy < 14 && dx >= width - 15) { close.run(); return; }
        if (review != null) {
            if (dy >= panelHeight()-22 && dy < panelHeight()-5) {
                if (dx >= 7 && dx < width/2-2) close.run();
                else if (dx >= width/2+2 && dx < width-7 && !model.pending) {
                    useImport(review.data);
                    close.run();
                }
            }
            return;
        }
        if (dy >= panelHeight() - 20 && dy < panelHeight() - 4 && dx >= width - 86 && dx < width - 8) { accept(); return; }
        for (int i = 0; i < fields.length; i++) {
            GuiTextField field = fields[i];
            int sign = coordinates() ? NumberButtons.direction(field, mx, my) : 0;
            if (sign != 0) { stepField(i, sign * NumberButtons.step()); return; }
            if (mx >= field.x && mx < field.x + field.width && my >= field.y && my < field.y + field.height) {
                if (!input || focused != i) focus(i);
                else field.mouseClicked(mx, my, button);
                return;
            }
        }
        if (fileList() && dy >= 52 && dy < 67) {
            blocksOnly = !blocksOnly;
            error = "";
            return;
        }
        if (browsing() && dy >= 71 && dy < 71 + VISIBLE * ROW) {
            int index = first + (dy - 71) / ROW;
            if (index < files.size()) { fields[0].setText(files.get(index)); focus(0); error = ""; }
        }
    }

    BlockPos[] previewBounds() {
        if (mode != Mode.BOUNDS) return null;
        try { return new BlockPos[]{point(0),point(3)}; }
        catch (NumberFormatException incomplete) { return null; }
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

    private void accept() {
        if (model.pending) return;
        try {
            switch (mode) {
                case BOUNDS: model.bounds(point(0), point(3)); break;
                case KNOT: model.draft().positionSelected(knotPosition()); break;
                case POSITION: model.placement.centerAt(point(0)); break;
                case CENTER: model.centerSelection(point(0)); break;
                case OPEN:
                case BRUSH_FILE:
                    SchematicImport loaded = library.load(fields[0].getText(),blocksOnly);
                    if (!loaded.missing.isEmpty()) {
                        review = loaded;
                        missingRows = new ArrayList<>();
                        for (Map.Entry<String,Long> entry : loaded.missing.entrySet())
                            missingRows.add(entry.getKey()+" × "+entry.getValue());
                        focusInput(false);
                        return;
                    }
                    useImport(loaded.data);
                    break;
                case PALETTE_OPEN:
                    if (!files.contains(fields[0].getText())) { error = tr("ksu.brush.choosePalette"); return; }
                    List<BrushAssets.Material> materials =
                            model.preferences.brushPalette(fields[0].getText(),model.limits);
                    if (materials.isEmpty()) { error = tr("ksu.brush.noAllowedMaterials"); return; }
                    model.brush.usePalette(materials);
                    break;
                case PALETTE_SAVE:
                    if (!model.preferences.saveBrushPalette(fields[0].getText().trim(),model.brush.assets.materials)) {
                        error = tr("ksu.brush.paletteNameError"); return;
                    }
                    break;
                case BRUSH_BIOME:
                    if (!files.contains(fields[0].getText())) { error = tr("ksu.brush.invalidBiome"); return; }
                    model.brush.biome = Biome.getIdForBiome(Biome.REGISTRY.getObject(new ResourceLocation(fields[0].getText())));
                    break;
                case SAVE: model.note("ksu.files.saved", library.save(fields[0].getText(), export)); break;
            }
            close.run();
        } catch (NumberFormatException ex) { error = tr(mode == Mode.KNOT ? "ksu.pen.coordsError" : "ksu.fs.coords"); }
        catch (SchematicIO.Problem ex) { error = tr("ksu.fs." + ex.key); }
        catch (IOException ex) { error = tr("ksu.fs.io"); }
    }

    private void useImport(StructureData data) {
        if (mode == Mode.OPEN) model.structure(StructureAction.IMPORT,data);
        else model.brush.stamp(fields[0].getText(),data,ItemStack.EMPTY);
    }

    private String drawReview(int mx,int my) {
        int x = left, y = top;
        font.drawSplitString(tr("ksu.files.missingTip"),x+8,y+19,width-16,EditorArt.TEXT);
        String hover = "";
        for (int i=0; i<VISIBLE && firstMissing+i<missingRows.size(); i++) {
            int row = y+65+i*ROW;
            String name = missingRows.get(firstMissing+i);
            font.drawString(font.trimStringToWidth(name,width-18),x+8,row,EditorArt.MUTED);
            if (my >= row && my < row+ROW && mx >= x && mx < x+width) hover = name;
        }
        font.drawString((firstMissing+1)+"–"+Math.min(firstMissing+VISIBLE,missingRows.size())+" / "+missingRows.size(),
                x+8,y+145,EditorArt.MUTED);
        int bottom = y+panelHeight();
        drawRect(x+7,bottom-22,x+width/2-2,bottom-5,EditorArt.SLOT);
        drawRect(x+width/2+2,bottom-22,x+width-7,bottom-5,EditorArt.TAB);
        font.drawString(tr("ksu.files.cancel"),x+13,bottom-18,EditorArt.TEXT);
        font.drawString(tr("ksu.files.skip"),x+width/2+7,bottom-18,EditorArt.TEXT);
        return hover;
    }

    String draw(int mx, int my, int w, int h) {
        int x = left, y = top;
        drawRect(x - 1, y - 1, x + width + 1, y + panelHeight() + 1, EditorArt.RULE);
        drawRect(x, y, x + width, y + panelHeight(), 0xff191c22);
        drawRect(x, y, x + width, y + 14, EditorArt.TAB);
        font.drawString(tr("ksu.dialog." + mode.name().toLowerCase(Locale.ROOT)), x + 6, y + 3, EditorArt.TEXT);
        EditorArt.icon("actions/exit", x + width - 14, y + 1, 12, true);
        if (review != null) return drawReview(mx,my);
        if (coordinates()) {
            for (int i=0; i<fields.length; i++) {
                String axis = "XYZ".substring(i%3,i%3+1);
                String label = mode == Mode.BOUNDS ? (i < 3 ? "A " : "B ") + axis : axis;
                font.drawString(label,x+6,fields[i].y+3,mode == Mode.BOUNDS ? (i < 3 ? 0xff716a : 0x68a8ff) : EditorArt.TEXT);
            }
        } else font.drawString(palette() ? tr("ksu.brush.paletteName") : mode == Mode.BRUSH_BIOME ? tr("ksu.brush.biomeId") : "schematics/", x + 8, y + 22, EditorArt.MUTED);
        for (GuiTextField field : fields) {
            field.drawTextBox();
            if (coordinates()) NumberButtons.draw(field, font, mx, my);
        }
        if (fileList()) {
            drawRect(x + 8, y + 52, x + width - 8, y + 67, blocksOnly ? EditorArt.ACTIVE : EditorArt.SLOT);
            EditorArt.icon(blocksOnly ? "actions/confirm" : "actions/closed", x + 10, y + 53, 12, true);
            font.drawString(tr("ksu.files.blocksOnly"), x + 26, y + 55, EditorArt.TEXT);
        }
        if (browsing()) {
            if (files.isEmpty()) font.drawString(tr(palette() ? "ksu.brush.noPalettes" : "ksu.files.empty"), x + 8, y + 74, EditorArt.MUTED);
            for (int i = 0; i < VISIBLE && first + i < files.size(); i++) {
                String name = files.get(first + i);
                int top = y + 71 + i * ROW;
                drawRect(x + 8, top, x + width - 8, top + ROW - 1,
                        name.equals(fields[0].getText()) ? EditorArt.ACTIVE : EditorArt.SLOT);
                font.drawString(font.trimStringToWidth(name, width - 23), x + 11, top + 2, EditorArt.TEXT);
            }
        }
        int bottom = y + panelHeight();
        font.drawString(font.trimStringToWidth(error, width - 12), x + 7, bottom - 32, 0xffff9292);
        drawRect(x + width - 86, bottom - 20, x + width - 8, bottom - 4, EditorArt.TAB);
        EditorArt.icon("actions/confirm", x + width - 84, bottom - 18, 12, true);
        font.drawString(tr("ksu.dialog.ok"), x + width - 68, bottom - 16, EditorArt.TEXT);
        if (fileList() && my >= y + 52 && my < y + 67 && mx >= x + 8 && mx < x + width - 8)
            return tr("ksu.files.blocksOnlyTip");
        return error;
    }
}
