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

    private TreeBrush(BrushPlanner brush) {
        super(null,brush.world.getWorldInfo(),new WorldProviderSurface(),brush.world.profiler,false);
        this.brush = brush;
    }
    @Override protected IChunkProvider createChunkProvider() { return null; }
    @Override protected boolean isChunkLoaded(int x,int z,boolean empty) { return brush.world.isBlockLoaded(new BlockPos(x*16,64,z*16)); }
    @Override public IBlockState getBlockState(BlockPos pos) {
        if (pos.getY()<0 || pos.getY()>255) return Blocks.AIR.getDefaultState();
        IBlockState staged = changes.get(pos);
        return staged != null ? staged : brush.surface.state(pos);
    }
    @Override public boolean setBlockState(BlockPos pos,IBlockState state,int flags) {
        if (pos.getY()<0 || pos.getY()>255) return false;
        brush.read(pos);
        changes.put(pos.toImmutable(),state);
        return true;
    }
    static void paint(BrushPlanner brush) {
        BlockPos soil = brush.request.a;
        if (!brush.hit(soil,0) || !brush.filter(soil,soil) || soil.getY()>=255) return;
        WorldGenAbstractTree generator;
        switch (brush.settings.get(BrushOptions.TREE)) {
            case "birch": generator = new WorldGenBirchTree(false,false); break;
            case "spruce": generator = new WorldGenTaiga2(false); break;
            case "dark_oak": generator = new WorldGenCanopyTree(false); break;
            case "acacia": generator = new WorldGenSavannaTree(false); break;
            case "jungle": generator = new WorldGenTrees(false,6,Blocks.LOG.getStateFromMeta(3),Blocks.LEAVES.getStateFromMeta(3),true); break;
            default: generator = new WorldGenTrees(false);
        }
        TreeBrush overlay = new TreeBrush(brush);
        if (generator.generate(overlay,new Random(brush.dab.seed),soil.up()))
            overlay.changes.forEach((pos,state) -> brush.block(pos,state,null,false,soil,soil));
    }
}
