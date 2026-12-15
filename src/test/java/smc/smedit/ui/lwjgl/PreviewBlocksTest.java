package smc.smedit.ui.lwjgl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;

/** The drag tools' preview: planned blocks drawn at their real geometry, coloured by kind. */
class PreviewBlocksTest {

    static final short CUBE = 4100, WEDGE = 4101, HALF = 4102;

    @BeforeAll
    static void blocks() {
        BlockTypeColors.BLOCK_STYLE.put(CUBE, 0);
        BlockTypeColors.BLOCK_STYLE.put(WEDGE, ShapeTable.WEDGE);
        BlockTypeColors.BLOCK_STYLE.put(HALF, 0);
        BlockTypeColors.BLOCK_SLAB.put(HALF, 2);
    }

    @AfterAll
    static void forget() {
        for (short id : new short[]{CUBE, WEDGE, HALF}) {
            BlockTypeColors.BLOCK_STYLE.remove(id);
            BlockTypeColors.BLOCK_SLAB.remove(id);
        }
    }

    private static MeshInfo draw(SparseMatrix<Block> blocks) {
        MeshInfo info = new MeshInfo();
        info.verts = new ArrayList<>();
        info.indexes = new ArrayList<>();
        info.colors = new ArrayList<>();
        LWJGLRenderLogic.addPreviewBlocks(info, blocks);
        return info;
    }

    @Test
    void slabsAreDrawnAtTheirThicknessInCyan() {
        SparseMatrix<Block> plan = new SparseMatrix<>();
        Block half = new Block(HALF);
        half.setOrientation((short) ShapeTable.slabOrientation(ShapeTable.TOP)); // lies on the floor, cut on top
        plan.set(0, 0, 0, half);
        MeshInfo info = draw(plan);
        float top = -1;
        for (Point3f v : info.verts) {
            top = Math.max(top, v.y);
        }
        assertEquals(0f, top, 1e-4f, "a half slab's top is halfway up");
        assertTrue(info.colors.get(0).x < 0.5f && info.colors.get(0).z > 0.9f, "cyan");
    }

    @Test
    void wedgesAreDrawnAsWedgesInGreen() {
        SparseMatrix<Block> plan = new SparseMatrix<>();
        Block w = new Block(WEDGE);
        w.setOrientation((short) 0);
        plan.set(0, 0, 0, w);
        MeshInfo info = draw(plan);
        Set<String> corners = new HashSet<>();
        for (Point3f v : info.verts) {
            corners.add(Math.round(v.x * 2) + "," + Math.round(v.y * 2) + "," + Math.round(v.z * 2));
        }
        assertEquals(6, corners.size(), "a wedge has six corners");
        assertTrue(info.colors.get(0).y > 0.9f && info.colors.get(0).x < 0.5f, "green");
    }

    @Test
    void facesBetweenPlannedBlocksAreLeftOut() {
        SparseMatrix<Block> plan = new SparseMatrix<>();
        plan.set(new Point3i(0, 0, 0), new Block(CUBE));
        plan.set(new Point3i(1, 0, 0), new Block(CUBE));
        assertEquals(10 * 4, draw(plan).verts.size(), "two cubes side by side: ten outer faces");
        assertTrue(draw(plan).colors.get(0).x > 0.9f, "yellow");
    }
}
