package smc.smedit.plugins;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.List;
import org.junit.jupiter.api.Test;
import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.mods.EntityType;
import smc.smedit.plugins.all.kind.ChangeTypePlugin;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.Smbp5Logic.EntityKind;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

class CoreHandlingTest {

    private static final short CORE = Blocks.SHIP_CORE.getId();
    private static final EntityKind STATION = EntityKind.forPluginType(EntityType.STATION);

    private static List<Point3i> cores(SparseMatrix<Block> g) {
        return ShipLogic.findBlocks(g, CORE);
    }

    @Test
    void ensureCorePutsExactlyOneCoreAt16ForShipsOnly() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(8, 8, 8, new Block(CORE)); // where the old 16³ format kept it
        g.set(3, 3, 3, new Block(CORE));
        g.set(16, 16, 17, new Block((short) 5));
        ShipLogic.ensureCore(g);
        assertEquals(List.of(new Point3i(16, 16, 16)), cores(g));
        assertEquals(new Point3i(16, 16, 16), ShipLogic.findCore(g));

        SparseMatrix<Block> station = new SparseMatrix<>();
        station.set(1, 1, 1, new Block((short) 5));
        ShipLogic.ensureCore(station, STATION);
        assertTrue(cores(station).isEmpty(), "stations are never given a core");
    }

    @Test
    void changingTypeAddsOrRemovesTheCore() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(16, 16, 16, new Block(CORE));
        g.set(16, 17, 16, new Block((short) 5));
        Logic logic = new Logic();
        ControllerEntry fromCore = new ControllerEntry();
        fromCore.setPosition(new Point3s((short) 16, (short) 16, (short) 16));
        ControllerEntry other = new ControllerEntry();
        other.setPosition(new Point3s((short) 16, (short) 17, (short) 16));
        logic.getControllers().add(fromCore);
        logic.getControllers().add(other);

        assertNull(ChangeTypePlugin.convert(g, logic, STATION));
        assertTrue(cores(g).isEmpty());
        assertEquals(List.of(other), logic.getControllers(), "wiring headed by the core goes with it");

        g.set(16, 16, 16, new Block((short) 5)); // something now sits where the core must go
        String replaced = ChangeTypePlugin.convert(g, logic, EntityKind.SHIP);
        assertEquals(List.of(new Point3i(16, 16, 16)), cores(g));
        assertTrue(replaced != null, "the overwritten block is reported");
        assertNull(ChangeTypePlugin.convert(g, logic, EntityKind.SHIP), "already has its core");
    }

    @Test
    void moveShiftsWiringButNotTheCore() throws Exception {
        ControllerEntry core = new ControllerEntry();
        core.setPosition(new Point3s((short) 16, (short) 16, (short) 16));
        GroupEntry group = new GroupEntry();
        group.getBlocks().add(new Point3s((short) 20, (short) 16, (short) 16));
        group.getBlocks().add(new Point3s((short) 17, (short) 16, (short) 16)); // lands on the core: overwritten
        core.getGroups().add(group);
        ControllerEntry computer = new ControllerEntry();
        computer.setPosition(new Point3s((short) 20, (short) 16, (short) 16));

        Method shift = Class.forName("smc.smedit.plugins.ship.move.MovePlugin")
                .getDeclaredMethod("shiftLogic", List.class, Point3i.class, Point3i.class);
        shift.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<ControllerEntry> out = (List<ControllerEntry>) shift.invoke(null, List.of(core, computer),
                new Point3i(16, 16, 16), new Point3i(-1, 0, 0));

        assertEquals(new Point3s((short) 16, (short) 16, (short) 16), out.get(0).getPosition(), "the core stays");
        assertEquals(List.of(new Point3s((short) 19, (short) 16, (short) 16)), out.get(0).getGroups().get(0).getBlocks());
        assertEquals(new Point3s((short) 19, (short) 16, (short) 16), out.get(1).getPosition());
        assertEquals(new Point3s((short) 20, (short) 16, (short) 16), computer.getPosition(), "originals untouched (undo shares them)");
    }
}
