package smc.smedit.ui;

import static smc.smedit.ui.MenuSupport.icon;

import java.awt.Dimension;
import java.awt.Insets;

import javax.swing.Action;
import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JToolBar;
import javax.swing.border.EmptyBorder;

import org.kordamp.ikonli.feather.Feather;

import smc.smedit.ui.act.Shot;
import smc.smedit.ui.act.edit.RedoActionButton;
import smc.smedit.ui.act.edit.UndoActionButton;
import smc.smedit.ui.act.file.OpenExistingAction;
import smc.smedit.ui.act.file.OpenFileAction;
import smc.smedit.ui.act.file.SaveAsBlueprintAction;
import smc.smedit.ui.act.file.SaveSceneAction;

/** Builds the main (top) toolbar: open / save / screenshot, undo / redo, reset view, preferences. */
final class MainToolBar {

    private MainToolBar() {
    }

    static JToolBar build(RenderFrame frame) {
        JToolBar outerToolBar = new JToolBar();

        outerToolBar.add(getDefaultButton(new OpenExistingAction(frame), "Open BP", "open a blueprint", icon(Feather.FOLDER)));
        outerToolBar.add(getDefaultButton(new OpenFileAction(frame), "Open", "open a file", icon(Feather.FILE)));
        outerToolBar.add(getDefaultButton(new SaveAsBlueprintAction(frame, false), "Save BP", "Save blueprint", icon(Feather.SAVE)));
        outerToolBar.add(getDefaultButton(new SaveSceneAction(frame), "Save", "Save the scene", icon(Feather.DOWNLOAD)));
        outerToolBar.add(getDefaultButton(new Shot(frame), "Screenshot", "Screenshots of work", icon(Feather.CAMERA)));

        outerToolBar.addSeparator();
        outerToolBar.addSeparator();

        outerToolBar.add(getDefaultButton(new UndoActionButton(frame), "Undo", "Undo last action", icon(Feather.ROTATE_CCW)));
        outerToolBar.add(getDefaultButton(new RedoActionButton(frame), "Redo", "Redo last action", icon(Feather.ROTATE_CW)));

        outerToolBar.addSeparator();
        JButton resetCamButton = new JButton("Reset View");
        resetCamButton.setToolTipText("Reset the camera to look down at the ship from the top-left");
        resetCamButton.addActionListener(e -> frame.getClient().resetCamera());
        outerToolBar.add(resetCamButton);

        outerToolBar.add(Box.createHorizontalGlue());

        JButton settingsButton = new JButton(icon(Feather.SETTINGS));
        settingsButton.setToolTipText("Preferences");
        settingsButton.setFocusable(false);
        settingsButton.setMargin(new Insets(6, 3, 6, 3));
        settingsButton.setBorder(new EmptyBorder(3, 3, 3, 3));
        settingsButton.setPreferredSize(new Dimension(32, 32));
        settingsButton.setMaximumSize(new Dimension(32, 32));
        settingsButton.addActionListener(e -> frame.openSettings());
        outerToolBar.add(settingsButton);
        // The memory-usage bar lives at the bottom-right of the status bar.
        return outerToolBar;
    }

    /**
     * Makes a JButton with the given icon and tooltip. If there is no icon, the
     * text label is used instead.
     */
    private static JButton getDefaultButton(final Action a, final String label, final String tip, final Icon i) {
        final JButton button = new JButton(a);
        button.setToolTipText(tip);
        button.setFocusable(false);
        button.setMargin(new Insets(6, 3, 6, 3));
        button.setBorder(new EmptyBorder(3, 3, 3, 3));
        if (i != null) {
            button.setIcon(i);
            button.setText(null);
            button.setPreferredSize(new Dimension(32, 32));
            button.setMaximumSize(new Dimension(32, 32));
        } else {
            // No icon available — show the text label so the button is still usable.
            button.setText(label);
        }
        return button;
    }
}
