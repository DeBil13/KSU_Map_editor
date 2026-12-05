package dev.ksu.editor.server;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.management.PlayerChunkMap;
import net.minecraft.server.management.PlayerChunkMapEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/** Supplemental vanilla chunk watches. The player's ordinary view remains owned by PlayerChunkMap. */
final class CameraChunks {
    // Forge 1.12 exposes lookup and membership, but its entry factory is private.
    private static final Method ENTRY = ReflectionHelper.findMethod(PlayerChunkMap.class, "getOrCreateEntry",
            "func_187302_c", int.class, int.class);
    private final EntityPlayerMP player;
    private final WorldServer world;
    private final Set<ChunkPos> extra = new HashSet<>();
    private final ArrayDeque<ChunkPos> pending = new ArrayDeque<>();
    private BlockPos eye;
    private int requested, cx, cz, radius = -1, bx, bz, bodyRadius;

    CameraChunks(EntityPlayerMP player) {
        this.player = player;
        world = player.getServerWorld();
    }

    BlockPos camera() { return eye == null ? player.getPosition() : eye; }

    boolean target(BlockPos pos, int distance) {
        if (distance >= 2 && distance <= 32 && pos.getY() >= 0 && pos.getY() <= 255
                && world.getWorldBorder().contains(pos) && inReach(pos)) {
            eye = pos;
            requested = distance;
            return true;
        }
        return false;
    }

    private boolean inReach(BlockPos pos) {
        long reach = ServerRules.reach();
        // The client quantizes the eye to whole blocks.
        return reach == 0 || player.getDistanceSq(pos) <= (reach + 2.0) * (reach + 2.0);
    }

    void tick() {
        if (eye == null) return;
        if (!inReach(eye)) { clear(); return; }
        int x = eye.getX() >> 4, z = eye.getZ() >> 4;
        // Use vanilla's cast before the shift, including its behavior at negative coordinates.
        int bodyX = (int) player.managedPosX >> 4, bodyZ = (int) player.managedPosZ >> 4;
        int serverRadius = MathHelper.clamp(player.getServer().getPlayerList().getViewDistance(), 3, 32);
        int r = Math.min(requested + 1, serverRadius);
        if (x != cx || z != cz || r != radius || bodyX != bx || bodyZ != bz || bodyRadius != serverRadius) {
            cx = x; cz = z; radius = r;
            bx = bodyX; bz = bodyZ; bodyRadius = serverRadius;
            rebuild();
        }
        PlayerChunkMap map = world.getPlayerChunkMap();
        for (int i = 0; i < 4 && !pending.isEmpty(); i++) {
            ChunkPos pos = pending.remove();
            PlayerChunkMapEntry entry = map.getEntry(pos.x, pos.z);
            if (entry == null) {
                try { entry = (PlayerChunkMapEntry) ENTRY.invoke(map, pos.x, pos.z); }
                catch (ReflectiveOperationException e) { throw new IllegalStateException("Cannot register camera chunk", e); }
            }
            if (!entry.containsPlayer(player)) entry.addPlayer(player);
            extra.add(pos);
        }
    }

    private boolean bodyWatches(ChunkPos pos) {
        return Math.abs(pos.x - bx) <= bodyRadius && Math.abs(pos.z - bz) <= bodyRadius;
    }

    private void rebuild() {
        pending.clear();
        for (Iterator<ChunkPos> it = extra.iterator(); it.hasNext();) {
            ChunkPos pos = it.next();
            if (bodyWatches(pos)) it.remove();
            else if (Math.abs(pos.x - cx) > radius || Math.abs(pos.z - cz) > radius) {
                unwatch(pos);
                it.remove();
            }
        }
        // Near rings first so the terrain under the camera arrives before the horizon.
        for (int d = 0; d <= radius; d++) {
            for (int dx = -d; dx <= d; dx++) {
                queue(cx + dx, cz - d);
                if (d > 0) queue(cx + dx, cz + d);
            }
            for (int dz = 1 - d; dz < d; dz++) {
                queue(cx - d, cz + dz);
                queue(cx + d, cz + dz);
            }
        }
    }

    private void queue(int x, int z) {
        ChunkPos pos = new ChunkPos(x, z);
        if (!bodyWatches(pos) && !extra.contains(pos)) pending.add(pos);
    }

    private void unwatch(ChunkPos pos) {
        PlayerChunkMapEntry entry = world.getPlayerChunkMap().getEntry(pos.x, pos.z);
        if (entry != null && entry.containsPlayer(player)) entry.removePlayer(player);
    }

    void clear() {
        bx = (int) player.managedPosX >> 4;
        bz = (int) player.managedPosZ >> 4;
        bodyRadius = MathHelper.clamp(player.getServer().getPlayerList().getViewDistance(), 3, 32);
        for (ChunkPos pos : extra) {
            if (player.world != world || !bodyWatches(pos)) unwatch(pos);
        }
        pending.clear();
        extra.clear();
        eye = null;
        radius = -1;
    }
}
