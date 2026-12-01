package smc.smedit.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Blueprint;
import smc.smedit.ship.logic.RailPose;
import smc.smedit.ship.logic.ShipLogic;

/**
 * Rail-docked children (ATTACHED_n folders) load as docked scene objects and are written back on
 * Save As to a new folder, nested ones included. Needs a local StarMade install with the fixture
 * blueprint (three children, two with a child of their own); skips otherwise.
 */
class DockedChildrenTest {

    private static final String FIXTURE = "Tovitaah Class Frigate Mk6 WIP";

    @Test
    void childrenLoadAsDockedObjectsAndSurviveSaveAs(@TempDir File tmp) throws Exception {
        String home = StarMadeLogic.getProps().getProperty("starmade.home");
        assumeTrue(home != null, "no StarMade install configured");
        File src = new File(home, "blueprints/" + FIXTURE);
        assumeTrue(new File(src, "ATTACHED_0/ATTACHED_0/header.smbph").isFile(), "fixture not present");

        Blueprint bp = BlueprintLogic.readBlueprint(src, new SceneRoundTripTest.NoopCallback());
        assertEquals("3[1[0] 1[0] 0]", shape(bp), "child tree read from ATTACHED_n folders");

        // Open it the way the app does: loaded state tied to the grid, then openEntity adopts it.
        StarMade sm = new StarMade();
        SceneModel model = new SceneModel(sm);
        SparseMatrix<Block> grid = ShipLogic.getBlocks(bp.getData());
        sm.setLoadedMeta(bp.getMeta(), grid);
        sm.setLoadedChildren(bp.getChildren(), grid);
        SceneObject root = model.openEntity(FIXTURE, grid, null);

        Scene scene = model.getScene();
        assertEquals(1 + 3 + 2, scene.getObjects().size());
        List<SceneObject> kids = scene.childrenOf(root.getId());
        assertEquals(List.of("ATTACHED_0", "ATTACHED_1", "ATTACHED_2"),
                kids.stream().map(SceneObject::getAttachedName).toList());
        for (SceneObject k : kids) {
            assertTrue(k.isVisible(), "children are shown at their rail pose");
            assertTrue(k.getGrid().size() > 0, "child blocks loaded");
            assertPlacedByRailTag(root, k);
        }
        List<SceneObject> nested = scene.childrenOf(kids.get(0).getId());
        assertEquals(1, nested.size(), "nested child docked to its parent");
        assertPlacedByRailTag(kids.get(0), nested.get(0)); // composed onto its (placed) parent

        // Save As to a new folder writes the whole tree, so the rail entries are kept.
        File out = new File(tmp, "Copy");
        SceneLogic.writeBlueprintTree(scene, root, out);
        assertTrue(new File(out, "ATTACHED_1/ATTACHED_0/DATA/ATTACHED_0.0.0.0.smd3").isFile());
        Blueprint reread = BlueprintLogic.readBlueprint(out, new SceneRoundTripTest.NoopCallback());
        assertEquals(shape(bp), shape(reread), "every rail entry still finds its child");
        assertEquals(bp.getMeta().getChildFolders(), reread.getMeta().getChildFolders());
        assertEquals(ShipLogic.getBlocks(bp.getChildren().get(1).getData()).size(),
                ShipLogic.getBlocks(reread.getChildren().get(1).getData()).size());

        // A .smedit scene round trip keeps it too (children stored as separate objects).
        File smedit = new File(tmp, "fleet.smedit");
        SceneLogic.writeScene(scene, smedit);
        Scene loaded = SceneLogic.readScene(smedit);
        SceneObject loadedRoot = loaded.objectById(root.getId());
        File out2 = new File(tmp, "FromScene");
        SceneLogic.writeBlueprintTree(loaded, loadedRoot, out2);
        assertEquals(shape(bp), shape(BlueprintLogic.readBlueprint(out2, new SceneRoundTripTest.NoopCallback())));
    }

    @Test
    void oldFormatBlueprintWithChildrenLoads() throws Exception {
        // v2/v3 records in an older container (most community blueprints), plus a nested child.
        String home = StarMadeLogic.getProps().getProperty("starmade.home");
        assumeTrue(home != null, "no StarMade install configured");
        File src = new File(home, "blueprints/B150-18 mk2");
        assumeTrue(new File(src, "ATTACHED_0/ATTACHED_0/header.smbph").isFile(), "fixture not present");

        Blueprint bp = BlueprintLogic.readBlueprint(src, new SceneRoundTripTest.NoopCallback());
        assertEquals("1[1[0]]", shape(bp));
        assertTrue(ShipLogic.getBlocks(bp.getData()).size() > 100, "root blocks decoded");
        assertTrue(ShipLogic.getBlocks(bp.getChildren().get(0).getData()).size() > 0, "child blocks decoded");
    }

    private static void assertPlacedByRailTag(SceneObject parent, SceneObject child) {
        double[] pose = RailPose.childToParent(parent.getMeta().getRailTag(child.getAttachedName()));
        assertTrue(pose != null, child.getAttachedName() + " has a readable rail tag");
        assertEquals(RailPose.sceneTransform(parent.getTransform(), pose), child.getTransform());
    }

    /** "n[child shapes]": child counts down the tree. */
    private static String shape(Blueprint bp) {
        if (bp.getChildren().isEmpty()) {
            return "0";
        }
        return bp.getChildren().size() + bp.getChildren().stream().map(DockedChildrenTest::shape)
                .collect(Collectors.joining(" ", "[", "]"));
    }
}
