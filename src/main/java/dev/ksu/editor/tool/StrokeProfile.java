package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.BezierPath.Knot;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.network.PacketBuffer;

/** Sections are attached to the authored knots. Intermediate Bézier vertices measure distance along the curve. */
public final class StrokeProfile {
    public final List<Vec3d> line;
    public final boolean closed;
    private final List<Integer> ends;
    private final List<int[]> sizes;

    private StrokeProfile(List<Vec3d> line, boolean closed, List<Integer> ends, List<int[]> sizes) {
        this.line = line;
        this.closed = closed;
        this.ends = ends;
        this.sizes = sizes;
    }

    public static StrokeProfile from(List<Knot> knots, boolean closed, ToolSettings s) {
        PathTool tool = s.tool.path;
        List<Integer> ends = new ArrayList<>();
        ends.add(0);
        List<Vec3d> line = tool.tangents ? BezierPath.flatten(knots, closed, ends) : tool.vertices(knots, closed);
        if (!tool.tangents) for (int i = 1; i < line.size(); i++) ends.add(i);
        List<int[]> sizes = new ArrayList<>();
        for (Knot k : knots) sizes.add(new int[]{k.width == null ? s.get(tool.width) : k.width,
                k.height == null ? s.get(tool.height) : k.height, k.depth == null ? s.get(tool.depth) : k.depth});
        if (closed) sizes.add(sizes.get(0));
        return new StrokeProfile(line, closed, ends, sizes);
    }

    public void write(PacketBuffer out) {
        out.writeBoolean(closed);
        out.writeVarInt(line.size());
        int section = 0;
        for (int i = 0; i < line.size(); i++) {
            Vec3d p = line.get(i);
            out.writeDouble(p.x).writeDouble(p.y).writeDouble(p.z);
            boolean knot = section < ends.size() && ends.get(section) == i;
            out.writeBoolean(knot);
            if (knot) for (int size : sizes.get(section++)) out.writeInt(size);
        }
    }

    public static StrokeProfile read(PacketBuffer in, Tool tool, Limits limits) {
        boolean closed = in.readBoolean();
        int count = in.readVarInt();
        if (count < 2 || count > in.readableBytes() / 25 || limits.exceeds(Limits.PROFILE, count))
            throw new IllegalArgumentException("profile vertices");
        List<Vec3d> line = new ArrayList<>(count);
        List<Integer> ends = new ArrayList<>();
        List<int[]> sizes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Vec3d p = new Vec3d(in.readDouble(), in.readDouble(), in.readDouble());
            if (!PathTool.inWorld(p)) throw new IllegalArgumentException("profile coordinate");
            line.add(p);
            if (in.readBoolean()) {
                ends.add(i);
                sizes.add(new int[]{in.readInt(), in.readInt(), in.readInt()});
            } else if (i == 0 || i == count - 1 || tool == Tool.LINE) throw new IllegalArgumentException("missing section");
        }
        if (closed && (ends.size() < 4 || !line.get(0).equals(line.get(count-1))
                || !Arrays.equals(sizes.get(0), sizes.get(sizes.size()-1)))) throw new IllegalArgumentException("profile closure");
        return new StrokeProfile(line, closed, ends, sizes);
    }

    private static int mix(int a, int b, double t) { return (int) Math.round(a + (b - (double)a) * t); }

    public void visit(ToolSettings s, Limits limits, Box clip, Consumer<BlockPos> center, Consumer<BlockPos> block) {
        PathTool tool = s.tool.path;
        if (limits.exceeds(Limits.PROFILE, line.size())) throw new PathTool.Rejected(PathTool.Problem.LIMIT);
        tool.checkNodeCount(ends.size() - (closed ? 1 : 0), limits);
        tool.validatePath(line, limits);
        boolean empty = true;
        for (int[] v : sizes) {
            if (v[0] < 1 || v[1] < 0 || v[2] < 0 || v[0] > limits.maximum(s.tool, tool.width)
                    || v[1] > limits.maximum(s.tool, tool.height) || v[2] > limits.maximum(s.tool, tool.depth))
                throw new PathTool.Rejected(PathTool.Problem.LIMIT);
            if (v[1] > 0 || v[2] > 0) empty = false;
        }
        if (empty) throw new PathTool.Rejected(PathTool.Problem.EMPTY);
        for (Vec3d p : line) if (!PathTool.inWorld(p)) throw new PathTool.Rejected(PathTool.Problem.RANGE);
        Set<BlockPos> seen = new HashSet<>();
        PathTool.Sweep sweep = new PathTool.Sweep(clip, limits, BrushShape.of(s), block);
        long maximum = tool.centerLimit(limits);
        if (line.size() == 1) {
            int[] section = sizes.get(0);
            BlockPos cell = new BlockPos(line.get(0));
            center.accept(cell);
            sweep.add(cell, section[0], section[1], section[2]);
        }
        for (int knot = 1; knot < ends.size(); knot++) {
            int first = ends.get(knot - 1), last = ends.get(knot);
            double length = 0, travelled = 0;
            for (int i = first; i < last; i++) length += line.get(i).distanceTo(line.get(i + 1));
            int[] start = sizes.get(knot - 1), end = sizes.get(knot);
            for (int i = first; i < last; i++) {
                Vec3d p = line.get(i), q = line.get(i + 1), delta = q.subtract(p);
                double segment = delta.length();
                double span = Math.max(Math.abs(delta.x), Math.max(Math.abs(delta.y), Math.abs(delta.z)));
                if (maximum > 0 && span > maximum) throw new PathTool.Rejected(PathTool.Problem.LIMIT);
                long steps = Math.max(1L, (long) Math.ceil(2 * span));
                for (long j = 0; j <= steps; j++) {
                    double u = (double) j / steps;
                    BlockPos cell = new BlockPos(j == steps ? q : p.add(delta.scale(u)));
                    if (seen.add(cell)) {
                        if (maximum > 0 && seen.size() > maximum) throw new PathTool.Rejected(PathTool.Problem.LIMIT);
                        center.accept(cell);
                    }
                    double t = length == 0 ? u : Math.min(1, (travelled + segment * u) / length);
                    sweep.add(cell, mix(start[0], end[0], t), mix(start[1], end[1], t), mix(start[2], end[2], t));
                }
                travelled += segment;
            }
        }
    }
}
