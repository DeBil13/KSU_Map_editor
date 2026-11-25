package dev.ksu.editor.tool;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.Arrays;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Blocks;
import org.junit.Test;
import static org.junit.Assert.*;

public class BlockPolicyTest {
    @Test public void registryPolicyWorksForAllShapesAndRoundTripsToClient() {
        Bootstrap.register();
        BlockPolicy rules = new BlockPolicy(true, Arrays.asList("minecraft:oak_stairs", "minecraft:bedrock", "example:*"));
        ByteBuf buf = Unpooled.buffer();
        try {
            rules.write(buf);
            BlockPolicy client = BlockPolicy.read(buf);
            assertTrue(client.material(Blocks.OAK_STAIRS.getDefaultState()));
            assertTrue(client.material(Blocks.BEDROCK.getDefaultState()));
            assertFalse(client.material(Blocks.SAND.getDefaultState()));
            assertTrue(client.editable(Blocks.AIR.getDefaultState()));
            assertTrue(BlockPolicy.DEFAULT.material(Blocks.SAND.getDefaultState()));
            assertTrue(BlockPolicy.DEFAULT.material(Blocks.CHEST.getDefaultState()));
            assertFalse(new BlockPolicy(false, Arrays.asList("minecraft:*")).allows(Blocks.STONE));
        } finally { buf.release(); }
    }
}
