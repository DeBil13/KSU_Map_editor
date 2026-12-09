package dev.ksu.editor.client;

import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.MinecraftForgeClient;
import net.minecraft.init.Blocks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumBlockRenderType;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/** Read-only stroke topology. Workers handle coordinates and flags, never a world, model or GL context. */
final class BrushRenderLayout {
    private static final int THREADS = PreviewConfig.workers;
    private static final BlockRenderLayer[] LAYERS = BlockRenderLayer.values();
    private static final int OPAQUE = 1 << LAYERS.length;
    private static final int COLORED = OPAQUE << 1;
    private static final int AIR = COLORED << 1;
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(THREADS, THREADS, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), new java.util.concurrent.ThreadFactory() {
                private int next;
                public synchronized Thread newThread(Runnable task) {
                    Thread thread = new Thread(task, "KSU preview " + ++next);
                    thread.setDaemon(true);
                    return thread;
                }
            });
    static { POOL.allowCoreThreadTimeOut(true); }

    static final class Part {
        final List<List<BlockPos>> layers = new ArrayList<>(LAYERS.length);
        final Map<BlockPos,Integer> coloredFaces = new HashMap<>();
        Part() { for (BlockRenderLayer ignored : LAYERS) layers.add(new ArrayList<>()); }
    }

    private final List<FutureTask<Part>> tasks = new ArrayList<>();

    BrushRenderLayout(Map<BlockPos,IBlockState> states) {
        this(states,null);
    }

    BrushRenderLayout(Map<BlockPos,IBlockState> states,dev.ksu.editor.tool.brush.BrushPlan scene) {
        Map<IBlockState,Integer> types = new IdentityHashMap<>();
        Map<BlockPos,Integer> flags = new HashMap<>();
        BlockPos[] positions = new BlockPos[states.size()];
        int index = 0;
        for (Map.Entry<BlockPos,IBlockState> entry : states.entrySet()) {
            positions[index++] = entry.getKey();
            flags.put(entry.getKey(), types.computeIfAbsent(entry.getValue(), BrushRenderLayout::flags));
        }
        if (scene != null) {
            // Include the halo in visibility tests. Only this section contributes geometry.
            for (BlockPos p : positions) for (EnumFacing face : EnumFacing.VALUES) {
                int axis = face.getAxis()==EnumFacing.Axis.X ? p.getX() : face.getAxis()==EnumFacing.Axis.Y ? p.getY() : p.getZ();
                int edge = face.getAxisDirection()==EnumFacing.AxisDirection.POSITIVE ? 15 : 0;
                if ((axis & 15) != edge) continue;
                BlockPos q = p.offset(face);
                dev.ksu.editor.tool.brush.BrushPlan.Cell cell = scene.blocks.get(q);
                if (cell != null) flags.put(q,types.computeIfAbsent(cell.state,BrushRenderLayout::flags));
            }
        }
        boolean inline = positions.length <= PreviewConfig.parallelThreshold;
        int count = inline ? 1 : Math.min(positions.length,THREADS);
        for (int i=0; i<count; i++) {
            int from = i*positions.length/count, to = (i+1)*positions.length/count;
            FutureTask<Part> task = new FutureTask<>(() -> classify(positions,flags,from,to));
            tasks.add(task);
            if (inline) task.run();
            else POOL.execute(task);
        }
    }

    private static int flags(IBlockState state) {
        EnumBlockRenderType type = state.getRenderType();
        if (type == EnumBlockRenderType.INVISIBLE)
            return state.getBlock() == Blocks.AIR ? COLORED | AIR : COLORED;
        if (type != EnumBlockRenderType.MODEL && type != EnumBlockRenderType.LIQUID) return 0;
        int result = 0;
        BlockRenderLayer previous = MinecraftForgeClient.getRenderLayer();
        try {
            for (BlockRenderLayer layer : LAYERS) {
                ForgeHooksClient.setRenderLayer(layer);
                if (state.getBlock().canRenderInLayer(state,layer)) result |= 1 << layer.ordinal();
            }
            if (result == (1 << BlockRenderLayer.SOLID.ordinal()) && state.isOpaqueCube() && state.isFullCube()
                    && !state.getBlock().hasTileEntity(state)) result |= OPAQUE;
        } catch (RuntimeException incompatibleModel) {
            return COLORED;
        } finally {
            ForgeHooksClient.setRenderLayer(previous);
        }
        return result;
    }

    private static Part classify(BlockPos[] positions, Map<BlockPos,Integer> flags, int from, int to) {
        Part part = new Part();
        for (int i=from; i<to && !Thread.currentThread().isInterrupted(); i++) {
            BlockPos pos = positions[i];
            int bits = flags.get(pos);
            if ((bits & COLORED) != 0) {
                int faces = 0;
                for (EnumFacing face : EnumFacing.VALUES) {
                    Integer neighbor = flags.get(pos.offset(face));
                    if (neighbor == null || ((neighbor ^ bits) & AIR) != 0) faces |= 1 << face.ordinal();
                }
                if (faces != 0) part.coloredFaces.put(pos,faces);
                continue;
            }
            if ((bits & OPAQUE) != 0 && enclosed(pos,flags)) continue;
            for (int layer=0; layer<LAYERS.length; layer++)
                if ((bits & (1 << layer)) != 0) part.layers.get(layer).add(pos);
        }
        return part;
    }

    private static boolean enclosed(BlockPos pos, Map<BlockPos,Integer> flags) {
        for (EnumFacing face : EnumFacing.VALUES)
            if ((flags.getOrDefault(pos.offset(face),0) & OPAQUE) == 0) return false;
        return true;
    }

    // Only collect completed tasks; the client never waits for a worker.
    List<Part> completed() {
        for (FutureTask<Part> task : tasks) if (!task.isDone()) return null;
        List<Part> parts = new ArrayList<>(tasks.size());
        try {
            for (FutureTask<Part> task : tasks) parts.add(task.get());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        } catch (ExecutionException failed) {
            throw new IllegalStateException(failed.getCause());
        }
        return parts;
    }

    void cancel() {
        for (FutureTask<Part> task : tasks) {
            task.cancel(true);
            POOL.remove(task);
        }
    }
}
