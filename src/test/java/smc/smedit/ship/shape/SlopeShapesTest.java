package smc.smedit.ship.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

/**
 * Slope mode's shape choice, ported from StarMade's {@code SlopeShapesTests}: the corner table, and what it picks on
 * staircases, box edges and corners, diagonal facets and one-cell-thick lines. (The game's check of the table's normals
 * against its engine's declared slopes needs the engine, so it is left out; {@link ShapeTableTest} ties the corner sets
 * to the game's instead.)
 */
class SlopeShapesTest {

    private static final float EPS = 1e-4f;

    @Test
    void everyShapeHasItsOwnCorners() {
        Set<Integer> seen = new HashSet<>();
        for (int style : SlopeShapes.STYLES) {
            int corners = style == ShapeTable.WEDGE ? 6 : style == ShapeTable.CORNER ? 5 : style == ShapeTable.TETRA ? 4 : 7;
            for (int o = 0; o < ShapeTable.orientations(style); o++) {
                int shape = SlopeShapes.pack(style, o);
                int mask = SlopeShapes.cornerMask(shape);
                assertEquals(corners, Integer.bitCount(mask), style + " " + o);
                assertTrue(seen.add(mask), style + " " + o + " shares its corners");
                assertEquals(shape, SlopeShapes.shapeWithCorners(mask));
            }
        }
        assertEquals(-1, SlopeShapes.shapeWithCorners(0xFF));
        assertEquals(-1, SlopeShapes.shapeWithCorners(0x0F)); // half a cube is no shape
    }

    @Test
    void hullEdgeCounts() {
        assertEquals(9, edgeCount(ShapeTable.WEDGE));
        assertEquals(8, edgeCount(ShapeTable.CORNER));
        assertEquals(6, edgeCount(ShapeTable.TETRA));
        assertEquals(12, edgeCount(ShapeTable.HEPTA));
    }

    @Test
    void aFortyFiveDegreeStaircaseGetsWedges() {
        assertFaces(ShapeTable.WEDGE, 1, 1, 0, SlopeShapes.shapeAt((x, y, z) -> x + y <= 0, 0, 0, 0));
        assertFaces(ShapeTable.WEDGE, -1, 0, 1, SlopeShapes.shapeAt((x, y, z) -> z - x <= 0, 0, 5, 0));
    }

    @Test
    void boxesKeepFacesEdgesAndCorners() {
        assertEquals(-1, SlopeShapes.shapeAt((x, y, z) -> y <= 0, 0, 0, 0));
        assertEquals(-1, SlopeShapes.shapeAt((x, y, z) -> y <= 0, 3, -2, 1)); // buried
        assertEquals(-1, SlopeShapes.shapeAt((x, y, z) -> x <= 0 && y <= 0, 0, 0, 0), "edge");
        assertEquals(-1, SlopeShapes.shapeAt((x, y, z) -> x <= 0 && y <= 0 && z <= 0, 0, 0, 0), "corner");
    }

    /** Where steps in two directions meet on a terraced surface, the outer corner gets a tetra and the inner a hepta. */
    @Test
    void terraceCornersGetTetrasAndHeptas() {
        for (int thick = 1; thick <= 3; thick++) {
            int t = thick;
            SlopeShapes.Solid outer = (x, y, z) -> {
                int h = x <= 0 && z <= 0 ? 1 : 0;
                return Math.abs(x) <= 4 && Math.abs(z) <= 4 && y <= h && y > h - t;
            };
            assertFaces(ShapeTable.TETRA, 1, 1, 1, SlopeShapes.shapeAt(outer, 0, 1, 0));
            assertFaces(ShapeTable.WEDGE, 1, 1, 0, SlopeShapes.shapeAt(outer, 0, 1, -2));
            SlopeShapes.Solid inner = (x, y, z) -> {
                int h = x <= 0 || z <= 0 ? 1 : 0;
                return Math.abs(x) <= 4 && Math.abs(z) <= 4 && y <= h && y > h - t;
            };
            assertFaces(ShapeTable.HEPTA, 1, 1, 1, SlopeShapes.shapeAt(inner, 0, 1, 0));
        }
    }

    @Test
    void aThreeWayDiagonalGetsHeptasOnTheSurface() {
        assertFaces(ShapeTable.HEPTA, 1, 1, 1, SlopeShapes.shapeAt((x, y, z) -> x + y + z <= 0, 0, 0, 0));
        assertFaces(ShapeTable.HEPTA, -1, 1, -1, SlopeShapes.shapeAt((x, y, z) -> -x + y - z <= 0, 1, 2, 1));
    }

    /** A one-cell-thick diagonal line, read as a slice (the build tools' flattening): a 45 degree band. */
    @Test
    void aThinDiagonalLineBecomesABand() {
        Set<Long> line = new HashSet<>();
        int[][] cells = {{0, 0}, {1, 0}, {1, 1}, {2, 1}, {2, 2}, {3, 2}, {3, 3}};
        for (int[] c : cells) {
            line.add(key(c[0], c[1]));
        }
        SlopeShapes.Solid slice = (x, y, z) -> line.contains(key(x, y));
        assertFaces(ShapeTable.WEDGE, 1, -1, 0, SlopeShapes.shapeAt(slice, 1, 0, 0));
        assertFaces(ShapeTable.WEDGE, -1, 1, 0, SlopeShapes.shapeAt(slice, 2, 2, 0));
        // a straight thin line stays square
        assertEquals(-1, SlopeShapes.shapeAt((x, y, z) -> y == 0, 4, 0, 0));
    }

    @Test
    void sweptBoxesOnlyRoundTheirSteppedSides() {
        Vector3f up45 = unit(-1, 1, 0), down45 = unit(1, -1, 0), edge = unit(0, 1, 1);
        SlopeShapes.Gate straight = SlopeShapes.sweptBox(new Vector3f(5, 0, 0));
        assertFalse(straight.allows(0, 0, 0, edge));
        assertFalse(straight.allows(0, 0, 0, up45));
        SlopeShapes.Gate diagonal = SlopeShapes.sweptBox(new Vector3f(4, 4, 0));
        assertTrue(diagonal.allows(0, 0, 0, up45));
        assertTrue(diagonal.allows(0, 0, 0, down45));
        assertFalse(diagonal.allows(0, 0, 0, unit(1, 1, 1)));
        assertFalse(SlopeShapes.sweptBox(new Vector3f()).allows(0, 0, 0, up45));
    }

    /** Where only a square-based corner fits, the tetra inside it goes instead: no corner is ever placed. */
    @Test
    void cornersBecomeTheirTetras() {
        SlopeShapes.Solid pyramid = (x, y, z) -> y <= -Math.max(Math.abs(x), Math.abs(z));
        int tetras = 0;
        for (int x = -4; x <= 4; x++) {
            for (int y = -4; y <= 0; y++) {
                for (int z = -4; z <= 4; z++) {
                    if (pyramid.at(x, y, z)) {
                        int shape = SlopeShapes.shapeAt(pyramid, x, y, z);
                        assertTrue(shape < 0 || SlopeShapes.styleId(shape) != ShapeTable.CORNER, x + "," + y + "," + z);
                        tetras += shape >= 0 && SlopeShapes.styleId(shape) == ShapeTable.TETRA ? 1 : 0;
                    }
                }
            }
        }
        assertTrue(tetras > 0, "tetras on the hips (stepped, so terrace corners)");
        Random random = new Random(7);
        for (int i = 0; i < 20000; i++) {
            int bits = random.nextInt();
            SlopeShapes.Solid around = (x, y, z) -> x == 0 && y == 0 && z == 0 || Math.abs(x) <= 1 && Math.abs(y) <= 1 && Math.abs(z) <= 1
                    && (bits >>> ((x + 1) * 9 + (y + 1) * 3 + z + 1) % 32 & 1) != 0;
            int shape = SlopeShapes.shapeAt(around, 0, 0, 0);
            assertTrue(shape < 0 || SlopeShapes.styleId(shape) != ShapeTable.CORNER);
        }
    }

    /** A cylinder's rim stays square: nothing on its cap chamfers the rim, though its side is still rounded. */
    @Test
    void cylinderRimsStaySquare() {
        int r = 8, top = 5;
        SlopeShapes.Solid cylinder = (x, y, z) -> {
            float dx = (x - r) / (r + 0.5f), dy = (y - r) / (r + 0.5f);
            return z >= 0 && z <= top && x >= 0 && y >= 0 && x <= 2 * r && y <= 2 * r && dx * dx + dy * dy <= 1;
        };
        int side = 0;
        for (int x = 0; x <= 2 * r; x++) {
            for (int y = 0; y <= 2 * r; y++) {
                int shape = cylinder.at(x, y, top) ? SlopeShapes.shapeAt(cylinder, x, y, top) : -1;
                if (shape >= 0 && SlopeShapes.styleId(shape) != ShapeTable.HEPTA) {
                    assertEquals(0, SlopeShapes.normal(shape).z, 1e-3f, x + "," + y + " leans onto the cap");
                    side++;
                }
            }
        }
        assertTrue(side > 0, "side rounded");
    }

    /** A cell whose inside corners match no shape still gets the nearest one rather than staying a full block. */
    @Test
    void nearMissesGetTheNearestShape() {
        int rx = 10, ry = 6, rz = 8;
        SlopeShapes.Solid egg = (x, y, z) -> {
            float dx = (x - rx) / (rx + 0.5f), dy = (y - ry) / (ry + 0.5f), dz = (z - rz) / (rz + 0.5f);
            return dx * dx + dy * dy + dz * dz <= 1;
        };
        int shape = SlopeShapes.shapeAt(egg, 6, 0, 8);
        assertTrue(shape >= 0, "stays full");
        assertTrue(SlopeShapes.normal(shape).y < 0, "cuts the underside");
    }

    /** A three-way facet is closed by tetras in the empty cells just outside it, between the heptas on it. */
    @Test
    void threeWayFacetsAreClosedByTetrasOutside() {
        SlopeShapes.Solid facet = (x, y, z) -> x + y + z <= 0 && Math.abs(x) <= 6 && Math.abs(y) <= 6 && Math.abs(z) <= 6;
        assertFaces(ShapeTable.TETRA, 1, 1, 1, SlopeShapes.fillAt(facet, 1, 0, 0));
        assertFaces(ShapeTable.TETRA, 1, 1, 1, SlopeShapes.fillAt(facet, 0, 1, 0));
        // nothing two steps out, and nothing beside a staircase or a flat face
        assertEquals(-1, SlopeShapes.fillAt(facet, 1, 1, 0));
        assertEquals(-1, SlopeShapes.fillAt((x, y, z) -> x + y <= 0, 1, 0, 0));
        assertEquals(-1, SlopeShapes.fillAt((x, y, z) -> y <= 0, 0, 1, 0));
    }

    /** Where a facet's voxels bulge a layer out, the cell under the bulge is cut to the facet's plane too. */
    @Test
    void cellsUnderAFacetBulgeAreCut() {
        SlopeShapes.Solid bulge = (x, y, z) -> (x + y + z <= 0 || x + y + z == 1 && Math.max(x, Math.max(y, z)) == 1
                && Math.min(x, Math.min(y, z)) == 0) && Math.abs(x) <= 6 && Math.abs(y) <= 6 && Math.abs(z) <= 6;
        assertFaces(ShapeTable.TETRA, 1, 1, 1, SlopeShapes.shapeAt(bulge, 1, 0, 0));
        assertFaces(ShapeTable.HEPTA, 1, 1, 1, SlopeShapes.shapeAt(bulge, 0, 0, 0));
    }

    /**
     * A wide brush swept up a rounded path: the gate allows the stair wedges though the path's block positions jump
     * between flat and steep, and where a step meets the brush's side, the side cell read as a slice across the brush
     * gets the same wedge as the cells in from it.
     */
    @Test
    void curveRibbonsSlopeTheirStepsToTheirSides() {
        Set<Long> cells = new HashSet<>();
        List<Vector3f> path = new ArrayList<>();
        for (int i = 0; i <= 160; i++) {
            float t = i / 160f;
            int x = Math.round(40 * t), y = Math.round(16 * t * t + 12 * t);
            path.add(new Vector3f(x, y, 0));
            cells.add(key(x, y));
        }
        SlopeShapes.Solid ribbon = (x, y, z) -> z >= -6 && z < 6 && cells.contains(key(x, y));
        SlopeShapes.Gate gate = SlopeShapes.sweptPath(path);
        int wedges = 0;
        for (long k : cells) {
            int x = (int) (k >> 32), y = (int) k;
            int centre = SlopeShapes.shapeAt(ribbon, x, y, 0);
            if (centre < 0) {
                continue;
            }
            assertTrue(gate.allows(x, y, 0, SlopeShapes.normal(centre)), x + "," + y + " allowed");
            int side = SlopeShapes.shapeAt(ribbon, x, y, -6);
            if (side >= 0 && !gate.allows(x, y, -6, SlopeShapes.normal(side))) {
                assertEquals(centre, SlopeShapes.sliceAt(ribbon, x, y, -6, 2), x + "," + y + " side");
            }
            wedges++;
        }
        assertTrue(wedges > 20, "steps sloped: " + wedges);
    }

    /** A dome on a flat base: its stepped corners get tetras rather than staying cubes, and nothing hangs under the base. */
    @Test
    void domesRoundTheirCornersAndKeepTheirBase() {
        int r = 14;
        SlopeShapes.Solid dome = (x, y, z) -> y >= 0 && x * x + y * y + z * z <= (r + 0.5f) * (r + 0.5f);
        assertFaces(ShapeTable.TETRA, -1, 1, -1, SlopeShapes.shapeAt(dome, -10, 3, -10));
        for (int x = -r - 1; x <= r + 1; x++) {
            for (int z = -r - 1; z <= r + 1; z++) {
                assertEquals(-1, SlopeShapes.fillAt(dome, x, -1, z), x + ",-1," + z);
                for (int y = 0; y <= r; y++) {
                    if (!dome.at(x, y, z) && SlopeShapes.fillAt(dome, x, y, z) >= 0) {
                        assertTrue(SlopeShapes.normal(SlopeShapes.fillAt(dome, x, y, z)).y > 0, x + "," + y + "," + z + " points up");
                    }
                }
            }
        }
    }

    /** Where a dome is cut off flat, the cut's own corners stay square and no cell along it stays a cube sticking out. */
    @Test
    void flatCutsKeepTheirCorners() {
        int r = 14;
        SlopeShapes.Solid cut = (x, y, z) -> y >= 0 && x <= 3 && z >= -6 && x * x + y * y + z * z <= (r + 0.5f) * (r + 0.5f);
        int[][] sides = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        int cubes = 0;
        for (int x = -r; x <= 3; x++) {
            for (int y = 1; y <= r; y++) {
                for (int z = -6; z <= r; z++) {
                    if (!cut.at(x, y, z) || SlopeShapes.shapeAt(cut, x, y, z) >= 0) {
                        continue;
                    }
                    int open = 0;
                    for (int[] d : sides) {
                        open += cut.at(x + d[0], y + d[1], z + d[2]) ? 0 : 1;
                    }
                    cubes += open >= 3 ? 1 : 0;
                }
            }
        }
        assertEquals(1, cubes, "cubes sticking out above the base"); // the corner where both cuts meet the top
        assertEquals(-1, SlopeShapes.shapeAt(cut, 3, 0, -6), "corner of the two cuts");
    }

    /** {@link SlopeShapes#plan} on a filled sphere: its surface is shaped, its inside left whole, and keys round-trip. */
    @Test
    void planShapesASpheresSurface() {
        int r = 6;
        Set<Long> cells = new HashSet<>();
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + y * y + z * z <= (r + 0.5f) * (r + 0.5f)) {
                        cells.add(SlopeShapes.key(x, y, z));
                    }
                }
            }
        }
        Map<Long, Integer> shapes = SlopeShapes.plan(cells, cells, (x, y, z) -> cells.contains(SlopeShapes.key(x, y, z)), null);
        assertTrue(shapes.size() > 50, "shaped " + shapes.size());
        assertFalse(shapes.containsKey(SlopeShapes.key(0, 0, 0)));
        for (long k : shapes.keySet()) {
            int x = SlopeShapes.keyX(k), y = SlopeShapes.keyY(k), z = SlopeShapes.keyZ(k);
            assertEquals(k, SlopeShapes.key(x, y, z));
            assertTrue(x * x + y * y + z * z >= (r - 2) * (r - 2), "inside cell " + x + "," + y + "," + z);
        }
        assertEquals(-5, SlopeShapes.keyX(SlopeShapes.key(-5, 7, -1_000_000)));
        assertEquals(-1_000_000, SlopeShapes.keyZ(SlopeShapes.key(-5, 7, -1_000_000)));
    }

    private static int edgeCount(int style) {
        return SlopeShapes.edges(SlopeShapes.pack(style, 0)).length / 6;
    }

    private static long key(int x, int y) {
        return (long) x << 32 | y & 0xFFFFFFFFL;
    }

    private static Vector3f unit(float x, float y, float z) {
        return new Vector3f(x, y, z).normalize();
    }

    private static void assertFaces(int style, float x, float y, float z, int shape) {
        assertTrue(shape >= 0, "no shape");
        assertEquals(style, SlopeShapes.styleId(shape));
        Vector3f n = SlopeShapes.normal(shape);
        assertTrue(n.dot(unit(x, y, z)) > 1 - EPS, "faces " + n);
    }
}
