package smc.smedit.ui.act.file;

import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.io.File;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import smc.smedit.logic.BlueprintMigration;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ship.logic.Smd3Logic;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.act.GenericAction;

/**
 * File ▸ Migrate Blueprints…: converts a folder of blueprints (or one blueprint) to a chosen data format,
 * writing the results and a report to a separate folder.
 */
public class MigrateBlueprintsAction extends GenericAction {

    private final RenderFrame mFrame;

    public MigrateBlueprintsAction(RenderFrame frame) {
        mFrame = frame;
        setName("Migrate Blueprints…");
        setToolTipText("Convert a folder of blueprints to another StarMade format");
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        File base = StarMadeLogic.getInstance().getBaseDir();
        File source = chooseDir("Blueprints folder (or one blueprint) to migrate",
                base == null ? null : new File(base, "blueprints"), "Choose");
        if (source == null) {
            return;
        }
        File target = chooseDir("Output folder for the migrated copies (the originals aren't changed)",
                new File(source.getParentFile(), source.getName() + "-migrated"), "Migrate here");
        if (target == null) {
            return;
        }

        int installed = SaveFormat.installedVersion(base);
        int[] versions = {Smd3Logic.VERSION, Smd3Logic.VERSION_6};
        String[] labels = new String[versions.length];
        for (int i = 0; i < versions.length; i++) {
            labels[i] = SaveFormat.label(versions[i]) + (versions[i] == installed ? " — your StarMade install" : "");
        }
        JComboBox<String> combo = new JComboBox<>(labels);
        combo.setSelectedIndex(installed == Smd3Logic.VERSION ? 0 : 1);
        JCheckBox strip = new JCheckBox("Strip blocks the format or your install doesn't support", true);
        if (JOptionPane.showConfirmDialog(mFrame, new Object[]{"Convert to:", combo, strip,
            "From: " + source + "\nTo:   " + target}, "Migrate Blueprints", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        int version = versions[combo.getSelectedIndex()];
        String[] report = new String[1];
        RunnableLogic.run(mFrame, "Migrate Blueprints", cb -> {
            try {
                target.mkdirs();
                report[0] = BlueprintMigration.migrate(source, target, version, strip.isSelected(), cb);
            } catch (Exception e) {
                cb.setErrorTitle("Migration failed");
                cb.setError(e);
            }
        });
        if (report[0] != null) {
            JTextArea text = new JTextArea(report[0]);
            text.setEditable(false);
            text.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 12));
            JScrollPane scroll = new JScrollPane(text);
            scroll.setPreferredSize(new Dimension(700, 400));
            JOptionPane.showMessageDialog(mFrame, scroll, "Migration report (also saved as migration-report.txt)",
                    JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private File chooseDir(String title, File start, String approve) {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle(title);
        if (start != null) {
            fc.setSelectedFile(start);
        }
        return fc.showDialog(mFrame, approve) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile() : null;
    }
}
