package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.DeflaterOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.BlueprintFixtures;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

class BlueprintMetaTest {

    @Test
    void realBlueprintMetaWritesBackByteForByte(@TempDir Path tmp) throws IOException {
        File bp = BlueprintFixtures.blueprint("Isanth Type-PNR-25-B");
        assumeTrue(bp != null, "fixture not present");
        byte[] orig = Files.readAllBytes(new File(bp, "meta.smbpm").toPath());
        BlueprintMeta meta = BlueprintMeta.read(orig);
        assertTrue(meta.canSetText(), "manager tag scannable");
        meta.write(tmp.toFile());
        assertArrayEquals(orig, Files.readAllBytes(tmp.resolve("meta.smbpm")));
    }

    @Test
    void modMappingsTravelWithMetaAndParse(@TempDir Path tmp) throws IOException {
        Path src = Files.createDirectories(tmp.resolve("src"));
        Files.write(src.resolve("meta.smbpm"), new byte[]{0, 0, 0, 5, 1});
        // Older StarLoader deflated the file; current builds write plain text.
        ByteArrayOutputStream deflated = new ByteArrayOutputStream();
        try (DeflaterOutputStream z = new DeflaterOutputStream(deflated)) {
            z.write("MyMod~Plasma Block~1830\nbad line\nMyMod~Glow~1831\n".getBytes());
        }
        Files.write(src.resolve(BlueprintMeta.MOD_MAPPINGS), deflated.toByteArray());

        BlueprintMeta meta = BlueprintMeta.read(src.resolve("meta.smbpm").toFile());
        assertEquals(Map.of((short) 1830, "MyMod~Plasma Block", (short) 1831, "MyMod~Glow"), meta.getModBlocks());

        Path dst = Files.createDirectories(tmp.resolve("dst")); // Save As to a new folder
        meta.write(dst.toFile());
        assertArrayEquals(deflated.toByteArray(), Files.readAllBytes(dst.resolve(BlueprintMeta.MOD_MAPPINGS)));

        Files.writeString(src.resolve(BlueprintMeta.MOD_MAPPINGS), "MyMod~Glow~1900\n");
        assertEquals(Map.of((short) 1900, "MyMod~Glow"),
                BlueprintMeta.read(src.resolve("meta.smbpm").toFile()).getModBlocks());
    }

    @Test
    void putTextReplacesOnlyGivenPositionsAndKeepsEverythingElse(@TempDir Path tmp) throws IOException {
        // An older-build duplicate keyed by block type (479) beside the orientation-keyed live entry.
        long live = (2L << 48) | TemplateLogic.pack(1, 2, 3);
        long legacy = (479L << 48) | TemplateLogic.pack(1, 2, 3);
        long other = TemplateLogic.pack(-4, 0, 9);
        byte[] orig = meta(false, new long[]{legacy, live, other}, new String[]{"old", "live", "keep"});
        BlueprintMeta meta = BlueprintMeta.read(orig);

        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(1, 2, 3, display(2));
        grid.set(7, 7, 7, display(5));
        assertEquals("live", meta.getText(grid).get(new Point3i(1, 2, 3)), "orientation-keyed entry wins");
        assertEquals("keep", meta.getText(grid).get(new Point3i(-4, 0, 9)), "text on an empty cell is still reported");

        meta.putText(Map.of(), grid);
        meta.write(tmp.toFile());
        assertArrayEquals(orig, Files.readAllBytes(tmp.resolve("meta.smbpm")), "no-op put is byte-exact");

        meta.putText(Map.of(new Point3i(7, 7, 7), "new", new Point3i(1, 2, 3), "replaced", new Point3i(0, 0, 0), "air"), grid);
        Map<Long, String> raw = meta.rawText();
        assertEquals(Map.of(other, "keep", (5L << 48) | TemplateLogic.pack(7, 7, 7), "new", live, "replaced"), raw,
                "both old entries at (1,2,3) replaced by one; text on air dropped; the rest untouched");
        assertEquals(3, BlueprintMeta.read(writeTo(meta, tmp)).rawText().size(), "survives a write/read");
    }

    @Test
    void dropsDockSectionWhenChildFolderIsMissing(@TempDir Path tmp) throws IOException {
        byte[] orig = meta(true, new long[0], new String[0]);
        BlueprintMeta meta = BlueprintMeta.read(orig);

        File withChild = tmp.resolve("same").toFile();
        new File(withChild, "ATTACHED_0").mkdirs();
        meta.write(withChild);
        assertArrayEquals(orig, Files.readAllBytes(new File(withChild, "meta.smbpm").toPath()));

        File saveAs = tmp.resolve("other").toFile();
        saveAs.mkdirs();
        meta.write(saveAs);
        assertArrayEquals(meta(false, new long[0], new String[0]),
                Files.readAllBytes(new File(saveAs, "meta.smbpm").toPath()), "only the dock section is dropped");
    }

    @Test
    void rejectsPre32Meta() {
        assertThrows(IOException.class, () -> BlueprintMeta.read(new byte[]{0, 0, 0, 0, 1}));
    }

    @Test
    void textIsReadOnlyWhenManagerHoldsAnUnknownSerializable() throws IOException {
        byte[] orig = meta(false, new long[0], new String[0]);
        orig[4 + 1 + 2 + 1 + 2 + "container".length()] = -14; // first member: unnamed SERIALIZABLE…
        orig[4 + 1 + 2 + 1 + 2 + "container".length() + 1] = 0; // …of factory 0 (ControlElementMapper)
        BlueprintMeta meta = BlueprintMeta.read(orig);
        assertFalse(meta.canSetText());
        assertThrows(IOException.class, () -> meta.putText(Map.of(), new SparseMatrix<>()));
    }

    @Test
    void moveTextShiftsEveryEntryAndKeepsOrientation() throws IOException {
        long a = (2L << 48) | TemplateLogic.pack(1, 2, 3);
        long b = TemplateLogic.pack(-4, 0, 9);
        BlueprintMeta meta = BlueprintMeta.read(meta(false, new long[]{a, b}, new String[]{"a", "b"}));
        meta.moveText(new Point3i(-1, 5, 0));
        assertEquals(Map.of((2L << 48) | TemplateLogic.pack(0, 7, 3), "a", TemplateLogic.pack(-5, 5, 9), "b"), meta.rawText());
    }

    @Test
    void shiftedRailTagMovesOnlyTheChosenSide() {
        RailPose.Piece rail = new RailPose.Piece(new Point3i(16, 20, 16), (short) 662, 0);
        RailPose.Piece docker = new RailPose.Piece(new Point3i(16, 16, 15), (short) 663, 2);
        byte[] tag = RailTag.docked(null, "P", "C", rail, docker);
        assertArrayEquals(tag, RailTag.shifted(tag, true, new Point3i(0, 0, 0)), "zero shift is byte-exact");

        byte[] parentSide = RailTag.shifted(tag, true, new Point3i(1, -2, 3));
        RailPose.Dock parentMoved = RailPose.dock(parentSide);
        assertEquals(new Point3i(17, 18, 19), parentMoved.rail().pos());
        assertEquals(docker.pos(), parentMoved.docker().pos());
        // Same as docking there in the first place, docking cell included.
        assertArrayEquals(RailTag.docked(null, "P", "C", parentMoved.rail(), docker), parentSide);

        RailPose.Dock childMoved = RailPose.dock(RailTag.shifted(tag, false, new Point3i(1, -2, 3)));
        assertEquals(rail.pos(), childMoved.rail().pos());
        assertEquals(new Point3i(17, 14, 18), childMoved.docker().pos());
        assertEquals(null, RailTag.shifted(new byte[]{0, 0, -1, 0}, true, new Point3i(1, 1, 1)), "not a dock");
    }

    private static File writeTo(BlueprintMeta meta, Path tmp) throws IOException {
        File dir = Files.createTempDirectory(tmp, "w").toFile();
        meta.write(dir);
        return new File(dir, "meta.smbpm");
    }

    private static Block display(int orientation) {
        Block b = new Block((short) 479);
        b.setOrientation((short) orientation);
        return b;
    }

    /**
     * A v5 meta: optional dock section naming {@code x/ATTACHED_0}, a cargo section, then a manager tag
     * {@code container} whose first six members are unnamed INTs and the seventh the text map.
     */
    static byte[] meta(boolean dock, long[] keys, String[] texts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(5);
        if (dock) {
            out.writeByte(BlueprintMeta.DOCKING);
            out.writeInt(1);
            out.writeUTF("x/ATTACHED_0");
            for (int i = 0; i < 6; i++) {
                out.writeInt(i);
            }
            out.writeShort(7);
            out.writeByte(-1);
        }
        out.writeByte(BlueprintMeta.CARGO);
        out.writeByte(0);
        out.writeByte(BlueprintMeta.SEG_MANAGER);
        out.writeShort(0);
        out.writeByte(13);
        out.writeUTF("container");
        for (int i = 0; i < 6; i++) {
            out.writeByte(-3);
            out.writeInt(i);
        }
        out.writeByte(-13);
        for (int i = 0; i < keys.length; i++) {
            out.writeByte(-13);
            out.writeByte(-4);
            out.writeLong(keys[i]);
            out.writeByte(-8);
            out.writeUTF(texts[i]);
            out.writeByte(0);
        }
        out.writeByte(0);
        out.writeByte(-1); // a member after text, untouched
        out.writeByte(9);
        out.writeByte(0); // end of container
        return bytes.toByteArray();
    }
}
