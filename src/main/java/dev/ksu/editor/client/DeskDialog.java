package dev.ksu.editor.client;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

/** A modeless editor window. Only its rectangle and the active input receive events. */
abstract class DeskDialog extends Gui {
    int left, top;
    private int dragX, dragY;
    private boolean dragging;
    boolean input;

    abstract int panelWidth();
    abstract int panelHeight();
    void positionFields() {}
    void tick() {}
    abstract void key(char typed, int code);
    abstract void click(int x, int y, int button);
    abstract String draw(int x, int y, int width, int height);
    void scroll(int delta) {}
    boolean current() { return true; }
    boolean words() { return false; }
    void focusInput(boolean active) { input = active; }

    void near(int x, int y, int width, int height) {
        left = x + 8 + panelWidth() <= width ? x + 8 : x - panelWidth() - 8;
        int bottom = height-FloatingPanel.FOOTER;
        top = y+6+panelHeight() <= bottom ? y+6 : y-panelHeight()-6;
        layout(width,height);
    }

    final void layout(int width,int height) {
        left = Math.max(0,Math.min(left,width-panelWidth()));
        top = Math.max(0,Math.min(top,height-FloatingPanel.FOOTER-panelHeight()));
        positionFields();
    }

    boolean contains(int x,int y) {
        return x >= left && x < left+panelWidth() && y >= top && y < top+panelHeight();
    }

    void press(int x,int y,int button) {
        if (button == 0 && y < top+14 && x < left+panelWidth()-15) {
            dragging = true;
            dragX = x-left;
            dragY = y-top;
        } else click(x,y,button);
    }

    void drag(int x,int y,int width,int height) {
        if (!dragging) return;
        left = x-dragX;
        top = y-dragY;
        layout(width,height);
    }

    void release() { dragging = false; }

    boolean takesKey(char ch,int code) {
        if (code == Keyboard.KEY_ESCAPE || !words() && (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER)) return true;
        if (!input) return false;
        if (words()) return true;
        return Character.isDigit(ch) || "+-.,".indexOf(ch) >= 0 || code == Keyboard.KEY_TAB
                || code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER
                || code == Keyboard.KEY_BACK || code == Keyboard.KEY_DELETE
                || code == Keyboard.KEY_LEFT || code == Keyboard.KEY_RIGHT || code == Keyboard.KEY_UP
                || code == Keyboard.KEY_DOWN || code == Keyboard.KEY_HOME || code == Keyboard.KEY_END
                || GuiScreen.isCtrlKeyDown() && (code == Keyboard.KEY_A || code == Keyboard.KEY_C
                        || code == Keyboard.KEY_X || code == Keyboard.KEY_V);
    }
}
