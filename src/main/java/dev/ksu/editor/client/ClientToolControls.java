package dev.ksu.editor.client;

import dev.ksu.editor.tool.Tool;
import java.util.EnumMap;

/** Optional tool-owned commands below the standard parameter rows. */
abstract class ClientToolControls {
    private static final EnumMap<Tool, ClientToolControls> TOOLS = new EnumMap<>(Tool.class);
    static { TOOLS.put(Tool.PEN, new PenControls()); }

    static ClientToolControls active(EditorModel model) {
        return model.placement == null ? TOOLS.get(model.tool) : null;
    }

    abstract void populate(FloatingPanel panel, EditorModel model);
    abstract long revision(EditorModel model);
}
