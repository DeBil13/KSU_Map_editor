package dev.ksu.editor.client;

import java.io.IOException;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBlockSpecial;
import net.minecraft.item.ItemStack;
import org.lwjgl.input.Keyboard;

/** Uses the game's slots, creative tabs, search and renderer. Clicks sample a slot. */
final class BlockInventory {
    interface Picker { EditorScreen owner(); }

    private final Minecraft mc = Minecraft.getMinecraft();
    private final EditorScreen editor;
    private final EditorModel.Pick purpose;
    private boolean returning;

    BlockInventory(EditorScreen editor, EditorModel.Pick purpose) {
        this.editor = editor;
        this.purpose = purpose;
    }

    GuiScreen screen() {
        return mc.playerController.isInCreativeMode() ? new Creative(mc.player) : new Survival(mc.player);
    }

    private void choose(Slot slot) {
        if (slot == null || !slot.isEnabled()) return;
        if (purpose == EditorModel.Pick.ITEM) {
            ItemStack item = slot.getStack();
            if (item.isEmpty()) return;
            if (editor.model.limits.blocks.allowsItem(item.getItem())) editor.model.brush.stamp(item.getDisplayName(),null,item);
            else editor.model.note("ksu.result.material");
            back();
            return;
        }
        IBlockState state = stateOf(slot.getStack());
        if (state == null) return;
        if (purpose == EditorModel.Pick.MASK) editor.model.toggleMask(maskSample(slot.getStack(),state),state);
        else editor.model.useBlock(purpose,state);
        back();
    }

    private void back() {
        returning = true;
        mc.displayGuiScreen(editor);
        returning = false;
    }

    private void closed() {
        editor.picker = null;
        if (mc.player != null) mc.player.openContainer = mc.player.inventoryContainer;
        if (!returning) editor.onGuiClosed();
    }

    private final class Survival extends GuiInventory implements Picker {
        Survival(EntityPlayer player) { super(player); }
        public EditorScreen owner() { return editor; }

        @Override protected void mouseClicked(int x, int y, int button) {
            if (button != 0) return;
            for (Slot slot : inventorySlots.inventorySlots) {
                if (slot.isEnabled() && isPointInRegion(slot.xPos, slot.yPos, 16, 16, x, y)) {
                    choose(slot);
                    return;
                }
            }
        }
        @Override protected void mouseReleased(int x, int y, int button) {}
        @Override protected void handleMouseClick(Slot slot, int id, int button, ClickType type) {}
        @Override protected void keyTyped(char ch, int code) {
            if (code == Keyboard.KEY_ESCAPE || mc.gameSettings.keyBindInventory.isActiveAndMatches(code)) back();
        }
        @Override public void updateScreen() { if (editor.validSession()) super.updateScreen(); else mc.displayGuiScreen(null); }
        @Override public void onGuiClosed() { super.onGuiClosed(); closed(); }
    }

    private final class Creative extends GuiContainerCreative implements Picker {
        Creative(EntityPlayer player) { super(player); }
        public EditorScreen owner() { return editor; }

        @Override protected void handleMouseClick(Slot slot, int id, int button, ClickType type) {
            if (button == 0 && (type == ClickType.PICKUP || type == ClickType.QUICK_MOVE)) choose(slot);
        }
        @Override protected boolean checkHotbarKeys(int code) { return false; }
        @Override protected void keyTyped(char ch, int code) throws IOException {
            if (code == Keyboard.KEY_ESCAPE || getSelectedTabIndex() != CreativeTabs.SEARCH.getIndex()
                    && mc.gameSettings.keyBindInventory.isActiveAndMatches(code)) back();
            else super.keyTyped(ch, code);
        }
        @Override public void updateScreen() { if (editor.validSession()) super.updateScreen(); else mc.displayGuiScreen(null); }
        @Override public void onGuiClosed() { super.onGuiClosed(); closed(); }
    }

    static int maskSample(ItemStack stack,IBlockState state) {
        return stack.getHasSubtypes() ? dev.ksu.editor.tool.Mask.sample(state) : Block.getIdFromBlock(state.getBlock());
    }

    static IBlockState stateOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item item = stack.getItem();
        Block block;
        if (item instanceof ItemBlock) block = ((ItemBlock) item).getBlock();
        else if (item instanceof ItemBlockSpecial) block = ((ItemBlockSpecial) item).getBlock();
        else return null;
        // Items such as pistons use a placement sentinel that is not a valid block-state metadata value.
        if (!item.getHasSubtypes() && stack.getMetadata() == 0) return block.getDefaultState();
        try {
            return block.getStateFromMeta(item.getMetadata(stack.getMetadata()));
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalidVariant) {
            return null;
        }
    }

}
