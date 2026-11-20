package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import java.util.EnumMap;
import java.util.function.Consumer;

/** Optional tool-owned commands below the standard parameter rows. */
abstract class ClientToolControls {
    private static final EnumMap<Tool, ClientToolControls> TOOLS = new EnumMap<>(Tool.class);
    static { TOOLS.put(Tool.PEN, new PenControls()); }

    static ClientToolControls active(EditorModel model) {
        return model.placement == null ? TOOLS.get(model.tool) : null;
    }

    abstract void populate(FloatingPanel panel, EditorModel model, Consumer<EditorDialog.Mode> dialog);
    abstract long revision(EditorModel model);
}
