package smc.smedit.ship.logic;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.Set;
import java.util.zip.InflaterInputStream;

import smc.smedit.logic.utils.FileUtils;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Draft;
import smc.smedit.vecmath.Point3i;

/**
 * A modern (v4+) {@code meta.smbpm}, kept byte-for-byte so saving a blueprint doesn't drop its
 * rails, docks, AI, cargo and manager state (text, inventories, ...).
 *
 * <p>Layout (game {@code BlueprintEntry.readMeta/writeMeta}): {@code int version}, then typed sections
 * until {@code FINISH (1)} or {@code SEG_MANAGER (2)}, which is followed by the manager tag to end of
 * file. Sections are only parsed far enough to find their boundaries and the child blueprints they
 * reference. Of the manager's {@code container} struct only text (member 6) and the builder's draft
 * (member 23) are ever rewritten, everything else is copied as read.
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
    /** Index of the builder's draft there: BYTE_ARRAY, or a BYTE when there is none. */
    static final int DRAFT_MEMBER = 23;

    private static final byte T_FINISH = 0;
    private static final byte T_BYTE = 1;
    private static final byte T_INT = 3;
    private static final byte T_LONG = 4;
    private static final byte T_FLOAT = 5;
    private static final byte T_BYTES = 7;
    private static final byte T_STRING = 8;
    private static final byte T_STRUCT = 13;
    private static final byte T_SERIALIZABLE = 14;
    /** SerializableTagRegister index of TagSerializableLongSet: {@code int n; n × long}. */
    private static final int LONG_SET_FACTORY = 3;
    /** SerializableTagRegister index of TagSerializableLong2TransformMap: {@code int n; n × (long, 12 floats)}. */
    private static final int LONG_TRANSFORM_MAP_FACTORY = 6;

    /**
     * A section as read. For RAIL, {@code railPrefix} is how many leading bytes come before the child
     * list (root bounds, own UID, wireless markers); the list is rebuilt from {@link #railTags} on write,
     * so a child can be undocked or its tag changed. -1 for other sections, which are copied verbatim.
     */
    private record Section(byte type, byte[] bytes, List<String> children, int railPrefix) {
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

    /** Each rail-docked child's rail tag (its dock relation), by child folder name. */
    private final Map<String, byte[]> railTags = new LinkedHashMap<>();

    private BlueprintMeta(int version, List<Section> sections, byte[] manager, Map<String, byte[]> railTags) {
        this.version = version;
        this.sections = sections;
        this.manager = manager;
        this.railTags.putAll(railTags);
    }

    /**
     * The uncompressed rail tag the game wrote for child folder {@code folder} (SM:
     * {@code RailController.getTag}: which rail block it sits on, its docker block, turret and
     * rail-movement transforms), or null.
     */
    public byte[] getRailTag(String folder) {
        return railTags.get(folder);
    }

    /** Replaces child {@code folder}'s rail tag (e.g. a new turret aim). */
    public void setRailTag(String folder, byte[] tag) {
        if (railTags.containsKey(folder)) {
            railTags.put(folder, tag);
            railChanged = true;
        }
    }

    /**
     * Set when a dock here changed (or this entity was docked or undocked), so the rail bounds are
     * recomputed on save; an untouched meta keeps the game's own bounds and saves byte for byte.
     */
    private boolean railChanged;

    public boolean isRailChanged() {
        return railChanged;
    }

    public void markRailChanged() {
        railChanged = true;
    }

    /**
     * The rail section's bounds: min x,y,z then max x,y,z, the whole docked tree's box in this
     * entity's centred space (zeros for a docked entity). Null without a rail section.
     */
    public float[] getRailBounds() {
        Section rail = railSection();
        if (rail == null) {
            return null;
        }
        ByteBuffer in = ByteBuffer.wrap(rail.bytes(), 1, 24);
        float[] out = new float[6];
        for (int i = 0; i < 6; i++) {
            out[i] = in.getFloat();
        }
        return out;
    }

    /** Sets {@link #getRailBounds}; does nothing without a rail section. */
    public void setRailBounds(float[] bounds) {
        Section rail = railSection();
        if (rail == null) {
            return;
        }
        byte[] bytes = rail.bytes().clone();
        ByteBuffer out = ByteBuffer.wrap(bytes, 1, 24);
        for (float f : bounds) {
            out.putFloat(f);
        }
        sections.set(sections.indexOf(rail), new Section(rail.type(), bytes, rail.children(), rail.railPrefix()));
    }

    private Section railSection() {
        return sections.stream().filter(s -> s.railPrefix() >= 0).findFirst().orElse(null);
    }

    /** A meta with no sections, for a blueprint that never had one (e.g. one a child is docked to). */
    public static BlueprintMeta blank() {
        return new BlueprintMeta(VERSION, new ArrayList<>(), null, Map.of());
    }

    /**
     * Docks child {@code name} ({@code Parent/ATTACHED_n}) here with rail tag {@code tag}, adding a
     * rail section when there is none. {@code min}/{@code max} are the docked tree's bounds the game
     * reads for spawn room; they are only set for a new section.
     * Todo: an existing section keeps its bounds, which may be too small after a re-dock; the
     * game only uses them to check there's room to spawn.
     */
    public void addRailChild(String name, byte[] tag, float[] min, float[] max) {
        Section rail = sections.stream().filter(s -> s.railPrefix() >= 0).findFirst().orElse(null);
        if (rail == null) {
            ByteArrayOutputStream prefix = new ByteArrayOutputStream();
            try {
                DataOutputStream out = new DataOutputStream(prefix);
                out.writeByte(RAIL);
                for (float f : min) {
                    out.writeFloat(f);
                }
                for (float f : max) {
                    out.writeFloat(f);
                }
                out.writeUTF(""); // own rail UID: the game derives it again on spawn
                out.writeInt(0);  // no wireless logic markers
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            rail = new Section(RAIL, prefix.toByteArray(), new ArrayList<>(), prefix.size());
            sections.add(rail);
        }
        if (rail.children().stream().noneMatch(c -> folderName(c).equals(folderName(name)))) {
            rail.children().add(name);
        }
        railTags.put(folderName(name), tag);
        railChanged = true;
    }

    /** Drops child {@code folder}'s rail entry: it is no longer docked here. */
    public void removeRailChild(String folder) {
        railChanged |= railTags.remove(folder) != null;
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

    /** The child blueprint folders (e.g. {@code ATTACHED_0}) the dock and rail sections name, in order. */
    public List<String> getChildFolders() {
        return sections.stream().flatMap(s -> s.children().stream()).map(BlueprintMeta::folderName)
                .filter(c -> railTags.containsKey(c) || !isRailChild(c)).distinct().toList();
    }

    /** A child name as stored ({@code Parent/ATTACHED_0}) → its folder ({@code ATTACHED_0}). */
    private static String folderName(String child) {
        return child.substring(child.lastIndexOf('/') + 1);
    }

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
            Map<String, byte[]> railTags = new LinkedHashMap<>();
            while (true) {
                int start = in.position();
                byte type = in.get();
                if (type == FINISH) {
                    return new BlueprintMeta(version, sections, null, railTags);
                }
                if (type == SEG_MANAGER) {
                    byte[] manager = new byte[in.remaining()];
                    in.get(manager);
                    return new BlueprintMeta(version, sections, manager, railTags);
                }
                List<String> children = new ArrayList<>();
                int railPrefix = -1;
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
                        railPrefix = in.position() - start;
                        for (int n = in.getInt(); n > 0; n--) {
                            String child = utf(in);
                            children.add(child);
                            byte[] tag = new byte[in.getInt()];
                            in.get(tag);
                            railTags.put(folderName(child), tag);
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
                sections.add(new Section(type, raw, children, railPrefix));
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
        write(dir, false);
    }

    /**
     * {@link #write(File)}, or with {@code keepAllSections} every dock/rail section regardless of
     * child folders — for SMEdit's own scene storage, where children are stored as separate objects.
     */
    public void write(File dir, boolean keepAllSections) throws IOException {
        if (modMappings != null) {
            FileUtils.writeAtomically(new File(dir, MOD_MAPPINGS), os -> os.write(modMappings));
        }
        // Through a temporary file: a failed write must not truncate the blueprint's only meta (a
        // truncated one is dropped on the next load, and with it every rail dock and block text).
        FileUtils.writeAtomically(new File(dir, "meta.smbpm"), os -> {
            DataOutputStream out = new DataOutputStream(os);
            out.writeInt(version);
            for (Section s : sections) {
                if (s.railPrefix() >= 0) {
                    writeRail(out, s, dir, keepAllSections);
                } else if (keepAllSections || s.children().stream().allMatch(c -> new File(dir, folderName(c)).isDirectory())) {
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
        });
    }

    /**
     * A RAIL section with the children still docked here (and, unless {@code keepAll}, whose folder
     * exists in {@code dir}: the game fails to load a parent naming a missing child).
     */
    private void writeRail(DataOutputStream out, Section s, File dir, boolean keepAll) throws IOException {
        List<String> kept = s.children().stream()
                .filter(c -> railTags.containsKey(folderName(c)))
                .filter(c -> keepAll || new File(dir, folderName(c)).isDirectory()).toList();
        out.write(s.bytes(), 0, s.railPrefix());
        out.writeInt(kept.size());
        for (String c : kept) {
            byte[] tag = railTags.get(folderName(c));
            out.writeUTF(c);
            out.writeInt(tag.length);
            out.write(tag);
        }
    }

    private boolean isRailChild(String folder) {
        return sections.stream().anyMatch(s -> s.railPrefix() >= 0
                && s.children().stream().anyMatch(c -> folderName(c).equals(folder)));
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
        writeText(entries, span);
    }

    /**
     * Moves every stored text entry by {@code delta} (orientation kept), for when all blocks moved, e.g.
     * relocating the core. Does nothing when this meta has no text this reader can rewrite.
     */
    public void moveText(Point3i delta) throws IOException {
        mapText(p -> new Point3i(p.x + delta.x, p.y + delta.y, p.z + delta.z));
    }

    /**
     * Moves every block text from position p to {@code map.apply(p)}; text whose block maps to null
     * (it no longer exists) is dropped.
     */
    public void mapText(UnaryOperator<Point3i> map) throws IOException {
        int[] span = textSpan();
        if (span == null) {
            return;
        }
        Map<Long, String> entries = new LinkedHashMap<>();
        rawText().forEach((key, value) -> {
            Point3i to = map.apply(position(key));
            if (to != null) {
                entries.put((key & ~0xFFFFFFFFFFFFL) | TemplateLogic.pack(to.x, to.y, to.z), value);
            }
        });
        writeText(entries, span);
    }

    /** Whether this meta holds manager state (inventories, settings, …) keyed by block position. */
    public boolean hasManagerData() {
        return manager != null;
    }

    /** Whether it has a pre-rail DOCKING section, whose block positions SMEdit can't rewrite. */
    public boolean hasLegacyDocking() {
        return sections.stream().anyMatch(sec -> sec.type() == DOCKING);
    }

    /** Folders of the rail-docked children whose tags this meta holds. */
    public Set<String> railChildren() {
        return Set.copyOf(railTags.keySet());
    }

    private void writeText(Map<Long, String> entries, int[] span) throws IOException {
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
        BlueprintMeta copy = new BlueprintMeta(version, copySections(sections), manager, railTags);
        copy.modMappings = modMappings;
        copy.railChanged = railChanged;
        return copy;
    }

    /** Rolls this meta back to a {@link #copy} taken from it (text and other manager state, rail tags). */
    public void restore(BlueprintMeta snapshot) {
        manager = snapshot.manager;
        railTags.clear();
        railTags.putAll(snapshot.railTags);
        sections.clear();
        sections.addAll(copySections(snapshot.sections));
        railChanged = snapshot.railChanged;
    }

    /** Sections are immutable but a rail section's child list grows when something docks: copy those. */
    private static List<Section> copySections(List<Section> from) {
        List<Section> out = new ArrayList<>();
        for (Section s : from) {
            out.add(new Section(s.type(), s.bytes(), new ArrayList<>(s.children()), s.railPrefix()));
        }
        return out;
    }

    /** Byte range [start, end) of the container's text member (type byte included), or null. */
    private int[] textSpan() {
        List<int[]> members = memberSpans();
        if (members == null || members.size() <= TEXT_MEMBER) {
            return null;
        }
        int[] span = members.get(TEXT_MEMBER);
        return Math.abs(manager[span[0]]) == T_STRUCT ? span : null;
    }

    /**
     * Byte ranges [start, end) of the container's members (type byte included), without the FINISH; as far
     * as {@link #skipPayload} gets, so there may be more. Null without a container.
     */
    private List<int[]> memberSpans() {
        if (manager == null) {
            return null;
        }
        List<int[]> spans = new ArrayList<>();
        membersComplete = false;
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
            while (true) {
                int start = in.position();
                byte t = in.get();
                if (t == T_FINISH) {
                    membersComplete = true;
                    return spans;
                }
                if (t > 0) {
                    utf(in);
                }
                skipPayload(in, (byte) Math.abs(t));
                spans.add(new int[]{start, in.position()});
            }
        } catch (BufferUnderflowException | IllegalArgumentException | IOException e) {
            return spans;
        }
    }

    /** Whether the last {@link #memberSpans} got to the container's end. */
    private boolean membersComplete;

    /** The builder's draft saved with this entity, or null if there is none or it can't be read. */
    public Draft getDraft() {
        if (draftOf != manager) {
            draftOf = manager;
            draft = readDraft();
        }
        return draft;
    }

    /** {@link #getDraft} as read from the manager bytes {@link #draftOf}, which are never changed in place. */
    private Draft draft;
    private byte[] draftOf;

    private Draft readDraft() {
        List<int[]> members = memberSpans();
        if (members == null || members.size() <= DRAFT_MEMBER) {
            return null;
        }
        int[] span = members.get(DRAFT_MEMBER);
        try {
            ByteBuffer in = ByteBuffer.wrap(manager, span[0], span[1] - span[0]);
            byte t = in.get();
            if (Math.abs(t) != T_BYTES) {
                return null;
            }
            if (t > 0) {
                utf(in);
            }
            byte[] data = new byte[in.getInt()];
            in.get(data);
            return DraftLogic.decode(data);
        } catch (BufferUnderflowException | IOException e) {
            return null;
        }
    }

    /**
     * Saves {@code to} with this entity in place of the draft it has; null for none. Manager data that has
     * no room for one yet gets it, with the members in between as the game writes them for a new entity.
     */
    public void setDraft(Draft to) throws IOException {
        List<int[]> members = memberSpans();
        if (manager != null && (members == null || !membersComplete)) {
            throw new IOException("This blueprint's manager data can't be edited safely; draft left unchanged");
        }
        if (to == null && (members == null || members.size() <= DRAFT_MEMBER)) {
            return;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        int count = 0;
        if (manager == null) {
            out.writeShort(0); // tag version
            out.writeByte(T_STRUCT);
            out.writeUTF("container");
        } else {
            count = members.size();
            int upTo = count > DRAFT_MEMBER ? members.get(DRAFT_MEMBER)[0] : manager.length - 1; // the FINISH
            out.write(manager, 0, upTo);
        }
        for (int i = count; i < DRAFT_MEMBER; i++) {
            writeDefaultMember(out, i);
        }
        if (to == null || to.isEmpty()) {
            out.writeByte(-T_BYTE);
            out.writeByte(0);
        } else {
            byte[] data = DraftLogic.encode(to);
            out.writeByte(-T_BYTES);
            out.writeInt(data.length);
            out.write(data);
        }
        if (count > DRAFT_MEMBER) {
            int from = members.get(DRAFT_MEMBER)[1];
            out.write(manager, from, manager.length - from);
        } else {
            out.writeByte(T_FINISH);
        }
        manager = bytes.toByteArray();
    }

    /** Moves the draft by {@code delta} blocks, for when all blocks moved. Does nothing without one. */
    public void moveDraft(Point3i delta) throws IOException {
        Draft d = getDraft();
        if (d != null) {
            setDraft(DraftLogic.moved(d, delta.x, delta.y, delta.z));
        }
    }

    /** Container member {@code i} as the game (SM: {@code ManagerContainer.toTagStructure}) writes it with nothing in it. */
    private static void writeDefaultMember(DataOutputStream out, int i) throws IOException {
        switch (i) {
            case 0, 6, 7, 9, 13, 14, 19, 20 -> writeStruct(out, null); // inventories, text, block counts, modules, ...
            case 1 -> {
                out.writeByte(T_INT);
                out.writeUTF("shipMan0");
                out.writeInt(0);
            }
            case 5 -> { // activation state
                out.writeByte(T_STRUCT);
                out.writeUTF("a");
                for (int k = 0; k < 3; k++) {
                    writeStruct(out, null);
                }
                out.writeByte(T_FINISH);
            }
            case 11 -> { // hotbar slots
                out.writeByte(-T_STRUCT);
                writeByte(out, 0);
                writeStruct(out, null);
                out.writeByte(T_FINISH);
            }
            case 15 -> { // reactors: none chosen, none there, default priorities, in use, no cooldowns
                out.writeByte(-T_STRUCT);
                writeByte(out, 1);
                out.writeByte(-T_LONG);
                out.writeLong(Long.MIN_VALUE);
                out.writeByte(-T_STRUCT);
                writeByte(out, 0);
                writeStruct(out, null);
                out.writeByte(T_FINISH);
                writeByte(out, 1);
                writeByte(out, 1);
                for (int k = 0; k < 2; k++) {
                    out.writeByte(-T_FLOAT);
                    out.writeFloat(0);
                }
                out.writeByte(T_FINISH);
            }
            case 16 -> writeByte(out, 1); // pull permission: ask
            case 17 -> writeStruct(out, "ModMCModules");
            case 18 -> writeStruct(out, "blockCustomData");
            default -> writeByte(out, 0); // the game takes a BYTE as "none" for the others
        }
    }

    private static void writeByte(DataOutputStream out, int value) throws IOException {
        out.writeByte(-T_BYTE);
        out.writeByte(value);
    }

    /** An empty struct. */
    private static void writeStruct(DataOutputStream out, String name) throws IOException {
        out.writeByte(name == null ? -T_STRUCT : T_STRUCT);
        if (name != null) {
            out.writeUTF(name);
        }
        out.writeByte(T_FINISH);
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
                // Todo: only the factories seen in real manager tags; others make text read-only for that blueprint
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
