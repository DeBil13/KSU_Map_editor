package dev.ksu.editor.structure;

import io.netty.buffer.ByteBuf;
import net.minecraft.block.*;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;

/** Signed destination axes of the three source basis vectors. Rotations compose in world space. */
public final class Orientation {
    public static final Orientation IDENTITY = new Orientation(1, 2, 3);
    private static final Orientation[] TURN = {
        new Orientation(1, 3, -2), new Orientation(3, 2, -1), new Orientation(2, -1, 3)
    };
    private final int x, y, z;

    private Orientation(int x, int y, int z) {
        if (!axis(x) || !axis(y) || !axis(z) || Math.abs(x) == Math.abs(y)
                || Math.abs(x) == Math.abs(z) || Math.abs(y) == Math.abs(z))
            throw new IllegalArgumentException("axes");
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private static boolean axis(int value) { return value >= -3 && value <= 3 && value != 0; }
    public boolean isIdentity() { return x == 1 && y == 2 && z == 3; }

    public int mappedAxis(int axis) { return Math.abs(map(axis + 1)) - 1; }

    private int map(int signedAxis) {
        int a = Math.abs(signedAxis);
        return Integer.signum(signedAxis) * (a == 1 ? x : a == 2 ? y : z);
    }

    private Orientation then(Orientation next) {
        return new Orientation(next.map(x), next.map(y), next.map(z));
    }

    public Orientation rotate(int worldAxis, int quarters) {
        Orientation result = this;
        for (int i = 0; i < Math.floorMod(quarters, 4); i++) result = result.then(TURN[worldAxis]);
        return result;
    }

    public Orientation mirror(int worldAxis) {
        return then(new Orientation(worldAxis == 0 ? -1 : 1, worldAxis == 1 ? -2 : 2, worldAxis == 2 ? -3 : 3));
    }

    public int[] dimensions(int w, int h, int l) {
        int[] out = new int[3];
        out[Math.abs(x) - 1] = w;
        out[Math.abs(y) - 1] = h;
        out[Math.abs(z) - 1] = l;
        return out;
    }

    public BlockPos offset(BlockPos pos, int w, int h, int l) {
        int[] out = new int[3];
        out[Math.abs(x) - 1] = x > 0 ? pos.getX() : w - 1 - pos.getX();
        out[Math.abs(y) - 1] = y > 0 ? pos.getY() : h - 1 - pos.getY();
        out[Math.abs(z) - 1] = z > 0 ? pos.getZ() : l - 1 - pos.getZ();
        return new BlockPos(out[0], out[1], out[2]);
    }

    public void write(ByteBuf buf) { buf.writeByte(x).writeByte(y).writeByte(z); }
    public static Orientation read(ByteBuf buf) { return new Orientation(buf.readByte(), buf.readByte(), buf.readByte()); }

    private EnumFacing direction(EnumFacing facing) {
        int mapped = map((facing.getAxis().ordinal() + 1) * facing.getAxisDirection().getOffset());
        return EnumFacing.getFacingFromAxis(mapped > 0 ? EnumFacing.AxisDirection.POSITIVE : EnumFacing.AxisDirection.NEGATIVE,
                EnumFacing.Axis.values()[Math.abs(mapped) - 1]);
    }

    public IBlockState state(IBlockState input) {
        if (isIdentity()) return input;
        // Let the block itself handle horizontal metadata (rails, stairs, doors and modded blocks).
        if (Math.abs(y) == 2) {
            IBlockState state = y > 0 ? input : new Orientation(1, -2, 3).verticalState(input);
            EnumFacing south = direction(EnumFacing.SOUTH);
            for (Rotation turn : Rotation.values()) {
                if (turn.rotate(EnumFacing.SOUTH) != south) continue;
                if (turn.rotate(EnumFacing.EAST) != direction(EnumFacing.EAST)) state = state.withMirror(Mirror.FRONT_BACK);
                return state.withRotation(turn);
            }
        }
        return verticalState(input);
    }

    private IBlockState verticalState(IBlockState input) {
        Block block = input.getBlock();
        if (block instanceof BlockDoor || block instanceof BlockDoublePlant || block instanceof BlockRailBase || block instanceof BlockBed)
            throw new IllegalArgumentException("unsupported upright block");
        if (block instanceof BlockVine) {
            IBlockState vine = block.getDefaultState();
            for (EnumFacing side : EnumFacing.HORIZONTALS) {
                if (!input.getValue(BlockVine.getPropertyFor(side))) continue;
                EnumFacing mapped = direction(side);
                if (mapped.getAxis() == EnumFacing.Axis.Y) throw new IllegalArgumentException("unsupported vine face");
                vine = vine.withProperty(BlockVine.getPropertyFor(mapped), true);
            }
            return vine;
        }
        IBlockState out = input;
        for (IProperty<?> property : input.getPropertyKeys()) out = orientProperty(input, out, property);
        return out;
    }

    private <T extends Comparable<T>> IBlockState orientProperty(IBlockState input, IBlockState out, IProperty<T> p) {
        T value = input.getValue(p);
        String name = p.getName(value);
        if (value instanceof BlockLever.EnumOrientation) {
            EnumFacing normal = direction(((BlockLever.EnumOrientation) value).getFacing());
            EnumFacing.Axis handle = name.endsWith("_x") ? EnumFacing.Axis.X : name.endsWith("_z") ? EnumFacing.Axis.Z : EnumFacing.Axis.Y;
            EnumFacing.Axis to = EnumFacing.Axis.values()[Math.abs(map(handle.ordinal() + 1)) - 1];
            if (normal.getAxis() == EnumFacing.Axis.Y) return replace(out, p, normal.getName() + "_" + to.getName());
            if (to != EnumFacing.Axis.Y) throw new IllegalArgumentException("unsupported lever orientation");
            return replace(out, p, normal.getName());
        }
        if (value instanceof EnumFacing) return replace(out, p, direction((EnumFacing) value).getName());
        if (value instanceof EnumFacing.Axis || value instanceof BlockLog.EnumAxis) {
            if ("none".equals(name)) return out;
            EnumFacing.Axis from = EnumFacing.Axis.byName(name);
            return replace(out, p, EnumFacing.Axis.values()[Math.abs(map(from.ordinal() + 1)) - 1].getName());
        }
        if (value instanceof BlockQuartz.EnumType && name.startsWith("lines_")) {
            EnumFacing.Axis from = EnumFacing.Axis.byName(name.substring(6));
            return replace(out, p, "lines_" + EnumFacing.Axis.values()[Math.abs(map(from.ordinal() + 1)) - 1].getName());
        }
        if ("half".equals(p.getName()) && ("top".equals(name) || "bottom".equals(name))) {
            if (Math.abs(y) != 2) throw new IllegalArgumentException("no sideways half");
            if (y < 0) return replace(out, p, "top".equals(name) ? "bottom" : "top");
        }
        if (value instanceof BlockHugeMushroom.EnumType && !name.startsWith("all_")
                && !("stem".equals(name) && Math.abs(y) == 2))
            throw new IllegalArgumentException("unsupported mushroom surface");
        return out;
    }

    private static <T extends Comparable<T>> IBlockState replace(IBlockState state, IProperty<T> property, String value) {
        for (T v : property.getAllowedValues()) if (property.getName(v).equals(value)) return state.withProperty(property, v);
        throw new IllegalArgumentException("unsupported " + property.getName() + "=" + value);
    }
}
