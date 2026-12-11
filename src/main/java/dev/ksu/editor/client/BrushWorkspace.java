package dev.ksu.editor.client;

import dev.ksu.editor.network.EditRequest;
import dev.ksu.editor.network.EditorReply;
import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.brush.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Biomes;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

/** Local resource library for one editor session. Large stamp data is uploaded only on changes. */
final class BrushWorkspace {
    enum Page { TOOL, FILTERS, RESOURCES }
    Page page = Page.TOOL;
    BrushAssets assets = BrushAssets.EMPTY;
    final List<String> stampNames = new ArrayList<>();
    int materialIndex, stampIndex;
    boolean editingStamp;
    int biome = Biome.getIdForBiome(Biomes.PLAINS);
    BlockPos pivot;
    StructureData clipboard;
    long revision, seed;
    private int outstanding;
    private boolean batchFailed;
    private long uploaded = -1, submitted = -1;

    BrushWorkspace(long seed) { this.seed = seed; }

    void material(IBlockState state) {
        List<BrushAssets.Material> entries = new ArrayList<>(assets.materials);
        for (int i=0; i<entries.size(); i++) {
            if (entries.get(i).state == state) { materialIndex = i; return; }
        }
        entries.add(new BrushAssets.Material(state,100));
        materialIndex = entries.size()-1;
        assets = new BrushAssets(entries,assets.stamps);
        revision++;
    }

    void stamp(String name, StructureData structure, ItemStack item) {
        List<BrushAssets.Stamp> entries = new ArrayList<>(assets.stamps);
        entries.add(new BrushAssets.Stamp(structure,item.isEmpty() ? null : item.getItem(),item.isEmpty() ? 0 : item.getMetadata(),
                100,false,0,0,true,64));
        stampNames.add(name);
        stampIndex = entries.size()-1;
        assets = new BrushAssets(assets.materials,entries);
        revision++;
    }

    void usePalette(List<BrushAssets.Material> entries) {
        assets = new BrushAssets(entries,assets.stamps);
        materialIndex = 0;
        revision++;
    }

    void weight(int value) {
        List<BrushAssets.Material> entries = new ArrayList<>(assets.materials);
        entries.set(materialIndex,new BrushAssets.Material(entries.get(materialIndex).state,value));
        assets = new BrushAssets(entries,assets.stamps);
        revision++;
    }

    void configure(BrushAssets.Stamp stamp) {
        List<BrushAssets.Stamp> entries = new ArrayList<>(assets.stamps);
        entries.set(stampIndex,stamp);
        assets = new BrushAssets(assets.materials,entries);
        revision++;
    }

    void remove(boolean stamp) {
        if (stamp) {
            List<BrushAssets.Stamp> entries = new ArrayList<>(assets.stamps);
            stampNames.remove(stampIndex);
            entries.remove(stampIndex);
            stampIndex = Math.max(0,Math.min(stampIndex,entries.size()-1));
            assets = new BrushAssets(assets.materials,entries);
        } else {
            List<BrushAssets.Material> entries = new ArrayList<>(assets.materials);
            entries.remove(materialIndex);
            materialIndex = Math.max(0,Math.min(materialIndex,entries.size()-1));
            assets = new BrushAssets(entries,assets.stamps);
        }
        revision++;
    }

    boolean hasPendingStroke() { return outstanding > 0; }

    EditRequest request(EditorModel model, BlockPos target, EnumFacing face, boolean send) {
        EditRequest r = new EditRequest(EditRequest.Action.APPLY,model.token);
        r.a = r.b = target;
        r.settings = model.settings().snapshot();
        r.material = model.material == null ? -1 : StructureData.encode(model.material);
        r.mask = model.mask;
        r.maskBlocks = model.maskBlocks;
        r.dab = new BrushDab();
        r.dab.face = face == null ? EnumFacing.UP : face;
        r.dab.biome = biome;
        r.dab.seed = seed;
        int group = BrushOptions.usesPalette(r.settings) ? 1 : BrushOptions.stamps(r.settings) ? 2 : 0;
        r.dab.revision = revision * 3 + group;
        r.dab.pivot = pivot;
        if (send) {
            boolean needsUpload = r.dab.revision != (outstanding == 0 ? uploaded : submitted);
            outstanding++;
            seed = BrushNoise.mix(seed+1);
            submitted = r.dab.revision;
            if (needsUpload) {
                if (group == 1) r.dab.upload = new BrushAssets(assets.materials,java.util.Collections.emptyList());
                else if (group == 2) r.dab.upload = new BrushAssets(java.util.Collections.emptyList(),assets.stamps);
                else r.dab.upload = BrushAssets.EMPTY;
            }
        }
        return r;
    }

    boolean reply(EditorReply.Result result) {
        if (result == EditorReply.Result.OPENED) {
            outstanding = 0;
            batchFailed = false;
            submitted = uploaded = -1;
        }
        if (outstanding == 0) return false;
        if (result != EditorReply.Result.CHANGED && result != EditorReply.Result.NO_CHANGE) batchFailed = true;
        if (--outstanding == 0) {
            uploaded = batchFailed ? -1 : submitted;
            submitted = -1;
            batchFailed = false;
        }
        return outstanding > 0;
    }
}
