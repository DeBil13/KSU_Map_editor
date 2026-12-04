package dev.ksu.editor.client;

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
import net.minecraft.util.math.BlockPos;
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
            drawLabel(mc,marker.camera,info.getGameProfile().getName(),info);
            if (editing && marker.action!=null) drawLabel(mc,marker.target,info.getGameProfile().getName()+" · "+I18n.format(marker.action),null);
        }
    }
    private void drawLabel(Minecraft mc,BlockPos pos,String text,NetworkPlayerInfo head) {
        RenderManager view=mc.getRenderManager();
        GlStateManager.pushMatrix();
        GlStateManager.translate(pos.getX()+.5-view.viewerPosX,pos.getY()+1.4-view.viewerPosY,pos.getZ()+.5-view.viewerPosZ);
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
