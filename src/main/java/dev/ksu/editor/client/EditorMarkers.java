package dev.ksu.editor.client;

import dev.ksu.editor.tool.brush.BrushOptions;
import dev.ksu.editor.network.EditorPresence;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.math.Vec3d;
import dev.ksu.editor.network.EditorView;
import net.minecraft.world.World;
import org.lwjgl.opengl.GL11;

final class EditorMarkers {
    private final Map<UUID,EditorPresence> markers=new HashMap<>();
    private World world;
    private void sync(World current) {
        if (world!=current) { markers.clear(); world=current; }
    }
    void receive(Minecraft mc,EditorPresence data) {
        sync(mc.world);
        if (mc.player==null || mc.player.dimension!=data.dimension || data.player.equals(mc.player.getUniqueID())) return;
        if (data.camera==null) markers.remove(data.player); else markers.put(data.player,data);
    }
    void draw(Minecraft mc,boolean editing) {
        sync(mc.world);
        if (mc.getConnection()==null) return;
        for (EditorPresence marker:markers.values()) {
            NetworkPlayerInfo info=mc.getConnection().getPlayerInfo(marker.player);
            if (info==null) continue;
            EditorView peer = marker.view;
            Vec3d camera = peer == null ? new Vec3d(marker.camera).add(.5,0,.5) : peer.camera;
            String name = info.getGameProfile().getName();
            String tool = editing && peer != null ? " · "+I18n.format(peer.mode == null ? peer.tool.key() : BrushOptions.operation(peer.tool).key()+"."+peer.mode) : "";
            drawLabel(mc,camera,name+tool,info);
            if (editing && peer != null) drawView(mc,peer);
            if (editing && marker.action!=null) drawLabel(mc,new Vec3d(marker.target).add(.5,1.4,.5),info.getGameProfile().getName()+" · "+I18n.format(marker.action),null);
        }
    }
    private void drawView(Minecraft mc,EditorView peer) {
        RenderManager view = mc.getRenderManager();
        Vec3d origin = new Vec3d(view.viewerPosX,view.viewerPosY,view.viewerPosZ);
        boolean texture = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        if (peer.selection != null) ShapeOutline.draw(peer.selection,origin,.55f,.55f,1f);
        if (peer.footprint != null) ShapeOutline.draw(peer.footprint,peer.cone,origin,.83f,.63f,1f);
        if (peer.cursor != null) WorldOverlay.outline(new dev.ksu.editor.tool.Box(peer.cursor,peer.cursor),origin,1f,.72f,1f);
        if (!peer.path.isEmpty()) {
            net.minecraft.client.renderer.Tessellator tess = net.minecraft.client.renderer.Tessellator.getInstance();
            net.minecraft.client.renderer.BufferBuilder buf = tess.getBuffer();
            buf.begin(GL11.GL_LINE_STRIP,net.minecraft.client.renderer.vertex.DefaultVertexFormats.POSITION_COLOR);
            for (Vec3d point : peer.path) PathOverlay.vertex(buf,point,origin,0xddabff);
            tess.draw();
        }
        if (texture) GlStateManager.enableTexture2D();
        if (lighting) GlStateManager.enableLighting();
        GlStateManager.color(1,1,1,1);
    }

    private void drawLabel(Minecraft mc,Vec3d pos,String text,NetworkPlayerInfo head) {
        RenderManager view=mc.getRenderManager();
        GlStateManager.pushMatrix();
        GlStateManager.translate(pos.x-view.viewerPosX,pos.y-view.viewerPosY,pos.z-view.viewerPosZ);
        GlStateManager.rotate(-view.playerViewY,0,1,0);
        GlStateManager.rotate(view.playerViewX,1,0,0);
        GlStateManager.scale(-.035f,-.035f,.035f);
        boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthWrite = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.color(1,1,1,1);
        if (head!=null) {
            mc.getTextureManager().bindTexture(head.getLocationSkin());
            Gui.drawScaledCustomSizeModalRect(-6,-14,8,8,8,8,12,12,64,64);
        }
        mc.fontRenderer.drawStringWithShadow(text,-mc.fontRenderer.getStringWidth(text)/2f,0,0xffffff);
        GlStateManager.depthMask(depthWrite);
        if (depth) GlStateManager.enableDepth();
        if (lighting) GlStateManager.enableLighting();
        GlStateManager.color(1,1,1,1);
        GlStateManager.popMatrix();
    }
}
