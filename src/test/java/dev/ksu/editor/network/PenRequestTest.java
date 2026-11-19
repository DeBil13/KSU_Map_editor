package dev.ksu.editor.network;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.Tool;
import dev.ksu.editor.tool.ToolSettings;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.LinkedHashSet;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.BlockPos;
import org.junit.Test;
import static dev.ksu.editor.tool.ToolParameters.*;
import static org.junit.Assert.*;

public class PenRequestTest {
    @Test public void fullStrokeFitsTheLegacyPayloadAndRetainsSignedCoordinatesAndSettings() {
        EditRequest request = new EditRequest(EditRequest.Action.APPLY, 1234);
        request.settings = new ToolSettings(Tool.PEN);
        request.settings.set(PEN_WIDTH, 4);
        request.settings.set(PEN_HEIGHT, 7);
        request.settings.set(PEN_HANDLES, FREE);
        request.a = new BlockPos(-300, 0, -400);
        request.penCenters = new LinkedHashSet<>();
        for (int i = 0; i < Limits.BLOCKS; i++)
            request.penCenters.add(request.a.add(-i, i % 256, i));
        ByteBuf bytes = Unpooled.buffer();
        try {
            request.toBytes(bytes);
            assertTrue(bytes.readableBytes() < 32767);
            EditRequest decoded = new EditRequest();
            decoded.fromBytes(bytes);
            assertEquals(request.penCenters, decoded.penCenters);
            assertEquals(request.a, decoded.a);
            assertEquals(Integer.valueOf(4), decoded.settings.get(PEN_WIDTH));
            assertEquals(Integer.valueOf(7), decoded.settings.get(PEN_HEIGHT));
            assertEquals(FREE, decoded.settings.get(PEN_HANDLES));
        } finally { bytes.release(); }
    }

    @Test public void invalidCountsDuplicateCentersAndMismatchedOriginsRejectTheWholeRequest() {
        assertNull(decode(0));
        assertNull(decode(Limits.BLOCKS + 1));
        assertNull(decode(2, 0));           // truncated
        assertNull(decode(2, 0, 0));        // duplicate
        assertNull(decode(1, 1));           // first cell differs from the anchor
        assertNull(decode(2, 0, 5000));     // outside the representable stroke span
        assertNotNull(decode(2, 0, -1));
    }

    private static ToolSettings decode(int declaredCount, int... offsets) {
        PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
        try {
            buf.writeByte(EditRequest.Action.APPLY.ordinal()).writeLong(1234);
            buf.writeByte(Tool.PEN.ordinal()).writeLong(0).writeLong(0).writeInt(0).writeByte(0).writeInt(0);
            buf.writeVarInt(declaredCount);
            for (int x : offsets) buf.writeShort(x).writeByte(0).writeShort(0);
            ToolSettings settings = new ToolSettings(Tool.PEN);
            buf.writeVarInt(Tool.PEN.parameters.size());
            Tool.PEN.parameters.forEach(p -> { buf.writeString(p.id); buf.writeString(settings.format(p)); });
            EditRequest decoded = new EditRequest();
            decoded.fromBytes(buf);
            return decoded.settings;
        } finally { buf.release(); }
    }
}
