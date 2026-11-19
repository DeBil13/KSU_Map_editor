package dev.ksu.editor.client;

import dev.ksu.editor.client.EditorModel.Pick;
import dev.ksu.editor.tool.LineMaterial;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemBlockSpecial;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import org.lwjgl.input.Keyboard;

/** Embedded in the editor so browsing blocks keeps the current session, gesture and camera. */
final class BlockInventory extends Gui {
    private static final int WIDTH = 176, CELL = 18, COLUMNS = 9, ROWS = 4, PAGE = ROWS * COLUMNS;
    private final Minecraft mc = Minecraft.getMinecraft();
    private final EditorModel model;
    private final Pick purpose;
    private final Runnable close;
    private final GuiTextField search;
    private final List<ItemStack> catalogue = new ArrayList<>(), matches = new ArrayList<>();
    private boolean creative, loaded;
    private int left, top, page;

    BlockInventory(EditorModel model, Pick purpose, Runnable close) {
        this.model = model;
        this.purpose = purpose;
        this.close = close;
        search = new GuiTextField(0, mc.fontRenderer, 0, 0, WIDTH - 16, 10);
        search.setEnableBackgroundDrawing(false);
        search.setMaxStringLength(80);
    }

    void layout(int w, int h) {
        left = (w - WIDTH) / 2;
        top = (h - height()) / 2;
        search.x = left + 9;
        search.y = top + 34;
    }

    private int height() { return creative ? 137 : 113; }
    private int gridTop() { return top + (creative ? 47 : 33); }
    private int rowTop(int row) { return gridTop() + row * CELL + (!creative && row == ROWS - 1 ? 4 : 0); }
    private int pages() { return Math.max(1, (matches.size() + PAGE - 1) / PAGE); }

    boolean typing() { return creative && search.isFocused(); }

    void tick() {
        if (creative && !mc.player.capabilities.isCreativeMode) tab(false);
        search.updateCursorCounter();
    }

    private void tab(boolean toCreative) {
        if (creative == toCreative || toCreative && !mc.player.capabilities.isCreativeMode) return;
        creative = toCreative;
        search.setFocused(creative);
        if (creative && !loaded) {
            for (Item item : ForgeRegistries.ITEMS.getValuesCollection()) {
                if (!(item instanceof ItemBlock || item instanceof ItemBlockSpecial)) continue;
                NonNullList<ItemStack> variants = NonNullList.create();
                item.getSubItems(CreativeTabs.SEARCH, variants);
                for (ItemStack stack : variants) if (selectable(stateOf(stack))) catalogue.add(stack);
            }
            loaded = true;
            filter();
        }
        layout(mc.currentScreen.width, mc.currentScreen.height);
    }

    private void filter() {
        String q = search.getText().trim().toLowerCase(Locale.ROOT);
        matches.clear();
        for (ItemStack stack : catalogue) {
            if (q.isEmpty() || stack.getDisplayName().toLowerCase(Locale.ROOT).contains(q)
                    || stack.getItem().getRegistryName().toString().contains(q)) matches.add(stack);
        }
        page = 0;
    }

    static IBlockState stateOf(ItemStack stack) {
        if (stack.isEmpty()) return null;
        Item item = stack.getItem();
        Block block;
        if (item instanceof ItemBlock) block = ((ItemBlock) item).getBlock();
        else if (item instanceof ItemBlockSpecial) block = ((ItemBlockSpecial) item).getBlock();
        else return null;
        // Items such as pistons use a placement sentinel that is not a valid block-state metadata value.
        if (!item.getHasSubtypes()) return block.getDefaultState();
        try {
            return block.getStateFromMeta(item.getMetadata(stack.getMetadata()));
        } catch (IllegalArgumentException | IndexOutOfBoundsException invalidVariant) {
            return null;
        }
    }

    private boolean selectable(IBlockState state) {
        return state != null && (purpose == Pick.MASK || LineMaterial.canPlace(state, mc.world, mc.player.getPosition()));
    }

    private ItemStack slot(int index) {
        if (creative) {
            int i = page * PAGE + index;
            return i < matches.size() ? matches.get(i) : ItemStack.EMPTY;
        }
        // The lower row is the hotbar; the three rows above show inventory slots 9 to 35.
        return mc.player.inventory.getStackInSlot((index + COLUMNS) % PAGE);
    }

    private int indexAt(int x, int y) {
        int dx = x - left - 7;
        if (dx < 0 || dx >= COLUMNS * CELL || dx % CELL == CELL - 1) return -1;
        for (int row = 0; row < ROWS; row++)
            if (y >= rowTop(row) && y < rowTop(row) + CELL - 1) return row * COLUMNS + dx / CELL;
        return -1;
    }

    void click(int x, int y, int button) {
        if (button != 0) return;
        int dx = x - left, dy = y - top;
        if (dx < 0 || dx >= WIDTH || dy < 0 || dy >= height() || dx >= WIDTH - 15 && dy < 14) {
            close.run();
        } else if (dy >= 16 && dy < 29 && dx >= 7 && dx < WIDTH - 7) {
            tab(dx >= WIDTH / 2);
        } else if (creative && dy >= height() - 15) {
            if (dx < 24) scroll(-1);
            if (dx >= WIDTH - 24) scroll(1);
        } else {
            if (creative) search.mouseClicked(x, y, button);
            int index = indexAt(x, y);
            if (index < 0) return;
            IBlockState state = stateOf(slot(index));
            if (selectable(state)) {
                model.useBlock(purpose, state);
                close.run();
            }
        }
    }

    void key(char ch, int code) {
        if (code == Keyboard.KEY_ESCAPE || !search.isFocused() && EditorKeys.INVENTORY.isActiveAndMatches(code)) {
            close.run();
        } else if (creative && code == Keyboard.KEY_PRIOR) scroll(-1);
        else if (creative && code == Keyboard.KEY_NEXT) scroll(1);
        else if (creative) {
            String previous = search.getText();
            search.textboxKeyTyped(ch, code);
            if (!previous.equals(search.getText())) filter();
        }
    }

    void scroll(int delta) { if (creative) page = MathHelper.clamp(page + delta, 0, pages() - 1); }

    String draw(int mx, int my, int w, int h) {
        FontRenderer font = mc.fontRenderer;
        drawRect(0, 0, w, h, 0x62000000);
        drawRect(left - 1, top - 1, left + WIDTH + 1, top + height() + 1, EditorArt.RULE);
        drawRect(left, top, left + WIDTH, top + height(), 0xff191c22);
        drawRect(left, top, left + WIDTH, top + 13, EditorArt.TAB);
        font.drawString(EditorDesk.tr(purpose == Pick.MASK ? "ksu.inventory.mask" : "ksu.inventory.material"),
                left + 6, top + 2, EditorArt.TEXT);
        EditorArt.icon("actions/exit", left + WIDTH - 13, top + 1, 11, true);

        drawTab(7, WIDTH / 2 - 1, "ksu.inventory.player", !creative);
        if (mc.player.capabilities.isCreativeMode) drawTab(WIDTH / 2, WIDTH - 7, "ksu.inventory.creative", creative);
        if (creative) {
            drawRect(left + 7, top + 31, left + WIDTH - 7, top + 44, EditorArt.SLOT);
            if (search.getText().isEmpty()) font.drawString(EditorDesk.tr("ksu.inventory.search"), search.x + 3,
                    search.y, EditorArt.MUTED);
            search.drawTextBox();
        }

        int hovered = indexAt(mx, my);
        String tip = "";
        for (int i = 0; i < PAGE; i++) {
            int x = left + 7 + i % COLUMNS * CELL, y = rowTop(i / COLUMNS);
            ItemStack stack = slot(i);
            boolean enabled = !stack.isEmpty() && (creative || selectable(stateOf(stack)));
            drawRect(x, y, x + CELL - 1, y + CELL - 1, i == hovered && enabled ? EditorArt.HOVER : EditorArt.SLOT);
            if (stack.isEmpty()) continue;
            EditorArt.item(stack, x + 1, y + 1, 15, !creative);
            if (!enabled) drawRect(x, y, x + CELL - 1, y + CELL - 1, 0x95202329);
            if (i == hovered) tip = stack.getDisplayName() + (enabled ? "" : " · " + EditorDesk.tr(
                    purpose == Pick.MATERIAL ? "ksu.result.material" : "ksu.inventory.blockOnly"));
        }
        if (creative) {
            int y = top + height() - 14;
            String counter = matches.isEmpty() ? EditorDesk.tr("ksu.inventory.noMatches") : (page + 1) + " / " + pages();
            font.drawString(counter, left + (WIDTH - font.getStringWidth(counter)) / 2, y + 2, EditorArt.MUTED);
            EditorArt.icon("actions/previous", left + 8, y, 12, page > 0);
            EditorArt.icon("actions/next", left + WIDTH - 20, y, 12, page + 1 < pages());
        }
        return tip;
    }

    private void drawTab(int x1, int x2, String key, boolean selected) {
        drawRect(left + x1, top + 16, left + x2, top + 29, selected ? EditorArt.TAB : EditorArt.SLOT);
        mc.fontRenderer.drawString(EditorDesk.tr(key), left + x1 + 4, top + 18, selected ? EditorArt.TEXT : EditorArt.MUTED);
    }
}
