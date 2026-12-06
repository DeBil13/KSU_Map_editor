package dev.ksu.editor.client;
import dev.ksu.editor.tool.Tool;
import net.minecraft.util.math.RayTraceResult;

import dev.ksu.editor.tool.ToolParameter;
import dev.ksu.editor.tool.brush.BrushAssets;
import dev.ksu.editor.tool.brush.BrushOptions;
import java.util.function.Consumer;
import net.minecraft.item.ItemStack;
import net.minecraft.world.biome.Biome;
import static dev.ksu.editor.client.EditorDesk.tr;
import static dev.ksu.editor.client.BrushWorkspace.Page;
import java.util.Locale;

final class BrushControls extends ClientToolControls {
    @Override void blockActions(WorldContext menu,EditorModel m,RayTraceResult hit) {
        if (m.tool == Tool.BRUSH) {
            menu.add("ksu.key.height",() -> m.sample(EditorModel.Pick.HEIGHT,hit));
            menu.add("ksu.brush.sampleBiome",() -> m.sample(EditorModel.Pick.BIOME,hit));
        }
        menu.add("ksu.context.pivot",() -> m.sample(EditorModel.Pick.PIVOT,hit));
    }

    @Override void header(FloatingPanel p, EditorModel m, Consumer<EditorDialog.Mode> dialog) {
        if (m.tool == Tool.SCULPT && m.brush.page == Page.RESOURCES) m.brush.page = Page.TOOL;
        for (Page page : Page.values()) {
            if (page == Page.RESOURCES && !BrushOptions.stamps(m.settings()) && !BrushOptions.mode(m.settings(),"paint")
                    && !BrushOptions.mode(m.settings(),"biome")) continue;
            String icon = page == Page.TOOL ? "height" : page == Page.FILTERS ? "mask" : "import";
            p.tile("actions/"+icon,ItemStack.EMPTY,tr("ksu.brush.page."+page.name().toLowerCase(Locale.ROOT)),
                    m.brush.page == page,() -> m.brush.page = page);
        }
        if (m.brush.page == Page.TOOL) {
            choice(p,m,BrushOptions.operation(m.tool),() -> dialog.accept(EditorDialog.Mode.BRUSH_MODE));
            if (BrushOptions.TREE.visible(m.settings())) choice(p,m,BrushOptions.TREE,() -> dialog.accept(EditorDialog.Mode.BRUSH_TREE));
            choice(p,m,BrushOptions.form(m.tool),() -> dialog.accept(EditorDialog.Mode.BRUSH_SHAPE));
        }
    }

    private void choice(FloatingPanel panel, EditorModel model, ToolParameter.Choice parameter, Runnable open) {
        panel.row(tr(parameter.key()+"."+model.settings().get(parameter)),"actions/next",ItemStack.EMPTY,
                tr(parameter.key()+".tip"),false,open);
    }

    @Override boolean shows(ToolParameter<?> parameter, EditorModel m) {
        return parameter != BrushOptions.TREE && parameter != BrushOptions.operation(m.tool) && parameter != BrushOptions.form(m.tool) && m.brush.page != Page.RESOURCES && (m.brush.page == Page.FILTERS) == BrushOptions.filters(parameter);
    }

    @Override void populate(FloatingPanel p, EditorModel m, Consumer<EditorDialog.Mode> dialog) {
        BrushWorkspace b = m.brush;
        if (b.page == Page.FILTERS) {
            String center = b.pivot == null ? tr("ksu.brush.autoCenter") : b.pivot.getX()+" "+b.pivot.getY()+" "+b.pivot.getZ();
            p.row(center,"actions/axis",ItemStack.EMPTY,tr("ksu.brush.pickPivot"),m.pick == EditorModel.Pick.PIVOT,
                    () -> m.arm(EditorModel.Pick.PIVOT));
            p.tile("actions/clear",ItemStack.EMPTY,tr("ksu.brush.resetPivot"),false,b.pivot == null ? null : () -> b.pivot = null);
            return;
        }
        boolean stamps = BrushOptions.stamps(m.settings());
        if (b.page == Page.TOOL) {
            if (stamps || BrushOptions.mode(m.settings(),"paint") || BrushOptions.mode(m.settings(),"biome"))
                p.row(tr("ksu.brush.page.resources"),"actions/import",ItemStack.EMPTY,tr("ksu.brush.page.resources"),
                        false,() -> b.page = Page.RESOURCES);
            return;
        }
        if (BrushOptions.mode(m.settings(),"biome")) {
            Biome biome = Biome.getBiome(b.biome);
            p.row(biome == null ? "—" : biome.getBiomeName(),"actions/mask",ItemStack.EMPTY,tr("ksu.dialog.brush_biome"),
                    false,() -> dialog.accept(EditorDialog.Mode.BRUSH_BIOME));
            p.row(tr("ksu.brush.sampleBiome"),"actions/height",ItemStack.EMPTY,tr("ksu.brush.sampleBiome"),
                    m.pick == EditorModel.Pick.BIOME,() -> m.arm(EditorModel.Pick.BIOME));
            return;
        }
        if (stamps) {
            p.row(tr("ksu.brush.file"),"actions/import",ItemStack.EMPTY,tr("ksu.brush.file"),false,
                    () -> dialog.accept(EditorDialog.Mode.BRUSH_FILE));
            p.row(tr("ksu.brush.clip"),"actions/paste",ItemStack.EMPTY,tr("ksu.brush.clip"),false,
                    b.clipboard == null ? null : () -> b.stamp(tr("ksu.brush.clip"),b.clipboard,ItemStack.EMPTY));
            p.row(tr("ksu.brush.item"),"actions/plus",ItemStack.EMPTY,tr("ksu.brush.item"),false,
                    () -> dialog.accept(EditorDialog.Mode.BRUSH_ITEM));
        } else {
            p.tile("actions/import",ItemStack.EMPTY,tr("ksu.dialog.palette_open"),false,
                    () -> dialog.accept(EditorDialog.Mode.PALETTE_OPEN));
            p.tile("actions/export",ItemStack.EMPTY,tr("ksu.dialog.palette_save"),false,
                    b.assets.materials.isEmpty() ? null : () -> dialog.accept(EditorDialog.Mode.PALETTE_SAVE));
            p.row(tr("ksu.brush.addMaterial"),"actions/plus",ItemStack.EMPTY,tr("ksu.brush.addMaterial"),false,
                    () -> dialog.accept(EditorDialog.Mode.BRUSH_MATERIAL));
        }
        int size = stamps ? b.assets.stamps.size() : b.assets.materials.size();
        if (size == 0) return;
        int index = stamps ? b.stampIndex : b.materialIndex;
        BrushAssets.Material material = stamps ? null : b.assets.materials.get(index);
        String name = stamps ? b.stampNames.get(index) : EditorModel.stateName(material.state);
        Runnable edit = () -> {
            b.editingStamp = stamps;
            dialog.accept(EditorDialog.Mode.BRUSH_ENTRY);
        };
        p.row((index+1)+"/"+size+" "+name, stamps ? "actions/import" : null,
                stamps ? ItemStack.EMPTY : EditorArt.stack(material.state),name+" · "+tr("ksu.dialog.brush_entry"),false,edit);
        p.context(close -> WorldContext.resource(b,stamps,name,index,edit,close));
        p.tile("actions/previous",ItemStack.EMPTY,tr("ksu.brush.previous"),false,size <= 1 ? null : () -> {
            if (stamps) b.stampIndex = (index+size-1)%size; else b.materialIndex = (index+size-1)%size;
        });
        p.tile("actions/next",ItemStack.EMPTY,tr("ksu.brush.next"),false,size <= 1 ? null : () -> {
            if (stamps) b.stampIndex = (index+1)%size; else b.materialIndex = (index+1)%size;
        });
        p.tile("actions/delete",ItemStack.EMPTY,tr("ksu.brush.remove"),false,() -> b.remove(stamps));
    }

    @Override long revision(EditorModel m) {
        return m.brush.revision * 31 + m.brush.page.ordinal();
    }
}
