/**
 * Copyright 2014 
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.ui.lwjgl;

import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.RenderPoly;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.UndoBuffer;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Draft;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.keymap.Keymap;
import smc.smedit.ui.lwjgl.sky.SkyPreset;
import smc.smedit.ui.lwjgl.sky.Skybox;
import smc.smedit.ui.tool.EditorTool;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.util.jgl.obj.JGLCamera;
import smc.smedit.scene.Scene;
import smc.smedit.logic.SelectionModel;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.util.jgl.obj.JGLGroup;
import smc.smedit.util.lwjgl.win.GraphicsSettings;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.util.jgl.obj.JGLNode;
import smc.smedit.util.jgl.obj.JGLPane;
import smc.smedit.util.jgl.obj.JGLScene;
import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.util.lwjgl.win.JGLCanvas;
import smc.smedit.vecmath.Color3f;
import smc.smedit.vecmath.Color4f;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Vector3f;
import smc.smedit.vecmath.logic.TransformEye;

@SuppressWarnings("serial")
public class LWJGLRenderPanel extends RenderPanel {

    private static final Logger log = Logger.getLogger(LWJGLRenderPanel.class.getName());

    private final JGLCanvas mCanvas;
    private final JGLScene mScene;
    /** The swappable background behind the scene. */
    private final Skybox mSkybox;
    public JGLCamera mUniverse;
    private final JGLGroup mBlocks;
    /** Read-only geometry for the scene's other (non-active) visible objects, each at its transform. */
    private final JGLGroup mContext;
    private final JGLGroup mSelection;
    /** Docking hints: free rails, the targeted one, and where the docking object would land. */
    private final JGLGroup mRails;
    private final JGLGroup mAxis;
    private final JGLGroup mGrid;
    /** The Move tool's manipulator (axis + plane handles); empty for every other tool. */
    private final JGLGroup mGizmo;

    /** Where the axis/grid guide is centred. */
    private AxisAnchor mAxisAnchor = AxisAnchor.SCENE;
    private boolean mShowGrid = true;
    private boolean mShowDrafts = true;
    /** Each visible object's draft, a child of its mesh group so that it moves along in drags. */
    private final List<JGLGroup> mDrafts = new ArrayList<>();

    private CameraMode mCameraMode = CameraMode.ORBIT;

    private static final Color3f AXIS_X = new Color3f(0.90f, 0.25f, 0.25f);
    private static final Color3f AXIS_Y = new Color3f(0.30f, 0.85f, 0.30f);
    private static final Color3f AXIS_Z = new Color3f(0.35f, 0.45f, 1.00f);

    private SparseMatrix<Block> mFilteredGrid;
    private Shading mShading = Shading.TEXTURED;
    /** The ambient occlusion the current block meshes were built with. */
    private GraphicsSettings.AmbientOcclusion mBakedOcclusion;
    private boolean mDontDraw;
    private UndoBuffer mUndoer;

    Vector3f mPOVTranslate;

    /** The point the camera orbits around (the ship centre); set by {@link #setLookAt}. */
    Point3f mOrbitCenter = new Point3f();

    /** Camera position at the last transparent-mesh depth sort (skip re-sorting when it barely moved). */
    private Point3f mLastSortCam;
    /** GL matrices of the block group, captured each frame for screen->world picking. */
    private final PickMatrices mPickMatrices = new PickMatrices();

    /**
     * A viewport pane's camera while another pane has the live one. Panes 0, 2 and 3
     * (top, front, side) are axis views: with an {@link #axis} they stay square-on,
     * so right-drag pans instead of orbiting. Pane 1 is the perspective view.
     */
    private static final class PaneCamera {
        /** Direction the view looks from (as for {@link #viewAlong}); null for a free view. */
        float[] axis;
        TransformEye eye;
        boolean ortho;
        float orthoHalfHeight;
        Point3f orbit;
        CameraMode mode = CameraMode.ORBIT;
        /** Whether this pane has a camera yet (set the first time it's framed or left). */
        boolean framed;

        PaneCamera(float[] axis) {
            this.axis = axis;
        }
    }

    /** The quad layout, Maya's: top | perspective over front | side, as {x, y} of each quarter. */
    private static final float[][] QUAD_CELLS = {{0f, 0f}, {0.5f, 0f}, {0f, 0.5f}, {0.5f, 0.5f}};
    private static final int PERSP_PANE = 1;
    private final PaneCamera[] mPaneCams = {
        new PaneCamera(new float[]{0f, 1f, 0f}), // top
        new PaneCamera(null),                    // perspective
        new PaneCamera(new float[]{0f, 0f, 1f}), // front
        new PaneCamera(new float[]{1f, 0f, 0f}), // side
    };
    /** The pane with the live camera: the one under the mouse, or the maximized one. */
    private int mActivePane = PERSP_PANE;
    private boolean mQuad;

    /** The quick-action icons in the top-right corner. */
    private final ViewportOverlay mOverlay = new ViewportOverlay();
    /** Re-reads the buttons' states, which key bindings and menus also change. */
    private final Timer mOverlayTimer = new Timer(200, e -> mOverlay.refresh());

    /** True while a model swap is a mere edit-target change (click-to-focus): don't re-frame. */
    private boolean mSuppressReframe;
    /** Set (from any thread) around a model swap that must keep the view: see {@link #runKeepingView}. */
    private volatile boolean mKeepView;

    public LWJGLRenderPanel() {
        mUndoer = new UndoBuffer();
        mPOVTranslate = new Vector3f();
        mScene = new JGLScene();
        mScene.setBackground(new Color4f());
        mSkybox = new Skybox(mScene);
        mSkybox.applyDefault();
        mUniverse = new JGLCamera();
        mScene.setNode(mUniverse);
        mBlocks = new JGLGroup();
        // Render thread stashes the block group's GL matrices here for picking.
        mBlocks.setData("pickCapture", mPickMatrices);
        mPickMatrices.setActiveSlot(mActivePane);
        updatePanes();
        mUniverse.getChildren().add(mBlocks);
        // Non-active scene objects render here as read-only context (no picking).
        mContext = new JGLGroup();
        mUniverse.getChildren().add(mContext);
        mSelection = new JGLGroup();
        mUniverse.getChildren().add(mSelection);
        mRails = new JGLGroup();
        mUniverse.getChildren().add(mRails);
        mAxis = new JGLGroup();
        mUniverse.getChildren().add(mAxis);
        mGrid = new JGLGroup();
        mUniverse.getChildren().add(mGrid);
        // Drawn last and depth-test-off, so the Move gizmo sits over everything.
        mGizmo = new JGLGroup();
        mUniverse.getChildren().add(mGizmo);
        mCanvas = new JGLCanvas();
        mCanvas.setScene(mScene);
        // Lighting is read every frame; ambient occlusion is baked into the block meshes.
        mBakedOcclusion = GraphicsSettings.current().ambientOcclusion();
        GraphicsSettings.addListener(() -> SwingUtilities.invokeLater(() -> {
            var ao = GraphicsSettings.current().ambientOcclusion();
            if (ao != mBakedOcclusion) {
                mBakedOcclusion = ao;
                updateTiles();
            }
        }));
        setLayout(new BorderLayout());
        add("Center", mCanvas);
        // The GL canvas is a heavyweight java.awt.Canvas, which reports its current
        // size as its minimum — so a docking split divider can't shrink the viewport
        // and neighbouring panels (e.g. the Brush palette) can't be grown by dragging
        // it. Pin a small minimum so the viewport yields space on demand.
        Dimension minView = new Dimension(80, 80);
        mCanvas.setMinimumSize(minView);
        setMinimumSize(minView);
        MouseAdapter ma = new LWJGLMouseAdapter(this);
        mCanvas.addMouseListener(ma);
        mCanvas.addMouseMotionListener(ma);
        mCanvas.addMouseWheelListener(ma);
        // Fly-camera keys and tool shortcuts: plain AWT key events on the focused
        // viewport surface (a click on the viewport claims focus). Also a focus
        // listener, so held keys are cleared when the viewport loses focus.
        LWJGLKeyEventDispatcher keys = new LWJGLKeyEventDispatcher(this);
        mCanvas.addKeyListener(keys);
        mCanvas.addFocusListener(keys);
        // Single-key bindings (tool shortcuts, …) fire only while this has focus.
        Keymap.get().setViewport(mCanvas);
        // A model swap normally re-frames the camera (open / undo). But when the swap
        // is just re-targeting which entity we edit (click-to-focus), the world-space
        // scene is unchanged and re-framing would jarringly snap the view — so only
        // refresh the geometry in that case.
        StarMadeLogic.getInstance().addPropertyChangeListener("model", ev -> {
            if (mSuppressReframe || mKeepView) {
                updateTiles();
            } else {
                reframePanes();
            }
        });
        // Refresh the viewport highlight whenever the selection changes (and the
        // axis/grid too, when they're anchored to the selection).
        StarMadeLogic.getInstance().getSelection().addListener(this::onSelectionChanged);
        // The Move gizmo only shows for the Move tool, so rebuild it when the tool changes.
        ToolController.get().addListener(
                new ToolController.Listener() {
                    @Override
                    public void toolChanged(EditorTool tool) {
                        updateGizmo();
                    }
                });
    }

    @Override
    public SkyPreset getBackgroundPreset() {
        return mSkybox.getPreset();
    }

    @Override
    public void setBackgroundPreset(SkyPreset preset) {
        mSkybox.show(preset);
    }

    @Override
    public void randomizeBackground() {
        mSkybox.randomize();
    }

    @Override
    public CameraMode getCameraMode() {
        return mCameraMode;
    }

    @Override
    public void setCameraMode(CameraMode mode) {
        if (mode != null) {
            mCameraMode = mode;
        }
    }

    /** Flips between orbit (turntable) and first-person (free-look) control. */
    @Override
    public void toggleCameraMode() {
        mCameraMode = (mCameraMode == CameraMode.ORBIT)
                ? CameraMode.FIRST_PERSON : CameraMode.ORBIT;
        log.fine("Camera mode: " + mCameraMode);
    }

    @Override
    public void updateTransform() {
        syncOrthoHalfHeight();
        sortTransparent(mUniverse.getCamera().getLocation());
        updateGizmo();   // keep the move gizmo screen-sized and centred as the view moves
    }

    /**
     * Keeps the orthographic view box sized to match the perspective framing at
     * the current orbit distance, so zoom behaves the same in both modes.
     */
    private void syncOrthoHalfHeight() {
        Point3f loc = mUniverse.getCamera().getLocation();
        float dx = loc.x - mOrbitCenter.x;
        float dy = loc.y - mOrbitCenter.y;
        float dz = loc.z - mOrbitCenter.z;
        float dist = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        mScene.setOrthoHalfHeight((float) (dist * Math.tan(Math.toRadians(mScene.getFieldOfView() / 2.0))));
    }

    // ---- quad view -------------------------------------------------------

    @Override
    public boolean isQuadView() {
        return mQuad;
    }

    @Override
    public void setQuadView(boolean quad) {
        if (quad == mQuad) {
            return;
        }
        mQuad = quad;
        if (quad) {
            // Panes never seen yet get their default view now.
            for (int k = 0; k < mPaneCams.length; k++) {
                if (k != mActivePane && !mPaneCams[k].framed) {
                    frameStoredPane(k);
                }
            }
        }
        updatePanes();
    }

    /**
     * Makes the pane under the canvas point (bottom-left origin, as the mouse
     * reports it) the live one, so the camera controls, tools and picking act in
     * it. Only the quad view has more than one pane.
     */
    public void activatePaneAt(int x, int y) {
        if (!mQuad) {
            return;
        }
        Dimension size = mCanvas.getSurfaceSize();
        if (size.width <= 0 || size.height <= 0) {
            return;
        }
        float fx = x / (float) size.width;
        float fy = (size.height - 1 - y) / (float) size.height;
        for (int k = 0; k < QUAD_CELLS.length; k++) {
            if (fx >= QUAD_CELLS[k][0] && fx < QUAD_CELLS[k][0] + 0.5f
                    && fy >= QUAD_CELLS[k][1] && fy < QUAD_CELLS[k][1] + 0.5f) {
                activatePane(k);
                return;
            }
        }
    }

    private void activatePane(int k) {
        if (k == mActivePane) {
            return;
        }
        synchronized (mScene) {
            storeLiveCamera(mActivePane);
            mActivePane = k;
            loadLiveCamera(k);
        }
        mPickMatrices.setActiveSlot(k);
        mLastSortCam = null;
        updateTransform();
        updatePanes();
    }

    /**
     * Whether the live pane is an axis view (top / front / side) of the quad layout,
     * whose camera stays square-on: right-drag pans it rather than orbiting.
     */
    public boolean isViewLocked() {
        return mActivePane != PERSP_PANE && mPaneCams[mActivePane].axis != null;
    }

    /** Copies the live camera into pane {@code k}'s store. Call holding the scene lock. */
    private void storeLiveCamera(int k) {
        PaneCamera p = mPaneCams[k];
        p.eye = mUniverse.getCamera().copy();
        p.ortho = mScene.isOrthographic();
        p.orthoHalfHeight = mScene.getOrthoHalfHeight();
        p.orbit = new Point3f(mOrbitCenter);
        p.mode = mCameraMode;
        p.framed = true;
    }

    /** Makes pane {@code k}'s stored camera the live one. Call holding the scene lock. */
    private void loadLiveCamera(int k) {
        PaneCamera p = mPaneCams[k];
        mUniverse.setTransform(p.eye.copy());
        mScene.setOrthographic(p.ortho);
        mScene.setOrthoHalfHeight(p.orthoHalfHeight);
        mOrbitCenter = new Point3f(p.orbit);
        mCameraMode = p.mode;
    }

    /** Frames the live camera with pane {@code k}'s default view (camera only, no rebuild). */
    private void frameDefault(int k) {
        float[] axis = mPaneCams[k].axis;
        mCameraMode = CameraMode.ORBIT;
        if (axis != null && k != PERSP_PANE) {
            mScene.setOrthographic(true);
            frameCamera(new Point3f(axis[0], axis[1], axis[2]));
        } else {
            // The 3/4 view resetCamera gives.
            mScene.setOrthographic(false);
            float n = (float) Math.sqrt(3);
            frameCamera(new Point3f(-1f / n, 1f / n, 1f / n));
        }
        syncOrthoHalfHeight();
    }

    /** Frames a pane that isn't live, by borrowing the live camera for a moment. */
    private void frameStoredPane(int k) {
        synchronized (mScene) {
            storeLiveCamera(mActivePane);
            frameDefault(k);
            storeLiveCamera(k);
            loadLiveCamera(mActivePane);
        }
    }

    /**
     * A newly loaded model: the live view frames it as it always has, and the other
     * panes are re-framed (now in the quad view, or the next time it opens).
     */
    private void reframePanes() {
        if (isViewLocked()) {
            float[] a = mPaneCams[mActivePane].axis;
            mScene.setOrthographic(true);
            frameCamera(new Point3f(a[0], a[1], a[2]));
        } else {
            frameCamera(new Point3f(0, 0, -1));
        }
        for (int k = 0; k < mPaneCams.length; k++) {
            if (k != mActivePane) {
                mPaneCams[k].framed = false;
                if (mQuad) {
                    frameStoredPane(k);
                }
            }
        }
        updateTiles();
        updatePanes();
    }

    /** Publishes the pane layout to the renderer: the live pane alone, or all four. */
    private void updatePanes() {
        List<JGLPane> panes = new ArrayList<>();
        if (!mQuad) {
            panes.add(new JGLPane(mActivePane, 0f, 0f, 1f, 1f, true, null, false, 1f));
        } else {
            for (int k = 0; k < mPaneCams.length; k++) {
                PaneCamera p = mPaneCams[k];
                boolean live = k == mActivePane;
                panes.add(new JGLPane(k, QUAD_CELLS[k][0], QUAD_CELLS[k][1], 0.5f, 0.5f, live,
                        live || p.eye == null ? null : p.eye.copy(), p.ortho, p.orthoHalfHeight,
                        k == PERSP_PANE, PaneLabels.get(paneName(k))));
            }
        }
        mScene.setPanes(panes);
    }

    /** Shows {@code actions} as icon buttons in the viewport's top-right corner (empty: none). */
    public void setQuickActions(List<ViewportOverlay.Action> actions) {
        mOverlay.setActions(actions);
        mScene.setOverlay(mOverlay.label());
        if (actions.isEmpty()) {
            mOverlayTimer.stop();
        } else {
            mOverlayTimer.start();
        }
    }

    /**
     * The pane holding the quick-action strip (the top-right one) as {x, y, w, h}
     * on the canvas, top-left origin; null before the surface has a size.
     */
    private int[] overlayPaneRect() {
        Dimension size = mCanvas.getSurfaceSize();
        if (size.width <= 0 || size.height <= 0) {
            return null;
        }
        for (JGLPane pane : mScene.getPanes()) {
            if (pane.y == 0f && pane.x + pane.w >= 1f) {
                return pane.rect(size.width, size.height);
            }
        }
        return new int[]{0, 0, size.width, size.height};
    }

    /**
     * Tracks the mouse over the quick actions (bottom-left origin, as the mouse
     * reports it; {@code inside} false when it left the viewport). Returns whether
     * it's over a button.
     */
    public boolean overlayHover(int x, int y, boolean inside) {
        int[] r = overlayPaneRect();
        if (r == null || mOverlay.label() == null) {
            return false;
        }
        int ty = mCanvas.getSurfaceSize().height - 1 - y;
        return mOverlay.hover(x - r[0], ty - r[1], r[2], inside);
    }

    /** Runs the quick action under a press, if any; returns whether the press hit one. */
    public boolean overlayPress(int x, int y) {
        int[] r = overlayPaneRect();
        if (r == null || mOverlay.label() == null) {
            return false;
        }
        int ty = mCanvas.getSurfaceSize().height - 1 - y;
        return mOverlay.press(x - r[0], ty - r[1], r[2]);
    }

    /** The pane's tag: its view direction for an axis pane (as the 2D View menu names them). */
    private String paneName(int k) {
        float[] a = mPaneCams[k].axis;
        if (k == PERSP_PANE || a == null) {
            return k == PERSP_PANE ? "Persp" : "View";
        }
        if (a[1] > 0.5f) {
            return "Top";
        } else if (a[1] < -0.5f) {
            return "Bottom";
        } else if (a[2] > 0.5f) {
            return "Front";
        } else if (a[2] < -0.5f) {
            return "Back";
        } else if (a[0] > 0.5f) {
            return "Side +X";
        }
        return "Side −X";
    }

    /**
     * Re-sorts the glass/transparent mesh back-to-front for the current camera so
     * it blends correctly. Skipped when the camera has barely moved since the last
     * sort (keeps dragging cheap); the order only needs updating as the view swings.
     */
    private void sortTransparent(Point3f cam) {
        // Each visible object's mesh is a child group of mBlocks now, so the glass
        // meshes sit one level down. Collect them all and sort each.
        List<JGLObj> glass = new ArrayList<>();
        for (JGLNode c : mBlocks.getChildren()) {
            if (c instanceof JGLObj && ((JGLObj) c).isTransparent()) {
                glass.add((JGLObj) c);
            } else if (c instanceof JGLGroup) {
                for (JGLNode g : ((JGLGroup) c).getChildren()) {
                    if (g instanceof JGLObj && ((JGLObj) g).isTransparent()) {
                        glass.add((JGLObj) g);
                    }
                }
            }
        }
        if (glass.isEmpty()) {
            mLastSortCam = null;
            return;
        }
        if (mLastSortCam != null) {
            float mx = cam.x - mLastSortCam.x, my = cam.y - mLastSortCam.y, mz = cam.z - mLastSortCam.z;
            if (mx * mx + my * my + mz * mz < 0.25f) { // moved < 0.5 world units
                return;
            }
        }
        for (JGLObj o : glass) {
            LWJGLRenderLogic.sortTransparentQuads(o, cam);
        }
        mLastSortCam = new Point3f(cam);
    }

    @Override
    public void setOrthographic(boolean orthographic) {
        mScene.setOrthographic(orthographic);
        if (!orthographic) {
            mPaneCams[mActivePane].axis = null; // a perspective view is free to orbit
        }
        updateTransform();
        updatePanes();
    }

    @Override
    public boolean isOrthographic() {
        return mScene.isOrthographic();
    }

    @Override
    public void resetCamera() {
        float[] paneAxis = mPaneCams[mActivePane].axis;
        if (paneAxis != null && mActivePane != PERSP_PANE) {
            // An axis pane re-frames square-on, staying the view it is.
            viewAlong(paneAxis[0], paneAxis[1], paneAxis[2]);
            return;
        }
        // Look down at the ship from the top-left (a 3/4 view): camera up (+Y),
        // left (-X) and back (-Z) of the model centre. setLookAt scales the axis
        // by the model size, so normalize it for a consistent distance.
        Point3f axis = new Point3f(-1f, 1f, 1f);
        float len = (float) Math.sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z);
        if (len > 0f) {
            axis.scale(1f / len);
        }
        setLookAt(axis);
    }

    @Override
    public void viewAlong(float x, float y, float z) {
        if (mActivePane != PERSP_PANE) {
            mPaneCams[mActivePane].axis = new float[]{x, y, z};
        }
        setOrthographic(true);
        setLookAt(new Point3f(x, y, z));
    }

    public void setLookAt(Point3f axis) {
        frameCamera(axis);
        updateTiles();
    }

    /** Points the live camera at the whole scene from direction {@code axis} (no mesh rebuild). */
    private void frameCamera(Point3f axis) {
        // Frame the WHOLE scene in world space (all visible objects at their world
        // transforms), so the camera stays put when the active object changes — only
        // the scene's overall bounds drive framing, not which entity is "current".
        Point3f lo = new Point3f();
        Point3f hi = new Point3f();
        Point3f center;
        float maxModel;
        if (sceneWorldBounds(lo, hi)) {
            center = new Point3f((lo.x + hi.x) / 2f, (lo.y + hi.y) / 2f, (lo.z + hi.z) / 2f);
            maxModel = Math.max(hi.x - lo.x, Math.max(hi.y - lo.y, hi.z - lo.z)) + 1;
        } else {
            center = new Point3f(0, 0, 0);
            maxModel = 16f;
        }
        mOrbitCenter = new Point3f(center);
        Point3f standHere = new Point3f(axis);
        standHere.scale(maxModel * 2);
        standHere.add(center);
        mUniverse.getCamera().lookAt(standHere, center);
    }

    /**
     * Tells the scene how big its content is, so the renderer's clip planes cover
     * a large entity. Padded for the axis lines and floor grid, which reach a
     * little past the blocks.
     */
    private void updateContentBounds() {
        Point3f lo = new Point3f();
        Point3f hi = new Point3f();
        if (!sceneWorldBounds(lo, hi)) {
            mScene.setContentBounds(null);
            return;
        }
        float dx = hi.x - lo.x + 1, dy = hi.y - lo.y + 1, dz = hi.z - lo.z + 1;
        float halfDiagonal = (float) Math.sqrt(dx * dx + dy * dy + dz * dz) / 2f;
        mScene.setContentBounds(new float[]{(lo.x + hi.x) / 2f, (lo.y + hi.y) / 2f, (lo.z + hi.z) / 2f,
            halfDiagonal * 1.25f + 16f});
    }

    /**
     * World-space AABB over every visible scene object (each grid's local bounds
     * transformed by its world matrix), or the legacy active grid at the origin when
     * there is no scene. Returns {@code false} (leaving lo/hi untouched) if empty.
     */
    private boolean sceneWorldBounds(Point3f lo, Point3f hi) {
        boolean[] any = {false};
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        Scene scene = sm != null ? sm.getScene() : null;
        if (scene != null && !scene.getObjects().isEmpty()) {
            for (SceneObject o : scene.getObjects()) {
                if (o.isVisible() && o.getGrid() != null && o.getGrid().size() > 0) {
                    accumulateBounds(o.getGrid(), o.getTransform(), lo, hi, any);
                    Draft draft = shownDraft(o);
                    if (draft != null) {
                        for (Draft.Shape s : draft.shapes()) {
                            for (int i = 0; i < s.size(); i++) {
                                Point3f p = draftPoint(s.corners(), i);
                                o.getTransform().transform(p);
                                accumulate(p, lo, hi, any);
                            }
                        }
                    }
                }
            }
        }
        if (!any[0]) {
            SparseMatrix<Block> g = StarMadeLogic.getModel();
            if (g != null && g.size() > 0) {
                Matrix4f id = new Matrix4f();
                id.setIdentity();
                accumulateBounds(g, id, lo, hi, any);
            }
        }
        return any[0];
    }

    /** Expands lo/hi to enclose a grid's local AABB transformed into world space. */
    private static void accumulateBounds(SparseMatrix<Block> grid, Matrix4f world,
            Point3f lo, Point3f hi, boolean[] any) {
        Point3i gl = new Point3i();
        Point3i gh = new Point3i();
        grid.getBounds(gl, gh);
        for (int i = 0; i < 8; i++) {
            Point3f c = new Point3f((i & 1) == 0 ? gl.x : gh.x,
                    (i & 2) == 0 ? gl.y : gh.y, (i & 4) == 0 ? gl.z : gh.z);
            world.transform(c);
            accumulate(c, lo, hi, any);
        }
    }

    private static void accumulate(Point3f c, Point3f lo, Point3f hi, boolean[] any) {
        if (!any[0]) {
            lo.set(c);
            hi.set(c);
            any[0] = true;
        } else {
            lo.x = Math.min(lo.x, c.x);
            lo.y = Math.min(lo.y, c.y);
            lo.z = Math.min(lo.z, c.z);
            hi.x = Math.max(hi.x, c.x);
            hi.y = Math.max(hi.y, c.y);
            hi.z = Math.max(hi.z, c.z);
        }
    }

    private static final Color3f DRAFT_LINE = new Color3f(0.75f, 0.78f, 0.82f);

    /** The object's draft if drafts are shown, else null. */
    private Draft shownDraft(SceneObject o) {
        return mShowDrafts && o.getMeta() != null ? o.getMeta().getDraft() : null;
    }

    /** A draft coordinate (half blocks from the core) in the object's grid space. */
    private static Point3f draftPoint(int[] corners, int i) {
        Point3i core = ShipLogic.core();
        return new Point3f(core.x + corners[i * 3] / 2f, core.y + corners[i * 3 + 1] / 2f,
                core.z + corners[i * 3 + 2] / 2f);
    }

    /** Draws the object's draft as the outlines of its shapes; edges they share are drawn once. */
    private void addDraft(JGLGroup grp, SceneObject o) {
        Draft draft = shownDraft(o);
        if (draft == null) {
            return;
        }
        List<Point3f> verts = new ArrayList<>();
        List<Color3f> cols = new ArrayList<>();
        Set<Set<Point3f>> drawn = new HashSet<>();
        for (Draft.Shape s : draft.shapes()) {
            int n = s.size();
            for (int i = 0; i < (n < 3 ? n - 1 : n); i++) {
                Point3f a = draftPoint(s.corners(), i);
                Point3f b = draftPoint(s.corners(), (i + 1) % n);
                if (!a.equals(b) && drawn.add(Set.of(a, b))) {
                    LWJGLRenderLogic.addLine(verts, cols, a, b, DRAFT_LINE);
                }
            }
        }
        JGLObj obj = LWJGLRenderLogic.linesToObj(verts, cols);
        if (obj != null) {
            JGLGroup lines = new JGLGroup();
            lines.add(obj);
            grp.add(lines);
            mDrafts.add(lines);
        }
    }

    /** Applies the view filter + layer visibility to a grid (for the active document). */
    private SparseMatrix<Block> filtered(SparseMatrix<Block> grid) {
        if (grid == null) {
            return new SparseMatrix<>();
        }
        SparseMatrix<Block> g = grid;
        if (StarMadeLogic.getInstance().getViewFilter() != null) {
            g = StarMadeLogic.getInstance().getViewFilter().modify(g, null, StarMadeLogic.getInstance(), null);
        }
        return StarMadeLogic.getInstance().getLayers().applyVisibility(g);
    }

    /**
     * The pickable objects, each with its world transform. {@code activeOnly} limits
     * it to the active object (used by drag continuation / cursor readout so a stroke
     * stays on the object it started on); otherwise every visible object is included.
     */
    private List<RaycastPicker.Target> sceneTargets(boolean activeOnly) {
        List<RaycastPicker.Target> out = new ArrayList<>();
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        Scene scene = sm != null ? sm.getScene() : null;
        SceneObject active = sm != null ? sm.getActiveObject() : null;
        if (scene != null && !scene.getObjects().isEmpty()) {
            for (SceneObject o : scene.getObjects()) {
                if (activeOnly && o != active) {
                    continue;
                }
                if (!o.isVisible() || o.getGrid() == null) {
                    continue;
                }
                Matrix4f w = new Matrix4f();
                w.set(o.getTransform());
                out.add(new RaycastPicker.Target(o, w, o.getGrid()));
            }
        } else {
            SparseMatrix<Block> g = StarMadeLogic.getModel();
            if (g != null) {
                Matrix4f id = new Matrix4f();
                id.setIdentity();
                out.add(new RaycastPicker.Target(null, id, g));
            }
        }
        return out;
    }

    @Override
    public void updateTiles() {
        updateAxis();
        updateGrid();
        updateContentBounds();
        mBlocks.getChildren().clear();
        mObjectGroups.clear();
        mDrafts.clear();
        mContext.getChildren().clear(); // retired: every object now renders under mBlocks
        if (mDontDraw) {
            mFilteredGrid = new SparseMatrix<>();
            mLastSortCam = null;
            updateSelectionBox();
            updateTransform();
            return;
        }
        // World-space render: every visible object as a child group of mBlocks at its
        // own world transform. mBlocks stays at identity, so the captured pick matrices
        // remain world→eye. The active object also gets the view filter / layer masks.
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        Scene scene = sm != null ? sm.getScene() : null;
        SceneObject active = sm != null ? sm.getActiveObject() : null;
        if (scene == null || scene.getObjects().isEmpty()) {
            mFilteredGrid = filtered(StarMadeLogic.getModel());
            LWJGLRenderLogic.addBlocks(mBlocks, mFilteredGrid, mShading);
        } else {
            for (SceneObject o : new ArrayList<>(scene.getObjects())) {
                if (!o.isVisible() || o.getGrid() == null) {
                    continue;
                }
                boolean isActive = (o == active);
                SparseMatrix<Block> g = isActive ? filtered(o.getGrid()) : o.getGrid();
                if (isActive) {
                    mFilteredGrid = g;
                }
                JGLGroup grp = new JGLGroup();
                Matrix4f m = new Matrix4f();
                m.set(o.getTransform());
                grp.setTransform(m);
                LWJGLRenderLogic.addBlocks(grp, g, mShading);
                addDraft(grp, o);
                mBlocks.getChildren().add(grp);
                mObjectGroups.put(o, grp);
            }
            applyEntityPreview();
        }
        // A freshly rebuilt mesh must be re-sorted even from the same camera.
        mLastSortCam = null;
        updateSelectionBox();
        updateTransform();
    }

    public void updateSelectionBox() {
        updateSelectionHighlight();
    }

    /** Blocks the Line / Box / Sphere tool would place, drawn while it is dragged out (null = none). */
    private SparseMatrix<Block> mBuildPreview;
    /** Past this many planned blocks the preview outlines cells instead of drawing every shape. */
    private static final int MAX_SHAPED_PREVIEW = 20000;

    /** Shows the blocks a drag tool would build (active object's grid space), at their real shape; null clears it. */
    public void setBuildPreview(SparseMatrix<Block> blocks) {
        mBuildPreview = blocks == null || blocks.size() == 0 ? null : blocks;
        updateSelectionHighlight();
    }

    /** Each visible object's mesh group from the last {@link #updateTiles()}, so drags can move it live. */
    private final Map<SceneObject, JGLGroup> mObjectGroups = new LinkedHashMap<>();

    /** Local-cell offset the Move tool is previewing for a block selection (null = none). */
    private Point3i mMoveCellPreview;
    /** World-space offset the Move tool is previewing for a whole entity (null = none). */
    private Vector3f mMoveWorldPreview;
    /** World transform a gizmo-ring drag is previewing on the whole entity (null = none). */
    private Matrix4f mMoveXformPreview;

    /**
     * Previews a pending block-selection move by drawing the selection outline shifted
     * by {@code offset} (local cells). Null clears the preview. The blocks themselves
     * don't move until the gesture commits.
     */
    public void setBlockMovePreview(Point3i offset) {
        mMoveCellPreview = offset;
        mMoveWorldPreview = null;
        mMoveXformPreview = null;
        updateSelectionHighlight();
    }

    /** Previews a pending whole-entity move by shifting its box by {@code worldOffset}. */
    public void setEntityMovePreview(Vector3f worldOffset) {
        mMoveWorldPreview = worldOffset;
        mMoveCellPreview = null;
        mMoveXformPreview = null;
        updateSelectionHighlight();
        applyEntityPreview();
    }

    /** Previews a pending whole-entity turn by applying world transform {@code delta} to its box; null clears it. */
    public void setEntityTransformPreview(Matrix4f delta) {
        mMoveXformPreview = delta;
        mMoveWorldPreview = null;
        mMoveCellPreview = null;
        updateSelectionHighlight();
        applyEntityPreview();
    }

    /** Clears any in-progress move preview. */
    public void clearMovePreview() {
        boolean entity = mMoveWorldPreview != null || mMoveXformPreview != null;
        mMoveCellPreview = null;
        mMoveWorldPreview = null;
        mMoveXformPreview = null;
        updateSelectionHighlight();
        if (entity) {
            applyEntityPreview();
        }
    }

    /**
     * Sets each object's mesh group to its world transform, with the pending whole-entity
     * move / turn applied to the active object and everything rail-docked below it, so the
     * entity itself follows the drag rather than just its box. Cheap: no mesh rebuild.
     */
    private void applyEntityPreview() {
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        Scene scene = sm != null ? sm.getScene() : null;
        SceneObject active = sm != null ? sm.getActiveObject() : null;
        Matrix4f delta = null;
        if (mMoveWorldPreview != null) {
            delta = new Matrix4f();
            delta.setIdentity();
            delta.m03 = mMoveWorldPreview.x;
            delta.m13 = mMoveWorldPreview.y;
            delta.m23 = mMoveWorldPreview.z;
        } else if (mMoveXformPreview != null) {
            delta = mMoveXformPreview;
        }
        Set<SceneObject> moved = new HashSet<>();
        if (delta != null && active != null && scene != null) {
            List<SceneObject> todo = new ArrayList<>();
            todo.add(active);
            while (!todo.isEmpty()) {
                SceneObject o = todo.remove(todo.size() - 1);
                if (moved.add(o) && o.getId() != null) {
                    todo.addAll(scene.childrenOf(o.getId()));
                }
            }
        }
        for (Map.Entry<SceneObject, JGLGroup> e : mObjectGroups.entrySet()) {
            Matrix4f m = new Matrix4f();
            if (moved.contains(e.getKey())) {
                m.mul(delta, e.getKey().getTransform());
            } else {
                m.set(e.getKey().getTransform());
            }
            e.getValue().setTransform(m);
        }
        mLastSortCam = null;   // glass sorts by world position, which just changed
    }

    /** The camera's forward (view) direction in world space — the Move drag plane normal. */
    public Vector3f cameraForward() {
        return mUniverse.getCamera().getForward();
    }

    /**
     * Intersects the world ray through screen pixel (sx, sy) with the plane defined by
     * {@code planePt} and unit {@code normal}. Returns the world hit point, or null if
     * nothing has been rendered yet or the ray runs parallel to the plane.
     */
    public Point3f pickPlane(double sx, double sy, Point3f planePt, Vector3f normal) {
        float[] r = RaycastPicker.worldRay((float) sx, (float) sy, mPickMatrices.snapshot());
        if (r == null) {
            return null;
        }
        float dx = r[3] - r[0], dy = r[4] - r[1], dz = r[5] - r[2];
        float denom = dx * normal.x + dy * normal.y + dz * normal.z;
        if (Math.abs(denom) < 1e-6f) {
            return null;
        }
        float tt = ((planePt.x - r[0]) * normal.x + (planePt.y - r[1]) * normal.y
                + (planePt.z - r[2]) * normal.z) / denom;
        return new Point3f(r[0] + tt * dx, r[1] + tt * dy, r[2] + tt * dz);
    }

    // ------------------------------------------------------------------
    // Move gizmo (axis / plane manipulator for the Move tool)
    // ------------------------------------------------------------------

    /** The frame the gizmo was last drawn at, or null when it isn't shown. */
    private MoveGizmo mGizmoFrame;
    /** World length of each axis shaft (kept ~constant on screen), and plane-handle offset. */
    private float mGizmoLen;
    private float mGizmoPlaneOff;
    /** The handle under the cursor (hover) and the one being dragged (active); highlighted when drawn. */
    private MoveGizmo.Handle mGizmoHover;
    private MoveGizmo.Handle mGizmoActive;
    /** Fraction of the axis length used as the plane handle's inset and square size. */
    private static final float GIZMO_PLANE_INSET = 0.32f;
    private static final float GIZMO_PLANE_SIZE = 0.16f;
    /** Rotation ring radius, as a fraction of the axis length (the arrows poke out past it). */
    private static final float GIZMO_RING_RADIUS = 0.8f;
    private static final int GIZMO_RING_SEGMENTS = 64;

    private static final Color3f[] GIZMO_AXIS_COLORS = {AXIS_X, AXIS_Y, AXIS_Z};
    /** The colour a hovered / grabbed handle is drawn in. */
    private static final Color3f GIZMO_HIGHLIGHT = new Color3f(1.00f, 0.85f, 0.20f);

    /** The world ray through screen pixel (sx, sy): {nearXYZ, farXYZ}, or null. */
    public float[] worldRay(double sx, double sy) {
        return RaycastPicker.worldRay((float) sx, (float) sy, mPickMatrices.snapshot());
    }

    /** Sets the handle the cursor is hovering (null = none); rebuilds the gizmo if it changed. */
    public void setGizmoHover(MoveGizmo.Handle hover) {
        if (hover != mGizmoHover) {
            mGizmoHover = hover;
            updateGizmo();
        }
    }

    /** Sets the handle currently being dragged (null = none) so it stays highlighted. */
    public void setGizmoActive(MoveGizmo.Handle active) {
        if (active != mGizmoActive) {
            mGizmoActive = active;
            updateGizmo();
        }
    }

    /** The axis colour, or the highlight colour when {@code h} is the hovered/grabbed handle. */
    private Color3f gizmoColor(MoveGizmo.Handle h, Color3f base) {
        MoveGizmo.Handle lit = mGizmoActive != null ? mGizmoActive : mGizmoHover;
        return h == lit ? GIZMO_HIGHLIGHT : base;
    }

    /** The current gizmo frame (centre + world axes), or null when the gizmo isn't shown. */
    public MoveGizmo getGizmoFrame() {
        return mGizmoFrame;
    }

    /**
     * Rebuilds the Move gizmo: three colour-coded axis arrows and three plane handles
     * at the move target's centre, drawn on top of the scene and scaled with camera
     * distance so it holds a roughly constant on-screen size. Empty for every tool but
     * Move, or when there's nothing to move.
     */
    public void updateGizmo() {
        MoveGizmo g = ToolController.get().getActive() == EditorTool.MOVE
                ? MoveGizmo.forCurrent() : null;
        if (g == null) {
            mGizmoFrame = null;
            synchronized (mGizmo) {
                mGizmo.getChildren().clear();
            }
            return;
        }
        Point3f c = g.center();
        Point3f cam = mUniverse.getCamera().getLocation();
        float dist = (float) Math.sqrt((cam.x - c.x) * (cam.x - c.x)
                + (cam.y - c.y) * (cam.y - c.y) + (cam.z - c.z) * (cam.z - c.z));
        float len = Math.min(256f, Math.max(2f, dist * 0.14f));
        mGizmoFrame = g;
        mGizmoLen = len;
        mGizmoPlaneOff = len * GIZMO_PLANE_INSET;

        List<Point3f> verts = new ArrayList<>();
        List<Color3f> cols = new ArrayList<>();
        float head = len * 0.16f;
        MoveGizmo.Handle[] axisHandles = {MoveGizmo.Handle.X, MoveGizmo.Handle.Y, MoveGizmo.Handle.Z};
        MoveGizmo.Handle[] planeHandles = {MoveGizmo.Handle.PLANE_X, MoveGizmo.Handle.PLANE_Y, MoveGizmo.Handle.PLANE_Z};
        for (int i = 0; i < 3; i++) {
            Vector3f a = g.axis(i);
            Color3f col = gizmoColor(axisHandles[i], GIZMO_AXIS_COLORS[i]);
            Point3f tip = new Point3f(c.x + a.x * len, c.y + a.y * len, c.z + a.z * len);
            LWJGLRenderLogic.addLine(verts, cols, new Point3f(c), tip, col);
            // A little arrowhead: two short back-swept lines in the plane of the other axes.
            Vector3f b = g.axis((i + 1) % 3);
            Point3f base = new Point3f(tip.x - a.x * head, tip.y - a.y * head, tip.z - a.z * head);
            LWJGLRenderLogic.addLine(verts, cols, tip,
                    new Point3f(base.x + b.x * head * 0.5f, base.y + b.y * head * 0.5f, base.z + b.z * head * 0.5f), col);
            LWJGLRenderLogic.addLine(verts, cols, tip,
                    new Point3f(base.x - b.x * head * 0.5f, base.y - b.y * head * 0.5f, base.z - b.z * head * 0.5f), col);
        }
        // Plane handles: a small square outline in each axis plane, coloured by the
        // plane's normal axis, inset from the centre along the two in-plane axes.
        float off = mGizmoPlaneOff;
        float sz = len * GIZMO_PLANE_SIZE;
        for (int n = 0; n < 3; n++) {
            Vector3f u = g.axis((n + 1) % 3);
            Vector3f v = g.axis((n + 2) % 3);
            Color3f col = gizmoColor(planeHandles[n], GIZMO_AXIS_COLORS[n]);
            Point3f p00 = planePoint(c, u, v, off, off);
            Point3f p10 = planePoint(c, u, v, off + sz, off);
            Point3f p11 = planePoint(c, u, v, off + sz, off + sz);
            Point3f p01 = planePoint(c, u, v, off, off + sz);
            LWJGLRenderLogic.addLine(verts, cols, p00, p10, col);
            LWJGLRenderLogic.addLine(verts, cols, p10, p11, col);
            LWJGLRenderLogic.addLine(verts, cols, p11, p01, col);
            LWJGLRenderLogic.addLine(verts, cols, p01, p00, col);
        }
        // Rotation rings (whole entity only): a circle about each axis, in the plane of the other two.
        if (g.hasRings()) {
            MoveGizmo.Handle[] rings = {MoveGizmo.Handle.RING_X, MoveGizmo.Handle.RING_Y, MoveGizmo.Handle.RING_Z};
            float rr = len * GIZMO_RING_RADIUS;
            for (int n = 0; n < 3; n++) {
                Vector3f u = g.axis((n + 1) % 3);
                Vector3f v = g.axis((n + 2) % 3);
                Color3f col = gizmoColor(rings[n], GIZMO_AXIS_COLORS[n]);
                Point3f prev = null;
                for (int k = 0; k <= GIZMO_RING_SEGMENTS; k++) {
                    double a = 2 * Math.PI * k / GIZMO_RING_SEGMENTS;
                    Point3f q = planePoint(c, u, v, (float) (Math.cos(a) * rr), (float) (Math.sin(a) * rr));
                    if (prev != null) {
                        LWJGLRenderLogic.addLine(verts, cols, prev, q, col);
                    }
                    prev = q;
                }
            }
        }
        JGLObj obj = LWJGLRenderLogic.linesToObj(verts, cols);
        synchronized (mGizmo) {
            mGizmo.getChildren().clear();
            if (obj != null) {
                obj.setOnTop(true);   // never occluded, so handles stay grabbable
                mGizmo.add(obj);
            }
        }
    }

    private static Point3f planePoint(Point3f c, Vector3f u, Vector3f v, float du, float dv) {
        return new Point3f(c.x + u.x * du + v.x * dv,
                c.y + u.y * du + v.y * dv, c.z + u.z * du + v.z * dv);
    }

    /**
     * Which gizmo handle the pixel (sx, sy) is over, or null for none. Axis shafts are
     * tested as screen-space line segments; plane handles as their projected centre.
     * Planes win ties (they sit near the centre where the axes also cross).
     */
    public MoveGizmo.Handle pickMoveHandle(double sx, double sy) {
        MoveGizmo g = mGizmoFrame;
        PickMatrices.Snapshot snap = mPickMatrices.snapshot();
        if (g == null || snap == null) {
            return null;
        }
        Point3f c = g.center();
        float[] pc = RaycastPicker.project(c.x, c.y, c.z, snap);
        if (pc == null || pc[2] > 1f) {
            return null;
        }
        // Plane handles first: their projected centre within a small radius.
        float off = mGizmoPlaneOff + mGizmoLen * GIZMO_PLANE_SIZE * 0.5f;
        MoveGizmo.Handle bestPlane = null;
        double bestPlaneD = 14.0;   // px
        MoveGizmo.Handle[] planes = {MoveGizmo.Handle.PLANE_X, MoveGizmo.Handle.PLANE_Y, MoveGizmo.Handle.PLANE_Z};
        for (int n = 0; n < 3; n++) {
            Vector3f u = g.axis((n + 1) % 3);
            Vector3f v = g.axis((n + 2) % 3);
            Point3f h = planePoint(c, u, v, off, off);
            float[] ph = RaycastPicker.project(h.x, h.y, h.z, snap);
            if (ph == null || ph[2] > 1f) {
                continue;
            }
            double d = Math.hypot(ph[0] - sx, ph[1] - sy);
            if (d < bestPlaneD) {
                bestPlaneD = d;
                bestPlane = planes[n];
            }
        }
        if (bestPlane != null) {
            return bestPlane;
        }
        // Axis shafts: nearest projected segment within the pick threshold.
        MoveGizmo.Handle[] axes = {MoveGizmo.Handle.X, MoveGizmo.Handle.Y, MoveGizmo.Handle.Z};
        MoveGizmo.Handle best = null;
        double bestD = 9.0;   // px
        for (int i = 0; i < 3; i++) {
            Vector3f a = g.axis(i);
            Point3f tip = new Point3f(c.x + a.x * mGizmoLen, c.y + a.y * mGizmoLen, c.z + a.z * mGizmoLen);
            float[] pt = RaycastPicker.project(tip.x, tip.y, tip.z, snap);
            if (pt == null || pt[2] > 1f) {
                continue;
            }
            double d = segmentDist(sx, sy, pc[0], pc[1], pt[0], pt[1]);
            if (d < bestD) {
                bestD = d;
                best = axes[i];
            }
        }
        if (best != null || !g.hasRings()) {
            return best;
        }
        // Rotation rings: nearest projected ring segment within the pick threshold.
        MoveGizmo.Handle[] rings = {MoveGizmo.Handle.RING_X, MoveGizmo.Handle.RING_Y, MoveGizmo.Handle.RING_Z};
        double bestRing = 8.0;   // px
        float rr = mGizmoLen * GIZMO_RING_RADIUS;
        for (int n = 0; n < 3; n++) {
            Vector3f u = g.axis((n + 1) % 3);
            Vector3f v = g.axis((n + 2) % 3);
            float[] prev = null;
            for (int k = 0; k <= GIZMO_RING_SEGMENTS; k++) {
                double a = 2 * Math.PI * k / GIZMO_RING_SEGMENTS;
                Point3f q = planePoint(c, u, v, (float) (Math.cos(a) * rr), (float) (Math.sin(a) * rr));
                float[] pq = RaycastPicker.project(q.x, q.y, q.z, snap);
                if (pq == null || pq[2] > 1f) {
                    prev = null;
                    continue;
                }
                if (prev != null) {
                    double d = segmentDist(sx, sy, prev[0], prev[1], pq[0], pq[1]);
                    if (d < bestRing) {
                        bestRing = d;
                        best = rings[n];
                    }
                }
                prev = pq;
            }
        }
        return best;
    }

    /** Distance from point (px,py) to the segment (ax,ay)-(bx,by), in pixels. */
    private static double segmentDist(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax, vy = by - ay;
        double wx = px - ax, wy = py - ay;
        double len2 = vx * vx + vy * vy;
        double t = len2 <= 1e-9 ? 0 : (wx * vx + wy * vy) / len2;
        t = Math.max(0, Math.min(1, t));
        double cx = ax + t * vx, cy = ay + t * vy;
        return Math.hypot(px - cx, py - cy);
    }

    private static final short[] SELECT_FACE_COLORS = {
        BlockGroups.SPECIAL_SELECT_XP, BlockGroups.SPECIAL_SELECT_XM,
        BlockGroups.SPECIAL_SELECT_YP, BlockGroups.SPECIAL_SELECT_YM,
        BlockGroups.SPECIAL_SELECT_ZP, BlockGroups.SPECIAL_SELECT_ZM,
    };

    private static final short[] RAIL_FREE = {BlockGroups.SPECIAL_SELECT_YP};
    private static final short[] RAIL_TARGET = {BlockGroups.SPECIAL_SELECT_ZP};

    @Override
    public void showDocking(List<SceneModel.RailSpot> spots, SceneModel.RailSpot target,
            SceneObject child, Matrix4f childPose) {
        Map<SceneObject, List<Point3i>> byParent = new LinkedHashMap<>();
        if (spots != null) {
            for (SceneModel.RailSpot sp : spots) {
                byParent.computeIfAbsent(sp.parent(), k -> new ArrayList<>()).add(sp.rail().pos());
            }
        }
        List<JGLGroup> groups = new ArrayList<>();
        for (Map.Entry<SceneObject, List<Point3i>> e : byParent.entrySet()) {
            MeshInfo info = hintMesh();
            for (Point3i p : e.getValue()) {
                boolean isTarget = target != null && target.parent() == e.getKey() && target.rail().pos().equals(p);
                LWJGLRenderLogic.addSelectionCells(info, List.of(p), isTarget ? RAIL_TARGET : RAIL_FREE,
                        isTarget ? 0.12f : 0.06f);
            }
            groups.add(hintGroup(info, e.getKey().getTransform()));
        }
        if (child != null && childPose != null && child.getGrid().size() > 0) {
            Point3i lo = new Point3i();
            Point3i hi = new Point3i();
            child.getGrid().getBounds(lo, hi);
            MeshInfo info = hintMesh();
            LWJGLRenderLogic.addSelectionBox(info, lo, hi, RAIL_TARGET, 0.03f);
            groups.add(hintGroup(info, childPose));
        }
        synchronized (mRails) {
            mRails.getChildren().clear();
            mRails.getChildren().addAll(groups);
        }
    }

    private static MeshInfo hintMesh() {
        MeshInfo info = new MeshInfo();
        info.verts = new ArrayList<>();
        info.indexes = new ArrayList<>();
        info.colors = new ArrayList<>();
        return info;
    }

    private static JGLGroup hintGroup(MeshInfo info, Matrix4f transform) {
        JGLGroup g = new JGLGroup();
        Matrix4f m = new Matrix4f();
        m.set(transform);
        g.setTransform(m);
        if (!info.verts.isEmpty()) {
            JGLObj obj = LWJGLRenderLogic.infoToObj(info);
            obj.setWireframe(true);
            obj.setOnTop(true); // rails are often recessed in the hull: show them through it
            g.add(obj);
        }
        return g;
    }

    /** Rebuilds the wireframe outline tracing the exact selected cells. */
    public void updateSelectionHighlight() {
        SelectionModel selection = StarMadeLogic.getInstance().getSelection();
        List<Point3i> selected = selection.getSelected();
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        SceneObject active = sm != null ? sm.getActiveObject() : null;
        MeshInfo info = new MeshInfo();
        info.verts = new ArrayList<>();
        info.indexes = new ArrayList<>();
        info.colors = new ArrayList<>(); // plain-coloured, not textured
        if (selection.getMode() == SelectionModel.Mode.ENTITY && active != null
                && active.getGrid().size() > 0) {
            // Whole entity selected: a single frame around the entity's extent reads
            // cleaner than tracing every block, so draw one box from the grid bounds.
            Point3i lo = new Point3i();
            Point3i hi = new Point3i();
            active.getGrid().getBounds(lo, hi);
            LWJGLRenderLogic.addSelectionBox(info, lo, hi, SELECT_FACE_COLORS, 0.03f);
        } else if (!selected.isEmpty()) {
            // Outline the true shape of the selection: every cell's outward-facing
            // faces (culling shared interior faces), inflated a touch so the edges
            // don't z-fight the enclosed blocks. Irregular selections (flood-fill,
            // scattered multi-pick) now trace exactly, not a min/max bounding box.
            Collection<Point3i> cells = selected;
            if (mMoveCellPreview != null) {
                // Move tool drag: draw the outline at the destination the blocks would
                // land on, so the frame previews the move before it commits on release.
                List<Point3i> shifted = new ArrayList<>(selected.size());
                for (Point3i p : selected) {
                    shifted.add(new Point3i(p.x + mMoveCellPreview.x,
                            p.y + mMoveCellPreview.y, p.z + mMoveCellPreview.z));
                }
                cells = shifted;
            }
            LWJGLRenderLogic.addSelectionCells(info, cells, SELECT_FACE_COLORS, 0.03f);
        }
        JGLObj obj = null;
        if (!info.verts.isEmpty()) {
            obj = LWJGLRenderLogic.infoToObj(info);
            // Wireframe so it reads as an empty frame and never hides the blocks
            // (the axis-coloured edges also hint at orientation).
            obj.setWireframe(true);
            // Selected blocks are often buried inside the hull: draw the outline
            // through anything in front of it so the selection is always visible.
            obj.setOnTop(true);
        }
        // The build preview stays depth-tested (kept apart from the on-top outline) so
        // the ghost blocks still read as sitting in the hull.
        JGLObj previewObj = null;
        if (mBuildPreview != null) {
            MeshInfo preview = new MeshInfo();
            preview.verts = new ArrayList<>();
            preview.indexes = new ArrayList<>();
            preview.colors = new ArrayList<>();
            if (mBuildPreview.size() <= MAX_SHAPED_PREVIEW) {
                LWJGLRenderLogic.addPreviewBlocks(preview, mBuildPreview);
            } else {
                Set<Point3i> cells = new HashSet<>();
                mBuildPreview.iteratorNonNull().forEachRemaining(cells::add);
                LWJGLRenderLogic.addSelectionCells(preview, cells, RAIL_FREE, 0.02f);
            }
            if (!preview.verts.isEmpty()) {
                previewObj = LWJGLRenderLogic.infoToObj(preview);
                previewObj.setWireframe(true);
            }
        }
        // Selected cells are in the ACTIVE object's local grid space, so the highlight
        // group carries that object's world transform — otherwise it would draw at the
        // origin while a translated/rotated entity sits elsewhere.
        Matrix4f t = new Matrix4f();
        if (active != null) {
            t.set(active.getTransform());
        } else {
            t.setIdentity();
        }
        if (mMoveWorldPreview != null) {
            // Whole-entity move drag: shift the box in world space to preview where the
            // entity will sit, while its blocks stay put until the move commits.
            t.m03 += mMoveWorldPreview.x;
            t.m13 += mMoveWorldPreview.y;
            t.m23 += mMoveWorldPreview.z;
        }
        if (mMoveXformPreview != null) {
            // Gizmo-ring drag: turn the box to preview the entity's new orientation.
            Matrix4f turned = new Matrix4f();
            turned.mul(mMoveXformPreview, t);
            t = turned;
        }
        synchronized (mSelection) {
            mSelection.setTransform(t);
            mSelection.getChildren().clear();
            if (obj != null) {
                mSelection.add(obj);
            }
            if (previewObj != null) {
                mSelection.add(previewObj);
            }
        }
    }

    /**
     * Rebuilds the axis guide as three thin coloured lines (X red, Y green, Z blue)
     * crossing the current anchor point. Cheap 2D-line geometry, not boxes.
     */
    public void updateAxis() {
        Point3f o = guideOrigin();
        float r = guideReach();
        List<Point3f> verts = new ArrayList<>();
        List<Color3f> cols = new ArrayList<>();
        LWJGLRenderLogic.addLine(verts, cols,
                new Point3f(o.x - r, o.y, o.z), new Point3f(o.x + r, o.y, o.z), AXIS_X);
        LWJGLRenderLogic.addLine(verts, cols,
                new Point3f(o.x, o.y - r, o.z), new Point3f(o.x, o.y + r, o.z), AXIS_Y);
        LWJGLRenderLogic.addLine(verts, cols,
                new Point3f(o.x, o.y, o.z - r), new Point3f(o.x, o.y, o.z + r), AXIS_Z);
        JGLObj obj = LWJGLRenderLogic.linesToObj(verts, cols);
        synchronized (mAxis) {
            mAxis.getChildren().clear();
            if (obj != null) {
                mAxis.add(obj);
            }
        }
    }

    /**
     * Rebuilds the floor grid, Blender style: a horizontal plane just under the
     * active entity (the one being edited), centred on it and aligned to its block
     * edges. Minor lines every block, brighter major lines every
     * {@link #GRID_MAJOR} blocks, red/blue X/Z lines through the entity's core,
     * and everything fades out towards the rim. Falls back to the whole scene
     * when nothing is active. Empty (nothing drawn) when the grid is toggled off.
     */
    public void updateGrid() {
        JGLObj obj = mShowGrid ? buildFloorGrid() : null;
        synchronized (mGrid) {
            mGrid.getChildren().clear();
            if (obj != null) {
                mGrid.add(obj);
            }
        }
    }

    /** Major grid lines fall every this many blocks. */
    private static final int GRID_MAJOR = 16;
    /** Lines per direction are capped near this; spacing coarsens for huge entities. */
    private static final int GRID_MAX_LINES = 96;
    /** Each line is cut into this many pieces across the grid so its alpha can fade radially. */
    private static final int GRID_SEGMENTS = 48;
    private static final Color4f GRID_MINOR = new Color4f(0.55f, 0.55f, 0.60f, 0.28f);
    private static final Color4f GRID_MAJOR_COLOR = new Color4f(0.65f, 0.65f, 0.70f, 0.55f);
    private static final Color4f GRID_AXIS_X = new Color4f(0.90f, 0.25f, 0.25f, 0.85f);
    private static final Color4f GRID_AXIS_Z = new Color4f(0.35f, 0.45f, 1.00f, 0.85f);

    private JGLObj buildFloorGrid() {
        Point3f lo = new Point3f();
        Point3f hi = new Point3f();
        float ox = 0f, oz = 0f; // where the axis lines cross: the entity's origin (its core)
        boolean[] any = {false};
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        SceneObject active = sm != null ? sm.getActiveObject() : null;
        if (active != null && active.getGrid() != null && active.getGrid().size() > 0) {
            accumulateBounds(active.getGrid(), active.getTransform(), lo, hi, any);
            Matrix4f t = active.getTransform();
            ox = t.m03;
            oz = t.m23;
        }
        if (!any[0]) {
            any[0] = sceneWorldBounds(lo, hi);
        }
        if (!any[0]) {
            lo.set(0, 0, 0);
            hi.set(0, 0, 0);
        }
        // Bounds are block centres; the entity's underside is half a block lower.
        // Sit a hair below that so the grid never z-fights the bottom faces.
        float y = lo.y - 0.5f - 0.02f;
        float cx = (lo.x + hi.x) / 2f, cz = (lo.z + hi.z) / 2f;
        float extent = Math.max(hi.x - lo.x, hi.z - lo.z) + 1f;
        float r = Math.min(768f, Math.max(32f, extent * 1.25f + 16f));
        int step = Math.max(1, (int) Math.ceil(2f * r / GRID_MAX_LINES));
        int major = GRID_MAJOR * Math.max(1, (int) Math.ceil(step / (float) GRID_MAJOR));
        // Lines run along block edges: the entity's origin cell centre + k + 0.5.
        float ex = ox + 0.5f, ez = oz + 0.5f;
        int kx0 = (int) Math.ceil((cx - r - ex) / step), kx1 = (int) Math.floor((cx + r - ex) / step);
        int kz0 = (int) Math.ceil((cz - r - ez) / step), kz1 = (int) Math.floor((cz + r - ez) / step);

        List<Point3f> verts = new ArrayList<>();
        List<Color4f> cols = new ArrayList<>();
        for (int k = kx0; k <= kx1; k++) {
            float x = ex + k * step;
            float half = (float) Math.sqrt(Math.max(0f, r * r - (x - cx) * (x - cx)));
            Color4f c = Math.floorMod(k * step, major) == 0 ? GRID_MAJOR_COLOR : GRID_MINOR;
            addFadedLine(verts, cols, x, y, cz - half, x, cz + half, c, cx, cz, r);
        }
        for (int k = kz0; k <= kz1; k++) {
            float z = ez + k * step;
            float half = (float) Math.sqrt(Math.max(0f, r * r - (z - cz) * (z - cz)));
            Color4f c = Math.floorMod(k * step, major) == 0 ? GRID_MAJOR_COLOR : GRID_MINOR;
            addFadedLine(verts, cols, cx - half, y, z, cx + half, z, c, cx, cz, r);
        }
        // Axis lines through the core, when it lies within the grid's disc.
        if (Math.abs(oz - cz) < r) {
            float half = (float) Math.sqrt(r * r - (oz - cz) * (oz - cz));
            addFadedLine(verts, cols, cx - half, y, oz, cx + half, oz, GRID_AXIS_X, cx, cz, r);
        }
        if (Math.abs(ox - cx) < r) {
            float half = (float) Math.sqrt(r * r - (ox - cx) * (ox - cx));
            addFadedLine(verts, cols, ox, y, cz - half, ox, cz + half, GRID_AXIS_Z, cx, cz, r);
        }
        if (verts.isEmpty()) {
            return null;
        }
        JGLObj obj = new JGLObj();
        obj.setMode(JGLObj.LINES);
        obj.setVertices(verts);
        int[] idx = new int[verts.size()];
        for (int i = 0; i < idx.length; i++) {
            idx[i] = i;
        }
        obj.setIndices(idx);
        obj.setColors(cols); // per-vertex alpha < 1, so the device blends it
        return obj;
    }

    /**
     * Adds a line cut into short pieces, each end's alpha scaled by how far it
     * sits from the grid centre: full inside 45% of the radius, easing to 0 at the rim.
     */
    private static void addFadedLine(List<Point3f> verts, List<Color4f> cols,
            float x0, float y, float z0, float x1, float z1, Color4f c,
            float cx, float cz, float r) {
        float len = (float) Math.hypot(x1 - x0, z1 - z0);
        if (len < 1e-3f) {
            return;
        }
        int n = Math.max(1, (int) Math.ceil(len / (2f * r) * GRID_SEGMENTS));
        for (int i = 0; i < n; i++) {
            float t0 = i / (float) n, t1 = (i + 1) / (float) n;
            float ax = x0 + (x1 - x0) * t0, az = z0 + (z1 - z0) * t0;
            float bx = x0 + (x1 - x0) * t1, bz = z0 + (z1 - z0) * t1;
            float fa = gridFade(ax, az, cx, cz, r), fb = gridFade(bx, bz, cx, cz, r);
            if (fa <= 0f && fb <= 0f) {
                continue;
            }
            verts.add(new Point3f(ax, y, az));
            verts.add(new Point3f(bx, y, bz));
            cols.add(new Color4f(c.x, c.y, c.z, c.w * fa));
            cols.add(new Color4f(c.x, c.y, c.z, c.w * fb));
        }
    }

    private static float gridFade(float x, float z, float cx, float cz, float r) {
        float d = (float) Math.hypot(x - cx, z - cz) / r;
        float t = Math.min(1f, Math.max(0f, (1f - d) / 0.55f));
        return t * t * (3f - 2f * t); // smoothstep
    }

    /** The point the axis/grid guide is centred on, per the current anchor. */
    private Point3f guideOrigin() {
        if (mAxisAnchor == AxisAnchor.SELECTION) {
            List<Point3i> sel = StarMadeLogic.getInstance().getSelection().getSelected();
            if (!sel.isEmpty()) {
                return centerOf(sel);
            }
        }
        Point3f lo = new Point3f();
        Point3f hi = new Point3f();
        if (sceneWorldBounds(lo, hi)) {
            return new Point3f((lo.x + hi.x) / 2f, (lo.y + hi.y) / 2f, (lo.z + hi.z) / 2f);
        }
        return new Point3f(0, 0, 0);
    }

    /** Half-length of the axis lines / grid, scaled to the whole scene with sane clamps. */
    private float guideReach() {
        Point3f lo = new Point3f();
        Point3f hi = new Point3f();
        if (sceneWorldBounds(lo, hi)) {
            float extent = Math.max(hi.x - lo.x, Math.max(hi.y - lo.y, hi.z - lo.z));
            return Math.min(512f, Math.max(16f, extent / 2f + 8f));
        }
        return 16f;
    }

    private static Point3f centerOf(List<Point3i> cells) {
        int minx = Integer.MAX_VALUE, miny = Integer.MAX_VALUE, minz = Integer.MAX_VALUE;
        int maxx = Integer.MIN_VALUE, maxy = Integer.MIN_VALUE, maxz = Integer.MIN_VALUE;
        for (Point3i p : cells) {
            minx = Math.min(minx, p.x); miny = Math.min(miny, p.y); minz = Math.min(minz, p.z);
            maxx = Math.max(maxx, p.x); maxy = Math.max(maxy, p.y); maxz = Math.max(maxz, p.z);
        }
        return new Point3f((minx + maxx) / 2f, (miny + maxy) / 2f, (minz + maxz) / 2f);
    }

    /** Selection change: refresh the highlight, and the guide too if it follows the selection. */
    private void onSelectionChanged() {
        updateSelectionHighlight();
        updateGizmo();   // the move gizmo centres on the selection, so follow it
        if (mAxisAnchor == AxisAnchor.SELECTION) {
            updateAxis();
            updateGrid();
        }
    }

    @Override
    public RenderPoly getTileAt(double x, double y) {
        Point3i p = getPointAt(x, y);
        if (p == null) {
            return null;
        }
        Block b = StarMadeLogic.getModel().get(p);
        if (b == null) {
            return null;
        }
        RenderPoly tile = new RenderPoly();
        tile.setBlock(b);
        tile.setPosition(p);
        return tile;
    }

    @Override
    public Block getBlockAt(double x, double y) {
        Point3i p = getPointAt(x, y);
        if (p == null) {
            return null;
        }
        return StarMadeLogic.getModel().get(p);
    }

    public Point3i getPointAt(double x, double y) {
        // (x, y) are LWJGL window coords (origin bottom-left). Ray-cast the ACTIVE
        // object only, in its own local space — this drives drag continuation and the
        // cursor readout, which must stay on the object a stroke started on. Use
        // {@link #pickScene} to resolve a click against every entity.
        PickResult pr = RaycastPicker.pickScene((float) x, (float) y,
                mPickMatrices.snapshot(), sceneTargets(true));
        return pr == null ? null : pr.cell;
    }

    /** Where world point (x, y, z) lands on screen, in the same window coords as mouse picks; null if off. */
    public float[] toScreen(float x, float y, float z) {
        return RaycastPicker.project(x, y, z, mPickMatrices.snapshot());
    }

    /** Resolves a click against every visible entity: which object + local cell it hit. */
    public PickResult pickScene(double x, double y) {
        return RaycastPicker.pickScene((float) x, (float) y,
                mPickMatrices.snapshot(), sceneTargets(false));
    }

    /**
     * Makes the picked object the edit target (active document) if it isn't already.
     * Until the unified scene-level undo lands, switching entities clears the undo
     * history so a Ctrl+Z can't restore one object's snapshot onto another.
     */
    public void focusPickedObject(PickResult pr) {
        if (pr == null || pr.object == null) {
            return;
        }
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        if (sm == null || sm.isActive(pr.object)) {
            return;
        }
        mSuppressReframe = true;
        try {
            sm.setActive(pr.object);
        } finally {
            mSuppressReframe = false;
        }
        if (mUndoer != null) {
            mUndoer.clear();
        }
    }

    // ------------------------------------------------------------------
    // Marquee (drag-box) selection
    // ------------------------------------------------------------------

    /** The selection captured when an additive drag-box began; empty otherwise. */
    private List<Point3i> mMarqueeBase = Collections.emptyList();

    /**
     * Begins a drag-box selection. An additive drag (Shift/Ctrl) unions with the
     * selection that existed when the drag started; a plain drag replaces it.
     */
    public void beginMarquee(boolean additive) {
        mMarqueeBase = additive
                ? StarMadeLogic.getInstance().getSelection().getSelected()
                : Collections.emptyList();
    }

    /**
     * Selects every block whose centre projects inside the screen rectangle spanned
     * by (x0,y0)-(x1,y1) — window coords (origin bottom-left, matching the
     * canvas's mouse events). Selects through occluders, so the marquee grabs the
     * whole framed region, not just the visible skin.
     */
    public void updateMarquee(int x0, int y0, int x1, int y1) {
        PickMatrices.Snapshot snap = mPickMatrices.snapshot();
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (snap == null || grid == null) {
            return;
        }
        int minX = Math.min(x0, x1), maxX = Math.max(x0, x1);
        int minY = Math.min(y0, y1), maxY = Math.max(y0, y1);
        LinkedHashSet<Point3i> inside = new LinkedHashSet<>(mMarqueeBase);
        for (Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            float[] win = snap.project(p.x, p.y, p.z);
            if (win == null) {
                continue;
            }
            float wz = win[2];
            if (wz < 0f || wz > 1f) {
                continue; // behind the eye or past the far plane
            }
            float wx = win[0], wy = win[1];
            int[] vp = snap.viewport; // the pane: in the quad view, blocks clipped out of it don't count
            boolean inPane = wx >= vp[0] && wx <= vp[0] + vp[2] && wy >= vp[1] && wy <= vp[1] + vp[3];
            if (inPane && wx >= minX && wx <= maxX && wy >= minY && wy <= maxY) {
                inside.add(new Point3i(p));
            }
        }
        StarMadeLogic.getInstance().getSelection().select(inside);
    }

    /** Ends a drag-box selection, releasing the captured base selection. */
    public void endMarquee() {
        mMarqueeBase = Collections.emptyList();
    }

    /**
     * Gives the GL canvas keyboard focus so the LWJGL keyboard (fly-camera keys)
     * starts reporting events. Called on a viewport click — clicking to interact
     * is the natural point to claim focus.
     */
    public void requestViewportFocus() {
        mCanvas.requestFocusInWindow();
    }

    @Override
    public Point3i getPlacementAt(double x, double y) {
        // Placement cell for Build, in the ACTIVE object's local space (see getPointAt).
        PickResult pr = RaycastPicker.pickScene((float) x, (float) y,
                mPickMatrices.snapshot(), sceneTargets(true));
        return pr == null ? null : pr.place;
    }

    @Override
    public boolean isPlainGraphics() {
        return mShading != Shading.TEXTURED;
    }

    @Override
    public void setPlainGraphics(boolean plainGraphics) {
        setShading(plainGraphics ? Shading.UNTEXTURED : Shading.TEXTURED);
    }

    @Override
    public Shading getShading() {
        return mShading;
    }

    @Override
    public void setShading(Shading shading) {
        if (shading == null || shading == mShading) {
            return;
        }
        mShading = shading;
        updateTiles();
    }

    @Override
    public boolean isAxis() {
        return !mAxis.isCull();
    }

    @Override
    public void setAxis(boolean axis) {
        mAxis.setCull(!axis);
        updateAxis();
    }

    @Override
    public AxisAnchor getAxisAnchor() {
        return mAxisAnchor;
    }

    @Override
    public void setAxisAnchor(AxisAnchor anchor) {
        if (anchor != null && anchor != mAxisAnchor) {
            mAxisAnchor = anchor;
            updateAxis();
            updateGrid();
        }
    }

    @Override
    public boolean isDrafts() {
        return mShowDrafts;
    }

    @Override
    public void setDrafts(boolean drafts) {
        mShowDrafts = drafts;
        updateTiles();
    }

    @Override
    public boolean isGrid() {
        return mShowGrid;
    }

    @Override
    public void setGrid(boolean grid) {
        mShowGrid = grid;
        updateGrid();
    }

    @Override
    public boolean isStatsVisible() {
        return mCanvas.isStatsVisible();
    }

    @Override
    public void setStatsVisible(boolean visible) {
        mCanvas.setStatsVisible(visible);
    }

    @Override
    public UndoBuffer getUndoer() {
        return mUndoer;
    }

    @Override
    public void setUndoer(UndoBuffer undoer) {
        mUndoer = undoer;
    }

    @Override
    public void runKeepingView(Runnable change) {
        mKeepView = true;
        try {
            change.run();
        } finally {
            mKeepView = false;
        }
    }

    @Override
    public void undo() {
        if (RunnableLogic.isBusy()) {
            Toolkit.getDefaultToolkit().beep(); // an operation is still working on the model
            return;
        }
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        if (sm != null && sm.undoDockIfLatest(mUndoer)) {
            updateTiles(); // a dock edit was the latest: it spans objects, so it has its own history
            return;
        }
        restore(mUndoer.undo(StarMadeLogic.getModel()));
    }

    @Override
    public void redo() {
        if (RunnableLogic.isBusy()) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        if (sm != null && sm.redoDockIfNext(mUndoer)) {
            updateTiles();
            return;
        }
        restore(mUndoer.redo(StarMadeLogic.getModel()));
    }

    /**
     * Installs a grid restored by undo/redo. Replaces the live grid's contents
     * <em>in place</em> and rebuilds the mesh directly, rather than going through
     * {@link StarMadeLogic#setModel} — that fires the "model" change that re-frames
     * the camera (right for loading a file, wrong for an undo, which must leave the
     * view exactly where it is).
     */
    private void restore(SparseMatrix<Block> grid) {
        if (grid == null) {
            return;
        }
        SparseMatrix<Block> current = StarMadeLogic.getModel();
        if (current != null) {
            current.set(grid);
            updateTiles();
        } else {
            StarMadeLogic.setModel(grid);
        }
    }

    @Override
    public void setCloseRequested(boolean pleaseClose) {
        if (pleaseClose) {
            mOverlayTimer.stop();
        }
        mCanvas.setCloseRequested(pleaseClose);
    }

    public void moveCamera(Point3i delta) {
        mUniverse.getCamera().moveRight(delta.x);
        mUniverse.getCamera().moveUp(delta.y);
        mUniverse.getCamera().moveForward(delta.z);
    }

    public void rotateCamera(Point3i delta) {
        mUniverse.getCamera().yaw(delta.x * LWJGLMouseAdapter.PIXEL_TO_RADIANS);
        mUniverse.getCamera().pitch(delta.y * LWJGLMouseAdapter.PIXEL_TO_RADIANS);
        mUniverse.getCamera().roll(delta.z * LWJGLMouseAdapter.PIXEL_TO_RADIANS);
    }

    @Override
    public boolean isDontDraw() {
        return mDontDraw;
    }

    @Override
    public void setDontDraw(boolean dontDraw) {
        mDontDraw = dontDraw;
        updateTiles();
    }

    /** The 3D surface host (backend selection, fallback and fatal-error hooks). */
    public JGLCanvas getCanvas() {
        return mCanvas;
    }

    @Override
    public boolean canRenderAnySize() {
        return true;
    }

    /** Renders offscreen at any size through the active backend (see {@link JGLCanvas#capture}). */
    @Override
    public CompletableFuture<BufferedImage> renderImage(
            int width, int height, boolean hideOverlays) {
        List<JGLGroup> hidden = new ArrayList<>();
        if (hideOverlays) {
            hidden.addAll(List.of(mSelection, mRails, mAxis, mGrid, mGizmo));
            hidden.addAll(mDrafts);
        }
        JGLGroup[] overlays = hidden.toArray(new JGLGroup[0]);
        boolean[] wasCulled = new boolean[overlays.length];
        // Both run on the render thread, around the offscreen frame only.
        return mCanvas.capture(width, height, () -> {
            for (int i = 0; i < overlays.length; i++) {
                wasCulled[i] = overlays[i].isCull();
                overlays[i].setCull(true);
            }
        }, () -> {
            for (int i = 0; i < overlays.length; i++) {
                overlays[i].setCull(wasCulled[i]);
            }
        });
    }

    @Override
    public synchronized void addMouseListener(MouseListener l) {
        mCanvas.addMouseListener(l);
    }

    @Override
    public synchronized void removeMouseListener(MouseListener l) {
        mCanvas.removeMouseListener(l);
    }
}
