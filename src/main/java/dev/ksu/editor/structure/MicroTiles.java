package dev.ksu.editor.structure;

import java.lang.reflect.Method;
import java.util.Locale;
import net.minecraft.nbt.*;
import net.minecraft.util.math.BlockPos;

/** Transforms geometry inside one container without installing either mod on vanilla servers. */
public final class MicroTiles {
    private MicroTiles() {}

    public static NBTTagCompound transform(NBTTagCompound original,Orientation orientation) {
        if (original == null || orientation.isIdentity()) return original;
        String id = original.getString("id").toLowerCase(Locale.ROOT);
        if (!id.contains("littletilestileentity") && !id.contains("chiselsandbits.tileentitychiseled")) return original;
        NBTTagCompound out = original.copy();
        try {
            if (id.contains("littletilestileentity")) little(out,orientation);
            else bits(out,orientation);
        } catch (ReflectiveOperationException ex) { throw new IllegalArgumentException("Unsupported microblock codec",ex); }
        return out;
    }

    private static void little(NBTTagCompound out,Orientation orientation) throws ReflectiveOperationException {
        NBTTagCompound content = out.getCompoundTag("content");
        if (!content.hasKey("tiles",9) || !content.getTagList("children",10).isEmpty())
            throw new IllegalArgumentException("Unsupported linked LittleTiles structure");
        int grid = out.getInteger("grid");
        if (grid == 0) {
            Class<?> context = Class.forName("com.creativemd.littletiles.common.util.grid.LittleGridContext");
            grid = context.getField("size").getInt(context.getMethod("get",NBTTagCompound.class).invoke(null,out));
        }
        NBTTagList tiles = content.getTagList("tiles",10);
        for (int i=0;i<tiles.tagCount();i++) {
            NBTTagCompound tile = tiles.getCompoundTagAt(i);
            if (tile.hasKey("box",11)) tile.setIntArray("box",box(tile.getIntArray("box"),grid,orientation));
            else if (tile.hasKey("boxes",9)) {
                NBTTagList boxes = tile.getTagList("boxes",11);
                for (int b=0;b<boxes.tagCount();b++)
                    boxes.set(b,new NBTTagIntArray(box(boxes.getIntArrayAt(b),grid,orientation)));
            } else throw new IllegalArgumentException("Unsupported LittleTiles box");
        }
    }

    private static int[] box(int[] bounds,int grid,Orientation orientation) {
        if (bounds.length != 6 || grid <= 0) throw new IllegalArgumentException("Unsupported LittleTiles geometry");
        BlockPos a = orientation.offset(new BlockPos(bounds[0],bounds[1],bounds[2]),grid+1,grid+1,grid+1);
        BlockPos b = orientation.offset(new BlockPos(bounds[3],bounds[4],bounds[5]),grid+1,grid+1,grid+1);
        return new int[]{Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ()),
                Math.max(a.getX(),b.getX()),Math.max(a.getY(),b.getY()),Math.max(a.getZ(),b.getZ())};
    }

    private static void bits(NBTTagCompound out,Orientation orientation) throws ReflectiveOperationException {
        Class<?> type = Class.forName("mod.chiselsandbits.chiseledblock.data.VoxelBlob");
        Object source = type.newInstance(), dest = type.newInstance();
        boolean modern = out.hasKey("X",7);
        if (!modern && !out.hasKey("v",7)) throw new IllegalArgumentException("Missing voxel payload");
        type.getMethod(modern ? "blobFromBytes" : "fromLegacyByteArray",byte[].class)
                .invoke(source,(Object)out.getByteArray(modern ? "X" : "v"));
        Method get = type.getMethod("get",int.class,int.class,int.class);
        Method set = type.getMethod("set",int.class,int.class,int.class,int.class);
        for (int x=0;x<16;x++) for (int y=0;y<16;y++) for (int z=0;z<16;z++) {
            int value = (Integer)get.invoke(source,x,y,z);
            if (value == 0) continue;
            BlockPos p = orientation.offset(new BlockPos(x,y,z),16,16,16);
            set.invoke(dest,p.getX(),p.getY(),p.getZ(),value);
        }
        out.setByteArray("X",(byte[])type.getMethod("blobToBytes",int.class).invoke(dest,out.hasKey("b",8)?2:0));
        out.removeTag("v");
        out.setInteger("s",(Integer)type.getMethod("getSideFlags",int.class,int.class,int.class).invoke(dest,5,11,16));
    }
}
