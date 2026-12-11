package dev.ksu.editor.server;

import dev.ksu.editor.network.EditorReply.Result;
import dev.ksu.editor.tool.brush.BrushPlan;
import dev.ksu.editor.tool.brush.BrushPlanner;
import java.util.*;
import dev.ksu.editor.tool.BiomeColumns;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.play.server.SPacketChunkData;
import net.minecraft.server.management.PlayerChunkMapEntry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.chunk.Chunk;

/** Biomes and entities participate in the same transaction as stamped blocks. */
final class BrushWorldChanges {
    private final List<BiomeEdit> biomes = new ArrayList<>();
    private final List<EntityEdit> entities = new ArrayList<>();

    BrushWorldChanges(WorldServer world, BrushPlan plan) {
        Map<Chunk,int[]> snapshots = new HashMap<>();
        plan.biomes.forEach((pos,id) -> {
            Chunk chunk = world.getChunk(pos);
            int index = index(pos);
            biomes.add(new BiomeEdit(pos,snapshots.computeIfAbsent(chunk,BiomeColumns::snapshot)[index],id));
        });
        for (Entity entity : plan.removed.values()) entities.add(new EntityEdit(entity,false));
        for (BrushPlan.Drop drop : plan.drops) {
            EntityItem item = new EntityItem(world,drop.pos.getX()+.5,drop.pos.getY()+.1,drop.pos.getZ()+.5,
                    new ItemStack(drop.entry.item,1,drop.entry.metadata));
            item.motionX = item.motionY = item.motionZ = 0;
            item.rotationYaw = drop.yaw;
            item.setDefaultPickupDelay();
            entities.add(new EntityEdit(item,true));
        }
    }

    private static int index(BlockPos p) { return (p.getZ() & 15) << 4 | (p.getX() & 15); }
    int size() { return biomes.size() + entities.size(); }

    private static void allowed(EntityPlayerMP player, BlockPos pos) {
        ChangeSet.checkLocation(player,pos);
        if (!player.getServerWorld().isBlockModifiable(player,pos)) throw new EditFailure(Result.PROTECTED);
    }

    void check(EntityPlayerMP player,boolean forward) {
        for (BiomeEdit edit : biomes) allowed(player,edit.pos);
        for (EntityEdit edit : entities) edit.check(player,forward);
    }

    void apply(EntityPlayerMP player, boolean forward) {
        WorldServer world = player.getServerWorld();
        Map<Chunk,int[]> originals = new LinkedHashMap<>();
        Map<Chunk,int[]> updated = new LinkedHashMap<>();
        for (int i=0; i<biomes.size(); i++) {
            BiomeEdit edit = biomes.get(i);
            Chunk chunk = world.getChunk(edit.pos);
            int[] original = originals.computeIfAbsent(chunk,BiomeColumns::snapshot);
            updated.computeIfAbsent(chunk,key -> original.clone())[index(edit.pos)] = forward ? edit.after : edit.before;
        }
        Set<Chunk> dirty = new LinkedHashSet<>();
        int touched = 0;
        try {
            updated.forEach((chunk,ids) -> {
                dirty.add(chunk);
                BiomeColumns.install(chunk,ids);
            });
            for (EntityEdit edit : entities) { edit.write(world,forward); touched++; }
        } catch (RuntimeException failed) {
            for (int i=touched-1; i>=0; i--) entities.get(i).write(world,!forward);
            for (Chunk chunk : dirty) BiomeColumns.install(chunk,originals.get(chunk));
            throw failed;
        } finally {
            for (Chunk chunk : dirty) {
                chunk.markDirty();
                PlayerChunkMapEntry watchers = world.getPlayerChunkMap().getEntry(chunk.x,chunk.z);
                if (watchers != null) watchers.sendPacket(new SPacketChunkData(chunk,65535));
            }
        }
    }

    private static final class BiomeEdit {
        final BlockPos pos;
        final int before, after;
        BiomeEdit(BlockPos pos, int before, int after) { this.pos=pos; this.before=before; this.after=after; }
    }

    private static final class EntityEdit {
        final UUID id;
        final boolean addition;
        final ItemStack placedItem;
        BlockPos pos;
        NBTTagCompound data;

        EntityEdit(Entity entity, boolean addition) {
            this.id = entity.getUniqueID();
            this.addition = addition;
            placedItem = addition ? ((EntityItem)entity).getItem().copy() : ItemStack.EMPTY;
            snapshot(entity);
        }

        void snapshot(Entity entity) {
            NBTTagCompound tag = new NBTTagCompound();
            if (!entity.writeToNBTOptional(tag)) throw new EditFailure(Result.BLOCK_DATA);
            data = tag;
            pos = new BlockPos(entity.posX,entity.posY,entity.posZ);
        }

        void check(EntityPlayerMP player, boolean forward) {
            allowed(player,pos);
            WorldServer world = player.getServerWorld();
            Entity current = world.getEntityFromUuid(id);
            if (forward == addition) {
                if (world.getMinecraftServer().getEntityFromUuid(id) != null) throw new EditFailure(Result.CONFLICT);
            } else {
                if (current == null || !BrushPlanner.editableEntity(current)
                        || !data.getString("id").equals(String.valueOf(EntityList.getKey(current)))) throw new EditFailure(Result.CONFLICT);
                BlockPos at = new BlockPos(current.posX,current.posY,current.posZ);
                allowed(player,at);
                if (!addition && !at.equals(pos) || addition && !ItemStack.areItemStacksEqual(((EntityItem)current).getItem(),placedItem))
                    throw new EditFailure(Result.CONFLICT);
            }
        }

        void write(WorldServer world, boolean forward) {
            if (forward == addition) {
                Entity restored = EntityList.createEntityFromNBT(data.copy(),world);
                if (restored == null || !world.spawnEntity(restored)) throw new EditFailure(Result.CONFLICT);
            } else {
                Entity current = world.getEntityFromUuid(id);
                if (current == null) throw new EditFailure(Result.CONFLICT);
                snapshot(current);
                world.removeEntityDangerously(current);
            }
        }
    }
}
