package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import java.util.EnumMap;
import java.util.function.Consumer;

/** Optional tool-owned commands below the standard parameter rows. */
abstract class ClientToolControls {
    private static final EnumMap<Tool, ClientToolControls> TOOLS = new EnumMap<>(Tool.class);
    static {
        PathControls paths = new PathControls();
        for (Tool tool : Tool.values()) if (tool.path != null) TOOLS.put(tool, paths);
    }

    static ClientToolControls active(EditorModel model) {
        if (model.placement != null || model.tool.path != null && !model.pathActive()) return null;
        return TOOLS.get(model.tool);
    }

    abstract void populate(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog);
    abstract long revision(EditorModel model);
}
