package dev.ksu.editor.network;

import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;

/** Server-authored location and latest accepted operation of an active editor. */
public final class EditorPresence implements IMessage {
    public UUID player;
    public int dimension;
    public BlockPos camera, target;
    public String action;
    public EditorView view;
    public EditorPresence() {}
    public EditorPresence(UUID player,int dimension,BlockPos camera,BlockPos target,String action) {
        this.player=player; this.dimension=dimension; this.camera=camera; this.target=target; this.action=action;
    }
    public void toBytes(ByteBuf out) {
        PacketBuffer b=new PacketBuffer(out);
        b.writeUniqueId(player); b.writeInt(dimension); b.writeBoolean(camera!=null);
        if (camera==null) return;
        b.writeBlockPos(camera); b.writeBoolean(action!=null);
        if (action!=null) { b.writeBlockPos(target); b.writeString(action); }
        EditorView.write(b,view);
    }
    public void fromBytes(ByteBuf in) {
        PacketBuffer b=new PacketBuffer(in);
        player=b.readUniqueId(); dimension=b.readInt();
        if (!b.readBoolean()) return;
        camera=b.readBlockPos();
        if (b.readBoolean()) { target=b.readBlockPos(); action=b.readString(80); }
        view = EditorView.read(b);
    }
}
