package dev.ksu.editor.client;
import net.minecraft.util.math.Vec3d;

import dev.ksu.editor.network.*;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.structure.*;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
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

    final EditorDesk desk;
    final PathInput pathInput;
    final WorldOverlay worldOverlay;
    final INetHandler connection;
    EditorCamera camera;
    BlockInventory picker;
    private EditorModel.Pick inventoryOnRelease;
    private DeskDialog dialog;
    boolean editingSelectionBounds() {
        return dialog instanceof EditorDialog && ((EditorDialog) dialog).previewBounds() != null;
    }

    BlockPos[] selectionCorners() {
        if (dialog instanceof EditorDialog) {
            BlockPos[] draft = ((EditorDialog) dialog).previewBounds();
            if (draft != null) return draft;
        }
        if (model.anchor != null) return new BlockPos[]{model.anchor,model.target(worldOverlay.hover)};
        if (model.selection == null) return null;
        dev.ksu.editor.tool.Box box = worldOverlay.handles.displayed(model.selection);
        return new BlockPos[]{model.corner(box,false),model.corner(box,true)};
    }

    String brushPreviewHint;
    private String statusHint() {
        if (brushPreviewHint != null && model.tool.brush && !model.hasNotice() && model.placement == null)
            return EditorDesk.tr(brushPreviewHint);
        if (model.tool == Tool.SELECT && model.placement == null && !model.hasNotice()) {
            BlockPos[] corners = selectionCorners();
            if (corners != null) return "§cA " + xyz(corners[0]) + "  §9B " + xyz(corners[1]);
        }
        return model.hint();
    }

    private static String xyz(BlockPos p) {
        return p == null ? "—" : p.getX()+" "+p.getY()+" "+p.getZ();
    }
    private Tool windowTool;
    private Placement windowPlacement;
    private final TerrainBrushRepeat brushRepeat;
    private boolean previousRepeat;
    private long ticks;
    private long tipSince;
    private String lastTip = "";

    EditorScreen(EditorModel workspace) {
        connection = Minecraft.getMinecraft().getConnection();
        model = workspace;
        brushRepeat = new TerrainBrushRepeat(model.limits.get(Limits.COOLDOWN),model.preferences.heldIntervalMillis);
        worldOverlay = new WorldOverlay(model.limits);
        pathInput = new PathInput(model, worldOverlay);
        desk = new EditorDesk(model, worldOverlay, purpose -> inventoryOnRelease = purpose, this::openNumber, mode -> openDialog(mode, null));
    }

    @Override public void initGui() {
        updateDimensions();
        if (camera == null) camera = new EditorCamera(mc, model.limits.get(Limits.REACH));
        desk.refresh(width, height);
        if (dialog != null) dialog.layout(width, height);
    }

    private void updateDimensions() {
        int factor = model.preferences.scale(mc.displayWidth,mc.displayHeight);
        width = (mc.displayWidth + factor - 1)/factor;
        height = (mc.displayHeight + factor - 1)/factor;
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    void highlightContext(Vec3d cameraPosition) {
        if (dialog instanceof WorldContext) ((WorldContext)dialog).highlight(cameraPosition);
    }

    boolean inView(int x, int y) {
        return (dialog == null || !dialog.contains(x,y)) && x >= 0 && x < width && y >= 0 && y < height - FloatingPanel.FOOTER && desk.at(x, y) == null;
    }

    void openDialog(EditorDialog.Mode mode, StructureData data) {
        if (model.pending) return;
        if (dialog != null) closeDialog();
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
            case BRUSH_MODE: dialog = new BrushChoiceDialog(model,BrushOptions.operation(model.tool),this::closeDialog); break;
            case BRUSH_TREE: dialog = new BrushChoiceDialog(model,BrushOptions.TREE,this::closeDialog); break;
            case BRUSH_SHAPE: dialog = new BrushChoiceDialog(model,BrushOptions.form(model.tool),this::closeDialog); break;
            default: dialog = new EditorDialog(mode,model,fallback,data,this::closeDialog);
        }
        showWindow(dialog);
    }

    private void showWindow(DeskDialog window) {
        dialog = window;
        windowTool = model.tool;
        windowPlacement = model.placement;
        dialog.near(Mouse.getX()*width/mc.displayWidth,height-1-Mouse.getY()*height/mc.displayHeight,width,height);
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
        if (dialog != null) closeDialog();
        showWindow(new NumberDialog(model,parameter,parameter.suggested(camera.eye.getPosition()),this::closeDialog));
    }

    private void checkWindow() {
        if (dialog != null && (windowTool != model.tool || windowPlacement != model.placement || !dialog.current())) closeDialog();
    }

    private void openInventory(EditorModel.Pick purpose) {
        if (picker != null) return;
        if (purpose != EditorModel.Pick.MASK && (model.pending || model.placement != null)) return;
        brushRepeat.stop();
        model.cancelPathDrag();
        camera.endLook();
        desk.release();
        lastTip = "";
        if (dialog != null) closeDialog();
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
        updateDimensions();
        if (dialog != null) dialog.layout(width,height);
        ticks++;
        boolean placingOnAxis = model.pathActive() && model.pick == EditorModel.Pick.NONE && !camera.looking
                && worldOverlay.highlightedAxis != null && EditorKeys.PATH_EXTEND.getKeyModifier() == KeyModifier.SHIFT && isShiftKeyDown();
        checkWindow();
        camera.tick(model.preferences.speed(), (dialog == null || !dialog.input || !dialog.words())
                && !worldOverlay.handles.dragging() && !model.editingPath() && !placingOnAxis);
        if (ticks % 4 == 1) {
            EditRequest view = new EditRequest(EditRequest.Action.VIEW,model.token);
            view.view = snapshotView();
            view.a = view.view.chunkTarget();
            view.viewDistance = mc.gameSettings.renderDistanceChunks;
            EditorChannel.request(view);
        }
        if (dialog != null) dialog.tick();
        desk.refresh(width, height);
    }

    private EditorView snapshotView() {
        BlockPos cursor = model.target(worldOverlay.hover);
        dev.ksu.editor.tool.Box selected = worldOverlay.handles.displayed(model.selection);
        dev.ksu.editor.tool.shape.ShapeVolume footprint = null;
        int cone = 0;
        if (model.placement != null) footprint = model.placement.shape.bounds(model.placement.origin).volume;
        else if (model.tool == Tool.SELECT) {
            BlockPos[] corners = selectionCorners();
            if (corners != null && corners[1] != null && (model.anchor != null || editingSelectionBounds()))
                selected = dev.ksu.editor.tool.shape.BrushShape.of(model.settings()).selection(corners[0],corners[1]);
        } else if (model.tool.brush && cursor != null && worldOverlay.hover != null) {
            if (BrushOptions.mode(model.settings(),"scatter") && model.settings().get(BrushOptions.SELECTION_SCOPE) && selected != null)
                footprint = selected.volume;
            else {
                dev.ksu.editor.tool.brush.BrushRegion region = new dev.ksu.editor.tool.brush.BrushRegion(model.settings(),cursor,worldOverlay.hover.sideHit);
                footprint = region.outline();
                cone = region.coneDirection;
            }
        }
        String mode = model.tool.brush ? model.settings().get(BrushOptions.operation(model.tool)) : null;
        java.util.List<Vec3d> line = java.util.Collections.emptyList();
        if (model.pathActive() && !model.draft().knots.isEmpty()) {
            if (model.draft().knots.size()==1 && !model.tool.path.tangents && cursor!=null)
                line = java.util.Arrays.asList(model.draft().knots.get(0).point,new Vec3d(cursor).add(.5,.5,.5));
            else line = model.stroke.line;
        }
        return new EditorView(camera.eye.getPositionEyes(1),model.tool,mode,cursor,
                selected == null ? null : selected.volume,footprint,cone,line);
    }

    private void updateHeldBrush(long nowMillis) {
        if (!Display.isActive() || !EditorKeys.held(EditorKeys.APPLY)) brushRepeat.stop();
        if (brushRepeat.due(nowMillis) && !model.pending && worldOverlay.hover != null) {
            if (model.click(worldOverlay.hover,true)) brushRepeat.sent(nowMillis);
            else brushRepeat.stop();
        }
    }

    void reply(EditorReply reply) {
        model.accept(reply);
        checkWindow();
        if (reply.result == EditorReply.Result.STAGED) {
            Placement p = model.placement;
            if (!p.kind.usesSource()) {
                RayTraceResult hit = worldOverlay.pick(mc.displayWidth / 2, mc.displayHeight / 2);
                BlockPos focus = hit == null
                        ? new BlockPos(camera.eye.getPositionEyes(1).add(camera.eye.getLookVec().scale(8)))
                        : hit.getBlockPos().offset(hit.sideHit);
                p.attach(focus, hit == null ? net.minecraft.util.EnumFacing.UP : hit.sideHit);
                if (hit == null) p.origin = new BlockPos(p.origin.getX(),
                        net.minecraft.util.math.MathHelper.clamp(p.origin.getY(),0,mc.world.getHeight()-p.shape.height),p.origin.getZ());
            }
            desk.showOperations();
        } else if (reply.result == EditorReply.Result.EXPORT_READY) openDialog(EditorDialog.Mode.SAVE, reply.data);
        if (model.pending) { desk.refresh(width,height); return; }
        if (reply.result == EditorReply.Result.BUSY) brushRepeat.busy(Minecraft.getSystemTime());
        else if (reply.result == EditorReply.Result.CHANGED || reply.result == EditorReply.Result.NO_CHANGE) brushRepeat.accepted();
        else brushRepeat.stop();
        desk.refresh(width, height);
    }

    @Override public void drawScreen(int x, int y, float partialTicks) {
        ScaledResolution vanilla = new ScaledResolution(mc);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.scale(vanilla.getScaledWidth_double()/width,
                    vanilla.getScaledHeight_double()/height,1);
            drawEditor(Mouse.getX()*width/mc.displayWidth,height-1-Mouse.getY()*height/mc.displayHeight);
        } finally { GlStateManager.popMatrix(); }
    }

    private void drawEditor(int x,int y) {
        updateHeldBrush(Minecraft.getSystemTime());
        int mx = camera.looking || dialog != null && dialog.contains(x,y) ? -1 : x, my = mx == -1 ? -1 : y;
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
        if (dialog != null) {
            String windowTip = dialog.draw(camera.looking ? -1 : x,camera.looking ? -1 : y,width,height);
            if (dialog.contains(x,y)) tip = windowTip;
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
        fontRenderer.drawString(fontRenderer.trimStringToWidth(statusHint(), Math.max(0, lookX - messageX - 5)),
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
        DeskDialog previous = dialog;
        checkWindow();
        if (previous != null && previous != dialog && previous.contains(x,y)) return;
        if (dialog != null && !camera.looking) {
            if (dialog.contains(x,y)) {
                if (EditorKeys.lookMatches(button-100) && !model.editingPath() && !worldOverlay.handles.dragging()) {
                    dialog.focusInput(false);
                    camera.beginLook();
                } else dialog.press(x,y,button);
                return;
            }
            dialog.focusInput(false);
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
        if (!camera.looking && button == 0) {
            if (dialog != null) dialog.drag(x,y,width,height);
            desk.drag(x,y);
        }
    }

    @Override protected void mouseReleased(int x, int y, int button) {
        if (button == 0) {
            if (dialog != null) dialog.release();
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
        if (mc.currentScreen != this) return;
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) return;
        if (isAltKeyDown()) {
            model.preferences.changeSpeed(Integer.signum(wheel));
            return;
        }
        if (dialog != null && dialog.contains(Mouse.getEventX()*width/mc.displayWidth,height-1-Mouse.getEventY()*height/mc.displayHeight)) dialog.scroll(-Integer.signum(wheel));
        else if (desk.scroll(Mouse.getEventX()*width/mc.displayWidth,height-1-Mouse.getEventY()*height/mc.displayHeight,-Integer.signum(wheel))) return;
        else if (model.placement != null) return;
        else if (inView(Mouse.getEventX() * width / mc.displayWidth,
                height - 1 - Mouse.getEventY() * height / mc.displayHeight)) model.resize(Integer.signum(wheel));
    }

    @Override public void handleKeyboardInput() throws IOException {
        if (!Keyboard.getEventKeyState() && Keyboard.getEventKey() == EditorKeys.APPLY.getKeyCode()) brushRepeat.stop();
        super.handleKeyboardInput();
    }

    @Override protected void keyTyped(char ch, int code) {
        checkWindow();
        if (code == Keyboard.KEY_ESCAPE && worldOverlay.handles.cancel()) return;
        if (code == Keyboard.KEY_ESCAPE && model.editingPath()) { model.cancelPathDrag(); return; }
        if (dialog != null && dialog.takesKey(ch,code)) { dialog.key(ch,code); return; }
        if (code == Keyboard.KEY_ESCAPE) {
            if (!model.escape()) mc.displayGuiScreen(null);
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
        if (EditorKeys.ERASE.isActiveAndMatches(code)) {
            brushRepeat.stop();
            model.toggleEraser();
            return;
        }
        if (EditorKeys.FILL.isActiveAndMatches(code)) { model.fillSelection(); return; }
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
        if (EditorKeys.CONTEXT.isActiveAndMatches(code)) {
            if (model.pending || model.editingPath()) return;
            int gx = x*width/mc.displayWidth, gy = height-1-y*height/mc.displayHeight;
            if (dialog != null && dialog.contains(gx,gy) || gy >= height-FloatingPanel.FOOTER) return;
            FloatingPanel panel = camera.looking ? null : desk.at(gx,gy);
            WorldContext next = panel == null ? WorldContext.create(this,x,y,(double)mc.displayWidth/width,this::closeDialog)
                    : panel.contextAt(gx,gy,this::closeDialog);
            if (next != null) {
                camera.endLook();
                brushRepeat.stop();
                if (dialog != null) closeDialog();
                showWindow(next);
            }
            return;
        }
        if (!camera.looking && !inView(x * width / mc.displayWidth, height - 1 - y * height / mc.displayHeight)) return;
        if (EditorKeys.lookMatches(code)) { if (!model.editingPath()) camera.beginLook(); return; }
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
            if (model.click(hit,false)) brushRepeat.start(Minecraft.getSystemTime());
            else brushRepeat.stop();
        } else if (model.placement != null) return;
        else if (EditorKeys.MATERIAL.isActiveAndMatches(code)) model.sample(EditorModel.Pick.MATERIAL, hit);
        else if (EditorKeys.MASK.isActiveAndMatches(code)) model.sample(EditorModel.Pick.MASK, hit);
        else if (EditorKeys.HEIGHT.isActiveAndMatches(code)) model.sample(EditorModel.Pick.HEIGHT, hit);
    }

    @Override public void onGuiClosed() {
        inventoryOnRelease = null;
        if (picker != null) return;
        worldOverlay.close();
        worldOverlay.handles.cancel();
        model.cancelPathDrag();
        brushRepeat.stop();
        if (dialog != null) {
            dialog = null;
            Keyboard.enableRepeatEvents(previousRepeat);
        }
        if (camera != null) camera.detach();
        if (connection != null && mc.getConnection() == connection)
            EditorChannel.request(new EditRequest(EditRequest.Action.CLOSE, model.token));
        desk.save();
        model.leaveTemporaryEraser();
        model.preferences.saveWorkspace(model);
    }
}
