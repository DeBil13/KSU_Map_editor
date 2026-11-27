package dev.ksu.editor.client;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import dev.ksu.editor.tool.Box;

import dev.ksu.editor.structure.StructureAction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.input.Keyboard;
import static dev.ksu.editor.client.EditorDesk.tr;

/** Commands bound to the object hit on invocation. Selection and placement edits use their existing transactions. */
final class WorldContext extends DeskDialog {
    private final List<String> labels = new ArrayList<>();
    private final List<Runnable> actions = new ArrayList<>();
    private final Runnable close;
    String title;
    private BlockPos block;
    BooleanSupplier valid = () -> true;

    static WorldContext material(EditorModel m,IBlockState state,Runnable close) {
        WorldContext menu = new WorldContext(close);
        menu.title = EditorModel.stateName(state);
        menu.add("ksu.context.material",() -> m.useBlock(EditorModel.Pick.MATERIAL,state));
        menu.add("ksu.brush.addMaterial",() -> m.useBlock(EditorModel.Pick.PALETTE,state));
        menu.add("ksu.key.mask",() -> m.useBlock(EditorModel.Pick.MASK,state));
        return menu;
    }

    static WorldContext resource(BrushWorkspace b,boolean stamp,String name,int index,Runnable edit,Runnable close) {
        WorldContext menu = new WorldContext(close);
        menu.title = name;
        long rev = b.revision;
        menu.valid = () -> rev == b.revision && index == (stamp ? b.stampIndex : b.materialIndex);
        menu.add("ksu.dialog.brush_entry",edit);
        menu.add("ksu.brush.remove",() -> b.remove(stamp));
        return menu;
    }

    private WorldContext(Runnable close) { this.close = close; }

    static WorldContext create(EditorScreen screen,int x,int y,double scale,Runnable close) {
        WorldContext menu = new WorldContext(close);
        EditorModel m = screen.model;
        Placement p = m.placement;
        if (p != null) {
            menu.title = tr("ksu.ui.operations");
            if (p.canMove()) {
                menu.add("ksu.dialog.position",() -> screen.openDialog(EditorDialog.Mode.POSITION,null));
                menu.add("ksu.context.rotate",() -> m.orient(p.orientation.rotate(p.axis,1)));
                menu.add("ksu.context.mirror",() -> m.orient(p.orientation.mirror(p.axis)));
            }
            menu.add("ksu.dialog.ok",() -> m.structure(StructureAction.CONFIRM,null));
            menu.add("ksu.context.cancel",() -> m.structure(StructureAction.CANCEL,null));
            return menu;
        }
        RayTraceResult hit = screen.worldOverlay.pick(x,y);
        ClientToolControls controls = ClientToolControls.active(m);
        if (controls != null && controls.context(menu,screen,x,y,scale,hit)) return menu;
        menu.title = hit == null ? tr(m.tool.key()) : EditorModel.stateName(Minecraft.getMinecraft().world.getBlockState(hit.getBlockPos()));
        if (hit != null) {
            menu.block = hit.getBlockPos();
            menu.add("ksu.context.material",() -> m.sample(EditorModel.Pick.MATERIAL,hit));
            menu.add("ksu.key.mask",() -> m.sample(EditorModel.Pick.MASK,hit));
            if (controls != null) controls.blockActions(menu,m,hit);
        }
        if (m.hasClipboard) menu.add("ksu.context.paste",() -> m.structure(StructureAction.PASTE,null));
        if (menu.actions.isEmpty()) menu.add("ksu.ui.options",screen.desk::showInspector);
        return menu;
    }

    void highlight(Vec3d camera) {
        if (block != null) WorldOverlay.outline(new Box(block,block),camera,.55f,.85f,1f);
    }

    void add(String key,Runnable action) { labels.add(tr(key)); actions.add(action); }
    boolean current() { return valid.getAsBoolean(); }
    int panelWidth() { return 142; }
    int panelHeight() { return 16+14*actions.size(); }
    boolean takesKey(char ch,int code) { return code == Keyboard.KEY_ESCAPE; }
    void key(char ch,int code) { if (code == Keyboard.KEY_ESCAPE) close.run(); }
    void click(int x,int y,int button) {
        if (button != 0) return;
        if (y < top+14) { close.run(); return; }
        int row = (y-top-15)/14;
        if (y < top+15 || row >= actions.size()) return;
        boolean available = current();
        close.run();
        if (available) actions.get(row).run();
    }
    String draw(int x,int y,int w,int h) {
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        drawRect(left,top,left+panelWidth(),top+panelHeight(),EditorArt.PANEL);
        drawRect(left,top,left+panelWidth(),top+14,EditorArt.TAB);
        font.drawString(font.trimStringToWidth(title,panelWidth()-20),left+4,top+3,EditorArt.TEXT);
        EditorArt.icon("actions/exit",left+panelWidth()-14,top+1,12,true);
        for (int i=0; i<labels.size(); i++) {
            int row = top+15+i*14;
            if (contains(x,y) && y >= row && y < row+14) drawRect(left+1,row,left+panelWidth()-1,row+14,EditorArt.HOVER);
            font.drawString(font.trimStringToWidth(labels.get(i),panelWidth()-8),left+4,row+3,EditorArt.TEXT);
        }
        int row = (y-top-15)/14;
        return contains(x,y) && y >= top+15 && row < labels.size()
                && font.getStringWidth(labels.get(row)) > panelWidth()-8 ? labels.get(row) : "";
    }
}
