package dev.ksu.editor.client;

import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;

final class NumberButtons {
    private static final int WIDTH = 12, GAP = 2;

    static int step() { return GuiScreen.isCtrlKeyDown() ? 10 : 1; }

    static int adjust(String text, int fallback, int delta, int min, int max) {
        int value = text.isEmpty() ? fallback : Integer.parseInt(text);
        return (int) Math.max(min, Math.min(max, (long) value + delta));
    }

    private static int left(GuiTextField field, int direction) {
        return direction < 0 ? field.x - GAP - WIDTH : field.x + field.width + GAP;
    }

    static int direction(GuiTextField field, int x, int y) {
        if (y < field.y || y >= field.y + field.height) return 0;
        for (int sign = -1; sign <= 1; sign += 2) {
            int left = left(field, sign);
            if (x >= left && x < left + WIDTH) return sign;
        }
        return 0;
    }

    static void draw(GuiTextField field, FontRenderer font, int mx, int my) {
        int hover = direction(field, mx, my);
        for (int sign = -1; sign <= 1; sign += 2) {
            int x = left(field, sign);
            Gui.drawRect(x, field.y, x + WIDTH, field.y + field.height, hover == sign ? EditorArt.ACTIVE : EditorArt.SLOT);
            String label = sign < 0 ? "-" : "+";
            font.drawString(label, x + (WIDTH - font.getStringWidth(label)) / 2,
                    field.y + (field.height - font.FONT_HEIGHT) / 2, EditorArt.TEXT);
        }
    }

    private NumberButtons() {}
}
