package dev.ksu.editor.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/** Local view entity. Never inserted into the world or used as the network player. */
final class EditorCamera {
    final EntityOtherPlayerMP eye;
    private final Minecraft mc;
    private final Entity previous;
    private final int perspective, reach;
    private int cursorX, cursorY;
    boolean looking;
    private boolean discardMotion;

    EditorCamera(Minecraft mc, int reach) {
        this.reach = reach;
        this.mc = mc;
        previous = mc.getRenderViewEntity();
        perspective = mc.gameSettings.thirdPersonView;
        eye = new EntityOtherPlayerMP(mc.world, mc.player.getGameProfile());
        eye.noClip = true;
        eye.setPosition(mc.player.posX, mc.player.posY + mc.player.getEyeHeight() - eye.getEyeHeight(), mc.player.posZ);
        angles(mc.player.rotationYaw, mc.player.rotationPitch);
        syncChunkCoordinates();
        rememberPosition();
        mc.gameSettings.thirdPersonView = 0;
        mc.setRenderViewEntity(eye);
    }

    void beginLook() {
        if (looking || !Display.isActive()) return;
        cursorX = Mouse.getX();
        cursorY = Mouse.getY();
        Mouse.setGrabbed(true);
        discardMotion = true;
        looking = true;
    }

    void endLook() {
        if (!looking) return;
        looking = false;
        Mouse.setGrabbed(false);
        if (Display.isActive()) Mouse.setCursorPosition(cursorX, cursorY);
    }

    void rotate() {
        if (!looking) return;
        if (!Display.isActive() || !Mouse.isGrabbed() || !EditorKeys.held(EditorKeys.LOOK)) endLook();
    }

    void motion(int dx, int dy) {
        if (!looking || !Display.isActive() || !Mouse.isGrabbed()) return;
        if (dx == 0 && dy == 0) return;
        if (discardMotion) { discardMotion = false; return; }
        float f = mc.gameSettings.mouseSensitivity * 0.6f + 0.2f;
        float gain = f * f * f * 8f * 0.15f;
        // Ignore individual cursor warps, without discarding the other events in a fast turn.
        if (Math.abs(dx * gain) > 90 || Math.abs(dy * gain) > 90) return;
        angles(eye.rotationYaw + dx * gain,
                MathHelper.clamp(eye.rotationPitch - dy * gain * (mc.gameSettings.invertMouse ? -1 : 1), -90, 90));
    }

    private void angles(float yaw, float pitch) {
        eye.prevRotationYaw = eye.rotationYaw = eye.rotationYawHead = eye.prevRotationYawHead = yaw;
        eye.prevRotationPitch = eye.rotationPitch = pitch;
    }

    void tick(double multiplier, boolean moving) {
        rememberPosition();
        if (!moving || !Display.isActive()) return;
        double forward = axis(EditorKeys.held(EditorKeys.FORWARD), EditorKeys.held(EditorKeys.BACK));
        double left = axis(EditorKeys.held(EditorKeys.LEFT), EditorKeys.held(EditorKeys.RIGHT));
        double up = axis(EditorKeys.held(EditorKeys.UP), EditorKeys.held(EditorKeys.DOWN));
        double yaw = Math.toRadians(eye.rotationYaw);
        Vec3d movement = eye.getLookVec().scale(forward).add(left * Math.cos(yaw), up, left * Math.sin(yaw));
        double speed = EditorKeys.held(EditorKeys.FAST) ? 1.35 : 0.4;
        Vec3d next = eye.getPositionVector().add(movement.normalize().scale(speed * multiplier));
        Vec3d origin = mc.player.getPositionVector();
        Vec3d offset = next.subtract(origin);
        if (reach > 0 && offset.length() > reach) next = origin.add(offset.normalize().scale(reach));
        eye.setPosition(next.x, MathHelper.clamp(next.y, 0, 255), next.z);
        syncChunkCoordinates();
    }

    private void syncChunkCoordinates() {
        eye.chunkCoordX = MathHelper.floor(eye.posX) >> 4;
        eye.chunkCoordY = MathHelper.floor(eye.posY) >> 4;
        eye.chunkCoordZ = MathHelper.floor(eye.posZ) >> 4;
    }

    private static int axis(boolean plus, boolean minus) { return (plus ? 1 : 0) - (minus ? 1 : 0); }

    private void rememberPosition() {
        eye.lastTickPosX = eye.prevPosX = eye.posX;
        eye.lastTickPosY = eye.prevPosY = eye.posY;
        eye.lastTickPosZ = eye.prevPosZ = eye.posZ;
    }

    void detach() {
        endLook();
        if (mc.getRenderViewEntity() == eye) {
            mc.setRenderViewEntity(previous != null && previous.world == mc.world ? previous : mc.player);
        }
        mc.gameSettings.thirdPersonView = perspective;
    }
}
