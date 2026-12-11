package dev.ksu.editor.structure;

import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.BlockRoutes;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.*;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import static dev.ksu.editor.structure.SchematicIO.Problem;

/** Region coordinates are signed. Packed cells are always X, then Z, then Y from the minimum corner. */
public final class LitematicIO {
    // Minecraft 1.12 has no public accessor for TAG_Long_Array.
    private static final Field LONGS = ReflectionHelper.findField(NBTTagLongArray.class, new String[]{"data","field_193587_b"});

    public static SchematicImport read(InputStream input, boolean blocksOnly, Limits limits) throws IOException {
        try {
            NBTTagCompound root = SchematicIO.readRoot(input,limits);
            int version = root.getInteger("Version");
            int dataVersion = Math.max(0,root.getInteger("MinecraftDataVersion"));
            if (version < 1 || version > 7) throw new Problem("liteVersion");
            NBTTagCompound entries = root.getCompoundTag("Regions");
            if (entries.isEmpty()) throw new Problem("format");
            List<Region> regions = new ArrayList<>();
            long[] min = {Long.MAX_VALUE,Long.MAX_VALUE,Long.MAX_VALUE};
            long[] max = {Long.MIN_VALUE,Long.MIN_VALUE,Long.MIN_VALUE};
            for (String name : new TreeSet<>(entries.getKeySet())) {
                Region region = new Region(entries.getCompoundTag(name),limits);
                regions.add(region);
                for (int a=0; a<3; a++) {
                    min[a] = Math.min(min[a],region.min[a]);
                    max[a] = Math.max(max[a],region.min[a]+region.size[a]-1);
                }
            }
            int w = dimension(max[0]-min[0]+1), h = dimension(max[1]-min[1]+1), l = dimension(max[2]-min[2]+1);
            int volume = volume(w,h,l,limits);
            // The clipboard and wire format are dense even when regions are very far apart.
            if (limits.exceeds(Limits.FILE_BYTES,2L*volume) || 5L*volume > Runtime.getRuntime().maxMemory())
                throw new Problem("size");
            int[] codes = new int[volume];
            BitSet skipped = new BitSet(volume);
            skipped.set(0,volume);
            Map<Integer,NBTTagCompound> tiles = new HashMap<>();
            Map<String,Long> missing = new TreeMap<>();
            for (Region region : regions) region.copy(min,w,l,version,dataVersion,blocksOnly,limits.blocks.routes,codes,skipped,tiles,missing);
            return new SchematicImport(new StructureData(w,h,l,codes,skipped,tiles),missing);
        } catch (Problem problem) {
            throw problem;
        } catch (IOException | RuntimeException malformed) {
            throw new Problem("format");
        }
    }

    private static int dimension(long value) throws Problem {
        if (value < 1 || value > Integer.MAX_VALUE) throw new Problem("size");
        return (int)value;
    }

    private static int volume(int w,int h,int l,Limits limits) throws Problem {
        int n;
        try { n = StructureData.volume(w,h,l); }
        catch (IllegalArgumentException invalid) { throw new Problem("size"); }
        if (limits.exceeds(Limits.VOLUME,n)) throw new Problem("size");
        return n;
    }

    private static int[] coords(NBTTagCompound tag) throws Problem {
        if (!tag.hasKey("x",3) || !tag.hasKey("y",3) || !tag.hasKey("z",3)) throw new Problem("format");
        return new int[]{tag.getInteger("x"),tag.getInteger("y"),tag.getInteger("z")};
    }

    private static NBTTagList compounds(NBTTagCompound region,String key) throws Problem {
        if (!region.hasKey(key)) return new NBTTagList();
        if (!region.hasKey(key,9)) throw new Problem("format");
        NBTTagList list = (NBTTagList)region.getTag(key);
        if (!list.isEmpty() && list.getTagType() != 10) throw new Problem("format");
        return list;
    }

    private static final class Region {
        final NBTTagCompound tag;
        final long[] min = new long[3];
        final int[] size;
        final int count, bits;
        final long[] words;
        final NBTTagList palette;

        Region(NBTTagCompound tag,Limits limits) throws Problem {
            this.tag = tag;
            int[] pos = coords(tag.getCompoundTag("Position"));
            size = coords(tag.getCompoundTag("Size"));
            for (int a=0; a<3; a++) {
                min[a] = pos[a] + Math.min(0L,(long)size[a]+1);
                size[a] = dimension(Math.abs((long)size[a]));
            }
            count = volume(size[0],size[1],size[2],limits);
            palette = compounds(tag,"BlockStatePalette");
            if (palette.isEmpty() || !tag.hasKey("BlockStates",12)) throw new Problem("format");
            bits = Math.max(2,32-Integer.numberOfLeadingZeros(palette.tagCount()-1));
            try { words = (long[])LONGS.get(tag.getTag("BlockStates")); }
            catch (IllegalAccessException ex) { throw new IllegalStateException(ex); }
            if (words.length != ((long)count*bits+63)/64) throw new Problem("format");
        }

        private int paletteIndex(int index) throws Problem {
            long bit = (long)index*bits;
            int word = (int)(bit >>> 6), shift = (int)(bit & 63);
            long value = words[word] >>> shift;
            if (shift+bits > 64) value |= words[word+1] << (64-shift);
            int slot = (int)(value & ((1L << bits)-1));
            if (slot >= palette.tagCount()) throw new Problem("format");
            return slot;
        }

        void copy(long[] origin,int w,int l,int version,int dataVersion,boolean blocksOnly,BlockRoutes routes,int[] codes,BitSet skipped,
                  Map<Integer,NBTTagCompound> tiles,Map<String,Long> missing) throws Problem {
            if (!compounds(tag,"Entities").isEmpty() && !blocksOnly) throw new Problem("entities");
            int length = palette.tagCount();
            int[] states = new int[length];
            String[] absent = new String[length];
            long[] occurrences = new long[length];
            boolean[] hasTile = new boolean[length];
            for (int i=0; i<length; i++) {
                NBTTagCompound entry = palette.getCompoundTagAt(i);
                IBlockState state = resolve(entry,routes,dataVersion);
                if (state == null) absent[i] = entry.getString("Name");
                else {
                    states[i] = StructureData.encode(state);
                    hasTile[i] = state.getBlock().hasTileEntity(state);
                }
            }
            int start = (int)(((min[1]-origin[1])*l + min[2]-origin[2])*w + min[0]-origin[0]);
            Map<Integer,NBTTagCompound> localTiles = tiles(version);
            for (int i=0; i<count; i++) {
                int dest = start + (i/(size[0]*size[2])*l + i/size[0]%size[2])*w + i%size[0];
                int slot = paletteIndex(i);
                NBTTagCompound tile = localTiles.get(i);
                tiles.remove(dest);
                boolean omit = absent[slot] != null || blocksOnly && (tile != null || hasTile[slot]);
                if (absent[slot] != null) occurrences[slot]++;
                skipped.set(dest,omit);
                codes[dest] = omit ? 0 : states[slot];
                if (!omit && tile != null) {
                    if (!hasTile[slot] || !tile.hasKey("id",8)) throw new Problem("format");
                    tiles.put(dest,tile);
                }
            }
            for (int i=0; i<length; i++) if (occurrences[i] != 0)
                missing.merge(absent[i],occurrences[i],Long::sum);
        }

        private Map<Integer,NBTTagCompound> tiles(int version) throws Problem {
            Map<Integer,NBTTagCompound> saved = new HashMap<>();
            NBTTagList list = compounds(tag,"TileEntities");
            for (int i=0; i<list.tagCount(); i++) {
                NBTTagCompound entry = list.getCompoundTagAt(i);
                int[] p = coords(entry);
                for (int a=0; a<3; a++) if (p[a] < 0 || p[a] >= size[a]) throw new Problem("format");
                int cell = (p[1]*size[2]+p[2])*size[0]+p[0];
                if (saved.put(cell,version == 1 ? entry.getCompoundTag("TileNBT") : entry) != null) throw new Problem("format");
            }
            return saved;
        }
    }

    private static IBlockState resolve(NBTTagCompound entry,BlockRoutes routes,int dataVersion) throws Problem {
        if (!entry.hasKey("Name",8) || entry.getString("Name").isEmpty()) throw new Problem("format");
        ResourceLocation key = new ResourceLocation(entry.getString("Name"));
        BlockRoutes.Target route = routes.get(key,dataVersion);
        if (route == null && !Block.REGISTRY.containsKey(key)) return null;
        IBlockState state = route == null ? Block.REGISTRY.getObject(key).getDefaultState() : route.resolve();
        if (state == null) return null;
        Block block = state.getBlock();
        if (entry.hasKey("Properties") && !entry.hasKey("Properties",10)) throw new Problem("format");
        NBTTagCompound props = entry.getCompoundTag("Properties");
        for (String name : props.getKeySet()) {
            if (!props.hasKey(name,8)) throw new Problem("format");
            String value = props.getString(name);
            IProperty<?> property = block.getBlockState().getProperty(name);
            if (route != null) {
                // Flattened slabs and leaves use different property names in modern palettes.
                if (property == null && name.equals("type") && (value.equals("top") || value.equals("bottom")))
                    property = block.getBlockState().getProperty("half");
                if (property == null && block.getBlockState().getProperty("decayable") != null) {
                    if (name.equals("distance")) continue;
                    if (name.equals("persistent") && (value.equals("true") || value.equals("false"))) {
                        property = block.getBlockState().getProperty("decayable");
                        value = Boolean.toString(!Boolean.parseBoolean(value));
                    }
                }
                // The legacy all-bark variant is encoded by axis=none.
                if (name.equals("axis") && property != null && "none".equals(state.getValue(property).toString())) continue;
            }
            if (property == null) {
                // A dry modern state can represent the same block in a pre-waterlogging world.
                if ("waterlogged".equals(name) && "false".equals(value)) continue;
                return null;
            }
            state = apply(state,property,value);
            if (state == null) return null;
        }
        return state;
    }

    private static <T extends Comparable<T>> IBlockState apply(IBlockState state,IProperty<T> property,String text) {
        com.google.common.base.Optional<T> value = property.parseValue(text);
        return value.isPresent() ? state.withProperty(property,value.get()) : null;
    }

    private LitematicIO() {}
}
