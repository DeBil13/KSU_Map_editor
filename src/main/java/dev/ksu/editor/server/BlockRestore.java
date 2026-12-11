package dev.ksu.editor.server;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import java.util.function.Consumer;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

/** Install a snapshot like loading a chunk: all states first, then tile data, then client updates. */
final class BlockRestore {
    private final Consumer<TileEntity> authorize;
    private final World world;
    private final Set<Chunk> dirty = new HashSet<>();
    private final List<BlockPos> positions = new ArrayList<>();
    private final List<BlockSnapshot> targets = new ArrayList<>();
    private final List<IBlockState> previous = new ArrayList<>();

    BlockRestore(EntityPlayerMP player) {
        this(player.getServerWorld(),tile -> BlockSnapshot.checkAccess(player,tile));
    }

    BlockRestore(World world, Consumer<TileEntity> authorize) {
        this.world = world;
        this.authorize = authorize;
    }

    void state(BlockPos pos, BlockSnapshot target) {
        Chunk chunk = world.getChunk(pos);
        IBlockState before = chunk.getBlockState(pos);
        TileEntity tile = chunk.getTileEntity(pos,Chunk.EnumCreateEntityType.CHECK);
        if (tile != null) {
            chunk.removeTileEntity(pos);
            world.loadedTileEntityList.remove(tile);
            world.tickableTileEntities.remove(tile);
        }
        if (before != target.state) {
            int index = pos.getY() >> 4;
            ExtendedBlockStorage[] sections = chunk.getBlockStorageArray();
            if (sections[index] == Chunk.NULL_BLOCK_STORAGE)
                sections[index] = new ExtendedBlockStorage(index << 4,world.provider.hasSkyLight());
            sections[index].set(pos.getX() & 15,pos.getY() & 15,pos.getZ() & 15,target.state);
            dirty.add(chunk);
        }
        chunk.markDirty();
        positions.add(pos);
        targets.add(target);
        previous.add(before);
    }

    void finish() {
        for (int i=0; i<positions.size(); i++) {
            BlockSnapshot target = targets.get(i);
            if (target.state.getBlock().hasTileEntity(target.state)) {
                BlockPos pos = positions.get(i);
                world.setTileEntity(pos,target.create(world,pos,authorize));
            }
        }
        for (Chunk chunk : dirty) {
            java.util.Arrays.fill(chunk.getHeightMap(),0);
            chunk.generateSkylightMap();
        }
        for (int i=0; i<positions.size(); i++) {
            BlockPos pos = positions.get(i);
            if (previous.get(i) != targets.get(i).state && !world.checkLight(pos)) {
                // Lighting can require neighboring chunks that were not part of the edit.
                world.getChunk(pos).setLightPopulated(false);
            }
            world.notifyBlockUpdate(pos,previous.get(i),targets.get(i).state,2);
        }
    }
}
