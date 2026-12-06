package dev.ksu.editor.client;
import net.minecraft.util.math.RayTraceResult;

import dev.ksu.editor.tool.Tool;
import java.util.EnumMap;
import java.util.function.Consumer;
import dev.ksu.editor.tool.ToolParameter;
import net.minecraft.item.ItemStack;

/** Optional tool-owned commands below the standard parameter rows. */
abstract class ClientToolControls {
    private static final EnumMap<Tool, ClientToolControls> TOOLS = new EnumMap<>(Tool.class);
    static {
        TOOLS.put(Tool.SELECT,new SelectionControls());
        BrushControls brushes = new BrushControls();
        for (Tool tool : Tool.values()) if (tool.brush) TOOLS.put(tool,brushes);
        PathControls paths = new PathControls();
        for (Tool tool : Tool.values()) if (tool.path != null) TOOLS.put(tool, paths);
    }

    static ClientToolControls active(EditorModel model) {
        if (model.placement != null || model.tool.path != null && !model.pathActive()) return null;
        return TOOLS.get(model.tool);
    }

    boolean context(WorldContext menu,EditorScreen screen,int x,int y,double scale,RayTraceResult hit) { return false; }
    void blockActions(WorldContext menu,EditorModel model,RayTraceResult hit) {}
    void header(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog) {}
    boolean shows(ToolParameter<?> parameter, EditorModel model) { return true; }

    abstract void populate(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog);
    abstract long revision(EditorModel model);
}
