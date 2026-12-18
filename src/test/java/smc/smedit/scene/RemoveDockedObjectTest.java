package smc.smedit.scene;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.vecmath.Point3i;

/** Removing a rail-docked object must take it off its parent's rail, or the next save brings it back. */
class RemoveDockedObjectTest {

    private static SparseMatrix<Block> grid() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(new Point3i(16, 16, 16), new Block((short) 5));
        return g;
    }

    @Test
    void removingADockedTurretUnlistsItAndReleasesWhatWasOnIt() {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm.getSceneModel();
        scene.loadScene(new Scene());
        SceneObject ship = scene.openEntity("Ship", grid(), null);
        SceneObject turret = scene.openEntity("Turret", grid(), null);
        SceneObject barrel = scene.openEntity("Barrel", grid(), null);

        BlueprintMeta shipMeta = BlueprintMeta.blank();
        shipMeta.addRailChild("Ship/ATTACHED_0", new byte[]{1}, new float[3], new float[3]);
        ship.setMeta(shipMeta);
        turret.setDockParentId(ship.getId());
        turret.setAttachedName("ATTACHED_0");
        BlueprintMeta turretMeta = BlueprintMeta.blank();
        turretMeta.addRailChild("Turret/ATTACHED_0", new byte[]{2}, new float[3], new float[3]);
        turret.setMeta(turretMeta);
        barrel.setDockParentId(turret.getId());
        barrel.setAttachedName("ATTACHED_0");
        assertNotNull(shipMeta.getRailTag("ATTACHED_0"));

        scene.removeObject(turret);

        assertNull(shipMeta.getRailTag("ATTACHED_0"), "the ship no longer lists the removed turret");
        assertNull(barrel.getDockParentId(), "the barrel no longer points at a removed parent");
        assertNull(barrel.getAttachedName());
    }
}
