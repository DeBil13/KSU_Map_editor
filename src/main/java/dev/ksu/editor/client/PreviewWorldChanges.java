package dev.ksu.editor.client;

import dev.ksu.editor.EditorLog;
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
    private String cause;
    private long nextLog;

    void logRestart(String tool,BlockPos target,String fallback) {
        if (!EditorLog.debugEnabled()) return;
        long now = System.nanoTime();
        if (now - nextLog < 0) return;
        nextLog = now + 1_000_000_000L;
        EditorLog.debug("preview/"+tool,"Recalculate at " + target + ", reason=" + (cause == null ? fallback : cause));
    }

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
        cause = null;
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
        // Chunk.read replaces storage (including biomes) without individual block events.
        // NetHandlerPlayClient invalidates exactly the whole column after a chunk packet.
        if (ay != 0 || (by != 256 && by != 255) || (ax & 15) != 0 || (az & 15) != 0
                || bx != ax + 15 || bz != az + 15) return;
        if (!dirty && bx >= x0-1 && ax <= x1+1 && bz >= z0-1 && az <= z1+1) {
            dirty = true;
            if (EditorLog.debugEnabled()) cause = "chunk " + (ax >> 4) + "," + (az >> 4);
        }
    }

    // Lighting and render-only refreshes can continue for many frames after a large edit.
    // They do not change which cells a tool will write.
    @Override public void notifyLightSet(BlockPos p) {}

    @Override public void notifyBlockUpdate(World w,BlockPos p,IBlockState old,IBlockState next,int flags) {
        if (dirty || old == next || (old != null && old.equals(next))) return;
        if (p.getX() >= x0-1 && p.getX() <= x1+1 && p.getY() >= y0-1 && p.getY() <= y1+1
                && p.getZ() >= z0-1 && p.getZ() <= z1+1) {
            dirty = true;
            if (EditorLog.debugEnabled()) cause = "block " + p;
        }
    }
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
