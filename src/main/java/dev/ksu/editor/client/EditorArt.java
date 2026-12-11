package dev.ksu.editor.client;

import dev.ksu.editor.KsuEditor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Item;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.ResourceLocation;

/** Small replaceable sprites and native Minecraft item previews used by the desk and inventory. */
final class EditorArt extends Gui {
    static final int PANEL = 0xf218191d, HEADER = 0xfa202228, RULE = 0xff3a414a, TAB = 0xff29476a;
    static final int TILE = 0xff274768, ACTIVE = 0xff3d719e, HOVER = 0xff416385, SLOT = 0xff242c36;
    static final int TEXT = 0xffe9eef4, MUTED = 0xffb3beca, ACCENT = 0xff9dd5ff, DISABLED = 0xff323840;
    private static final Map<String, ResourceLocation> SPRITES = new HashMap<>();

    static void icon(String id, int x, int y, int size, boolean enabled) {
        Minecraft mc = Minecraft.getMinecraft();
        ResourceLocation texture = SPRITES.computeIfAbsent(id,
                key -> new ResourceLocation(KsuEditor.ID, "textures/gui/" + key + ".png"));
        float tint = enabled ? 1f : 0.53f;
        GlStateManager.color(tint, tint, tint, 1);
        GlStateManager.enableBlend();
        mc.getTextureManager().bindTexture(texture);
        drawScaledCustomSizeModalRect(x, y, 0, 0, 16, 16, size, size, 16, 16);
        GlStateManager.color(1, 1, 1, 1);
    }

    static ItemStack stack(IBlockState state) {
        if (state == null) return ItemStack.EMPTY;
        Block block = state.getBlock();
        Item item = Item.getItemFromBlock(block);
        ItemStack byMeta = new ItemStack(item,1,item.getHasSubtypes() ? block.getMetaFromState(state) : 0);
        Minecraft mc = Minecraft.getMinecraft();
        if (mc != null && mc.world != null && mc.player != null) {
            try {
                BlockPos pos = mc.player.getPosition();
                RayTraceResult hit = new RayTraceResult(
                        new Vec3d(pos),EnumFacing.UP,pos);
                ItemStack picked = block.getPickBlock(state,hit,mc.world,pos,mc.player);
                if (!picked.isEmpty() && (BlockInventory.stateOf(picked)==state || BlockInventory.stateOf(byMeta)!=state)) return picked;
            } catch (RuntimeException unavailable) { /* Some mod items need a tile in the world. */ }
        }
        return byMeta;
    }

    static void item(ItemStack stack, int x, int y, int size, boolean counts) {
        if (stack.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 0);
        GlStateManager.scale(size / 16f, size / 16f, 1);
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.enableDepth();
        RenderHelper.enableGUIStandardItemLighting();
        mc.getRenderItem().renderItemAndEffectIntoGUI(stack, 0, 0);
        if (counts && stack.getCount() > 1) mc.getRenderItem().renderItemOverlayIntoGUI(mc.fontRenderer, stack, 0, 0, null);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableRescaleNormal();
        GlStateManager.disableDepth();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.popMatrix();
    }

    private EditorArt() {}
}
