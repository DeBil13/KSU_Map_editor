package dev.ksu.editor.client;

import dev.ksu.editor.client.EditorModel.Pick;
import dev.ksu.editor.network.EditRequest.Action;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import dev.ksu.editor.structure.StructureAction;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.Tool;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.common.Loader;

final class EditorDesk {
    private final Configuration layout;
    private final FloatingPanel tools, options, mask, target, palette, active, operations, manager;
    private final List<FloatingPanel> managed;
    private final Consumer<EditorDialog.Mode> dialog;
    private final List<FloatingPanel> windows = new ArrayList<>();
    private final EditorModel model;
    private final Consumer<Pick> inventory;
    private final WorldOverlay overlay;
    private final Consumer<ToolParameter.IntRange> editNumber;
    private ToolSettings displayedSettings;
    private long displayedControls;
    private long displayedRevision;
    boolean visible = true;
    private FloatingPanel dragging;
    private boolean resizing;
    private int maskPage;
    private int offsetX, offsetY, viewW, viewH;

    EditorDesk(EditorModel model, WorldOverlay overlay, Consumer<Pick> inventory, Consumer<ToolParameter.IntRange> editNumber, Consumer<EditorDialog.Mode> dialog) {
        this.dialog = dialog;
        this.editNumber = editNumber;
        this.model = model;
        this.overlay = overlay;
        this.inventory = inventory;
        layout = new Configuration(new File(Loader.instance().getConfigDir(), "ksu-editor-layout.cfg"));
        layout.load();
        tools = panel("tools", false, false);
        options = panel("options", true, false);
        mask = panel("mask", true, true);
        target = panel("target", true, false);
        palette = panel("palette", true, false);
        active = panel("active", true, false);
        operations = panel("operations", false, false);
        managed = new ArrayList<>(windows);
        manager = panel("windows", true, false);
        windows.sort(java.util.Comparator.comparing(p -> p.floating));
    }

    private FloatingPanel panel(String id, boolean right, boolean folded) {
        int width = id.equals("tools") ? 29 : id.equals("options") ? 116 : 91;
        FloatingPanel p = new FloatingPanel(id, width, right, folded, layout);
        windows.add(p);
        return p;
    }

    static String tr(String key, Object... args) { return I18n.format(key, args); }

    void refresh(int width, int height) {
        viewW = width;
        viewH = height;
        tools.begin(tr("ksu.ui.tools"));
        for (Tool t : Tool.values()) {
            String tip = tr("ksu.desc." + t.id) + "  [" + EditorKeys.TOOLS.get(t).getDisplayName() + "]";
            tools.tile("tools/" + t.id, ItemStack.EMPTY, tip, model.tool == t, () -> model.choose(t));
        }

        refreshOptions();

        String mode = tr("ksu.mask." + model.mask.name().toLowerCase(Locale.ROOT));
        String summary = mask.folded && model.mask != Mask.OFF ? " · " + tr(model.mask == Mask.ONLY
                ? "ksu.mask.short.only" : "ksu.mask.short.except") : "";
        mask.begin(tr("ksu.ui.mask") + summary);
        mask.row(mode, "actions/mask", ItemStack.EMPTY, tr("ksu.ui.maskTip"), model.mask != Mask.OFF,
                () -> model.mask = model.mask.next());
        mask.row(tr("ksu.mask.blocks", model.maskBlocks.size()), "actions/mask", ItemStack.EMPTY,
                tr("ksu.ui.pickMask"), false, () -> inventory.accept(Pick.MASK));
        mask.tile("actions/air", ItemStack.EMPTY, tr("ksu.ui.airTip"), model.maskBlocks.contains(0),
                () -> model.useBlock(Pick.MASK, Blocks.AIR.getDefaultState()));
        int perPage = Math.max(1, (mask.w - 4) / 15 * 2 - 1);
        int count = model.maskBlocks.size() - (model.maskBlocks.contains(0) ? 1 : 0);
        int pages = Math.max(1, (count + perPage - 1) / perPage);
        maskPage = Math.min(maskPage, pages - 1);
        int index = 0;
        for (int id : model.maskBlocks) {
            if (id == 0) continue;
            if (index >= (maskPage + 1) * perPage) break;
            if (index++ < maskPage * perPage) continue;
            Block block = Block.getBlockById(id);
            mask.tile(null, EditorArt.stack(block.getDefaultState()),
                    tr("ksu.mask.remove", block.getLocalizedName()), true,
                    () -> model.useBlock(Pick.MASK, block.getDefaultState()));
        }

        if (pages > 1) mask.row((maskPage + 1) + " / " + pages, "actions/next", ItemStack.EMPTY,
                tr("ksu.mask.nextPage"), false, () -> maskPage = (maskPage + 1) % pages);

        target.begin(tr("ksu.ui.target"));
        BlockPos pos = overlay.inspected;
        if (pos == null) target.row("—", null, ItemStack.EMPTY, "", false, null);
        else {
            IBlockState state = Minecraft.getMinecraft().world.getBlockState(pos);
            String coords = pos.getX() + "  " + pos.getY() + "  " + pos.getZ();
            target.row(coords, null, EditorArt.stack(state), EditorModel.stateName(state) + " · " + coords, false, null);
        }

        palette.begin(tr("ksu.ui.palette"));
        List<IBlockState> recent = model.preferences.recent();
        for (IBlockState state : recent) {
            if (!model.limits.blocks.material(state)) continue;
            palette.tile(null, EditorArt.stack(state), tr("ksu.ui.reuse", EditorModel.stateName(state)),
                    model.material == state, () -> model.useBlock(Pick.MATERIAL, state));
            palette.context(close -> WorldContext.material(model,state,close));
        }
        // Keep a visible strip of inventory slots even on a fresh installation.
        for (int i = recent.size(); i < Math.min(5, (palette.w - 4) / 15); i++)
            palette.tile(null, ItemStack.EMPTY, tr("ksu.ui.emptyPalette"), false, null);

        active.begin(tr("ksu.ui.active"));
        String materialTip = tr("ksu.ui.pickMaterial", EditorModel.stateName(model.material), EditorKeys.INVENTORY.getDisplayName());
        active.row(EditorModel.stateName(model.material), null, EditorArt.stack(model.material), materialTip, false,
                () -> inventory.accept(Pick.MATERIAL));

        structureTools();
        manager.begin(tr("ksu.ui.windows"));
        Minecraft mc = Minecraft.getMinecraft();
        String scale = tr("ksu.ui.scale",model.preferences.scale(mc.displayWidth,mc.displayHeight));
        manager.row(scale,"actions/next",ItemStack.EMPTY,scale,false,() -> model.preferences.cycleScale(mc.displayWidth,mc.displayHeight));
        for (FloatingPanel p : managed) {
            manager.row(tr("ksu.ui." + p.id), p.open ? "actions/confirm" : "actions/closed", ItemStack.EMPTY,
                    tr(p.open ? "ksu.window.hide" : "ksu.window.show", tr("ksu.ui." + p.id)), p.open, () -> {
                        p.open = !p.open;
                        if (p.open) front(p);
                    });
        }
        int left = dock(tools, false, FloatingPanel.MARGIN);
        left = dock(operations,false,left);
        left = dock(mask,false,left);
        dock(target,false,left);
        int right = dock(options,true,FloatingPanel.MARGIN);
        right = dock(active,true,right);
        dock(palette,true,right);
        dock(manager, true, viewH - FloatingPanel.FOOTER);
    }

    private void refreshOptions() {
        ToolSettings settings = model.settings();
        displayedSettings = settings;
        displayedRevision = settings.revision();
        options.begin(tr(model.tool.key()));
        if (model.tool == Tool.SELECT) options.tile("actions/panels",ItemStack.EMPTY,tr("ksu.ui.operations"),operations.open,
                () -> toggleWindow(operations));
        options.tile("actions/mask",ItemStack.EMPTY,tr("ksu.ui.mask")+" · "+model.maskBlocks.size(),model.mask != Mask.OFF,
                () -> toggleWindow(mask));
        options.tile(null,EditorArt.stack(model.material),tr("ksu.ui.pickMaterial",EditorModel.stateName(model.material),
                EditorKeys.INVENTORY.getDisplayName()),false,() -> inventory.accept(Pick.MATERIAL));
        ClientToolControls controls = ClientToolControls.active(model);
        if (controls != null) controls.header(options, model, dialog);
        for (ToolParameter<?> p : settings.tool.parameters) {
            if (!p.visible(settings) || controls != null && !controls.shows(p, model)) continue;
            if (settings.tool.path != null && settings.tool.path.editsNodes(settings) && settings.tool.path.isSectionParameter(p)) continue;
            String tip = tr(p.key() + ".tip");
            if (p instanceof ToolParameter.IntRange) {
                ToolParameter.IntRange number = (ToolParameter.IntRange) p;
                Integer value = settings.get(number);
                options.stepper(tr(p.key()), value == null ? "—" : value.toString(), () -> editNumber.accept(number),
                        value != null && value > number.min ? () -> settings.adjust(number, -NumberButtons.step()) : null,
                        value == null || value < settings.maximum(number) ? () -> settings.adjust(number, NumberButtons.step()) : null, tip);
            } else if (p instanceof ToolParameter.Toggle) {
                ToolParameter.Toggle toggle = (ToolParameter.Toggle) p;
                boolean value = settings.get(toggle);
                options.row(tr(p.key() + "." + value), value ? "actions/confirm" : "actions/closed",
                        ItemStack.EMPTY, tip, value, () -> model.setParameter(toggle, !value));
            } else if (p instanceof ToolParameter.Choice) {
                ToolParameter.Choice choice = (ToolParameter.Choice) p;
                String value = settings.get(choice);
                options.row(tr(p.key() + "." + value), "actions/next", ItemStack.EMPTY, tip, false,
                        () -> model.setParameter(choice, choice.next(value)));
            }
        }
        if (controls != null) controls.populate(options, model, dialog);
        displayedControls = controls == null ? -1 : controls.revision(model);
        // The clip applies to every tool independently of its settings.
        if (model.selection != null) options.row(model.selection.dimensions(), "actions/clear", ItemStack.EMPTY,
                tr("ksu.ui.clearTip"), false, () -> model.action(Action.CLEAR));
        else if (settings.tool.parameters.isEmpty()) options.row(tr("ksu.ui.noSelection"), null, ItemStack.EMPTY,
                tr("ksu.ui.selectionTip"), false, null);
    }

    void toggleManager() {
        manager.open = !visible || !manager.open;
        visible = true;
        if (manager.open) { manager.folded = false; front(manager); }
        refresh(viewW, viewH);
    }

    private void toggleWindow(FloatingPanel panel) {
        panel.open = !panel.open;
        if (panel.open) { panel.folded = false; front(panel); }
    }

    boolean scroll(int x,int y,int direction) {
        FloatingPanel p = at(x,y);
        if (p == null) return false;
        p.scroll(direction);
        return true;
    }

    void showInspector() {
        options.open = visible = true;
        options.folded = false;
        front(options);
    }

    void showOperations() {
        visible = operations.open = true;
        operations.folded = false;
        front(operations);
    }

    private void front(FloatingPanel p) {
        windows.remove(p);
        windows.add(p);
    }

    private void structureTools() {
        Placement preview = model.placement;
        operations.begin(preview == null ? tr("ksu.ui.operations") : tr("ksu.stage." + preview.kind.name().toLowerCase(Locale.ROOT)));
        boolean selected = model.selection != null;
        if (preview == null) {
            tile("bounds", true, () -> dialog.accept(EditorDialog.Mode.BOUNDS));
            if (selected) operations.tile("actions/axis", ItemStack.EMPTY, tr("ksu.dialog.center"), false,
                    () -> dialog.accept(EditorDialog.Mode.CENTER));
            command("copy", selected, StructureAction.COPY);
            command("cut", selected, StructureAction.CUT);
            command("paste", model.hasClipboard, StructureAction.PASTE);
            command("transform", selected, StructureAction.TRANSFORM);
            command("delete", selected, StructureAction.DELETE);
            tile("import", true, () -> dialog.accept(EditorDialog.Mode.OPEN));
            command("export", selected, StructureAction.EXPORT);
            return;
        }
        if (preview.canMove()) {
            operations.row(tr("ksu.param.fill_only." + model.structureFillOnly()), "actions/next", ItemStack.EMPTY,
                    tr("ksu.param.fill_only.tip"), model.structureFillOnly(), model::toggleStructureFill);
            if (!preview.kind.usesSource()) {
                ToolSettings select = model.preferences.settings(Tool.SELECT);
                ToolParameter.Toggle air = dev.ksu.editor.tool.ToolParameters.INCLUDE_AIR;
                boolean value = select.get(air);
                operations.row(tr(air.key()+"."+value),value ? "actions/confirm" : "actions/closed",ItemStack.EMPTY,
                        tr(air.key()+".tip"),value,() -> select.set(air,!value));
            }
            String axis = "XYZ".substring(preview.axis, preview.axis + 1);
            operations.row(tr("ksu.preview.axis", axis), "actions/axis", ItemStack.EMPTY, tr("ksu.preview.axisTip"),
                    false, () -> preview.axis = (preview.axis + 1) % 3);
            BlockPos center = preview.center();
            String coords = center.getX() + " " + center.getY() + " " + center.getZ();
            operations.row(coords, "actions/bounds", ItemStack.EMPTY, tr("ksu.preview.positionTip", coords),
                    false, () -> dialog.accept(EditorDialog.Mode.POSITION));
            tile("left", true, () -> model.orient(preview.orientation.rotate(preview.axis, -1)));
            tile("right", true, () -> model.orient(preview.orientation.rotate(preview.axis, 1)));
            tile("reverse", true, () -> model.orient(preview.orientation.rotate(preview.axis, 2)));
            tile("mirror", true, () -> model.orient(preview.orientation.mirror(preview.axis)));
        }
        command("confirm", true, StructureAction.CONFIRM);
        command("cancel", true, StructureAction.CANCEL);
        int skipped = preview.shape.skippedCount();
        if (skipped > 0) operations.row(tr("ksu.preview.skipped", skipped), null, ItemStack.EMPTY,
                tr("ksu.files.blocksOnlyTip"), false, null);
    }

    private void command(String icon, boolean available, StructureAction action) {
        tile(icon, available, () -> model.structure(action, null));
    }

    private void tile(String icon, boolean available, Runnable action) {
        operations.tile("actions/" + icon, ItemStack.EMPTY, tr("ksu.op." + icon), false,
                available && !model.pending ? action : null);
    }

    private int dock(FloatingPanel panel, boolean right, int y) {
        if (!panel.open) return y;
        panel.layout(viewW, viewH, right, y);
        return panel.floating ? y : y + panel.h + 2;
    }

    FloatingPanel at(int x, int y) {
        // Keyboard, wheel and world picks can change the active rows between two GUI ticks.
        ToolSettings activeSettings = model.settings();
        ClientToolControls controls = ClientToolControls.active(model);
        long controlsRevision = controls == null ? -1 : controls.revision(model);
        if (viewW > 0 && (activeSettings != displayedSettings || activeSettings.revision() != displayedRevision
                || controlsRevision != displayedControls))
            refresh(viewW, viewH);
        if (visible) for (int i = windows.size() - 1; i >= 0; i--) {
            FloatingPanel p = windows.get(i);
            if (p.open && p.contains(x, y)) return p;
        }
        return null;
    }

    boolean press(int x, int y) {
        FloatingPanel p = at(x, y);
        if (p == null) return false;
        front(p);
        if (y < p.y + FloatingPanel.HEADER && x >= p.x + p.w - 11) p.open = false;
        else if (y < p.y + FloatingPanel.HEADER && x >= p.x + p.w - 22) p.folded = !p.folded;
        else if (y < p.y + FloatingPanel.HEADER || p.isEdge(x, y)) {
            dragging = p;
            resizing = p.isEdge(x, y);
            offsetX = x - p.x;
            offsetY = y - p.y;
        } else p.clickCell(x, y);
        refresh(viewW, viewH);
        return true;
    }

    void drag(int x, int y) {
        if (dragging == null) return;
        if (resizing) {
            int left = dragging.x, top = dragging.y;
            dragging.w = MathHelper.clamp(x - left + 2, dragging.minimumWidth(),
                    Math.min(FloatingPanel.MAX_WIDTH, viewW - 2 * FloatingPanel.MARGIN));
            dragging.move(left, top, viewW, viewH);
        } else dragging.move(x - offsetX, y - offsetY, viewW, viewH);
        refresh(viewW, viewH);
    }

    void release() { dragging = null; }

    String draw(int x, int y) {
        if (!visible) return "";
        FloatingPanel hover = at(x, y);
        for (FloatingPanel w : windows) if (w.open) w.draw(x, y, w == hover);
        return hover == null || dragging != null ? "" : hover.tooltip(x, y);
    }

    void save() {
        for (FloatingPanel p : windows) p.save(layout);
        if (layout.hasChanged()) layout.save();
    }
}
