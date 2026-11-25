package dev.ksu.editor.tool;

import dev.ksu.editor.network.EditRequest;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Set;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;
import static org.junit.Assert.*;
import static dev.ksu.editor.tool.ToolParameters.*;

public class EditorGeometryTest {
    @Test public void lineIncludesEndpointsAndIsReversibleInEveryOctant() {
        BlockPos a = new BlockPos(-6, 18, 4);
        for (int x : new int[]{-9, 0, 9}) for (int y : new int[]{-3, 0, 3}) for (int z : new int[]{-7, 0, 7}) {
            BlockPos b = a.add(x, y, z);
            Set<BlockPos> path = Footprints.line(a, b, 1);
            assertTrue(path.contains(a));
            assertTrue(path.contains(b));
            assertEquals(1 + Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))), path.size());
            assertEquals(path, Footprints.line(b, a, 1));
            BlockPos previous = null;
            for (BlockPos p : path) {
                if (previous != null) assertTrue(previous.distanceSq(p) <= 3);
                previous = p;
            }
        }
    }

    @Test public void evenAndOddDiametersHaveTheRequestedCrossSection() {
        for (int d = 1; d <= 13; d++) {
            Set<BlockPos> line = Footprints.line(BlockPos.ORIGIN, new BlockPos(5, 0, 0), d);
            assertEquals(d, line.stream().map(BlockPos::getY).distinct().count());
            assertEquals(d, line.stream().map(BlockPos::getZ).distinct().count());
        }
    }

    @Test public void lineLengthFollowsServerPolicyAndUsesWideArithmetic() {
        BlockPos end = new BlockPos(100000, 0, 0);
        Limits rules = new Limits(java.util.Collections.singletonMap(Limits.LINE, 100000L));
        assertTrue(Footprints.lineAllowed(BlockPos.ORIGIN, end, rules));
        assertFalse(Footprints.lineAllowed(BlockPos.ORIGIN, end.east(), rules));
        assertTrue(Footprints.lineAllowed(BlockPos.ORIGIN, end.east(), Limits.UNLIMITED));
    }

    @Test public void regionIsInclusiveAndIndependentOfClickOrder() {
        Box b = new Box(new BlockPos(3, 8, -1), new BlockPos(1, 10, -5));
        assertTrue(b.contains(new BlockPos(1, 8, -5)));
        assertTrue(b.contains(new BlockPos(3, 10, -1)));
        assertFalse(b.contains(new BlockPos(3, 11, -1)));
        assertEquals("3 × 3 × 5", b.dimensions());
    }

    @Test public void maskUsesTheBlockTypeIncludingAir() {
        java.util.Set<Integer> mask = new java.util.HashSet<>(java.util.Arrays.asList(0, 7));
        assertTrue(Mask.ONLY.accepts(7, mask));
        assertTrue(Mask.OFF.accepts(4, mask));
        assertTrue(Mask.ONLY.accepts(0, mask));
        assertFalse(Mask.ONLY.accepts(4, mask));
        assertTrue(Mask.EXCEPT.accepts(4, mask));
        assertFalse(Mask.EXCEPT.accepts(0, mask));
    }

    @Test public void gestureRoundTripsWithNegativeCoordinatesAndMetadata() {
        EditRequest out = new EditRequest(EditRequest.Action.APPLY, 389);
        out.settings = new ToolSettings(Tool.LINE);
        out.a = new BlockPos(-23, 17, 8);
        out.b = new BlockPos(4, 30, -9);
        out.material = 8171;
        out.mask = Mask.EXCEPT;
        out.maskBlocks = new java.util.LinkedHashSet<>(java.util.Arrays.asList(2, 7));
        out.settings.set(DIAMETER, 4);
        out.settings.set(ADJACENT, false);
        ByteBuf bytes = Unpooled.buffer();
        try {
            out.toBytes(bytes);
            EditRequest in = new EditRequest();
            in.fromBytes(bytes);
            assertEquals(out.session, in.session);
            assertSame(out.settings.tool, in.settings.tool);
            assertEquals(out.a, in.a);
            assertEquals(out.b, in.b);
            assertEquals(out.mask, in.mask);
            assertEquals(out.maskBlocks, in.maskBlocks);
            assertEquals(out.material, in.material);
            assertEquals(Integer.valueOf(4), in.settings.get(DIAMETER));
            assertFalse(in.settings.get(ADJACENT));
            assertEquals(0, bytes.readableBytes());
        } finally { bytes.release(); }
    }
}
