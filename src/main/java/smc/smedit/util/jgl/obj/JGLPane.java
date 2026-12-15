package smc.smedit.util.jgl.obj;

import smc.smedit.vecmath.Matrix4f;

/**
 * One pane of a split viewport: a rectangle of the canvas (fractions, top-left
 * origin) and the camera it draws with. The active pane draws with the scene's
 * live camera node and projection; the others with the {@link #view} and
 * projection they were left with. Read by the render thread under the scene's
 * lock, so replace the scene's pane list rather than editing a pane in place.
 */
public final class JGLPane {

    /** Pixels between panes; the active pane's border is drawn in it. */
    public static final int GAP = 2;

    /** Which pick slot (0..3) this pane's matrices are captured into. */
    public final int id;
    public final float x;
    public final float y;
    public final float w;
    public final float h;
    /** Draws with the live camera (and receives the mouse). */
    public final boolean active;
    /** World to eye, for an inactive pane. */
    public final Matrix4f view;
    public final boolean orthographic;
    public final float orthoHalfHeight;

    public JGLPane(int id, float x, float y, float w, float h, boolean active,
            Matrix4f view, boolean orthographic, float orthoHalfHeight) {
        this.id = id;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
        this.active = active;
        this.view = view;
        this.orthographic = orthographic;
        this.orthoHalfHeight = orthoHalfHeight;
    }

    /**
     * This pane's rectangle {x, y, width, height} on a canvas of the given size,
     * top-left origin, inset by half the gap where it borders another pane. Both
     * the renderer and the mouse use it, so they always agree.
     */
    public int[] rect(int canvasW, int canvasH) {
        int x0 = Math.round(x * canvasW);
        int y0 = Math.round(y * canvasH);
        int x1 = Math.round((x + w) * canvasW);
        int y1 = Math.round((y + h) * canvasH);
        int half = GAP / 2;
        if (x0 > 0) {
            x0 += half;
        }
        if (y0 > 0) {
            y0 += half;
        }
        if (x1 < canvasW) {
            x1 -= GAP - half;
        }
        if (y1 < canvasH) {
            y1 -= GAP - half;
        }
        return new int[]{x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0)};
    }

    /** Whether the canvas point (top-left origin) falls in this pane's share of the canvas. */
    public boolean contains(float fx, float fy) {
        return fx >= x && fx < x + w && fy >= y && fy < y + h;
    }
}
