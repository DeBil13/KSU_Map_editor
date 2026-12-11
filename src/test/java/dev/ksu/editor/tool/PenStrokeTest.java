package dev.ksu.editor.tool;

import dev.ksu.editor.tool.BezierPath.Knot;
import java.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class PenStrokeTest {
    private static Vec3d v(int x, int y, int z) { return new Vec3d(x + .5, y + .5, z + .5); }

    @Test public void independentCrossSectionsAndClippingIncludeExactlyTheirBoundary() {
        Set<BlockPos> line = PenStroke.centers(Arrays.asList(v(-4,10,-3), v(5,10,-3)));
        for (int width = 1; width <= 9; width++) for (int height : new int[]{1,2,5}) {
            Set<BlockPos> blocks = PenStroke.blocks(line, width, height, null);
            assertEquals(width, blocks.stream().map(BlockPos::getZ).distinct().count());
            assertEquals(height, blocks.stream().map(BlockPos::getY).distinct().count());
            assertTrue(blocks.contains(new BlockPos(0, 10 + height - 1, -3)));
            assertFalse(blocks.contains(new BlockPos(0,9,-3)));
        }
        Box clip = new Box(new BlockPos(-1,11,-3), new BlockPos(3,12,-3));
        assertEquals(10, PenStroke.blocks(line, 4, 10, clip).size());
    }

    @Test public void depthStartsOneLayerBelowThePathAndCanBeUsedAlone() {
        Set<BlockPos> centers = Collections.singleton(new BlockPos(-2, 64, 3));
        Set<BlockPos> expected = new HashSet<>();
        for (int y = 61; y <= 65; y++) expected.add(new BlockPos(-2, y, 3));
        assertEquals(expected, PenStroke.blocks(centers, 1, 2, 3, null, Limits.UNLIMITED));
        assertEquals(Collections.singleton(new BlockPos(-2, 63, 3)),
                PenStroke.blocks(centers, 1, 0, 1, null, Limits.UNLIMITED));
        assertEquals(PenStroke.Problem.EMPTY, assertThrows(PenStroke.Rejected.class,
                () -> PenStroke.blocks(centers, 1, 0, 0, null, Limits.UNLIMITED)).reason);
        Limits maxDepth = new Limits(Collections.singletonMap("tools.pen.depth", 2L));
        assertEquals(PenStroke.Problem.LIMIT, assertThrows(PenStroke.Rejected.class,
                () -> PenStroke.blocks(centers, 1, 1, 3, null, maxDepth)).reason);
        assertEquals(PenStroke.Problem.RANGE, assertThrows(PenStroke.Rejected.class,
                () -> PenStroke.blocks(centers, 1, 0, Integer.MAX_VALUE, null, Limits.UNLIMITED)).reason);
        Box clip = new Box(new BlockPos(-2, 61, 3), new BlockPos(-2, 65, 3));
        assertEquals(expected, PenStroke.blocks(centers, 1, Integer.MAX_VALUE, Integer.MAX_VALUE, clip, Limits.UNLIMITED));
    }

    @Test public void smoothClosedLoopUsesLastOutgoingAndFirstIncomingHandle() {
        List<Knot> knots = Arrays.asList(new Knot(v(0,8,-10)), new Knot(v(10,8,0)), new Knot(v(0,8,10)), new Knot(v(-10,8,0)));
        Vec3d p = knots.get(0).point;
        Vec3d left = BezierPath.handle(knots,true,0,false), right = BezierPath.handle(knots,true,0,true);
        assertEquals(5.52285, right.x - p.x, .0001);
        assertEquals(p.x - left.x, right.x - p.x, .000001);
        List<Vec3d> loop = BezierPath.flatten(knots,true);
        assertEquals(p,loop.get(loop.size()-1));
        Set<BlockPos> closed = PenStroke.centers(loop);
        assertTrue(closed.stream().anyMatch(cell -> cell.getX() < -5 && cell.getZ() < -5));
        assertFalse(closed.contains(new BlockPos(0,8,0)));
        Set<BlockPos> open = PenStroke.centers(BezierPath.flatten(knots,false));
        assertFalse(open.stream().anyMatch(cell -> cell.getX() < -5 && cell.getZ() < -5));
    }

    @Test public void manualHandlesBendTheCubicWithoutMovingItsEnds() {
        Vec3d a = v(-5,40,0), b = v(5,40,0), pull = new Vec3d(0,12,0);
        List<Knot> knots = Arrays.asList(new Knot(a, Vec3d.ZERO, pull),new Knot(b,pull,Vec3d.ZERO));
        Set<BlockPos> centers = PenStroke.centers(BezierPath.flatten(knots,false));
        assertTrue(centers.contains(new BlockPos(a)));
        assertTrue(centers.contains(new BlockPos(b)));
        assertTrue(centers.contains(new BlockPos(0,49,0)));
    }

    @Test public void hugeDimensionsCanBeClippedToARealWorldSelectionWithoutOverflow() {
        Box clip = new Box(new BlockPos(-2, 254, -2), new BlockPos(2, 255, 2));
        assertEquals(50, PenStroke.blocks(Collections.singleton(new BlockPos(0, 254, 0)),
                Integer.MAX_VALUE, Integer.MAX_VALUE, clip).size());
        Set<BlockPos> line = new HashSet<>();
        Footprints.visitLine(new BlockPos(0, 254, 0), new BlockPos(1, 254, 0), Integer.MAX_VALUE, clip, line::add);
        assertEquals(50, line.size());
    }

    @Test public void denseDraftsAreLimitedByFootprintAndExcessiveEditsAreRejected() {
        Knot k = new Knot(v(0,64,0));
        assertEquals(1, PenStroke.centers(BezierPath.flatten(Collections.nCopies(5000, k), false)).size());
        Limits centers = new Limits(Collections.singletonMap(Limits.CENTERS, 8192L));
        Limits blocks = new Limits(Collections.singletonMap(Limits.BLOCKS, 5000L));
        PenStroke.Rejected size = assertThrows(PenStroke.Rejected.class,
                () -> PenStroke.centers(Arrays.asList(v(0,64,0), v(100000,64,0)), centers));
        assertEquals(PenStroke.Problem.LIMIT, size.reason);
        assertEquals(PenStroke.Problem.RANGE, assertThrows(PenStroke.Rejected.class,
                () -> PenStroke.blocks(Collections.singleton(new BlockPos(0,255,0)),1,2,null)).reason);
        assertEquals(PenStroke.Problem.LIMIT, assertThrows(PenStroke.Rejected.class,
                () -> PenStroke.blocks(Collections.singleton(new BlockPos(0,0,0)),9,256,null,blocks)).reason);
    }
}
