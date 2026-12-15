package smc.smedit.ui.act.file;

import java.awt.Component;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.swing.JComboBox;
import javax.swing.JOptionPane;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ship.logic.Smd3Logic;

/**
 * Asks which blueprint format to save in (defaulting to the installed game's), then warns about blocks
 * that format or the install can't hold and offers to leave them out.
 */
public final class SaveFormatDialog {

    /** The chosen {@code .smd3} version and the block ids to leave out (possibly empty). */
    public record Choice(int version, Set<Short> strip) {
    }

    private SaveFormatDialog() {
    }

    /**
     * Saving in place: keeps {@code version} (or the installed game's, when unknown) without
     * asking, unless some blocks can't be saved in it, which goes through {@link #ask}.
     * Null if the user cancelled.
     */
    public static Choice quiet(Component parent, String what, List<SparseMatrix<Block>> grids, int version) {
        int v = version >= 0 ? version : SaveFormat.installedVersion(StarMadeLogic.getInstance().getBaseDir());
        for (SparseMatrix<Block> g : grids) {
            if (!SaveFormat.unsupported(g, v, SaveFormat.installedBlocks()).isEmpty()) {
                return ask(parent, what, grids, version);
            }
        }
        return new Choice(v, Set.of());
    }

    /** Null if the user cancelled. {@code loadedVersion} is what the entity was read as (-1 if unknown). */
    public static Choice ask(Component parent, String what, List<SparseMatrix<Block>> grids, int loadedVersion) {
        int installed = SaveFormat.installedVersion(StarMadeLogic.getInstance().getBaseDir());
        int[] versions = {Smd3Logic.VERSION, Smd3Logic.VERSION_6};
        String[] labels = new String[versions.length];
        for (int i = 0; i < versions.length; i++) {
            labels[i] = SaveFormat.label(versions[i])
                    + (versions[i] == installed ? " — your StarMade install" : "")
                    + (versions[i] == Smd3Logic.VERSION ? "" : " — older game builds");
        }
        JComboBox<String> combo = new JComboBox<>(labels);
        combo.setSelectedIndex(installed == Smd3Logic.VERSION ? 0 : 1);
        String loaded = loadedVersion < 0 ? "" : "Loaded as: " + SaveFormat.label(loadedVersion) + "\n";
        if (JOptionPane.showConfirmDialog(parent, new Object[]{loaded + "Save " + what + " in format:", combo},
                "Blueprint format", JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
            return null;
        }
        int version = versions[combo.getSelectedIndex()];

        Map<Short, Integer> bad = new TreeMap<>();
        for (SparseMatrix<Block> g : grids) {
            SaveFormat.unsupported(g, version, SaveFormat.installedBlocks()).forEach((id, n) -> bad.merge(id, n, Integer::sum));
        }
        if (bad.isEmpty()) {
            return new Choice(version, Set.of());
        }
        boolean mustStrip = SaveFormat.anyTooLarge(bad, version);
        String msg = what + " has blocks that " + SaveFormat.label(version) + " or your StarMade install doesn't support:\n\n"
                + SaveFormat.describe(bad, 15) + "\n"
                + (mustStrip ? "Some ids are too large for this format, so they can't be saved as-is.\n" : "")
                + "Strip them from the saved copy? (The open entity isn't changed.)";
        Object[] options = mustStrip ? new Object[]{"Strip and save", "Cancel"}
                : new Object[]{"Strip and save", "Save anyway", "Cancel"};
        int answer = JOptionPane.showOptionDialog(parent, msg, "Unsupported blocks", JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[0]);
        if (answer == 0) {
            return new Choice(version, bad.keySet());
        }
        if (!mustStrip && answer == 1) {
            return new Choice(version, Set.of());
        }
        return null;
    }
}
