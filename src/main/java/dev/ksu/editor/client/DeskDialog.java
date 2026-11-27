package dev.ksu.editor.client;

import net.minecraft.client.gui.Gui;

/** Input belongs exclusively to the active modal. */
abstract class DeskDialog extends Gui {
    abstract void layout(int width, int height);
    abstract void tick();
    abstract void key(char typed, int code);
    abstract void click(int x, int y, int button);
    abstract String draw(int x, int y, int width, int height);
    void scroll(int delta) {}
}
