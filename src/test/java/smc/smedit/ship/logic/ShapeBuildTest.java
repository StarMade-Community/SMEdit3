package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ship.shape.SlopeShapes;

/** The Line, Box and Sphere tools' slab and slope modes (ported from StarMade's build mode handlers). */
class ShapeBuildTest {

    private static final Vector3f UP = new Vector3f(0, 1, 0);

    @Test
    void gapsAreFilledUnderTheLine() {
        List<int[]> path = ShapeBuild.fillDiagonalGaps(List.of(new int[]{0, 0, 0}, new int[]{1, 1, 0}, new int[]{2, 2, 1}), List.of(UP));
        for (int i = 1; i < path.size(); i++) {
            int[] a = path.get(i - 1), b = path.get(i);
            assertEquals(1, Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]), "face-connected");
        }
        // the step goes along first, then up: the fill sits under the ramp
        assertEquals(List.of(1, 0, 0), List.of(path.get(1)[0], path.get(1)[1], path.get(1)[2]));
    }

    @Test
    void diagonalsAreThoseOverTwentyTwoAndAHalfDegrees() {
        assertFalse(ShapeBuild.isDiagonal(new Vector3f(1, 0.4f, 0)));
        assertTrue(ShapeBuild.isDiagonal(new Vector3f(1, 0.42f, 0)));
        assertTrue(ShapeBuild.isDiagonal(new Vector3f(1, 1, 1)));
    }

    @Test
    void outwardIsSquareToTheLine() {
        Vector3f n = ShapeBuild.lineOutward(new Vector3f(4, 4, 0), UP);
        assertEquals(0, n.dot(new Vector3f(1, 1, 0)), 1e-5f);
        assertTrue(n.y > 0);
        // along the side itself: any perpendicular
        n = ShapeBuild.lineOutward(new Vector3f(0, 5, 0), UP);
        assertEquals(0, n.y, 1e-5f);
        assertTrue(n.lengthSquared() > 0.5f);
    }

    /** A 1 in 4 ramp in quarter steps: each column's top is a slab of the ramp's height there, smoothing the top. */
    @Test
    void aShallowRampIsSmoothedWithQuarterSlabs() {
        Map<Long, Integer> cells = ShapeBuild.slabLine(new int[]{0, 0, 0}, new int[]{8, 2, 0}, UP, 0, 1, true, false, null);
        Map<Integer, Integer> slabsByQuarters = new HashMap<>();
        for (Map.Entry<Long, Integer> e : cells.entrySet()) {
            int q = ShapeBuild.quarters(e.getValue());
            slabsByQuarters.merge(q, 1, Integer::sum);
            if (q < 4) {
                assertEquals(ShapeTable.TOP, ShapeBuild.slabFace(e.getValue()), "slabs smooth the top");
            }
        }
        assertTrue(slabsByQuarters.getOrDefault(1, 0) > 0, "quarter slabs " + slabsByQuarters);
        assertTrue(slabsByQuarters.getOrDefault(2, 0) > 0, "half slabs " + slabsByQuarters);
        assertTrue(slabsByQuarters.getOrDefault(3, 0) > 0, "three-quarter slabs " + slabsByQuarters);
        // half steps only give halves
        Map<Long, Integer> halves = ShapeBuild.slabLine(new int[]{0, 0, 0}, new int[]{8, 2, 0}, UP, 0, 2, true, false, null);
        for (int v : halves.values()) {
            assertTrue(ShapeBuild.quarters(v) == 2 || ShapeBuild.quarters(v) == 4, "quarters " + ShapeBuild.quarters(v));
        }
        // the flat line is whole blocks
        for (int v : ShapeBuild.slabLine(new int[]{0, 0, 0}, new int[]{8, 0, 0}, UP, 0, 1, true, false, null).values()) {
            assertEquals(4, ShapeBuild.quarters(v));
        }
    }

    /** A thick 45 degree line with slope mode: whole steps cut back to wedges on its top and underside, no slabs. */
    @Test
    void aFortyFiveDegreeLineWithSlopesIsWedges() {
        Map<Long, Integer> cells = ShapeBuild.slabLine(new int[]{0, 0, 0}, new int[]{6, 6, 0}, UP, 1, 1, true, true, null);
        int wedges = 0;
        for (int v : cells.values()) {
            assertEquals(4, ShapeBuild.quarters(v));
            int shape = ShapeBuild.shape(v);
            if (shape >= 0 && SlopeShapes.styleId(shape) == ShapeTable.WEDGE) {
                wedges++;
                Vector3f n = SlopeShapes.normal(shape);
                assertEquals(0, n.dot(new Vector3f(1, 1, 0)), 1e-4f, "square to the line, top or underside " + n);
            }
        }
        assertTrue(wedges >= 5, "wedges " + wedges);
    }

    /** A sloped sphere: its surface shaped, its inside whole; a box keeps its square edges. */
    @Test
    void spheresRoundAndBoxesStaySquare() {
        Set<Long> ball = ShapeBuild.ellipsoidCells(new int[]{-6, -6, -6}, new int[]{6, 6, 6}, false);
        Map<Long, Integer> sloped = ShapeBuild.sloped((Set<Long>) ball, null, null);
        long shaped = sloped.values().stream().filter(v -> ShapeBuild.shape(v) >= 0).count();
        assertTrue(shaped > 50, "shaped " + shaped);
        assertEquals(-1, ShapeBuild.shape(sloped.get(SlopeShapes.key(0, 0, 0))));
        Set<Long> box = ShapeBuild.boxCells(new int[]{0, 0, 0}, new int[]{5, 3, 4}, false);
        assertTrue(ShapeBuild.sloped(box, SlopeShapes.ANY, null).values().stream().allMatch(v -> ShapeBuild.shape(v) < 0));
        assertEquals(6 * 4 * 5 - 4 * 2 * 3, ShapeBuild.boxCells(new int[]{0, 0, 0}, new int[]{5, 3, 4}, true).size());
    }

    @Test
    void slabValuesBecomeTheFamilysSlabsCutOnTheirFace() {
        // using SmoothSlopeTest's made-up family has no slabs: a slab value falls back to the whole block
        assertEquals(4000, ShapeBuild.blockFor((short) 4000, 2 | ShapeTable.TOP << 4).getBlockID());
    }
}
