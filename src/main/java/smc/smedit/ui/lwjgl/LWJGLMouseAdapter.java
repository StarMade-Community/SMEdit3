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

import java.awt.Component;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

import javax.swing.JMenu;
import javax.swing.JPopupMenu;

import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.BlockInfoPanel;
import smc.smedit.ui.CursorStatus;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.ui.tool.DockPick;
import smc.smedit.ui.tool.EditorTool;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.logic.TransformEye;

public class LWJGLMouseAdapter extends MouseAdapter {

    public static final float PIXEL_TO_RADIANS = (1f / 3.14159f / 16f);
    /** Radians per pixel when orbiting (left-drag). */
    private static final float ORBIT_SPEED = 0.01f;
    /** World units per pixel when panning (right/middle-drag). */
    private static final float PAN_SPEED = 0.05f;
    /** Radians per pixel for first-person mouse-look. */
    private static final float LOOK_SPEED = 0.005f;
    /** Pitch clamp for first-person look (~87°), so the view can't flip past vertical. */
    private static final float PITCH_LIMIT = 1.52f;
    /** World units dollied per wheel notch in first-person mode. */
    private static final float FP_DOLLY_STEP = 2f;

    private static final int MOUSE_MODE_NULL = 0;
    private static final int MOUSE_MODE_PIVOT = 1; // orbit around the ship centre
    private static final int MOUSE_MODE_PAN = 3;
    private static final int MOUSE_MODE_TOOL = 4;  // left-drag drives the active tool
    private static final int MOUSE_MODE_MARQUEE = 5; // left-drag box-selects blocks
    private static final int MOUSE_MODE_MOVE = 6;  // left-drag slides the selection / entity

    /** Pixels the cursor must travel before a Select left-drag becomes a marquee. */
    private static final int MARQUEE_THRESHOLD = 3;

    private final LWJGLRenderPanel mPanel;

    private Point mMouseDownAt;
    private Point3f mMousePivotAround;
    private int mMouseMode;
    private boolean mMarqueeMoved;
    /** Where a right-press landed, and whether it has since dragged (an orbit) rather than clicked. */
    private Point mRightDownAt;
    private boolean mRightDragged;
    /** The current press landed on a quick-action button: swallow it until release. */
    private boolean mOverlayPress;

    public LWJGLMouseAdapter(LWJGLRenderPanel panel) {
        mPanel = panel;
    }

    @Override
    public void mousePressed(MouseEvent ev) {
        if (mMouseDownAt == null && !mOverlayPress && mPanel.overlayPress(ev.getX(), ev.getY())) {
            mOverlayPress = true;
            return;
        }
        if (mOverlayPress) {
            return;
        }
        doMouseDown(ev.getPoint(), ev.getModifiers(), ev.getButton(), ev.getClickCount());
    }

    @Override
    public void mouseReleased(MouseEvent ev) {
        if (mOverlayPress) {
            mOverlayPress = false;
            return;
        }
        doMouseUp(ev.getPoint(), ev.getModifiers());
    }

    @Override
    public void mouseDragged(MouseEvent ev) {
        if (mMouseDownAt != null) {
            doMouseMove(ev.getPoint(), ev.getModifiers());
        }
    }

    @Override
    public void mouseMoved(MouseEvent ev) {
        if (mPanel.overlayHover(ev.getX(), ev.getY(), true)) {
            // Over a quick-action button: no cell readout or gizmo highlight under it.
            CursorStatus.get().report(null);
            mPanel.setGizmoHover(null);
            return;
        }
        // Quad view: the pane under the cursor takes the camera, tools and picking.
        mPanel.activatePaneAt(ev.getX(), ev.getY());
        // Live status-bar readout: report the grid cell under the cursor (same pick
        // the tools use). Only fires with no button down, so it never fights a stroke.
        CursorStatus.get().report(mPanel.getPointAt(ev.getX(), ev.getY()));
        if (DockPick.get().isPicking()) {
            DockPick.get().hover(mPanel, ev.getX(), ev.getY());
        }
        // Highlight the Move gizmo handle under the cursor (nothing for other tools).
        mPanel.setGizmoHover(ToolController.get().getActive() == EditorTool.MOVE
                ? mPanel.pickMoveHandle(ev.getX(), ev.getY()) : null);
    }

    @Override
    public void mouseExited(MouseEvent ev) {
        mPanel.overlayHover(ev.getX(), ev.getY(), false);
        CursorStatus.get().report(null);
        mPanel.setGizmoHover(null);
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent e) {
        if (mMouseDownAt == null) {
            mPanel.activatePaneAt(e.getX(), e.getY());
        }
        doMouseWheel(e.getWheelRotation());
    }

    private void doMouseDown(Point p, int modifiers, int button, int clickCount) {
        // Clicking the viewport claims keyboard focus so the fly-camera keys work.
        mPanel.requestViewportFocus();
        if (mMouseDownAt == null) {
            mPanel.activatePaneAt(p.x, p.y);
        }
        mMouseDownAt = p;
        if (button == MouseEvent.BUTTON3) {
            // Right-drag orbits around the ship centre; a right-click without a drag opens the
            // block menu on release.
            mMouseMode = MOUSE_MODE_PIVOT;
            mRightDownAt = p;
            mRightDragged = false;
        } else if (button == MouseEvent.BUTTON2) {
            // Middle-drag pans the view.
            mMouseMode = MOUSE_MODE_PAN;
        } else if (DockPick.get().isPicking()) {
            // Dock to rail…: this click picks the rail (it never re-targets or edits).
            mMouseMode = MOUSE_MODE_NULL;
            DockPick.get().click(mPanel, p.x, p.y);
        } else if (RunnableLogic.isBusy()) {
            // An operation is running in the background: the view can still be moved, but
            // tool edits would race it (and be overwritten by its result).
            mMouseMode = MOUSE_MODE_NULL;
            Toolkit.getDefaultToolkit().beep();
        } else {
            // Left button. Resolve which ENTITY is under the cursor across the whole
            // scene and make it the edit target, so tools act on whatever you click —
            // not just one privileged entity. The pick's cell/place are already local
            // to that object (now the active grid).
            PickResult pr = mPanel.pickScene(p.x, p.y);
            // Grabbing the Move gizmo's handle acts on the CURRENT active object, so
            // don't let a handle floating over another entity re-target the edit.
            boolean grabbingGizmo = ToolController.get().getActive() == EditorTool.MOVE
                    && (modifiers & InputEvent.ALT_MASK) == 0
                    && mPanel.pickMoveHandle(p.x, p.y) != null;
            if (!grabbingGizmo) {
                mPanel.focusPickedObject(pr);
            }
            Point3i hit = pr == null ? null : pr.cell;
            if (isMarqueeStart(modifiers, clickCount)) {
                // Select tool, Blocks mode, single left-press with no Alt: arm a drag-box
                // selection. It doesn't commit until the cursor moves past the threshold,
                // so a plain click still selects the single block under the cursor (on
                // release). Shift/Ctrl unions with the existing selection.
                mMouseMode = MOUSE_MODE_MARQUEE;
                mMarqueeMoved = false;
                mPanel.beginMarquee((modifiers & (InputEvent.SHIFT_MASK | InputEvent.CTRL_MASK)) != 0);
            } else {
                // Left-click is the ACTIVE TOOL's action (paint / erase / select / …),
                // routed through the ToolController. The controller reads the modifiers
                // itself (Alt = pick, Shift/Ctrl = additive select). Left-drag then
                // continues the tool (e.g. painting).
                mMouseMode = MOUSE_MODE_TOOL;
                if (clickCount >= 2) {
                    // Double-click = flood-select the contiguous same-type region (Select
                    // tool). Shift adds the region to the selection, Ctrl removes it.
                    ToolController.get().onDoubleClick(hit, modifiers);
                } else if (ToolController.get().getActive() == EditorTool.MOVE
                        && (modifiers & InputEvent.ALT_MASK) == 0) {
                    // Move tool: left-drag slides the selection (or the whole entity) on a
                    // plane facing the camera. Alt still falls through to the eyedropper.
                    mMouseMode = MOUSE_MODE_MOVE;
                    ToolController.get().beginMove(mPanel, p.x, p.y, hit);
                } else {
                    Point3i place = pr == null ? null : pr.place;
                    ToolController.get().onPress(hit, place, mPanel, modifiers);
                }
            }
        }
    }

    /**
     * The inspector's block menu for the block under (x, y): the entity it's on becomes the edit
     * target first, so the menu acts on that block. Nothing opens over empty space.
     */
    private void showBlockMenu(Point p) {
        PickResult pr = mPanel.pickScene(p.x, p.y);
        if (pr == null || pr.cell == null) {
            return;
        }
        mPanel.focusPickedObject(pr);
        JPopupMenu menu = BlockInfoPanel.menuForBlock(pr.cell);
        if (menu == null) {
            return;
        }
        // The viewport is a native canvas, which would cover a lightweight popup.
        heavyweight(menu);
        Component c = mPanel.getCanvas();
        // Mouse coords here are bottom-left origin; Swing's are top-left.
        menu.show(c, p.x, c.getHeight() - 1 - p.y);
    }

    private static void heavyweight(JPopupMenu menu) {
        menu.setLightWeightPopupEnabled(false);
        for (Component c : menu.getComponents()) {
            if (c instanceof JMenu sub) {
                heavyweight(sub.getPopupMenu());
            }
        }
    }

    /** Whether a left-press should arm a drag-box selection rather than the tool action. */
    private static boolean isMarqueeStart(int modifiers, int clickCount) {
        return clickCount < 2
                && (modifiers & InputEvent.ALT_MASK) == 0
                && ToolController.get().getActive() == EditorTool.SELECT
                && StarMadeLogic.getInstance().getSelection().getMode() == SelectionModel.Mode.BLOCKS;
    }

    private void doMouseMove(Point p, int modifiers) {
        int dx = p.x - mMouseDownAt.x;
        int dy = p.y - mMouseDownAt.y;
        if (mMouseMode == MOUSE_MODE_PIVOT && mPanel.isViewLocked()) {
            // A square-on pane of the quad view (top / front / side): right-drag pans.
            if (mRightDownAt != null && (Math.abs(p.x - mRightDownAt.x) > MARQUEE_THRESHOLD
                    || Math.abs(p.y - mRightDownAt.y) > MARQUEE_THRESHOLD)) {
                mRightDragged = true;
            }
            mMouseDownAt = p;
            if ((dx != 0) || (dy != 0)) {
                panBy(dx, dy);
            }
        } else if (mMouseMode == MOUSE_MODE_PIVOT) {
            if (mRightDownAt != null && (Math.abs(p.x - mRightDownAt.x) > MARQUEE_THRESHOLD
                    || Math.abs(p.y - mRightDownAt.y) > MARQUEE_THRESHOLD)) {
                mRightDragged = true;
            }
            mMouseDownAt = p;
            if ((dx != 0) || (dy != 0)) {
                TransformEye cam = mPanel.mUniverse.getCamera();
                if (mPanel.getCameraMode() == LWJGLRenderPanel.CameraMode.FIRST_PERSON) {
                    // First-person mouse-look: turn in place (location unchanged).
                    // Yaw around WORLD up and pitch around the camera's own right
                    // axis, so the horizon stays level (no roll accumulates), and
                    // clamp pitch just shy of vertical to avoid flipping over.
                    cam.rotate(0, 1, 0, -dx * LOOK_SPEED);
                    float elev = (float) Math.asin(clamp(cam.getForward().y, -1f, 1f));
                    float want = clamp(elev + (-dy * LOOK_SPEED), -PITCH_LIMIT, PITCH_LIMIT);
                    cam.pitch(want - elev);
                } else {
                    // Turntable orbit: move the camera around the ship centre, then
                    // re-level it with lookAt so the horizon stays flat (a plain
                    // rotateAround accumulates roll and the view drifts sideways).
                    cam.rotateAround(mPanel.mOrbitCenter,
                            new Point3f(-dx * ORBIT_SPEED, dy * ORBIT_SPEED, 0));
                    cam.lookAt(cam.getLocation(), mPanel.mOrbitCenter);
                }
                mPanel.updateTransform();
            }
        } else if (mMouseMode == MOUSE_MODE_PAN) {
            mMouseDownAt = p;
            if ((dx != 0) || (dy != 0)) {
                panBy(dx, dy);
            }
        } else if (mMouseMode == MOUSE_MODE_TOOL) {
            // Drag-paint / drag-erase / drag-build: re-pick under the cursor and
            // continue the stroke (the controller ignores drags for non-stroke tools).
            Point3i hit = mPanel.getPointAt(p.x, p.y);
            Point3i place = mPanel.getPlacementAt(p.x, p.y);
            ToolController.get().onDrag(hit, place, mPanel);
        } else if (mMouseMode == MOUSE_MODE_MOVE) {
            // Slide the selection / entity: project the absolute cursor onto the drag
            // plane (anchor stays at the press point, so we don't consume mMouseDownAt).
            ToolController.get().updateMove(mPanel, p.x, p.y, modifiers);
        } else if (mMouseMode == MOUSE_MODE_MARQUEE) {
            // Anchor stays put (mMouseDownAt); grow the box to the cursor once it's
            // travelled far enough to be a drag rather than a click.
            if (Math.abs(dx) > MARQUEE_THRESHOLD || Math.abs(dy) > MARQUEE_THRESHOLD) {
                mMarqueeMoved = true;
            }
            if (mMarqueeMoved) {
                mPanel.updateMarquee(mMouseDownAt.x, mMouseDownAt.y, p.x, p.y);
            }
        }
    }

    private void doMouseUp(Point p, int modifiers) {
        if (mMouseMode == MOUSE_MODE_PIVOT) {
            doMouseMove(p, modifiers);
            if (mRightDownAt != null && !mRightDragged && !RunnableLogic.isBusy()) {
                showBlockMenu(p);
            }
            mRightDownAt = null;
        } else if (mMouseMode == MOUSE_MODE_TOOL) {
            ToolController.get().onRelease(mPanel);
        } else if (mMouseMode == MOUSE_MODE_MOVE) {
            ToolController.get().endMove(mPanel);
        } else if (mMouseMode == MOUSE_MODE_MARQUEE) {
            if (mMarqueeMoved) {
                mPanel.updateMarquee(mMouseDownAt.x, mMouseDownAt.y, p.x, p.y);
            } else {
                // A plain click, not a drag: select the single block under the cursor.
                boolean additive = (modifiers & (InputEvent.SHIFT_MASK | InputEvent.CTRL_MASK)) != 0;
                StarMadeLogic.getInstance().getSelection()
                        .applyPick(mPanel.getPointAt(p.x, p.y), StarMadeLogic.getModel(), additive);
            }
            mPanel.endMarquee();
        }
        mMouseDownAt = null;
        mMouseMode = MOUSE_MODE_NULL;
    }

    /** Slides the camera (and the point it orbits, so a later zoom stays centred) by a mouse delta. */
    private void panBy(int dx, int dy) {
        TransformEye cam = mPanel.mUniverse.getCamera();
        Point3f before = cam.getLocation();
        cam.moveRight(-dx * PAN_SPEED);
        cam.moveUp(-dy * PAN_SPEED);
        if (mPanel.isViewLocked()) {
            Point3f after = cam.getLocation();
            mPanel.mOrbitCenter.add(new Point3f(after.x - before.x, after.y - before.y, after.z - before.z));
        }
        mPanel.updateTransform();
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void doMouseWheel(int roll) {
        if (roll == 0) {
            return;
        }
        if (mPanel.getCameraMode() == LWJGLRenderPanel.CameraMode.FIRST_PERSON) {
            // No orbit centre to scale against — just dolly a fixed step.
            mPanel.mUniverse.getCamera().moveForward(-roll * FP_DOLLY_STEP);
            mPanel.updateTransform();
            return;
        }
        // Zoom proportionally to the distance from the ship, so it feels the same
        // whether zoomed out or in close.
        Point3f loc = mPanel.mUniverse.getCamera().getLocation();
        Point3f c = mPanel.mOrbitCenter;
        float dist = (float) Math.sqrt((loc.x - c.x) * (loc.x - c.x)
                + (loc.y - c.y) * (loc.y - c.y) + (loc.z - c.z) * (loc.z - c.z));
        float step = Math.max(1f, dist * 0.15f);
        mPanel.mUniverse.getCamera().moveForward(-roll * step);
        mPanel.updateTransform();
    }

}
