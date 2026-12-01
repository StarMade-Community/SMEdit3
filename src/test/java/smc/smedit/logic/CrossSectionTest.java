package smc.smedit.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;

/** Cross-section filtering in {@link LayerModel} and slice export in {@link SliceExport}. */
class CrossSectionTest {

    /** A 3×3×3 cube of hull. */
    private static SparseMatrix<Block> cube() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        for (int x = 0; x < 3; x++) {
            for (int y = 0; y < 3; y++) {
                for (int z = 0; z < 3; z++) {
                    g.set(x, y, z, new Block((short) 5));
                }
            }
        }
        return g;
    }

    @Test
    void sectionKeepsOnlyTheSlab() {
        LayerModel m = new LayerModel();
        SparseMatrix<Block> g = cube();
        assertSame(g, m.applyVisibility(g), "no section, nothing hidden: grid untouched");

        m.setSection(1, 2, 1); // Y 1..2, bounds given reversed
        assertTrue(m.inSection(0, 1, 0));
        assertFalse(m.inSection(0, 0, 0));
        SparseMatrix<Block> out = m.applyVisibility(g);
        assertEquals(18, out.size());

        m.setSection(-1, 0, 0);
        assertSame(g, m.applyVisibility(g), "section off again");
    }

    @Test
    void exportsOneImagePerLayer(@TempDir Path dir) throws Exception {
        SparseMatrix<Block> g = cube();
        g.set(0, 0, 0, null); // a hole in the Z=0 slice
        int n = SliceExport.write(g, 2, 0, 2, dir.toFile(), "ship", 2);
        assertEquals(3, n);
        BufferedImage z0 = ImageIO.read(new File(dir.toFile(), "ship_Z0.png"));
        assertEquals(6, z0.getWidth());
        assertEquals(6, z0.getHeight());
        // (0,0) is bottom-left in the image, so it's the bottom-left pixel that's empty.
        assertEquals(0, z0.getRGB(0, 5) >>> 24);
        assertNotEquals(0, z0.getRGB(5, 0) >>> 24);
    }
}
