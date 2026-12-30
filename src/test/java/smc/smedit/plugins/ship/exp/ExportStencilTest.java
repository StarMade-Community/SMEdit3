package smc.smedit.plugins.ship.exp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.ship.logic.ImageStencilLogic;
import smc.smedit.ship.logic.StencilFile;
import smc.smedit.ui.act.plugin.DescribedBeanInfo;

class ExportStencilTest {

    private static BufferedImage crest() {
        BufferedImage im = new BufferedImage(600, 400, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setColor(new Color(0, 140, 0));
        g.fillOval(20, 20, 560, 360);
        g.setColor(new Color(228, 200, 0));
        g.fillRect(200, 100, 150, 90);
        g.dispose();
        return im;
    }

    /** What the opaque shapes of the designs paint, as colours, in a picture of the result's size. */
    private static int[] painted(ImageStencilLogic.Result r) {
        int[] out = new int[r.width() * r.height()];
        for (StencilFile d : r.designs()) {
            int dx = (d.width() - r.width()) / 2, dy = (d.height() - r.height()) / 2;
            for (StencilFile.Shape s : d.shapes()) {
                assertTrue(s.x() >= 0 && s.y() >= 0 && s.x() + s.w() <= d.width() && s.y() + s.h() <= d.height());
                if (s.cut() || (s.rgba() & 0xFF) != 0xFF) {
                    continue;
                }
                for (int y = s.y() - dy; y < s.y() - dy + s.h(); y++) {
                    Arrays.fill(out, y * r.width() + s.x() - dx, y * r.width() + s.x() - dx + s.w(), s.rgba() >>> 8 | 0xFF000000);
                }
            }
        }
        return out;
    }

    private static int[] expected(ImageStencilLogic.Result r) {
        return Arrays.stream(r.cells()).map(c -> c < 0 ? 0 : 0xFF000000 | r.palette()[c]).toArray();
    }

    @Test
    void oneStencilComesCloseToThePicture() {
        ImageStencilLogic.Result r = ImageStencilLogic.single(crest(), 256, 6, false, 40);
        assertEquals(1, r.designs().size());
        assertEquals(2, r.palette().length);
        assertEquals(256, r.width());
        assertTrue(r.designs().getFirst().shapes().size() <= StencilFile.MAX_SHAPES);
        assertTrue(r.accuracy() > 0.97, "accuracy " + r.accuracy());
        assertArrayEquals(expected(r), painted(r));
    }

    @Test
    void aSetPaintsThePictureExactly() {
        ImageStencilLogic.Result r = ImageStencilLogic.set(crest(), 200, 6, false, 40);
        assertTrue(r.designs().size() > 1);
        assertArrayEquals(expected(r), painted(r));
    }

    @Test
    void anEmptyPictureIsRefused() {
        BufferedImage blank = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
        assertThrows(IllegalArgumentException.class, () -> ImageStencilLogic.single(blank, 64, 6, false, 40));
    }

    /** Bytes the game's own StencilClipboard.encode gives for this design. */
    @Test
    void writesTheGamesFormat() {
        StencilFile f = new StencilFile(32, 16, List.of(
                new StencilFile.Shape("starmade~square", 1, 2, 30, 4, false, 0x008C00FF, 40, 16),
                new StencilFile.Shape("starmade~star", 0, 0, 32, 16, true, 0xFFFFFFFF, 128, 1)));
        assertEquals(GAME, HexFormat.of().formatHex(f.encode()));
    }

    private static final String GAME = "534d535401000100010001002000100002000f737461726d6164657e73717561726500010002001e00045803001000008c00ff28000d737461726d6164657e7374617200000000002000100c03000100";

    @Test
    void savingNeverReplacesUnasked(@TempDir File dir) throws IOException {
        ImageStencilLogic.Result r = ImageStencilLogic.set(crest(), 64, 6, false, 40);
        List<File> files = ExportStencilPlugin.save(r, dir, "crest", true, false);
        assertEquals("crest 01.smstencil", files.getFirst().getName());
        assertThrows(IOException.class, () -> ExportStencilPlugin.save(r, dir, "crest", true, false));
        ExportStencilPlugin.save(r, dir, "crest", true, true);
        assertEquals(files.size(), dir.list().length);
    }

    @Test
    void theNameComesFromThePicture() throws IOException {
        ExportStencilParameters p = new ExportStencilParameters();
        p.setFile("/x/My crest (v2).png");
        assertEquals("My crest _v2_", ExportStencilPlugin.name(p));
        p.setName("a/b");
        assertThrows(IOException.class, () -> ExportStencilPlugin.name(p));
    }

    @Test
    void theFormAsksForThePictureFirst() {
        assertEquals(List.of("file", "name", "detail", "size", "colors", "dropBackground", "gloss", "replace"),
                new DescribedBeanInfo(new ExportStencilParameters()).getOrderedProps().stream().map(d -> d.getName()).toList());
    }
}
