package dev.ksu.editor.client;

import dev.ksu.editor.CommonProxy;
import dev.ksu.editor.network.*;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.INetHandler;
import net.minecraft.util.MovementInput;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraftforge.client.event.*;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

public final class ClientProxy extends CommonProxy {
    private INetHandler opening;

    private net.minecraft.world.World observing;
    @SubscribeEvent public void observe(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc=Minecraft.getMinecraft();
        if (mc.world==null) observing=null;
        else if (mc.world!=observing && mc.player!=null && mc.getConnection()!=null) {
            EditorChannel.request(new EditRequest(EditRequest.Action.WATCH,0));
            observing=mc.world;
        }
    }
    private final EditorMarkers markers = new EditorMarkers();
    @Override public void presence(INetHandler connection,EditorPresence data) {
        Minecraft mc=Minecraft.getMinecraft();
        mc.addScheduledTask(() -> { if (mc.getConnection()==connection) markers.receive(mc,data); });
    }

    @Override public void init() {
        EditorKeys.init();
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent public void key(InputEvent.KeyInputEvent e) {
        if (Keyboard.getEventKeyState() && !Keyboard.isRepeatEvent()) tryOpen(Keyboard.getEventKey());
    }

    @SubscribeEvent public void mouse(InputEvent.MouseInputEvent e) {
        if (Mouse.getEventButtonState()) tryOpen(Mouse.getEventButton() - 100);
    }

    private void tryOpen(int code) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen == null && mc.player != null && EditorKeys.OPEN.isActiveAndMatches(code)) {
            opening = mc.getConnection();
            EditorChannel.request(new EditRequest(EditRequest.Action.OPEN, 0));
        }
    }

    @Override public void receivePart(INetHandler connection, EditTransfer part) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            EditorScreen screen = session();
            if (screen == null || connection != mc.getConnection() || part.kind != EditTransfer.Kind.REPLY
                    || part.session != screen.model.token) return;
            ByteBuf bytes = screen.downloads.append(part, screen.model.limits);
            if (bytes == null) return;
            try {
                EditorReply reply = new EditorReply();
                reply.read(bytes, screen.model.limits);
                if (reply.session == part.session && !bytes.isReadable()) receive(connection, reply);
            } finally { bytes.release(); }
        });
    }

    @Override public void receive(INetHandler connection, EditorReply reply) {
        Minecraft mc = Minecraft.getMinecraft();
        mc.addScheduledTask(() -> {
            if (connection != mc.getConnection() || mc.player == null) return;
            EditorScreen screen = session();
            if (reply.result == EditorReply.Result.OPENED) {
                if (opening == connection && screen == null && mc.currentScreen == null && mc.player.dimension == reply.dimension) {
                    mc.displayGuiScreen(new EditorScreen(reply));
                } else if (screen == null) {
                    EditorChannel.request(new EditRequest(EditRequest.Action.CLOSE, reply.session));
                }
                opening = null;
            } else if (reply.result == EditorReply.Result.DENIED) {
                opening = null;
                if (screen != null && screen.model.token == reply.session) mc.displayGuiScreen(null);
                mc.player.sendStatusMessage(new TextComponentTranslation(reply.result.key()), true);
            } else if (screen != null && reply.session == screen.model.token) {
                if (reply.result == EditorReply.Result.CLOSED || reply.dimension != mc.player.dimension) mc.displayGuiScreen(null);
                else screen.reply(reply);
            }
        });
    }

    private static EditorScreen session() {
        net.minecraft.client.gui.GuiScreen screen = Minecraft.getMinecraft().currentScreen;
        return screen instanceof BlockInventory.Picker ? ((BlockInventory.Picker) screen).owner() : current();
    }

    private static EditorScreen current() {
        Minecraft mc = Minecraft.getMinecraft();
        return mc.currentScreen instanceof EditorScreen ? (EditorScreen) mc.currentScreen : null;
    }

    @SubscribeEvent public void renderWorld(RenderWorldLastEvent e) {
        EditorScreen screen = current();
        if (screen != null) screen.worldOverlay.render(screen);
        markers.draw(Minecraft.getMinecraft(),screen != null);
    }

    @SubscribeEvent public void renderTick(TickEvent.RenderTickEvent e) {
        EditorScreen screen = current();
        if (screen != null && screen.camera != null && e.phase == TickEvent.Phase.START) screen.camera.rotate();
    }

    @SubscribeEvent public void overlay(RenderGameOverlayEvent.Pre e) {
        if (e.getType() == RenderGameOverlayEvent.ElementType.ALL && current() != null) e.setCanceled(true);
    }

    @SubscribeEvent public void hand(RenderHandEvent e) { if (current() != null) e.setCanceled(true); }

    @SubscribeEvent public void blockHighlight(DrawBlockHighlightEvent e) { if (current() != null) e.setCanceled(true); }

    @SubscribeEvent public void input(InputUpdateEvent e) {
        if (current() == null || e.getEntityPlayer() != Minecraft.getMinecraft().player) return;
        MovementInput input = e.getMovementInput();
        input.moveForward = input.moveStrafe = 0;
        input.jump = input.sneak = false;
    }
}
