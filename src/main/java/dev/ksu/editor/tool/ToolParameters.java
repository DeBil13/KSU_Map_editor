package dev.ksu.editor.tool;

import dev.ksu.editor.tool.ToolParameter.*;
import net.minecraft.util.math.BlockPos;

/** Reusable declarations. Tool specifies which ones belong to each instrument. */
public final class ToolParameters {
    public static final IntRange RADIUS = new IntRange("radius", 1, Limits.MAX_RADIUS, 3);
    public static final IntRange STEP = new IntRange("step", 1, Limits.MAX_STEP, 1);
    public static final IntRange DIAMETER = new IntRange("diameter", 1, Limits.MAX_DIAMETER, 1);
    public static final IntRange PEN_WIDTH = new IntRange("pen_width", 1, Limits.MAX_DIAMETER, 1);
    public static final IntRange PEN_HEIGHT = new IntRange("pen_height", 1, 256, 1);
    public static final String LINKED = "linked", FREE = "free";
    public static final Choice PEN_HANDLES = new Choice("pen_handles", LINKED, LINKED, FREE);
    public static final Toggle ADJACENT = new Toggle("adjacent", true);

    public static final String FIXED = "fixed", CURSOR = "cursor";
    public static final Choice HEIGHT_SOURCE = new Choice("height_source", FIXED, FIXED, CURSOR);
    public static final IntRange HEIGHT = new IntRange("height", 0, 255, null) {
        @Override public boolean visible(ToolSettings settings) { return FIXED.equals(settings.get(HEIGHT_SOURCE)); }
        @Override public Integer suggested(BlockPos eye) { return clamp(eye.getY()); }
    };

    private ToolParameters() {}
}
