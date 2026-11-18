package dev.ksu.editor.client;

import dev.ksu.editor.network.*;
import dev.ksu.editor.tool.Tool;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.network.INetHandler;
import net.minecraft.util.math.RayTraceResult;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

final class EditorScreen extends GuiScreen {
    final EditorModel model;
    final EditorDesk desk;
    final WorldOverlay worldOverlay = new WorldOverlay();
    final INetHandler connection;
    EditorCamera camera;
    private boolean painting;
    private int ticks, nextDab;
    private long tipSince;
    private String lastTip = "";

    EditorScreen(EditorReply opened) {
        connection = Minecraft.getMinecraft().getConnection();
        model = new EditorModel(opened);
        desk = new EditorDesk(model);
    }

    @Override public void initGui() {
        if (camera == null) camera = new EditorCamera(mc, model.reach);
        desk.refresh(width, height);
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    boolean inView(int x, int y) {
        return y >= 0 && y < height - FloatingPanel.FOOTER && desk.at(x, y) == null;
    }

    @Override public void updateScreen() {
        if (mc.world != camera.eye.world || mc.player == null || !mc.player.isEntityAlive()
                || mc.player.dimension != model.dimension || mc.getConnection() != connection
                || mc.getRenderViewEntity() != camera.eye) {
            mc.displayGuiScreen(null);
            return;
        }
        ticks++;
        camera.tick();
        if (!Display.isActive() || !EditorKeys.held(EditorKeys.APPLY)) painting = false;
        if (painting && ticks >= nextDab && !model.pending && worldOverlay.hover != null) {
            model.click(worldOverlay.hover);
            nextDab = ticks + 4;
        }
        desk.refresh(width, height);
    }

    void reply(EditorReply reply) {
        model.accept(reply);
        if (reply.result != EditorReply.Result.CHANGED) painting = false;
        desk.refresh(width, height);
    }

    @Override public void drawScreen(int x, int y, float partialTicks) {
        String tip = desk.draw(camera.looking ? -1 : x, camera.looking ? -1 : y);
        if (camera.looking) {
            int cx = width / 2, cy = height / 2;
            drawRect(cx - 3, cy, cx + 4, cy + 1, 0xffefd1a0);
            drawRect(cx, cy - 3, cx + 1, cy + 4, 0xffefd1a0);
        }
        int y0 = height - FloatingPanel.FOOTER;
        drawRect(0, y0, width, height, 0xf0182426);
        int closeX = closeX(), panelsX = panelsX();
        footerButton(closeX, width, EditorDesk.tr("ksu.ui.exit"), x, y);
        footerButton(panelsX, closeX - 1, EditorDesk.tr("ksu.ui.panels"), x, y);
        String look = EditorDesk.tr("ksu.ui.look", EditorKeys.LOOK.getDisplayName());
        int lookX = panelsX - fontRenderer.getStringWidth(look) - 10;
        if (lookX > width / 3) fontRenderer.drawString(look, lookX, y0 + 4, 0xffa4bbb7);
        else lookX = panelsX;
        String message = fontRenderer.trimStringToWidth(model.hint(), Math.max(0, lookX - 9));
        fontRenderer.drawString(message, 5, y0 + 4, 0xffe2d3b6);
        if (y >= y0 && x < panelsX) tip = EditorDesk.tr("ksu.ui.fly", EditorKeys.FORWARD.getDisplayName(),
                EditorKeys.BACK.getDisplayName(), EditorKeys.LEFT.getDisplayName(), EditorKeys.RIGHT.getDisplayName(),
                EditorKeys.UP.getDisplayName(), EditorKeys.DOWN.getDisplayName(), EditorKeys.FAST.getDisplayName());
        if (!tip.equals(lastTip)) { tipSince = Minecraft.getSystemTime(); lastTip = tip; }
        if (!camera.looking && !tip.isEmpty() && Minecraft.getSystemTime() - tipSince > 350)
            drawHoveringText(fontRenderer.listFormattedStringToWidth(tip, Math.min(175, width / 2)), x, y);
    }

    private int closeX() { return width - fontRenderer.getStringWidth(EditorDesk.tr("ksu.ui.exit")) - 12; }
    private int panelsX() { return closeX() - fontRenderer.getStringWidth(EditorDesk.tr("ksu.ui.panels")) - 13; }

    private void footerButton(int left, int right, String text, int mx, int my) {
        int top = height - FloatingPanel.FOOTER + 1;
        boolean hovered = mx >= left && mx < right && my >= top;
        drawRect(left, top, right, height, hovered ? 0xff41514b : 0xff2e3e40);
        fontRenderer.drawString(text, left + 5, top + 3, 0xffdce7e5);
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        if (!camera.looking && !inView(x, y)) {
            if (button == 0) {
                if (y >= height - FloatingPanel.FOOTER) {
                    if (x >= closeX()) mc.displayGuiScreen(null);
                    else if (x >= panelsX()) desk.visible = !desk.visible;
                } else desk.press(x, y);
            }
            painting = false;
            return;
        }
        dispatch(button - 100, true);
    }

    @Override protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (!camera.looking && button == 0) desk.drag(x, y);
    }

    @Override protected void mouseReleased(int x, int y, int button) {
        if (button == 0) desk.release();
        if (button - 100 == EditorKeys.APPLY.getKeyCode()) painting = false;
        if (button - 100 == EditorKeys.LOOK.getKeyCode()) camera.endLook();
    }

    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        if (mc.currentScreen != this) return;
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && inView(Mouse.getEventX() * width / mc.displayWidth,
                height - 1 - Mouse.getEventY() * height / mc.displayHeight)) model.resize(Integer.signum(wheel));
    }

    @Override protected void keyTyped(char ch, int code) {
        if (code == Keyboard.KEY_ESCAPE) {
            if (!model.cancelGesture()) mc.displayGuiScreen(null);
        } else if (!Keyboard.isRepeatEvent()) dispatch(code == 0 ? ch + 256 : code, false);
    }

    private void dispatch(int code, boolean mouseEvent) {
        if (EditorKeys.OPEN.isActiveAndMatches(code)) { mc.displayGuiScreen(null); return; }
        if (EditorKeys.PANELS.isActiveAndMatches(code)) { desk.visible = !desk.visible; return; }
        if (EditorKeys.UNDO.isActiveAndMatches(code)) { model.action(EditRequest.Action.UNDO); return; }
        if (EditorKeys.REDO.isActiveAndMatches(code)) { model.action(EditRequest.Action.REDO); return; }
        for (Tool tool : Tool.values()) {
            if (EditorKeys.TOOLS.get(tool).isActiveAndMatches(code)) {
                painting = false;
                model.choose(tool);
                return;
            }
        }
        int x = mouseEvent ? Mouse.getEventX() : Mouse.getX();
        int y = mouseEvent ? Mouse.getEventY() : Mouse.getY();
        if (camera.looking) { x = mc.displayWidth / 2; y = mc.displayHeight / 2; }
        else if (!inView(x * width / mc.displayWidth, height - 1 - y * height / mc.displayHeight)) return;
        if (EditorKeys.LOOK.isActiveAndMatches(code)) { camera.beginLook(); return; }
        RayTraceResult hit = worldOverlay.pick(x, y);
        if (EditorKeys.APPLY.isActiveAndMatches(code)) {
            painting = model.click(hit);
            nextDab = ticks + 4;
        } else if (EditorKeys.MATERIAL.isActiveAndMatches(code)) model.sample(EditorModel.Pick.MATERIAL, hit);
        else if (EditorKeys.MASK.isActiveAndMatches(code)) model.sample(EditorModel.Pick.MASK, hit);
        else if (EditorKeys.HEIGHT.isActiveAndMatches(code)) model.sample(EditorModel.Pick.HEIGHT, hit);
    }

    @Override public void onGuiClosed() {
        painting = false;
        if (camera != null) camera.detach();
        if (connection != null && mc.getConnection() == connection)
            EditorChannel.request(new EditRequest(EditRequest.Action.CLOSE, model.token));
        desk.save();
    }
}
