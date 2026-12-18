package smc.smedit.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

/** A selection is cells of one object's grid: it must not carry over to another object. */
class ActiveSelectionTest {

    private static SparseMatrix<Block> grid() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(new Point3i(16, 16, 16), new Block((short) 5));
        g.set(new Point3i(17, 16, 16), new Block((short) 5));
        return g;
    }

    @Test
    void activatingAnotherObjectClearsTheSelection() {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm.getSceneModel();
        scene.loadScene(new Scene());
        SceneObject a = scene.openEntity("A", grid(), null);
        SceneObject b = scene.openEntity("B", grid(), null);
        scene.setActive(a);
        sm.getSelection().select(List.of(new Point3i(16, 16, 16), new Point3i(17, 16, 16)));
        assertEquals(2, sm.getSelection().size());

        scene.setActive(b);
        assertSame(b, scene.getActiveObject());
        assertTrue(sm.getSelection().isEmpty(), "A's cells must not stay selected on B");
    }

    @Test
    void reactivatingTheSameObjectKeepsTheSelection() {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm.getSceneModel();
        scene.loadScene(new Scene());
        SceneObject a = scene.openEntity("A", grid(), null);
        scene.setActive(a);
        sm.getSelection().select(List.of(new Point3i(16, 16, 16)));

        scene.setActive(a);
        assertEquals(1, sm.getSelection().size());
    }
}
