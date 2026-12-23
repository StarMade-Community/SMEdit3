package smc.smedit.ui;

import static smc.smedit.ui.MenuSupport.menuCommand;
import static smc.smedit.ui.MenuSupport.simpleAction;

import java.awt.Desktop;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JOptionPane;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;

import smc.smedit.ui.act.edit.RedoAction;
import smc.smedit.ui.act.edit.UndoAction;
import smc.smedit.ui.act.file.MigrateBlueprintsAction;
import smc.smedit.ui.act.file.OpenExistingAction;
import smc.smedit.ui.act.file.OpenFileAction;
import smc.smedit.ui.act.file.OpenSceneAction;
import smc.smedit.ui.act.file.QuitAction;
import smc.smedit.ui.act.file.RenderImageAction;
import smc.smedit.ui.act.file.SaveAsBlueprintAction;
import smc.smedit.ui.act.file.SaveAsFileAction;
import smc.smedit.ui.act.file.SaveAsSceneAction;
import smc.smedit.ui.act.file.SaveSceneAction;
import smc.smedit.ui.act.view.AxisAction;
import smc.smedit.ui.act.view.CameraModeAction;
import smc.smedit.ui.act.view.DraftsAction;
import smc.smedit.ui.act.view.GridAction;
import smc.smedit.ui.keymap.CommandIds;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.util.GlobalConfiguration;
import smc.smedit.util.Updater;

/**
 * The main window's menu bar: File, Edit, View, Operations, Window and Help.
 * Every menu action is registered as a keymap command. The Window menu is
 * created empty here and filled by {@link DockWorkspace#populateWindowMenu}
 * once the dockable panels exist.
 */
final class MainMenuBar {

    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().contains("mac");

    private final RenderFrame mFrame;
    private final ViewportMenus mViewportMenus;
    private JMenu mWindowMenu;
    /** Menu bar home for one-shot operations (plugins) with no left-rail tool. */
    private OperationsMenu mOperations;

    MainMenuBar(RenderFrame frame, ViewportMenus viewportMenus) {
        mFrame = frame;
        mViewportMenus = viewportMenus;
    }

    JMenu getWindowMenu() {
        return mWindowMenu;
    }

    OperationsMenu getOperations() {
        return mOperations;
    }

    private RenderPanel getClient() {
        return mFrame.getClient();
    }

    /** Builds the menus and sets them as the frame's menu bar. */
    void install() {
        final boolean macAppMenu = installMacAppMenu();
        JMenuBar menuBar = new JMenuBar();
        JMenu menuFile = new JMenu("File");
        menuFile.setMnemonic(KeyEvent.VK_F);
        JMenu menuEdit = new JMenu("Edit");
        menuEdit.setMnemonic(KeyEvent.VK_E);
        JMenu menuView = new JMenu("View");
        menuView.setMnemonic(KeyEvent.VK_V);
        JMenu menuHelp = new JMenu("Help");
        menuHelp.setMnemonic(KeyEvent.VK_H);
        /*layout*/
        mFrame.setJMenuBar(menuBar);
        menuBar.add(menuFile);
        // Every menu action is a keymap command (stable id → current binding).
        menuFile.add(menuCommand(CommandIds.FILE_OPEN_BLUEPRINT, "Open Blueprint", "File", new OpenExistingAction(mFrame)));
        menuFile.add(menuCommand(CommandIds.FILE_OPEN_FILE, "Open File", "File", new OpenFileAction(mFrame)));
        menuFile.add(menuCommand(CommandIds.FILE_OPEN_SCENE, "Open Scene", "File", new OpenSceneAction(mFrame)));
        menuFile.add(new JSeparator());
        // Save writes the whole scene (SMEdit's native document) as a .smedit file.
        menuFile.add(menuCommand(CommandIds.FILE_SAVE, "Save", "File", new SaveSceneAction(mFrame)));
        JMenu saveAs = new JMenu("Save As");
        menuFile.add(saveAs);
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_SCENE, "Save As Scene", "File", new SaveAsSceneAction(mFrame)));
        saveAs.addSeparator();
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_BLUEPRINT, "Save As Blueprint", "File",
                new SaveAsBlueprintAction(mFrame, false)));
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_DEFAULT_BLUEPRINT, "Save As Default Blueprint", "File",
                new SaveAsBlueprintAction(mFrame, true)));
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_SHIP_FILE, "Save As Ship File", "File", new SaveAsFileAction(mFrame)));
        menuFile.add(menuCommand(CommandIds.FILE_MIGRATE, "Migrate Blueprints", "File", new MigrateBlueprintsAction(mFrame)));
        menuFile.add(new JSeparator());
        menuFile.add(menuCommand(CommandIds.FILE_RENDER_IMAGE, "Render Image", "File", new RenderImageAction(mFrame)));
        if (!macAppMenu) {
            // On macOS the app menu owns Quit / Preferences (and their Cmd+Q / Cmd+,).
            menuFile.add(new JSeparator());
            menuFile.add(menuCommand(CommandIds.FILE_QUIT, "Exit", "File", new QuitAction(mFrame)));
        }
        menuBar.add(menuEdit);
        menuEdit.add(menuCommand(CommandIds.EDIT_UNDO, "Undo", "Edit", new UndoAction(mFrame)));
        menuEdit.add(menuCommand(CommandIds.EDIT_REDO, "Redo", "Edit", new RedoAction(mFrame)));
        menuEdit.add(new JSeparator());
        menuEdit.add(rotateEntityMenu());
        menuEdit.add(nudgeMenu());
        if (!macAppMenu) {
            menuEdit.add(new JSeparator());
            menuEdit.add(menuCommand(CommandIds.EDIT_PREFERENCES, "Preferences", "Edit",
                    simpleAction("Preferences…", mFrame::openSettings)));
            menuEdit.add(new JSeparator());
        }
        menuBar.add(menuView);
        JCheckBoxMenuItem axisItem = new JCheckBoxMenuItem(
                menuCommand(CommandIds.VIEW_AXIS, "Toggle Axis", "View", new AxisAction(mFrame)));
        JCheckBoxMenuItem gridItem = new JCheckBoxMenuItem(
                menuCommand(CommandIds.VIEW_GRID, "Toggle Grid", "View", new GridAction(mFrame)));
        menuView.add(axisItem);
        menuView.add(gridItem);
        JCheckBoxMenuItem draftsItem = new JCheckBoxMenuItem(
                menuCommand(CommandIds.VIEW_DRAFTS, "Toggle Drafts", "View", new DraftsAction(mFrame)));
        menuView.add(draftsItem);
        // Where the axis/grid guide is centred.
        JMenu axisOrigin = new JMenu("Axis Origin");
        ButtonGroup anchorGroup = new ButtonGroup();
        JRadioButtonMenuItem sceneCenter = new JRadioButtonMenuItem("Scene Center",
                getClient().getAxisAnchor() == RenderPanel.AxisAnchor.SCENE);
        sceneCenter.addActionListener(e -> getClient().setAxisAnchor(RenderPanel.AxisAnchor.SCENE));
        JRadioButtonMenuItem selectionCenter = new JRadioButtonMenuItem("Selection Center",
                getClient().getAxisAnchor() == RenderPanel.AxisAnchor.SELECTION);
        selectionCenter.addActionListener(e -> getClient().setAxisAnchor(RenderPanel.AxisAnchor.SELECTION));
        anchorGroup.add(sceneCenter);
        anchorGroup.add(selectionCenter);
        axisOrigin.add(sceneCenter);
        axisOrigin.add(selectionCenter);
        menuView.add(axisOrigin);
        List<Runnable> viewSyncs = new ArrayList<>();
        menuView.add(mViewportMenus.shadingMenu(true, viewSyncs));
        menuView.add(menuCommand(CommandIds.VIEW_RESET_CAMERA, "Reset Camera", "View",
                simpleAction("Reset Camera", () -> getClient().resetCamera())));
        // Axis-aligned 2D views (orthographic). StarMade: +Z forward, +Y up.
        JMenu views = new JMenu("2D View");
        Object[][] presets = {
            {CommandIds.VIEW_FRONT, "Front (+Z)", 0f, 0f, 1f}, {CommandIds.VIEW_BACK, "Back (−Z)", 0f, 0f, -1f},
            {CommandIds.VIEW_TOP, "Top (+Y)", 0f, 1f, 0f}, {CommandIds.VIEW_BOTTOM, "Bottom (−Y)", 0f, -1f, 0f},
            {CommandIds.VIEW_SIDE_POS_X, "Side (+X)", 1f, 0f, 0f}, {CommandIds.VIEW_SIDE_NEG_X, "Side (−X)", -1f, 0f, 0f},
        };
        for (Object[] p : presets) {
            String label = (String) p[1];
            views.add(menuCommand((String) p[0], "View " + label, "View", simpleAction(label,
                    () -> getClient().viewAlong((float) p[2], (float) p[3], (float) p[4]))));
        }
        menuView.add(views);
        JCheckBoxMenuItem fpItem = new JCheckBoxMenuItem(
                menuCommand(CommandIds.VIEW_FIRST_PERSON, "Toggle First-Person Camera", "View", new CameraModeAction(mFrame)));
        menuView.add(fpItem);
        JCheckBoxMenuItem quadItem = new JCheckBoxMenuItem(menuCommand(CommandIds.VIEW_QUAD,
                "Toggle Quad View", "View", simpleAction("Quad View", () -> getClient().toggleQuadView())));
        menuView.add(quadItem);
        JCheckBoxMenuItem orthoItem = new JCheckBoxMenuItem(menuCommand(CommandIds.VIEW_ORTHOGRAPHIC,
                "Toggle Orthographic", "View", simpleAction("Orthographic",
                        () -> getClient().setOrthographic(!getClient().isOrthographic()))));
        // These also toggle from key bindings, so re-sync the ticks each time the
        // menu opens rather than leaving them stale.
        menuView.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                axisItem.setSelected(getClient().isAxis());
                gridItem.setSelected(getClient().isGrid());
                draftsItem.setSelected(getClient().isDrafts());
                draftsItem.setEnabled(getClient() instanceof LWJGLRenderPanel);
                fpItem.setSelected(getClient().getCameraMode() == RenderPanel.CameraMode.FIRST_PERSON);
                orthoItem.setSelected(getClient().isOrthographic());
                quadItem.setSelected(getClient().isQuadView());
                quadItem.setEnabled(getClient() instanceof LWJGLRenderPanel);
                viewSyncs.forEach(Runnable::run);
            }

            @Override
            public void menuDeselected(MenuEvent e) {
            }

            @Override
            public void menuCanceled(MenuEvent e) {
            }
        });
        menuView.add(orthoItem);
        menuView.add(mViewportMenus.backgroundMenu());
        // Operations menu — see OperationsMenu. Rebuilt when the model changes.
        mOperations = new OperationsMenu(mFrame);
        menuBar.add(mOperations.getMenu());
        // Window menu — items are added by DockWorkspace.populateWindowMenu() after
        // the docking layout is built (the panel toggles need the dockable instances).
        mWindowMenu = new JMenu("Window");
        mWindowMenu.setMnemonic(KeyEvent.VK_W);
        menuBar.add(mWindowMenu);
        menuHelp.add(new AbstractAction("Report a Bug…") {
            @Override
            public void actionPerformed(ActionEvent e) {
                BugReport.show(mFrame, null);
            }
        });
        menuHelp.add(new AbstractAction("Documentation") {
            @Override
            public void actionPerformed(ActionEvent e) {
                BugReport.browse(mFrame, "https://starmade-community.github.io/SMEdit3/");
            }
        });
        menuHelp.add(new AbstractAction("Check for Updates…") {
            @Override
            public void actionPerformed(ActionEvent e) {
                Updater.checkNow(mFrame);
            }
        });
        if (!macAppMenu) {
            menuHelp.addSeparator();
            menuHelp.add(new AbstractAction("About SMEdit") {
                @Override
                public void actionPerformed(ActionEvent e) {
                    showAbout();
                }
            });
        }
        menuBar.add(menuHelp);
    }

    /**
     * On macOS the menu bar lives in the system menu bar, whose application menu
     * already has About, Settings… and Quit: route those to SMEdit, and leave the
     * duplicates out of File / Edit / Help.
     */
    private boolean installMacAppMenu() {
        if (!MAC || !Desktop.isDesktopSupported()) {
            return false;
        }
        try {
            Desktop d = Desktop.getDesktop();
            d.setAboutHandler(e -> showAbout());
            d.setPreferencesHandler(e -> mFrame.openSettings());
            d.setQuitHandler((e, response) -> {
                if (mFrame.safeClose()) {
                    mFrame.dispose();
                    response.performQuit();
                } else {
                    response.cancelQuit();
                }
            });
            return true;
        } catch (UnsupportedOperationException | SecurityException ex) {
            return false;
        }
    }

    /** Edit › Rotate Entity: turn the active entity 90° about a world axis (one undo step each). */
    private JMenu rotateEntityMenu() {
        JMenu m = new JMenu("Rotate Entity");
        String[][] items = {
            {CommandIds.ENTITY_ROTATE_X_POS, "Rotate +90° about X", "0", "1"},
            {CommandIds.ENTITY_ROTATE_X_NEG, "Rotate −90° about X", "0", "-1"},
            {CommandIds.ENTITY_ROTATE_Y_POS, "Rotate +90° about Y", "1", "1"},
            {CommandIds.ENTITY_ROTATE_Y_NEG, "Rotate −90° about Y", "1", "-1"},
            {CommandIds.ENTITY_ROTATE_Z_POS, "Rotate +90° about Z", "2", "1"},
            {CommandIds.ENTITY_ROTATE_Z_NEG, "Rotate −90° about Z", "2", "-1"},
        };
        for (String[] it : items) {
            int axis = Integer.parseInt(it[2]);
            int turns = Integer.parseInt(it[3]);
            m.add(menuCommand(it[0], it[1], "Entity", simpleAction(it[1], () -> {
                if (getClient() instanceof LWJGLRenderPanel panel) {
                    ToolController.get().rotateActiveEntity(panel, axis, turns);
                }
            })));
        }
        return m;
    }

    /** Edit › Nudge: move the block selection, or the active entity, one block along an axis. */
    private JMenu nudgeMenu() {
        JMenu m = new JMenu("Nudge");
        m.setToolTipText("Moves the block selection (Blocks mode) or the whole entity one block");
        Object[][] items = {
            {CommandIds.NUDGE_X_POS, "Nudge +X", 0, 1}, {CommandIds.NUDGE_X_NEG, "Nudge −X", 0, -1},
            {CommandIds.NUDGE_Y_POS, "Nudge +Y", 1, 1}, {CommandIds.NUDGE_Y_NEG, "Nudge −Y", 1, -1},
            {CommandIds.NUDGE_Z_POS, "Nudge +Z", 2, 1}, {CommandIds.NUDGE_Z_NEG, "Nudge −Z", 2, -1},
        };
        for (Object[] it : items) {
            String label = (String) it[1];
            int axis = (Integer) it[2];
            int dir = (Integer) it[3];
            m.add(menuCommand((String) it[0], label, "Edit", simpleAction(label, () -> {
                if (getClient() instanceof LWJGLRenderPanel panel) {
                    ToolController.get().nudge(panel, axis, dir);
                }
            })));
        }
        return m;
    }

    private void showAbout() {
        final Object[] options = {"GitHub", "Close"};
        final int choice = JOptionPane.showOptionDialog(mFrame,
                GlobalConfiguration.NAME + " " + GlobalConfiguration.VERSION + "\n"
                        + "A blueprint editor for StarMade.\n\n"
                        + BugReport.environment() + "\n\n"
                        + "Original SMEdit by bobbybighoof, tambry, and csnewman.\n"
                        + "Licensed under the Apache License 2.0.",
                "About SMEdit", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                null, options, options[1]);
        if (choice == 0) {
            BugReport.browse(mFrame, BugReport.REPO);
        }
    }
}
