package dev.ksu.editor.client;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IWorldEventListener;
import net.minecraft.world.World;

/** Invalidate the cached dab when one of its world reads or a model neighbour changes. */
final class PreviewWorldChanges implements IWorldEventListener {
    private World world;
    private int x0,y0,z0,x1,y1,z1;
    boolean dirty;

    void attach(World next) {
        if (world == next) return;
        if (world != null) world.removeEventListener(this);
        world = next;
        if (world != null) world.addEventListener(this);
        dirty = true;
    }

    void reset(BlockPos anchor) {
        x0 = x1 = anchor.getX();
        y0 = y1 = anchor.getY();
        z0 = z1 = anchor.getZ();
        dirty = false;
    }

    void include(BlockPos p) {
        x0 = Math.min(x0, p.getX());
        x1 = Math.max(x1, p.getX());
        y0 = Math.min(y0, p.getY());
        y1 = Math.max(y1, p.getY());
        z0 = Math.min(z0, p.getZ());
        z1 = Math.max(z1, p.getZ());
    }

    @Override public void markBlockRangeForRenderUpdate(int ax,int ay,int az,int bx,int by,int bz) {
        if (bx >= x0-1 && ax <= x1+1 && by >= y0-1 && ay <= y1+1 && bz >= z0-1 && az <= z1+1) dirty = true;
    }

    @Override public void notifyLightSet(BlockPos p) {
        markBlockRangeForRenderUpdate(p.getX(),p.getY(),p.getZ(),p.getX(),p.getY(),p.getZ());
    }

    @Override public void notifyBlockUpdate(World w,BlockPos p,IBlockState old,IBlockState next,int flags) { notifyLightSet(p); }
    @Override public void playSoundToAllNearExcept(EntityPlayer p,SoundEvent s,SoundCategory c,double x,double y,double z,float v,float pitch) {}
    @Override public void playRecord(SoundEvent s,BlockPos p) {}
    @Override public void spawnParticle(int i,boolean a,double x,double y,double z,double u,double v,double w,int... args) {}
    @Override public void spawnParticle(int i,boolean a,boolean b,double x,double y,double z,double u,double v,double w,int... args) {}
    @Override public void onEntityAdded(Entity e) {}
    @Override public void onEntityRemoved(Entity e) {}
    @Override public void broadcastSound(int i,BlockPos p,int data) {}
    @Override public void playEvent(EntityPlayer player,int i,BlockPos p,int data) {}
    @Override public void sendBlockBreakProgress(int id,BlockPos p,int stage) {}
}
