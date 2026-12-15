package smc.smedit.util.lwjgl.win;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;

import smc.smedit.ui.lwjgl.PickMatrices;
import smc.smedit.util.jgl.obj.JGLGroup;
import smc.smedit.util.jgl.obj.JGLNode;
import smc.smedit.util.jgl.obj.JGLPane;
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

    /** Behind and between the panes of a split viewport. */
    private static final Color4f PANE_GAP = new Color4f(0.08f, 0.08f, 0.09f, 1f);
    /** The active pane's border. */
    private static final Color4f PANE_ACTIVE = new Color4f(0.35f, 0.62f, 1f, 1f);

    /**
     * Draws one frame: the scene's panes (see {@link JGLScene#getPanes}), or one
     * full-canvas view when it has none.
     *
     * @param width,height      the canvas size in AWT (logical) pixels — the
     *                          viewport recorded for picking, matching mouse events
     * @param fbWidth,fbHeight  the drawable's size in device pixels
     */
    public static void draw(RenderDevice device, int width, int height, int fbWidth, int fbHeight,
            long tick, JGLScene scene) {
        draw(device, width, height, fbWidth, fbHeight, tick, scene, true);
    }

    /**
     * @param panes false to draw only the live camera's view over the whole target
     *              (a render to image), whatever the pane layout
     */
    public static void draw(RenderDevice device, int width, int height, int fbWidth, int fbHeight,
            long tick, JGLScene scene, boolean panes) {
        synchronized (scene) {
            Color4f bg = scene.getBackground() != null ? scene.getBackground() : WHITE;
            GraphicsSettings settings = GraphicsSettings.current();
            Matrix4f liveView = cameraView(scene, tick);
            Shading shading = new Shading(settings, liveView, scene.isOrthographic());
            // The shadow map is drawn first, inside the frame, before the main pass begins.
            if (shading.isLighting() && settings.shadows() != GraphicsSettings.Shadows.OFF) {
                List<ShadowMap.Mesh> casters = new ArrayList<>();
                collectCasters(scene.getNode(), null, tick, casters);
                shading.setShadows(ShadowMap.fit(settings.shadows(), shading.lightWorld(), casters));
            }
            device.setShadows(shading.shadows());
            List<JGLPane> list = panes ? scene.getPanes() : List.of();
            boolean split = list.size() > 1;
            if (!device.beginFrame(fbWidth, fbHeight, split ? PANE_GAP : bg)) {
                return;
            }
            if (!split) {
                // One view over the whole canvas: the live camera (the maximized pane, if any).
                int slot = list.isEmpty() ? (panes ? 0 : -1) : list.get(0).id;
                drawView(device, scene, tick, liveView, scene.isOrthographic(), scene.getOrthoHalfHeight(),
                        new int[]{0, 0, width, height}, height, shading, slot);
            } else {
                float sx = fbWidth / (float) width;
                float sy = fbHeight / (float) height;
                for (JGLPane pane : list) {
                    int[] r = pane.rect(width, height);
                    int[] fb = {Math.round(r[0] * sx), Math.round(r[1] * sy),
                        Math.round(r[2] * sx), Math.round(r[3] * sy)};
                    if (pane.active) {
                        int b = Math.max(1, Math.round(JGLPane.GAP * sx));
                        device.region(fb[0] - b, fb[1] - b, fb[2] + 2 * b, fb[3] + 2 * b, PANE_ACTIVE);
                    }
                    device.region(fb[0], fb[1], fb[2], fb[3], bg);
                    Matrix4f view = pane.active ? liveView
                            : new Matrix4f().set(Matrix4fLogic.toFloatArray(pane.view));
                    boolean ortho = pane.active ? scene.isOrthographic() : pane.orthographic;
                    float half = pane.active ? scene.getOrthoHalfHeight() : pane.orthoHalfHeight;
                    Shading paneShading = shading;
                    if (!pane.active) {
                        // With shadows, light every pane like the active one so the one map fits them all.
                        paneShading = shading.shadows() != null
                                ? new Shading(settings, view, ortho, shading.lightWorld())
                                : new Shading(settings, view, ortho);
                        paneShading.setShadows(shading.shadows());
                    }
                    drawView(device, scene, tick, view, ortho, half, r, height, paneShading, pane.id);
                }
            }
            device.endFrame();
        }
    }

    /**
     * Draws the scene from {@code view} into the logical rectangle {@code r}
     * (top-left origin), capturing its matrices into pick slot {@code slot} (-1: none).
     */
    private static void drawView(RenderDevice device, JGLScene scene, long tick, Matrix4f view,
            boolean ortho, float orthoHalfHeight, int[] r, int canvasH, Shading shading, int slot) {
        float aspect = r[2] / (float) r[3];
        // Picking works in canvas coordinates with a bottom-left origin.
        int[] viewport = {r[0], canvasH - r[1] - r[3], r[2], r[3]};
        drawSky(device, scene, view, aspect, viewport, tick);
        Matrix4f proj = new Matrix4f();
        if (ortho) {
            float hh = orthoHalfHeight > 0f ? orthoHalfHeight : 1f;
            proj.setOrtho(-hh * aspect, hh * aspect, -hh, hh, scene.getMinZ(), scene.getMaxZ());
        } else {
            proj.setPerspective((float) Math.toRadians(scene.getFieldOfView()), aspect,
                    scene.getMinZ(), scene.getMaxZ());
        }
        // The camera node's own transform is the view: draw its children under ours.
        JGLNode camera = scene.getNode();
        if (camera == null || camera.isCull()) {
            return;
        }
        if (!camera.isInitialized()) {
            camera.init();
        }
        Walk walk = new Walk(device, proj, viewport, tick, shading, slot);
        if (camera instanceof JGLGroup group) {
            JGLNode[] children;
            synchronized (group) {
                children = group.getChildren().toArray(new JGLNode[0]);
            }
            for (JGLNode child : children) {
                walk.draw(child, view);
            }
        } else {
            walk.draw(camera, new Matrix4f());
        }
    }

    /**
     * The background box: the camera's rotation without its translation, so it
     * never gets closer, in a perspective of its own (even in an orthographic
     * view, where a box around the eye would otherwise be a dot). Its meshes
     * are on-top, so they write no depth and the scene draws over them.
     */
    private static void drawSky(RenderDevice device, JGLScene scene, Matrix4f cameraView, float aspect,
            int[] viewport, long tick) {
        JGLNode sky = scene.getSky();
        if (sky == null || scene.getNode() == null) {
            return;
        }
        Matrix4f view = new Matrix4f(cameraView);
        view.setTranslation(0, 0, 0).normalize3x3();
        Matrix4f proj = new Matrix4f().setPerspective((float) Math.toRadians(scene.getFieldOfView()), aspect, 0.05f, 10f);
        new Walk(device, proj, viewport, tick, Shading.unlit(), -1).draw(sky, view);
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

    private record Walk(RenderDevice device, Matrix4f proj, int[] viewport, long tick, Shading shading, int slot) {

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
            if (slot >= 0 && node.getData("pickCapture") instanceof PickMatrices capture) {
                capture.capture(slot, mv, proj, viewport);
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
