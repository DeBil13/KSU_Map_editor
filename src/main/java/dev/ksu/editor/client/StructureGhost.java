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
import org.lwjgl.opengl.GL11;

/** Batch exposed voxel faces once per orientation. Moving the anchor only changes the model matrix. */
final class StructureGhost {
    // Minecraft facing order is down, up, north, south, west, east. Vertex bits are X=1, Y=2, Z=4.
    private static final int[][] QUADS = {
        {0, 1, 5, 4}, {2, 6, 7, 3}, {0, 2, 3, 1}, {4, 5, 7, 6}, {0, 4, 6, 2}, {1, 3, 7, 5}
    };
    private StructureData cached;
    private BufferBuilder.State mesh;
    private boolean red;

    void clear() { cached = null; mesh = null; }

    void draw(Placement placement) {
        StructureData data = placement.shape;
        boolean deletion = placement.kind == StructureAction.DELETE;
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.pushMatrix();
        GlStateManager.translate(placement.origin.getX(), placement.origin.getY(), placement.origin.getZ());
        GlStateManager.enablePolygonOffset();
        GlStateManager.doPolygonOffset(-1, -2);
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        if (cached == data && red == deletion) buf.setVertexState(mesh);
        else {
            Map<Character, Integer> colors = new HashMap<>();
            for (int i = 0; i < data.size(); i++) {
                char code = data.code(i);
                if (code == 0) continue;
                BlockPos pos = data.offset(i);
                int color = deletion ? 0xff5252 : colors.computeIfAbsent(code, key ->
                        StructureData.decode(key).getMapColor(Minecraft.getMinecraft().world, placement.origin.add(pos)).colorValue);
                for (EnumFacing face : EnumFacing.VALUES) {
                    int x = pos.getX() + face.getXOffset(), y = pos.getY() + face.getYOffset(), z = pos.getZ() + face.getZOffset();
                    if (x >= 0 && x < data.width && y >= 0 && y < data.height && z >= 0 && z < data.length
                            && data.code(data.index(x, y, z)) != 0) continue;
                    double shade = face == EnumFacing.UP ? 1 : face.getAxis() == EnumFacing.Axis.X ? .78 : .88;
                    int r = (int) ((48 + ((color >> 16) & 255) * .80) * shade);
                    int g = (int) ((48 + ((color >> 8) & 255) * .80) * shade);
                    int b = (int) ((48 + (color & 255) * .80) * shade);
                    for (int corner : QUADS[face.getIndex()])
                        buf.pos(pos.getX() + (corner & 1), pos.getY() + ((corner >> 1) & 1),
                                pos.getZ() + ((corner >> 2) & 1)).color(r, g, b, 120).endVertex();
                }
            }
            mesh = buf.getVertexState();
            cached = data;
            red = deletion;
        }
        tess.draw();
        GlStateManager.disablePolygonOffset();
        GlStateManager.doPolygonOffset(0, 0);
        GlStateManager.popMatrix();
    }
}
