package dev.ksu.editor.tool;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditTransfer;
import dev.ksu.editor.tool.BezierPath.Knot;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class LineStrokeTest {
    private final LineStroke line = LineStroke.INSTANCE;
    private final Vec3d a = new Vec3d(-2.5, 12.5, .5), b = a.add(4, 0, 0), c = b.add(0, 0, 3);
    private final List<Knot> knots = Arrays.asList(new Knot(a), new Knot(b, new Vec3d(0,9,0), new Vec3d(0,9,0)), new Knot(c));

    @Test public void cornersAndIntersectionsStayStraightAndExtrudeOnlyOnce() {
        assertEquals(Arrays.asList(a,b,c), line.vertices(knots, false));
        assertEquals(Arrays.asList(a,b,c,a), line.vertices(knots, true));
        Set<BlockPos> centers = line.sample(line.vertices(knots, false), Limits.UNLIMITED, null);
        assertEquals(8, centers.size());
        assertFalse(centers.contains(new BlockPos(a).south()));
        ToolSettings s = new ToolSettings(Tool.LINE);
        s.set(LineStroke.HEIGHT, 0);
        s.set(LineStroke.DEPTH, 2);
        Set<BlockPos> blocks = new HashSet<>();
        line.visitBlocks(centers, s, null, Limits.UNLIMITED, p -> assertTrue(blocks.add(p)));
        assertEquals(16, blocks.size());
        assertTrue(blocks.stream().allMatch(p -> p.getY() == 10 || p.getY() == 11));
        assertFalse(line.tangents);
        assertTrue(LineStroke.HEIGHT.visible(s));
        s.set(LineStroke.MODE, "quick");
        assertFalse(LineStroke.HEIGHT.visible(s));
    }

    @Test public void lengthCountsAllSegmentsAndTheClosingEdge() {
        Limits max = new Limits(Collections.singletonMap(Limits.LINE, 7L));
        assertEquals(8, line.sample(line.vertices(knots, false), max, null).size());
        assertEquals(PathTool.Problem.LIMIT, assertThrows(PathTool.Rejected.class,
                () -> line.sample(line.vertices(knots, true), max, null)).reason);
        Limits penOnly = new Limits(Collections.singletonMap(Limits.CENTERS, 1L));
        assertEquals(8, line.sample(line.vertices(knots, false), penOnly, null).size());
    }

    @Test public void wirePreservesFractionalKnotsAndCountsTheClosingKnotOnce() {
        EditRequest request = new EditRequest(EditRequest.Action.APPLY, 7);
        request.settings = new ToolSettings(Tool.LINE);
        request.setLineGeometry(line.vertices(knots, true), true);
        assertEquals(EditTransfer.Kind.LINE, request.transferKind());
        ByteBuf wire = Unpooled.buffer();
        try {
            request.toBytes(wire);
            EditRequest decoded = new EditRequest();
            decoded.read(wire, new Limits(Collections.singletonMap(Limits.LINE_NODES, 3L)));
            assertNotNull(decoded.settings);
            assertEquals(request.linePath, decoded.linePath);
            assertTrue(decoded.lineClosed);
            wire.readerIndex(0);
            decoded.read(wire, new Limits(Collections.singletonMap(Limits.LINE_NODES, 2L)));
            assertNull(decoded.settings);
            wire.clear();
            request.settings.set(LineStroke.MODE, "quick");
            request.toBytes(wire);
            decoded.read(wire, Limits.UNLIMITED);
            assertNotNull(decoded.settings);
            assertTrue(decoded.linePath.isEmpty());
            assertNull(decoded.transferKind());
        } finally { wire.release(); }
    }
}
