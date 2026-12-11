package dev.ksu.editor.tool;

import java.lang.reflect.Method;
import net.minecraft.world.chunk.Chunk;

/** 1.12 stores one biome per X/Z column. JEID and REID expose their real int storage via INewChunk. */
public final class BiomeColumns {
    private static final Method GET, SET;
    static {
        Method get = null, set = null;
        try {
            Class<?> api = Class.forName("org.dimdev.jeid.INewChunk",false,BiomeColumns.class.getClassLoader());
            get = api.getMethod("getIntBiomeArray");
            set = api.getMethod("setIntBiomeArray",int[].class);
        } catch (ClassNotFoundException vanilla) {
            // Vanilla's byte array is authoritative.
        } catch (NoSuchMethodException incompatible) {
            throw new IllegalStateException("Unsupported extended biome storage",incompatible);
        }
        GET = get;
        SET = set;
    }

    public static boolean supports(int id) { return id >= 0 && (GET != null || id < 255); }

    public static int[] snapshot(Chunk chunk) {
        if (GET != null) {
            try { return ((int[])GET.invoke(chunk)).clone(); }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }
        byte[] bytes = chunk.getBiomeArray();
        int[] result = new int[bytes.length];
        for (int i=0;i<bytes.length;i++) result[i] = bytes[i] & 255;
        return result;
    }

    public static void install(Chunk chunk,int[] ids) {
        if (SET != null) {
            try { SET.invoke(chunk,(Object)ids); }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        } else {
            byte[] bytes = new byte[ids.length];
            for (int i=0;i<ids.length;i++) bytes[i] = (byte)ids[i];
            chunk.setBiomeArray(bytes);
        }
        chunk.markDirty();
    }

    private BiomeColumns() {}
}
