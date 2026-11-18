package dev.ksu.editor.client;

import dev.ksu.editor.network.EditRequest.Action;
import dev.ksu.editor.tool.*;
import java.io.File;
import java.util.*;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.fml.common.Loader;

final class EditorDesk {
    private final Configuration layout;
    private final FloatingPanel tools, options, mask;
    private final List<FloatingPanel> windows;
    private final EditorModel model;
    boolean visible = true;
    private FloatingPanel dragging;
    private boolean resizing;
    private int offsetX, offsetY, viewW, viewH;

    EditorDesk(EditorModel model) {
        this.model = model;
        layout = new Configuration(new File(Loader.instance().getConfigDir(), "ksu-editor-layout.cfg"));
        layout.load();
        tools = new FloatingPanel("tools", 90, 0, 0, false, layout);
        options = new FloatingPanel("options", 112, 1, 0, false, layout);
        mask = new FloatingPanel("mask", 112, 1, 1, true, layout);
        windows = new ArrayList<>(Arrays.asList(tools, options, mask));
    }

    static String tr(String key, Object... args) { return I18n.format(key, args); }

    void refresh(int width, int height) {
        viewW = width;
        viewH = height;
        tools.begin(tr("ksu.ui.tools"));
        for (Tool t : Tool.values()) {
            String name = tr(t.key());
            tools.tool(t.id, name, name + "  [" + EditorKeys.TOOLS.get(t).getDisplayName() + "]",
                    model.tool == t, () -> model.choose(t));
        }
        tools.pair(tr("ksu.ui.undo"), tr("ksu.ui.redo"),
                model.undo == 0 ? null : () -> model.action(Action.UNDO),
                model.redo == 0 ? null : () -> model.action(Action.REDO),
                tr("ksu.ui.undo") + "  " + EditorKeys.UNDO.getDisplayName() + " (" + model.undo + ")",
                tr("ksu.ui.redo") + "  " + EditorKeys.REDO.getDisplayName() + " (" + model.redo + ")");

        options.begin(tr("ksu.ui.options"));
        switch (model.tool) {
            case SELECT:
                options.button(tr(model.anchor == null ? "ksu.hint.first" : "ksu.hint.second"), tr("ksu.ui.selectionTip"), false, null);
                break;
            case RAISE: case LOWER: case LEVEL:
                options.stepper(tr("ksu.ui.radius", model.radius), () -> model.resize(-1), () -> model.resize(1),
                        tr("ksu.ui.radiusTip"));
                if (model.tool == Tool.LEVEL) {
                    options.button(tr("ksu.ui.level", model.level == null ? "—" : model.level), tr("ksu.pick.height"),
                            model.pick == EditorModel.Pick.HEIGHT, () -> model.arm(EditorModel.Pick.HEIGHT));
                } else {
                    options.stepper(tr("ksu.ui.step", model.step),
                            () -> model.step = Math.max(1, model.step - 1),
                            () -> model.step = Math.min(Limits.MAX_STEP, model.step + 1), tr("ksu.ui.stepTip"));
                }
                break;
            case LINE:
                options.stepper(tr("ksu.ui.width", model.diameter), () -> model.resize(-1), () -> model.resize(1),
                        tr("ksu.ui.widthTip"));
                options.button(EditorModel.stateName(model.material), tr("ksu.pick.material"),
                        model.pick == EditorModel.Pick.MATERIAL, () -> model.arm(EditorModel.Pick.MATERIAL));
                options.button(tr(model.outside ? "ksu.ui.adjacent" : "ksu.ui.inside"), tr("ksu.ui.placementTip"),
                        false, () -> { model.outside = !model.outside; model.anchor = null; });
                break;
            default: break;
        }
        if (model.selection != null)
            options.button(tr("ksu.ui.clip", model.selection.dimensions()), tr("ksu.ui.clearTip"), true, () -> model.action(Action.CLEAR));
        else if (model.tool == Tool.SELECT)
            options.button(tr("ksu.ui.noSelection"), tr("ksu.ui.selectionTip"), false, null);

        String mode = tr("ksu.mask." + model.mask.name().toLowerCase(Locale.ROOT));
        mask.begin(tr("ksu.ui.mask") + (mask.folded ? " / " + mode : ""));
        mask.button(mode, tr("ksu.ui.maskTip"), model.mask != Mask.OFF, () -> model.mask = model.mask.next());
        mask.button(model.maskBlock.getLocalizedName(), tr("ksu.pick.mask"),
                model.pick == EditorModel.Pick.MASK, () -> model.arm(EditorModel.Pick.MASK));
        mask.button(tr("ksu.ui.air"), tr("ksu.ui.airTip"), false, () -> {
            model.maskBlock = Blocks.AIR;
            if (model.mask == Mask.OFF) model.mask = Mask.ONLY;
            model.pick = EditorModel.Pick.NONE;
        });
        for (FloatingPanel p : windows) p.layout(width, height);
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
        if (y < p.y + FloatingPanel.HEADER && x >= p.x + p.w - 16) {
            p.folded = !p.folded;
        } else if (y < p.y + FloatingPanel.HEADER || p.isEdge(x, y)) {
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
            dragging.w = MathHelper.clamp(x - left + 2, 78, Math.min(192, viewW - 8));
            dragging.move(left, top, viewW, viewH);
        } else dragging.move(x - offsetX, y - offsetY, viewW, viewH);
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
