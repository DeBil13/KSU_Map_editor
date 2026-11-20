package dev.ksu.editor.tool;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditTransfer;
import dev.ksu.editor.tool.BezierPath.Knot;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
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

    @Test public void fragmentedLineUsesTheLineNodeBudgetIndependentlyOfPenAndSelection() {
        List<Vec3d> vertices = new ArrayList<>();
        for (int i = 0; i < 1100; i++) vertices.add(a.add(i * .25, 0, 0));
        EditRequest r = new EditRequest(EditRequest.Action.APPLY, 11);
        r.settings = new ToolSettings(Tool.LINE);
        r.setLineGeometry(vertices, false);
        Map<String, Long> config = new HashMap<>();
        config.put(Limits.CENTERS, 1L);
        config.put(Limits.VOLUME, 1L);
        config.put(Limits.LINE_NODES, (long) vertices.size());
        Limits limits = new Limits(config);
        List<IMessage> frames = new ArrayList<>();
        EditTransfer.send(r, r.session, r.transferKind(), frames::add);
        assertTrue(frames.size() > 1);
        EditTransfer.Inbox inbox = new EditTransfer.Inbox();
        for (int i = 0; i < frames.size(); i++) {
            EditTransfer frame = (EditTransfer) frames.get(i);
            ByteBuf full = inbox.append(frame, limits);
            if (i < frames.size() - 1) { assertNull(full); continue; }
            try {
                EditRequest decoded = new EditRequest();
                decoded.read(full, limits);
                assertEquals(EditTransfer.Kind.LINE, decoded.transferKind());
                assertEquals(vertices, decoded.linePath);
                assertFalse(full.isReadable());
            } finally { full.release(); }
        }
        Limits small = new Limits(Collections.singletonMap(Limits.LINE_NODES, 2L));
        assertThrows(IllegalArgumentException.class, () -> inbox.append((EditTransfer) frames.get(0), small));
    }

    @Test public void unrecoverableCoordinatesAndMismatchedOriginsRejectTheRequest() {
        EditRequest request = new EditRequest(EditRequest.Action.APPLY, 19);
        request.settings = new ToolSettings(Tool.LINE);
        request.setLineGeometry(Arrays.asList(a, new Vec3d(0, Double.NaN, 0)), false);
        ByteBuf wire = Unpooled.buffer();
        try {
            request.toBytes(wire);
            EditRequest decoded = new EditRequest();
            decoded.read(wire, Limits.UNLIMITED);
            assertNull(decoded.settings);
            wire.clear();
            request.setLineGeometry(Arrays.asList(a, b), false);
            request.a = request.a.east();
            request.toBytes(wire);
            decoded.read(wire, Limits.UNLIMITED);
            assertNull(decoded.settings);
        } finally { wire.release(); }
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
