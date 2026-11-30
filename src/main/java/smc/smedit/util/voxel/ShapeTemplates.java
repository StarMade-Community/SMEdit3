/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 **/
package smc.smedit.util.voxel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import smc.smedit.ui.BlockSlabs;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.ui.lwjgl.LWJGLRenderLogic;

/**
 * Every non-cube block shape (wedge, corner, tetra, hepta, slab) in every
 * orientation, as a 4x4x4 occupancy mask packed into a {@code long}. The
 * geometry comes straight from the viewport's shape tables in
 * {@link LWJGLRenderLogic}, so an imported shape looks the way the editor draws
 * it. {@link ShapeRefiner} matches a cell's sampled mesh occupancy against these.
 *
 * @author SMEdit3
 **/
public final class ShapeTemplates {

    /** Sub-samples per axis; 4^3 = 64 bits = one long. */
    public static final int N = 4;
    /** All 64 sub-samples set. */
    public static final long FULL = -1L;

    private static final double[] OFFSETS = {-0.375, -0.125, 0.125, 0.375};
    // ponytail: tiny irrational nudges keep sample points off exact mesh/shape
    // planes (diagonals pass through sample centers otherwise). Both the mesh
    // sampler and the templates use the same points, so ties resolve alike.
    private static final double[] NUDGE = {0.31e-4, 0.53e-4, 0.71e-4};

    /** One shape variant in one orientation. {@code slab} is the slab level (0 for non-slabs). */
    public static final class Template {
        public final int style;
        public final int slab;
        public final int orientation;
        public final long mask;

        Template(int style, int slab, int orientation, long mask) {
            this.style = style;
            this.slab = slab;
            this.orientation = orientation;
            this.mask = mask;
        }

        @Override
        public String toString() {
            return "Template[style=" + style + ", slab=" + slab + ", orient=" + orientation
                    + ", fill=" + Long.bitCount(mask) + "]";
        }
    }

    /** All distinct shaped templates (cube excluded). */
    public static final List<Template> ALL = Collections.unmodifiableList(build());

    private ShapeTemplates() {
    }

    /** Block-local sample coordinate (cell spans -0.5..0.5) of sub-index {@code i} on {@code axis}. */
    public static double sample(int axis, int i) {
        return OFFSETS[i] + NUDGE[axis];
    }

    /** Bit for sub-sample (i,j,k) = (x,y,z). */
    public static long bit(int i, int j, int k) {
        return 1L << ((i * N + j) * N + k);
    }

    private static List<Template> build() {
        List<Template> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        seen.add(FULL);
        seen.add(0L);
        for (int o = 0; o < 14; o++) {
            int[] cut = LWJGLRenderLogic.wedgeCutFaces(o);
            if (cut != null) {
                add(out, seen, BlockTypeColors.STYLE_WEDGE, 0, o, wedgeVerts(cut));
            }
        }
        for (int o = 0; o < LWJGLRenderLogic.CORNER_VERTS.length; o++) {
            add(out, seen, BlockTypeColors.STYLE_CORNER, 0, o, LWJGLRenderLogic.CORNER_VERTS[o]);
        }
        for (int o = 0; o < LWJGLRenderLogic.TETRA_VERTS.length; o++) {
            add(out, seen, BlockTypeColors.STYLE_TETRA, 0, o, LWJGLRenderLogic.TETRA_VERTS[o]);
        }
        for (int o = 0; o < LWJGLRenderLogic.HEPTA_CUT.length; o++) {
            add(out, seen, BlockTypeColors.STYLE_HEPTA, 0, o, heptaVerts(LWJGLRenderLogic.HEPTA_CUT[o]));
        }
        for (int level : BlockSlabs.LEVELS) {
            for (int o = 0; o < 6; o++) {
                add(out, seen, BlockTypeColors.STYLE_NORMAL, level, o,
                        boxVerts(LWJGLRenderLogic.slabBox(level, o)));
            }
        }
        return out;
    }

    private static void add(List<Template> out, Set<Long> seen, int style, int slab, int orient, float[][] verts) {
        long mask = maskOf(verts);
        if (seen.add(mask)) { // drop duplicates (e.g. wedge orientation 12 == 8)
            out.add(new Template(style, slab, orient, mask));
        }
    }

    /** Wedge prism from its two cut faces, as {@link LWJGLRenderLogic#addWedge} builds it. */
    private static float[][] wedgeVerts(int[] cut) {
        float[] a = LWJGLRenderLogic.faceDir(cut[0]);
        float[] b = LWJGLRenderLogic.faceDir(cut[1]);
        float[] c = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
        float[][] tri = {{.5f, -.5f}, {-.5f, -.5f}, {-.5f, .5f}};
        float[][] v = new float[6][];
        int n = 0;
        for (float[] t : tri) {
            for (float sc : new float[] {.5f, -.5f}) {
                v[n++] = new float[] {
                    a[0] * t[0] + b[0] * t[1] + c[0] * sc,
                    a[1] * t[0] + b[1] * t[1] + c[1] * sc,
                    a[2] * t[0] + b[2] * t[1] + c[2] * sc};
            }
        }
        return v;
    }

    /** The cube's corners minus the cut one. */
    private static float[][] heptaVerts(float[] cut) {
        List<float[]> v = new ArrayList<>();
        for (float x : new float[] {-.5f, .5f}) {
            for (float y : new float[] {-.5f, .5f}) {
                for (float z : new float[] {-.5f, .5f}) {
                    if (x != cut[0] || y != cut[1] || z != cut[2]) {
                        v.add(new float[] {x, y, z});
                    }
                }
            }
        }
        return v.toArray(new float[0][]);
    }

    private static float[][] boxVerts(float[] b) {
        float[][] v = new float[8][];
        for (int i = 0; i < 8; i++) {
            v[i] = new float[] {(i & 1) == 0 ? b[0] : b[3], (i & 2) == 0 ? b[1] : b[4], (i & 4) == 0 ? b[2] : b[5]};
        }
        return v;
    }

    /**
     * Samples the convex hull of {@code verts}. Every plane through three
     * vertices that has all the others on one side is a hull face; a sample is
     * inside when it is behind all of them.
     */
    static long maskOf(float[][] verts) {
        List<double[]> planes = new ArrayList<>(); // {nx, ny, nz, d}: inside when n.p <= d
        int n = verts.length;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                for (int k = j + 1; k < n; k++) {
                    double[] pl = plane(verts[i], verts[j], verts[k]);
                    if (pl == null) {
                        continue;
                    }
                    boolean below = true;
                    boolean above = true;
                    for (float[] p : verts) {
                        double s = pl[0] * p[0] + pl[1] * p[1] + pl[2] * p[2] - pl[3];
                        below &= s <= 1e-6;
                        above &= s >= -1e-6;
                    }
                    if (below) {
                        planes.add(pl);
                    } else if (above) {
                        planes.add(new double[] {-pl[0], -pl[1], -pl[2], -pl[3]});
                    }
                }
            }
        }
        long mask = 0;
        for (int i = 0; i < N; i++) {
            for (int j = 0; j < N; j++) {
                for (int k = 0; k < N; k++) {
                    double x = sample(0, i), y = sample(1, j), z = sample(2, k);
                    boolean inside = true;
                    for (double[] pl : planes) {
                        if (pl[0] * x + pl[1] * y + pl[2] * z > pl[3]) {
                            inside = false;
                            break;
                        }
                    }
                    if (inside) {
                        mask |= bit(i, j, k);
                    }
                }
            }
        }
        return mask;
    }

    private static double[] plane(float[] a, float[] b, float[] c) {
        double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        double vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        if (nx * nx + ny * ny + nz * nz < 1e-12) {
            return null; // collinear
        }
        return new double[] {nx, ny, nz, nx * a[0] + ny * a[1] + nz * a[2]};
    }
}
