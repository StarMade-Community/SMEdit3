package smc.smedit.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ConnectionLogic;
import smc.smedit.vecmath.Point3i;

class ConnectionLogicTest {

    @Test
    void connectListAndDisconnect() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        Point3i button = new Point3i(1, 2, 3);
        Point3i door = new Point3i(4, 5, 6);
        Point3i light = new Point3i(7, 8, 9);
        grid.set(button, new Block((short) 666));
        grid.set(door, new Block((short) 122));
        grid.set(light, new Block((short) 55));
        Logic logic = new Logic();

        assertTrue(ConnectionLogic.connect(logic, grid, button, door));
        assertTrue(ConnectionLogic.connect(logic, grid, button, light));
        assertFalse(ConnectionLogic.connect(logic, grid, button, door), "no duplicates");
        assertFalse(ConnectionLogic.connect(logic, grid, button, button), "no self link");
        assertFalse(ConnectionLogic.connect(logic, grid, button, new Point3i(0, 0, 0)), "no empty cells");

        assertEquals(2, ConnectionLogic.controlledBy(logic, button).size());
        assertEquals(1, ConnectionLogic.controllersOf(logic, door).size());
        assertEquals(button, ConnectionLogic.controllersOf(logic, door).get(0).controller());
        assertEquals((short) 122, ConnectionLogic.controllersOf(logic, door).get(0).type());

        assertTrue(ConnectionLogic.disconnect(logic, button, door));
        assertFalse(ConnectionLogic.disconnect(logic, button, door));
        assertEquals(0, ConnectionLogic.controllersOf(logic, door).size());
        assertTrue(ConnectionLogic.disconnect(logic, button, light));
        assertTrue(logic.getControllers().isEmpty(), "empty entries are dropped");
    }
}
