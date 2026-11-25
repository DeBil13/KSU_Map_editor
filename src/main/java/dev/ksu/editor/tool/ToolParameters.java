package dev.ksu.editor.tool;

import dev.ksu.editor.tool.ToolParameter.*;
import net.minecraft.util.math.BlockPos;

/** Reusable declarations. Tool specifies which ones belong to each instrument. */
public final class ToolParameters {
    public static final IntRange RADIUS = new IntRange("radius", 1, 3);
    public static final IntRange STEP = new IntRange("step", 1, 1);
    public static final IntRange DIAMETER = new IntRange("diameter", 1, 1);
    public static final Toggle FILL_ONLY = new Toggle("fill_only", false);
    public static final Toggle ADJACENT = new Toggle("adjacent", true);

    public static final String FIXED = "fixed", CURSOR = "cursor";
    public static final Choice HEIGHT_SOURCE = new Choice("height_source", FIXED, FIXED, CURSOR);
    public static final IntRange HEIGHT = new IntRange("height", 0, 255, null) {
        @Override public boolean visible(ToolSettings settings) { return FIXED.equals(settings.get(HEIGHT_SOURCE)); }
        @Override public Integer suggested(BlockPos eye) { return clamp(eye.getY()); }
    };

    private ToolParameters() {}
}
