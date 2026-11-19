package dev.ksu.editor.tool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import static dev.ksu.editor.tool.ToolParameters.*;

public enum Tool {
    SELECT("select", true, false, null),
    RAISE("raise", false, true, RADIUS, STEP),
    LOWER("lower", false, true, RADIUS, STEP),
    LEVEL("level", false, true, RADIUS, HEIGHT_SOURCE, HEIGHT),
    LINE("line", true, false, DIAMETER, ADJACENT);

    public final String id;
    public final boolean twoPoints, brush;
    public final ToolParameter.IntRange wheel;
    public final List<ToolParameter<?>> parameters;

    /** The wheel-controlled size, when present, is also the first row in the inspector. */
    Tool(String id, boolean twoPoints, boolean brush, ToolParameter.IntRange wheel, ToolParameter<?>... rest) {
        this.id = id;
        this.twoPoints = twoPoints;
        this.brush = brush;
        this.wheel = wheel;
        List<ToolParameter<?>> fields = new ArrayList<>();
        if (wheel != null) fields.add(wheel);
        Collections.addAll(fields, rest);
        parameters = Collections.unmodifiableList(fields);
    }

    public String key() { return "ksu.tool." + id; }
}
