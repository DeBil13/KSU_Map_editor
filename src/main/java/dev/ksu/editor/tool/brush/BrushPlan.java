package dev.ksu.editor.tool.brush;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.PathTool;
import java.util.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;

/** No world mutation takes place during planning. Server and ghost consume the same result. */
public final class BrushPlan {
    public static final class Cell {
        public final IBlockState state;
        public final NBTTagCompound tile;
        public final boolean fromStructure;
        Cell(IBlockState state, NBTTagCompound tile, boolean fromStructure) {
            this.state = state;
            this.tile = tile;
            this.fromStructure = fromStructure;
        }
    }
    public static final class Drop {
        public final BlockPos pos;
        public final BrushAssets.Stamp entry;
        public final int yaw;
        Drop(BlockPos pos, BrushAssets.Stamp entry, int yaw) { this.pos = pos; this.entry = entry; this.yaw = yaw; }
    }

    BrushRegion solidRegion;
    IBlockState solidMaterial;

    /** Models on a uniform shell must see the filled interior when checking neighbours. */
    public IBlockState stateAt(BlockPos pos) {
        Cell cell = blocks.get(pos);
        if (cell != null) return cell.state;
        return solidRegion != null && pos.getY()>=0 && pos.getY()<=255 && solidRegion.contains(pos) ? solidMaterial : null;
    }

    private java.util.function.Consumer<BlockPos> listener;

    public void onChange(java.util.function.Consumer<BlockPos> listener) { this.listener = listener; }

    public void previewBlock(BlockPos pos, IBlockState material) { block(pos,new Cell(material,null,false)); }

    void block(BlockPos pos, Cell value) {
        if (value == null) {
            if (blocks.remove(pos) == null) return;
        } else blocks.put(pos,value);
        changed(pos);
    }

    void changed(BlockPos pos) { if (listener != null) listener.accept(pos); }
    public final Map<BlockPos,Cell> blocks = new LinkedHashMap<>();
    public final Map<BlockPos,Integer> biomes = new LinkedHashMap<>();
    public final Map<UUID,Entity> removed = new LinkedHashMap<>();
    public final List<Drop> drops = new ArrayList<>();

    void checkSize(Limits limits) {
        long size = (long)blocks.size() + biomes.size() + removed.size() + drops.size();
        if (limits.exceeds(Limits.BLOCKS, size)) throw new PathTool.Rejected(PathTool.Problem.LIMIT);
    }
}
