package smc.smedit.util.draft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Reduces a triangle mesh by edge collapse with quadric errors (Garland and Heckbert, "Surface
 * Simplification Using Quadric Error Metrics", 1997). Copes with open and non-manifold meshes: their
 * loose edges are held in place. Can be run again with a lower target to go on from where it stopped.
 */
final class MeshSimplifier {

    /** How strongly an edge of only one triangle, or more than two, resists being moved. */
    private static final double BORDER_WEIGHT = 10;
    /** Of two collapses that change nothing, the shorter edge goes first. */
    private static final double LENGTH_WEIGHT = 1e-7;
    private static final int Q = 11; // a², ab, ac, ad, b², bc, bd, c², cd, d², weight

    private record Collapse(double key, double error, int a, int b, int stampA, int stampB, double x, double y,
            double z) {
    }

    private final double[] mPos;
    private final int[] mTris;
    private final boolean[] mDead;
    private final boolean[] mGone;
    /** Vertices that may only move within x = 0, where the mirrored half joins. */
    private final boolean[] mOnPlane;
    private final double[] mQuadrics;
    private final int[][] mAround;
    private final int[] mAroundCount;
    private final int[] mStamp;
    private final int[] mMark;
    private int mMarker;
    private int mAlive;
    private final PriorityQueue<Collapse> mQueue =
            new PriorityQueue<>((p, q) -> Double.compare(p.key(), q.key()));

    /** @param tris three vertex indices per triangle; both arrays are taken over */
    MeshSimplifier(double[] pos, int[] tris, boolean[] onPlane) {
        mPos = pos;
        mTris = tris;
        mOnPlane = onPlane;
        int n = pos.length / 3;
        mAlive = tris.length / 3;
        mDead = new boolean[mAlive];
        mGone = new boolean[n];
        mQuadrics = new double[n * Q];
        mStamp = new int[n];
        mMark = new int[n];
        mAroundCount = new int[n];
        for (int v : tris) {
            mAroundCount[v]++;
        }
        mAround = new int[n][];
        for (int v = 0; v < n; v++) {
            mAround[v] = new int[mAroundCount[v]];
        }
        Arrays.fill(mAroundCount, 0);
        for (int i = 0; i < tris.length; i++) {
            mAround[tris[i]][mAroundCount[tris[i]]++] = i / 3;
        }
        for (int t = 0; t < mAlive; t++) {
            double[] nrm = normal(t);
            double len = length(nrm);
            if (len > 0) {
                int o = tris[t * 3] * 3;
                for (int k = 0; k < 3; k++) {
                    addPlane(tris[t * 3 + k], nrm[0] / len, nrm[1] / len, nrm[2] / len, o, len / 2);
                }
            }
        }
        for (int t = 0; t < mAlive; t++) {
            for (int k = 0; k < 3; k++) {
                int a = tris[t * 3 + k], b = tris[t * 3 + (k + 1) % 3];
                if (shared(a, b) != 2 && !(onPlane[a] && onPlane[b])) {
                    addBorder(t, a, b);
                }
            }
        }
        offerAll();
    }

    private void offerAll() {
        for (int a = 0; a < mGone.length; a++) {
            if (!mGone[a]) {
                for (int b : neighbours(a)) {
                    if (a < b) {
                        offer(a, b);
                    }
                }
            }
        }
    }

    int size() {
        return mAlive;
    }

    /**
     * Collapses edges as long as nothing moves further than {@code tolerance}, and on from there until
     * at most {@code target} triangles are left or no more edge can go.
     */
    void simplify(int target, double tolerance) {
        double free = tolerance * tolerance;
        if (mQueue.isEmpty()) {
            offerAll(); // edges that could not go before may be free now
        }
        while (!mQueue.isEmpty()) {
            Collapse c = mQueue.peek();
            if (c.error() > free && mAlive <= target) {
                return;
            }
            mQueue.poll();
            if (!mGone[c.a()] && !mGone[c.b()] && mStamp[c.a()] == c.stampA() && mStamp[c.b()] == c.stampB()
                    && isSafe(c)) {
                collapse(c);
            }
        }
    }

    /** The triangles left, as three vertex indices each. */
    List<int[]> triangles() {
        List<int[]> out = new ArrayList<>(mAlive);
        for (int t = 0; t < mDead.length; t++) {
            if (!mDead[t]) {
                out.add(new int[] {mTris[t * 3], mTris[t * 3 + 1], mTris[t * 3 + 2]});
            }
        }
        return out;
    }

    double[] positions() {
        return mPos;
    }

    private void collapse(Collapse c) {
        int a = c.a(), b = c.b();
        mPos[a * 3] = c.x();
        mPos[a * 3 + 1] = c.y();
        mPos[a * 3 + 2] = c.z();
        mOnPlane[a] |= mOnPlane[b];
        for (int i = 0; i < Q; i++) {
            mQuadrics[a * Q + i] += mQuadrics[b * Q + i];
        }
        int[] merged = new int[mAroundCount[a] + mAroundCount[b]];
        int n = 0;
        for (int i = 0; i < mAroundCount[a]; i++) {
            int t = mAround[a][i];
            if (has(t, b)) {
                mDead[t] = true;
                mAlive--;
                for (int k = 0; k < 3; k++) {
                    int v = mTris[t * 3 + k];
                    if (v != a && v != b) {
                        forget(v, t);
                    }
                }
            } else {
                merged[n++] = t;
            }
        }
        for (int i = 0; i < mAroundCount[b]; i++) {
            int t = mAround[b][i];
            if (!mDead[t]) {
                for (int k = 0; k < 3; k++) {
                    if (mTris[t * 3 + k] == b) {
                        mTris[t * 3 + k] = a;
                    }
                }
                merged[n++] = t;
            }
        }
        mAround[a] = merged;
        mAroundCount[a] = n;
        mAround[b] = null;
        mAroundCount[b] = 0;
        mGone[b] = true;
        mStamp[a]++;
        for (int v : neighbours(a)) {
            offer(a, v);
        }
    }

    private void forget(int v, int t) {
        int[] list = mAround[v];
        for (int i = 0; i < mAroundCount[v]; i++) {
            if (list[i] == t) {
                list[i] = list[--mAroundCount[v]];
                return;
            }
        }
    }

    /** Whether the collapse neither folds the surface over nor joins parts of it that did not touch. */
    private boolean isSafe(Collapse c) {
        int a = c.a(), b = c.b();
        int shared = shared(a, b);
        int[] beside = neighbours(a);
        int marker = ++mMarker;
        for (int v : beside) {
            mMark[v] = marker;
        }
        int common = 0;
        for (int v : neighbours(b, marker)) {
            if (v < 0) {
                common++;
            }
        }
        if (common > shared || shared == 0) {
            return false;
        }
        return keepsFacing(a, b, c) && keepsFacing(b, a, c) && !doubles(a, b);
    }

    /** Whether a triangle around b would land on one around a, as when a pyramid is flattened. */
    private boolean doubles(int a, int b) {
        for (int i = 0; i < mAroundCount[b]; i++) {
            int t = mAround[b][i];
            if (has(t, a)) {
                continue;
            }
            int p = -1, q = -1;
            for (int k = 0; k < 3; k++) {
                int v = mTris[t * 3 + k];
                if (v != b) {
                    if (p < 0) {
                        p = v;
                    } else {
                        q = v;
                    }
                }
            }
            for (int j = 0; j < mAroundCount[a]; j++) {
                if (has(mAround[a][j], p) && has(mAround[a][j], q)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean keepsFacing(int moved, int other, Collapse c) {
        double x = mPos[moved * 3], y = mPos[moved * 3 + 1], z = mPos[moved * 3 + 2];
        for (int i = 0; i < mAroundCount[moved]; i++) {
            int t = mAround[moved][i];
            if (has(t, other)) {
                continue;
            }
            double[] before = normal(t);
            mPos[moved * 3] = c.x();
            mPos[moved * 3 + 1] = c.y();
            mPos[moved * 3 + 2] = c.z();
            double[] after = normal(t);
            mPos[moved * 3] = x;
            mPos[moved * 3 + 1] = y;
            mPos[moved * 3 + 2] = z;
            double was = length(before), is = length(after);
            if (was > 1e-12 && (is <= 1e-12
                    || before[0] * after[0] + before[1] * after[1] + before[2] * after[2] < 0.2 * was * is)) {
                return false;
            }
        }
        return true;
    }

    private void offer(int a, int b) {
        double[] best = null;
        double error = Double.MAX_VALUE;
        double[][] places = places(a, b);
        for (double[] p : places) {
            double e = Math.max(error(a, p), error(b, p));
            if (e < error) {
                error = e;
                best = p;
            }
        }
        if (best == null) {
            return;
        }
        double dx = mPos[a * 3] - mPos[b * 3], dy = mPos[a * 3 + 1] - mPos[b * 3 + 1],
                dz = mPos[a * 3 + 2] - mPos[b * 3 + 2];
        double key = error + LENGTH_WEIGHT * (dx * dx + dy * dy + dz * dz);
        mQueue.add(new Collapse(key, error, a, b, mStamp[a], mStamp[b], best[0], best[1], best[2]));
    }

    /** Where the merged vertex may go. */
    private double[][] places(int a, int b) {
        double[] pa = {mPos[a * 3], mPos[a * 3 + 1], mPos[a * 3 + 2]};
        double[] pb = {mPos[b * 3], mPos[b * 3 + 1], mPos[b * 3 + 2]};
        if (mOnPlane[a] != mOnPlane[b]) {
            return new double[][] {mOnPlane[a] ? pa : pb};
        }
        double[] mid = {(pa[0] + pb[0]) / 2, (pa[1] + pb[1]) / 2, (pa[2] + pb[2]) / 2};
        double[] best = mOnPlane[a] ? null : optimum(a, b);
        if (best != null) {
            double reach = Math.hypot(Math.hypot(pa[0] - pb[0], pa[1] - pb[1]), pa[2] - pb[2]);
            double off = Math.hypot(Math.hypot(best[0] - mid[0], best[1] - mid[1]), best[2] - mid[2]);
            if (off <= reach) {
                return new double[][] {pa, pb, mid, best};
            }
        }
        return new double[][] {pa, pb, mid};
    }

    /** The point with the least error for both quadrics together, or null where that is a line or plane. */
    private double[] optimum(int a, int b) {
        double[] q = new double[Q];
        for (int i = 0; i < Q; i++) {
            q[i] = mQuadrics[a * Q + i] + mQuadrics[b * Q + i];
        }
        double c0 = q[4] * q[7] - q[5] * q[5], c1 = q[2] * q[5] - q[1] * q[7], c2 = q[1] * q[5] - q[2] * q[4];
        double det = q[0] * c0 + q[1] * c1 + q[2] * c2;
        if (Math.abs(det) < 1e-4 * q[10] * q[10] * q[10]) {
            return null;
        }
        double c3 = q[0] * q[7] - q[2] * q[2], c4 = q[1] * q[2] - q[0] * q[5], c5 = q[0] * q[4] - q[1] * q[1];
        return new double[] {
            -(c0 * q[3] + c1 * q[6] + c2 * q[8]) / det,
            -(c1 * q[3] + c3 * q[6] + c4 * q[8]) / det,
            -(c2 * q[3] + c4 * q[6] + c5 * q[8]) / det};
    }

    /** The mean squared distance of p from the planes vertex v stands for. */
    private double error(int v, double[] p) {
        int o = v * Q;
        double[] q = mQuadrics;
        if (q[o + 10] <= 0) {
            return 0;
        }
        double x = p[0], y = p[1], z = p[2];
        double e = q[o] * x * x + 2 * q[o + 1] * x * y + 2 * q[o + 2] * x * z + 2 * q[o + 3] * x
                + q[o + 4] * y * y + 2 * q[o + 5] * y * z + 2 * q[o + 6] * y
                + q[o + 7] * z * z + 2 * q[o + 8] * z + q[o + 9];
        return Math.max(0, e / q[o + 10]);
    }

    private void addPlane(int v, double a, double b, double c, int point, double weight) {
        double d = -(a * mPos[point] + b * mPos[point + 1] + c * mPos[point + 2]);
        double[] terms = {a * a, a * b, a * c, a * d, b * b, b * c, b * d, c * c, c * d, d * d, 1};
        for (int i = 0; i < Q; i++) {
            mQuadrics[v * Q + i] += weight * terms[i];
        }
    }

    /** Holds edge a-b of triangle t in place with a plane that stands on the triangle there. */
    private void addBorder(int t, int a, int b) {
        double[] n = normal(t);
        double ex = mPos[b * 3] - mPos[a * 3], ey = mPos[b * 3 + 1] - mPos[a * 3 + 1],
                ez = mPos[b * 3 + 2] - mPos[a * 3 + 2];
        double[] side = {ey * n[2] - ez * n[1], ez * n[0] - ex * n[2], ex * n[1] - ey * n[0]};
        double len = length(side);
        if (len > 0) {
            double weight = BORDER_WEIGHT * (ex * ex + ey * ey + ez * ez);
            addPlane(a, side[0] / len, side[1] / len, side[2] / len, a * 3, weight);
            addPlane(b, side[0] / len, side[1] / len, side[2] / len, a * 3, weight);
        }
    }

    private double[] normal(int t) {
        int a = mTris[t * 3] * 3, b = mTris[t * 3 + 1] * 3, c = mTris[t * 3 + 2] * 3;
        double ux = mPos[b] - mPos[a], uy = mPos[b + 1] - mPos[a + 1], uz = mPos[b + 2] - mPos[a + 2];
        double vx = mPos[c] - mPos[a], vy = mPos[c + 1] - mPos[a + 1], vz = mPos[c + 2] - mPos[a + 2];
        return new double[] {uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx};
    }

    private static double length(double[] v) {
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    private boolean has(int t, int v) {
        return mTris[t * 3] == v || mTris[t * 3 + 1] == v || mTris[t * 3 + 2] == v;
    }

    /** How many triangles have both a and b. */
    private int shared(int a, int b) {
        int n = 0;
        for (int i = 0; i < mAroundCount[a]; i++) {
            if (has(mAround[a][i], b)) {
                n++;
            }
        }
        return n;
    }

    private int[] neighbours(int v) {
        return neighbours(v, -1);
    }

    /** Each vertex that shares an edge with v once; as -1 if it carries {@code marked}. */
    private int[] neighbours(int v, int marked) {
        int marker = ++mMarker;
        int[] out = new int[mAroundCount[v] * 2];
        int n = 0;
        for (int i = 0; i < mAroundCount[v]; i++) {
            for (int k = 0; k < 3; k++) {
                int w = mTris[mAround[v][i] * 3 + k];
                if (w != v && mMark[w] != marker) {
                    out[n++] = mMark[w] == marked ? -1 : w;
                    mMark[w] = marker;
                }
            }
        }
        return Arrays.copyOf(out, n);
    }
}
