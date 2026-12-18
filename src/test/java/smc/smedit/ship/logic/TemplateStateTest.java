package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.data.UndoBuffer;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.vecmath.Point3i;

/** Which wiring/meta a grid saves with, across scene swaps, pastes and undo. */
class TemplateStateTest {

    private static BlueprintMeta meta() throws IOException {
        return BlueprintMeta.read(BlueprintMetaTest.meta(false, new long[0], new String[0]));
    }

    @Test
    void newGridInActiveSlotDropsTheOldShipsMetaAndLogic() throws IOException {
        StarMade sm = new StarMade();
        sm.getSceneModel();
        SparseMatrix<Block> a = new SparseMatrix<>();
        sm.setLoadedLogic(new Logic(), a);
        sm.setLoadedMeta(meta(), a);
        sm.setModel(a);
        assertNotNull(PluginUtils.getMeta(sm, a), "first load (mirrored object) keeps its meta");
        assertNotNull(sm.getSceneModel().getActiveObject().getMeta());

        SparseMatrix<Block> rotated = new SparseMatrix<>(); // e.g. a plugin's result, or a v0-meta blueprint
        sm.setModel(rotated);
        assertNull(PluginUtils.getMeta(sm, rotated));
        assertNull(PluginUtils.getLogic(sm, rotated, false));
    }

    @Test
    void aPluginResultHandedOverKeepsTheShipsMetaAndLogic() throws IOException {
        StarMade sm = new StarMade();
        sm.getSceneModel();
        SparseMatrix<Block> a = new SparseMatrix<>();
        Logic logic = new Logic();
        BlueprintMeta meta = meta();
        sm.setLoadedLogic(logic, a);
        sm.setLoadedMeta(meta, a);
        sm.setModel(a);

        SparseMatrix<Block> smoothed = new SparseMatrix<>(); // e.g. Smooth's result for the same ship
        PluginUtils.handOver(sm, a, smoothed);
        sm.setModel(smoothed);
        assertSame(logic, sm.getSceneModel().getActiveObject().getLogic());
        assertSame(meta, sm.getSceneModel().getActiveObject().getMeta());
        assertSame(logic, PluginUtils.getLogic(sm, smoothed, false));
        assertSame(meta, PluginUtils.getMeta(sm, smoothed));
    }

    @Test
    void creatingLogicForTheActiveObjectLeavesOtherRegistrationsAlone() {
        StarMade sm = new StarMade();
        sm.getSceneModel();
        SparseMatrix<Block> a = new SparseMatrix<>();
        sm.setModel(a);
        SparseMatrix<Block> b = new SparseMatrix<>();
        Logic logicB = new Logic();
        sm.setLoadedLogic(logicB, b);

        Logic created = PluginUtils.getLogic(sm, a, true);
        assertSame(created, sm.getSceneModel().getActiveObject().getLogic());
        assertSame(logicB, sm.getLogicFor(b));
    }

    @Test
    void undoAfterPasteTakesOutItsWiringAndText() throws IOException {
        StarMade sm = StarMadeLogic.getInstance();
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, new Block((short) 5));
        sm.setLoadedLogic(new Logic(), grid);
        sm.setLoadedMeta(meta(), grid);
        StarMadeLogic.setModel(grid);

        SparseMatrix<Block> blocks = new SparseMatrix<>();
        blocks.set(0, 0, 0, new Block((short) 5));
        blocks.set(1, 0, 0, new Block((short) 479));
        TemplateLogic.Template t = new TemplateLogic.Template(blocks,
                Map.of(new Point3i(0, 0, 0), List.of(new Point3i(1, 0, 0))),
                Map.of(new Point3i(1, 0, 0), "hi"));

        UndoBuffer undo = new UndoBuffer();
        undo.checkpoint(grid);
        TemplateLogic.paste(t, new Point3i(10, 0, 0), grid, PluginUtils.getLogic(sm, grid, true),
                PluginUtils.getMeta(sm, grid));
        assertEquals(1, PluginUtils.getLogic(sm, grid, false).getControllers().size());
        assertEquals(1, PluginUtils.getMeta(sm, grid).getText(grid).size());

        grid.set(undo.undo(grid));
        assertTrue(PluginUtils.getLogic(sm, grid, false).getControllers().isEmpty());
        assertTrue(PluginUtils.getMeta(sm, grid).getText(grid).isEmpty());

        grid.set(undo.redo(grid));
        assertEquals(1, PluginUtils.getLogic(sm, grid, false).getControllers().size());
        assertEquals("hi", PluginUtils.getMeta(sm, grid).getText(grid).get(new Point3i(11, 0, 0)));
    }
}
