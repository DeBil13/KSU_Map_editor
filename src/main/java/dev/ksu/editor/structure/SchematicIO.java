package dev.ksu.editor.structure;

import com.google.common.io.ByteStreams;
import dev.ksu.editor.tool.Limits;
import dev.ksu.editor.tool.BlockRoutes;
import java.io.*;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.*;
import net.minecraft.util.ResourceLocation;

/** Classic MCEdit / Schematica Alpha files with legacy 12-bit block IDs and four metadata bits. */
public final class SchematicIO {

    private static final net.minecraft.util.datafix.fixes.TileEntityId LEGACY_TILE_IDS =
            new net.minecraft.util.datafix.fixes.TileEntityId();

    public static final class Problem extends IOException {
        public final String key;
        public Problem(String key) { super(key); this.key = key; }
    }

    public static StructureData read(InputStream file) throws IOException {
        return read(file, false);
    }

    public static StructureData read(InputStream file, boolean blocksOnly) throws IOException {
        return read(file, blocksOnly, Limits.UNLIMITED);
    }

    public static StructureData read(InputStream file, boolean blocksOnly, Limits limits) throws IOException {
        SchematicImport result = readImport(file,blocksOnly,limits);
        if (!result.missing.isEmpty()) throw new Problem("unknown");
        return result.data;
    }

    public static SchematicImport readImport(InputStream file, boolean blocksOnly, Limits limits) throws IOException {
        try {
            NBTTagCompound tag = readRoot(file, limits);
            if (tag.hasKey("Materials") && !"Alpha".equals(tag.getString("Materials"))) throw new Problem("format");
            int x = tag.getShort("Width"), y = tag.getShort("Height"), z = tag.getShort("Length");
            int n;
            try { n = StructureData.volume(x, y, z); }
            catch (IllegalArgumentException ex) { throw new Problem("size"); }
            if (limits.exceeds(Limits.VOLUME, n)) throw new Problem("size");
            for (String name : new String[]{"Entities", "TileEntities"}) {
                if (!tag.hasKey(name)) continue;
                if (!tag.hasKey(name, 9)) throw new Problem("format");
                NBTTagList list = (NBTTagList) tag.getTag(name);
                if (list.tagCount() > 0 && list.getTagType() != 10) throw new Problem("format");
                if (!blocksOnly && name.equals("Entities") && list.tagCount() > 0) throw new Problem("entities");
            }
            byte[] ids = tag.getByteArray("Blocks"), data = tag.getByteArray("Data"), add = tag.getByteArray("AddBlocks");
            if (ids.length != n || data.length != n || tag.hasKey("AddBlocks") && (add.length < (n + 1L) / 2
                    || add.length > n / 2 + 1)) throw new Problem("format");

            String[] sources = new String[4096];
            int[] codesById = new int[sources.length];
            boolean[] fixedMeta = new boolean[sources.length];
            Map<String,Long> missing = new HashMap<>();
            NBTTagCompound names = tag.getCompoundTag("SchematicaMapping");
            for (String name : names.getKeySet()) {
                int original = names.getShort(name) & 65535;
                if (original >= sources.length || sources[original] != null) throw new Problem("format");
                sources[original] = name;
                ResourceLocation key = new ResourceLocation(name);
                BlockRoutes.Target route = limits.blocks.routes.get(key,0);
                if (route != null) {
                    IBlockState target = route.resolve();
                    codesById[original] = target == null ? -1 : StructureData.encode(target);
                    fixedMeta[original] = true;
                } else {
                    codesById[original] = Block.REGISTRY.containsKey(key)
                            ? Block.getIdFromBlock(Block.REGISTRY.getObject(key)) << 4 : -1;
                }
            }
            if (tag.hasKey("KSUSkipped") && !tag.hasKey("KSUSkipped", 7)) throw new Problem("format");
            byte[] skipMask = tag.getByteArray("KSUSkipped");
            if (skipMask.length > (n + 7L) / 8) throw new Problem("format");
            BitSet skipped = BitSet.valueOf(skipMask);
            if (skipped.length() > n) throw new Problem("format");
            Map<Integer, NBTTagCompound> saved = new HashMap<>();
            NBTTagList tiles = tag.getTagList("TileEntities", 10);
            for (int i = 0; i < tiles.tagCount(); i++) {
                NBTTagCompound tile = tiles.getCompoundTagAt(i);
                if (!tile.hasKey("x", 99) || !tile.hasKey("y", 99) || !tile.hasKey("z", 99)) throw new Problem("format");
                int tx = tile.getInteger("x"), ty = tile.getInteger("y"), tz = tile.getInteger("z");
                if (tx < 0 || tx >= x || ty < 0 || ty >= y || tz < 0 || tz >= z) throw new Problem("format");
                int index = (ty * z + tz) * x + tx;
                if (blocksOnly) skipped.set(index);
                else if (skipped.get(index) || !tile.hasKey("id", 8) || saved.put(index, LEGACY_TILE_IDS.fixTagCompound(tile)) != null)
                    throw new Problem("format");
            }
            int[] codes = new int[n];
            for (int i = 0; i < n; i++) {
                if (skipped.get(i)) continue;
                int id = ids[i] & 255;
                if (add.length != 0) id |= ((add[i >> 1] >> ((i & 1) * 4)) & 15) << 8;
                if ((data[i] & 255) > 15) throw new Problem("format");
                int base = sources[id] == null ? id << 4 : codesById[id];
                codes[i] = fixedMeta[id] ? base : base | data[i];
                IBlockState state = null;
                if (base >= 0) {
                    try { state = StructureData.decode(codes[i]); }
                    catch (RuntimeException unknown) { /* Review unavailable named variants below. */ }
                }
                if (state == null) {
                    if (sources[id] == null) throw new Problem("unknown");
                    missing.merge(sources[id],1L,Long::sum);
                    skipped.set(i);
                    saved.remove(i);
                    codes[i] = 0;
                    continue;
                }
                if (saved.containsKey(i) && !state.getBlock().hasTileEntity(state)) throw new Problem("format");
                if (blocksOnly && state.getBlock().hasTileEntity(state)) {
                    skipped.set(i);
                    codes[i] = 0;
                }
            }
            return new SchematicImport(new StructureData(x, y, z, codes, skipped, saved),missing);
        } catch (Problem problem) {
            throw problem;
        } catch (IOException | RuntimeException malformed) {
            throw new Problem("format");
        }
    }

    static NBTTagCompound readRoot(InputStream file, Limits limits) throws IOException {
        try (GZIPInputStream gzip = new GZIPInputStream(file)) {
            long max = limits.get(Limits.FILE_BYTES);
            InputStream bounded = max == 0 || max == Long.MAX_VALUE ? gzip : ByteStreams.limit(gzip, max + 1);
            byte[] raw = ByteStreams.toByteArray(bounded);
            if (limits.exceeds(Limits.FILE_BYTES, raw.length)) throw new Problem("size");
            // NBT charges object overhead as well as bytes. Base its allocation guard on actual input received.
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
            return CompressedStreamTools.read(in, new NBTSizeTracker(1024L + 128L * raw.length));
        }
    }

    public static void write(StructureData blocks, OutputStream file) throws IOException {
        if (blocks.width > Short.MAX_VALUE || blocks.length > Short.MAX_VALUE) throw new Problem("format");
        BitSet skipped = new BitSet();
        NBTTagCompound tag = new NBTTagCompound(), mapping = new NBTTagCompound();
        tag.setShort("Width", (short) blocks.width);
        tag.setShort("Height", (short) blocks.height);
        tag.setShort("Length", (short) blocks.length);
        tag.setString("Materials", "Alpha");
        byte[] ids = new byte[blocks.size()], data = new byte[ids.length], add = new byte[(int) ((ids.length + 1L) / 2)];
        NBTTagList tiles = new NBTTagList();
        BitSet assigned = new BitSet(4096);
        for (int i=0;i<blocks.size();i++) {
            int id=blocks.code(i) >>> 4;
            if (id < 4096) assigned.set(id);
        }
        assigned.set(0);
        Map<Integer,Integer> aliases = new HashMap<>();
        boolean highIds = false;
        for (int i = 0; i < ids.length; i++) {
            if (blocks.skipped(i)) { skipped.set(i); continue; }
            NBTTagCompound tile = blocks.tile(i);
            if (tile != null) tiles.appendTag(StructureData.at(tile, blocks.offset(i)));
            int code = blocks.code(i);
            int id = code >>> 4;
            if (id >= 4096) {
                id = aliases.computeIfAbsent(id,key -> {
                    int available=assigned.nextClearBit(1);
                    if (available < 4096) assigned.set(available);
                    return available;
                });
                if (id >= 4096) throw new Problem("format");
            }
            ids[i] = (byte) id;
            data[i] = (byte) (code & 15);
            if (id > 255) {
                highIds = true;
                add[i >> 1] |= (id >> 8) << ((i & 1) * 4);
            }
            Block block = StructureData.decode(code).getBlock();
            mapping.setShort(Block.REGISTRY.getNameForObject(block).toString(), (short) id);
        }
        if (!skipped.isEmpty()) tag.setByteArray("KSUSkipped", skipped.toByteArray());
        tag.setTag("SchematicaMapping", mapping);
        tag.setByteArray("Blocks", ids);
        tag.setByteArray("Data", data);
        if (highIds) tag.setByteArray("AddBlocks", add);
        tag.setTag("Entities", new NBTTagList());
        tag.setTag("TileEntities", tiles);
        // Vanilla writes an unnamed root (type + two zero name-length bytes).
        // MCEdit and WorldEdit also recognize the original named root.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CompressedStreamTools.write(tag, new DataOutputStream(bytes));
        byte[] unnamed = bytes.toByteArray();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(file))) {
            out.writeByte(10);
            out.writeUTF("Schematic");
            out.write(unnamed, 3, unnamed.length - 3);
        }
    }

    private SchematicIO() {}
}
