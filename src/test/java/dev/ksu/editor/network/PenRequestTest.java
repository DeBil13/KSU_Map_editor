package dev.ksu.editor.network;

import dev.ksu.editor.tool.*;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.*;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import org.junit.Test;
import static dev.ksu.editor.tool.PenStroke.*;
import static org.junit.Assert.*;

public class PenRequestTest {
    @Test public void fragmentedStrokeRetainsFullWorldCoordinatesAndSettings() {
        EditRequest request = new EditRequest(EditRequest.Action.APPLY, 1234);
        request.settings = new ToolSettings(Tool.PEN);
        request.settings.set(PEN_WIDTH, 24);
        request.settings.set(PEN_HEIGHT, 7);
        request.settings.set(PEN_DEPTH, 3);
        request.settings.set(PEN_HANDLES, FREE);
        request.a = new BlockPos(-300, 0, -400);
        request.penCenters = new LinkedHashSet<>();
        for (int i = 0; i < 9000; i++) request.penCenters.add(request.a.add(-i * 8, i % 256, i));
        List<IMessage> frames = new ArrayList<>();
        EditTransfer.send(request, request.session, EditTransfer.Kind.PEN, frames::add);
        assertTrue(frames.size() >= 3);
        EditTransfer.Inbox receiver = new EditTransfer.Inbox();
        for (int i = 0; i < frames.size(); i++) {
            ByteBuf wire = Unpooled.buffer();
            EditTransfer part = new EditTransfer();
            try {
                frames.get(i).toBytes(wire);
                assertTrue(wire.readableBytes() < 32767);
                part.fromBytes(wire);
            } finally { wire.release(); }
            ByteBuf full = receiver.append(part, Limits.UNLIMITED);
            if (i + 1 < frames.size()) { assertNull(full); continue; }
            try {
                EditRequest decoded = new EditRequest();
                decoded.read(full, Limits.UNLIMITED);
                assertEquals(request.penCenters, decoded.penCenters);
                assertEquals(request.a, decoded.a);
                assertEquals(Integer.valueOf(24), decoded.settings.get(PEN_WIDTH));
                assertEquals(Integer.valueOf(7), decoded.settings.get(PEN_HEIGHT));
                assertEquals(Integer.valueOf(3), decoded.settings.get(PEN_DEPTH));
                assertEquals(FREE, decoded.settings.get(PEN_HANDLES));
                assertFalse(full.isReadable());
            } finally { full.release(); }
        }
        assertThrows(IllegalArgumentException.class, () -> receiver.append((EditTransfer) frames.get(1), Limits.UNLIMITED));
        Limits small = new Limits(Collections.singletonMap(Limits.CENTERS, 10L));
        assertThrows(IllegalArgumentException.class, () -> receiver.append((EditTransfer) frames.get(0), small));
    }

    @Test public void invalidCountsDuplicatesAndMismatchedOriginsRejectTheWholeRequest() {
        assertNull(decode(0));
        assertNull(decode(4));
        assertNull(decode(2, 0));
        assertNull(decode(2, 0, 0));
        assertNull(decode(1, 1));
        assertNotNull(decode(2, 0, 50000));
        assertNull(decode(3, 0, 1, 2));
    }

    private static ToolSettings decode(int count, int... offsets) {
        PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
        try {
            buf.writeByte(EditRequest.Action.APPLY.ordinal()).writeLong(1234);
            buf.writeByte(Tool.PEN.ordinal()).writeLong(0).writeLong(0).writeInt(0).writeByte(0).writeInt(0);
            buf.writeVarInt(count);
            for (int x : offsets) buf.writeLong(new BlockPos(x, 0, 0).toLong());
            ToolSettings settings = new ToolSettings(Tool.PEN);
            buf.writeVarInt(Tool.PEN.parameters.size());
            Tool.PEN.parameters.forEach(p -> { buf.writeString(p.id); buf.writeString(settings.format(p)); });
            EditRequest decoded = new EditRequest();
            decoded.read(buf, new Limits(Collections.singletonMap(Limits.CENTERS, 2L)));
            return decoded.settings;
        } finally { buf.release(); }
    }
}
