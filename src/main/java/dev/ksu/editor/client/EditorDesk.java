package dev.ksu.editor.client;

import dev.ksu.editor.client.EditorModel.Pick;
import dev.ksu.editor.network.EditRequest.Action;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.Tool;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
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
    private final FloatingPanel tools, options, mask, target, palette, active;
    private final List<FloatingPanel> windows = new ArrayList<>();
    private final EditorModel model;
    private final Consumer<Pick> inventory;
    private final WorldOverlay overlay;
    private final Runnable editHeight;
    boolean visible = true;
    private FloatingPanel dragging;
    private boolean resizing;
    private int offsetX, offsetY, viewW, viewH;

    EditorDesk(EditorModel model, WorldOverlay overlay, Consumer<Pick> inventory, Runnable editHeight) {
        this.editHeight = editHeight;
        this.model = model;
        this.overlay = overlay;
        this.inventory = inventory;
        layout = new Configuration(new File(Loader.instance().getConfigDir(), "ksu-editor-layout.cfg"));
        layout.load();
        tools = panel("tools", false, false);
        options = panel("options", false, false);
        mask = panel("mask", false, true);
        target = panel("target", true, false);
        palette = panel("palette", true, false);
        active = panel("active", true, false);
        windows.sort(java.util.Comparator.comparing(p -> p.floating));
    }

    private FloatingPanel panel(String id, boolean right, boolean folded) {
        FloatingPanel p = new FloatingPanel(id, right ? 88 : 82, right, folded, layout);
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

        options.begin(tr("ksu.ui.options"));
        switch (model.tool) {
            case SELECT:
                if (model.selection == null) options.row(tr("ksu.ui.noSelection"), null, ItemStack.EMPTY,
                        tr("ksu.ui.selectionTip"), false, null);
                break;
            case RAISE: case LOWER: case LEVEL:
                options.stepper(tr("ksu.ui.radius", model.radius), () -> model.resize(-1), () -> model.resize(1),
                        tr("ksu.ui.radiusTip"));
                if (model.tool == Tool.LEVEL) {
                    options.row(tr("ksu.ui.level", model.level == null ? "—" : model.level), "actions/height",
                            ItemStack.EMPTY, tr("ksu.ui.editHeight", EditorKeys.HEIGHT.getDisplayName()), false, editHeight);
                } else {
                    options.stepper(tr("ksu.ui.step", model.step), () -> model.step = Math.max(1, model.step - 1),
                            () -> model.step = Math.min(Limits.MAX_STEP, model.step + 1), tr("ksu.ui.stepTip"));
                }
                break;
            case LINE:
                options.stepper(tr("ksu.ui.width", model.diameter), () -> model.resize(-1), () -> model.resize(1),
                        tr("ksu.ui.widthTip"));
                options.row(tr(model.outside ? "ksu.ui.adjacent" : "ksu.ui.inside"), "actions/face", ItemStack.EMPTY,
                        tr("ksu.ui.placementTip"), false, () -> { model.outside = !model.outside; model.anchor = null; });
                break;
            default: break;
        }
        if (model.selection != null) options.row(model.selection.dimensions(), "actions/clear", ItemStack.EMPTY,
                tr("ksu.ui.clearTip"), false, () -> model.action(Action.CLEAR));

        String mode = tr("ksu.mask." + model.mask.name().toLowerCase(Locale.ROOT));
        String summary = mask.folded && model.mask != Mask.OFF ? " · " + tr(model.mask == Mask.ONLY
                ? "ksu.mask.short.only" : "ksu.mask.short.except") : "";
        mask.begin(tr("ksu.ui.mask") + summary);
        mask.row(mode, "actions/mask", ItemStack.EMPTY, tr("ksu.ui.maskTip"), model.mask != Mask.OFF,
                () -> model.mask = model.mask.next());
        mask.row(model.maskBlock.getLocalizedName(), model.maskBlock == Blocks.AIR ? "actions/air" : null,
                EditorArt.stack(model.maskBlock.getDefaultState()), tr("ksu.ui.pickMask"), false, () -> inventory.accept(Pick.MASK));
        mask.tile("actions/air", ItemStack.EMPTY, tr("ksu.ui.airTip"), model.maskBlock == Blocks.AIR,
                () -> model.useBlock(Pick.MASK, Blocks.AIR.getDefaultState()));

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
            palette.tile(null, EditorArt.stack(state), tr("ksu.ui.reuse", EditorModel.stateName(state)),
                    model.material == state, () -> model.useBlock(Pick.MATERIAL, state));
        }
        // Keep a visible strip of inventory slots even on a fresh installation.
        for (int i = recent.size(); i < Math.min(5, (palette.w - 4) / 15); i++)
            palette.tile(null, ItemStack.EMPTY, tr("ksu.ui.emptyPalette"), false, null);

        active.begin(tr("ksu.ui.active"));
        String materialTip = tr("ksu.ui.pickMaterial", EditorModel.stateName(model.material), EditorKeys.INVENTORY.getDisplayName());
        active.row(EditorModel.stateName(model.material), null, EditorArt.stack(model.material), materialTip, false,
                () -> inventory.accept(Pick.MATERIAL));

        int left = dock(tools, false, FloatingPanel.MARGIN);
        left = dock(options, false, left);
        dock(mask, false, left);
        int right = dock(target, true, FloatingPanel.MARGIN);
        right = dock(palette, true, right);
        dock(active, true, right);
    }

    private int dock(FloatingPanel panel, boolean right, int y) {
        panel.layout(viewW, viewH, right, y);
        return panel.floating ? y : y + panel.h + 2;
    }

    FloatingPanel at(int x, int y) {
        if (visible) for (int i = windows.size() - 1; i >= 0; i--) {
            FloatingPanel p = windows.get(i);
            if (p.contains(x, y)) return p;
        }
        return null;
    }

    boolean press(int x, int y) {
        FloatingPanel p = at(x, y);
        if (p == null) return false;
        windows.remove(p);
        windows.add(p);
        if (y < p.y + FloatingPanel.HEADER && x >= p.x + p.w - 12) p.folded = !p.folded;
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
            dragging.w = MathHelper.clamp(x - left + 2, FloatingPanel.MIN_WIDTH,
                    Math.min(FloatingPanel.MAX_WIDTH, viewW - 2 * FloatingPanel.MARGIN));
            dragging.move(left, top, viewW, viewH);
        } else dragging.move(x - offsetX, y - offsetY, viewW, viewH);
        refresh(viewW, viewH);
    }

    void release() { dragging = null; }

    String draw(int x, int y) {
        if (!visible) return "";
        FloatingPanel hover = at(x, y);
        for (FloatingPanel w : windows) w.draw(x, y, w == hover);
        return hover == null || dragging != null ? "" : hover.tooltip(x, y);
    }

    void save() {
        for (FloatingPanel p : windows) p.save(layout);
        if (layout.hasChanged()) layout.save();
    }
}
