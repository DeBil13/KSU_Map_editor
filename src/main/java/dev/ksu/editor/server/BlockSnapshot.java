package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.structure.StructureData;
import java.util.Objects;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

/** A history entry compares both the block state and the contents of its tile. */
final class BlockSnapshot {
    final IBlockState state;
    final NBTTagCompound tag;

    BlockSnapshot(IBlockState state, NBTTagCompound tag) {
        this.state = state;
        this.tag = StructureData.at(tag, BlockPos.ORIGIN);
    }

    static BlockSnapshot capture(WorldServer world, BlockPos pos) {
        IBlockState state = world.getBlockState(pos);
        TileEntity tile = world.getTileEntity(pos);
        if (tile == null) return new BlockSnapshot(state,null);
        try {
            NBTTagCompound tag = tile.writeToNBT(new NBTTagCompound());
            if (tag == null || !tag.hasKey("id",8)) throw new EditFailure(Result.BLOCK_DATA);
            return new BlockSnapshot(state,tag);
        } catch (RuntimeException unreadable) { throw new EditFailure(Result.BLOCK_DATA); }
    }

    boolean same(BlockSnapshot other) {
        return state == other.state && Objects.equals(tag, other.tag);
    }

    static void checkAccess(EntityPlayerMP player, TileEntity tile) {
        if ((tile.onlyOpsCanSetNbt() || tile.restrictNBTCopy()) && !player.canUseCommandBlock())
            throw new EditFailure(Result.PROTECTED);
    }

    // Use the registered block's factory, never let an imported NBT id choose a tile class.
    private TileEntity create(EntityPlayerMP player, BlockPos pos) {
        WorldServer world = player.getServerWorld();
        TileEntity tile;
        try { tile = state.getBlock().createTileEntity(world, state); }
        catch (RuntimeException unsupported) { throw new EditFailure(Result.BLOCK_DATA); }
        if (tile == null) throw new EditFailure(Result.BLOCK_DATA);
        checkAccess(player, tile);
        tile.setWorld(world);
        tile.setPos(pos);
        if (tag != null) {
            if (!Objects.equals(new net.minecraft.util.ResourceLocation(tag.getString("id")), TileEntity.getKey(tile.getClass())))
                throw new EditFailure(Result.BLOCK_DATA);
            try { tile.readFromNBT(StructureData.at(tag, pos)); }
            catch (RuntimeException invalidData) { throw new EditFailure(Result.BLOCK_DATA); }
        }
        return tile;
    }

    void validate(EntityPlayerMP player, BlockPos pos) {
        try {
            if (state.getBlock().hasTileEntity(state)) create(player,pos);
            else if (tag != null) throw new EditFailure(Result.BLOCK_DATA);
        } catch (EditFailure failure) { throw failure; }
        catch (RuntimeException invalidData) { throw new EditFailure(Result.BLOCK_DATA); }
    }

    void write(EntityPlayerMP player, BlockPos pos) {
        WorldServer world = player.getServerWorld();
        TileEntity replacement = state.getBlock().hasTileEntity(state) ? create(player, pos) : null;
        IBlockState previous = world.getBlockState(pos);
        // Detach inventories before breakBlock can spill the contents already stored in history.
        if (world.getTileEntity(pos) != null) world.removeTileEntity(pos);
        if (state != previous && !world.setBlockState(pos, state, 2) && world.getBlockState(pos) != state)
            throw new EditFailure(Result.WRITE_FAILED,pos);
        if (replacement != null) {
            world.setTileEntity(pos, replacement);
            replacement.markDirty();
            world.notifyBlockUpdate(pos, previous, state, 2);
        }
    }
}
