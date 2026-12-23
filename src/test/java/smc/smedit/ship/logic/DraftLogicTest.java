package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.BlueprintFixtures;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.logic.script.NullPluginCallback;
import smc.smedit.plugins.ship.imp.ImportDraftParameters;
import smc.smedit.plugins.ship.imp.ImportDraftPlugin;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Draft;
import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyDescriptor;
import smc.smedit.vecmath.Point3i;

class DraftLogicTest {

    private static final Draft DRAFT = new Draft(
            List.of(new Draft.Shape(new int[] {1, 1, 1, 9, 1, 1, 9, 7, 1}, (short) 5),
                    new Draft.Shape(new int[] {-3, 0, 0, 4, 0, 0}, (short) 0)),
            List.of(new Draft.Label(new int[] {1, 1, 1}, "nose", false)));

    @Test
    void survivesWritingAndReading() throws IOException {
        byte[] bytes = DraftLogic.encode(DRAFT);
        assertEquals(4, bytes[0], "with blocks");
        assertArrayEquals(bytes, DraftLogic.encode(DraftLogic.decode(bytes)));
        Draft plain = new Draft(List.of(DRAFT.shapes().get(1)), List.of());
        assertEquals(3, DraftLogic.encode(plain)[0], "the older format where that is enough");
        assertThrows(IOException.class, () -> DraftLogic.encode(new Draft(
                Collections.nCopies(Draft.MAX_CORNERS / 2 + 1, DRAFT.shapes().get(1)), List.of())));
    }

    @Test
    void metaTakesADraftWhetherOrNotItHasManagerData(@TempDir Path tmp) throws IOException {
        BlueprintMeta blank = BlueprintMeta.blank();
        assertNull(blank.getDraft());
        blank.setDraft(DRAFT);
        blank.write(tmp.toFile());
        BlueprintMeta read = BlueprintMeta.read(tmp.resolve("meta.smbpm").toFile());
        assertArrayEquals(DraftLogic.encode(DRAFT), DraftLogic.encode(read.getDraft()));
        assertTrue(read.canSetText());

        read.moveDraft(new Point3i(1, 0, -2));
        assertArrayEquals(new int[] {3, 1, -3, 11, 1, -3, 11, 7, -3}, read.getDraft().shapes().get(0).corners());
        read.setDraft(null);
        assertNull(read.getDraft());

        File old = BlueprintFixtures.blueprint("Isanth Type-PNR-25-B");
        assumeTrue(old != null, "fixture not present");
        BlueprintMeta meta = BlueprintMeta.read(new File(old, "meta.smbpm"));
        var text = meta.rawText();
        meta.setDraft(DRAFT);
        meta.write(tmp.toFile());
        BlueprintMeta again = BlueprintMeta.read(tmp.resolve("meta.smbpm").toFile());
        assertArrayEquals(DraftLogic.encode(DRAFT), DraftLogic.encode(again.getDraft()));
        assertEquals(text, again.rawText());
    }

    @Test
    void importOptionsHaveTheirEditors() throws IntrospectionException {
        Map<String, Class<?>> editors = new HashMap<>();
        for (PropertyDescriptor p : Introspector.getBeanInfo(ImportDraftParameters.class).getPropertyDescriptors()) {
            editors.put(p.getName(), p.getClass());
        }
        assertEquals(FilePropertyDescriptor.class, editors.get("file"));
        for (String choice : List.of("grid", "upAxis", "turn")) {
            assertEquals(ComboPropertyDescriptor.class, editors.get(choice), choice);
        }
    }

    @Test
    void importedModelBecomesACoreWithTheDraft(@TempDir Path tmp) throws IOException {
        Path obj = tmp.resolve("wedge.obj");
        Files.writeString(obj, """
                v -2 0 0
                v 2 0 0
                v 2 0 8
                v -2 0 8
                v -2 3 0
                v 2 3 0
                f 1 2 3 4
                f 1 5 6 2
                f 5 4 3 6
                f 1 4 5
                f 2 6 3
                """);
        ImportDraftParameters params = new ImportDraftParameters();
        params.setFile(obj.toString());
        params.setLongestDimension(16);
        StarMade sm = StarMadeLogic.getInstance();
        SparseMatrix<Block> grid = new ImportDraftPlugin().modify(new SparseMatrix<>(), params, sm, new NullPluginCallback());
        assertEquals(1, grid.size());
        Draft draft = sm.getMetaFor(grid).getDraft();
        // Three sides across the middle in two halves each, and the two flanks.
        assertEquals(8, draft.shapes().size());
        assertEquals(6 * 4 + 2 * 3, draft.cornerCount());
    }
}
