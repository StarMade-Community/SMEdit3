package smc.smedit.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.File;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

/** Removing the only object must not leave its grid behind as the edited/drawn model. */
class RemoveLastObjectTest {

    @Test
    void removingTheOnlyObjectSwapsInABlankDocument() {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm.getSceneModel();
        scene.loadScene(new Scene());

        SparseMatrix<Block> ship = new SparseMatrix<>();
        ship.set(new Point3i(8, 8, 8), new Block((short) 5));
        SceneObject o = scene.openEntity("Ship", ship, null);
        assertSame(ship, sm.getModel());
        assertEquals(1, scene.getScene().getObjects().size());

        scene.removeObject(o);

        assertNotSame(ship, sm.getModel(), "the removed object's grid is no longer the model");
        assertEquals(0, sm.getModel().size());
        SceneObject active = scene.getActiveObject();
        assertNotNull(active);
        assertSame(sm.getModel(), active.getGrid());
        assertEquals(1, scene.getScene().getObjects().size());
    }

    @Test
    void importAfterRemovingTheLastObjectReplacesTheBlank() {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm.getSceneModel();
        scene.loadScene(new Scene());
        SceneObject o = scene.openEntity("Ship", grid(), null);
        scene.removeObject(o);

        SparseMatrix<Block> imported = grid();
        SceneObject in = scene.importObject("Import", imported, null);

        assertEquals(1, scene.getScene().getObjects().size(), "no stray blank beside the import");
        assertSame(in, scene.getActiveObject());
        assertSame(imported, sm.getModel());
        assertEquals(0f, in.getTransform().m03);
    }

    @Test
    void anEmptySceneRoundTripsWithoutGainingAnObject(@TempDir File tmp) throws Exception {
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        scene.loadScene(new Scene());
        assertEquals(1, scene.getScene().getObjects().size()); // the blank document

        File file = new File(tmp, "empty.smedit");
        SceneLogic.writeScene(scene.getScene(), file);
        assertEquals(0, SceneLogic.readScene(file).getObjects().size());

        // Once it has blocks it is a real object and is saved.
        scene.getActiveObject().getGrid().set(new Point3i(8, 8, 8), new Block((short) 5));
        SceneLogic.writeScene(scene.getScene(), file);
        assertEquals(1, SceneLogic.readScene(file).getObjects().size());
    }

    private static SparseMatrix<Block> grid() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(new Point3i(8, 8, 8), new Block((short) 5));
        return g;
    }
}
