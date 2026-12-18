package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.zip.Deflater;

import net.jpountz.lz4.LZ4Factory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.BlueprintFixtures;
import smc.smedit.data.SparseMatrix;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Data;
import smc.smedit.ship.data.Smd3Segment;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

class Smd3LogicTest {

    // ---- hermetic: build a synthetic .smd3 and read known values back ----

    @Test
    void decodesKnownBlocksFromSyntheticSmd3() throws IOException {
        // rows: {localX, localY, localZ, id, hp, active(0/1), orientation}
        byte[] file = singleSegmentSmd3(0, 0, 0, new int[][] {
            {0, 0, 0, 1, 50, 0, 0},     // core-ish, hp 50, orient 0
            {1, 0, 0, 5, 127, 1, 23},   // max hp (7 bits), active, orient 23
            {0, 1, 0, 2047, 0, 0, 31},  // max id (11 bits), orient 31 (5 bits)
        });

        List<Smd3Segment> segs = Smd3Logic.readSegments(file);
        assertEquals(1, segs.size(), "one present segment");

        Smd3Segment s = segs.get(0);
        assertEquals(0, s.x);
        assertEquals(0, s.y);
        assertEquals(0, s.z);
        assertEquals(3, s.blockCount(), "non-empty blocks");

        Block core = s.get(0, 0, 0);
        assertNotNull(core);
        assertEquals(1, core.getBlockID());
        assertEquals(50, core.getHitPoints());
        assertFalse(core.isActive());
        assertEquals(0, core.getOrientation());

        Block armor = s.get(1, 0, 0);
        assertEquals(5, armor.getBlockID());
        assertEquals(127, armor.getHitPoints());
        assertTrue(armor.isActive());
        assertEquals(23, armor.getOrientation());

        Block maxId = s.get(0, 1, 0);
        assertEquals(2047, maxId.getBlockID());
        assertEquals(0, maxId.getHitPoints());
        assertEquals(31, maxId.getOrientation());

        assertNull(s.get(5, 5, 5), "air stays null");
    }

    @Test
    void rejectsWrongContainerVersion() {
        byte[] file = new byte[Smd3Logic.HEADER_SIZE];
        file[0] = 1; // older than any .smd3 container the game wrote (2 onwards)
        IOException e = assertThrows(IOException.class, () -> Smd3Logic.readSegments(file));
        assertTrue(e.getMessage().toLowerCase().contains("version"), e.getMessage());
    }

    @Test
    void mapsSegmentsToAbsoluteBlocksViaModel() throws IOException {
        // Segment at absolute origin (32, 0, 64); one block in the base sub-chunk
        // and one in the +16 x sub-chunk, to exercise the 32³ -> 8×16³ split.
        byte[] file = singleSegmentSmd3(32, 0, 64, new int[][] {
            {1, 2, 3, 5, 100, 0, 7},    // local (1,2,3)  -> abs (33, 2, 67)
            {17, 0, 0, 8, 50, 1, 2},    // local (17,0,0) -> abs (49, 0, 64), sub-chunk cx=16
        });

        Data data = Smd3Logic.readData(new ByteArrayInputStream(file));
        Map<Point3i, Data> map = new HashMap<>();
        map.put(new Point3i(1, 0, 2), data); // map key is unused by getBlocks
        SparseMatrix<Block> grid = ShipLogic.getBlocks(map);

        Block b1 = grid.get(33, 2, 67);
        assertNotNull(b1, "block at abs (33,2,67)");
        assertEquals(5, b1.getBlockID());
        assertEquals(7, b1.getOrientation());

        Block b2 = grid.get(49, 0, 64);
        assertNotNull(b2, "block at abs (49,0,64) from the +16 sub-chunk");
        assertEquals(8, b2.getBlockID());
        assertTrue(b2.isActive());

        assertNull(grid.get(0, 0, 0), "empty space stays empty");
    }

    @Test
    void roundTripsGridThroughSmd3() throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, block(1, 25, false, 0));    // segment origin (0,0,0)
        grid.set(1, 2, 3, block(5, 100, false, 7));   // same segment
        grid.set(40, 0, 0, block(8, 50, true, 2));    // segment origin (32,0,0)

        List<Smd3Segment> segs = Smd3Logic.segmentsFromGrid(grid);
        assertEquals(2, segs.size(), "two distinct 32³ segments");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Smd3Logic.writeRegionFile(segs, baos);

        SparseMatrix<Block> rt = ShipLogic.getBlocks(Map.of(new Point3i(0, 0, 0),
                Smd3Logic.toData(Smd3Logic.readSegments(baos.toByteArray()))));

        assertEquals(grid.size(), rt.size(), "block count preserved");
        assertBlock(rt.get(0, 0, 0), 1, 25, false, 0);
        assertBlock(rt.get(1, 2, 3), 5, 100, false, 7);
        assertBlock(rt.get(40, 0, 0), 8, 50, true, 2);
        assertNull(rt.get(9, 9, 9));
    }

    @Test
    void writeFilesThenReadFilesRoundTripsAcrossRegions(@TempDir Path tmp) throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(1, 1, 1, block(3, 60, false, 4));      // region (0,0,0)
        grid.set(600, 0, 0, block(5, 20, true, 1));     // segment 18 -> region (1,0,0)

        File dir = tmp.toFile();
        Smd3Logic.writeFiles(grid, dir, "TestShip");

        File[] smd3 = dir.listFiles((d, n) -> n.endsWith(".smd3"));
        assertNotNull(smd3);
        assertEquals(2, smd3.length, "two region files for two regions");

        Map<Point3i, Data> data = DataLogic.readFiles(dir, "TestShip", new NoopCallback());
        SparseMatrix<Block> rt = ShipLogic.getBlocks(data);

        assertEquals(grid.size(), rt.size());
        assertBlock(rt.get(1, 1, 1), 3, 60, false, 4);
        assertBlock(rt.get(600, 0, 0), 5, 20, true, 1);
    }

    private static Block block(int id, int hp, boolean active, int orient) {
        Block b = new Block();
        b.setBlockID((short) id);
        b.setHitPoints((short) hp);
        b.setActive(active);
        b.setOrientation((short) orient);
        return b;
    }

    private static void assertBlock(Block b, int id, int hp, boolean active, int orient) {
        assertNotNull(b);
        assertEquals(id, b.getBlockID());
        assertEquals(hp, b.getHitPoints());
        assertEquals(active, b.isActive());
        assertEquals(orient, b.getOrientation());
    }

    // ---- integration: real StarMade fixture, skipped when the source isn't present ----

    @Test
    void readsRealIsanthFixtureIfAvailable() throws IOException {
        File bp = BlueprintFixtures.blueprint("Isanth Type-PNR-25-B");
        File fixture = bp != null
                ? new File(bp, "DATA/Isanth Type-PNR-25-B.0.0.0.smd3")
                : new File("/home/videogoose/Projects/StarMade/src/main/resources/"
                        + "blueprints-default/Isanth Type-PNR-25-B/DATA/Isanth Type-PNR-25-B.0.0.0.smd3");
        assumeTrue(fixture.isFile(), "StarMade fixture not present; skipping");

        List<Smd3Segment> segs;
        try (InputStream in = new FileInputStream(fixture)) {
            segs = Smd3Logic.readSegments(in);
        }
        assertEquals(2, segs.size(), "Isanth has two present segments");
        assertTrue(segs.stream().anyMatch(s -> s.x == 0 && s.y == 0 && s.z == 0), "segment at (0,0,0)");
        assertTrue(segs.stream().anyMatch(s -> s.x == 0 && s.y == 0 && s.z == 32), "segment at (0,0,32)");

        int total = 0;
        for (Smd3Segment s : segs) {
            total += s.blockCount();
            for (Block[][] plane : s.getBlocks()) {
                for (Block[] col : plane) {
                    for (Block b : col) {
                        if (b != null) {
                            assertTrue(b.getBlockID() >= 1 && b.getBlockID() <= 2047,
                                    "block id out of range: " + b.getBlockID());
                            assertTrue(b.getOrientation() >= 0 && b.getOrientation() <= 31,
                                    "orientation out of range: " + b.getOrientation());
                        }
                    }
                }
            }
        }
        assertTrue(total > 10, "expected a real ship, got " + total + " blocks");
    }

    // ---- version 7 (4-byte blocks, LZ4) and compact encodings ----

    @Test
    void decodesV7FourByteBlocks() throws IOException {
        ByteBuffer raw = ByteBuffer.allocate(Smd3Logic.V7_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        raw.putInt(0, 1 | 50 << 13);                                    // (0,0,0) id 1 hp 50
        raw.putInt(4, 8191 | 127 << 13 | 1 << 20 | 31 << 21 | 63 << 26); // (1,0,0) all fields maxed
        raw.putInt(32 * 4, 1962 | 9 << 26);                             // (0,1,0) new id, extra 9
        byte[] lz4 = LZ4Factory.safeInstance().fastCompressor().compress(raw.array());
        ByteBuffer payload = ByteBuffer.allocate(4 + lz4.length);
        payload.putInt(22); // StarMade writes a dummy value here
        payload.put(lz4);

        List<Smd3Segment> segs = Smd3Logic.readSegments(file(7, 0, 0, 0, 1, payload.array()));
        Smd3Segment s = segs.get(0);
        assertEquals(3, s.blockCount());
        assertBlock(s.get(0, 0, 0), 1, 50, false, 0);
        Block max = s.get(1, 0, 0);
        assertBlock(max, 8191, 127, true, 31);
        assertEquals(63, max.getExtra());
        assertEquals(1962, s.get(0, 1, 0).getBlockID());
        assertEquals(9, s.get(0, 1, 0).getExtra());
    }

    @Test
    void decodesSingleAndBitmapSegments() throws IOException {
        // SINGLE: every block is the same value.
        Smd3Segment single = Smd3Logic.readSegments(file(7, 0, 0, 0, Smd3Logic.DATA_TYPE_SINGLE,
                ByteBuffer.allocate(4).putInt(5 | 100 << 13).array())).get(0);
        assertEquals(32 * 32 * 32, single.blockCount());
        assertBlock(single.get(31, 31, 31), 5, 100, false, 0);

        // BITMAP, shift 5 => 1 bit per block: palette {air, id 7}; only block 1 set.
        int[] bits = new int[32768 >> 5];
        bits[0] = 1 << 1;
        ByteBuffer bm = ByteBuffer.allocate(8 + 8 + bits.length * 4);
        bm.putInt(5).putInt(2).putInt(0).putInt(7 | 10 << 13);
        for (int b : bits) {
            bm.putInt(b);
        }
        Smd3Segment bitmap = Smd3Logic.readSegments(file(7, 0, 0, 0, Smd3Logic.DATA_TYPE_BITMAP, bm.array())).get(0);
        assertEquals(1, bitmap.blockCount());
        assertBlock(bitmap.get(1, 0, 0), 7, 10, false, 0);
    }

    @Test
    void decodesV2RecordsAsTheGameMigratesThem() throws IOException {
        // v2: big-endian 3 bytes; type 0-10, hp 11-18, bit 19 = INACTIVE, orientation 20-23.
        byte[] raw = new byte[Smd3Logic.INFLATED_SIZE];
        putV2(raw, 0, 5, 40, true, 3);     // plain block, active
        putV2(raw, 1, 598, 200, false, 3); // corner block, inactive: active bit is orientation bit 5
        Short corner = 598;
        Integer before = BlockTypeColors.BLOCK_STYLE.put(corner, BlockTypeColors.STYLE_CORNER);
        try {
            Smd3Segment seg = Smd3Logic.readSegments(intArrayFile(2, raw)).get(0);
            assertBlock(seg.get(0, 0, 0), 5, 127, true, 3);      // HP reset to full by the v4 -> v5 repair
            assertBlock(seg.get(1, 0, 0), 598, 127, false, 19);  // (3 + 16) % 24
        } finally {
            if (before == null) {
                BlockTypeColors.BLOCK_STYLE.remove(corner);
            } else {
                BlockTypeColors.BLOCK_STYLE.put(corner, before);
            }
        }
    }

    @Test
    void v3RecordsUseTheV6LayoutWithRepairedHp() throws IOException {
        byte[] raw = new byte[Smd3Logic.INFLATED_SIZE];
        int v = 5 | (40 << 11) | (1 << 18) | (7 << 19); // little-endian v6 layout
        raw[0] = (byte) v;
        raw[1] = (byte) (v >> 8);
        raw[2] = (byte) (v >> 16);
        Smd3Segment seg = Smd3Logic.readSegments(intArrayFile(3, raw)).get(0);
        assertBlock(seg.get(0, 0, 0), 5, 127, true, 7);
    }

    @Test
    void preV7CompactRecordsUseTheirOwnLayout() throws IOException {
        // A v6 SINGLE record: the value is in the v6 layout (type 11 bits), not v7's.
        int v6 = 828 | (3 << 11);
        Smd3Segment single = Smd3Logic.readSegments(file(6, 0, 0, 0, Smd3Logic.DATA_TYPE_SINGLE,
                ByteBuffer.allocate(4).putInt(v6).array())).get(0);
        assertBlock(single.get(0, 0, 0), 828, 3, false, 0);
    }

    /** Puts a v2 block (big-endian 3 bytes) at segment index {@code index}. */
    private static void putV2(byte[] raw, int index, int type, int hp, boolean active, int orient) {
        int v = type | (hp << 11) | ((active ? 0 : 1) << 19) | (orient << 20);
        raw[index * 3] = (byte) (v >> 16);
        raw[index * 3 + 1] = (byte) (v >> 8);
        raw[index * 3 + 2] = (byte) v;
    }

    /** A one-segment file whose full-array record has {@code version} and inflates to {@code raw}. */
    private static byte[] intArrayFile(int version, byte[] raw) {
        Deflater deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream zos = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        while (!deflater.finished()) {
            zos.write(tmp, 0, deflater.deflate(tmp));
        }
        deflater.end();
        byte[] zip = zos.toByteArray();
        return file(version, 0, 0, 0, Smd3Logic.DATA_TYPE_INT_ARRAY,
                ByteBuffer.allocate(4 + zip.length).putInt(zip.length).put(zip).array());
    }

    @Test
    void skipsEmptyNoSlotEntries() throws IOException {
        byte[] f = new byte[Smd3Logic.HEADER_SIZE];
        f[0] = 7;
        ByteBuffer.wrap(f).putShort(Integer.BYTES, (short) -1); // offset -1, size 0
        assertTrue(Smd3Logic.readSegments(f).isEmpty());
    }

    @Test
    void roundTripsBothVersions() throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, block(1, 25, false, 0));
        grid.set(40, 3, 2, block(1962, 100, true, 23));
        grid.get(40, 3, 2).setExtra((byte) 5);
        for (int v : new int[] {Smd3Logic.VERSION_6, Smd3Logic.VERSION}) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            Smd3Logic.writeRegionFile(Smd3Logic.segmentsFromGrid(grid), baos, v);
            byte[] bytes = baos.toByteArray();
            assertEquals(v, bytes[0], "container version");
            SparseMatrix<Block> rt = ShipLogic.getBlocks(Map.of(new Point3i(0, 0, 0),
                    Smd3Logic.toData(Smd3Logic.readSegments(bytes))));
            assertBlock(rt.get(0, 0, 0), 1, 25, false, 0);
            assertBlock(rt.get(40, 3, 2), 1962, 100, true, 23);
            assertEquals(v == Smd3Logic.VERSION ? 5 : 0, rt.get(40, 3, 2).getExtra());
        }
    }

    @Test
    void v6RejectsIdsBeyondElevenBits() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(0, 0, 0, block(2048, 1, false, 0));
        assertThrows(IOException.class, () -> Smd3Logic.writeRegionFile(
                Smd3Logic.segmentsFromGrid(grid), new ByteArrayOutputStream(), Smd3Logic.VERSION_6));
    }

    @Test
    void savingOverV6BlueprintKeepsV6AndNewBlueprintsGetV7(@TempDir Path tmp) throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(1, 1, 1, block(3, 60, false, 4));
        File dir = tmp.toFile();

        Smd3Logic.writeFiles(grid, dir, "Ship");
        assertEquals(Smd3Logic.VERSION, firstByte(new File(dir, "Ship.0.0.0.smd3")), "new -> v7");

        Files.write(new File(dir, "Ship.0.0.0.smd3").toPath(),
                singleSegmentSmd3(0, 0, 0, new int[][] {{0, 0, 0, 5, 1, 0, 0}}));
        Smd3Logic.writeFiles(grid, dir, "Ship");
        assertEquals(Smd3Logic.VERSION_6, firstByte(new File(dir, "Ship.0.0.0.smd3")), "v6 stays v6");
    }

    @Test
    void readsRealV7BvrFixture() throws IOException {
        File bp = BlueprintFixtures.blueprint("Isanth Type-BVR-10-SG");
        assumeTrue(bp != null, "BVR fixture not present; skipping");
        Map<Point3i, Data> data = DataLogic.readFiles(new File(bp, "DATA"), bp.getName(), new NoopCallback());
        SparseMatrix<Block> grid = ShipLogic.getBlocks(data);
        assertTrue(grid.size() > 100, "expected a real ship, got " + grid.size());
        boolean core = false;
        for (Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Block b = grid.get(it.next());
            assertTrue(b.getBlockID() > 0 && b.getBlockID() <= 8191);
            core |= b.getBlockID() == 1;
        }
        assertTrue(core, "ship core present");
    }

    private static int firstByte(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return in.read();
        }
    }

    /** One-segment region file: record header + {@code payload} (starting at the 4-byte size field). */
    private static byte[] file(int version, int x, int y, int z, int dataType, byte[] payload) {
        ByteBuffer rec = ByteBuffer.allocate(22 + payload.length);
        rec.put((byte) version).putLong(0L).putInt(x).putInt(y).putInt(z).put((byte) dataType).put(payload);
        byte[] r = rec.array();
        byte[] f = new byte[Smd3Logic.HEADER_SIZE + r.length];
        ByteBuffer fb = ByteBuffer.wrap(f);
        fb.put((byte) version);
        fb.position(Integer.BYTES + localIndex(x, y, z) * 4);
        fb.putShort((short) 1).putShort((short) r.length);
        System.arraycopy(r, 0, f, Smd3Logic.HEADER_SIZE, r.length);
        return f;
    }

    // ---- synthetic .smd3 builder ----

    private static byte[] singleSegmentSmd3(int segX, int segY, int segZ, int[][] blocks) {
        byte[] raw = new byte[Smd3Logic.INFLATED_SIZE];
        for (int[] blk : blocks) {
            int index = blk[2] * 1024 + blk[1] * 32 + blk[0];
            int v = (blk[3] & 0x7FF) | ((blk[4] & 0x7F) << 11) | ((blk[5] & 0x1) << 18) | ((blk[6] & 0x1F) << 19);
            int di = index * 3;
            raw[di] = (byte) v;
            raw[di + 1] = (byte) (v >> 8);
            raw[di + 2] = (byte) (v >> 16);
        }

        Deflater deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        ByteArrayOutputStream zos = new ByteArrayOutputStream();
        byte[] tmp = new byte[8192];
        while (!deflater.finished()) {
            zos.write(tmp, 0, deflater.deflate(tmp));
        }
        deflater.end();
        byte[] zip = zos.toByteArray();

        ByteBuffer rec = ByteBuffer.allocate(Smd3Logic.RECORD_HEADER_SIZE + zip.length);
        rec.put((byte) Smd3Logic.VERSION_6);
        rec.putLong(0L);              // timestamp
        rec.putInt(segX);
        rec.putInt(segY);
        rec.putInt(segZ);
        rec.put((byte) Smd3Logic.DATA_TYPE_INT_ARRAY);
        rec.putInt(zip.length);
        rec.put(zip);
        byte[] record = rec.array();

        byte[] file = new byte[Smd3Logic.HEADER_SIZE + record.length];
        ByteBuffer fb = ByteBuffer.wrap(file);
        fb.put((byte) Smd3Logic.VERSION_6); // container version
        fb.position(Integer.BYTES);        // skip padding to the index table
        int slot = localIndex(segX, segY, segZ);
        fb.position(Integer.BYTES + slot * 4);
        fb.putShort((short) 1);            // offsetBiased = 1 -> sector 0
        fb.putShort((short) record.length); // size = 26 + zipSize
        System.arraycopy(record, 0, file, Smd3Logic.HEADER_SIZE, record.length);
        return file;
    }

    /** StarMade's header slot index for a segment's world origin. */
    private static int localIndex(int wx, int wy, int wz) {
        int x = ((wx >> 5) + 8) & 0xF;
        int y = ((wy >> 5) + 8) & 0xF;
        int z = ((wz >> 5) + 8) & 0xF;
        return z * 256 + y * 16 + x;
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

    @Test
    void oreSurvivesThreeByteRoundTrip() throws IOException {
        final short rock = 1500, hull = 1501;
        BlockTypeColors.BLOCK_RESOURCE_INJECTED.add(rock);
        try {
            Block ore = new Block();
            ore.setBlockID(rock);
            ore.setExtra((byte) 5);
            int v6 = Smd3Logic.encode(ore, Smd3Logic.VERSION_6);
            assertEquals(5, (v6 >>> 19) & 0x1F, "ore index goes in the 3-byte orientation bits");
            Block back = Smd3Logic.decode(v6, Smd3Logic.VERSION_6);
            assertEquals(5, back.getExtra());
            assertEquals(0, back.getOrientation());

            // a non-ore block's orientation is left alone
            Block oriented = new Block();
            oriented.setBlockID(hull);
            oriented.setOrientation((short) 7);
            Block same = Smd3Logic.decode(Smd3Logic.encode(oriented, Smd3Logic.VERSION_6), Smd3Logic.VERSION_6);
            assertEquals(7, same.getOrientation());
            assertEquals(0, same.getExtra());

            ore.setExtra((byte) 40);
            assertThrows(IOException.class, () -> Smd3Logic.encode(ore, Smd3Logic.VERSION_6));
        } finally {
            BlockTypeColors.BLOCK_RESOURCE_INJECTED.remove(rock);
        }
    }
    @Test
    void aFailedSaveLeavesThePreviousBlockDataInPlace(@TempDir Path tmp) throws IOException {
        File dataDir = tmp.toFile();
        SparseMatrix<Block> good = new SparseMatrix<>();
        good.set(16, 16, 16, new Block((short) 1));
        Smd3Logic.writeFiles(good, dataDir, "ship", Smd3Logic.VERSION_6);
        File[] before = dataDir.listFiles();
        assertNotNull(before);
        assertEquals(1, before.length);
        byte[] bytes = Files.readAllBytes(before[0].toPath());

        // An id the v6 format cannot hold: encoding throws after the write has started.
        SparseMatrix<Block> bad = new SparseMatrix<>();
        bad.set(16, 16, 16, new Block((short) 3000));
        assertThrows(IOException.class, () -> Smd3Logic.writeFiles(bad, dataDir, "ship", Smd3Logic.VERSION_6));

        File[] after = dataDir.listFiles();
        assertNotNull(after);
        assertEquals(1, after.length, "no temporary file left behind");
        assertEquals(before[0], after[0]);
        assertTrue(Arrays.equals(bytes, Files.readAllBytes(after[0].toPath())),
                "the old block data is untouched");
    }

    @Test
    void newBlocksSaveAtFullHealth() throws Exception {
        // The game reads this field as a fraction of max HP (127 = full); a new block has no stored HP
        // and must not be written with its config HP, which saved cores and the like damaged.
        Block core = new Block((short) 1);
        for (int version : new int[] {Smd3Logic.VERSION, Smd3Logic.VERSION_6}) {
            Block rt = Smd3Logic.decode(Smd3Logic.encode(core, version), version);
            assertEquals(127, rt.getHitPoints(), "v" + version);
        }
        Block hurt = block(1, 40, false, 0);
        assertEquals(40, Smd3Logic.decode(Smd3Logic.encode(hurt, Smd3Logic.VERSION), Smd3Logic.VERSION).getHitPoints());
    }
}
