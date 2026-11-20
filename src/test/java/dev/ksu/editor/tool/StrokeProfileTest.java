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

public class StrokeProfileTest {
    private final Knot a = new Knot(new Vec3d(.5, 64.5, .5));
    private final Knot b = new Knot(new Vec3d(8.5, 64.5, .5));
    private final Knot c = new Knot(new Vec3d(8.5, 64.5, 8.5));

    private Set<BlockPos> blocks(StrokeProfile profile, ToolSettings settings, Limits limits) {
        Set<BlockPos> blocks = new HashSet<>();
        profile.visit(settings, limits, null, p -> {}, p -> assertTrue(blocks.add(p)));
        return blocks;
    }

    @Test public void dimensionsInterpolateAndInheritIndependently() {
        for (Tool tool : Arrays.asList(Tool.PEN, Tool.LINE)) {
            ToolSettings s = new ToolSettings(tool);
            s.set(tool.path.height, 5);
            s.set(tool.path.depth, 4);
            List<Knot> knots = Arrays.asList(a.section(1, 1, 0), b);
            Set<BlockPos> result = blocks(StrokeProfile.from(knots, false, s), s, Limits.UNLIMITED);
            for (int x : new int[]{0, 4, 8}) {
                int half = x / 2;
                for (int y = 58; y <= 70; y++)
                    assertEquals(y >= 64 - half && y <= 64 + half, result.contains(new BlockPos(x, y, 0)));
            }
            s.set(tool.path.width, 3);
            result = blocks(StrokeProfile.from(knots, false, s), s, Limits.UNLIMITED);
            assertTrue(result.contains(new BlockPos(8, 64, 1)));
            assertFalse(result.contains(new BlockPos(0, 64, 1)));
        }
    }

    @Test public void closedProfileSurvivesTransportAndUsesHostDimensionLimits() {
        for (Tool tool : Arrays.asList(Tool.PEN, Tool.LINE)) {
            EditRequest request = new EditRequest(EditRequest.Action.APPLY, 7);
            ToolSettings s = request.settings = new ToolSettings(tool);
            request.profile = StrokeProfile.from(Arrays.asList(a, b.section(null, null, 5), c), true, s);
            request.a = request.b = new BlockPos(a.point);
            ByteBuf buf = Unpooled.buffer();
            try {
                request.toBytes(buf);
                EditRequest decoded = new EditRequest();
                decoded.read(buf, Limits.UNLIMITED);
                assertEquals(EditTransfer.Kind.PROFILE, decoded.transferKind());
                assertTrue(decoded.profile.closed);
                assertEquals(blocks(request.profile, s, Limits.UNLIMITED),
                        blocks(decoded.profile, decoded.settings, Limits.UNLIMITED));
                Limits max = new Limits(Collections.singletonMap(Limits.key(tool, tool.path.depth), 4L));
                assertEquals(PathTool.Problem.LIMIT, assertThrows(PathTool.Rejected.class,
                        () -> blocks(decoded.profile, s, max)).reason);
            } finally { buf.release(); }
        }
    }
}
