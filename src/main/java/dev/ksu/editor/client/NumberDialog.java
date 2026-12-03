package dev.ksu.editor.client;

import dev.ksu.editor.tool.ToolParameter.IntRange;
import dev.ksu.editor.tool.ToolSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

final class NumberDialog extends DeskDialog {
    private final EditorModel model;
    private final ToolSettings settings;
    private final IntRange parameter;
    private final Runnable close;
    private final FontRenderer font = Minecraft.getMinecraft().fontRenderer;
    private final GuiTextField field = new GuiTextField(0,font,0,0,80,14);
    private final int fallback;

    NumberDialog(EditorModel model, IntRange parameter, Integer suggestion, Runnable close) {
        this.model = model;
        this.settings = model.settings();
        this.parameter = parameter;
        this.close = close;
        Integer value = settings.get(parameter);
        if (value == null && suggestion != null) value = Math.min(suggestion,settings.maximum(parameter));
        fallback = value == null ? parameter.min : value;
        field.setValidator(s -> s.matches(parameter.min < 0 ? "-?[0-9]*" : "[0-9]*"));
        field.setText(value == null ? "" : value.toString());
        field.setSelectionPos(0);
        focusInput(true);
    }

    int panelWidth() { return 150; }
    int panelHeight() { return 55; }
    void positionFields() { field.x = left+34; field.y = top+18; }
    void tick() { field.updateCursorCounter(); }
    boolean current() { return settings == model.settings() && parameter.visible(settings); }
    void focusInput(boolean active) { super.focusInput(active); field.setFocused(active); }

    private boolean valid() {
        try { return settings.accepts(parameter,field.getText().isEmpty() ? null : Integer.valueOf(field.getText())); }
        catch (NumberFormatException ex) { return false; }
    }

    private void accept() {
        if (model.pending || !current() || !valid()) return;
        model.setParameter(parameter,field.getText().isEmpty() ? null : Integer.valueOf(field.getText()));
        model.pick = EditorModel.Pick.NONE;
        close.run();
    }

    private void step(int sign) {
        try { field.setText(Integer.toString(NumberButtons.adjust(field.getText(),fallback,sign*NumberButtons.step(),
                parameter.min,settings.maximum(parameter)))); }
        catch (NumberFormatException invalid) { field.setSelectionPos(0); }
    }

    void key(char ch,int code) {
        if (code == Keyboard.KEY_ESCAPE) close.run();
        else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) accept();
        else if (code == Keyboard.KEY_UP || code == Keyboard.KEY_DOWN) step(code == Keyboard.KEY_UP ? 1 : -1);
        else field.textboxKeyTyped(ch,code);
    }

    void click(int x,int y,int button) {
        if (button != 0) return;
        if (y < top+14) { close.run(); return; }
        int sign = NumberButtons.direction(field,x,y);
        if (sign != 0) step(sign);
        else if (y >= top+36 && x >= left+82) accept();
        else { field.mouseClicked(x,y,button); focusInput(field.isFocused()); }
    }

    String draw(int x,int y,int w,int h) {
        drawRect(left,top,left+150,top+55,EditorArt.PANEL);
        drawRect(left,top,left+150,top+14,EditorArt.TAB);
        font.drawString(font.trimStringToWidth(EditorDesk.tr(parameter.key()),127),left+5,top+3,EditorArt.TEXT);
        EditorArt.icon("actions/exit",left+136,top+1,12,true);
        field.setTextColor(valid() ? 0xffffff : 0xff8888);
        field.drawTextBox();
        NumberButtons.draw(field,font,x,y);
        int maximum = settings.maximum(parameter);
        String range = maximum == Integer.MAX_VALUE ? "≥ "+parameter.min : parameter.min+"–"+maximum;
        font.drawString(range,left+6,top+39,EditorArt.MUTED);
        drawRect(left+82,top+35,left+146,top+51,EditorArt.TAB);
        font.drawString(EditorDesk.tr("ksu.dialog.ok"),left+88,top+39,EditorArt.TEXT);
        return "";
    }
}
