package smc.smedit.scene;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Blueprint;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.RailPose;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/** Phase 3a rail editing: undock, turret aim and rotator angle. Needs a local StarMade install. */
class RailDockEditingTest {

    private static File home() {
        String home = StarMadeLogic.getProps().getProperty("starmade.home");
        assumeTrue(home != null && new File(home, "blueprints").isDirectory(), "no StarMade install configured");
        StarMadeLogic.getInstance().setBaseDir(new File(home));
        BlockTypeColors.loadBlockIcons();
        return new File(home);
    }

    @Test
    void unchangedMetaIsWrittenBackByteForByte(@TempDir File tmp) throws Exception {
        int checked = 0;
        for (File d : new File(home(), "blueprints").listFiles()) {
            File f = new File(d, "meta.smbpm");
            BlueprintMeta meta;
            try {
                meta = BlueprintMeta.read(f);
            } catch (Exception e) {
                continue; // missing, or pre-v4
            }
            File out = new File(tmp, "m" + checked++);
            out.mkdirs();
            meta.write(out, true);
            assertArrayEquals(Files.readAllBytes(f.toPath()), Files.readAllBytes(new File(out, "meta.smbpm").toPath()),
                    d.getName());
        }
        assumeTrue(checked > 0, "no blueprints with meta");
    }

    @Test
    void turretAngleRoundTripsAndTurnsAboutTheDocker() throws Exception {
        int checked = 0;
        for (File d : new File(home(), "blueprints").listFiles()) {
            BlueprintMeta meta;
            try {
                meta = BlueprintMeta.read(new File(d, "meta.smbpm"));
            } catch (Exception e) {
                continue;
            }
            for (String c : meta.getChildFolders()) {
                byte[] tag = meta.getRailTag(c);
                RailPose.Dock dock = RailPose.dock(tag);
                if (dock == null || !dock.onTurretAxis()) {
                    continue;
                }
                double[] dockerAt = dockerInParent(tag, dock);
                for (double deg : new double[]{-135, -30, 0, 45, 90, 180}) {
                    byte[] aimed = RailPose.withTurretDegrees(tag, deg);
                    assertNotNull(aimed, d.getName() + "/" + c);
                    assertEquals(tag.length, aimed.length);
                    double got = RailPose.dock(aimed).turretDegrees();
                    assertEquals(0, Math.IEEEremainder(got - deg, 360), 1e-3, d.getName() + "/" + c + " " + deg);
                    assertArrayEquals(dockerAt, dockerInParent(aimed, dock), 1e-3, "turns about its docker");
                }
                checked++;
            }
        }
        assumeTrue(checked > 0, "no turret docks in this install");
    }

    @Test
    void railTagsReEncodeByteForByteAndRebuildToTheSamePose() throws Exception {
        int checked = 0;
        for (File d : new File(home(), "blueprints").listFiles()) {
            BlueprintMeta meta;
            try {
                meta = BlueprintMeta.read(new File(d, "meta.smbpm"));
            } catch (Exception e) {
                continue;
            }
            for (String c : meta.getChildFolders()) {
                byte[] tag = meta.getRailTag(c);
                if (tag == null) {
                    continue;
                }
                var root = smc.smedit.ent.logic.TagLogic.readFile(new java.io.ByteArrayInputStream(tag), true);
                assertArrayEquals(tag, smc.smedit.ship.logic.RailTag.encode(root), d.getName() + "/" + c);
                RailPose.Dock dock = RailPose.dock(tag);
                if (dock == null) {
                    continue;
                }
                // Rebuilt from the same blocks, at rest: the same pose as the game's tag at rest.
                byte[] rebuilt = smc.smedit.ship.logic.RailTag.docked(tag, "P", "C", dock.rail(), dock.docker());
                assertArrayEquals(RailPose.childToParent(dock.rail(), dock.docker()),
                        RailPose.childToParent(rebuilt), 1e-6, d.getName() + "/" + c);
                byte[] fresh = smc.smedit.ship.logic.RailTag.docked(null, "P", "C", dock.rail(), dock.docker());
                assertArrayEquals(RailPose.childToParent(rebuilt), RailPose.childToParent(fresh), 1e-9);
                checked++;
            }
        }
        assumeTrue(checked > 0, "no docks in this install");
    }

    @Test
    void railBlocksInTheGridMatchTheirTags() throws Exception {
        File src = new File(home(), "blueprints/Tovitaah Class Frigate Mk6 WIP");
        assumeTrue(new File(src, "ATTACHED_2/header.smbph").isFile(), "fixture not present");
        Loaded l = open(src);
        for (SceneObject k : l.kids()) {
            RailPose.Dock d = l.model().railDock(k);
            Block rail = l.root().getGrid().get(d.rail().pos());
            Block docker = k.getGrid().get(d.docker().pos());
            assertEquals(d.rail().type(), rail.getBlockID(), k.getAttachedName());
            assertEquals(d.rail().orientation(), rail.getOrientation(), k.getAttachedName() + " rail orientation");
            assertEquals(d.docker().type(), docker.getBlockID());
            assertEquals(d.docker().orientation(), docker.getOrientation(), k.getAttachedName() + " docker orientation");
            // The rail it sits on is offered back as a spot, at the same pose.
            RailPose.Piece seen = l.model().railSpots(k).stream().filter(s -> s.parent() == l.root())
                    .map(SceneModel.RailSpot::rail).filter(r -> r.pos().equals(d.rail().pos())).findFirst().orElseThrow();
            assertEquals(d.rail(), seen);
        }
    }

    @Test
    void undockedChildDocksOnAnotherRailAndIsSaved(@TempDir File tmp) throws Exception {
        Loaded l = open(isanth());
        SceneObject child = l.kids().get(0);
        RailPose.Piece was = l.model().railDock(child).rail();
        l.model().setDockParent(child, null);

        SceneModel.RailSpot spot = l.model().railSpots(child).stream()
                .filter(s -> s.parent() == l.root() && !s.rail().pos().equals(was.pos())).findFirst().orElseThrow();
        var expected = l.model().dockedTransform(child, spot);
        l.model().dockTo(child, spot);
        assertEquals(l.root().getId(), child.getDockParentId());
        assertEquals("ATTACHED_0", child.getAttachedName(), "takes the free folder name");
        assertEquals(expected, child.getTransform());
        assertEquals(spot.rail(), l.model().railDock(child).rail());

        // Slide on to another rail of the same parent: same folder.
        SceneModel.RailSpot next = l.model().railSpots(child).stream()
                .filter(s -> s.parent() == l.root() && !s.rail().pos().equals(spot.rail().pos())).findFirst().orElseThrow();
        l.model().dockTo(child, next);
        assertEquals("ATTACHED_0", child.getAttachedName());

        File out = new File(tmp, "Copy");
        SceneLogic.writeBlueprintTree(l.model().getScene(), l.root(), out);
        Blueprint reread = BlueprintLogic.readBlueprint(out, new SceneRoundTripTest.NoopCallback());
        assertEquals(1, reread.getChildren().size());
        RailPose.Dock d = RailPose.dock(reread.getMeta().getRailTag("ATTACHED_0"));
        assertEquals(next.rail(), d.rail());
    }

    /** The install's Isanth with its docked module (five free rails on the hull). */
    private static File isanth() {
        File src = new File(home(), "blueprints/Isanth Type-PNR-25-M");
        assumeTrue(new File(src, "ATTACHED_0/header.smbph").isFile(), "fixture not present");
        return src;
    }

    @Test
    void railRuleMatchesTheGame() {
        home();
        assertTrue(RailPose.isRail(smc.smedit.data.Blocks.RAIL_BASIC.getId()));
        assertTrue(RailPose.isRail(smc.smedit.data.Blocks.RAIL_TURRET_AXIS.getId()));
        assertTrue(RailPose.isRail(smc.smedit.data.Blocks.RAIL_ROTATOR_CLOCK_WISE.getId()));
        assertFalse(RailPose.isRail(smc.smedit.data.Blocks.RAIL_DOCKER.getId()));
        assertFalse(RailPose.isRail(smc.smedit.data.Blocks.SHIPYARD_CORE_ANCHOR.getId()));
        assertFalse(RailPose.isRail(smc.smedit.data.Blocks.PICKUP_POINT.getId()));
        assertFalse(RailPose.isRail(smc.smedit.data.Blocks.SHIP_CORE.getId()));
        // No orientable block drawn as a 3D model counts as a track.
        for (short id : smc.smedit.ui.BlockTypeColors.BLOCK_LOD_SHAPE.keySet()) {
            if (id != smc.smedit.data.Blocks.RAIL_TURRET_AXIS.getId()) {
                assertFalse(RailPose.isRail(id), "LOD block " + id);
            }
        }
    }

    @Test
    void railBoundsAreRecomputedOnlyWhenADockChanged(@TempDir File tmp) throws Exception {
        Loaded l = open(isanth());
        float[] stored = l.root().getMeta().getRailBounds();

        File same = new File(tmp, "Same");
        SceneLogic.writeBlueprintTree(l.model().getScene(), l.root(), same);
        assertArrayEquals(stored, BlueprintMeta.read(new File(same, "meta.smbpm")).getRailBounds(), "untouched");

        SceneObject child = l.kids().get(0);
        RailPose.Piece was = l.model().railDock(child).rail();
        SceneModel.RailSpot spot = l.model().railSpots(child).stream()
                .filter(s -> !s.rail().pos().equals(was.pos())).findFirst().orElseThrow();
        l.model().dockTo(child, spot); // onto another rail: the root's tree changed
        File out = new File(tmp, "Changed");
        SceneLogic.writeBlueprintTree(l.model().getScene(), l.root(), out);
        assertArrayEquals(SceneLogic.railBounds(l.model().getScene(), l.root()),
                BlueprintMeta.read(new File(out, "meta.smbpm")).getRailBounds(), 1e-4f);
    }

    @Test
    void dockEditsUndoAndRedoInOrderWithGridEdits() throws Exception {
        File src = new File(home(), "blueprints/Tovitaah Class Frigate Mk6 WIP");
        assumeTrue(new File(src, "ATTACHED_2/header.smbph").isFile(), "fixture not present");
        Loaded l = open(src);
        SceneModel m = l.model();
        SceneObject child = l.kids().get(2);
        var pose = new smc.smedit.vecmath.Matrix4f(child.getTransform());
        byte[] tag = l.root().getMeta().getRailTag("ATTACHED_2");

        m.setDockParent(child, null);
        assertEquals(null, l.root().getMeta().getRailTag("ATTACHED_2"));
        smc.smedit.data.UndoBuffer grid = new smc.smedit.data.UndoBuffer();
        grid.checkpoint(child.getGrid()); // a later block edit (on a grid small enough to snapshot)

        assertFalse(m.undoDockIfLatest(grid), "the grid edit is newer");
        grid.undo(child.getGrid());
        assertTrue(m.undoDockIfLatest(grid));
        assertEquals(l.root().getId(), child.getDockParentId());
        assertEquals("ATTACHED_2", child.getAttachedName());
        assertEquals(pose, child.getTransform());
        assertArrayEquals(tag, l.root().getMeta().getRailTag("ATTACHED_2"));

        assertTrue(m.redoDockIfNext(grid), "redo the undock before the grid edit");
        assertEquals(null, child.getDockParentId());
        assertTrue(m.undoDockIfLatest(grid));

        // Turret aim on a turret child.
        SceneObject turret = l.kids().stream().filter(k -> m.railDock(k).onTurretAxis()).findFirst().orElseThrow();
        double aim = m.railDock(turret).turretDegrees();
        m.setTurretDegrees(turret, aim + 45);
        assertEquals(aim + 45, m.railDock(turret).turretDegrees(), 1e-3);
        assertTrue(m.undoDockIfLatest(grid));
        assertEquals(aim, m.railDock(turret).turretDegrees(), 1e-3);
        assertTrue(m.redoDockIfNext(grid));
        assertEquals(aim + 45, m.railDock(turret).turretDegrees(), 1e-3);

        // A new edit drops every redo.
        assertTrue(m.undoDockIfLatest(grid));
        grid.checkpoint(child.getGrid());
        assertFalse(m.redoDockIfNext(grid));
    }

    @Test
    void blueprintFromTheLibraryDocksOntoAFreeRail(@TempDir File tmp) throws Exception {
        Loaded l = open(isanth());
        assertTrue(l.model().hasFreeRails(l.root()));
        // The module's own folder is a blueprint with a docker: import it as a new object, as the
        // chooser does (loaded state registered against its grid), and dock it on a free rail.
        File module = new File(isanth(), "ATTACHED_0");
        Blueprint bp = BlueprintLogic.readBlueprint(module, new SceneRoundTripTest.NoopCallback());
        SparseMatrix<Block> grid = ShipLogic.getBlocks(bp.getData());
        l.sm().setLoadedMeta(bp.getMeta(), grid);
        SceneObject o = l.model().importObject("Spare module", grid, bp.getKind());
        assertEquals(bp.getMeta(), o.getMeta(), "keeps what was loaded with it");

        SceneModel.RailSpot spot = l.model().railSpots(o).stream().filter(s -> s.parent() == l.root())
                .findFirst().orElseThrow();
        l.model().dockTo(o, spot);
        assertEquals("ATTACHED_1", o.getAttachedName(), "next to the module already there");

        File out = new File(tmp, "Copy");
        SceneLogic.writeBlueprintTree(l.model().getScene(), l.root(), out);
        Blueprint reread = BlueprintLogic.readBlueprint(out, new SceneRoundTripTest.NoopCallback());
        assertEquals(List.of("ATTACHED_0", "ATTACHED_1"), reread.getMeta().getChildFolders());
        assertEquals(grid.size(), ShipLogic.getBlocks(reread.getChildren().get(1).getData()).size());
        assertEquals(spot.rail(), RailPose.dock(reread.getMeta().getRailTag("ATTACHED_1")).rail());
    }

    @Test
    void importedBlueprintBringsItsDockedChildrenAndCancelRemovesThemAll() throws Exception {
        File src = new File(home(), "blueprints/Tovitaah Class Frigate Mk6 WIP");
        assumeTrue(new File(src, "ATTACHED_0/ATTACHED_0/header.smbph").isFile(), "fixture not present");
        Loaded l = open(isanth());
        int before = l.model().getScene().getObjects().size();
        Blueprint bp = BlueprintLogic.readBlueprint(src, new SceneRoundTripTest.NoopCallback());
        SparseMatrix<Block> grid = ShipLogic.getBlocks(bp.getData());
        l.sm().setLoadedMeta(bp.getMeta(), grid);
        l.sm().setLoadedChildren(bp.getChildren(), grid);
        SceneObject o = l.model().importObject("Tovitaah", grid, bp.getKind());
        assertEquals(before + 1 + 3 + 2, l.model().getScene().getObjects().size(), "with its docked tree");
        for (SceneObject k : l.model().getScene().childrenOf(o.getId())) {
            assertEquals(RailPose.sceneTransform(o.getTransform(),
                    RailPose.childToParent(o.getMeta().getRailTag(k.getAttachedName()))), k.getTransform(),
                    "placed on the imported object where it sits");
        }
        l.model().removeWithDocked(o);
        assertEquals(before, l.model().getScene().getObjects().size());
    }

    /** Where the docker block's centre lands in the parent (centred space). */
    private static double[] dockerInParent(byte[] tag, RailPose.Dock dock) {
        double[] m = RailPose.childToParent(tag);
        var p = dock.docker().pos();
        double x = p.x - 16, y = p.y - 16, z = p.z - 16;
        return new double[]{
            m[0] * x + m[1] * y + m[2] * z + m[3],
            m[4] * x + m[5] * y + m[6] * z + m[7],
            m[8] * x + m[9] * y + m[10] * z + m[11]};
    }

    @Test
    void undockedChildIsLeftOutOfTheSavedBlueprint(@TempDir File tmp) throws Exception {
        File src = new File(home(), "blueprints/Tovitaah Class Frigate Mk6 WIP");
        assumeTrue(new File(src, "ATTACHED_2/header.smbph").isFile(), "fixture not present");
        Loaded l = open(src);
        SceneObject last = l.kids().get(2);
        var before = new smc.smedit.vecmath.Matrix4f(last.getTransform());

        l.model().setDockParent(last, null);
        assertEquals(null, last.getDockParentId());
        assertEquals(null, last.getAttachedName());
        assertEquals(before, last.getTransform(), "stays where it was");

        File out = new File(tmp, "Copy");
        SceneLogic.writeBlueprintTree(l.model().getScene(), l.root(), out);
        Blueprint reread = BlueprintLogic.readBlueprint(out, new SceneRoundTripTest.NoopCallback());
        assertEquals(List.of("ATTACHED_0", "ATTACHED_1"), reread.getMeta().getChildFolders());
        assertEquals(2, reread.getChildren().size());
        assertFalse(new File(out, "ATTACHED_2").exists());
    }

    @Test
    void rotatorAngleIsWrittenToADisplayModuleBesideIt(@TempDir File tmp) throws Exception {
        File[] dirs = new File(home(), "blueprints").listFiles();
        // Smallest first: loading the whole tree of a big blueprint needs more heap than tests get.
        java.util.Arrays.sort(dirs, java.util.Comparator.comparingLong(RailDockEditingTest::size));
        int enclosed = 0;
        for (File d : dirs) {
            String folder = rotatorChild(d);
            if (folder == null) {
                continue;
            }
            Loaded l = open(d);
            SceneObject child = l.kids().stream().filter(k -> folder.equals(k.getAttachedName())).findFirst().orElseThrow();
            try {
                l.model().setRotatorDegrees(child, 37.5f);
            } catch (java.io.IOException e) {
                enclosed++; // no display module and no room for one: the user is told to place it
                continue;
            }
            assertEquals(37.5f, l.model().rotatorDegrees(child));
            // The Inspector's lookups: the rotator lists what's on it, and its display points back to it.
            RailPose.Dock dock = l.model().railDock(child);
            assertTrue(l.model().dockedOn(l.root(), dock.rail().pos()).contains(child));
            Point3i display = l.model().rotatorDisplayOf(child);
            assertNotNull(display);
            assertEquals(child, l.model().rotatorDrivenBy(l.root(), display));
            assertEquals(null, l.model().rotatorDrivenBy(l.root(), dock.rail().pos()), "the rail itself drives nothing");
            l.model().setRotatorDegrees(child, 120);
            assertEquals(120f, l.model().rotatorDegrees(child), "reuses the same display module");
            l.model().undoDockIfLatest(null);
            assertEquals(37.5f, l.model().rotatorDegrees(child), "undo restores the text");
            l.model().redoDockIfNext(null);

            File out = new File(tmp, "Copy");
            SceneLogic.writeBlueprintTree(l.model().getScene(), l.root(), out);
            Blueprint reread = BlueprintLogic.readBlueprint(out, new SceneRoundTripTest.NoopCallback());
            assertTrue(reread.getMeta().getText(ShipLogic.getBlocks(reread.getData())).containsValue("120"));
            return;
        }
        assumeTrue(false, "no usable rotator docks in this install (" + enclosed + " enclosed)");
    }

    /** A direct child folder of {@code d} docked on a rotator, with text that can be edited, or null. */
    private static String rotatorChild(File d) {
        try {
            BlueprintMeta meta = BlueprintMeta.read(new File(d, "meta.smbpm"));
            for (String c : meta.getChildFolders()) {
                RailPose.Dock dock = RailPose.dock(meta.getRailTag(c));
                if (dock != null && dock.onRotator() && meta.canSetText()
                        && new File(d, c + "/header.smbph").isFile()) {
                    return c;
                }
            }
        } catch (Exception e) {
            // not a usable blueprint
        }
        return null;
    }

    private static long size(File f) {
        File[] fs = f.listFiles();
        long n = f.length();
        for (File c : fs == null ? new File[0] : fs) {
            n += size(c);
        }
        return n;
    }

    private record Loaded(SceneModel model, SceneObject root, List<SceneObject> kids, StarMade sm) {
    }

    private static Loaded open(File src) throws Exception {
        Blueprint bp = BlueprintLogic.readBlueprint(src, new SceneRoundTripTest.NoopCallback());
        StarMade sm = new StarMade();
        SceneModel model = new SceneModel(sm);
        SparseMatrix<Block> grid = ShipLogic.getBlocks(bp.getData());
        sm.setLoadedMeta(bp.getMeta(), grid);
        sm.setLoadedChildren(bp.getChildren(), grid);
        SceneObject root = model.openEntity(src.getName(), grid, null);
        return new Loaded(model, root, model.getScene().childrenOf(root.getId()), sm);
    }
}
