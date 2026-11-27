package dev.ksu.editor.client;

import dev.ksu.editor.network.*;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import dev.ksu.editor.structure.*;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.util.math.BlockPos;
import net.minecraft.network.INetHandler;
import net.minecraft.util.math.RayTraceResult;
import org.lwjgl.input.Keyboard;
import net.minecraftforge.client.settings.KeyModifier;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import dev.ksu.editor.tool.brush.BrushOptions;

final class EditorScreen extends GuiScreen {
    private enum Footer {
        UNDO("undo"), REDO("redo"), PANELS("panels"), EXIT("exit");
        final String icon;
        Footer(String icon) { this.icon = "actions/" + icon; }
    }
    private static final int BUTTON = 15;
    final EditorModel model;
    final EditTransfer.Inbox downloads = new EditTransfer.Inbox();
    final EditorDesk desk;
    final PathInput pathInput;
    final WorldOverlay worldOverlay;
    final INetHandler connection;
    EditorCamera camera;
    BlockInventory picker;
    private EditorModel.Pick inventoryOnRelease;
    private DeskDialog dialog;
    private GuiTextField numberField;
    private ToolSettings numberOwner;
    private ToolParameter.IntRange numberParameter;
    private BlockPos lastEye;
    private int lastViewDistance;
    private final TerrainBrushRepeat brushRepeat;
    private boolean previousRepeat;
    private long ticks;
    private long tipSince;
    private String lastTip = "";

    EditorScreen(EditorReply opened) {
        connection = Minecraft.getMinecraft().getConnection();
        model = new EditorModel(opened);
        brushRepeat = new TerrainBrushRepeat(model.limits.get(Limits.COOLDOWN));
        worldOverlay = new WorldOverlay(model.limits);
        pathInput = new PathInput(model, worldOverlay);
        desk = new EditorDesk(model, worldOverlay, purpose -> inventoryOnRelease = purpose, this::openNumber, mode -> openDialog(mode, null));
    }

    @Override public void initGui() {
        if (camera == null) camera = new EditorCamera(mc, model.limits.get(Limits.REACH));
        desk.refresh(width, height);
        if (numberField != null) positionNumberField();
        if (dialog != null) dialog.layout(width, height);
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    boolean inView(int x, int y) {
        return dialog == null && numberField == null && x >= 0 && x < width && y >= 0 && y < height - FloatingPanel.FOOTER && desk.at(x, y) == null;
    }

    private void openDialog(EditorDialog.Mode mode, StructureData data) {
        if (model.pending || dialog != null || numberField != null) return;
        if (mode == EditorDialog.Mode.BRUSH_ITEM || mode == EditorDialog.Mode.BRUSH_MATERIAL) {
            inventoryOnRelease = mode == EditorDialog.Mode.BRUSH_ITEM ? EditorModel.Pick.ITEM : EditorModel.Pick.PALETTE;
            return;
        }
        if (mode == EditorDialog.Mode.KNOT && (!model.pathActive() || model.draft().selected < 0 || model.editingPath())) return;
        brushRepeat.stop();
        model.cancelPathDrag();
        camera.endLook();
        desk.release();
        lastTip = "";
        BlockPos fallback = worldOverlay.inspected == null ? mc.player.getPosition() : worldOverlay.inspected;
        switch (mode) {
            case BRUSH_ENTRY: dialog = new BrushEntryDialog(model,this::closeDialog); break;
            case BRUSH_MODE: dialog = new BrushChoiceDialog(model,BrushOptions.MODE,this::closeDialog); break;
            case BRUSH_SHAPE: dialog = new BrushChoiceDialog(model,BrushOptions.FORM,this::closeDialog); break;
            default: dialog = new EditorDialog(mode,model,fallback,data,this::closeDialog);
        }
        dialog.layout(width, height);
        previousRepeat = Keyboard.areRepeatEventsEnabled();
        Keyboard.enableRepeatEvents(true);
    }

    private void closeDialog() {
        dialog = null;
        Keyboard.enableRepeatEvents(previousRepeat);
        lastTip = "";
        desk.refresh(width, height);
    }

    private void openNumber(ToolParameter.IntRange parameter) {
        if (model.pending || model.placement != null) return;
        brushRepeat.stop();
        model.cancelPathDrag();
        camera.endLook();
        desk.release();
        numberOwner = model.settings();
        numberParameter = parameter;
        numberField = new GuiTextField(1, fontRenderer, 0, 0, 80, 14);
        positionNumberField();
        String pattern = parameter.min < 0 ? "-?[0-9]*" : "[0-9]*";
        numberField.setValidator(text -> text.matches(pattern));
        Integer value = numberOwner.get(parameter);
        if (value == null) value = parameter.suggested(camera.eye.getPosition());
        if (value != null) value = Math.min(value, numberOwner.maximum(parameter));
        numberField.setText(value == null ? "" : value.toString());
        numberField.setSelectionPos(0);
        numberField.setFocused(true);
        numberField.setCanLoseFocus(false);
        previousRepeat = Keyboard.areRepeatEventsEnabled();
        Keyboard.enableRepeatEvents(true);
    }

    private void positionNumberField() {
        numberField.x = (width - numberField.width) / 2;
        numberField.y = height / 2 - 6;
    }

    private boolean validNumber() {
        String text = numberField.getText();
        try { return numberOwner.accepts(numberParameter, text.isEmpty() ? null : Integer.valueOf(text)); }
        catch (NumberFormatException invalid) { return false; }
    }

    private boolean numberIsCurrent() {
        return model.settings() == numberOwner && numberParameter.visible(numberOwner);
    }

    private void closeNumber() {
        numberField = null;
        numberOwner = null;
        numberParameter = null;
        Keyboard.enableRepeatEvents(previousRepeat);
    }

    private void numberKey(char ch, int code) {
        if (code == Keyboard.KEY_ESCAPE || !numberIsCurrent()) closeNumber();
        else if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) {
            if (validNumber()) {
                String text = numberField.getText();
                model.setParameter(numberParameter, text.isEmpty() ? null : Integer.valueOf(text));
                model.pick = EditorModel.Pick.NONE;
                closeNumber();
            }
        } else numberField.textboxKeyTyped(ch, code);
    }

    private void openInventory(EditorModel.Pick purpose) {
        if (picker != null || dialog != null || numberField != null) return;
        if (purpose != EditorModel.Pick.MASK && (model.pending || model.placement != null)) return;
        brushRepeat.stop();
        model.cancelPathDrag();
        camera.endLook();
        desk.release();
        lastTip = "";
        picker = new BlockInventory(this, purpose);
        GuiScreen next = picker.screen();
        mc.displayGuiScreen(next);
        if (mc.currentScreen != next) picker = null;
    }

    boolean validSession() {
        return camera != null && mc.world == camera.eye.world && mc.player != null && mc.player.isEntityAlive()
                && mc.player.dimension == model.dimension && mc.getConnection() == connection
                && mc.getRenderViewEntity() == camera.eye;
    }

    @Override public void updateScreen() {
        if (!validSession()) {
            mc.displayGuiScreen(null);
            return;
        }
        ticks++;
        boolean placingOnAxis = model.pathActive() && model.pick == EditorModel.Pick.NONE && !camera.looking
                && worldOverlay.highlightedAxis != null && EditorKeys.PATH_EXTEND.getKeyModifier() == KeyModifier.SHIFT && isShiftKeyDown();
        camera.tick(model.preferences.speed(), numberField == null && dialog == null
                && !worldOverlay.handles.dragging() && !model.editingPath() && !placingOnAxis);
        if (numberField != null) {
            if (numberIsCurrent()) numberField.updateCursorCounter();
            else closeNumber();
        }
        if (ticks % 4 == 1) {
            BlockPos pos = camera.eye.getPosition();
            int distance = mc.gameSettings.renderDistanceChunks;
            if (ticks % 40 == 1 || lastEye == null || (pos.getX() >> 4) != (lastEye.getX() >> 4)
                    || (pos.getZ() >> 4) != (lastEye.getZ() >> 4) || lastViewDistance != distance) {
                EditRequest view = new EditRequest(EditRequest.Action.VIEW, model.token);
                view.a = pos;
                view.viewDistance = distance;
                EditorChannel.request(view);
                lastEye = pos;
                lastViewDistance = distance;
            }
        }
        if (dialog != null) dialog.tick();
        desk.refresh(width, height);
    }

    private void updateHeldBrush(long nowMillis) {
        if (!Display.isActive() || !EditorKeys.held(EditorKeys.APPLY)) brushRepeat.stop();
        if (brushRepeat.due(nowMillis) && !model.pending && worldOverlay.hover != null) {
            if (model.click(worldOverlay.hover)) brushRepeat.sent(nowMillis);
            else brushRepeat.stop();
        }
    }

    void reply(EditorReply reply) {
        model.accept(reply);
        if (reply.result == EditorReply.Result.STAGED) {
            Placement p = model.placement;
            if (!p.kind.usesSource()) {
                RayTraceResult hit = worldOverlay.pick(mc.displayWidth / 2, mc.displayHeight / 2);
                BlockPos focus = hit == null
                        ? new BlockPos(camera.eye.getPositionEyes(1).add(camera.eye.getLookVec().scale(8)))
                        : hit.getBlockPos().offset(hit.sideHit);
                int below = (p.shape.height - 1) / 2;
                int y = net.minecraft.util.math.MathHelper.clamp(focus.getY(), below, mc.world.getHeight() - p.shape.height + below);
                p.centerAt(new BlockPos(focus.getX(), y, focus.getZ()));
            }
            desk.showOperations();
        } else if (reply.result == EditorReply.Result.EXPORT_READY) openDialog(EditorDialog.Mode.SAVE, reply.data);
        if (reply.result == EditorReply.Result.BUSY) brushRepeat.busy(Minecraft.getSystemTime());
        else if (reply.result == EditorReply.Result.CHANGED || reply.result == EditorReply.Result.NO_CHANGE) brushRepeat.accepted();
        else brushRepeat.stop();
        desk.refresh(width, height);
    }

    @Override public void drawScreen(int x, int y, float partialTicks) {
        updateHeldBrush(Minecraft.getSystemTime());
        int mx = camera.looking || dialog != null || numberField != null ? -1 : x, my = mx == -1 ? -1 : y;
        if (model.pathActive() && model.draft().extruding())
            ExtrusionGizmo.draw(model, worldOverlay, fontRenderer, width, height, mx, my);
        else if (model.pathActive()) worldOverlay.axes.labels(fontRenderer, width, height, worldOverlay.highlightedAxis);
        worldOverlay.handles.labels(fontRenderer, width, height);
        if (model.pathActive()) pathInput.orderLabels(fontRenderer, width, height);
        String tip = desk.draw(mx, my);
        if (camera.looking) {
            int cx = width / 2, cy = height / 2;
            drawRect(cx - 3, cy, cx + 4, cy + 1, EditorArt.ACCENT);
            drawRect(cx, cy - 3, cx + 1, cy + 4, EditorArt.ACCENT);
        }
        String footerTip = drawFooter(mx, my);
        if (!footerTip.isEmpty()) tip = footerTip;
        if (dialog != null) tip = dialog.draw(x, y, width, height);
        if (numberField != null) {
            int cx = width / 2, cy = height / 2;
            drawRect(cx - 78, cy - 25, cx + 78, cy + 26, EditorArt.PANEL);
            int maximum = numberOwner.maximum(numberParameter);
            String range = maximum == Integer.MAX_VALUE ? "≥ " + numberParameter.min : numberParameter.min + "–" + maximum;
            String title = EditorDesk.tr(numberParameter.key()) + " (" + range + ")";
            drawCenteredString(fontRenderer, title, cx, cy - 19, EditorArt.TEXT);
            numberField.setTextColor(validNumber() ? 0xffffff : 0xff8888);
            numberField.drawTextBox();
            NumberButtons.draw(numberField, fontRenderer, x, y);
            drawCenteredString(fontRenderer, EditorDesk.tr("ksu.ui.numberKeys"), cx, cy + 13, EditorArt.MUTED);
            return;
        }
        if (!tip.equals(lastTip)) { tipSince = Minecraft.getSystemTime(); lastTip = tip; }
        if (!camera.looking && !tip.isEmpty() && Minecraft.getSystemTime() - tipSince > 300)
            drawHoveringText(fontRenderer.listFormattedStringToWidth(tip, Math.min(182, width / 2)), x, y);
    }

    private int footerX(Footer button) {
        switch (button) {
            case UNDO: return 2;
            case REDO: return 2 + BUTTON;
            case PANELS: return width - 2 - 2 * BUTTON;
            default: return width - 2 - BUTTON;
        }
    }

    private boolean enabled(Footer button) {
        if (button == Footer.UNDO) return !model.pending && model.placement == null && model.historySize(false) > 0;
        if (button == Footer.REDO) return !model.pending && model.placement == null && model.historySize(true) > 0;
        return true;
    }

    private String footerTip(Footer button) {
        switch (button) {
            case UNDO: return EditorDesk.tr(model.localHistory() ? "ksu.pen.undo" : "ksu.desc.undo", EditorKeys.UNDO.getDisplayName(), model.historySize(false));
            case REDO: return EditorDesk.tr(model.localHistory() ? "ksu.pen.redo" : "ksu.desc.redo", EditorKeys.REDO.getDisplayName(), model.historySize(true));
            case PANELS: return EditorDesk.tr("ksu.desc.panels", EditorKeys.PANELS.getDisplayName());
            default: return EditorDesk.tr("ksu.desc.exit", EditorKeys.OPEN.getDisplayName());
        }
    }

    private String drawFooter(int x, int y) {
        int top = height - FloatingPanel.FOOTER;
        drawRect(0, top, width, height, EditorArt.HEADER);
        drawRect(0, top, width, top + 1, EditorArt.RULE);
        String tip = "";
        for (Footer button : Footer.values()) {
            int left = footerX(button);
            boolean hover = y >= top && x >= left && x < left + BUTTON - 1;
            boolean enabled = enabled(button);
            drawRect(left, top + 1, left + BUTTON - 1, height - 1,
                    !enabled ? EditorArt.DISABLED : hover ? EditorArt.HOVER : EditorArt.TILE);
            EditorArt.icon(button.icon, left + 1, top + 1, 12, enabled);
            if (hover) tip = footerTip(button);
        }
        String speed = EditorDesk.tr("ksu.ui.speed", model.preferences.speedLabel());
        int speedX = footerX(Footer.PANELS) - 5 - fontRenderer.getStringWidth(speed);
        fontRenderer.drawString(speed, speedX, top + 3, EditorArt.ACCENT);
        if (y >= top && x >= speedX - 4 && x < footerX(Footer.PANELS))
            tip = EditorDesk.tr("ksu.ui.speedTip", EditorKeys.speedLabel(EditorKeys.SLOWER), EditorKeys.speedLabel(EditorKeys.FASTER),
                    EditorKeys.FAST.getDisplayName());
        int messageX = footerX(Footer.REDO) + BUTTON + 5;
        String look = EditorDesk.tr("ksu.ui.look", EditorKeys.LOOK.getDisplayName());
        int lookX = speedX - 10 - fontRenderer.getStringWidth(look);
        if (lookX > width / 2) fontRenderer.drawString(look, lookX, top + 3, EditorArt.MUTED);
        else lookX = speedX;
        fontRenderer.drawString(fontRenderer.trimStringToWidth(model.hint(), Math.max(0, lookX - messageX - 5)),
                messageX, top + 3, EditorArt.TEXT);
        if (tip.isEmpty() && y >= top) tip = EditorDesk.tr("ksu.ui.fly", EditorKeys.FORWARD.getDisplayName(),
                EditorKeys.BACK.getDisplayName(), EditorKeys.LEFT.getDisplayName(), EditorKeys.RIGHT.getDisplayName(),
                EditorKeys.UP.getDisplayName(), EditorKeys.DOWN.getDisplayName(), EditorKeys.FAST.getDisplayName());
        return tip;
    }

    private void pressFooter(int x) {
        for (Footer button : Footer.values()) {
            int left = footerX(button);
            if (x < left || x >= left + BUTTON - 1 || !enabled(button)) continue;
            switch (button) {
                case UNDO: model.action(EditRequest.Action.UNDO); return;
                case REDO: model.action(EditRequest.Action.REDO); return;
                case PANELS: desk.toggleManager(); return;
                case EXIT: mc.displayGuiScreen(null); return;
            }
        }
    }

    @Override protected void mouseClicked(int x, int y, int button) {
        if (dialog != null) { dialog.click(x, y, button); return; }
        if (numberField != null) {
            int sign = NumberButtons.direction(numberField, x, y);
            if (button == 0 && sign != 0) {
                Integer base = numberOwner.get(numberParameter);
                if (base == null) base = numberParameter.suggested(camera.eye.getPosition());
                try {
                    int value = NumberButtons.adjust(numberField.getText(), base == null ? numberParameter.min : base,
                            sign * NumberButtons.step(), numberParameter.min, numberOwner.maximum(numberParameter));
                    numberField.setText(Integer.toString(value));
                } catch (NumberFormatException invalid) { numberField.setSelectionPos(0); }
            } else numberField.mouseClicked(x, y, button);
            return;
        }
        if (!camera.looking && !inView(x, y)) {
            if (button == 0) {
                if (y >= height - FloatingPanel.FOOTER) pressFooter(x);
                else desk.press(x, y);
            }
            brushRepeat.stop();
            return;
        }
        dispatch(button - 100, (char) 0, true);
    }

    @Override protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (dialog == null && numberField == null && !camera.looking && button == 0) desk.drag(x, y);
    }

    @Override protected void mouseReleased(int x, int y, int button) {
        if (button == 0) {
            desk.release();
            if (inventoryOnRelease != null) {
                EditorModel.Pick purpose = inventoryOnRelease;
                inventoryOnRelease = null;
                openInventory(purpose);
                return;
            }
        }
        if (button - 100 == EditorKeys.APPLY.getKeyCode()) {
            brushRepeat.stop();
            if (worldOverlay.handles.dragging()) {
                worldOverlay.handles.drag(worldOverlay, Mouse.getEventX(), Mouse.getEventY());
                worldOverlay.handles.release(model);
            }
        }
        if (model.editingPath() && pathInput.releasedBy(button - 100)) pathInput.release(Mouse.getEventX(), Mouse.getEventY(), inView(x, y));
        if (button - 100 == EditorKeys.LOOK.getKeyCode()) camera.endLook();
    }

    @Override public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        if (mc.currentScreen != this || numberField != null) return;
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        if (dialog != null) dialog.scroll(-Integer.signum(wheel));
        else if (model.placement != null) return;
        else if (inView(Mouse.getEventX() * width / mc.displayWidth,
                height - 1 - Mouse.getEventY() * height / mc.displayHeight)) model.resize(Integer.signum(wheel));
    }

    @Override protected void keyTyped(char ch, int code) {
        if (dialog != null) { dialog.key(ch, code); return; }
        if (numberField != null) { numberKey(ch, code); return; }
        if (code == Keyboard.KEY_ESCAPE) {
            if (!worldOverlay.handles.cancel() && !model.escape()) mc.displayGuiScreen(null);
        } else if (!Keyboard.isRepeatEvent()) dispatch(code == 0 ? ch + 256 : code, ch, false);
    }

    private void dispatch(int code, char typed, boolean mouseEvent) {
        if (worldOverlay.handles.dragging()) return;
        if (EditorKeys.OPEN.isActiveAndMatches(code)) { mc.displayGuiScreen(null); return; }
        if (EditorKeys.PANELS.isActiveAndMatches(code)) { desk.visible = !desk.visible; return; }
        if (EditorKeys.CONFIRM.isActiveAndMatches(code)
                || code == Keyboard.KEY_NUMPADENTER && EditorKeys.CONFIRM.isSetToDefaultValue()) {
            if (model.placement != null) { model.structure(StructureAction.CONFIRM, null); return; }
            if (model.pathActive()) { model.applyPath(); return; }
        }
        if (model.tool == Tool.SELECT && !model.pending && model.placement == null && EditorKeys.EXTRUDE.isActiveAndMatches(code)) {
            model.moveRegion = !model.moveRegion;
            return;
        }
        if (!model.pending && EditorKeys.PATH_POSITION.isActiveAndMatches(code)) {
            if (model.placement != null && model.placement.canMove()) { openDialog(EditorDialog.Mode.POSITION, null); return; }
            if (model.tool == Tool.SELECT && model.selection != null && model.placement == null) { openDialog(EditorDialog.Mode.CENTER, null); return; }
        }
        if (model.pathActive() && !model.pending) {
            if (EditorKeys.EXTRUDE.isActiveAndMatches(code)) {
                model.toggleExtrusion();
                return;
            }
            if (!model.draft().extruding() && EditorKeys.PATH_POSITION.isActiveAndMatches(code)) { openDialog(EditorDialog.Mode.KNOT, null); return; }
            if (!model.draft().extruding() && EditorKeys.PATH_CLOSE.isActiveAndMatches(code)) { model.draft().toggleClosed(); return; }
            if (!model.draft().extruding() && model.tool.path.tangents && EditorKeys.PEN_AUTO.isActiveAndMatches(code)) { model.draft().setHandles(true); return; }
            if (EditorKeys.DELETE.isActiveAndMatches(code)) { model.draft().remove(); return; }
        }
        if (EditorKeys.COPY.isActiveAndMatches(code)) { model.structure(StructureAction.COPY, null); return; }
        if (EditorKeys.CUT.isActiveAndMatches(code)) { model.structure(StructureAction.CUT, null); return; }
        if (EditorKeys.PASTE.isActiveAndMatches(code)) { model.structure(StructureAction.PASTE, null); return; }
        if (EditorKeys.DELETE.isActiveAndMatches(code)) { model.structure(StructureAction.DELETE, null); return; }
        if (EditorKeys.INVENTORY.isActiveAndMatches(code)) { openInventory(EditorModel.Pick.MATERIAL); return; }
        if (EditorKeys.UNDO.isActiveAndMatches(code)) { model.action(EditRequest.Action.UNDO); return; }
        if (EditorKeys.REDO.isActiveAndMatches(code)) { model.action(EditRequest.Action.REDO); return; }
        if (EditorKeys.speedKey(EditorKeys.SLOWER, code, typed)) { model.preferences.changeSpeed(-1); return; }
        if (EditorKeys.speedKey(EditorKeys.FASTER, code, typed)) { model.preferences.changeSpeed(1); return; }
        for (Tool tool : Tool.values()) {
            if (EditorKeys.TOOLS.get(tool).isActiveAndMatches(code)) {
                brushRepeat.stop();
                model.choose(tool);
                return;
            }
        }
        int x = mouseEvent ? Mouse.getEventX() : Mouse.getX();
        int y = mouseEvent ? Mouse.getEventY() : Mouse.getY();
        if (camera.looking) { x = mc.displayWidth / 2; y = mc.displayHeight / 2; }
        else if (!inView(x * width / mc.displayWidth, height - 1 - y * height / mc.displayHeight)) return;
        if (EditorKeys.LOOK.isActiveAndMatches(code)) { if (!model.editingPath()) camera.beginLook(); return; }
        if (model.pathActive() && model.pick == EditorModel.Pick.NONE && EditorKeys.PATH_REORDER.isActiveAndMatches(code)) {
            if (!camera.looking && !model.draft().extruding()) pathInput.beginReorder(x, y, (double) mc.displayWidth / width);
            return;
        }
        if (!camera.looking && EditorKeys.APPLY.isActiveAndMatches(code)
                && worldOverlay.handles.begin(model, worldOverlay, x, y, (double) mc.displayWidth / width)) return;
        RayTraceResult hit = worldOverlay.pick(x, y);
        boolean apply = EditorKeys.APPLY.isActiveAndMatches(code);
        if (model.pathActive() && model.pick == EditorModel.Pick.NONE) {
            boolean extend = EditorKeys.PATH_EXTEND.isActiveAndMatches(code);
            boolean handle = model.tool.path.tangents && EditorKeys.penHandleGesture(code);
            if (apply || extend || handle) {
                pathInput.press(x, y, (double) mc.displayWidth / width, hit, extend && !apply && !handle);
                if (camera.looking) pathInput.release(x, y, true);
                return;
            }
        }
        if (apply) {
            boolean brushGesture = model.tool.brush && model.placement == null && model.pick == EditorModel.Pick.NONE
                    && model.settings().ready();
            if (model.click(hit) || brushGesture && (hit == null || model.pending)) brushRepeat.start(Minecraft.getSystemTime());
            else brushRepeat.stop();
        } else if (model.placement != null) return;
        else if (EditorKeys.MATERIAL.isActiveAndMatches(code)) model.sample(EditorModel.Pick.MATERIAL, hit);
        else if (EditorKeys.MASK.isActiveAndMatches(code)) model.sample(EditorModel.Pick.MASK, hit);
        else if (EditorKeys.HEIGHT.isActiveAndMatches(code)) model.sample(EditorModel.Pick.HEIGHT, hit);
    }

    @Override public void onGuiClosed() {
        inventoryOnRelease = null;
        if (picker != null) return;
        worldOverlay.handles.cancel();
        downloads.clear();
        model.cancelPathDrag();
        brushRepeat.stop();
        if (numberField != null) closeNumber();
        if (dialog != null) {
            dialog = null;
            Keyboard.enableRepeatEvents(previousRepeat);
        }
        if (camera != null) camera.detach();
        if (connection != null && mc.getConnection() == connection)
            EditorChannel.request(new EditRequest(EditRequest.Action.CLOSE, model.token));
        desk.save();
        model.preferences.save();
    }
}
