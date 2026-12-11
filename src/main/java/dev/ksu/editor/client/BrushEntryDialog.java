package dev.ksu.editor.client;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.brush.BrushAssets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;
import static dev.ksu.editor.client.EditorDesk.tr;

/** Commits all settings of the selected material or stamp together. */
final class BrushEntryDialog extends DeskDialog {
    private final FontRenderer font = Minecraft.getMinecraft().fontRenderer;
    private final BrushWorkspace library;
    private final BrushAssets openedAssets;
    private final int entry;
    private final BrushAssets.Stamp stamp;
    private final Runnable close;
    private final GuiTextField[] fields;
    private final int[] maxima;
    private final String[] labels;
    private final String title;
    private boolean rotate, surface;
    private int focus;
    private String error = "";

    BrushEntryDialog(EditorModel m, Runnable close) {
        this.close = close;
        library = m.brush;
        openedAssets = library.assets;
        entry = library.editingStamp ? library.stampIndex : library.materialIndex;
        stamp = library.editingStamp ? library.assets.stamps.get(library.stampIndex) : null;
        int[] values;
        if (stamp == null) {
            BrushAssets.Material material = library.assets.materials.get(library.materialIndex);
            title = EditorModel.stateName(material.state);
            labels = new String[]{"weight"};
            values = new int[]{material.weight};
            maxima = new int[]{100};
        } else {
            title = library.stampNames.get(library.stampIndex);
            rotate = stamp.turn;
            surface = stamp.surface;
            labels = new String[]{"intensity","spreadXZ","spreadY","height"};
            values = new int[]{stamp.intensity,stamp.spreadXZ,stamp.spreadY,stamp.height};
            maxima = new int[]{100,m.limits.bound(Limits.STAMP_XZ,Integer.MAX_VALUE),m.limits.bound(Limits.STAMP_Y,Integer.MAX_VALUE),255};
        }
        fields = new GuiTextField[values.length];
        for (int i=0; i<values.length; i++) {
            fields[i] = new GuiTextField(i,font,0,0,58,13);
            fields[i].setValidator(s -> s.matches("[0-9]*"));
            fields[i].setMaxStringLength(10);
            fields[i].setText(Integer.toString(values[i]));
        }
        focus(0);
    }

    private void focus(int i) {
        input = true;
        focus = i;
        for (int j=0; j<fields.length; j++) fields[j].setFocused(i == j);
        fields[i].setCursorPositionEnd();
        fields[i].setSelectionPos(0);
    }

    boolean current() {
        return openedAssets == library.assets && (stamp == null ? library.materialIndex : library.stampIndex) == entry;
    }

    int panelWidth() { return 177; }
    int panelHeight() { return 56 + fields.length*18 + (stamp == null ? 0 : 32); }

    void focusInput(boolean active) {
        super.focusInput(active);
        fields[focus].setFocused(active);
    }

    void positionFields() {
        for (int i=0; i<fields.length; i++) { fields[i].x = left+99; fields[i].y = top+20+i*18; }
    }

    void tick() { fields[focus].updateCursorCounter(); }

    private void step(int i, int sign) {
        try {
            fields[i].setText(Integer.toString(NumberButtons.adjust(fields[i].getText(),0,sign*NumberButtons.step(),0,maxima[i])));
            error = "";
        } catch (NumberFormatException invalid) { error = tr("ksu.brush.invalid"); }
        focus(i);
    }

    void key(char typed, int code) {
        if (code == Keyboard.KEY_ESCAPE) close.run();
        else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) accept();
        else if (code == Keyboard.KEY_TAB) focus(Math.floorMod(focus + (GuiScreen.isShiftKeyDown() ? -1 : 1),fields.length));
        else if (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) step(focus,code == Keyboard.KEY_UP ? 1 : -1);
        else fields[focus].textboxKeyTyped(typed,code);
    }

    private void accept() {
        int[] values = new int[fields.length];
        for (int i=0; i<values.length; i++) {
            try {
                values[i] = Integer.parseInt(fields[i].getText());
                if (values[i] < 0 || values[i] > maxima[i]) throw new NumberFormatException();
            } catch (NumberFormatException invalid) {
                error = tr("ksu.brush.invalid")+" 0–"+maxima[i];
                focus(i);
                return;
            }
        }
        if (stamp == null) library.weight(values[0]);
        else library.configure(stamp.configured(values[0],rotate,values[1],values[2],surface,values[3]));
        close.run();
    }

    void click(int x, int y, int button) {
        if (button != 0 || x < left || x >= left+177) return;
        if (y >= top && y < top+14 && x >= left+162) { close.run(); return; }
        if (y >= top+panelHeight()-19 && y < top+panelHeight()-3 && x >= left+101) { accept(); return; }
        for (int i=0; i<fields.length; i++) {
            GuiTextField f = fields[i];
            int sign = NumberButtons.direction(f,x,y);
            if (sign != 0) { step(i,sign); return; }
            if (x >= f.x && x < f.x+f.width && y >= f.y && y < f.y+f.height) {
                if (!input || focus != i) focus(i); else f.mouseClicked(x,y,button);
                return;
            }
        }
        int toggle = y-top-20-fields.length*18;
        if (stamp != null && toggle >= 0 && toggle < 32) {
            if (toggle < 16) rotate = !rotate;
            else surface = !surface;
        }
    }

    String draw(int x, int y, int width, int height) {
        drawRect(left,top,left+177,top+panelHeight(),EditorArt.PANEL);
        drawRect(left,top,left+177,top+14,EditorArt.TAB);
        font.drawString(font.trimStringToWidth(title,154),left+6,top+3,EditorArt.TEXT);
        EditorArt.icon("actions/exit",left+163,top+1,12,true);
        for (int i=0; i<fields.length; i++) {
            font.drawString(font.trimStringToWidth(tr("ksu.brush.entry."+labels[i]),74),left+7,fields[i].y+3,EditorArt.TEXT);
            fields[i].drawTextBox();
            NumberButtons.draw(fields[i],font,x,y);
        }
        if (stamp != null) {
            int row = top+20+fields.length*18;
            toggle(row,"ksu.brush.entry.rotate",rotate);
            toggle(row+16,"ksu.brush.entry.surface",surface);
        }
        int bottom = top+panelHeight();
        font.drawString(error,left+6,bottom-31,0xffff9292);
        drawRect(left+101,bottom-19,left+173,bottom-3,EditorArt.TAB);
        font.drawString(tr("ksu.dialog.ok"),left+106,bottom-15,EditorArt.TEXT);
        for (int i=0; i<fields.length; i++)
            if (contains(x,y) && y >= fields[i].y && y < fields[i].y+fields[i].height && x < left+84)
                return tr("ksu.brush.entry."+labels[i]);
        return "";
    }

    private void toggle(int row, String key, boolean on) {
        drawRect(left+5,row,left+172,row+14,on ? EditorArt.ACTIVE : EditorArt.SLOT);
        EditorArt.icon(on ? "actions/confirm" : "actions/closed",left+7,row+1,12,true);
        font.drawString(tr(key),left+24,row+3,EditorArt.TEXT);
    }
}
