package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import java.util.EnumMap;
import java.util.function.Consumer;
import dev.ksu.editor.tool.ToolParameter;
import net.minecraft.item.ItemStack;

/** Optional tool-owned commands below the standard parameter rows. */
abstract class ClientToolControls {
    private static final EnumMap<Tool, ClientToolControls> TOOLS = new EnumMap<>(Tool.class);
    static {
        TOOLS.put(Tool.SELECT, new ClientToolControls() {
            void populate(FloatingPanel panel, EditorModel m, Consumer<EditorDialog.Mode> dialog) {
                panel.row(EditorDesk.tr(m.moveRegion ? "ksu.region.move" : "ksu.region.size"), "actions/axis",
                        ItemStack.EMPTY, EditorDesk.tr("ksu.region.tip", EditorKeys.EXTRUDE.getDisplayName()),
                        m.moveRegion, () -> m.moveRegion = !m.moveRegion);
            }
            long revision(EditorModel m) { return m.moveRegion ? 1 : 0; }
        });
        TOOLS.put(Tool.BRUSH, new BrushControls());
        PathControls paths = new PathControls();
        for (Tool tool : Tool.values()) if (tool.path != null) TOOLS.put(tool, paths);
    }

    static ClientToolControls active(EditorModel model) {
        if (model.placement != null || model.tool.path != null && !model.pathActive()) return null;
        return TOOLS.get(model.tool);
    }

    void header(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog) {}
    boolean shows(ToolParameter<?> parameter, EditorModel model) { return true; }

    abstract void populate(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog);
    abstract long revision(EditorModel model);
}
