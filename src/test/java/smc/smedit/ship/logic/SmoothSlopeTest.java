package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import smc.smedit.data.RenderTile;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/** Both smoothing methods on a made-up block family (a cube with every shape), so no StarMade install is needed. */
class SmoothSlopeTest {

    static final short CUBE = 4000, WEDGE = 4001, CORNER = 4002, TETRA = 4003, HEPTA = 4004, INNER = 4005;
    /** A cube with no shapes: smoothing leaves it alone. */
    static final short PLAIN = 4010;

    @BeforeAll
    static void family() {
        short[] ids = {CUBE, WEDGE, CORNER, TETRA, HEPTA, INNER};
        int[] styles = {0, ShapeTable.WEDGE, ShapeTable.CORNER, ShapeTable.TETRA, ShapeTable.HEPTA, ShapeTable.INNER_CORNER};
        Map<Integer, Short> variants = new HashMap<>();
        for (int i = 0; i < ids.length; i++) {
            BlockTypeColors.BLOCK_STYLE.put(ids[i], styles[i]);
            BlockTypeColors.BLOCK_SHAPE_BASE.put(ids[i], CUBE);
            variants.put(styles[i], ids[i]);
        }
        BlockTypeColors.BLOCK_SHAPE_VARIANTS.put(CUBE, variants);
        BlockTypeColors.BLOCK_STYLE.put(PLAIN, 0);
    }

    @AfterAll
    static void forget() {
        for (short id : new short[]{CUBE, WEDGE, CORNER, TETRA, HEPTA, INNER, PLAIN}) {
            BlockTypeColors.BLOCK_STYLE.remove(id);
            BlockTypeColors.BLOCK_SHAPE_BASE.remove(id);
        }
        BlockTypeColors.BLOCK_SHAPE_VARIANTS.remove(CUBE);
    }

    /** The gap between neighbours on -x and -z gets the -x/-z wedge, byte 9 (SMEdit used to write 13, which is byte 1). */
    @Test
    void classicSmoothingWritesTheGamesWedgeBytes() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(-1, 0, 0, new Block(CUBE));
        grid.set(0, 0, -1, new Block(CUBE));
        boolean[] edges = new boolean[6];
        edges[RenderTile.XM] = true;
        edges[RenderTile.ZM] = true;
        Block b = SmoothLogic.doWedge(grid, new Point3i(0, 0, 0), edges);
        assertNotNull(b);
        assertEquals(WEDGE, b.getBlockID());
        assertEquals(9, b.getOrientation());
        // and -x/-y is byte 3, as before
        edges[RenderTile.ZM] = false;
        edges[RenderTile.YM] = true;
        grid.set(0, -1, 0, new Block(CUBE));
        assertEquals(3, SmoothLogic.doWedge(grid, new Point3i(0, 0, 0), edges).getOrientation());
    }

    @Test
    void classicSmoothingSkipsFamiliesWithoutShapes() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(-1, 0, 0, new Block(PLAIN));
        grid.set(0, -1, 0, new Block(PLAIN));
        boolean[] edges = new boolean[6];
        edges[RenderTile.XM] = true;
        edges[RenderTile.YM] = true;
        assertNull(SmoothLogic.doWedge(grid, new Point3i(0, 0, 0), edges));
    }

    /** A 45 degree staircase, sloped: its step cells become wedges whose slopes run through them, facing up and out. */
    @Test
    void slopingAStaircaseGivesWedges() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        for (int x = -6; x <= 6; x++) {
            for (int y = -8; y <= -x; y++) {
                for (int z = -3; z <= 3; z++) {
                    grid.set(x, y, z, new Block(CUBE));
                }
            }
        }
        int changed = SlopeLogic.slope(grid, SmoothLogic.EVERYWHERE, null, null);
        assertTrue(changed > 0);
        Block step = grid.get(0, 0, 0);
        assertEquals(WEDGE, step.getBlockID());
        float[] n = ShapeTable.normal(ShapeTable.WEDGE, step.getOrientation());
        assertEquals(1, n[0] * Math.sqrt(.5) + n[1] * Math.sqrt(.5), 1e-4);
        // the buried inside stays whole
        assertEquals(CUBE, grid.get(-4, 0, 0).getBlockID());
    }

    @Test
    void slopingLeavesBlocksWithoutShapesAlone() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        for (int x = -4; x <= 4; x++) {
            for (int y = -6; y <= -x; y++) {
                grid.set(x, y, 0, new Block(PLAIN));
                grid.set(x, y, 1, new Block(PLAIN));
            }
        }
        assertEquals(0, SlopeLogic.slope(grid, SmoothLogic.EVERYWHERE, null, null));
    }
}
