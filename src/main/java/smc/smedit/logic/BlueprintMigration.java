package smc.smedit.logic;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;
import smc.smedit.ui.act.plugin.PluginProgressDlg;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.script.NullPluginCallback;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.DataLogic;
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.ship.logic.Smd3Logic;

/**
 * Converts every blueprint under a folder to one {@code .smd3} version, into a separate output folder.
 *
 * <p>Each blueprint folder is copied as-is (header, logic, meta, mod mappings, docked {@code ATTACHED_n}
 * children), then its block data is rewritten at the target version. The header is only regenerated when
 * blocks were stripped, since its element counts change. The source folder is never modified.
 */
public final class BlueprintMigration {

    private static final Logger log = Logger.getLogger(BlueprintMigration.class.getName());

    private BlueprintMigration() {
    }

    /**
     * Migrates {@code source} (a blueprints folder, or a single blueprint folder) into {@code target}.
     * Blocks the version or install can't hold are stripped when {@code strip} is set; otherwise a blueprint
     * with ids too large for the version is skipped, and one with only unknown ids is written as-is.
     *
     * @return a human-readable report, one line per blueprint folder
     */
    public static String migrate(File source, File target, int version, boolean strip, IPluginCallback cb)
            throws IOException {
        Path src = source.getCanonicalFile().toPath();
        Path dst = target.getCanonicalFile().toPath();
        if (dst.startsWith(src) || src.startsWith(dst)) {
            throw new IOException("The output folder must be outside the source folder (and not contain it).");
        }
        File[] blueprints = isBlueprint(source) ? new File[]{source}
                : source.listFiles(f -> f.isDirectory() && isBlueprint(f));
        if (blueprints == null || blueprints.length == 0) {
            throw new IOException("No blueprints found in " + source);
        }
        Arrays.sort(blueprints);
        Set<Short> known = SaveFormat.installedBlocks();
        StringBuilder report = new StringBuilder("Migrating " + blueprints.length + " blueprint(s) to "
                + SaveFormat.label(version) + (strip ? ", stripping unsupported blocks" : "") + "\n"
                + (known == null ? "No StarMade block config loaded: only checking ids against the format.\n" : "")
                + "From: " + source + "\nTo:   " + target + "\n\n");
        int[] tally = new int[3]; // converted, skipped, failed (top-level blueprints)
        cb.startTask(blueprints.length);
        for (File bp : blueprints) {
            if (cb.isPleaseCancel()) {
                report.append("Cancelled.\n");
                break;
            }
            File out = new File(target, bp.getName());
            if (out.exists()) {
                report.append("FAILED   ").append(bp.getName()).append(": already exists in the output folder\n");
                tally[2]++;
                tick(cb);
                continue;
            }
            // Lines for this blueprint (and its docked children) only land in the report once it's done.
            StringBuilder lines = new StringBuilder();
            try {
                copyTree(bp.toPath(), out.toPath());
                migrateTree(out, version, strip, known, bp.getName(), lines);
                report.append(lines);
                tally[0]++;
            } catch (Skip e) {
                deleteTree(out.toPath()); // a parent missing a docked child would fail to load in the game
                report.append("SKIPPED  ").append(e.getMessage());
                tally[1]++;
            } catch (Exception e) {
                log.log(Level.WARNING, "Migrating " + bp + " failed", e);
                if (out.exists()) {
                    deleteTree(out.toPath());
                }
                report.append("FAILED   ").append(bp.getName()).append(": ").append(e.getMessage()).append('\n');
                tally[2]++;
            }
            tick(cb);
        }
        cb.endTask();
        report.append("\n").append(tally[0]).append(" converted, ").append(tally[1]).append(" skipped, ")
                .append(tally[2]).append(" failed.\n");
        try {
            Files.writeString(new File(target, "migration-report.txt").toPath(), report);
        } catch (IOException e) {
            log.log(Level.WARNING, "Could not write migration report", e);
        }
        return report.toString();
    }

    /** Rewrites {@code dir}'s data and then each docked child folder's (each is a blueprint of its own). */
    private static void migrateTree(File dir, int version, boolean strip, Set<Short> known, String label,
            StringBuilder report) throws IOException {
        migrateOne(dir, version, strip, known, label, report);
        File[] children = dir.listFiles(f -> f.isDirectory() && isBlueprint(f));
        if (children != null) {
            Arrays.sort(children);
            for (File child : children) {
                migrateTree(child, version, strip, known, label + "/" + child.getName(), report);
            }
        }
    }

    private static void migrateOne(File dir, int version, boolean strip, Set<Short> known, String label,
            StringBuilder report) throws IOException {
        File dataDir = new File(dir, "DATA");
        String name = dir.getName(); // writeFiles replaces the old data files whatever they're named
        int from = Smd3Logic.fileVersion(dataDir);
        // Mod blocks are named in the meta; leave them to the game's mod handling.
        File meta = new File(dir, "meta.smbpm");
        if (meta.isFile()) {
            try {
                BlockGroups.MOD_NAMES.putAll(BlueprintMeta.read(meta).getModBlocks());
            } catch (Exception e) {
                // pre-v4 meta: no mod mappings to honour
            }
        }
        SparseMatrix<Block> grid = ShipLogic.getBlocks(DataLogic.readFiles(dataDir, name, new NullPluginCallback()));
        Map<Short, Integer> bad = SaveFormat.unsupported(grid, version, known);
        String arrow = SaveFormat.label(from) + " → v" + version;
        if (!bad.isEmpty() && !strip && SaveFormat.anyTooLarge(bad, version)) {
            throw new Skip(label + ": ids too large for v" + version + " (enable stripping to convert it)\n"
                    + indent(SaveFormat.describe(bad, 10)));
        }
        if (from == version && (bad.isEmpty() || !strip)) {
            report.append("OK       ").append(label).append(": already v").append(version).append(", copied\n");
            appendUnknown(report, bad);
            return;
        }
        if (strip && !bad.isEmpty()) {
            grid = SaveFormat.without(grid, bad.keySet());
            File header = new File(dir, "header.smbph");
            Smbp5Logic.EntityKind kind = Smbp5Logic.readKind(header); // before the rewrite truncates it
            try (OutputStream os = new FileOutputStream(header)) {
                Smbp5Logic.writeHeader(grid, kind == null ? Smbp5Logic.EntityKind.SHIP : kind, os);
            }
            report.append("STRIPPED ").append(label).append(": ").append(arrow).append(", removed\n")
                    .append(indent(SaveFormat.describe(bad, 10)));
        } else {
            report.append("OK       ").append(label).append(": ").append(arrow).append('\n');
            appendUnknown(report, bad);
        }
        Smd3Logic.writeFiles(grid, dataDir, name, version);
    }

    /** A blueprint left out of the migration; the message is its report line(s). */
    private static final class Skip extends IOException {
        Skip(String message) {
            super(message);
        }
    }

    private static void appendUnknown(StringBuilder report, Map<Short, Integer> bad) {
        if (!bad.isEmpty()) {
            report.append("         warning: blocks your install doesn't know were kept\n")
                    .append(indent(SaveFormat.describe(bad, 10)));
        }
    }

    private static String indent(String lines) {
        return lines.replaceAll("(?m)^(?=.)", "           ");
    }

    private static boolean isBlueprint(File dir) {
        return new File(dir, "header.smbph").isFile();
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> paths = Files.walk(from)) {
            for (Path p : (Iterable<Path>) paths::iterator) {
                Path q = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(q);
                } else {
                    Files.copy(p, q, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    private static void deleteTree(Path root) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path p : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) {
                Files.delete(p);
            }
        }
    }

    /**
     * Advances the progress bar. Cancel makes {@code workTask} throw; here it is checked at the top of
     * the loop instead, so the report of what was already done is still written.
     */
    private static void tick(IPluginCallback cb) {
        try {
            cb.workTask(1);
        } catch (PluginProgressDlg.Cancelled e) {
            // the loop stops at its next pass
        }
    }
}
