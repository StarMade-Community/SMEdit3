/**
 * Copyright 2014 SMEdit
 * https://github.com/StarMade/SMEdit SMTools
 * https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package smc.smedit.ship.logic;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import net.jpountz.lz4.LZ4Factory;

import smc.smedit.logic.utils.FileUtils;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Chunk;
import smc.smedit.ship.data.Data;
import smc.smedit.ship.data.Smd3Segment;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/**
 * Reader/writer for StarMade's {@code .smd3} region files (32³ segments). The
 * legacy {@code .smd2} (16³) format is still handled by {@link DataLogic}.
 *
 * <p>Container (all scalars big-endian):
 * <pre>
 * byte  version (2–7; older game builds wrote 2 or 3 with the same layout)
 * 3     padding
 * 4096× { short offsetBiased; short size }     // index table (16388 bytes total)
 * then fixed 49152-byte sectors, one per present segment:
 *   byte version; long timestamp; int x; int y; int z; byte dataType; payload
 * </pre>
 * {@code offsetBiased} 0 = absent, -1 = "empty, no slot" (v7), otherwise the
 * sector index + 1. A {@code size} of 0 means empty.
 *
 * <p>Record {@code dataType}: 1 = full block array, 2 = empty, 3 = SINGLE
 * ({@code int} block value filling the segment), 4 = BITMAP (palette + packed
 * indices), 5 = SINGLE_SIDE_EDGE (planet-only, skipped).
 *
 * <p>Full block array payload:
 * <ul>
 * <li><b>v6</b>: {@code int zipSize; zlib[zipSize]} inflating to 32768×3
 * little-endian bytes; type 0–10, hp 11–17, active 18, orientation 19–23.</li>
 * <li><b>v7</b>: {@code int} (StarMade writes a meaningless value here; the
 * real length is the index-table size − 26), then an LZ4 block decompressing
 * to 32768 little-endian ints; type 0–12, hp 13–19, active 20, orientation
 * 21–25, extra 26–31.</li>
 * </ul>
 * Older full-array records are read the way the game migrates them
 * ({@code RemoteSegment}: SegmentData3Byte → SegmentDataIntArray → SegmentData4Byte):
 * <ul>
 * <li><b>v2</b>: zlib → 32768×3 <em>big-endian</em> bytes; type 0–10, hp 11–18, active 19
 * (<em>1 = inactive</em>), orientation 20–23. Corner/tetra/hepta/normal24 blocks fold the
 * active bit into their orientation ({@link #migrateV2Orientation}).</li>
 * <li><b>v3–v5</b>: the v6 layout. The game reset HP to full when migrating v4 → v5.</li>
 * </ul>
 * {@link #writeFiles} writes v7 unless it is replacing a v6 blueprint, which it
 * keeps at v6 so older game builds can still load it.
 */
public final class Smd3Logic {

    /** Current StarMade segment serialization version (written by default). */
    public static final int VERSION = 7;
    /** Previous version (3-byte blocks, zlib); still read and, for v6 blueprints, written. */
    public static final int VERSION_6 = 6;
    /** Oldest record version read: 3-byte big-endian blocks (game class SegmentData3Byte). */
    static final int VERSION_2 = 2;
    /** HP the game gives every block when migrating v4 → v5 records (SegmentDataIntArray.repairAll). */
    static final short REPAIRED_HP = 127;
    /** The 7-bit hit-point field's value for an undamaged block of any type. */
    static final int FULL_HP = 0x7F;

    static final int REGION_DIM = 16;
    static final int SLOT_COUNT = REGION_DIM * REGION_DIM * REGION_DIM;   // 4096
    static final int HEADER_SIZE = Integer.BYTES + SLOT_COUNT * Short.BYTES * 2; // 16388
    static final int SECTOR_SIZE = 48 * 1024;                            // 49152
    static final int RECORD_HEADER_SIZE = 26;
    static final int SEG_DIM = Smd3Segment.DIM;                          // 32
    static final int BLOCKS_PER_SEGMENT = SEG_DIM * SEG_DIM * SEG_DIM;   // 32768
    static final int BYTES_PER_BLOCK = 3;
    static final int INFLATED_SIZE = BLOCKS_PER_SEGMENT * BYTES_PER_BLOCK; // 98304 (v6)
    static final int V7_SIZE = BLOCKS_PER_SEGMENT * Integer.BYTES;        // 131072 (v7)
    static final int EMPTY_NO_SLOT = 0xFFFF;

    static final int DATA_TYPE_INT_ARRAY = 1;
    static final int DATA_TYPE_EMPTY = 2;
    static final int DATA_TYPE_SINGLE = 3;
    static final int DATA_TYPE_BITMAP = 4;

    // Pure-Java LZ4 (bounds-checked; these files are user-supplied).
    private static final LZ4Factory LZ4 = LZ4Factory.safeInstance();

    private Smd3Logic() {
    }

    public static List<Smd3Segment> readSegments(InputStream is) throws IOException {
        return readSegments(is.readAllBytes());
    }

    /** Reads a whole {@code .smd3} file into the editor's {@link Data} model. */
    public static Data readData(InputStream is) throws IOException {
        return toData(readSegments(is));
    }

    /**
     * Converts decoded 32³ segments into the editor's 16³-chunk {@link Data}
     * model, splitting each segment into up to 8 chunks positioned by absolute
     * block coordinates. Empty sub-chunks are omitted.
     */
    public static Data toData(List<Smd3Segment> segments) {
        final int half = SEG_DIM / 2; // 16
        final List<Chunk> chunks = new ArrayList<>();
        for (final Smd3Segment seg : segments) {
            for (int cz = 0; cz < SEG_DIM; cz += half) {
                for (int cy = 0; cy < SEG_DIM; cy += half) {
                    for (int cx = 0; cx < SEG_DIM; cx += half) {
                        final Block[][][] sub = new Block[half][half][half];
                        boolean any = false;
                        for (int lx = 0; lx < half; lx++) {
                            for (int ly = 0; ly < half; ly++) {
                                for (int lz = 0; lz < half; lz++) {
                                    final Block b = seg.get(cx + lx, cy + ly, cz + lz);
                                    if (b != null) {
                                        sub[lx][ly][lz] = b;
                                        any = true;
                                    }
                                }
                            }
                        }
                        if (any) {
                            final Chunk chunk = new Chunk();
                            chunk.setPosition(new Point3i(seg.x + cx, seg.y + cy, seg.z + cz));
                            chunk.setBlocks(sub);
                            chunk.setTimestamp(seg.timestamp);
                            chunk.setType(1);
                            chunks.add(chunk);
                        }
                    }
                }
            }
        }
        final Data data = new Data();
        data.setChunks(chunks.toArray(new Chunk[0]));
        return data;
    }

    /** Parses a whole {@code .smd3} file (read into memory) into its segments. */
    public static List<Smd3Segment> readSegments(byte[] file) throws IOException {
        if (file.length < HEADER_SIZE) {
            throw new IOException(".smd3 file too small: " + file.length + " bytes");
        }
        final ByteBuffer buf = ByteBuffer.wrap(file); // big-endian by default
        final int version = buf.get() & 0xFF;
        if (version < VERSION_2 || version > VERSION) {
            throw new IOException("Unsupported .smd3 container version " + version
                    + " (expected " + VERSION_2 + " to " + VERSION + ")");
        }
        buf.position(Integer.BYTES); // skip the 3 padding bytes after the version byte

        final int[] offsetBiased = new int[SLOT_COUNT];
        final int[] size = new int[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) {
            offsetBiased[i] = buf.getShort() & 0xFFFF;
            size[i] = buf.getShort() & 0xFFFF;
        }

        final List<Smd3Segment> segments = new ArrayList<>();
        final Inflater inflater = new Inflater();
        try {
            for (int i = 0; i < SLOT_COUNT; i++) {
                if (offsetBiased[i] == 0 || offsetBiased[i] == EMPTY_NO_SLOT || size[i] == 0) {
                    continue; // absent or empty
                }
                final int sectorPos = HEADER_SIZE + (offsetBiased[i] - 1) * SECTOR_SIZE;
                final Smd3Segment seg = readRecord(file, sectorPos, size[i], inflater);
                if (seg != null) {
                    segments.add(seg);
                }
            }
        } finally {
            inflater.end();
        }
        return segments;
    }

    // ---- writing ----

    /**
     * Writes a {@link SparseMatrix} of blocks to {@code .smd3} region files in
     * {@code dataDir}, named {@code <baseName>.<fx>.<fy>.<fz>.smd3}. Existing
     * {@code .smd3}/{@code .smd2} files for this blueprint are replaced only once every new file is written.
     */
    public static void writeFiles(SparseMatrix<Block> grid, File dataDir, String baseName) throws IOException {
        writeFiles(grid, dataDir, baseName, existingVersion(dataDir));
    }

    /** {@link #writeFiles(SparseMatrix, File, String)} at an explicit version (6 or 7). */
    public static void writeFiles(SparseMatrix<Block> grid, File dataDir, String baseName, int version)
            throws IOException {
        if (version != VERSION && version != VERSION_6) {
            throw new IOException("Cannot write .smd3 version " + version);
        }
        final Map<Point3i, List<Smd3Segment>> byRegion = new HashMap<>();
        for (final Smd3Segment seg : segmentsFromGrid(grid)) {
            byRegion.computeIfAbsent(regionIndex(seg.x, seg.y, seg.z), k -> new ArrayList<>()).add(seg);
        }
        // Encode and write every region to a temporary file first. Only once all of them are written
        // are the old files replaced, so a failure part-way (a block that cannot be encoded, a full
        // segment sector, a full disk) leaves the previous block data intact.
        final Map<File, File> staged = new LinkedHashMap<>(); // temporary -> final
        try {
            for (final Map.Entry<Point3i, List<Smd3Segment>> e : byRegion.entrySet()) {
                final Point3i f = e.getKey();
                final File out = new File(dataDir, baseName + "." + f.x + "." + f.y + "." + f.z + ".smd3");
                final File tmp = FileUtils.tempFor(out);
                staged.put(tmp, out);
                try (OutputStream os = new BufferedOutputStream(new FileOutputStream(tmp))) {
                    writeRegionFile(e.getValue(), os, version);
                }
            }
        } catch (Throwable t) {
            for (final File tmp : staged.keySet()) {
                tmp.delete();
            }
            throw t;
        }
        final File[] existing = dataDir.listFiles();
        if (existing != null) {
            // DATA holds one blueprint's data, whatever its files are named: clear the rest of it (and
            // the AppleDouble companions) so no stale region is left beside the new files.
            for (final File f : existing) {
                if ((f.getName().endsWith(".smd3") || f.getName().endsWith(".smd2")) && !staged.containsValue(f)) {
                    f.delete();
                }
            }
        }
        for (final Map.Entry<File, File> e : staged.entrySet()) {
            FileUtils.replace(e.getKey(), e.getValue());
        }
    }

    /**
     * The version to save as: {@link #VERSION_6} if the {@code .smd3} files being
     * replaced are v6 (keeps old blueprints loadable by older game builds),
     * otherwise {@link #VERSION}.
     */
    static int existingVersion(File dataDir) {
        return fileVersion(dataDir) == VERSION_6 ? VERSION_6 : VERSION;
    }

    /**
     * The container version of the blueprint data in {@code dataDir}: the first {@code .smd3} file's version
     * byte, 0 if it only has {@code .smd2} files, -1 if neither (or unreadable). File names don't matter:
     * game-made blueprints name them after the entity UID ({@code ENTITY_SHIP_…}), not the folder.
     */
    public static int fileVersion(File dataDir) {
        final File[] files = dataDir.listFiles();
        int found = -1;
        if (files != null) {
            Arrays.sort(files);
            for (final File f : files) {
                if (f.getName().startsWith("._")) {
                    continue; // macOS AppleDouble metadata
                }
                if (f.getName().endsWith(".smd3")) {
                    try (InputStream in = new FileInputStream(f)) {
                        return in.read();
                    } catch (final IOException e) {
                        return -1;
                    }
                }
                if (f.getName().endsWith(".smd2")) {
                    found = 0;
                }
            }
        }
        return found;
    }

    /** Groups the grid's blocks into 32³ segments keyed by segment origin. */
    public static List<Smd3Segment> segmentsFromGrid(SparseMatrix<Block> grid) {
        final Map<Point3i, Block[][][]> byOrigin = new HashMap<>();
        for (final Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            final Point3i p = it.next();
            final int sx = Math.floorDiv(p.x, SEG_DIM) * SEG_DIM;
            final int sy = Math.floorDiv(p.y, SEG_DIM) * SEG_DIM;
            final int sz = Math.floorDiv(p.z, SEG_DIM) * SEG_DIM;
            byOrigin.computeIfAbsent(new Point3i(sx, sy, sz), k -> new Block[SEG_DIM][SEG_DIM][SEG_DIM])
                    [p.x - sx][p.y - sy][p.z - sz] = grid.get(p);
        }
        final List<Smd3Segment> segments = new ArrayList<>();
        for (final Map.Entry<Point3i, Block[][][]> e : byOrigin.entrySet()) {
            final Point3i o = e.getKey();
            segments.add(new Smd3Segment(o.x, o.y, o.z, 0L, e.getValue()));
        }
        return segments;
    }

    /** Writes one region file at the current {@link #VERSION}. */
    public static void writeRegionFile(List<Smd3Segment> segments, OutputStream os) throws IOException {
        writeRegionFile(segments, os, VERSION);
    }

    /** Writes one region file (up to 4096 segments sharing a region index) as v6 or v7. */
    public static void writeRegionFile(List<Smd3Segment> segments, OutputStream os, int version) throws IOException {
        if (version != VERSION && version != VERSION_6) {
            throw new IOException("Cannot write .smd3 version " + version);
        }
        if (segments.size() > SLOT_COUNT) {
            throw new IOException("too many segments for one .smd3 region: " + segments.size());
        }
        final int[] slotOffset = new int[SLOT_COUNT]; // biased; 0 = absent
        final int[] slotSize = new int[SLOT_COUNT];
        final List<byte[]> records = new ArrayList<>();
        for (final Smd3Segment seg : segments) {
            final byte[] record = buildRecord(seg, version);
            final int slot = localSlotIndex(seg.x, seg.y, seg.z);
            slotOffset[slot] = records.size() + 1; // sector index + OFFSET_SHIFT
            slotSize[slot] = record.length;        // 26 + zipSize
            if (record.length > SECTOR_SIZE) {
                throw new IOException("segment at " + seg.x + "," + seg.y + "," + seg.z
                        + " does not fit a " + SECTOR_SIZE + "-byte sector: " + record.length);
            }
            records.add(record);
        }

        final ByteBuffer header = ByteBuffer.allocate(HEADER_SIZE);
        header.put((byte) version); // then 3 padding bytes (already zero)
        header.position(Integer.BYTES);
        for (int i = 0; i < SLOT_COUNT; i++) {
            header.putShort((short) slotOffset[i]);
            header.putShort((short) slotSize[i]);
        }
        os.write(header.array());

        final byte[] sectorPad = new byte[0];
        for (final byte[] record : records) {
            os.write(record);
            final int pad = SECTOR_SIZE - record.length;
            os.write(pad == 0 ? sectorPad : new byte[pad]); // pad each sector to the fixed stride
        }
    }

    private static byte[] buildRecord(Smd3Segment seg, int version) throws IOException {
        final Block[][][] b = seg.getBlocks();
        final ByteBuffer raw = ByteBuffer.allocate(version == VERSION ? V7_SIZE : INFLATED_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (int index = 0; index < BLOCKS_PER_SEGMENT; index++) {
            final Block blk = b[index & 0x1F][(index >> 5) & 0x1F][(index >> 10) & 0x1F];
            final int v = blk == null ? 0 : encode(blk, version);
            if (version == VERSION) {
                raw.putInt(v);
            } else {
                raw.put((byte) v).put((byte) (v >> 8)).put((byte) (v >> 16));
            }
        }
        final byte[] zip = version == VERSION ? LZ4.fastCompressor().compress(raw.array()) : deflate(raw.array());

        final ByteBuffer rec = ByteBuffer.allocate(RECORD_HEADER_SIZE + zip.length);
        rec.put((byte) version);
        rec.putLong(seg.timestamp);
        rec.putInt(seg.x);
        rec.putInt(seg.y);
        rec.putInt(seg.z);
        rec.put((byte) DATA_TYPE_INT_ARRAY);
        rec.putInt(zip.length);
        rec.put(zip);
        return rec.array();
    }

    /** Packs a block into the per-version bit layout (0 for air). */
    static int encode(Block blk, int version) throws IOException {
        final int id = blk.getBlockID() & 0xFFFF;
        if (id == 0) {
            return 0;
        }
        // The field is a fraction of the type's max HP (127 = full, ElementInformation.getMaxHitPointsByte),
        // not the config HP: a block with none stored is new and so undamaged.
        final short stored = blk.getStoredHitPoints();
        final int hp = stored < 0 ? FULL_HP : Math.min(FULL_HP, stored);
        final int active = blk.isActive() ? 1 : 0;
        final int orient = blk.getOrientation() & 0x1F;
        if (version == VERSION) {
            if (id > 0x1FFF) {
                throw new IOException("block id " + id + " exceeds the 13-bit v7 range");
            }
            return id | hp << 13 | active << 20 | orient << 21 | (blk.getExtra() & 0x3F) << 26;
        }
        if (id > 0x7FF) {
            throw new IOException("block id " + id + " does not fit the 11-bit v6 format; "
                    + "save as a new blueprint to write v7");
        }
        // Pre-4-byte builds keep the ore-resource index in the orientation bits (the game moves it to
        // "extra" on load: SegmentData4Byte.migrateOreOrientationToExtra).
        final int ore = BlockTypeColors.BLOCK_RESOURCE_INJECTED.contains((short) id) ? blk.getExtra() & 0x3F : 0;
        if (ore > 0x1F) {
            throw new IOException("ore index " + ore + " does not fit the 5-bit v6 orientation field");
        }
        return id | hp << 11 | active << 18 | (ore != 0 ? ore : orient) << 19;
    }

    /** Unpacks a per-version block value; {@code null} for air. */
    static Block decode(int v, int version) {
        final Block b = new Block();
        if (version >= VERSION) {
            b.setBlockID((short) (v & 0x1FFF));
            b.setHitPoints((short) ((v >>> 13) & 0x7F));
            b.setActive(((v >>> 20) & 1) == 1);
            b.setOrientation((short) ((v >>> 21) & 0x1F));
            b.setExtra((byte) ((v >>> 26) & 0x3F));
        } else {
            b.setBlockID((short) (v & 0x7FF));
            b.setHitPoints((short) ((v >>> 11) & 0x7F));
            b.setActive(((v >>> 18) & 1) == 1);
            b.setOrientation((short) ((v >>> 19) & 0x1F));
            oreFromOrientation(b);
        }
        return b.getBlockID() > 0 ? b : null;
    }

    /**
     * SM: SegmentData4Byte.migrateOreOrientationToExtra. 3-byte data stores a rock's ore index as
     * its orientation; move it to {@code extra}. Needs the install's block config loaded.
     */
    static void oreFromOrientation(Block b) {
        if (b.getOrientation() > 0 && BlockTypeColors.BLOCK_RESOURCE_INJECTED.contains(b.getBlockID())) {
            b.setExtra((byte) b.getOrientation());
            b.setOrientation((short) 0);
        }
    }

    private static byte[] deflate(byte[] raw) {
        final Deflater deflater = new Deflater();
        deflater.setInput(raw);
        deflater.finish();
        final ByteArrayOutputStream zos = new ByteArrayOutputStream();
        final byte[] tmp = new byte[8192];
        while (!deflater.finished()) {
            zos.write(tmp, 0, deflater.deflate(tmp));
        }
        deflater.end();
        return zos.toByteArray();
    }

    /** StarMade's region-file index for a block/segment origin coordinate. */
    static Point3i regionIndex(int blockX, int blockY, int blockZ) {
        return new Point3i(((blockX >> 5) + 8) >> 4, ((blockY >> 5) + 8) >> 4, ((blockZ >> 5) + 8) >> 4);
    }

    /** StarMade's header slot index (0..4095) for a block/segment origin. */
    static int localSlotIndex(int blockX, int blockY, int blockZ) {
        final int x = ((blockX >> 5) + 8) & 0xF;
        final int y = ((blockY >> 5) + 8) & 0xF;
        final int z = ((blockZ >> 5) + 8) & 0xF;
        return z * 256 + y * 16 + x;
    }

    private static Smd3Segment readRecord(byte[] file, int pos, int size, Inflater inflater) throws IOException {
        if (pos + RECORD_HEADER_SIZE > file.length) {
            throw new IOException(".smd3 record header runs past end of file");
        }
        final ByteBuffer rec = ByteBuffer.wrap(file, pos, RECORD_HEADER_SIZE);
        int version = rec.get();
        final long timestamp = rec.getLong();
        final int x = rec.getInt();
        final int y = rec.getInt();
        final int z = rec.getInt();
        final int dataType = rec.get() & 0xFF;
        final int sizeField = rec.getInt();

        final Block[][][] blocks = new Block[SEG_DIM][SEG_DIM][SEG_DIM];
        final Smd3Segment seg = new Smd3Segment(x, y, z, timestamp, blocks);
        final int[] values = new int[BLOCKS_PER_SEGMENT];
        final int payload = pos + RECORD_HEADER_SIZE;
        switch (dataType) {
            case DATA_TYPE_EMPTY:
                return seg;
            // SINGLE/BITMAP payloads start right after dataType. Their values use the block
            // layout of the record's version: the game copies an older one into its old
            // int-array class and migrates it (RemoteSegment.deserialize).
            case DATA_TYPE_SINGLE:
                Arrays.fill(values, ByteBuffer.wrap(file, pos + RECORD_HEADER_SIZE - 4, 4).getInt());
                break;
            case DATA_TYPE_BITMAP:
                readBitmap(file, pos + RECORD_HEADER_SIZE - 4, values);
                break;
            case DATA_TYPE_INT_ARRAY:
                if (version >= VERSION) {
                    final int end = Math.min(file.length, pos + Math.max(size, RECORD_HEADER_SIZE));
                    final byte[] raw = new byte[V7_SIZE];
                    try {
                        final int n = LZ4.safeDecompressor().decompress(file, payload, end - payload, raw, 0, V7_SIZE);
                        if (n != V7_SIZE) {
                            throw new IOException("v7 segment decompressed to " + n + " bytes, expected " + V7_SIZE);
                        }
                    } catch (final RuntimeException e) {
                        throw new IOException("v7 segment LZ4 decompression failed at " + x + "," + y + "," + z, e);
                    }
                    ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(values);
                } else {
                    if (version < VERSION_2) {
                        throw new IOException("Unsupported .smd3 record version " + version + " at " + x + "," + y + "," + z);
                    }
                    if (payload + sizeField > file.length) {
                        throw new IOException(".smd3 record payload runs past end of file");
                    }
                    final byte[] raw = new byte[INFLATED_SIZE];
                    inflater.reset();
                    inflater.setInput(file, payload, sizeField);
                    try {
                        final int n = inflater.inflate(raw);
                        if (n != INFLATED_SIZE) {
                            throw new IOException("segment inflated to " + n + " bytes, expected " + INFLATED_SIZE);
                        }
                    } catch (final DataFormatException e) {
                        throw new IOException("segment decompression failed", e);
                    }
                    if (version == VERSION_2) {
                        for (int index = 0; index < BLOCKS_PER_SEGMENT; index++) {
                            final int di = index * BYTES_PER_BLOCK;
                            blocks[index & 0x1F][(index >> 5) & 0x1F][(index >> 10) & 0x1F] = decodeV2(
                                    ((raw[di] & 0xFF) << 16) | ((raw[di + 1] & 0xFF) << 8) | (raw[di + 2] & 0xFF));
                        }
                        return seg;
                    }
                    for (int i = 0; i < BLOCKS_PER_SEGMENT; i++) {
                        final int di = i * BYTES_PER_BLOCK;
                        values[i] = (raw[di] & 0xFF) | ((raw[di + 1] & 0xFF) << 8) | ((raw[di + 2] & 0xFF) << 16);
                    }
                }
                break;
            default:
                return null; // SINGLE_SIDE_EDGE (planet plates) and unknown encodings
        }
        final boolean repairHp = version < 5; // v3/v4 data went through the game's v4 → v5 HP reset
        for (int index = 0; index < BLOCKS_PER_SEGMENT; index++) {
            final Block b = decode(values[index], version);
            if (b != null && repairHp) {
                b.setHitPoints(REPAIRED_HP);
            }
            blocks[index & 0x1F][(index >> 5) & 0x1F][(index >> 10) & 0x1F] = b;
        }
        return seg;
    }

    /** A v2 block from its big-endian 3-byte value, migrated as the game does (v2 → v3 → … → v5). */
    static Block decodeV2(int v) {
        final short type = (short) (v & 0x7FF);
        if (type <= 0) {
            return null;
        }
        final boolean active = ((v >>> 19) & 1) == 0; // v2 stored "inactive"
        final Block b = new Block();
        b.setBlockID(type);
        b.setHitPoints(REPAIRED_HP);
        b.setActive(active);
        b.setOrientation((short) migrateV2Orientation(type, (v >>> 20) & 0xF, active));
        oreFromOrientation(b);
        return b;
    }

    /**
     * SM: SegmentData3Byte.convertOrient. v2 had 4 orientation bits; shapes with 24 orientations
     * used the active bit as the 5th (inactive = +16). Wedges, sprites and plain cubes keep theirs.
     * Needs the install's block config loaded to know each block's style.
     */
    static int migrateV2Orientation(short type, int orient, boolean active) {
        switch (BlockTypeColors.getBlockStyle(type)) {
            case BlockTypeColors.STYLE_CORNER, BlockTypeColors.STYLE_TETRA,
                    BlockTypeColors.STYLE_HEPTA, BlockTypeColors.STYLE_NORMAL24,
                    BlockTypeColors.STYLE_INNER_CORNER -> {
                // BlockShapeAlgorithm.algorithms[style - 1].length - 1 == 24 for all five.
                return (orient + (active ? 0 : 16)) % 24;
            }
            default -> {
                return orient;
            }
        }
    }

    /** StarMade's SegmentDataBitMap: int shift; int n; int[n] palette; int[32768 >> shift] packed indices. */
    private static void readBitmap(byte[] file, int pos, int[] out) throws IOException {
        try {
            final ByteBuffer in = ByteBuffer.wrap(file, pos, file.length - pos);
            final int shift = in.getInt();
            if (shift < 0 || shift > 5) {
                throw new IOException("bad bitmap shift " + shift);
            }
            final int[] palette = new int[in.getInt()];
            for (int i = 0; i < palette.length; i++) {
                palette[i] = in.getInt();
            }
            final int[] bits = new int[BLOCKS_PER_SEGMENT >> shift];
            for (int i = 0; i < bits.length; i++) {
                bits[i] = in.getInt();
            }
            final int mask = (int) ((1L << (32 >> shift)) - 1);
            final int indexMask = (1 << shift) - 1;
            final int inv = 5 - shift;
            for (int i = 0; i < BLOCKS_PER_SEGMENT; i++) {
                out[i] = palette[(bits[i >> shift] >>> ((i & indexMask) << inv)) & mask];
            }
        } catch (final RuntimeException e) {
            throw new IOException("malformed bitmap segment", e);
        }
    }
}
