package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

class SaveFormatTest {

    private static Block block(int id) {
        Block b = new Block();
        b.setBlockID((short) id);
        b.setHitPoints((short) 100);
        b.setOrientation((short) 3);
        b.setActive(true);
        return b;
    }

    private static void jar(File dir, String... entries) throws IOException {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(dir, "StarMade.jar")))) {
            for (String e : entries) {
                z.putNextEntry(new ZipEntry(e));
                z.closeEntry();
            }
        }
    }

    @Test
    void installedVersionComesFromTheGameJar(@TempDir Path tmp) throws IOException {
        File none = tmp.resolve("none").toFile();
        File old = tmp.resolve("old").toFile();
        File cur = tmp.resolve("cur").toFile();
        old.mkdirs();
        cur.mkdirs();
        jar(old, "org/schema/game/common/data/world/SegmentDataIntArray.class");
        jar(cur, SaveFormat.SEGMENT_4BYTE);
        assertEquals(Smd3Logic.VERSION, SaveFormat.installedVersion(none));
        assertEquals(Smd3Logic.VERSION_6, SaveFormat.installedVersion(old));
        assertEquals(Smd3Logic.VERSION, SaveFormat.installedVersion(cur));
        assertEquals(TemplateLogic.VERSION_3BYTE, SaveFormat.templateVersion(Smd3Logic.VERSION_6));
    }

    @Test
    void unsupportedFindsTooLargeAndUnknownIdsAndWithoutStripsThem() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, block(5));
        grid.set(1, 0, 0, block(3000)); // > 11 bits
        grid.set(2, 0, 0, block(77));   // not "installed"
        grid.set(3, 0, 0, block(77));
        assertEquals(Map.of((short) 3000, 1), SaveFormat.unsupported(grid, Smd3Logic.VERSION_6, null));
        assertTrue(SaveFormat.unsupported(grid, Smd3Logic.VERSION, null).isEmpty());
        Map<Short, Integer> bad = SaveFormat.unsupported(grid, Smd3Logic.VERSION_6, Set.of((short) 5, (short) 3000));
        assertEquals(Map.of((short) 3000, 1, (short) 77, 2), bad);
        assertTrue(SaveFormat.anyTooLarge(bad, Smd3Logic.VERSION_6));

        SparseMatrix<Block> kept = SaveFormat.without(grid, bad.keySet());
        assertEquals(1, kept.size());
        assertEquals(4, grid.size(), "the original grid is left alone");
    }

    @Test
    void templateRoundTripsAtV5(@TempDir Path tmp) throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(1, 2, 3, block(1500));
        grid.set(2, 2, 3, block(5));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        TemplateLogic.write(grid, null, Map.of(), new Point3i(0, 0, 0), new Point3i(4, 4, 4), out,
                TemplateLogic.VERSION_3BYTE);
        byte[] bytes = out.toByteArray();
        assertEquals(TemplateLogic.VERSION_3BYTE, bytes[0]);
        TemplateLogic.Template t = TemplateLogic.read(new ByteArrayInputStream(bytes));
        Block b = t.blocks().get(new Point3i(1, 2, 3));
        assertEquals(1500, b.getBlockID());
        assertEquals(100, b.getHitPoints());
        assertEquals(3, b.getOrientation());
        assertTrue(b.isActive());
        assertEquals(2, t.blocks().size());

        grid.set(0, 0, 0, block(3000));
        File file = tmp.resolve("t.smtpl").toFile();
        assertThrows(IOException.class, () -> TemplateLogic.write(grid, null, Map.of(), new Point3i(0, 0, 0),
                new Point3i(4, 4, 4), file, TemplateLogic.VERSION_3BYTE));
        assertTrue(!file.exists(), "a failed write leaves no half-written file");
    }

    @Test
    void writeFilesUsesTheChosenVersion(@TempDir Path tmp) throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, block(5));
        File dir = tmp.toFile();
        Smd3Logic.writeFiles(grid, dir, "Ship", Smd3Logic.VERSION_6);
        assertEquals(Smd3Logic.VERSION_6, Smd3Logic.fileVersion(dir));
        Smd3Logic.writeFiles(grid, dir, "Ship", Smd3Logic.VERSION);
        assertEquals(Smd3Logic.VERSION, Smd3Logic.fileVersion(dir));
        assertEquals(-1, Smd3Logic.fileVersion(new File(dir, "missing")));
    }

    @Test
    void writeFilesReplacesDataFilesWhateverTheyreNamed(@TempDir Path tmp) throws IOException {
        File dir = tmp.toFile();
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, block(5));
        // A game-made blueprint: data named after the entity UID, plus a macOS companion and an old .smd2.
        Smd3Logic.writeFiles(grid, dir, "ENTITY_SHIP_Foo_123", Smd3Logic.VERSION);
        new File(dir, "._ENTITY_SHIP_Foo_123.0.0.0.smd3").createNewFile();
        new File(dir, "ENTITY_SHIP_Foo_123.0.0.0.smd2").createNewFile();
        assertEquals(Smd3Logic.VERSION, Smd3Logic.fileVersion(dir), "the AppleDouble file is ignored");

        Smd3Logic.writeFiles(grid, dir, "Foo", Smd3Logic.VERSION_6);
        assertEquals(List.of("Foo.0.0.0.smd3"), List.of(dir.list()));
        assertEquals(Smd3Logic.VERSION_6, Smd3Logic.fileVersion(dir));
    }
}
