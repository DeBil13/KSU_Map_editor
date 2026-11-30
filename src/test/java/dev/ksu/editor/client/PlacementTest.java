package dev.ksu.editor.client;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditorReply;
import dev.ksu.editor.structure.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlacementTest {
    @Test public void pasteAndRotationKeepTheSelectedCentralCell() {
        net.minecraft.init.Bootstrap.register();
        EditorReply reply = new EditorReply();
        reply.operation = StructureAction.PASTE;
        reply.data = new StructureData(4, 2, 3, new char[24]);
        reply.anchor = new BlockPos(-20, 61, 12);
        Placement p = new Placement(reply);
        assertEquals(reply.anchor, p.center());
        assertEquals(reply.anchor.add(-1, 0, -1), p.origin);
        BlockPos target = new BlockPos(-4, 80, -5);
        p.centerAt(target);
        p.change(Orientation.IDENTITY.rotate(1, 1));
        assertEquals(target, p.center());
        reply.operation = StructureAction.CUT;
        assertEquals(reply.anchor, new Placement(reply).origin);
    }

    @Test public void allSixContactFacesStayFlushAfterRotation() {
        net.minecraft.init.Bootstrap.register();
        BlockPos block = new BlockPos(-17,60,30);
        for (net.minecraft.util.EnumFacing normal : net.minecraft.util.EnumFacing.VALUES) {
            EditorReply reply = new EditorReply();
            reply.operation = StructureAction.PASTE;
            reply.data = new StructureData(4,3,2,new char[24]);
            reply.anchor = block;
            Placement placement = new Placement(reply);
            BlockPos contact = block.offset(normal);
            placement.attach(contact,normal);
            for (int turn=0; turn<4; turn++) {
                placement.change(Orientation.IDENTITY.rotate(0,turn));
                assertEquals(contact,placement.center());
                dev.ksu.editor.tool.Box box = placement.shape.bounds(placement.origin);
                assertTrue(box.contains(contact));
                assertFalse(box.contains(block));
                BlockPos middle = box.centerCell();
                if (normal.getXOffset()==0) assertEquals(middle.getX(),contact.getX());
                if (normal.getYOffset()==0) assertEquals(middle.getY(),contact.getY());
                if (normal.getZOffset()==0) assertEquals(middle.getZ(),contact.getZ());
            }
        }
    }

    @Test public void confirmationTransmitsPlacementModeAndOrigin() {
        EditRequest request = new EditRequest(EditRequest.Action.STRUCTURE, 42);
        request.operation = StructureAction.CONFIRM;
        request.fillOnly = true;
        request.includeAir = true;
        request.mask = dev.ksu.editor.tool.Mask.ONLY;
        request.maskBlocks = java.util.Collections.singleton(7);
        request.placementFace = net.minecraft.util.EnumFacing.WEST;
        request.a = new BlockPos(-9, 12, -3);
        ByteBuf buf = Unpooled.buffer();
        try {
            request.toBytes(buf);
            EditRequest restored = new EditRequest();
            restored.fromBytes(buf);
            assertEquals(request.operation, restored.operation);
            assertTrue(restored.fillOnly);
            assertTrue(restored.includeAir);
            assertEquals(request.mask,restored.mask);
            assertEquals(request.maskBlocks,restored.maskBlocks);
            assertEquals(request.placementFace,restored.placementFace);
            assertEquals(request.a, restored.a);
        } finally { buf.release(); }
    }
}
