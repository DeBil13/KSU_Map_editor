package dev.ksu.editor.tool;

import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.network.PacketBuffer;
import net.minecraft.item.ItemBlockSpecial;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.Item;

/** Registry names survive changes to a modpack's numeric block IDs. */
public final class BlockPolicy {
    public static final BlockPolicy DEFAULT = new BlockPolicy(false, Collections.emptyList());
    public final BlockRoutes routes;
    private final boolean whitelist;
    private final Set<String> entries;

    public BlockPolicy(boolean whitelist, Collection<String> names) {
        this(whitelist,names,BlockRoutes.EMPTY);
    }

    public BlockPolicy(boolean whitelist, Collection<String> names, BlockRoutes routes) {
        this.routes = routes;
        this.whitelist = whitelist;
        Set<String> parsed = new LinkedHashSet<>();
        for (String raw : names) {
            String name = raw.trim();
            if (name.isEmpty()) continue;
            if (!name.matches("[a-z0-9_.-]+:([a-z0-9_./-]+|\\*)"))
                throw new IllegalArgumentException("Expected namespace:block or namespace:* in block policy: " + name);
            parsed.add(name);
        }
        entries = Collections.unmodifiableSet(parsed);
    }

    public boolean unrestricted() { return !whitelist && entries.isEmpty(); }

    public boolean allows(Block block) {
        if (block == null || block.getRegistryName() == null) return false;
        String name = block.getRegistryName().toString();
        boolean listed = entries.contains(name) || entries.contains(block.getRegistryName().getNamespace() + ":*");
        return listed == whitelist;
    }

    public boolean allowsItem(Item item) {
        if (item instanceof ItemBlock) return allows(((ItemBlock)item).getBlock());
        if (item instanceof ItemBlockSpecial) return allows(((ItemBlockSpecial)item).getBlock());
        return true;
    }

    public boolean material(IBlockState state) {
        return state != null && state.getBlock() != Blocks.AIR && allows(state.getBlock());
    }

    public boolean editable(IBlockState state) {
        return state.getBlock() == Blocks.AIR || allows(state.getBlock());
    }

    void write(ByteBuf buf) {
        PacketBuffer packet = new PacketBuffer(buf);
        packet.writeBoolean(whitelist);
        packet.writeVarInt(entries.size());
        for (String name : entries) packet.writeString(name);
        routes.write(packet);
    }

    static BlockPolicy read(ByteBuf buf) {
        PacketBuffer packet = new PacketBuffer(buf);
        boolean whitelist = packet.readBoolean();
        int count = packet.readVarInt();
        if (count < 0 || count > packet.readableBytes()) throw new IllegalArgumentException("block policy count");
        List<String> names = new ArrayList<>();
        for (int i = 0; i < count; i++) names.add(packet.readString(32767));
        return new BlockPolicy(whitelist, names, BlockRoutes.read(packet));
    }
}
