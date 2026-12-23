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
package smc.smedit.ui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import javax.swing.JPanel;

import smc.smedit.data.RenderPoly;
import smc.smedit.data.UndoBuffer;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.lwjgl.sky.SkyPreset;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.vecmath.Point3i;

@SuppressWarnings("serial")
public abstract class RenderPanel extends JPanel {

    public abstract void updateTransform();

    /**
     * Renders the current view to a picture {@code width}×{@code height} pixels,
     * optionally without the editor's overlays (selection, axis, grid, gizmo).
     * May complete on another thread. This default (the software view) paints the
     * panel at its own size and ignores the requested one; see {@link #canRenderAnySize()}.
     * Call on the EDT.
     */
    public CompletableFuture<BufferedImage> renderImage(
            int width, int height, boolean hideOverlays) {
        BufferedImage img = new BufferedImage(Math.max(1, getWidth()),
                Math.max(1, getHeight()), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            paint(g);
        } finally {
            g.dispose();
        }
        return CompletableFuture.completedFuture(img);
    }

    /** Whether {@link #renderImage} honours the requested size (else it uses the panel's). */
    public boolean canRenderAnySize() {
        return false;
    }

    public abstract void updateTiles();

    /**
     * Shows docking hints: {@code spots} outlined, {@code target} picked out, and a box where
     * {@code child} would sit ({@code childPose}). Null spots clear them. No-op where unsupported.
     */
    public void showDocking(List<SceneModel.RailSpot> spots,
            SceneModel.RailSpot target, SceneObject child,
            Matrix4f childPose) {
    }

    /** Resets the camera to a default 3/4 view looking down on the ship from the top-left. */
    public abstract void resetCamera();

    /**
     * Runs {@code change} (typically a model swap) without the re-frame a new model normally
     * gets, so the camera stays where the user had it. Safe to call from a worker thread.
     */
    public void runKeepingView(Runnable change) {
        change.run();
    }

    /**
     * Switches to an orthographic 2D view looking at the scene from direction
     * ({@code x}, {@code y}, {@code z}), e.g. (0, 1, 0) for top. Orbiting leaves it.
     * No-op where unsupported.
     */
    public void viewAlong(float x, float y, float z) {
    }

    /** Whether the viewport is split into four panes (top, perspective, front, side). */
    public boolean isQuadView() {
        return false;
    }

    /** Splits into four panes, or back to one (the pane under the mouse, filling the viewport). No-op where unsupported. */
    public void setQuadView(boolean quad) {
    }

    /** The spacebar: one pane ↔ four. */
    public void toggleQuadView() {
        setQuadView(!isQuadView());
    }

    /** Toggles orthographic (vs. perspective) projection. */
    public abstract void setOrthographic(boolean orthographic);

    public abstract boolean isOrthographic();

    public abstract RenderPoly getTileAt(double x, double y);

    public abstract Block getBlockAt(double x, double y);

    /**
     * The empty grid cell a new block would be placed in for a click at screen
     * (x, y) — the cell just outside the face of the block under the cursor. Returns
     * {@code null} on a miss or when placement can't be determined. Used by the
     * Build tool. The software renderer may not support this.
     */
    public abstract Point3i getPlacementAt(double x, double y);

    public abstract boolean isPlainGraphics();

    /** How the viewport draws the entities' blocks. */
    public enum Shading {
        /** The game's block textures (and LOD models). */
        TEXTURED("Textured"),
        /** Flat per-type colours, no textures; LOD-model blocks draw as cubes. */
        UNTEXTURED("Untextured"),
        /** The colour mesh's face outlines only. */
        WIREFRAME("Wireframe");

        private final String label;

        Shading(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** The active shading mode. The software renderer only has textured/untextured. */
    public Shading getShading() {
        return isPlainGraphics() ? Shading.UNTEXTURED : Shading.TEXTURED;
    }

    /** Switches the shading mode and rebuilds the meshes (here: textured/untextured only). */
    public void setShading(Shading shading) {
        if (shading != null && shading != Shading.WIREFRAME) {
            setPlainGraphics(shading == Shading.UNTEXTURED);
        }
    }

    public abstract void setPlainGraphics(boolean plainGraphics);

    public abstract boolean isAxis();

    public abstract void setAxis(boolean axis);

    /** Where the axis/grid guide is centred. */
    public enum AxisAnchor {
        /** The centre of the whole model's bounding box (the build's middle). */
        SCENE,
        /** The centre of the current selection (falls back to the scene centre if empty). */
        SELECTION
    }

    public AxisAnchor getAxisAnchor() {
        return AxisAnchor.SCENE;
    }

    public void setAxisAnchor(AxisAnchor anchor) {
    }

    /** Whether the ground grid guide is shown. */
    public boolean isGrid() {
        return false;
    }

    public void setGrid(boolean grid) {
    }

    /** Whether the drafts saved with the entities are shown. */
    public boolean isDrafts() {
        return false;
    }

    public void setDrafts(boolean drafts) {
    }

    /** Whether the renderer's frame-stats line (backend, fps, ms/frame) shows. */
    public boolean isStatsVisible() {
        return false;
    }

    /** Shows or hides the frame-stats line (no-op where the renderer has none). */
    public void setStatsVisible(boolean visible) {
    }

    /** The viewport background showing; null where backgrounds aren't supported. */
    public SkyPreset getBackgroundPreset() {
        return null;
    }

    /** Swaps the viewport background (a procedural one rolls a new seed). */
    public void setBackgroundPreset(SkyPreset preset) {
    }

    /** Shows a random background. */
    public void randomizeBackground() {
    }

    /** How the mouse drives the camera in the 3D viewport. */
    public enum CameraMode {
        /** Turntable: right-drag swings around the ship centre. */
        ORBIT,
        /** Free-look: right-drag turns the camera in place (WASD to fly). */
        FIRST_PERSON
    }

    /** The active camera-control style. The software renderer only orbits. */
    public CameraMode getCameraMode() {
        return CameraMode.ORBIT;
    }

    public void setCameraMode(CameraMode mode) {
    }

    /** Flips between orbit and first-person control (no-op where unsupported). */
    public void toggleCameraMode() {
    }

    public abstract boolean isDontDraw();

    public abstract void setDontDraw(boolean dontDraw);

    public abstract void setCloseRequested(boolean pleaseClose);

    public abstract UndoBuffer getUndoer();

    public abstract void setUndoer(UndoBuffer undoer);

    public abstract void undo();

    public abstract void redo();
}
