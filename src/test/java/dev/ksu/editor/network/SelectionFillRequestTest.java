package dev.ksu.editor.network;

import dev.ksu.editor.tool.Mask;
import dev.ksu.editor.tool.brush.BrushAssets;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import java.util.Collections;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import org.junit.Test;
import static org.junit.Assert.*;

public class SelectionFillRequestTest {
    @Test public void transmitsPaletteVariantsWeightsAndDestinationFilter() {
        Bootstrap.register();
        EditRequest sent = new EditRequest(EditRequest.Action.FILL,37);
        sent.material = -1;
        sent.fillOnly = true;
        sent.mask = Mask.ONLY;
        sent.maskBlocks = Collections.singleton(Mask.sample(Blocks.AIR.getDefaultState()));
        sent.palette = Arrays.asList(new BrushAssets.Material(Blocks.WOOL.getStateFromMeta(4),70),
                new BrushAssets.Material(Blocks.WOOL.getStateFromMeta(11),30));
        ByteBuf buf = Unpooled.buffer();
        try {
            sent.toBytes(buf);
            EditRequest received = new EditRequest();
            received.fromBytes(buf);
            assertFalse(buf.isReadable());
            assertEquals(EditRequest.Action.FILL,received.action);
            assertEquals(37,received.session);
            assertEquals(-1,received.material);
            assertTrue(received.fillOnly);
            assertEquals(sent.maskBlocks,received.maskBlocks);
            assertEquals(sent.mask,received.mask);
            assertEquals(2,received.palette.size());
            assertSame(Blocks.WOOL.getStateFromMeta(11),received.palette.get(1).state);
            assertEquals(30,received.palette.get(1).weight);
        } finally { buf.release(); }
    }
}
