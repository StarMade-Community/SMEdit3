package smc.smedit.logic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import smc.smedit.BlueprintFixtures;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.script.NullPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.DataLogic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.ship.logic.Smd3Logic;

class BlueprintMigrationTest {

    private static Block block(int id) {
        Block b = new Block();
        b.setBlockID((short) id);
        b.setHitPoints((short) 100);
        return b;
    }

    /** A minimal v7 blueprint folder holding the given ids in a row. */
    private static File blueprint(File parent, String name, int... ids) throws IOException {
        File dir = new File(parent, name);
        File data = new File(dir, "DATA");
        data.mkdirs();
        SparseMatrix<Block> grid = new SparseMatrix<>();
        for (int i = 0; i < ids.length; i++) {
            grid.set(i, 0, 0, block(ids[i]));
        }
        try (OutputStream os = new FileOutputStream(new File(dir, "header.smbph"))) {
            Smbp5Logic.writeHeader(grid, os);
        }
        Smd3Logic.writeFiles(grid, data, name, Smd3Logic.VERSION);
        return dir;
    }

    private static SparseMatrix<Block> read(File dir) throws IOException {
        return ShipLogic.getBlocks(DataLogic.readFiles(new File(dir, "DATA"), dir.getName(), new NullPluginCallback()));
    }

    @Test
    void convertsTheBundledBlueprintInPlaceOfItsOwnDataFiles(@TempDir Path tmp) throws IOException {
        File src = BlueprintFixtures.blueprint("Isanth Type-BVR-10-SG");
        assumeTrue(src != null, "No bundled blueprint fixture; skipping");
        File out = tmp.resolve("out").toFile();
        String report = BlueprintMigration.migrate(src, out, Smd3Logic.VERSION_6, true, new NullPluginCallback());

        File copy = new File(out, src.getName());
        String[] data = new File(copy, "DATA").list();
        assertEquals(1, data.length, "old data files are replaced, not left beside new ones: " + String.join(", ", data));
        assertEquals(Smd3Logic.VERSION_6, Smd3Logic.fileVersion(new File(copy, "DATA")));
        assertEquals(read(src).size(), read(copy).size(), report);
        for (String f : new String[]{"header.smbph", "logic.smbpl", "meta.smbpm", "modmappings.smbmm"}) {
            assertArrayEquals(Files.readAllBytes(new File(src, f).toPath()), Files.readAllBytes(new File(copy, f).toPath()), f);
        }
        assertTrue(new File(out, "migration-report.txt").isFile());
        assertTrue(report.contains("1 converted, 0 skipped, 0 failed"), report);
    }

    @Test
    void skipsOrStripsIdsTooLargeForTheFormat(@TempDir Path tmp) throws IOException {
        File src = tmp.resolve("src").toFile();
        blueprint(src, "Big", 5, 3000);
        blueprint(src, "Small", 5, 6);

        File out1 = tmp.resolve("out1").toFile();
        String r1 = BlueprintMigration.migrate(src, out1, Smd3Logic.VERSION_6, false, new NullPluginCallback());
        assertFalse(new File(out1, "Big").exists(), r1);
        assertEquals(2, read(new File(out1, "Small")).size());
        assertTrue(r1.contains("1 converted, 1 skipped, 0 failed"), r1);

        File out2 = tmp.resolve("out2").toFile();
        String r2 = BlueprintMigration.migrate(src, out2, Smd3Logic.VERSION_6, true, new NullPluginCallback());
        SparseMatrix<Block> big = read(new File(out2, "Big"));
        assertEquals(1, big.size(), r2);
        assertTrue(r2.contains("STRIPPED"), r2);
        assertEquals(2, read(new File(src, "Big")).size(), "the source is untouched");

        assertThrows(IOException.class, () -> BlueprintMigration.migrate(src, new File(src, "inside"),
                Smd3Logic.VERSION_6, true, new NullPluginCallback()));
    }
}
