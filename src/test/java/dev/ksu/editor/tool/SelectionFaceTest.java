package dev.ksu.editor.tool;

import dev.ksu.editor.tool.shape.BrushShape;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;
import static org.junit.Assert.*;

public class SelectionFaceTest {
    @Test public void movingAFaceKeepsItsOppositeFixedAndNeverInverts() {
        Box box = new Box(new BlockPos(-2, 4, -8), new BlockPos(4, 6, -2), BrushShape.CYLINDER, 0);
        for (EnumFacing face : EnumFacing.VALUES) {
            int sign = face.getAxisDirection().getOffset();
            Box grown = box.resizeFace(face, 3 * sign);
            assertEquals(box.faceCenter(face).add(new net.minecraft.util.math.Vec3d(face.getDirectionVec()).scale(3)),
                    grown.faceCenter(face));
            assertEquals(box.faceCenter(face.getOpposite()), grown.faceCenter(face.getOpposite()));
            assertEquals(0, grown.volume.axis);
            assertEquals(BrushShape.CYLINDER, grown.volume.shape);
        }
        assertEquals(box.max.getX(), box.resizeFace(EnumFacing.WEST, 99).min.getX());
    }

    @Test public void rotatedSquareMovesAsOneLayerAlongItsNormal() {
        Box box = new Box(new BlockPos(3, 1, 2), new BlockPos(3, 4, 5), BrushShape.SQUARE, 0);
        Box moved = box.resizeFace(EnumFacing.WEST, -2);
        assertEquals(1, moved.min.getX());
        assertEquals(1, moved.max.getX());
        assertEquals(0, moved.volume.axis);
    }
}
