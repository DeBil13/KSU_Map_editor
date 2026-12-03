package dev.ksu.editor.client;

import dev.ksu.editor.tool.BezierPath.Knot;
import dev.ksu.editor.tool.PathTool;
import dev.ksu.editor.tool.ToolParameter.IntRange;
import dev.ksu.editor.tool.ToolSettings;

enum ExtrusionHandle {
    WIDTH("width", 1, 0, 0x6fc9ff), HEIGHT("height", 0, -1, 0x83ed9b), DEPTH("depth", 0, 1, 0xffa771);

    final String id;
    final int dx, dy, color;

    ExtrusionHandle(String id, int dx, int dy, int color) {
        this.id = id;
        this.dx = dx;
        this.dy = dy;
        this.color = color;
    }

    IntRange parameter(PathTool path) {
        switch (this) {
            case WIDTH: return path.width;
            case HEIGHT: return path.height;
            default: return path.depth;
        }
    }

    int value(ToolSettings settings, Knot knot) {
        Integer override = null;
        if (knot != null) {
            switch (this) {
                case WIDTH: override = knot.width; break;
                case HEIGHT: override = knot.height; break;
                case DEPTH: override = knot.depth; break;
            }
        }
        return override == null ? settings.get(parameter(settings.tool.path)) : override;
    }

    Knot set(Knot knot, Integer value) {
        switch (this) {
            case WIDTH: return knot.section(value, knot.height, knot.depth);
            case HEIGHT: return knot.section(knot.width, value, knot.depth);
            default: return knot.section(knot.width, knot.height, value);
        }
    }
}
