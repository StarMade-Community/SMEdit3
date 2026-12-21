package smc.smedit.plugins.ship.camo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.SelectionModel;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/** The camo tool on made-up block families, so no StarMade install is needed. */
class CamoTest {

    /** Each family: cube, wedge (+1), inner corner (+2), half slab (+3). */
    private static final short[] FAMILIES = {4100, 4110, 4120};
    /** A block of no camo color. */
    private static final short OTHER = 4130;
    private static final double[] LEVEL = {0, 0, 0};
    private static final double[] SHARES = {0.33, 0.11};

    private final StarMade sm = new StarMade();

    @BeforeAll
    static void families() {
        for (short f : FAMILIES) {
            Map<Integer, Short> variants = new HashMap<>();
            int[] styles = {BlockTypeColors.STYLE_NORMAL, BlockTypeColors.STYLE_WEDGE, BlockTypeColors.STYLE_INNER_CORNER};
            for (int i = 0; i < styles.length; i++) {
                BlockTypeColors.BLOCK_STYLE.put((short) (f + i), styles[i]);
                BlockTypeColors.BLOCK_SHAPE_BASE.put((short) (f + i), f);
                variants.put(styles[i], (short) (f + i));
            }
            BlockTypeColors.BLOCK_SHAPE_VARIANTS.put(f, variants);
            BlockTypeColors.BLOCK_SLAB.put((short) (f + 3), 2);
            BlockTypeColors.BLOCK_SLAB_IDS.put(f, new short[] {(short) (f + 3)});
        }
    }

    @AfterAll
    static void forget() {
        for (short f : FAMILIES) {
            for (short id = f; id < f + 4; id++) {
                BlockTypeColors.BLOCK_STYLE.remove(id);
                BlockTypeColors.BLOCK_SHAPE_BASE.remove(id);
                BlockTypeColors.BLOCK_SLAB.remove(id);
            }
            BlockTypeColors.BLOCK_SHAPE_VARIANTS.remove(f);
            BlockTypeColors.BLOCK_SLAB_IDS.remove(f);
        }
    }

    @AfterEach
    void deselect() {
        sm.getSelection().clear();
    }

    private static class Callback implements IPluginCallback {
        String error;

        @Override
        public void setStatus(String status) {
        }

        @Override
        public void startTask(int size) {
        }

        @Override
        public void workTask(int amnt) {
        }

        @Override
        public void endTask() {
        }

        @Override
        public boolean isPleaseCancel() {
            return false;
        }

        @Override
        public void setErrorTitle(String title) {
        }

        @Override
        public void setError(Throwable t) {
            error = t.toString();
        }

        @Override
        public void setErrorDescription(String desc) {
            error = desc;
        }
    }

    private static CamoParameters params() {
        CamoParameters p = new CamoParameters();
        p.setBackground(FAMILIES[0]);
        p.setColor1(FAMILIES[1]);
        p.setColor2(FAMILIES[2]);
        return p;
    }

    /** A flat hull of every form in turn, all in the background color, with one odd block. */
    private static SparseMatrix<Block> hull() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        for (int x = -20; x < 50; x++) {
            for (int z = -50; z < 80; z++) {
                Block b = new Block((short) (FAMILIES[0] + Math.floorMod(x + z, 4)));
                b.setOrientation((short) Math.floorMod(x * 3 + z, 24));
                g.set(x, 16, z, b);
            }
        }
        g.set(0, 17, 0, new Block(OTHER));
        return g;
    }

    private SparseMatrix<Block> paint(SparseMatrix<Block> g, CamoParameters p) {
        Callback cb = new Callback();
        SparseMatrix<Block> out = new CamoPlugin().modify(g, p, sm, cb);
        assertNull(cb.error);
        return out;
    }

    @Test
    void repaintsKeepingFormsAndOrientations() {
        SparseMatrix<Block> g = hull();
        SparseMatrix<Block> out = paint(g, params());
        assertEquals(g.size(), out.size());
        int[] n = new int[3];
        for (var i = g.iteratorNonNull(); i.hasNext();) {
            Point3i q = i.next();
            Block was = g.get(q);
            Block now = out.get(q);
            if (was.getBlockID() == OTHER) {
                assertSame(was, now, "a block of another color is left alone");
                continue;
            }
            assertEquals(was.getBlockID() % 10, now.getBlockID() % 10, "same form");
            assertEquals(was.getOrientation(), now.getOrientation());
            assertEquals(FAMILIES[0], was.getBlockID() / 10 * 10, "the original grid is not edited: undo needs it");
            n[(now.getBlockID() - FAMILIES[0]) / 10]++;
        }
        assertTrue(n[0] > 0 && n[1] > 0 && n[2] > 0, "all three colors show");
    }

    @Test
    void repaintingWithOtherSettingsIsTheSameAsPaintingFresh() {
        CamoParameters other = params();
        other.setSeed(5);
        other.setTurn(40);
        SparseMatrix<Block> twice = paint(paint(hull(), params()), other);
        SparseMatrix<Block> once = paint(hull(), other);
        for (var i = once.iteratorNonNull(); i.hasNext();) {
            Point3i q = i.next();
            assertEquals(once.get(q).getBlockID(), twice.get(q).getBlockID());
        }
    }

    @Test
    void paintsOnlyTheSelectionWithoutASeam() {
        SparseMatrix<Block> g = hull();
        SparseMatrix<Block> all = paint(g, params());
        List<Point3i> cells = new ArrayList<>();
        for (int x = 0; x < 30; x++) {
            for (int z = 0; z < 60; z++) {
                cells.add(new Point3i(x, 16, z));
            }
        }
        sm.getSelection().setMode(SelectionModel.Mode.BLOCKS);
        sm.getSelection().select(cells);
        SparseMatrix<Block> part = paint(g, params());
        for (var i = g.iteratorNonNull(); i.hasNext();) {
            Point3i q = i.next();
            assertEquals((cells.contains(q) ? all : g).get(q).getBlockID(), part.get(q).getBlockID());
        }
    }

    @Test
    void refusesBadSettings() {
        CamoParameters p = params();
        p.setPercent1(95);
        Callback cb = new Callback();
        assertNull(new CamoPlugin().modify(hull(), p, sm, cb));
        assertNotNull(cb.error);
    }

    @Test
    void colorsTakeAboutTheirShareAtAnyRotation() {
        for (int style : new int[] {CamoPattern.WOODLAND, CamoPattern.DIGITAL, CamoPattern.BANDS}) {
            for (double[] rotation : new double[][] {LEVEL, {90, 0, 0}, {30, 20, -45}}) {
                CamoPattern c = new CamoPattern(style, SHARES, 0.5, 1, rotation, 1, false);
                int[] n = new int[3];
                int total = 0;
                for (int x = -400; x < 400; x += 7) {
                    for (int y = -400; y < 400; y += 7) {
                        for (int z = -400; z < 400; z += 7) {
                            n[c.at(x, y, z)]++;
                            total++;
                        }
                    }
                }
                assertEquals(0.33, n[1] / (double) total, 0.03, "color 1, style " + style);
                assertEquals(0.11, n[2] / (double) total, 0.03, "color 2, style " + style);
            }
        }
    }

    /** Quarter turns land on whole cells, so each can be checked against the unrotated pattern. */
    @Test
    void rotationsGoTheWayTheirDescriptionsSay() {
        CamoPattern plain = new CamoPattern(CamoPattern.WOODLAND, SHARES, 1, 1, LEVEL, 1, false);
        CamoPattern turned = new CamoPattern(CamoPattern.WOODLAND, SHARES, 1, 1, new double[] {90, 0, 0}, 1, false);
        CamoPattern tilted = new CamoPattern(CamoPattern.WOODLAND, SHARES, 1, 1, new double[] {0, 90, 0}, 1, false);
        CamoPattern rolled = new CamoPattern(CamoPattern.WOODLAND, SHARES, 1, 1, new double[] {0, 0, 90}, 1, false);
        for (int i = 0; i < 300; i++) {
            assertEquals(plain.at(0, 0, i), turned.at(i, 0, 0), "front to the right");
            assertEquals(plain.at(0, 0, i), tilted.at(0, i, 0), "front up");
            assertEquals(plain.at(0, i, 0), rolled.at(i, 0, 0), "top to the right");
        }
    }

    @Test
    void mirrorHoldsWhenRotated() {
        CamoPattern c = new CamoPattern(CamoPattern.DIGITAL, SHARES, 1, 1, new double[] {35, 10, 5}, 1, true);
        for (int x = 1; x < 60; x++) {
            for (int z = 0; z < 60; z++) {
                assertEquals(c.at(x, 3, z), c.at(-x, 3, z));
            }
        }
    }

    @Test
    void biggerScaleMakesBiggerPatches() {
        assertTrue(edges(3) < edges(1) / 2, "fewer color changes along the hull");
        assertNotEquals(0, edges(3));
    }

    private static int edges(double scale) {
        CamoPattern c = new CamoPattern(CamoPattern.WOODLAND, SHARES, scale, 1, LEVEL, 1, false);
        int n = 0;
        for (int x = 0; x < 100; x += 5) {
            for (int z = -500; z < 500; z++) {
                n += c.at(x, 0, z) != c.at(x, 0, z + 1) ? 1 : 0;
            }
        }
        return n;
    }
}
