package dev.ksu.editor.network;

import dev.ksu.editor.KsuEditor;
import dev.ksu.editor.server.EditorService;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import net.minecraftforge.fml.relauncher.Side;

public final class EditorChannel {
    private static final SimpleNetworkWrapper NET = NetworkRegistry.INSTANCE.newSimpleChannel(KsuEditor.ID);

    public static void register() {
        NET.registerMessage(RequestHandler.class, EditRequest.class, 0, Side.SERVER);
        NET.registerMessage(ReplyHandler.class, EditorReply.class, 1, Side.CLIENT);
    }

    public static void request(EditRequest request) { NET.sendToServer(request); }
    public static void reply(EntityPlayerMP player, EditorReply reply) { NET.sendTo(reply, player); }

    public static final class RequestHandler implements IMessageHandler<EditRequest, IMessage> {
        @Override public IMessage onMessage(EditRequest message, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> {
                if (player.getServer().getPlayerList().getPlayerByUUID(player.getUniqueID()) == player)
                    EditorService.INSTANCE.handle(player, message);
            });
            return null;
        }
    }

    public static final class ReplyHandler implements IMessageHandler<EditorReply, IMessage> {
        @Override public IMessage onMessage(EditorReply message, MessageContext ctx) {
            KsuEditor.proxy.receive(ctx.netHandler, message);
            return null;
        }
    }

    private EditorChannel() {}
}
