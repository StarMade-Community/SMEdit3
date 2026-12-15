package smc.smedit.util.lwjgl.win;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;

import smc.smedit.ui.lwjgl.PickMatrices;
import smc.smedit.util.jgl.obj.JGLGroup;
import smc.smedit.util.jgl.obj.JGLNode;
import smc.smedit.util.jgl.obj.JGLScene;
import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Color4f;
import smc.smedit.vecmath.logic.Matrix4fLogic;

/**
 * Walks the scene graph and hands each mesh to a {@link RenderDevice}. The old
 * GL matrix stack lives here on the CPU (like StarMade's {@code GlUtil}), in
 * OpenGL clip conventions, so picking reads the same matrices whichever backend
 * draws.
 */
public final class DrawLogic {

    private static final Color4f WHITE = new Color4f(1, 1, 1, 1);

    private DrawLogic() {
    }

    /**
     * Draws one frame.
     *
     * @param width,height      the canvas size in AWT (logical) pixels — the
     *                          viewport recorded for picking, matching mouse events
     * @param fbWidth,fbHeight  the drawable's size in device pixels
     */
    public static void draw(RenderDevice device, int width, int height, int fbWidth, int fbHeight,
            long tick, JGLScene scene) {
        synchronized (scene) {
            Color4f bg = scene.getBackground() != null ? scene.getBackground() : WHITE;
            GraphicsSettings settings = GraphicsSettings.current();
            Shading shading = new Shading(settings, cameraView(scene, tick), scene.isOrthographic());
            // The shadow map is drawn first, inside the frame, before the main pass begins.
            if (shading.isLighting() && settings.shadows() != GraphicsSettings.Shadows.OFF) {
                List<ShadowMap.Mesh> casters = new ArrayList<>();
                collectCasters(scene.getNode(), null, tick, casters);
                shading.setShadows(ShadowMap.fit(settings.shadows(), shading.lightWorld(), casters));
            }
            device.setShadows(shading.shadows());
            if (!device.beginFrame(fbWidth, fbHeight, bg)) {
                return;
            }
            float aspect = width / (float) height;
            drawSky(device, scene, aspect, width, height, tick);
            Matrix4f proj = new Matrix4f();
            if (scene.isOrthographic()) {
                float hh = scene.getOrthoHalfHeight() > 0f ? scene.getOrthoHalfHeight() : 1f;
                proj.setOrtho(-hh * aspect, hh * aspect, -hh, hh, scene.getMinZ(), scene.getMaxZ());
            } else {
                proj.setPerspective((float) Math.toRadians(scene.getFieldOfView()), aspect,
                        scene.getMinZ(), scene.getMaxZ());
            }
            new Walk(device, proj, new int[]{0, 0, width, height}, tick, shading).draw(scene.getNode(), new Matrix4f());
            device.endFrame();
        }
    }

    /**
     * The background box: the camera's rotation without its translation, so it
     * never gets closer, in a perspective of its own (even in an orthographic
     * view, where a box around the eye would otherwise be a dot). Its meshes
     * are on-top, so they write no depth and the scene draws over them.
     */
    private static void drawSky(RenderDevice device, JGLScene scene, float aspect, int width, int height, long tick) {
        JGLNode sky = scene.getSky();
        JGLNode camera = scene.getNode();
        if (sky == null || camera == null) {
            return;
        }
        Matrix4f view = new Matrix4f().set(Matrix4fLogic.toFloatArray(camera.calcTransform(tick)));
        view.setTranslation(0, 0, 0).normalize3x3();
        Matrix4f proj = new Matrix4f().setPerspective((float) Math.toRadians(scene.getFieldOfView()), aspect, 0.05f, 10f);
        new Walk(device, proj, new int[]{0, 0, width, height}, tick, Shading.unlit()).draw(sky, view);
    }

    /**
     * Gathers the meshes that cast shadows with their mesh-to-world transforms.
     * {@code parent} is null at the camera node, whose own transform (the view) is
     * left out so the transforms come out in world space.
     */
    private static void collectCasters(JGLNode node, Matrix4f parent, long tick, List<ShadowMap.Mesh> out) {
        if (node == null || node.isCull()) {
            return;
        }
        if (!node.isInitialized()) {
            node.init();
        }
        Matrix4f world = parent == null ? new Matrix4f()
                : new Matrix4f(parent).mul(new Matrix4f().set(Matrix4fLogic.toFloatArray(node.calcTransform(tick))));
        if (node instanceof JGLObj obj) {
            if (ShadowMap.casts(obj)) {
                out.add(new ShadowMap.Mesh(obj, world));
            }
        } else if (node instanceof JGLGroup group) {
            JGLNode[] children;
            synchronized (group) {
                children = group.getChildren().toArray(new JGLNode[0]);
            }
            for (JGLNode child : children) {
                collectCasters(child, world, tick, out);
            }
        }
    }

    /** The camera node's transform: world to eye, the frame a world-fixed sun is turned by. */
    private static Matrix4f cameraView(JGLScene scene, long tick) {
        JGLNode camera = scene.getNode();
        return camera == null ? new Matrix4f()
                : new Matrix4f().set(Matrix4fLogic.toFloatArray(camera.calcTransform(tick)));
    }

    private record Walk(RenderDevice device, Matrix4f proj, int[] viewport, long tick, Shading shading) {

        void draw(JGLNode node, Matrix4f parent) {
            if (node == null || node.isCull()) {
                return;
            }
            if (!node.isInitialized()) {
                node.init();
            }
            Matrix4f mv = new Matrix4f(parent).mul(new Matrix4f().set(Matrix4fLogic.toFloatArray(node.calcTransform(tick))));
            // With the node's transform applied this is the view used to draw it;
            // stash it (with projection/viewport) for screen->world picking.
            if (node.getData("pickCapture") instanceof PickMatrices capture) {
                capture.capture(mv, proj, viewport);
            }
            if (node instanceof JGLObj obj) {
                synchronized (obj) {
                    device.draw(obj, new Matrix4f(proj).mul(mv), mv, shading);
                }
            } else if (node instanceof JGLGroup group) {
                JGLNode[] children;
                synchronized (group) {
                    children = group.getChildren().toArray(new JGLNode[0]);
                }
                for (JGLNode child : children) {
                    draw(child, mv);
                }
            }
        }
    }
}
