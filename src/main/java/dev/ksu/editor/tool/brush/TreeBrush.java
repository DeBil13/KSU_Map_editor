package dev.ksu.editor.tool.brush;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.feature.*;

/** Vanilla generators write to an overlay; only a completed tree is proposed for history. */
final class TreeBrush extends World {
    private final BrushPlanner brush;
    private final Map<BlockPos,IBlockState> changes = new LinkedHashMap<>();

    TreeBrush(BrushPlanner brush) {
        super(null,brush.world.getWorldInfo(),new WorldProviderSurface(),brush.world.profiler,false);
        this.brush = brush;
    }
    @Override protected IChunkProvider createChunkProvider() { return null; }
    @Override protected boolean isChunkLoaded(int x,int z,boolean empty) { return brush.world.isBlockLoaded(new BlockPos(x*16,64,z*16)); }
    @Override public IBlockState getBlockState(BlockPos pos) {
        if (pos.getY()<0 || pos.getY()>255) return Blocks.AIR.getDefaultState();
        IBlockState staged = changes.get(pos);
        if (staged != null) return staged;
        BrushPlan.Cell planned = brush.plan.blocks.get(pos);
        return planned == null ? brush.surface.state(pos) : planned.state;
    }
    @Override public boolean setBlockState(BlockPos pos,IBlockState state,int flags) {
        if (pos.getY()<0 || pos.getY()>255) return false;
        brush.read(pos);
        changes.put(pos.toImmutable(),state);
        return true;
    }
    void plantAt(BlockPos sample) {
        BlockPos center = brush.request.a;
        int spacing = brush.settings.get(BrushOptions.SPACING);
        if (!atSite(sample,center,spacing,brush.settings.get(BrushOptions.TREE_SPREAD),brush.dab.seed)) return;
        brush.copies(sample,(soil,bits) -> {
            if (soil.getY() >= 255 || !brush.filter(soil,soil)) return;
            changes.clear();
            IBlockState ground = getBlockState(soil);
            if (!ground.getBlock().canSustainPlant(ground,this,soil,net.minecraft.util.EnumFacing.UP,
                    (net.minecraftforge.common.IPlantable)Blocks.SAPLING)) return;
            if (!getBlockState(soil.up()).getBlock().isReplaceable(this,soil.up())) return;
            Random random = new Random(BrushNoise.mix(brush.dab.seed ^ sample.toLong()));
            if (!generator().generate(this,random,soil.up())) return;
            changes.forEach((pos,state) -> {
                if (brush.clip == null || brush.clip.contains(pos)) brush.placeCell(pos,0,state,null,false);
            });
        });
    }

    static boolean atSite(BlockPos sample,BlockPos center,int spacing,int spread,long seed) {
        long dx = (long)sample.getX()-center.getX(), dz = (long)sample.getZ()-center.getZ();
        if (spread == 0) return dx % spacing == 0 && dz % spacing == 0;
        int left = Math.min(spread,spacing/2), right = Math.min(spread,(spacing-1)/2);
        long gridX = Math.floorDiv(dx + spacing/2,spacing)*spacing;
        long gridZ = Math.floorDiv(dz + spacing/2,spacing)*spacing;
        long key = BrushNoise.mix(gridX+center.getX()) ^ Long.rotateLeft(BrushNoise.mix(gridZ+center.getZ()),32);
        long range = 1L + left + right;
        return dx-gridX == (long)(BrushNoise.unit(seed,key,8)*range)-left
                && dz-gridZ == (long)(BrushNoise.unit(seed,key,9)*range)-left;
    }

    private WorldGenAbstractTree generator() {
        WorldGenAbstractTree generator;
        switch (brush.settings.get(BrushOptions.TREE)) {
            case "birch": generator = new WorldGenBirchTree(false,false); break;
            case "spruce": generator = new WorldGenTaiga2(false); break;
            case "dark_oak": generator = new WorldGenCanopyTree(false); break;
            case "acacia": generator = new WorldGenSavannaTree(false); break;
            case "jungle": generator = new WorldGenTrees(false,6,Blocks.LOG.getStateFromMeta(3),Blocks.LEAVES.getStateFromMeta(3),true); break;
            default: generator = new WorldGenTrees(false);
        }
        return generator;
    }
}
