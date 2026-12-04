package dev.ksu.editor.tool;

/** Terrain compares the original surface block. A line compares each destination block. */
public enum Mask {
    OFF, ONLY, EXCEPT;

    public boolean accepts(int candidate, java.util.Set<Integer> samples) {
        return this == OFF || samples.contains(candidate) == (this == ONLY);
    }

    public static int sample(net.minecraft.block.state.IBlockState state) {
        if (state.getBlock() == net.minecraft.init.Blocks.AIR) return 0;
        return ~dev.ksu.editor.structure.StructureData.encode(state);
    }
    public static net.minecraft.block.state.IBlockState state(int sample) {
        return sample < 0 ? dev.ksu.editor.structure.StructureData.decode(~sample)
                : net.minecraft.block.Block.getBlockById(sample).getDefaultState();
    }
    public boolean accepts(net.minecraft.block.state.IBlockState state,java.util.Set<Integer> samples) {
        if (this == OFF) return true;
        boolean found = samples.contains(net.minecraft.block.Block.getIdFromBlock(state.getBlock())) || samples.contains(sample(state));
        return found == (this == ONLY);
    }

    public Mask next() { return values()[(ordinal() + 1) % values().length]; }
}
