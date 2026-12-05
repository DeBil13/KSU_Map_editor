package dev.ksu.editor.network;

import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.shape.BrushShape;
import dev.ksu.editor.tool.shape.ShapeVolume;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.junit.Test;
import static org.junit.Assert.*;

public class EditorViewTest {
    @Test public void bothHopsKeepFractionalCameraAndBoundTheReadOnlyCurve() {
        List<Vec3d> path = new ArrayList<>();
        for (int i=0; i<1200; i++) path.add(new Vec3d(i,.25,1.5));
        ShapeVolume area = new ShapeVolume(BrushShape.SPHERE,1,-4,245,-2,12,255,14);
        EditorView view = new EditorView(new Vec3d(4.75,256.62,8.25),Tool.PEN,null,new BlockPos(1,2,3),
                area,null,0,path);
        ByteBuf wire = Unpooled.buffer();
        try {
            EditRequest sent = new EditRequest(EditRequest.Action.VIEW,35);
            sent.view = view;
            sent.a = view.chunkTarget();
            sent.viewDistance = 8;
            sent.toBytes(wire);
            EditRequest received = new EditRequest();
            received.fromBytes(wire);
            assertEquals(255,received.a.getY());
            assertTrue(received.view.path.size()<path.size());
            EditorPresence observer = new EditorPresence(UUID.randomUUID(),7,received.a,null,null);
            observer.view = received.view;
            observer.toBytes(wire);
            EditorPresence copy = new EditorPresence();
            copy.fromBytes(wire);
            assertEquals(view.camera,copy.view.camera);
            assertEquals(view.cursor,copy.view.cursor);
            assertEquals(Tool.PEN,copy.view.tool);
            assertEquals(BrushShape.SPHERE,copy.view.selection.shape);
            assertEquals(path.get(0),copy.view.path.get(0));
            assertEquals(path.get(path.size()-1),copy.view.path.get(copy.view.path.size()-1));
            assertFalse(wire.isReadable());
        } finally { wire.release(); }
    }
}
