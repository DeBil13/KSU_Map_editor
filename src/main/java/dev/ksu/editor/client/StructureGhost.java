package dev.ksu.editor.client;

import dev.ksu.editor.structure.StructureAction;
import dev.ksu.editor.structure.StructureData;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** Batch exposed voxel faces once per orientation. Moving the anchor only changes the model matrix. */
final class StructureGhost {
    private StructureData cached;
    private BufferBuilder.State mesh;
    private GhostModels models;
    private boolean red, airOnly, clearsAir;
    private BlockPos lastOrigin;
    private long tick;

    void clear() { cached = null; mesh = null; models = null; }

    void draw(Placement placement, Vec3d camera, boolean fillOnly, boolean includeAir) {
        StructureData data = placement.shape;
        boolean deletion = placement.kind == StructureAction.DELETE;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.pushMatrix();
        GlStateManager.translate(placement.origin.getX() - camera.x, placement.origin.getY() - camera.y, placement.origin.getZ() - camera.z);
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1, -2);
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        boolean filter = fillOnly && !deletion;
        net.minecraft.world.World world = Minecraft.getMinecraft().world;
        boolean clears = includeAir && !placement.kind.usesSource() && !fillOnly;
        long now = world.getTotalWorldTime() / 5;
        if (cached == data && red == deletion && airOnly == filter && clears == clearsAir && (models == null && !(filter || clears) || placement.origin.equals(lastOrigin) && now == tick)) buf.setVertexState(mesh);
        else {
            airOnly = filter;
            clearsAir = clears;
            lastOrigin = placement.origin;
            tick = now;
            java.util.BitSet visible = new java.util.BitSet();
            for (int i = 0; i < data.size(); i++) {
                if (data.skipped(i)) continue;
                boolean empty = data.code(i) == 0;
                if (empty && !clears) continue;
                if ((empty || filter) && world.isAirBlock(placement.origin.add(data.offset(i))) == empty) continue;
                visible.set(i);
            }
            models = !deletion && GhostModels.detailedStructure(visible.cardinality()) ? new GhostModels() : null;
            Map<Integer, Integer> colors = new HashMap<>();
            for (int i = 0; i < data.size(); i++) {
                int code = data.code(i);
                if (!visible.get(i)) continue;
                BlockPos pos = data.offset(i);
                if (models != null) {
                    net.minecraft.block.state.IBlockState state = StructureData.decode(code);
                    models.put(placement.origin.add(pos),state,data.tile(i));
                    if (GhostModels.renders(state)) continue;
                }
                int color = deletion || code == 0 ? 0xff5252 : colors.computeIfAbsent(code, key ->
                        BlockPreview.previewColor(StructureData.decode(key), Minecraft.getMinecraft().world, placement.origin.add(pos)));
                for (EnumFacing face : EnumFacing.VALUES) {
                    int x = pos.getX() + face.getXOffset(), y = pos.getY() + face.getYOffset(), z = pos.getZ() + face.getZOffset();
                    if (x >= 0 && x < data.width && y >= 0 && y < data.height && z >= 0 && z < data.length
                            && visible.get(data.index(x, y, z))) continue;
                    double shade = face == EnumFacing.UP ? 1 : face.getAxis() == EnumFacing.Axis.X ? .78 : .88;
                    int r = (int) ((48 + ((color >> 16) & 255) * .80) * shade);
                    int g = (int) ((48 + ((color >> 8) & 255) * .80) * shade);
                    int b = (int) ((48 + (color & 255) * .80) * shade);
                    VoxelFace.emit(buf, pos, face, r, g, b, 120);
                }
            }
            mesh = buf.getVertexState();
            if (models != null) models.bake(placement.origin);
            cached = data;
            red = deletion;
        }
        tess.draw();
        if (models != null) models.draw();
        GlStateManager.disablePolygonOffset();
        GlStateManager.doPolygonOffset(0, 0);
        GlStateManager.popMatrix();
    }
}
