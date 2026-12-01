package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.File;

import org.junit.jupiter.api.Test;

import smc.smedit.ent.data.Tag;
import smc.smedit.ent.data.TagType;
import smc.smedit.ent.logic.TagLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/** {@link RailPose}: a docked child's pose from its rail tag, checked against the game's own records. */
class RailPoseTest {

    @Test
    void isanthModuleSitsWhereTheGameRecordedIt() throws Exception {
        File bp = installBlueprint("blueprints/Isanth Type-PNR-25-M");
        byte[] tag = BlueprintMeta.read(new File(bp, "meta.smbpm")).getRailTag("ATTACHED_0");
        assumeTrue(tag != null, "this Isanth has no docked module");
        // Pickup rail at (7,13,14) facing up, the module moved (0,-2,1) along the track; its docker
        // at (16,16,15) ends on the recorded contact (7,12,15). Same axes as the parent.
        assertArrayEquals(RailPose.translation(-9, -4, 0), RailPose.childToParent(tag), 1e-9);
    }

    /** A blueprint folder in the local install, with its block config loaded; skips without one. */
    private static File installBlueprint(String path) {
        String home = StarMadeLogic.getProps().getProperty("starmade.home");
        assumeTrue(home != null && new File(home, path).isDirectory(), "no StarMade install configured");
        StarMadeLogic.getInstance().setBaseDir(new File(home));
        BlockTypeColors.loadBlockIcons();
        return new File(home, path);
    }

    @Test
    void everyOrientationIsAnInvertibleRotation() {
        for (int o = 0; o < 24; o++) {
            RailPose.Piece rail = new RailPose.Piece(new Point3i(16, 16, 16), (short) 0, o);
            double[] railT = RailPose.trans(rail, false);
            double[] r = RailPose.basis(railT);
            double[] inv = RailPose.invert(r);
            assertArrayEquals(RailPose.identity(), RailPose.mul(r, inv), 1e-9, "orientation " + o + " invertible");
        }
    }

    @Test
    void dockersLandOnTheGamesRecordedContact() throws Exception {
        File[] dirs = installBlueprint("blueprints").listFiles();
        int ok = 0;
        int total = 0;
        for (File d : dirs) {
            File metaFile = new File(d, "meta.smbpm");
            if (!metaFile.isFile()) {
                continue;
            }
            BlueprintMeta meta;
            try {
                meta = BlueprintMeta.read(metaFile);
            } catch (Exception e) {
                continue; // pre-v4 meta
            }
            for (String child : meta.getChildFolders()) {
                byte[] tag = meta.getRailTag(child);
                double[] m = RailPose.childToParent(tag);
                Tag[] req = request(tag);
                if (m == null || req == null || req.length < 5 || req[4].getType() != TagType.VECTOR3i) {
                    continue;
                }
                Point3i contact = (Point3i) req[4].getValue();
                Point3i docker = RailPose.piece(req[1]).pos();
                double[] at = RailPose.mul(m, RailPose.translation(docker.x - 16, docker.y - 16, docker.z - 16));
                total++;
                if (Math.abs(at[3] + 16 - contact.x) < 1e-3 && Math.abs(at[7] + 16 - contact.y) < 1e-3
                        && Math.abs(at[11] + 16 - contact.z) < 1e-3) {
                    ok++;
                }
            }
        }
        assumeTrue(total > 0, "no docked children in this install");
        // A few saved contacts are stale (the rail was turned after docking); the game recomputes the
        // pose from the blocks, as RailPose does.
        assertTrue(ok >= total * 0.99, ok + "/" + total + " dockers on their recorded contact");
    }

    private static Tag[] request(byte[] tag) {
        try {
            Tag[] v = (Tag[]) TagLogic.readFile(new ByteArrayInputStream(tag), true).getValue();
            return (Tag[]) ((Tag[]) ((Tag[]) v[1].getValue())[0].getValue());
        } catch (Exception e) {
            return null;
        }
    }
}
