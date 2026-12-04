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
        NET.registerMessage(PresenceHandler.class, EditorPresence.class, 3, Side.CLIENT);
        NET.registerMessage(RequestHandler.class, EditRequest.class, 0, Side.SERVER);
        NET.registerMessage(ReplyHandler.class, EditorReply.class, 1, Side.CLIENT);
        NET.registerMessage(UploadHandler.class, EditTransfer.class, 2, Side.SERVER);
        NET.registerMessage(DownloadHandler.class, EditTransfer.class, 2, Side.CLIENT);
    }

    public static void request(EditRequest request) {
        EditTransfer.Kind kind = request.transferKind();
        if (kind == null) NET.sendToServer(request);
        else EditTransfer.send(request, request.session, kind, NET::sendToServer);
    }

    public static void reply(EntityPlayerMP player, EditorReply reply) {
        if (reply.data != null) EditTransfer.send(reply, reply.session, EditTransfer.Kind.REPLY, p -> NET.sendTo(p, player));
        else NET.sendTo(reply, player);
    }

    public static void presence(EntityPlayerMP player,EditorPresence data) { NET.sendTo(data,player); }

    public static final class PresenceHandler implements IMessageHandler<EditorPresence,IMessage> {
        public IMessage onMessage(EditorPresence data,MessageContext ctx) {
            KsuEditor.proxy.presence(ctx.netHandler,data);
            return null;
        }
    }

    public static final class UploadHandler implements IMessageHandler<EditTransfer, IMessage> {
        @Override public IMessage onMessage(EditTransfer part, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> {
                if (player.getServer().getPlayerList().getPlayerByUUID(player.getUniqueID()) == player)
                    EditorService.INSTANCE.receivePart(player, part);
            });
            return null;
        }
    }

    public static final class DownloadHandler implements IMessageHandler<EditTransfer, IMessage> {
        @Override public IMessage onMessage(EditTransfer part, MessageContext ctx) {
            KsuEditor.proxy.receivePart(ctx.netHandler, part);
            return null;
        }
    }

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
