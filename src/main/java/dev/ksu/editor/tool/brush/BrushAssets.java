package dev.ksu.editor.tool.brush;

import dev.ksu.editor.structure.StructureData;
import dev.ksu.editor.tool.Limits;
import io.netty.buffer.ByteBuf;
import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.item.Item;

/** Immutable brush resource list shared by preview and server. Names used only by the UI stay client-side. */
public final class BrushAssets {
    public static final BrushAssets EMPTY = new BrushAssets(Collections.emptyList(), Collections.emptyList());
    public final List<Material> materials;
    public final List<Stamp> stamps;
    private final long[] materialWeights, stampWeights;

    public BrushAssets(List<Material> materials, List<Stamp> stamps) {
        this.materials = Collections.unmodifiableList(new ArrayList<>(materials));
        this.stamps = Collections.unmodifiableList(new ArrayList<>(stamps));
        materialWeights = new long[materials.size()];
        stampWeights = new long[stamps.size()];
        long total = 0;
        for (int i=0; i<materialWeights.length; i++) materialWeights[i] = total += materials.get(i).weight;
        total = 0;
        for (int i=0; i<stampWeights.length; i++) stampWeights[i] = total += stamps.get(i).intensity;
    }

    private static int pick(long[] ends, double sample, int minimumTotal) {
        if (ends.length == 0) return -1;
        long total = ends[ends.length-1];
        long draw = (long)(sample * Math.max(minimumTotal,total));
        if (draw >= total) return -1;
        int low = 0, high = ends.length-1;
        while (low < high) {
            int mid = low+(high-low)/2;
            if (draw < ends[mid]) high = mid;
            else low = mid+1;
        }
        return low;
    }

    boolean paintsNothing() {
        return materialWeights.length > 0 && materialWeights[materialWeights.length-1] == 0;
    }

    public IBlockState paint(IBlockState fallback, double sample) {
        if (materials.isEmpty()) return fallback;
        int index = pick(materialWeights,sample,100);
        return index < 0 ? null : materials.get(index).state;
    }

    public Stamp stamp(double sample) {
        int index = pick(stampWeights,sample,100);
        return index < 0 ? null : stamps.get(index);
    }

    public static final class Material {
        public final IBlockState state;
        public final int weight;
        public Material(IBlockState state, int weight) {
            if (state == null || weight < 0 || weight > 100) throw new IllegalArgumentException("material weight");
            this.state = state;
            this.weight = weight;
        }
    }

    public static final class Stamp {
        public final StructureData structure;
        public final Item item;
        public final int metadata, intensity, spreadXZ, spreadY, height;
        public final boolean turn, surface;

        public Stamp(StructureData structure, Item item, int metadata, int intensity, boolean turn,
                     int spreadXZ, int spreadY, boolean surface, int height) {
            if ((item == null) == (structure == null) || metadata < 0 || metadata > 32767 || intensity < 0 || intensity > 100
                    || spreadXZ < 0 || spreadY < 0 || height < 0 || height > 255) throw new IllegalArgumentException("stamp settings");
            this.structure = structure;
            this.item = item;
            this.metadata = metadata;
            this.intensity = intensity;
            this.turn = turn;
            this.spreadXZ = spreadXZ;
            this.spreadY = spreadY;
            this.surface = surface;
            this.height = height;
        }
        public Stamp configured(int intensity, boolean turn, int xz, int y, boolean surface, int height) {
            return new Stamp(structure, item, metadata, intensity, turn, xz, y, surface, height);
        }
    }

    public void write(ByteBuf out) {
        writeMaterials(out,materials);
        writeStamps(out);
    }

    public static void writeMaterials(ByteBuf out,List<Material> materials) {
        out.writeInt(materials.size());
        for (Material m : materials) out.writeInt(StructureData.encode(m.state)).writeByte(m.weight);
    }

    private void writeStamps(ByteBuf out) {
        out.writeInt(stamps.size());
        for (Stamp s : stamps) {
            out.writeByte(s.intensity).writeBoolean(s.turn).writeInt(s.spreadXZ).writeInt(s.spreadY)
                    .writeBoolean(s.surface).writeByte(s.height).writeBoolean(s.item != null);
            if (s.item != null) out.writeInt(Item.getIdFromItem(s.item)).writeShort(s.metadata);
            else s.structure.write(out);
        }
    }

    public static BrushAssets read(ByteBuf in, Limits limits) {
        List<Material> materials = readMaterials(in,limits);
        return new BrushAssets(materials,readStamps(in,limits));
    }

    public static List<Material> readMaterials(ByteBuf in,Limits limits) {
        List<Material> materials = new ArrayList<>();
        int count = in.readInt();
        if (count < 0 || count > in.readableBytes() / 5) throw new IllegalArgumentException("palette size");
        for (int i = 0; i < count; i++) {
            IBlockState state = StructureData.decode(in.readInt());
            if (!limits.blocks.material(state)) throw new IllegalArgumentException("palette block");
            materials.add(new Material(state, in.readUnsignedByte()));
        }
        return materials;
    }

    private static List<Stamp> readStamps(ByteBuf in,Limits limits) {
        List<Stamp> stamps = new ArrayList<>();
        int count = in.readInt();
        if (count < 0 || count > in.readableBytes() / 13) throw new IllegalArgumentException("stamp count");
        for (int i = 0; i < count; i++) {
            int intensity = in.readUnsignedByte();
            boolean turn = in.readBoolean();
            int xz = in.readInt(), y = in.readInt();
            if (limits.exceeds(Limits.STAMP_XZ,xz) || limits.exceeds(Limits.STAMP_Y,y)) throw new IllegalArgumentException("stamp spread limit");
            boolean surface = in.readBoolean();
            int height = in.readUnsignedByte();
            Item item = null;
            int meta = 0;
            StructureData data = null;
            if (in.readBoolean()) {
                int id = in.readInt();
                item = Item.getItemById(id);
                if (id <= 0 || item == null || Item.getIdFromItem(item) != id || !limits.blocks.allowsItem(item)) throw new IllegalArgumentException("stamp item");
                meta = in.readUnsignedShort();
            } else data = StructureData.readImport(in, limits);
            stamps.add(new Stamp(data, item, meta, intensity, turn, xz, y, surface, height));
        }
        return stamps;
    }
}
