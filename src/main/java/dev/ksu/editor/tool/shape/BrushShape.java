package dev.ksu.editor.tool.shape;

import dev.ksu.editor.tool.Box;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.ToolSettings;
import java.util.Locale;
import net.minecraft.util.math.BlockPos;

public enum BrushShape {
    SPHERE, CUBE, CYLINDER, SQUARE;

    public static final ToolParameter.Choice PARAMETER = new ToolParameter.Choice("shape", "default",
            "default", "sphere", "cube", "cylinder", "square");

    public static BrushShape of(ToolSettings settings) {
        String value = settings.get(PARAMETER);
        if (!"default".equals(value)) return valueOf(value.toUpperCase(Locale.ROOT));
        if (settings.tool == Tool.SELECT) return CUBE;
        if (settings.tool == Tool.LINE && !settings.tool.path.editsNodes(settings)) return SPHERE;
        return CYLINDER;
    }

    public Box selection(BlockPos a, BlockPos b) {
        if (this == SQUARE) b = new BlockPos(b.getX(), a.getY(), b.getZ());
        return new Box(a, b, this, 1);
    }

    public ShapeVolume stamp(BlockPos p, int width, int height, int depth) {
        long low = -(width - 1L) / 2, high = width / 2;
        long bottom = -((long) depth), top = height - 1L;
        if (this == CUBE || this == SPHERE) {
            bottom += low;
            top += high;
        } else if (this == SQUARE) {
            bottom = top = height > 0 ? 0 : -1;
        }
        return volume(p, low, high, bottom, top);
    }

    public ShapeVolume quick(BlockPos p, int diameter) {
        long low = -(diameter - 1L) / 2, high = diameter / 2;
        return volume(p, low, high, this == SQUARE ? 0 : low, this == SQUARE ? 0 : high);
    }

    public ShapeVolume terrain(BlockPos p, int radius) {
        long vertical = this == SQUARE ? 0 : radius;
        return volume(p, -radius, radius, -vertical, vertical);
    }

    public ShapeVolume footprint(BlockPos p, int radius) { return volume(p, -radius, radius, 0, 0); }

    private ShapeVolume volume(BlockPos p, long low, long high, long bottom, long top) {
        return new ShapeVolume(this, 1, p.getX() + low, p.getY() + bottom, p.getZ() + low,
                p.getX() + high, p.getY() + top, p.getZ() + high);
    }
}
