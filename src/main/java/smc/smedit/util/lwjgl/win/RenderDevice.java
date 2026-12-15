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
     * Restricts the following draws to a rectangle of the frame and clears it to
     * {@code clear} (colour and depth): one pane of a split viewport. The rectangle
     * is in canvas (AWT) pixels with a top-left origin, on a canvas of
     * {@code canvasW} x {@code canvasH}; the device maps it onto whatever size it
     * actually renders at (a swapchain may not match the canvas times its scale).
     */
    void region(int x, int y, int width, int height, int canvasW, int canvasH, Color4f clear);

    /**
     * Draws a mesh. Its primitive, texture, tint, blending and depth test come from
     * the object's flags (see {@link MeshData}); {@code mvp} is projection * modelview.
     * {@code shading} supplies the frame's lighting, applied if the mesh is lit.
     */
    void draw(JGLObj obj, Matrix4f mvp, Matrix4f modelView, Shading shading);

    /**
     * The shadow map the next {@link #beginFrame} draws before its main pass, and
     * that lit draws sample; null for none. Set before every frame.
     */
    void setShadows(ShadowMap.Frame frame);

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
