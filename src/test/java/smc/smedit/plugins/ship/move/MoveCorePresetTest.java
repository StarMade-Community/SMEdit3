package smc.smedit.plugins.ship.move;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.plugins.ship.imp.CorePlacement;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3i;

class MoveCorePresetTest {

    /** A 9x3x3 bar from x=16..24 (core at its left end), y,z 15..17. */
    private static SparseMatrix<Block> bar() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        for (int x = 16; x <= 24; x++) {
            for (int y = 15; y <= 17; y++) {
                for (int z = 15; z <= 17; z++) {
                    g.set(x, y, z, new Block((short) 5));
                }
            }
        }
        g.set(16, 16, 16, new Block((short) 1));
        return g;
    }

    private static int preset(CorePlacement p) {
        return 1 + p.ordinal();
    }

    @Test
    void offsetModeKeepsTypedValues() {
        MoveParameters p = new MoveParameters();
        p.setXMove(3);
        p.setZMove(-2);
        assertEquals(new Point3i(3, 0, -2), MovePlugin.offset(bar(), ShipLogic.core(), p));
    }

    @Test
    void presetsOverrideOnlyTheirAxis() {
        MoveParameters p = new MoveParameters();
        p.setXPlace(preset(CorePlacement.CENTER)); // bar middle x=20 -> 4 from the core
        p.setXMove(99);                            // ignored on a preset axis
        p.setYMove(1);
        assertEquals(new Point3i(4, 1, 0), MovePlugin.offset(bar(), ShipLogic.core(), p));

        p.setXPlace(preset(CorePlacement.HIGH));
        p.setYPlace(preset(CorePlacement.LOW));
        assertEquals(new Point3i(8, -1, 0), MovePlugin.offset(bar(), ShipLogic.core(), p));
    }

    @Test
    void selectsTheCoreAfterwards() {
        assertEquals(List.of(ShipLogic.core()), new MovePlugin().selectAfter(bar()));
        assertEquals(null, new MovePlugin().selectAfter(new SparseMatrix<>()), "no core, no selection");
    }
}
