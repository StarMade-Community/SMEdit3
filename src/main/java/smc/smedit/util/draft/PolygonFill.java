package smc.smedit.util.draft;

import java.util.ArrayList;
import java.util.List;

/** Tells whether the game can fill a polygon (SM: {@code Draft.triangulate}, which cuts ears off it). */
final class PolygonFill {

    private PolygonFill() {
    }

    /**
     * Whether the polygon has an area and does not cross itself, seen along the axis it faces most. One
     * that does is drawn with holes.
     */
    static boolean isFillable(List<int[]> points) {
        int n = points.size();
        if (n < 3) {
            return false;
        }
        long[] normal = new long[3];
        for (int i = 0; i < n; i++) {
            int[] a = points.get(i), b = points.get((i + 1) % n);
            for (int k = 0; k < 3; k++) {
                int u = (k + 1) % 3, v = (k + 2) % 3;
                normal[k] += (long) (a[u] - b[u]) * (a[v] + b[v]);
            }
        }
        int main = 0;
        for (int k = 1; k < 3; k++) {
            if (Math.abs(normal[k]) > Math.abs(normal[main])) {
                main = k;
            }
        }
        if (normal[main] == 0) {
            return false;
        }
        int sign = normal[main] > 0 ? 1 : -1;
        int u = (main + 1) % 3, v = (main + 2) % 3;
        List<int[]> left = new ArrayList<>(points);
        while (left.size() >= 3) {
            int ear = -1, straight = -1;
            for (int i = 0; i < left.size() && ear < 0; i++) {
                int[] a = left.get(Math.floorMod(i - 1, left.size())), b = left.get(i),
                        c = left.get((i + 1) % left.size());
                long turn = sign * cross(a, b, c, u, v);
                if (turn == 0) {
                    straight = i;
                } else if (turn > 0 && isEar(left, a, b, c, sign, u, v)) {
                    ear = i;
                }
            }
            if (ear < 0 && straight < 0) {
                return false;
            }
            left.remove(ear >= 0 ? ear : straight);
        }
        return true;
    }

    private static boolean isEar(List<int[]> left, int[] a, int[] b, int[] c, int sign, int u, int v) {
        for (int[] p : left) {
            if (same(p, a, u, v) || same(p, b, u, v) || same(p, c, u, v)) {
                continue;
            }
            if (sign * cross(a, b, p, u, v) >= 0 && sign * cross(b, c, p, u, v) >= 0
                    && sign * cross(c, a, p, u, v) >= 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean same(int[] p, int[] q, int u, int v) {
        return p[u] == q[u] && p[v] == q[v];
    }

    private static long cross(int[] a, int[] b, int[] c, int u, int v) {
        return (long) (b[u] - a[u]) * (c[v] - a[v]) - (long) (b[v] - a[v]) * (c[u] - a[u]);
    }
}
