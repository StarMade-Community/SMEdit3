package smc.smedit.logic;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;

import org.junit.jupiter.api.Test;

import smc.smedit.BlueprintFixtures;
import smc.smedit.data.SparseMatrix;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Blueprint;
import smc.smedit.ship.logic.ShipLogic;

/**
 * End-to-end load of a modern StarMade blueprint <em>directory</em> (v5
 * header/meta + {@code .smd3} DATA). Skipped when the StarMade source isn't
 * present. Verifies that newer, unparseable metadata does not block loading the
 * blocks.
 */
class BlueprintLoadTest {

    /** Prefer the bundled fixture (runs in CI); fall back to a local StarMade source tree. */
    private static File isanthDir() {
        File bundled = BlueprintFixtures.blueprint("Isanth Type-PNR-25-B");
        if (bundled != null) {
            return bundled;
        }
        return new File("/home/videogoose/Projects/StarMade/src/main/"
                + "resources/blueprints-default/Isanth Type-PNR-25-B");
    }

    @Test
    void opensModernBlueprintDirectory() throws Exception {
        File isanth = isanthDir();
        assumeTrue(isanth != null && new File(isanth, "DATA").isDirectory(),
                "StarMade blueprint fixture not present; skipping");

        Blueprint bp = BlueprintLogic.readBlueprint(isanth, new NoopCallback());
        SparseMatrix<Block> grid = ShipLogic.getBlocks(bp.getData());

        assertTrue(grid.size() > 10, "expected a real ship, got " + grid.size() + " blocks");
    }

    @Test
    void opensV7BlueprintWithMetadata() throws Exception {
        File bvr = smc.smedit.BlueprintFixtures.blueprint("Isanth Type-BVR-10-SG");
        assumeTrue(bvr != null, "BVR fixture not present; skipping");

        Blueprint bp = BlueprintLogic.readBlueprint(bvr, new NoopCallback());
        assertTrue(ShipLogic.getBlocks(bp.getData()).size() > 100);
        org.junit.jupiter.api.Assertions.assertNotNull(bp.getHeader(), "header.smbph parsed");
        org.junit.jupiter.api.Assertions.assertNotNull(bp.getLogic(), "logic.smbpl parsed");
        org.junit.jupiter.api.Assertions.assertNotNull(bp.getMeta(), "meta.smbpm parsed");
    }

    private static final class NoopCallback implements IPluginCallback {
        @Override public void setStatus(String status) { }
        @Override public void startTask(int size) { }
        @Override public void workTask(int amnt) { }
        @Override public void endTask() { }
        @Override public void setErrorTitle(String title) { }
        @Override public void setErrorDescription(String desc) { }
        @Override public void setError(Throwable t) { }
        @Override public boolean isPleaseCancel() { return false; }
    }
}
