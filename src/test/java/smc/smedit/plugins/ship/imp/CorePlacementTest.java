package smc.smedit.plugins.ship.imp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

class CorePlacementTest {

    private static final CorePlacement C = CorePlacement.CENTER;

    /** An L: a 9-long bar along X at y=0, plus a 4-tall post at x=0. */
    private static SparseMatrix<Block> ell() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        for (int x = 0; x < 9; x++) {
            g.set(x, 0, 0, new Block((short) 5));
        }
        for (int y = 1; y < 5; y++) {
            g.set(0, y, 0, new Block((short) 5));
        }
        return g;
    }

    @Test
    void centerIsTheBoundingBoxMiddle() {
        assertEquals(new Point3i(4, 2, 0), CorePlacement.locate(ell(), new CorePlacement[] {C, C, C}));
    }

    @Test
    void massLeansTowardTheBlocks() {
        // 13 blocks: x sum 36 -> 2.77 -> 3; y sum 10 -> 0.77 -> 1
        assertEquals(new Point3i(3, 1, 0), CorePlacement.locate(ell(),
                new CorePlacement[] {CorePlacement.MASS, CorePlacement.MASS, C}));
    }

    @Test
    void edgesLandOnTheFirstSolidBlockInward() {
        // Bottom on X center: y=0 is solid at x=4.
        assertEquals(new Point3i(4, 0, 0), CorePlacement.locate(ell(),
                new CorePlacement[] {C, CorePlacement.LOW, C}));
        // Top on X center: column x=4 only has y=0, so it scans down to it.
        assertEquals(new Point3i(4, 0, 0), CorePlacement.locate(ell(),
                new CorePlacement[] {C, CorePlacement.HIGH, C}));
        // Right side at y center (2): only x=0 is solid on that row.
        assertEquals(new Point3i(0, 2, 0), CorePlacement.locate(ell(),
                new CorePlacement[] {CorePlacement.HIGH, C, C}));
    }
}
