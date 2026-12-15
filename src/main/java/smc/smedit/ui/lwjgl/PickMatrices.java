package smc.smedit.ui.lwjgl;

import java.util.concurrent.atomic.AtomicReferenceArray;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Thread-safe handoff of the modelview/projection/viewport used to draw the
 * block group. The render thread {@link #capture}s them each frame from the CPU
 * matrix stack in {@code DrawLogic}; the EDT reads an immutable {@link Snapshot}
 * to project and unproject screen points (see {@link RaycastPicker}). The
 * matrices use OpenGL clip conventions whichever backend draws, and the viewport
 * is the canvas size in AWT pixels with a bottom-left origin.
 */
public final class PickMatrices {

    /** Immutable copy of one frame's matrices, published atomically. */
    public static final class Snapshot {
        public final float[] modelview; // column-major, 16
        public final float[] projection; // column-major, 16
        public final int[] viewport; // x, y, width, height
        private final Matrix4f mvp;

        Snapshot(Matrix4f modelview, Matrix4f projection, int[] viewport) {
            this.modelview = modelview.get(new float[16]);
            this.projection = projection.get(new float[16]);
            this.viewport = viewport.clone();
            this.mvp = new Matrix4f(projection).mul(modelview);
        }

        /**
         * Projects a world point to window coordinates {winX, winY, winZ} (winZ in
         * [0,1] inside the clip range), or null when it lies in the eye plane.
         */
        public float[] project(float x, float y, float z) {
            Vector4f clip = new Vector4f(x, y, z, 1).mul(mvp);
            if (clip.w == 0f) {
                return null;
            }
            Vector3f out = mvp.project(x, y, z, viewport, new Vector3f());
            return new float[]{out.x, out.y, out.z};
        }

        /** Unprojects window coordinates (winZ in [0,1]) to a world point, or null. */
        public float[] unproject(float winX, float winY, float winZ) {
            Vector3f out = mvp.unproject(winX, winY, winZ, viewport, new Vector3f());
            return Float.isFinite(out.x) && Float.isFinite(out.y) && Float.isFinite(out.z)
                    ? new float[]{out.x, out.y, out.z} : null;
        }
    }

    /** Most panes a viewport splits into (the quad view). */
    public static final int SLOTS = 4;

    /** One snapshot per viewport pane, so switching panes picks with that pane's last frame at once. */
    private final AtomicReferenceArray<Snapshot> mSlots = new AtomicReferenceArray<>(SLOTS);
    private volatile int mActive;

    /** Called on the render thread with pane {@code slot}'s matrices for the frame. */
    public void capture(int slot, Matrix4f modelview, Matrix4f projection, int[] viewport) {
        if (slot >= 0 && slot < SLOTS) {
            mSlots.set(slot, new Snapshot(modelview, projection, viewport));
        }
    }

    /** Which pane's matrices {@link #snapshot} answers with (the pane under the mouse). */
    public void setActiveSlot(int slot) {
        mActive = Math.max(0, Math.min(SLOTS - 1, slot));
    }

    /** The active pane's latest snapshot, or {@code null} if it hasn't been drawn yet. */
    public Snapshot snapshot() {
        return mSlots.get(mActive);
    }
}
