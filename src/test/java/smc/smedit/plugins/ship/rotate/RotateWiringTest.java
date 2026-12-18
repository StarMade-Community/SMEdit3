package smc.smedit.plugins.ship.rotate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.scene.Scene;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

/** Rotating blocks must take their wiring with them. */
class RotateWiringTest {

    private static final class NoopCallback implements IPluginCallback {
        @Override public void setStatus(String status) { }
        @Override public void startTask(int size) { }
        @Override public void workTask(int amnt) { }
        @Override public void endTask() { }
        @Override public boolean isPleaseCancel() { return false; }
        @Override public void setErrorTitle(String title) { }
        @Override public void setErrorDescription(String desc) { }
        @Override public void setError(Throwable t) { }
    }

    @AfterEach
    void clearSelection() {
        StarMadeLogic.getInstance().setSelectedLower(null);
        StarMadeLogic.getInstance().setSelectedUpper(null);
    }

    private static SparseMatrix<Block> wiredShip(StarMade sm) {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(new Point3i(16, 16, 16), new Block(Blocks.SHIP_CORE.getId()));
        grid.set(new Point3i(20, 16, 16), new Block((short) 6));  // a computer, say
        grid.set(new Point3i(21, 16, 16), new Block((short) 16)); // a module it links
        sm.getSceneModel().loadScene(new Scene());
        sm.getSceneModel().openEntity("Ship", grid, null);
        Logic logic = PluginUtils.getLogic(sm, grid, true);
        ControllerEntry c = new ControllerEntry();
        c.setPosition(new Point3s((short) 20, (short) 16, (short) 16));
        GroupEntry g = new GroupEntry();
        g.setBlockID((short) 16);
        g.getBlocks().add(new Point3s((short) 21, (short) 16, (short) 16));
        c.getGroups().add(g);
        List<ControllerEntry> list = new ArrayList<>();
        list.add(c);
        logic.setControllers(list);
        return grid;
    }

    private static Point3s s(Point3i p) {
        return new Point3s((short) p.x, (short) p.y, (short) p.z);
    }

    @Test
    void wholeShipRotationMovesTheWiring() {
        StarMade sm = StarMadeLogic.getInstance();
        SparseMatrix<Block> grid = wiredShip(sm);
        RotateParameters params = new RotateParameters();
        params.setYRotate(90);
        SparseMatrix<Block> out = new RotatePlugin().modify(grid, params, sm, new NoopCallback());

        Point3i computer = RotatePlugin.rotation(params, new Point3i(16, 16, 16)).apply(new Point3i(20, 16, 16));
        Point3i module = RotatePlugin.rotation(params, new Point3i(16, 16, 16)).apply(new Point3i(21, 16, 16));
        assertNotEquals(new Point3i(20, 16, 16), computer, "a 90° turn moves the computer");
        assertNotNull(out.get(computer), "the computer block is at its turned position");
        ControllerEntry c = PluginUtils.getLogic(sm, grid, false).getControllers().get(0);
        assertEquals(s(computer), c.getPosition());
        assertEquals(s(module), c.getGroups().get(0).getBlocks().get(0));
        assertNotNull(out.get(16, 16, 16), "the core stays put");
    }

    @Test
    void aSelectionTurnsInPlace() {
        StarMade sm = StarMadeLogic.getInstance();
        SparseMatrix<Block> grid = wiredShip(sm);
        sm.setSelectedLower(new Point3i(20, 16, 16));
        sm.setSelectedUpper(new Point3i(20, 16, 16));
        RotateParameters params = new RotateParameters();
        params.setYRotate(90);
        SparseMatrix<Block> out = new RotatePlugin().modify(grid, params, sm, new NoopCallback());

        assertNotNull(out.get(20, 16, 16), "a one-block selection turns about itself");
        assertNotNull(out.get(21, 16, 16), "blocks outside the selection stay");
        assertEquals(new Point3s((short) 20, (short) 16, (short) 16),
                PluginUtils.getLogic(sm, grid, false).getControllers().get(0).getPosition());
    }
}
