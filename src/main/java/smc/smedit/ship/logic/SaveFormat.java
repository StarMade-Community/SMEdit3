package smc.smedit.ship.logic;

import java.io.File;
import java.io.IOException;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipFile;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/**
 * Which block format to save in, and which blocks the target can't hold.
 *
 * <p>Two generations exist: 4-byte blocks (blueprint {@code .smd3} v7, template v8; game builds since
 * {@code SegmentData4Byte}, 2026-05) and 3-byte blocks (blueprint v6, template v5; older builds such as
 * 0.305.x). The installed game's generation is read from its {@code StarMade.jar}.
 */
public final class SaveFormat {

    static final String SEGMENT_4BYTE = "org/schema/game/common/data/world/SegmentData4Byte.class";

    private SaveFormat() {
    }

    /**
     * The {@code .smd3} version the install at {@code baseDir} writes: {@link Smd3Logic#VERSION} when its
     * {@code StarMade.jar} has 4-byte segments, {@link Smd3Logic#VERSION_6} when it doesn't, and
     * {@link Smd3Logic#VERSION} when there is no jar to look at.
     */
    public static int installedVersion(File baseDir) {
        File jar = baseDir == null ? null : new File(baseDir, "StarMade.jar");
        if (jar == null || !jar.isFile()) {
            return Smd3Logic.VERSION;
        }
        try (ZipFile z = new ZipFile(jar)) {
            return z.getEntry(SEGMENT_4BYTE) != null ? Smd3Logic.VERSION : Smd3Logic.VERSION_6;
        } catch (IOException e) {
            return Smd3Logic.VERSION;
        }
    }

    /** The template version of the same generation as a blueprint version. */
    public static int templateVersion(int smd3Version) {
        return smd3Version >= Smd3Logic.VERSION ? TemplateLogic.VERSION : TemplateLogic.VERSION_3BYTE;
    }

    /** Largest block id a blueprint version can store (13 bits for v7, 11 before). */
    public static int maxId(int smd3Version) {
        return smd3Version >= Smd3Logic.VERSION ? 0x1FFF : 0x7FF;
    }

    /** Block ids the loaded install's {@code BlockConfig.xml} defines, or null when none is loaded. */
    public static Set<Short> installedBlocks() {
        return BlockTypeColors.BLOCK_HITPOINTS.isEmpty() ? null : BlockTypeColors.BLOCK_HITPOINTS.keySet();
    }

    /**
     * Ids in {@code grid} the target can't hold, with their counts: too large for {@code smd3Version}, or
     * not in {@code known} (skipped when null). Mod blocks (named by the blueprint's mod mappings) are left
     * to the game's own mod handling.
     */
    public static Map<Short, Integer> unsupported(SparseMatrix<Block> grid, int smd3Version, Set<Short> known) {
        Map<Short, Integer> out = new TreeMap<>();
        int max = maxId(smd3Version);
        for (Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            short id = grid.get(it.next()).getBlockID();
            if ((id & 0xFFFF) > max || known != null && !known.contains(id) && !BlockGroups.MOD_NAMES.containsKey(id)) {
                out.merge(id, 1, Integer::sum);
            }
        }
        return out;
    }

    /** True if any id can't be written at all in {@code smd3Version} (so "save anyway" would fail). */
    public static boolean anyTooLarge(Map<Short, Integer> ids, int smd3Version) {
        return ids.keySet().stream().anyMatch(id -> (id & 0xFFFF) > maxId(smd3Version));
    }

    /** {@code grid} without blocks whose id is in {@code ids}; the same grid when there is nothing to drop. */
    public static SparseMatrix<Block> without(SparseMatrix<Block> grid, Set<Short> ids) {
        if (ids == null || ids.isEmpty()) {
            return grid;
        }
        SparseMatrix<Block> out = new SparseMatrix<>();
        for (Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            Block b = grid.get(p);
            if (!ids.contains(b.getBlockID())) {
                out.set(p, b);
            }
        }
        return out;
    }

    /** One line per id: "Name (id 1234) ×5", at most {@code limit} lines. */
    public static String describe(Map<Short, Integer> ids, int limit) {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Map.Entry<Short, Integer> e : ids.entrySet()) {
            if (n++ == limit) {
                sb.append("… and ").append(ids.size() - limit).append(" more\n");
                break;
            }
            String name = BlockGroups.BLOCK_NAMES.getOrDefault(e.getKey(), legacyName(e.getKey()));
            sb.append(name).append(" (id ").append(e.getKey() & 0xFFFF).append(") ×").append(e.getValue()).append('\n');
        }
        return sb.toString();
    }

    /** A block's BlockTypes.properties key (kept there for removed blocks), or "Unknown block". */
    private static String legacyName(short id) {
        if (BlockTypeColors.mBlockTypes != null) {
            for (Map.Entry<Object, Object> e : BlockTypeColors.mBlockTypes.entrySet()) {
                if (String.valueOf(id & 0xFFFF).equals(String.valueOf(e.getValue()).trim())) {
                    return String.valueOf(e.getKey());
                }
            }
        }
        return "Unknown block";
    }

    /** Short label for a blueprint data version, e.g. "v7 (4-byte blocks)". */
    public static String label(int smd3Version) {
        if (smd3Version < 0) {
            return "no block data";
        }
        if (smd3Version == 0) {
            return "legacy .smd2";
        }
        return "v" + smd3Version + (smd3Version >= Smd3Logic.VERSION ? " (4-byte blocks)" : " (3-byte blocks)");
    }
}
