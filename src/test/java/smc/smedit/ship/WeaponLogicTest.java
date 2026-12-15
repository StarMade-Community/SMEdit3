package smc.smedit.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ConnectionLogic;
import smc.smedit.ship.logic.WeaponLogic;
import smc.smedit.vecmath.Point3i;

/** Weapon combination rules as the game applies them; uses made-up block ids so it needs no install. */
class WeaponLogicTest {

    private static final short CORE = 1;
    private static final short CANNON = 9001;
    private static final short BARREL = 9002;
    private static final short MISSILE = 9003;
    private static final short TUBE = 9004;
    private static final short EM = 9005;
    private static final short SALVAGE = 9006;

    private final SparseMatrix<Block> grid = new SparseMatrix<>();
    private final Logic logic = new Logic();
    private final Point3i core = new Point3i(16, 16, 16);
    private final Point3i cannon = new Point3i(0, 0, 0);
    private final Point3i cannon2 = new Point3i(0, 5, 0);
    private final Point3i missile = new Point3i(10, 0, 0);
    private final Point3i missile2 = new Point3i(20, 0, 0);
    private final Point3i em = new Point3i(30, 0, 0);
    private final Point3i salvage = new Point3i(40, 0, 0);

    @BeforeEach
    void setUp() {
        BlockGroups.MAIN_COMBINATION.addAll(Set.of(CANNON, MISSILE));
        BlockGroups.SUPPORT_COMBINATION.add(SALVAGE);
        BlockGroups.EFFECT_COMBINATION.add(EM);
        BlockGroups.CONTROLLING.put(CANNON, new short[]{BARREL});
        BlockGroups.CONTROLLING.put(MISSILE, new short[]{TUBE});
        put(core, CORE);
        put(cannon, CANNON);
        put(cannon2, CANNON);
        put(missile, MISSILE);
        put(missile2, MISSILE);
        put(em, EM);
        put(salvage, SALVAGE);
        for (Point3i p : List.of(cannon, cannon2, missile, missile2, em, salvage)) {
            ConnectionLogic.connect(logic, grid, core, p); // all on the hotbar
        }
    }

    @AfterEach
    void tearDown() {
        BlockGroups.MAIN_COMBINATION.removeAll(Set.of(CANNON, MISSILE));
        BlockGroups.SUPPORT_COMBINATION.remove(SALVAGE);
        BlockGroups.EFFECT_COMBINATION.remove(EM);
        BlockGroups.CONTROLLING.remove(CANNON);
        BlockGroups.CONTROLLING.remove(MISSILE);
    }

    private void put(Point3i p, short id) {
        grid.set(p, new Block(id));
    }

    private boolean onHotbar(Point3i p) {
        return ConnectionLogic.controlledBy(logic, core).stream().anyMatch(l -> l.controlled().equals(p));
    }

    @Test
    void supportLeavesTheHotbarAndASwapPutsTheOldOneBack() {
        WeaponLogic.setSupport(logic, grid, cannon, missile, core);
        assertEquals(missile, WeaponLogic.support(logic, grid, cannon));
        assertFalse(onHotbar(missile));
        assertEquals(List.of(cannon), WeaponLogic.usedBy(logic, grid, missile));

        WeaponLogic.setSupport(logic, grid, cannon, missile2, core);
        assertEquals(missile2, WeaponLogic.support(logic, grid, cannon));
        assertTrue(onHotbar(missile), "the old support is a weapon again");
        assertFalse(onHotbar(missile2));

        WeaponLogic.setSupport(logic, grid, cannon, null, core);
        assertNull(WeaponLogic.support(logic, grid, cannon));
        assertTrue(onHotbar(missile2));
    }

    @Test
    void effectIsSeparateFromSupportAndOnlyForMainComputers() {
        WeaponLogic.setSupport(logic, grid, cannon, missile, core);
        WeaponLogic.setEffect(logic, grid, cannon, em, core);
        assertEquals(missile, WeaponLogic.support(logic, grid, cannon));
        assertEquals(em, WeaponLogic.effect(logic, grid, cannon));
        assertFalse(onHotbar(em));
        assertTrue(WeaponLogic.candidates(grid, salvage, false).isEmpty(), "support computers take no effect");
        assertEquals(List.of(cannon, cannon2, missile, missile2).size(),
                WeaponLogic.candidates(grid, salvage, true).size(), "support computers take a main one as support");
    }

    @Test
    void aComputerServesOneWeaponAndKeepsNoCombosOfItsOwn() {
        WeaponLogic.setEffect(logic, grid, missile, em, core);
        WeaponLogic.setSupport(logic, grid, cannon, missile, core);
        assertNull(WeaponLogic.effect(logic, grid, missile), "a support drops its own effect");
        assertTrue(onHotbar(em));

        WeaponLogic.setSupport(logic, grid, cannon2, missile, core);
        assertNull(WeaponLogic.support(logic, grid, cannon), "moved to the other cannon");
        assertEquals(missile, WeaponLogic.support(logic, grid, cannon2));
        assertFalse(onHotbar(missile));
    }

    @Test
    void noCoreMeansNoHotbarChanges() {
        Logic l = new Logic();
        WeaponLogic.setSupport(l, grid, cannon, missile, null);
        WeaponLogic.setSupport(l, grid, cannon, null, null);
        assertTrue(l.getControllers().isEmpty());
    }

    @Test
    void touchingModulesAreLinkedInGroupsAndOthersModulesAreLeftAlone() {
        // a 3-long barrel off the cannon, a separate 2-block group, and one owned by cannon2
        for (int x = 1; x <= 3; x++) {
            put(new Point3i(x, 0, 0), BARREL);
        }
        put(new Point3i(0, 0, 1), TUBE); // wrong type: not linked
        put(new Point3i(0, 2, 0), BARREL);
        put(new Point3i(0, 3, 0), BARREL);
        put(new Point3i(0, 4, 0), BARREL);
        ConnectionLogic.connect(logic, grid, cannon2, new Point3i(0, 4, 0));

        assertEquals(3, WeaponLogic.linkTouchingModules(logic, grid, cannon));
        assertEquals(List.of(3), WeaponLogic.moduleGroups(logic, grid, cannon).stream().map(Set::size).toList());

        ConnectionLogic.connect(logic, grid, cannon, new Point3i(0, 2, 0)); // start of a second group
        assertEquals(1, WeaponLogic.linkTouchingModules(logic, grid, cannon), "spreads to (0,3,0), not cannon2's");
        assertEquals(List.of(3, 2), WeaponLogic.moduleGroups(logic, grid, cannon).stream().map(Set::size).toList());

        assertEquals(5, WeaponLogic.unlinkModules(logic, grid, cannon));
        assertTrue(WeaponLogic.moduleGroups(logic, grid, cannon).isEmpty());
        assertTrue(onHotbar(cannon), "unlinking modules leaves other links");
    }
}
