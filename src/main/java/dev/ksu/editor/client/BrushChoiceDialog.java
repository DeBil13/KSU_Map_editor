package dev.ksu.editor.client;

import dev.ksu.editor.tool.ToolParameter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import org.lwjgl.input.Keyboard;
import static dev.ksu.editor.client.EditorDesk.tr;

/** Pick a brush operation or shape directly, with the same choices as the server declaration. */
final class BrushChoiceDialog extends DeskDialog {
    private static final int CELL = 95, ROW = 16;
    private final FontRenderer font = Minecraft.getMinecraft().fontRenderer;
    private final EditorModel model;
    private final ToolParameter.Choice parameter;
    private final Runnable close;
    private int selected;

    BrushChoiceDialog(EditorModel model, ToolParameter.Choice parameter, Runnable close) {
        this.model = model;
        this.parameter = parameter;
        this.close = close;
        input = true;
        selected = parameter.choices.indexOf(model.settings().get(parameter));
    }
    private int rows() { return (parameter.choices.size()+1)/2; }
    int panelWidth() { return 2*CELL; }
    int panelHeight() { return 18+rows()*ROW; }
    void tick() {}
    boolean takesKey(char ch,int code) {
        return code == Keyboard.KEY_ESCAPE || input && (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER
                || code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN || code == Keyboard.KEY_LEFT || code == Keyboard.KEY_RIGHT);
    }

    private void choose() { model.setParameter(parameter,parameter.choices.get(selected)); close.run(); }
    void key(char typed, int code) {
        if (code == Keyboard.KEY_ESCAPE) { close.run(); return; }
        if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) { choose(); return; }
        int delta = code == Keyboard.KEY_UP ? -2 : code == Keyboard.KEY_DOWN ? 2 : code == Keyboard.KEY_LEFT ? -1
                : code == Keyboard.KEY_RIGHT || code == Keyboard.KEY_TAB ? 1 : 0;
        selected = Math.floorMod(selected+delta,parameter.choices.size());
    }
    private int entry(int x,int y) {
        if (x < left || x >= left+2*CELL || y < top+16 || y >= top+16+rows()*ROW) return -1;
        int i = (y-top-16)/ROW*2 + (x-left)/CELL;
        return i < parameter.choices.size() ? i : -1;
    }
    void click(int x,int y,int button) {
        if (button != 0) return;
        if (x >= left+2*CELL-14 && x < left+2*CELL && y >= top && y < top+14) { close.run(); return; }
        int i = entry(x,y);
        if (i >= 0) { selected = i; choose(); }
    }
    String draw(int x,int y,int width,int height) {
        drawRect(left,top,left+2*CELL,top+18+rows()*ROW,EditorArt.PANEL);
        drawRect(left,top,left+2*CELL,top+14,EditorArt.TAB);
        font.drawString(tr(parameter.key()),left+5,top+3,EditorArt.TEXT);
        EditorArt.icon("actions/exit",left+2*CELL-14,top+1,12,true);
        for (int i=0; i<parameter.choices.size(); i++) {
            int xx = left+i%2*CELL, yy = top+16+i/2*ROW;
            String name = tr(parameter.key()+"."+parameter.choices.get(i));
            drawRect(xx+1,yy,xx+CELL-1,yy+ROW-1,i == selected || i == entry(x,y) ? EditorArt.ACTIVE : EditorArt.SLOT);
            font.drawString(font.trimStringToWidth(name,CELL-7),xx+4,yy+3,EditorArt.TEXT);
        }
        return "";
    }
}
