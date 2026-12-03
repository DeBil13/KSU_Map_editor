package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.*;
import dev.ksu.editor.network.EditorReply;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class BrushShapeTest {
    private final BlockPos center = new BlockPos(-7, 38, 6);

    private static Set<BlockPos> voxels(ShapeVolume volume, Box clip) {
        Set<BlockPos> out = new HashSet<>();
        volume.columns(clip, (x, z, bottom, top) -> {
            for (long y = bottom; y <= top; y++) assertTrue(out.add(new BlockPos(x, (int)y, z)));
        });
        return out;
    }

    @Test public void quickLineStampsHaveFourDifferentShapes() {
        int[] counts = {81, 125, 105, 25};
        for (BrushShape shape : BrushShape.values()) {
            Set<BlockPos> stroke = new HashSet<>();
            Footprints.visitLine(center, center, 5, shape, null, stroke::add);
            assertEquals(counts[shape.ordinal()], stroke.size());
            assertEquals(voxels(shape.quick(center, 5), null), stroke);
        }
    }

    @Test public void everyToolRemembersItsOwnShapeAndLocalSectionsUseTheSameStamp() {
        for (Tool tool : Tool.values()) {
            ToolSettings s = new ToolSettings(tool);
            if (tool == Tool.BRUSH) {
                dev.ksu.editor.tool.ToolParameter.Choice form = dev.ksu.editor.tool.brush.BrushOptions.FORM;
                for (String value : form.choices) { s.set(form,value); assertEquals(value,s.snapshot().get(form)); }
                continue;
            }
            for (BrushShape shape : BrushShape.values()) {
                s.set(BrushShape.PARAMETER, shape.name().toLowerCase(Locale.ROOT));
                assertSame(shape, BrushShape.of(s.snapshot()));
                if (tool.path == null) continue;
                s.set(tool.path.width, 4);
                s.set(tool.path.height, 3);
                s.set(tool.path.depth, 2);
                Set<BlockPos> uniform = new HashSet<>(), local = new HashSet<>();
                tool.path.visitBlocks(Collections.singleton(center), s, null, Limits.UNLIMITED, uniform::add);
                BezierPath.Knot k = new BezierPath.Knot(new Vec3d(center)).section(4, 3, 2);
                StrokeProfile.from(Arrays.asList(k, k), false, s).visit(s, Limits.UNLIMITED, null, p -> {}, local::add);
                assertEquals(voxels(shape.stamp(center, 4, 3, 2), null), uniform);
                assertEquals(uniform, local);
            }
        }
    }

    @Test public void selectionMembershipMatchesClippingIncludingRotatedCylinders() {
        for (BrushShape shape : BrushShape.values()) for (int axis = 0; axis < 3; axis++) {
            Box box = new Box(center, center.add(4, 7, 5), shape, axis);
            Set<BlockPos> clipped = voxels(BrushShape.CUBE.quick(center, 24), box);
            for (BlockPos p : BlockPos.getAllInBox(center, center.add(4, 7, 5)))
                assertEquals(box.contains(p), clipped.contains(p));
            assertEquals(voxels(box.volume, null), clipped);
            EditorReply reply = new EditorReply(EditorReply.Result.SELECTED, 1, 0);
            reply.selection = box;
            ByteBuf packet = Unpooled.buffer();
            try {
                reply.toBytes(packet);
                EditorReply other = new EditorReply();
                other.fromBytes(packet);
                assertSame(shape, other.selection.volume.shape);
                assertEquals(axis, other.selection.volume.axis);
                assertEquals(clipped, voxels(other.selection.volume, null));
            } finally { packet.release(); }
        }
        assertEquals(center.getY(), BrushShape.SQUARE.selection(center, center.up(12)).max.getY());
    }

    @Test public void terrainSphereTapersAndSquareAffectsOnlyOneLayer() {
        for (BrushShape shape : BrushShape.values()) {
            ShapeVolume stamp = shape.terrain(center, 4);
            Map<BlockPos, Long> layers = new HashMap<>();
            stamp.columns(null, (x, z, low, high) -> layers.put(new BlockPos(x, center.getY(), z), high - center.getY() + 1));
            assertEquals((Long)(shape == BrushShape.SQUARE ? 1L : 5L), layers.get(center));
            assertEquals((Long)(shape == BrushShape.SPHERE ? 3L : shape == BrushShape.SQUARE ? 1L : 5L), layers.get(center.east(4)));
            assertEquals(shape == BrushShape.SQUARE || shape == BrushShape.CUBE, layers.containsKey(center.east(4).south(4)));
        }
    }
}
