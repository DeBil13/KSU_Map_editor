package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.BrushShape;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashSet;
import java.util.Set;
import static dev.ksu.editor.tool.ToolParameters.*;

public enum Tool {
    SELECT("select", true, false, null),
    RAISE("raise", false, true, RADIUS, STEP),
    LOWER("lower", false, true, RADIUS, STEP),
    LEVEL("level", false, true, RADIUS, HEIGHT_SOURCE, HEIGHT),
    LINE("line", true, LineStroke.INSTANCE, LineStroke.OPTIONS),
    PEN("pen", false, PenStroke.INSTANCE, PenStroke.OPTIONS);

    public final String id;
    public final PathTool path;
    public final boolean twoPoints, brush;
    public final ToolParameter.IntRange wheel;
    public final List<ToolParameter<?>> parameters;

    /** The wheel-controlled size, when present, is also the first row in the inspector. */
    Tool(String id, boolean twoPoints, boolean brush, ToolParameter.IntRange wheel, ToolParameter<?>... rest) {
        this(id, twoPoints, brush, null, wheel, rest);
    }

    Tool(String id, boolean twoPoints, PathTool path, ToolParameter<?>... rest) {
        this(id, twoPoints, false, path, path.width, rest);
    }

    Tool(String id, boolean twoPoints, boolean brush, PathTool path, ToolParameter.IntRange wheel, ToolParameter<?>[] rest) {
        this.path = path;
        this.id = id;
        this.twoPoints = twoPoints;
        this.brush = brush;
        this.wheel = wheel;
        List<ToolParameter<?>> fields = new ArrayList<>();
        if (wheel != null) fields.add(wheel);
        Collections.addAll(fields, rest);
        fields.add(BrushShape.PARAMETER);
        fields.add(FILL_ONLY);
        Set<String> ids = new HashSet<>();
        for (ToolParameter<?> field : fields)
            if (!ids.add(field.id)) throw new IllegalArgumentException("Duplicate parameter " + id + "." + field.id);
        parameters = Collections.unmodifiableList(fields);
    }

    public String key() { return "ksu.tool." + id; }
}
