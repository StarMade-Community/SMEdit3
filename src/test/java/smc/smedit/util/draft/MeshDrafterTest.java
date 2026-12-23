package smc.smedit.util.draft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import smc.smedit.logic.script.NullPluginCallback;
import smc.smedit.ship.data.Draft;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.ext.Hull3f;
import smc.smedit.vecmath.ext.Triangle3f;

class MeshDrafterTest {

    private static MeshDrafter.Result draft(Hull3f hull, int longest, DraftGrid grid, int maxCorners) {
        return MeshDrafter.draft(hull, new MeshDrafter.Settings(longest, false, 0, grid, maxCorners),
                new NullPluginCallback());
    }

    @Test
    void finelyCutBoxBecomesPlainRectangles() {
        Hull3f hull = new Hull3f();
        box(hull, -10, -5, -20, 10, 5, 20, 8);
        MeshDrafter.Result r = draft(hull, 40, DraftGrid.CORNERS, 8192);
        assertTrue(r.symmetric());
        // Top, bottom, front and back are in two halves: the corners in the middle keep the sides mirrored.
        assertEquals(10, r.draft().shapes().size());
        assertTrue(r.draft().shapes().stream().allMatch(s -> s.size() == 4));
        assertEquals(List.of(-19, -9, -39, 21, 11, 41), bounds(r.draft()), "40 blocks long, on block corners");
        assertClosed(r.draft());
    }

    @Test
    void sphereFitsTheRoomStaysClosedAndMirrored() {
        Hull3f hull = new Hull3f();
        sphere(hull, 0, 0, 0, 1, 120);
        for (DraftGrid grid : DraftGrid.values()) {
            for (int room : new int[] {300, 2000, 8192}) {
                MeshDrafter.Result r = draft(hull, 60, grid, room);
                assertTrue(r.symmetric());
                assertTrue(r.draft().cornerCount() <= room, "corners " + r.draft().cornerCount());
                assertTrue(r.draft().cornerCount() > Math.min(room, 3000) / 3, "uses the room: " + r.draft().cornerCount());
                assertMirrored(r.draft(), grid.origin());
                assertClosed(r.draft());
                for (Draft.Shape s : r.draft().shapes()) {
                    for (int i = 0; i < s.size(); i++) {
                        double d = Math.sqrt(sq(s.corners()[i * 3] - grid.origin()) + sq(s.corners()[i * 3 + 1] - grid.origin())
                                + sq(s.corners()[i * 3 + 2] - grid.origin())) / 2;
                        assertEquals(30, d, room == 300 ? 3 : 1.5, "corner on the sphere");
                    }
                }
            }
        }
    }

    @Test
    void lopsidedModelIsNotMirrored() {
        Hull3f hull = new Hull3f();
        box(hull, -10, -5, -20, 10, 5, 20, 1);
        box(hull, 10, 0, 0, 14, 2, 6, 1);
        MeshDrafter.Result r = draft(hull, 40, DraftGrid.HALF, 8192);
        assertFalse(r.symmetric());
        assertEquals(12, r.draft().shapes().size());
        assertClosed(r.draft());
    }

    @Test
    void turnsAndStandsUp() {
        Hull3f hull = new Hull3f();
        box(hull, 0, 0, 0, 10, 20, 40, 1); // in a z-up file: 10 wide, 20 long, 40 high
        Draft up = MeshDrafter.draft(hull, new MeshDrafter.Settings(40, true, 0, DraftGrid.CENTERS, 8192),
                new NullPluginCallback()).draft();
        assertEquals(List.of(-10, -40, -20, 10, 40, 20), bounds(up));
        Draft turned = MeshDrafter.draft(hull, new MeshDrafter.Settings(40, true, 1, DraftGrid.CENTERS, 8192),
                new NullPluginCallback()).draft();
        assertEquals(List.of(-20, -40, -10, 20, 40, 10), bounds(turned));
    }

    @Test
    void leavesOutSpecksAndWhatHasNoRoom() {
        Hull3f hull = new Hull3f();
        box(hull, -50, -5, -5, 50, 5, 5, 1);
        box(hull, 0, 10, 0, 0.2f, 10.2f, 0.2f, 1);
        for (int i = 0; i < 20; i++) {
            box(hull, i * 4, 20, 0, i * 4 + 2, 22, 2, 1);
        }
        MeshDrafter.Result all = draft(hull, 100, DraftGrid.HALF, 8192);
        assertEquals(1, all.smallParts());
        assertEquals(0, all.noRoom());
        MeshDrafter.Result few = draft(hull, 100, DraftGrid.HALF, 100);
        assertTrue(few.noRoom() > 0);
        assertTrue(few.draft().cornerCount() <= 100);
        assertEquals(-100, bounds(few.draft()).get(0), "the largest part stays");
    }

    private static double sq(double d) {
        return d * d;
    }

    private static List<Integer> bounds(Draft d) {
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
            Integer.MIN_VALUE};
        for (Draft.Shape s : d.shapes()) {
            for (int i = 0; i < s.corners().length; i++) {
                b[i % 3] = Math.min(b[i % 3], s.corners()[i]);
                b[3 + i % 3] = Math.max(b[3 + i % 3], s.corners()[i]);
            }
        }
        return Arrays.stream(b).boxed().toList();
    }

    /** Every edge has a face on both sides, so the game finds the space inside. */
    static void assertClosed(Draft d) {
        Map<Set<List<Integer>>, Integer> edges = new HashMap<>();
        for (Draft.Shape s : d.shapes()) {
            for (int i = 0; i < s.size(); i++) {
                edges.merge(Set.of(corner(s, i), corner(s, (i + 1) % s.size())), 1, Integer::sum);
            }
        }
        List<Set<List<Integer>>> open = edges.entrySet().stream().filter(e -> e.getValue() % 2 != 0)
                .map(Map.Entry::getKey).toList();
        assertTrue(open.isEmpty(), open.size() + " open edges of " + edges.size() + ": " + open.stream().limit(5).toList());
    }

    private static void assertMirrored(Draft d, int origin) {
        Set<Set<List<Integer>>> shapes = new HashSet<>();
        Set<Set<List<Integer>>> mirrored = new HashSet<>();
        for (Draft.Shape s : d.shapes()) {
            Set<List<Integer>> here = new HashSet<>(), there = new HashSet<>();
            for (int i = 0; i < s.size(); i++) {
                List<Integer> c = corner(s, i);
                here.add(c);
                there.add(List.of(2 * origin - c.get(0), c.get(1), c.get(2)));
            }
            shapes.add(here);
            mirrored.add(there);
        }
        assertEquals(shapes, mirrored);
    }

    private static List<Integer> corner(Draft.Shape s, int i) {
        return List.of(s.corners()[i * 3], s.corners()[i * 3 + 1], s.corners()[i * 3 + 2]);
    }

    private static void quad(Hull3f h, Point3f a, Point3f b, Point3f c, Point3f d) {
        h.getTriangles().add(new Triangle3f(a, b, c));
        h.getTriangles().add(new Triangle3f(a, c, d));
    }

    /** A closed box, each side cut into n x n squares. */
    private static void box(Hull3f h, float x0, float y0, float z0, float x1, float y1, float z1, int n) {
        float[] lo = {x0, y0, z0}, hi = {x1, y1, z1};
        for (int axis = 0; axis < 3; axis++) {
            for (int side = 0; side < 2; side++) {
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < n; j++) {
                        Point3f[] p = new Point3f[4];
                        for (int k = 0; k < 4; k++) {
                            float[] v = new float[3];
                            int u = i + (k == 1 || k == 2 ? 1 : 0), w = j + (k > 1 ? 1 : 0);
                            v[axis] = side == 0 ? lo[axis] : hi[axis];
                            int a = (axis + 1) % 3, b = (axis + 2) % 3;
                            v[a] = lo[a] + (hi[a] - lo[a]) * u / n;
                            v[b] = lo[b] + (hi[b] - lo[b]) * w / n;
                            p[side == 1 ? k : 3 - k] = new Point3f(v[0], v[1], v[2]);
                        }
                        quad(h, p[0], p[1], p[2], p[3]);
                    }
                }
            }
        }
    }

    private static void sphere(Hull3f h, float x, float y, float z, float r, int n) {
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n / 2; j++) {
                Point3f a = on(x, y, z, r, i, j, n), b = on(x, y, z, r, i + 1, j, n),
                        c = on(x, y, z, r, i + 1, j + 1, n), d = on(x, y, z, r, i, j + 1, n);
                if (j > 0) {
                    h.getTriangles().add(new Triangle3f(a, b, c));
                }
                if (j < n / 2 - 1) {
                    h.getTriangles().add(new Triangle3f(a, c, d));
                }
            }
        }
    }

    private static Point3f on(float x, float y, float z, float r, int i, int j, int n) {
        double lon = 2 * Math.PI * (i % n) / n, lat = Math.PI * j / (n / 2);
        double s = j == 0 || j == n / 2 ? 0 : Math.sin(lat);
        return new Point3f((float) (x + r * s * Math.cos(lon)), (float) (y + r * Math.cos(lat)),
                (float) (z + r * s * Math.sin(lon)));
    }
}
