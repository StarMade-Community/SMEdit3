package smc.smedit.ship.logic;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

/**
 * StarMade build-mode templates ({@code .smtpl}, game class {@code CopyArea}).
 *
 * <p>Layout (big-endian): {@code byte version; int minX,minY,minZ; int maxX,maxY,maxZ;
 * int n; n × (int x,y,z relative to min; int data)}; then the connection map
 * ({@code int n; n × (long controlled; int m; m × long controller)}, positions packed as
 * {@code z<<32 | y<<16 | x}, 16 bits each, relative to min); then text
 * ({@code int n; n × (long pos; UTF text)}, same position packing); then inventory maps and
 * (v8) stencils. Block data uses the same 4-byte layout as v7 segments.
 *
 * <p>ponytail: blocks, logic connections and text only. Reading stops after the text;
 * writing emits inventory and stencil sections empty.
 */
public final class TemplateLogic {

    public static final String EXTENSION = "smtpl";
    /** Oldest version read. v4–v5 store 3 little-endian bytes per block in the v6 segment layout. */
    static final int MIN_VERSION = 4;
    /** Last 3-byte version (no stencils); what game builds before 4-byte blocks read and write. */
    public static final int VERSION_3BYTE = 5;
    /** Oldest version that stores blocks as 4-byte ints (v7 segment layout). */
    static final int VERSION_4BYTE = 6;
    public static final int VERSION = 8;
    /** inventory filters, production, production limit, fill-up filters, stencils. */
    private static final int EMPTY_SECTIONS = 5;

    /**
     * A template's contents, relative to its min corner. Connections map controller → controlled blocks;
     * text maps a block's position to its text.
     */
    public record Template(SparseMatrix<Block> blocks, Map<Point3i, List<Point3i>> connections,
            Map<Point3i, String> text) {
    }

    private TemplateLogic() {
    }

    public static Template read(File file) throws IOException {
        try (InputStream is = new FileInputStream(file)) {
            return read(is);
        }
    }

    public static Template read(InputStream is) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(is));
        int version = in.readByte();
        if (version < MIN_VERSION || version > VERSION) {
            throw new IOException("Unsupported template version " + version
                    + " (supported: " + MIN_VERSION + "-" + VERSION + "; re-save it in a current game build)");
        }
        for (int i = 0; i < 6; i++) {
            in.readInt(); // min / max bounds; everything after is already relative to min
        }
        SparseMatrix<Block> grid = new SparseMatrix<>();
        for (int i = count(in); i > 0; i--) {
            int x = in.readInt();
            int y = in.readInt();
            int z = in.readInt();
            Block b = version >= VERSION_4BYTE ? Smd3Logic.decode(in.readInt(), Smd3Logic.VERSION)
                    : Smd3Logic.decode(in.readUnsignedByte() | in.readUnsignedByte() << 8 | in.readUnsignedByte() << 16,
                            Smd3Logic.VERSION_6);
            if (b != null) {
                grid.set(x, y, z, b);
            }
        }
        Map<Point3i, List<Point3i>> connections = new LinkedHashMap<>();
        for (int i = count(in); i > 0; i--) {
            Point3i controlled = unpack(in.readLong());
            for (int j = count(in); j > 0; j--) {
                connections.computeIfAbsent(unpack(in.readLong()), k -> new ArrayList<>()).add(controlled);
            }
        }
        Map<Point3i, String> text = new LinkedHashMap<>();
        for (int i = count(in); i > 0; i--) {
            Point3i p = unpack(in.readLong());
            text.put(p, in.readUTF());
        }
        return new Template(grid, connections, text);
    }

    /**
     * Writes the blocks of {@code grid} inside [lower, upper] as a current-version template, plus every
     * connection in {@code logic} whose two ends are both blocks in that box and the {@code text} (by
     * absolute position) of blocks in it. {@code logic} may be null; {@code text} may be empty.
     */
    public static void write(SparseMatrix<Block> grid, Logic logic, Map<Point3i, String> text,
            Point3i lower, Point3i upper, File file) throws IOException {
        write(grid, logic, text, lower, upper, file, VERSION);
    }

    /** As above, as {@link #VERSION} or {@link #VERSION_3BYTE} (for older game builds). */
    public static void write(SparseMatrix<Block> grid, Logic logic, Map<Point3i, String> text,
            Point3i lower, Point3i upper, File file, int version) throws IOException {
        // Encode everything before touching the file, so a block the version can't hold leaves it as it was.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        write(grid, logic, text, lower, upper, bytes, version);
        try (OutputStream os = new FileOutputStream(file)) {
            bytes.writeTo(os);
        }
    }

    public static void write(SparseMatrix<Block> grid, Logic logic, Map<Point3i, String> text,
            Point3i lower, Point3i upper, OutputStream os) throws IOException {
        write(grid, logic, text, lower, upper, os, VERSION);
    }

    public static void write(SparseMatrix<Block> grid, Logic logic, Map<Point3i, String> text,
            Point3i lower, Point3i upper, OutputStream os, int version) throws IOException {
        if (version != VERSION && version != VERSION_3BYTE) {
            throw new IOException("Cannot write template version " + version);
        }
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(os));
        SparseMatrix<Block> area = new SparseMatrix<>();
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            if (inside(p.x, p.y, p.z, lower, upper)) {
                area.set(p, grid.get(p));
            }
        }
        // The game keys this map by the controlled block and lists its controllers.
        Map<Long, List<Long>> byControlled = new LinkedHashMap<>();
        if (logic != null) {
            for (ControllerEntry c : logic.getControllers()) {
                Point3s from = c.getPosition();
                if (from == null || !area.contains(from.x, from.y, from.z)) {
                    continue;
                }
                for (GroupEntry g : c.getGroups()) {
                    for (Point3s to : g.getBlocks()) {
                        if (area.contains(to.x, to.y, to.z)) {
                            byControlled.computeIfAbsent(pack(to.x - lower.x, to.y - lower.y, to.z - lower.z),
                                    k -> new ArrayList<>()).add(pack(from.x - lower.x, from.y - lower.y, from.z - lower.z));
                        }
                    }
                }
            }
        }

        out.writeByte(version);
        out.writeInt(lower.x);
        out.writeInt(lower.y);
        out.writeInt(lower.z);
        out.writeInt(upper.x);
        out.writeInt(upper.y);
        out.writeInt(upper.z);
        out.writeInt(area.size());
        for (Iterator<Point3i> i = area.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            out.writeInt(p.x - lower.x);
            out.writeInt(p.y - lower.y);
            out.writeInt(p.z - lower.z);
            if (version == VERSION) {
                out.writeInt(Smd3Logic.encode(area.get(p), Smd3Logic.VERSION));
            } else {
                int v = Smd3Logic.encode(area.get(p), Smd3Logic.VERSION_6); // game: SegmentPiece.serializeData
                out.writeByte(v);
                out.writeByte(v >> 8);
                out.writeByte(v >> 16);
            }
        }
        out.writeInt(byControlled.size());
        for (Map.Entry<Long, List<Long>> e : byControlled.entrySet()) {
            out.writeLong(e.getKey());
            out.writeInt(e.getValue().size());
            for (long controller : e.getValue()) {
                out.writeLong(controller);
            }
        }
        Map<Point3i, String> areaText = new LinkedHashMap<>();
        text.forEach((p, s) -> {
            if (area.contains(p)) {
                areaText.put(p, s);
            }
        });
        out.writeInt(areaText.size());
        for (Map.Entry<Point3i, String> e : areaText.entrySet()) {
            Point3i p = e.getKey();
            out.writeLong(pack(p.x - lower.x, p.y - lower.y, p.z - lower.z));
            out.writeUTF(e.getValue());
        }
        // v5 has the same sections minus the trailing stencils.
        for (int i = 0; i < (version == VERSION ? EMPTY_SECTIONS : EMPTY_SECTIONS - 1); i++) {
            out.writeInt(0);
        }
        out.flush();
    }

    /**
     * Pastes {@code t} with its min corner at {@code at}: blocks into {@code grid}, connections into
     * {@code logic}, text into {@code meta}. Connections whose controller or controlled block is not in
     * the template are skipped, as the game does. {@code logic} / {@code meta} may be null when the
     * template has nothing for them.
     */
    public static void paste(Template t, Point3i at, SparseMatrix<Block> grid, Logic logic, BlueprintMeta meta)
            throws IOException {
        for (Iterator<Point3i> i = t.blocks().iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            grid.set(p.x + at.x, p.y + at.y, p.z + at.z, t.blocks().get(p));
        }
        if (logic != null) {
            for (Map.Entry<Point3i, List<Point3i>> e : t.connections().entrySet()) {
                Point3i from = e.getKey();
                if (!t.blocks().contains(from)) {
                    continue;
                }
                for (Point3i to : e.getValue()) {
                    Block target = t.blocks().get(to);
                    if (target != null) {
                        connect(logic, offset(from, at), offset(to, at), target.getBlockID());
                    }
                }
            }
        }
        // Last, so a refusal here still leaves blocks and wiring pasted.
        if (!t.text().isEmpty()) {
            if (meta == null || !meta.canSetText()) {
                throw new IOException("Template text needs an entity loaded from a StarMade blueprint; "
                        + "the blocks and wiring were pasted without it.");
            }
            Map<Point3i, String> text = new LinkedHashMap<>();
            t.text().forEach((p, s) -> {
                if (t.blocks().contains(p)) {
                    text.put(new Point3i(p.x + at.x, p.y + at.y, p.z + at.z), s);
                }
            });
            meta.putText(text, grid);
        }
    }

    /** Adds controller → controlled to {@code logic}, grouped by the controlled block's type, without duplicates. */
    static void connect(Logic logic, Point3s controller, Point3s controlled, short controlledType) {
        ControllerEntry entry = null;
        for (ControllerEntry c : logic.getControllers()) {
            if (controller.equals(c.getPosition())) {
                entry = c;
                break;
            }
        }
        if (entry == null) {
            entry = new ControllerEntry();
            entry.setPosition(controller);
            logic.getControllers().add(entry);
        }
        GroupEntry group = null;
        for (GroupEntry g : entry.getGroups()) {
            if (g.getBlockID() == controlledType) {
                group = g;
                break;
            }
        }
        if (group == null) {
            group = new GroupEntry();
            group.setBlockID(controlledType);
            entry.getGroups().add(group);
        }
        if (!group.getBlocks().contains(controlled)) {
            group.getBlocks().add(controlled);
        }
    }

    private static int count(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0) {
            throw new IOException("Corrupt template: negative count " + n);
        }
        return n;
    }

    private static boolean inside(int x, int y, int z, Point3i lower, Point3i upper) {
        return x >= lower.x && x <= upper.x && y >= lower.y && y <= upper.y && z >= lower.z && z <= upper.z;
    }

    private static Point3s offset(Point3i p, Point3i at) {
        return new Point3s((short) (p.x + at.x), (short) (p.y + at.y), (short) (p.z + at.z));
    }

    /** StarMade {@code ElementCollection.getIndex}: 16 bits per axis, z high. */
    static long pack(int x, int y, int z) {
        return ((long) (z & 0xFFFF) << 32) + ((long) (y & 0xFFFF) << 16) + (x & 0xFFFF);
    }

    static Point3i unpack(long index) {
        return new Point3i((short) (index & 0xFFFF), (short) ((index >> 16) & 0xFFFF), (short) ((index >> 32) & 0xFFFF));
    }
}
