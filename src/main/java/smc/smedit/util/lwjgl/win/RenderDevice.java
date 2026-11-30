package smc.smedit.util.lwjgl.win;

import org.joml.Matrix4f;

import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Color4f;

/**
 * The small seam between the scene walk ({@link DrawLogic}) and a graphics API.
 * Implemented by {@link GLRenderDevice} and {@link VulkanRenderDevice}. All
 * matrices are computed on the CPU in OpenGL clip conventions; a device adapts
 * them to its own (Vulkan flips Y and halves the depth range). Every call runs
 * on the viewport's render thread.
 */
public interface RenderDevice {

    /**
     * Starts a frame cleared to {@code clear}. Returns false to skip the frame
     * (e.g. the surface is zero-sized or the swapchain is being rebuilt).
     */
    boolean beginFrame(int width, int height, Color4f clear);

    /**
     * Draws a mesh. Its primitive, texture, tint, blending and depth test come from
     * the object's flags (see {@link MeshData}); {@code mvp} is projection * modelview.
     */
    void draw(JGLObj obj, Matrix4f mvp);

    /** Submits and presents the frame. */
    void endFrame();

    /** Frees every GPU resource. The device is unusable afterwards. */
    void dispose();

    /** Vulkan reports a lost device by throwing this (StarMade's DeviceLostException). */
    final class DeviceLostException extends RuntimeException {
        public DeviceLostException(String message) {
            super(message);
        }
    }
}
