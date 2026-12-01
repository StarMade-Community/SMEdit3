package smc.smedit.ship.logic;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.InflaterInputStream;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

/**
 * A modern (v4+) {@code meta.smbpm}, kept byte-for-byte so saving a blueprint doesn't drop its
 * rails, docks, AI, cargo and manager state (text, inventories, ...).
 *
 * <p>Layout (game {@code BlueprintEntry.readMeta/writeMeta}): {@code int version}, then typed sections
 * until {@code FINISH (1)} or {@code SEG_MANAGER (2)}, which is followed by the manager tag to end of
 * file. Sections are only parsed far enough to find their boundaries and the child blueprints they
 * reference. Text is member 6 of the manager's {@code container} struct; only that member is ever
 * rewritten, everything else is copied as read.
 */
public final class BlueprintMeta {

    static final int VERSION = 5;
    static final byte FINISH = 1;
    static final byte SEG_MANAGER = 2;
    static final byte DOCKING = 3;
    static final byte RAIL = 4;
    static final byte AI_CONFIG = 5;
    static final byte RAIL_DOCKER = 6;
    static final byte CARGO = 7;
    /** Index of the text-block map in the manager's {@code container} struct (ManagerContainer.toTagStructure). */
    static final int TEXT_MEMBER = 6;

    private static final byte T_FINISH = 0;
    private static final byte T_LONG = 4;
    private static final byte T_STRING = 8;
    private static final byte T_STRUCT = 13;
    private static final byte T_SERIALIZABLE = 14;
    /** SerializableTagRegister index of TagSerializableLongSet: {@code int n; n × long}. */
    private static final int LONG_SET_FACTORY = 3;
    /** SerializableTagRegister index of TagSerializableLong2TransformMap: {@code int n; n × (long, 12 floats)}. */
    private static final int LONG_TRANSFORM_MAP_FACTORY = 6;

    private record Section(byte type, byte[] bytes, List<String> children) {
    }

    private final int version;
    private final List<Section> sections;
    /** Manager tag bytes (version short onwards), or null when the file ended with FINISH. */
    private byte[] manager;
    /**
     * The blueprint's {@code modmappings.smbmm} as read, or null. It tells the game which mod block
     * each saved id was; SMEdit keeps ids verbatim, so it must travel with the blocks (Save As).
     */
    private byte[] modMappings;

    private BlueprintMeta(int version, List<Section> sections, byte[] manager) {
        this.version = version;
        this.sections = sections;
        this.manager = manager;
    }

    public static BlueprintMeta read(File file) throws IOException {
        BlueprintMeta meta = read(Files.readAllBytes(file.toPath()));
        File mappings = new File(file.getParentFile(), MOD_MAPPINGS);
        if (mappings.isFile()) {
            meta.modMappings = Files.readAllBytes(mappings.toPath());
        }
        return meta;
    }

    public static final String MOD_MAPPINGS = "modmappings.smbmm";

    /**
     * Saved block id → {@code "mod~block"} from this blueprint's {@code modmappings.smbmm}; empty if
     * it has none. SM: {@code BlueprintEntry.readModMappings} — lines of {@code mod~block~id}, either
     * deflated (older StarLoader) or plain text.
     */
    public Map<Short, String> getModBlocks() {
        Map<Short, String> out = new LinkedHashMap<>();
        if (modMappings == null) {
            return out;
        }
        String text;
        try {
            text = new String(new InflaterInputStream(new ByteArrayInputStream(modMappings)).readAllBytes(),
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            text = new String(modMappings, StandardCharsets.UTF_8);
        }
        for (String line : text.split("\\R")) {
            String[] parts = line.split("~");
            if (parts.length == 3) {
                try {
                    out.put(Short.parseShort(parts[2].trim()), parts[0] + "~" + parts[1]);
                } catch (NumberFormatException ignored) {
                    // not a mapping line
                }
            }
        }
        return out;
    }

    public static BlueprintMeta read(byte[] bytes) throws IOException {
        try {
            ByteBuffer in = ByteBuffer.wrap(bytes);
            int version = in.getInt();
            if (version < 4) {
                throw new IOException("meta.smbpm version " + version + " (pre-32³) is not supported");
            }
            List<Section> sections = new ArrayList<>();
            while (true) {
                int start = in.position();
                byte type = in.get();
                if (type == FINISH) {
                    return new BlueprintMeta(version, sections, null);
                }
                if (type == SEG_MANAGER) {
                    byte[] manager = new byte[in.remaining()];
                    in.get(manager);
                    return new BlueprintMeta(version, sections, manager);
                }
                List<String> children = new ArrayList<>();
                switch (type) {
                    case DOCKING -> {
                        for (int n = in.getInt(); n > 0; n--) {
                            children.add(utf(in));
                            skip(in, 3 * 4 + 3 * 4 + 2 + 1); // pos, size, style, orientation
                        }
                    }
                    case RAIL -> {
                        skip(in, 6 * 4); // root min/max
                        if (version >= 2) {
                            utf(in); // own rail UID
                            for (int n = in.getInt(); n > 0; n--) {
                                utf(in);
                                skip(in, 16); // wireless marker: marking, markerLocation, fromLocation
                            }
                        }
                        for (int n = in.getInt(); n > 0; n--) {
                            children.add(utf(in));
                            skip(in, in.getInt()); // rail tag
                        }
                    }
                    case AI_CONFIG -> skip(in, in.getInt());
                    case RAIL_DOCKER -> {
                        if (in.get() > 0) {
                            skip(in, in.getInt() * 17L); // pos, type, orientation, active, hp
                        }
                    }
                    case CARGO -> {
                        if (in.get() > 0) {
                            skip(in, in.getInt() * 16L); // long pos, double capacity
                        }
                    }
                    default -> throw new IOException("Unknown meta.smbpm section " + type);
                }
                byte[] raw = new byte[in.position() - start];
                System.arraycopy(bytes, start, raw, 0, raw.length);
                sections.add(new Section(type, raw, children));
            }
        } catch (BufferUnderflowException | IllegalArgumentException e) {
            throw new IOException("Truncated or corrupt meta.smbpm", e);
        }
    }

    /**
     * Writes this meta into blueprint folder {@code dir}. Dock and rail sections are dropped when a
     * child blueprint they name has no folder there (e.g. Save As to a new name): the game would fail
     * to load the parent otherwise.
     */
    public void write(File dir) throws IOException {
        if (modMappings != null) {
            Files.write(new File(dir, MOD_MAPPINGS).toPath(), modMappings);
        }
        try (OutputStream os = new FileOutputStream(new File(dir, "meta.smbpm"))) {
            DataOutputStream out = new DataOutputStream(os);
            out.writeInt(version);
            for (Section s : sections) {
                if (s.children().stream().allMatch(c -> new File(dir, c.substring(c.lastIndexOf('/') + 1)).isDirectory())) {
                    out.write(s.bytes());
                }
            }
            if (manager == null) {
                out.writeByte(FINISH);
            } else {
                out.writeByte(SEG_MANAGER);
                out.write(manager);
            }
            out.flush();
        }
    }

    /**
     * Text-block text by block position. Empty when there is none, or when the manager tag holds a
     * value this reader can't step over (then {@link #putText} refuses rather than guess).
     */
    /**
     * Text-block text by position. Where older game builds left more than one entry for a position, the
     * one keyed with the block's current orientation in {@code grid} wins, as that is the one the game looks up.
     */
    public Map<Point3i, String> getText(SparseMatrix<Block> grid) {
        Map<Point3i, String> text = new LinkedHashMap<>();
        rawText().forEach((key, value) -> {
            Point3i p = position(key);
            Block b = grid.get(p);
            if (b != null && (key >>> 48) == (b.getOrientation() & 0xFFFF)) {
                text.put(p, value);
            } else {
                text.putIfAbsent(p, value);
            }
        });
        return text;
    }

    /** The stored map as-is: keys are {@code orientation << 48 | packed position}. */
    Map<Long, String> rawText() {
        Map<Long, String> text = new LinkedHashMap<>();
        int[] span = textSpan();
        if (span == null) {
            return text;
        }
        try {
            ByteBuffer in = ByteBuffer.wrap(manager, span[0], span[1] - span[0]);
            in.get(); // the member's own STRUCT type byte
            while (true) {
                byte t = in.get();
                if (t == T_FINISH) {
                    return text;
                }
                // each entry: unnamed struct { unnamed LONG key, unnamed STRING text, FINISH }
                if (t != -T_STRUCT || in.get() != -T_LONG) {
                    return new LinkedHashMap<>();
                }
                long key = in.getLong();
                if (in.get() != -T_STRING) {
                    return new LinkedHashMap<>();
                }
                String s = utf(in);
                if (in.get() != T_FINISH) {
                    return new LinkedHashMap<>();
                }
                text.put(key, s);
            }
        } catch (IOException | BufferUnderflowException e) {
            return new LinkedHashMap<>();
        }
    }

    static Point3i position(long key) {
        return TemplateLogic.unpack(key & 0xFFFFFFFFFFFFL);
    }

    /** Whether {@link #putText} can rewrite this meta's text (it has a manager tag this reader understands). */
    public boolean canSetText() {
        return textSpan() != null;
    }

    /**
     * Sets text at the given positions, replacing whatever text they had; every other stored entry is
     * copied as-is (older game builds left duplicates keyed by block type rather than orientation, and
     * which one the game shows is not ours to decide). New keys follow the game's paste,
     * {@code getIndex4(pos, orientation)}, from the block in {@code grid}; text on an empty cell is dropped.
     */
    public void putText(Map<Point3i, String> text, SparseMatrix<Block> grid) throws IOException {
        int[] span = textSpan();
        if (span == null) {
            throw new IOException("This blueprint's manager data can't be edited safely; text left unchanged");
        }
        Map<Long, String> entries = new LinkedHashMap<>();
        rawText().forEach((key, value) -> {
            if (!text.containsKey(position(key))) {
                entries.put(key, value);
            }
        });
        text.forEach((p, value) -> {
            Block b = grid.get(p);
            if (b != null) {
                entries.put(((long) (b.getOrientation() & 0xFFFF) << 48) | TemplateLogic.pack(p.x, p.y, p.z), value);
            }
        });
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(-T_STRUCT);
        for (Map.Entry<Long, String> e : entries.entrySet()) {
            out.writeByte(-T_STRUCT);
            out.writeByte(-T_LONG);
            out.writeLong(e.getKey());
            out.writeByte(-T_STRING);
            out.writeUTF(e.getValue());
            out.writeByte(T_FINISH);
        }
        out.writeByte(T_FINISH);
        byte[] member = bytes.toByteArray();
        byte[] spliced = new byte[manager.length - (span[1] - span[0]) + member.length];
        System.arraycopy(manager, 0, spliced, 0, span[0]);
        System.arraycopy(member, 0, spliced, span[0], member.length);
        System.arraycopy(manager, span[1], spliced, span[0] + member.length, manager.length - span[1]);
        manager = spliced;
    }

    /** A snapshot for undo: {@link #putText} only ever swaps the manager bytes, never mutates them. */
    public BlueprintMeta copy() {
        return new BlueprintMeta(version, sections, manager);
    }

    /** Rolls this meta back to a {@link #copy} taken from it. */
    public void restore(BlueprintMeta snapshot) {
        manager = snapshot.manager;
    }

    /** Byte range [start, end) of the container's text member (type byte included), or null. */
    private int[] textSpan() {
        if (manager == null) {
            return null;
        }
        try {
            ByteBuffer in = ByteBuffer.wrap(manager);
            in.getShort(); // tag version
            byte root = in.get();
            if (Math.abs(root) != T_STRUCT) {
                return null;
            }
            if (root > 0) {
                utf(in);
            }
            for (int i = 0;; i++) {
                int start = in.position();
                byte t = in.get();
                if (t == T_FINISH) {
                    return null; // container too short to have text
                }
                if (t > 0) {
                    utf(in);
                }
                skipPayload(in, (byte) Math.abs(t));
                if (i == TEXT_MEMBER) {
                    return Math.abs(t) == T_STRUCT ? new int[]{start, in.position()} : null;
                }
            }
        } catch (BufferUnderflowException | IllegalArgumentException | IOException e) {
            return null;
        }
    }

    /** Steps over one tag payload (game {@code Tag.readPayload}). */
    private static void skipPayload(ByteBuffer in, byte type) throws IOException {
        switch (type) {
            case 0, 17 -> {
            }
            case 1 -> skip(in, 1);
            case 2 -> skip(in, 2);
            case 3, 5 -> skip(in, 4);
            case 4, 6 -> skip(in, 8);
            case 7 -> skip(in, in.getInt());
            case 8 -> utf(in);
            case 9, 10 -> skip(in, 12);
            case 11 -> skip(in, 3);
            case 12 -> {
                byte lt = in.get();
                for (int n = in.getInt(); n > 0; n--) {
                    skipPayload(in, lt);
                }
            }
            case T_STRUCT -> {
                byte t;
                do {
                    byte pt = in.get();
                    t = (byte) Math.abs(pt);
                    if (pt > 0) {
                        utf(in);
                    }
                    skipPayload(in, t);
                } while (t != T_FINISH);
            }
            case T_SERIALIZABLE -> {
                // ponytail: only the factories seen in real manager tags; others make text read-only for that blueprint
                byte factory = in.get();
                if (factory == LONG_SET_FACTORY) {
                    skip(in, in.getInt() * 8L);
                } else if (factory == LONG_TRANSFORM_MAP_FACTORY) {
                    skip(in, in.getInt() * (8L + 12 * 4));
                } else {
                    throw new IOException("serializable tag factory " + factory);
                }
            }
            case 15 -> skip(in, 16);
            case 16 -> skip(in, 64);
            case 18 -> skip(in, 36);
            default -> throw new IOException("unknown tag type " + type);
        }
    }

    /** {@code DataInput.readUTF} (modified UTF-8) at the buffer's position. */
    private static String utf(ByteBuffer in) throws IOException {
        int len = in.getShort() & 0xFFFF;
        byte[] b = new byte[len + 2];
        b[0] = (byte) (len >> 8);
        b[1] = (byte) len;
        in.get(b, 2, len);
        return new DataInputStream(new ByteArrayInputStream(b)).readUTF();
    }

    private static void skip(ByteBuffer in, long n) {
        if (n < 0 || n > in.remaining()) {
            throw new BufferUnderflowException();
        }
        in.position(in.position() + (int) n);
    }
}
