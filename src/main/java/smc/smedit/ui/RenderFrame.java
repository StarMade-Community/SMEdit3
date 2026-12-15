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
 *
 */
package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Taskbar;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.ButtonGroup;
import javax.swing.JMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JSplitPane;
import javax.swing.SwingConstants;
import javax.swing.JTabbedPane;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import smc.smedit.log.TextAreaLogHandler;
import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.util.lwjgl.win.GraphicsSettings;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.ui.act.Shot;
import smc.smedit.ui.act.file.RenderImageAction;
import smc.smedit.ui.lwjgl.sky.SkyPreset;
import smc.smedit.ui.act.plugin.BlocksPluginAction;
import smc.smedit.ui.act.edit.RedoAction;
import smc.smedit.ui.act.edit.RedoActionButton;
import smc.smedit.ui.act.edit.UndoAction;
import smc.smedit.ui.act.edit.UndoActionButton;
import smc.smedit.ui.act.file.OpenExistingAction;
import smc.smedit.ui.act.file.OpenFileAction;
import smc.smedit.ui.act.file.OpenSceneAction;
import smc.smedit.ui.act.file.QuitAction;
import smc.smedit.ui.act.file.SaveSceneAction;
import smc.smedit.ui.act.file.SaveAsSceneAction;
import smc.smedit.ui.act.file.MigrateBlueprintsAction;
import smc.smedit.ui.act.file.SaveAsBlueprintAction;
import smc.smedit.ui.act.file.SaveAsFileAction;
import smc.smedit.ui.act.view.AxisAction;
import smc.smedit.ui.act.view.CameraModeAction;
import smc.smedit.ui.act.view.GridAction;
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.ui.logic.ShipTreeLogic;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.lwjgl.ViewportOverlay;
import smc.smedit.ui.dock.DockPanel;
import smc.smedit.ui.dock.LayoutPresets;
import smc.smedit.ui.shelf.PluginCategories;
import smc.smedit.ui.shelf.ShelfIcons;
import smc.smedit.ui.tool.EditorTool;
import smc.smedit.ui.tool.Snapping;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.ui.tool.ToolRail;
import smc.smedit.ui.keymap.BuiltinCommands;
import smc.smedit.ui.keymap.Command;
import smc.smedit.ui.keymap.CommandIds;
import smc.smedit.ui.keymap.Keymap;
import smc.smedit.util.GlobalConfiguration;
import smc.smedit.util.Paths;

import java.io.File;
import java.util.EnumSet;

import io.github.andrewauclair.moderndocking.DockingRegion;
import io.github.andrewauclair.moderndocking.DockableTabPreference;
import io.github.andrewauclair.moderndocking.settings.Settings;
import io.github.andrewauclair.moderndocking.ui.ToolbarLocation;
import io.github.andrewauclair.moderndocking.app.AppState;
import io.github.andrewauclair.moderndocking.app.Docking;
import io.github.andrewauclair.moderndocking.app.DockingState;
import io.github.andrewauclair.moderndocking.app.RootDockingPanel;
import io.github.andrewauclair.moderndocking.ext.ui.DockingUI;
import io.github.andrewauclair.moderndocking.app.LayoutPersistence;
import io.github.andrewauclair.moderndocking.internal.DockedSplitPanel;
import io.github.andrewauclair.moderndocking.internal.DockingPanel;
import io.github.andrewauclair.moderndocking.layouts.ApplicationLayout;
import io.github.andrewauclair.moderndocking.layouts.DockingLayoutNode;
import io.github.andrewauclair.moderndocking.layouts.DockingSplitPanelNode;

import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.feather.Feather;

import smc.smedit.util.Updater;

@SuppressWarnings("serial")
public class RenderFrame extends JFrame {

    private static final Logger log = Logger.getLogger(RenderFrame.class.getName());
    private static String[] mArgs;
    private static boolean debugLogging = true;

    /**
     * Resolves the StarMade install folder (may prompt, so call on the EDT) and
     * returns it. Loading it is {@link StarMadeLogic#setBaseDir}'s job.
     */
    private static String resolveHome() {
        Properties props = StarMadeLogic.getProps();
        String home = props.getProperty("starmade.home", "");
        if (!StarMadeLogic.isStarMadeDirectory(home)) {
            if (StarMadeLogic.isStarMadeDirectory(System.getProperty("user.dir"))) {
                home = System.getProperty("user.dir");
            } else {
                File chosen = StarMadeDirChooser.choose(null,
                        home.isEmpty() ? null : new File(home));
                if (chosen == null) {
                    System.exit(0);
                }
                home = chosen.getAbsolutePath();
            }
            props.put("starmade.home", home);
            StarMadeLogic.saveProps();
        }
        return home;
    }

    /**
     * Call on the EDT. Resolves the install folder here (it may show a chooser), then
     * registers plugins and loads the block config (~1s, see setBaseDir) on a worker
     * thread so the EDT stays responsive, and builds the editor back on the EDT.
     */
    public static void main(String[] args) {
        String home = resolveHome();
        Thread loader = new Thread(() -> {
            try {
                StarMadeLogic.setBaseDir(home);
            } catch (Throwable t) {
                // Open the editor anyway (with whatever loaded) rather than leave no window.
                log.log(Level.SEVERE, "Loading the StarMade install failed: " + home, t);
            }
            SwingUtilities.invokeLater(() -> startup(args));
        }, "SMEdit preload");
        loader.start();
    }

    /**
     * Returns the startup run objects for app startup
     * only (not useful for script writers).
     *
     * @param args
     * the first loaded ship for the client
     */
    public static void startup(String[] args) {
        final RenderFrame f = new RenderFrame(args);
        f.setVisible(true);
        Updater.checkAsync(f);
        try {
            // Load the first available default blueprint (e.g. an Isanth from the
            // install's blueprints-default) rather than a hardcoded name — the old
            // "Omen-Navy-Class" was an empty auto-created folder that crashed the
            // renderer. Start with an empty editor if none are present.
            final String defaultName = firstDefaultBlueprint();
            if (defaultName != null) {
                final ShipSpec spec = ShipTreeLogic.getBlueprintSpec(defaultName, true);
                IRunnableWithProgress t = cb -> {
                    StarMadeLogic.getInstance().setCurrentModel(spec);
                    StarMadeLogic.setModel(ShipTreeLogic.loadShip(spec, cb));
                };
                log.log(Level.INFO, "Loading default blueprint: {0}", defaultName);
                f.loadInBackground("Loading " + defaultName + "…", t);
            } else {
                log.log(Level.INFO, "No default blueprint found; starting with an empty editor.");
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Ship load failed!", e);
        }
        log.config("Main application started: " + GlobalConfiguration.NAME);
    }

    /**
     * Picks a default blueprint to open on startup: the first valid blueprint in
     * the install's {@code blueprints-default} (one with a {@code header.smbph}),
     * preferring an "Isanth". Returns {@code null} if none are available.
     */
    private static String firstDefaultBlueprint() {
        try {
            List<String> names = BlueprintLogic.getDefaultBlueprintNames();
            if (names != null && !names.isEmpty()) {
                for (String n : names) {
                    if (n.toLowerCase().contains("isanth")) {
                        return n;
                    }
                }
                return names.get(0);
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not list default blueprints.", e);
        }
        return null;
    }

    /**
     * @return the debugLogging
     */
    public static boolean isDebugLogging() {
        return debugLogging;
    }

    /**
     * @param aDebugLogging the debugLogging to set
     */
    public static void setDebugLogging(boolean aDebugLogging) {
        debugLogging = aDebugLogging;
    }

    public static void debug(String s) {
        if (isDebugLogging()) {
            log.info(s);
        }
    }

    private boolean compactToolbars = true;
    private boolean borderedButtons = true;
    private RenderPanel mClient;
    private JToolBar outerToolBar;
    private JToolBar innerToolBar;
    /** The context bar's selection-mode picker, if the active tool shows one. */
    private JComboBox<SelectionModel.Mode> contextModeBox;
    private boolean syncingContextMode;
    public final JScrollPane textScroll;

    // Dockable (Modern Docking) panels + the default layout, kept for Reset Layout.
    private ApplicationLayout mDefaultLayout;
    private RootDockingPanel mDockRoot;
    private DockPanel mViewportDock;
    private DockPanel mBrushDock;
    private DockPanel mConsoleDock;
    private DockPanel mBlockInfoDock;
    private DockPanel mLayersDock;
    private DockPanel mSceneDock;
    private DockPanel mPythonDock;
    private PythonConsolePanel mPythonPanel;
    private JMenu mWindowMenu;
    /** Menu bar home for one-shot operations (plugins) with no left-rail tool. */
    private JMenu mOperationsMenu;
    private StatusPanel mStatusPanel;

    /** Window/taskbar icon, plus the macOS Dock icon when running from the jar. */
    private void setAppIcon() {
        URL url = RenderFrame.class.getResource("/smc/smedit/icon.png");
        if (url == null) {
            return;
        }
        Image img = Toolkit.getDefaultToolkit().getImage(url);
        setIconImage(img);
        if (Taskbar.isTaskbarSupported()
                && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
            Taskbar.getTaskbar().setIconImage(img);
        }
    }

    public RenderFrame(String[] args) {
        setTitle(GlobalConfiguration.NAME + " v" + GlobalConfiguration.VERSION);
        setAppIcon();
        mArgs = args;
        setSize(1024, 768);
        setLocationRelativeTo(getOwner());

        /* outer-most containers actually reserved for docking the toolbars.
         * so "cp" is actually not the contentpane of the JPanel, but let's
         * ignore that. */
        JPanel outerToolPane = (JPanel) super.getContentPane();
        JPanel innerToolPane = new JPanel(new BorderLayout());
        JPanel cp = new JPanel(new BorderLayout());
        outerToolPane.setLayout(new BorderLayout());
        outerToolPane.add(innerToolPane, BorderLayout.CENTER);
        innerToolPane.add(cp, BorderLayout.CENTER);

        // Hardware viewport: Vulkan first, OpenGL as the fallback (see JGLCanvas
        // and docs/ARCHITECTURE.md), the Java2D software renderer as the last
        // resort. -software / -noopengl force software; -vulkan / -opengl pick the
        // backend for this run (same as -Dsmedit.renderer=...).
        boolean forceSoftware = false;
        for (final String a : mArgs) {
            if ("-software".equals(a) || "-noopengl".equals(a)) {
                forceSoftware = true;
            } else if ("-opengl".equals(a) || "-vulkan".equals(a)) {
                System.setProperty("smedit.renderer", a.substring(1));
            }
        }
        if (forceSoftware) {
            mClient = new AWTRenderPanel();
        } else {
            LWJGLRenderPanel hw = new LWJGLRenderPanel();
            hw.getCanvas().setFallbackListener((backend, reason) -> JOptionPane.showMessageDialog(this,
                    "Vulkan could not start, so the viewport is using " + backend + ".\n\n" + reason,
                    "Renderer fallback", JOptionPane.WARNING_MESSAGE));
            hw.getCanvas().setFatalHandler(this::switchToSoftwareRenderer);
            hw.setStatsVisible(!"false".equalsIgnoreCase(
                    StarMadeLogic.getProps().getProperty(PROP_VIEWPORT_STATS, "true")));
            hw.setShading(savedShading());
            mClient = hw;
            // After mClient: the buttons read their state through getClient().
            hw.setQuickActions(quickActions());
        }

        // Key bindings: load the chosen preset + overrides before menus register
        // their commands, then route key presses in this window to them.
        Keymap.get().loadFromPrefs();
        Snapping.loadFromPrefs();
        BuiltinCommands.registerToolsAndCamera();
        setupMenus();
        setupToolbars();
        Keymap.get().install(this);

        textScroll = new JScrollPane(TextAreaLogHandler.TEXT_AREA,
                JScrollPane.VERTICAL_SCROLLBAR_ALWAYS,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        textScroll.setBorder(null);
        textScroll.setVisible(true);
        // Route application logging into the Console panel (the status bar no longer
        // shows an "App Events" label).
        Logger.getLogger("").addHandler(new TextAreaLogHandler());

        // Paint-program-style dockable layout (Modern Docking): the viewport,
        // brush palette and console are dockable / floating / collapsible panels,
        // and the arrangement is remembered between runs.
        BrushPanel brushPanel = new BrushPanel();
        RootDockingPanel dockRoot = setupDocking(brushPanel);
        populateWindowMenu();
        // The Scripts menu lives on the Python panel (scripts add items to it); it
        // goes just before Window, now that the panel exists.
        JMenuBar bar = getJMenuBar();
        bar.add(mPythonPanel.getScriptsMenu(), Arrays.asList(bar.getComponents()).indexOf(mWindowMenu));

        /* Toolbar placement: the main toolbar on top, and the per-tool options
         * (context) bar directly beneath it — it changes with the active tool. */
        JPanel northBar = new JPanel(new BorderLayout());
        northBar.add(outerToolBar, BorderLayout.NORTH);
        innerToolBar.setFloatable(false);
        northBar.add(innerToolBar, BorderLayout.SOUTH);
        getContentPane().add(northBar, BorderLayout.NORTH);
        getContentPane().add(dockRoot, BorderLayout.CENTER);
        // Fixed left tool rail (paint/modelling-tool "active tool" column). It is
        // deliberately chrome, not a dockable, so it can't be torn off or hidden.
        getContentPane().add(new ToolRail(), BorderLayout.WEST);
        // Keep the context bar in sync with the active tool.
        ToolController.get().addListener(this::updateContextBar);
        updateContextBar(ToolController.get().getActive());
        // The mode can change from the viewport (double-click drills into Blocks) or
        // the inspector, so keep the context bar's picker showing the live mode.
        StarMadeLogic.getInstance().getSelection().addListener(() -> SwingUtilities.invokeLater(() -> {
            JComboBox<SelectionModel.Mode> box = contextModeBox;
            SelectionModel.Mode mode = StarMadeLogic.getInstance().getSelection().getMode();
            if (box != null && box.getSelectedItem() != mode) {
                syncingContextMode = true;
                box.setSelectedItem(mode);
                syncingContextMode = false;
            }
        }));
        // A different model may expose a different operation set; rebuild the
        // Operations menu and the active tool's context-bar operations when it changes.
        StarMadeLogic.getInstance().addPropertyChangeListener("currentModel",
                e -> SwingUtilities.invokeLater(() -> {
                    rebuildOperationsMenu();
                    updateContextBar(ToolController.get().getActive());
                }));
        mStatusPanel = new StatusPanel();
        // Typing a coordinate in the status bar moves the selection through the viewport.
        mStatusPanel.setRenderPanelSource(() -> mClient);
        // Blueprint format of the open entity, next to the one the installed game writes.
        JLabel formatLabel = new JLabel();
        Runnable updateFormat = () -> {
            ShipSpec spec = StarMadeLogic.getInstance().getCurrentModel();
            int installed = SaveFormat.installedVersion(StarMadeLogic.getInstance().getBaseDir());
            int loaded = spec == null ? -1 : spec.getFormatVersion();
            formatLabel.setText(loaded < 0 ? "" : "Format " + SaveFormat.label(loaded)
                    + (loaded == installed ? "" : " \u2260 install v" + installed));
            formatLabel.setToolTipText("Blueprint data format of the open entity, and the one your StarMade install"
                    + " writes. Save As \u2192 Blueprint can convert between them.");
        };
        StarMadeLogic.getInstance().addPropertyChangeListener("currentModel",
                e -> SwingUtilities.invokeLater(updateFormat));
        StarMadeLogic.getInstance().addPropertyChangeListener("model",
                e -> SwingUtilities.invokeLater(updateFormat));
        mStatusPanel.addRightComponent(formatLabel);
        MemProgressBar memBar = new MemProgressBar();
        memBar.setPreferredSize(new Dimension(200, 20));
        mStatusPanel.addRightComponent(memBar);
        getContentPane().add(mStatusPanel, BorderLayout.SOUTH);

        // The GL viewport is a heavyweight canvas; Modern Docking's split dividers
        // default to a thin strip that's hard to grab next to it. Fatten them (and
        // keep continuous layout) so panels like the Brush palette can be resized.
        SwingUtilities.invokeLater(() -> tuneSplitPanes(getContentPane()));

        addWindowListener(new WindowAdapter() {

            @Override
            public void windowClosing(WindowEvent evt) {
                if (safeClose()) {
                    dispose();
                    System.exit(0);
                }
            }
        });
        addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowGainedFocus(WindowEvent e) {
                getClient().requestFocusInWindow();
            }
        });
    }

    /**
     * Builds the dockable layout: registers the viewport, brush and console as
     * dockables, arranges a sensible default (viewport centre, brush left,
     * console bottom), then restores any previously-saved layout and enables
     * auto-persistence. The default is remembered for {@code Window > Reset
     * Layout}. The viewport is neither closable nor floatable — tearing the
     * heavyweight OpenGL canvas into a separate window would break its context.
     */
    private RootDockingPanel setupDocking(BrushPanel brushPanel) {
        Docking.initialize(this);
        DockingUI.initialize(); // FlatLaf-styled dock headers

        // Group panels into tabs by default (Krita / web-browser style). TOP_ALWAYS
        // gives every docked panel a persistent tab strip along its top edge, so the
        // common way to combine two panels is to drop one onto the other's tab strip
        // (or its centre): they merge into a single tabbed group where only one panel
        // is visible at a time. Dropping on a panel *edge* still splits them side by
        // side, so a side-by-side arrangement remains available when it's wanted.
        // SCROLL_TAB_LAYOUT keeps the tab strip usable once several panels are stacked.
        Settings.setDefaultTabPreference(DockableTabPreference.TOP_ALWAYS);
        Settings.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);

        // Enable the pin/collapse toolbars on the left, right and bottom edges so
        // panels can be minimized (auto-hidden) to an edge and re-expanded.
        RootDockingPanel dockRoot = new RootDockingPanel(this,
                EnumSet.of(ToolbarLocation.WEST, ToolbarLocation.EAST, ToolbarLocation.SOUTH));
        mDockRoot = dockRoot;

        // args: closable, floatable, collapsible(auto-hide). The viewport stays
        // put — it's the main editing surface (and a heavyweight GL canvas).
        mViewportDock = new DockPanel("viewport", "Viewport", getClient(), false, false, false);
        mViewportDock.setMoreOptions(this::addViewportOptions);
        mBrushDock = new DockPanel("brush", "Brush", brushPanel, true, true, true);
        mConsoleDock = new DockPanel("console", "Console", textScroll, true, true, true);
        mBlockInfoDock = new DockPanel("blockinfo", "Inspector", new BlockInfoPanel(this::getClient), true, true, true);
        mLayersDock = new DockPanel("layers", "Layers", new LayersPanel(getClient()), true, true, true);
        mSceneDock = new DockPanel("scene", "Scene", new ScenePanel(this), true, true, true);
        mPythonPanel = new PythonConsolePanel(getClient());
        mPythonDock = new DockPanel("python", "Python", mPythonPanel, true, true, true);

        // Default layout: the viewport owns the whole middle band, a full-width
        // console spans the bottom (docked to the window root), the Brush, Inspector
        // and Layers panels share one tabbed group on the left, and the Scene
        // outliner sits alone on the right. The Brush group and the Scene panel are
        // docked RELATIVE TO THE VIEWPORT, not the window, so they only split the
        // middle band and leave the console spanning full width. Inspector and Layers
        // are docked CENTER onto the Brush so the three merge into one tab strip
        // rather than eating three separate slivers of screen. One-shot operations
        // live in the active tool's context bar and the Operations menu, not a shelf.
        Docking.dock(mViewportDock, this);
        Docking.dock(mConsoleDock, this, DockingRegion.SOUTH, 0.22);
        Docking.dock(mPythonDock, mConsoleDock, DockingRegion.CENTER);
        Docking.bringToFront(mConsoleDock);
        Docking.dock(mBrushDock, mViewportDock, DockingRegion.WEST, 0.20);
        Docking.dock(mBlockInfoDock, mBrushDock, DockingRegion.CENTER);
        Docking.dock(mLayersDock, mBrushDock, DockingRegion.CENTER);
        Docking.dock(mSceneDock, mViewportDock, DockingRegion.EAST, 0.20);

        // Remember this arrangement as the default, restore a saved layout if one
        // exists, then keep the layout persisted across runs (workspace memory).
        mDefaultLayout = DockingState.getApplicationLayout();
        try {
            File layoutFile = new File(Paths.getSettingsDirectory(), "layout.xml");
            AppState.setPersistFile(layoutFile);
            AppState.setDefaultApplicationLayout(mDefaultLayout);
            // Reopen the last workspace layout the user left. Auto-persist keeps
            // layout.xml in step with every rearrangement, so restoring it here is
            // what makes the panels come back exactly as they were last time.
            boolean firstRun = !layoutFile.isFile();
            if (!firstRun) {
                try {
                    AppState.restore();
                    keepSplitsUntilSettled(LayoutPersistence.loadApplicationLayoutFromFile(layoutFile));
                } catch (Exception restoreEx) {
                    // A layout saved by an older build can name dockables that no
                    // longer exist (e.g. the removed 'shelf'); restore then throws
                    // part-way through and leaves the window half-built. Discard the
                    // stale file and fall back to the freshly-built default so the app
                    // opens usable instead of broken. Auto-persist rewrites a clean
                    // layout.xml on the next change.
                    log.log(Level.WARNING, "Saved layout is incompatible with this build; "
                            + "resetting to the default layout.", restoreEx);
                    DockingState.restoreApplicationLayout(mDefaultLayout);
                    layoutFile.delete();
                }
            }
            AppState.setAutoPersist(true);
            // First run only (no saved layout yet): seed the workspace from the
            // default layout preset picked in Settings. On later starts the restored
            // last-used layout wins — otherwise a configured default would clobber the
            // arrangement the user left every time they reopened the app.
            if (firstRun) {
                String defaultLayout = StarMadeLogic.getProps().getProperty("layout.default", "");
                if (!defaultLayout.isEmpty() && LayoutPresets.names().contains(defaultLayout)) {
                    keepSplitsUntilSettled(LayoutPresets.load(defaultLayout));
                }
            }
            // One-time migration for the Layers panel: users with a saved layout from
            // before it existed won't have it, so restore() leaves it hidden. Tab it
            // into the Brush group once, then respect the saved state.
            if (!StarMadeLogic.isProperty("layers.introduced")) {
                if (!Docking.isDocked(mLayersDock)) {
                    if (Docking.isDocked(mBrushDock)) {
                        Docking.dock(mLayersDock, mBrushDock, DockingRegion.CENTER);
                    } else if (Docking.isDocked(mBlockInfoDock)) {
                        Docking.dock(mLayersDock, mBlockInfoDock, DockingRegion.CENTER);
                    } else {
                        Docking.dock(mLayersDock, mViewportDock, DockingRegion.WEST, 0.20);
                    }
                }
                StarMadeLogic.setProperty("layers.introduced", true);
            }
            // Same one-time migration for the Scene outliner — it lives on the right.
            if (!StarMadeLogic.isProperty("scene.introduced")) {
                if (!Docking.isDocked(mSceneDock)) {
                    Docking.dock(mSceneDock, mViewportDock, DockingRegion.EAST, 0.20);
                }
                StarMadeLogic.setProperty("scene.introduced", true);
            }
            // Same for the Python console — it tabs in with the log Console.
            if (!StarMadeLogic.isProperty("python.introduced")) {
                if (!Docking.isDocked(mPythonDock)) {
                    if (Docking.isDocked(mConsoleDock)) {
                        Docking.dock(mPythonDock, mConsoleDock, DockingRegion.CENTER);
                        Docking.bringToFront(mConsoleDock);
                    } else {
                        Docking.dock(mPythonDock, this, DockingRegion.SOUTH, 0.25);
                    }
                }
                StarMadeLogic.setProperty("python.introduced", true);
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not restore docking layout; using default.", e);
        }
        return dockRoot;
    }

    /**
     * Recursively fattens every docking split divider and forces continuous
     * layout, so dividers are grabbable and resize live — important next to the
     * heavyweight GL canvas, whose peer otherwise makes a thin lightweight divider
     * awkward to drag. Best-effort: called after the initial layout is built.
     */
    private static void tuneSplitPanes(Container root) {
        for (Component c : root.getComponents()) {
            if (c instanceof JSplitPane) {
                JSplitPane sp = (JSplitPane) c;
                sp.setContinuousLayout(true);
                sp.setDividerSize(9);
            }
            if (c instanceof Container) {
                tuneSplitPanes((Container) c);
            }
        }
    }

    /**
     * Re-applies a restored layout's split proportions once the window stops
     * resizing. Modern Docking applies them as soon as the splits first show —
     * at startup that's the 1024x768 normal size, before the frame maximizes —
     * and JSplitPane then hands the extra space out 50/50, so panel sizes drifted
     * a little more on every launch (and auto-persist saved the drift).
     */
    private void keepSplitsUntilSettled(ApplicationLayout layout) {
        DockingLayoutNode node = layout.getMainFrameLayout().getRootNode();
        Timer settle = new Timer(250, e -> applySplits(outermostSplit(mDockRoot), node));
        settle.setRepeats(false);
        ComponentAdapter onResize = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                settle.restart();
            }
        };
        mDockRoot.addComponentListener(onResize);
        // ponytail: fixed 3s settle window; covers startup maximize/zoom, later resizes behave normally.
        Timer stop = new Timer(3000, e -> mDockRoot.removeComponentListener(onResize));
        stop.setRepeats(false);
        stop.start();
        settle.start();
    }

    /** Sets each split's proportion from the layout tree, outermost first. */
    private static void applySplits(DockingPanel panel, DockingLayoutNode node) {
        if (panel instanceof DockedSplitPanel && node instanceof DockingSplitPanelNode) {
            DockedSplitPanel split = (DockedSplitPanel) panel;
            DockingSplitPanelNode splitNode = (DockingSplitPanelNode) node;
            split.setDividerLocation(splitNode.getDividerProportion());
            split.getSplitPane().validate(); // size the children before setting their splits
            applySplits(split.getLeft(), splitNode.getLeft());
            applySplits(split.getRight(), splitNode.getRight());
        }
    }

    private static DockedSplitPanel outermostSplit(Container root) {
        for (Component c : root.getComponents()) {
            if (c instanceof DockedSplitPanel) {
                return (DockedSplitPanel) c;
            }
            if (c instanceof Container) {
                DockedSplitPanel found = outermostSplit((Container) c);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Restores the default panel arrangement (Window &gt; Reset Layout, Settings &gt; Layout). */
    public void resetLayout() {
        if (mDefaultLayout != null) {
            DockingState.restoreApplicationLayout(mDefaultLayout);
        }
    }

    /**
     * Fills the Window menu: a show/hide toggle per collapsible panel, Reset
     * Layout, and the named-preset submenu. Called after {@link #setupDocking}.
     */
    private void populateWindowMenu() {
        mWindowMenu.removeAll();
        JCheckBoxMenuItem brushToggle = panelToggle(mBrushDock, DockingRegion.WEST, 0.20);
        JCheckBoxMenuItem consoleToggle = panelToggle(mConsoleDock, DockingRegion.SOUTH, 0.25);
        JCheckBoxMenuItem blockInfoToggle = panelToggle(mBlockInfoDock, DockingRegion.WEST, 0.20);
        JCheckBoxMenuItem layersToggle = panelToggle(mLayersDock, DockingRegion.WEST, 0.20);
        JCheckBoxMenuItem sceneToggle = panelToggle(mSceneDock, DockingRegion.EAST, 0.20);
        JCheckBoxMenuItem pythonToggle = panelToggle(mPythonDock, DockingRegion.SOUTH, 0.25);
        mWindowMenu.add(brushToggle);
        mWindowMenu.add(consoleToggle);
        mWindowMenu.add(blockInfoToggle);
        mWindowMenu.add(layersToggle);
        mWindowMenu.add(sceneToggle);
        mWindowMenu.add(pythonToggle);
        mWindowMenu.addSeparator();
        JMenuItem reset = new JMenuItem("Reset Layout");
        reset.addActionListener(e -> resetLayout());
        mWindowMenu.add(reset);
        mWindowMenu.addSeparator();
        mWindowMenu.add(buildLayoutsMenu());

        // Keep the checkboxes in sync with the real docked state (a panel may have
        // been closed via its header X since the menu was last shown).
        mWindowMenu.addMenuListener(new MenuListener() {
            @Override public void menuSelected(MenuEvent e) {
                brushToggle.setSelected(Docking.isDocked(mBrushDock));
                consoleToggle.setSelected(Docking.isDocked(mConsoleDock));
                blockInfoToggle.setSelected(Docking.isDocked(mBlockInfoDock));
                layersToggle.setSelected(Docking.isDocked(mLayersDock));
                sceneToggle.setSelected(Docking.isDocked(mSceneDock));
                pythonToggle.setSelected(Docking.isDocked(mPythonDock));
            }
            @Override public void menuDeselected(MenuEvent e) { }
            @Override public void menuCanceled(MenuEvent e) { }
        });
    }

    /**
     * A checkbox item that shows/hides a dockable. Re-docking a closed panel is
     * done explicitly to its home region (and it is re-registered first if the
     * close deregistered it), so re-enabling always brings the panel back.
     */
    private JCheckBoxMenuItem panelToggle(DockPanel dock, DockingRegion region, double split) {
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(dock.getTabText(), Docking.isDocked(dock));
        item.addActionListener(e -> {
            if (item.isSelected()) {
                if (!Docking.isDockableRegistered(dock.getPersistentID())) {
                    Docking.registerDockable(dock);
                }
                if (!Docking.isDocked(dock)) {
                    Docking.dock(dock, this, region, split);
                } else {
                    Docking.bringToFront(dock);
                }
            } else if (Docking.isDocked(dock)) {
                Docking.undock(dock);
            }
        });
        return item;
    }

    /** Builds the "Layouts" submenu (named workspace presets), rebuilt on open. */
    private JMenu buildLayoutsMenu() {
        JMenu menu = new JMenu("Layouts");
        menu.addMenuListener(new MenuListener() {
            @Override public void menuSelected(MenuEvent e) { rebuildLayoutsMenu(menu); }
            @Override public void menuDeselected(MenuEvent e) { }
            @Override public void menuCanceled(MenuEvent e) { }
        });
        rebuildLayoutsMenu(menu);
        return menu;
    }

    private void rebuildLayoutsMenu(JMenu menu) {
        menu.removeAll();
        JMenuItem saveAs = new JMenuItem("Save Current Layout As…");
        saveAs.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(this, "Layout preset name:",
                    "Save Layout", JOptionPane.PLAIN_MESSAGE);
            if (name != null && !name.trim().isEmpty()) {
                try {
                    LayoutPresets.save(name);
                } catch (Exception ex) {
                    log.log(Level.WARNING, "Could not save layout preset", ex);
                    JOptionPane.showMessageDialog(this, "Could not save layout: " + ex.getMessage(),
                            "Save Layout", JOptionPane.WARNING_MESSAGE);
                }
            }
        });
        menu.add(saveAs);

        List<String> names = LayoutPresets.names();
        if (!names.isEmpty()) {
            menu.addSeparator();
            for (String name : names) {
                JMenuItem load = new JMenuItem(name);
                load.addActionListener(e -> {
                    try {
                        keepSplitsUntilSettled(LayoutPresets.load(name));
                    } catch (Exception ex) {
                        log.log(Level.WARNING, "Could not load layout preset '" + name + "'", ex);
                    }
                });
                menu.add(load);
            }
            menu.addSeparator();
            JMenu delete = new JMenu("Delete");
            for (String name : names) {
                JMenuItem del = new JMenuItem(name);
                del.addActionListener(e -> LayoutPresets.delete(name));
                delete.add(del);
            }
            menu.add(delete);
        }
    }

    private void setupToolbars() {
        setOuterToolBar(new JToolBar());
        setInnerToolBar(new JToolBar());

        outerToolBar.add(getDefaultButton(new OpenExistingAction(this), "Open BP", "open a blueprint", icon(Feather.FOLDER)));
        outerToolBar.add(getDefaultButton(new OpenFileAction(this), "Open", "open a file", icon(Feather.FILE)));
        outerToolBar.add(getDefaultButton(new SaveAsBlueprintAction(this, false), "Save BP", "Save blueprint", icon(Feather.SAVE)));
        outerToolBar.add(getDefaultButton(new SaveSceneAction(this), "Save", "Save the scene", icon(Feather.DOWNLOAD)));
        outerToolBar.add(getDefaultButton(new Shot(this), "Screenshot", "Screenshots of work", icon(Feather.CAMERA)));

        outerToolBar.addSeparator();
        outerToolBar.addSeparator();

        outerToolBar.add(getDefaultButton(new UndoActionButton(this), "Undo", "Undo last action", icon(Feather.ROTATE_CCW)));
        outerToolBar.add(getDefaultButton(new RedoActionButton(this), "Redo", "Redo last action", icon(Feather.ROTATE_CW)));

        outerToolBar.addSeparator();
        JButton resetCamButton = new JButton("Reset View");
        resetCamButton.setToolTipText("Reset the camera to look down at the ship from the top-left");
        resetCamButton.addActionListener(e -> getClient().resetCamera());
        outerToolBar.add(resetCamButton);

        outerToolBar.add(Box.createHorizontalGlue());

        // Tools/plugins now live in the dockable Maya-style "Tools" shelf below the
        // toolbar (see setupDocking) rather than in a drop-down button here.

        JButton settingsButton = new JButton(icon(Feather.SETTINGS));
        settingsButton.setToolTipText("Preferences");
        settingsButton.setFocusable(false);
        settingsButton.setMargin(new Insets(6, 3, 6, 3));
        settingsButton.setBorder(new EmptyBorder(3, 3, 3, 3));
        settingsButton.setPreferredSize(new Dimension(32, 32));
        settingsButton.setMaximumSize(new Dimension(32, 32));
        settingsButton.addActionListener(e -> openSettings());
        outerToolBar.add(settingsButton);
        // The memory-usage bar now lives at the bottom-right of the status bar.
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

    /** Registers {@code action} as a keymap command shown in a menu, and returns it for the menu item. */
    private static Action menuCommand(String id, String name, String category, Action action) {
        Keymap.get().register(Command.menu(id, name, category, action));
        return action;
    }

    private static Action simpleAction(String name, Runnable run) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                run.run();
            }
        };
    }

    /** Opens the tabbed Preferences dialog (Edit &gt; Preferences… and the toolbar gear). */
    private void openSettings() {
        new SettingsDialog(this).setVisible(true);
    }

    /**
     * Runs a model-load task on a background thread with a non-modal status-bar
     * progress bar, so the UI stays interactive during the load (unlike the modal
     * {@link RunnableLogic}). The mesh build runs on this thread too — the model
     * property change fires synchronously on whatever thread calls {@code setModel}.
     */
    public void loadInBackground(String title, IRunnableWithProgress task) {
        mStatusPanel.showLoading(title);
        Thread th = new Thread(title) {
            @Override
            public void run() {
                try {
                    task.run(new StatusBarCallback());
                } catch (Throwable t) {
                    log.log(Level.WARNING, "Background load failed", t);
                } finally {
                    SwingUtilities.invokeLater(mStatusPanel::hideLoading);
                }
            }
        };
        th.setDaemon(true);
        th.start();
    }

    /** Minimal {@link IPluginCallback} that reports status to the status-bar loading bar. */
    private final class StatusBarCallback implements IPluginCallback {
        @Override
        public void setStatus(String status) {
            SwingUtilities.invokeLater(() -> mStatusPanel.setLoadingText(status));
        }

        @Override
        public void startTask(int size) {
        }

        @Override
        public void workTask(int amnt) {
        }

        @Override
        public void endTask() {
        }

        @Override
        public boolean isPleaseCancel() {
            return false;
        }

        @Override
        public void setErrorTitle(String title) {
        }

        @Override
        public void setErrorDescription(String desc) {
        }

        @Override
        public void setError(Throwable t) {
            log.log(Level.WARNING, "Load error", t);
        }
    }

    /**
     * Rebuilds the per-tool options bar for the active tool. Most brush settings
     * live in the Brush panel; this surfaces the active tool's name and its few
     * tool-specific quick options (e.g. the Select mode).
     */
    private void updateContextBar(EditorTool tool) {
        innerToolBar.removeAll();
        contextModeBox = null;
        JLabel name = new JLabel(tool.getDisplayName(),
                ThemedIcon.of(tool.getIcon(), 16), JLabel.LEFT);
        name.setFont(name.getFont().deriveFont(Font.BOLD));
        name.setBorder(new EmptyBorder(2, 6, 2, 10));
        innerToolBar.add(name);
        innerToolBar.addSeparator();
        switch (tool) {
            case SELECT:
                innerToolBar.add(hint("Click selects the whole entity; double-click a block to switch to Blocks. In Blocks, double-click selects its whole connected type."));
                addSelectionModeBox(true);
                break;
            case MOVE:
                innerToolBar.add(hint("Drag the gizmo or the object to move it. Switch to Blocks to move just the selection."));
                addSelectionModeBox(false);
                break;
            case FILL:
                innerToolBar.add(hint("Click to repaint the selection — or the connected same-type region — with the brush material."));
                break;
            case BUILD:
                innerToolBar.add(hint("Left-click a block face to place the active block."));
                break;
            case PAINT:
                innerToolBar.add(hint("Left-click to recolour. Select a region to confine painting to it."));
                innerToolBar.addSeparator();
                JCheckBox convert = new JCheckBox("Convert equivalent shapes",
                        ToolController.get().isConvertShapes());
                convert.setFocusable(false);
                convert.setToolTipText("Keep the painted block's shape / slab in the new material where possible.");
                convert.addActionListener(e -> ToolController.get().setConvertShapes(convert.isSelected()));
                innerToolBar.add(convert);
                break;
            case ERASE:
                innerToolBar.add(hint("Left-click (or drag) to remove blocks."));
                break;
            case PICKER:
                innerToolBar.add(hint("Click a block to load its type into the brush (Alt-click works from any tool)."));
                break;
            default:
                innerToolBar.add(hint(tool.getTooltip()));
                break;
        }
        addToolOperations(tool);
        innerToolBar.revalidate();
        innerToolBar.repaint();
    }

    /**
     * Adds the "Mode: Blocks / Whole Entity" picker to the context bar. Select turns
     * Whole Entity into an immediate entity selection; Move only needs the mode.
     */
    private void addSelectionModeBox(boolean selectEntityOnPick) {
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        innerToolBar.addSeparator();
        innerToolBar.add(new JLabel("Mode: "));
        JComboBox<SelectionModel.Mode> modeBox = new JComboBox<>(SelectionModel.Mode.values());
        modeBox.setSelectedItem(sel.getMode());
        modeBox.setMaximumSize(modeBox.getPreferredSize());
        modeBox.addActionListener(e -> {
            if (syncingContextMode) {
                return;
            }
            SelectionModel.Mode m = (SelectionModel.Mode) modeBox.getSelectedItem();
            sel.setMode(m);
            if (selectEntityOnPick && m == SelectionModel.Mode.ENTITY) {
                sel.selectEntity(StarMadeLogic.getModel());
            }
        });
        innerToolBar.add(modeBox);
        contextModeBox = modeBox;
    }

    /**
     * Appends the active tool's one-shot operations to the context bar as compact
     * buttons (e.g. Select → Select All / None / Specific), followed by an
     * overflow "Operations ▾" button that opens every category regardless of the
     * active tool. Operations with no tool home are reached from that overflow (or
     * the Operations menu). The overflow is always added — even for tools that
     * carry no operations — so every operation stays one click away.
     */
    private void addToolOperations(EditorTool tool) {
        Map<String, List<IBlocksPlugin>> byCategory = PluginCategories.byCategory();
        for (String category : tool.operationCategories()) {
            List<IBlocksPlugin> ops = byCategory.get(category);
            if (ops == null || ops.isEmpty()) {
                continue;
            }
            innerToolBar.addSeparator();
            for (IBlocksPlugin plugin : ops) {
                innerToolBar.add(operationButton(plugin, category));
            }
        }

        // Push the overflow to the far right; it exposes every operation category so
        // nothing is more than one click away even without a matching tool.
        innerToolBar.add(Box.createHorizontalGlue());
        JButton more = new JButton("Operations", icon(Feather.MORE_HORIZONTAL));
        more.setToolTipText("All operations, grouped by category");
        more.setFocusable(false);
        more.setHorizontalTextPosition(SwingConstants.LEFT);
        more.setEnabled(!byCategory.isEmpty());
        more.addActionListener(e -> buildOperationsPopup(byCategory).show(more, 0, more.getHeight()));
        innerToolBar.add(more);
    }

    /** A compact icon-over-label context-bar button that runs one operation. */
    private JButton operationButton(IBlocksPlugin plugin, String category) {
        JButton button = new JButton(new BlocksPluginAction(getClient(), plugin));
        button.setText(PluginCategories.shortLabel(plugin.getName()));
        button.setIcon(ShelfIcons.iconFor(plugin.getName(), category, 18));
        button.setToolTipText(PluginCategories.tooltip(plugin));
        button.setVerticalTextPosition(SwingConstants.BOTTOM);
        button.setHorizontalTextPosition(SwingConstants.CENTER);
        button.setIconTextGap(2);
        button.setFocusable(false);
        button.setFont(button.getFont().deriveFont(Font.PLAIN, 10.0f));
        button.setMargin(new Insets(2, 6, 2, 6));
        return button;
    }

    /** Popup listing every operation category as a submenu (the context-bar overflow). */
    private JPopupMenu buildOperationsPopup(Map<String, List<IBlocksPlugin>> byCategory) {
        JPopupMenu popup = new JPopupMenu();
        for (Map.Entry<String, List<IBlocksPlugin>> entry : byCategory.entrySet()) {
            JMenu sub = new JMenu(entry.getKey());
            sub.setIcon(ShelfIcons.iconFor("", entry.getKey(), TOOLBAR_ICON_SIZE));
            for (IBlocksPlugin plugin : entry.getValue()) {
                sub.add(operationItem(plugin, entry.getKey()));
            }
            popup.add(sub);
        }
        if (byCategory.isEmpty()) {
            JMenuItem none = new JMenuItem("No operations available");
            none.setEnabled(false);
            popup.add(none);
        }
        return popup;
    }

    /** A muted, non-interactive hint label for the context bar. */
    private static JLabel hint(String text) {
        JLabel l = new JLabel(text);
        Color fg = UIManager.getColor("Label.disabledForeground");
        if (fg != null) {
            l.setForeground(fg);
        }
        return l;
    }

    /** Size (px) of the toolbar glyph icons. */
    private static final int TOOLBAR_ICON_SIZE = 18;

    /** Builds a toolbar icon from an Ikonli glyph, tinted to the current theme foreground. */
    private static Icon icon(Ikon glyph) {
        return ThemedIcon.of(glyph, TOOLBAR_ICON_SIZE);
    }


    /**
     * Refreshes theme-dependent chrome after a live theme switch. Glyphs are
     * {@link ThemedIcon}s that pick their tint at paint time, so a repaint is
     * enough for the toolbar; the context bar and Operations menu are rebuilt.
     */
    public void refreshToolbarIcons() {
        outerToolBar.repaint();
        // The context bar's operation glyphs and the Operations menu are tinted at
        // creation too; rebuild them to re-tint for the new theme.
        rebuildOperationsMenu();
        updateContextBar(ToolController.get().getActive());
    }

    /**
     * View > Background: swaps the viewport's background for this session. The
     * one it starts with is set in Preferences (a random nebula by default).
     */
    private JMenu backgroundMenu() {
        JMenu menu = new JMenu("Background");
        ButtonGroup group = new ButtonGroup();
        Map<SkyPreset, JRadioButtonMenuItem> items = new EnumMap<>(SkyPreset.class);
        for (SkyPreset p : SkyPreset.values()) {
            if (p == SkyPreset.NEBULA_RED) {
                menu.addSeparator();
            }
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(p.getLabel());
            if (p.isNebula()) {
                item.setToolTipText("StarMade's procedural background; a new one each time it is picked");
            }
            item.addActionListener(e -> getClient().setBackgroundPreset(p));
            group.add(item);
            items.put(p, item);
            menu.add(item);
        }
        menu.addSeparator();
        JMenuItem random = new JMenuItem("Random Nebula");
        random.addActionListener(e -> getClient().randomizeBackground());
        menu.add(random);
        menu.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                SkyPreset current = getClient().getBackgroundPreset();
                group.clearSelection();
                items.forEach((p, item) -> {
                    item.setEnabled(current != null);
                    item.setSelected(p == current);
                });
                random.setEnabled(current != null);
            }

            @Override
            public void menuDeselected(MenuEvent e) {
            }

            @Override
            public void menuCanceled(MenuEvent e) {
            }
        });
        return menu;
    }

    /** Pref: whether the viewport's backend / fps / frame-time line shows. */
    private static final String PROP_VIEWPORT_STATS = "viewport.stats";
    /** Pref: the viewport's shading mode ({@link RenderPanel.Shading} name). */
    private static final String PROP_VIEWPORT_SHADING = "viewport.shading";

    private static RenderPanel.Shading savedShading() {
        try {
            return RenderPanel.Shading.valueOf(StarMadeLogic.getProps()
                    .getProperty(PROP_VIEWPORT_SHADING, RenderPanel.Shading.TEXTURED.name()));
        } catch (IllegalArgumentException e) {
            return RenderPanel.Shading.TEXTURED;
        }
    }

    /** Switches the viewport's shading and remembers it for next time. */
    private void applyShading(RenderPanel.Shading shading) {
        getClient().setShading(shading);
        StarMadeLogic.getProps().setProperty(PROP_VIEWPORT_SHADING, getClient().getShading().name());
        StarMadeLogic.saveProps();
    }

    /** The shading command ids, in {@link RenderPanel.Shading} order. */
    private static final String[] SHADING_COMMANDS = {
        CommandIds.VIEW_SHADING_TEXTURED, CommandIds.VIEW_SHADING_UNTEXTURED, CommandIds.VIEW_SHADING_WIREFRAME,
    };

    /**
     * A Shading radio submenu. The View menu's copy registers the key-bindable
     * commands; the ⋮ menu's copy reuses plain actions. Ticks re-read via {@code syncs}.
     */
    private JMenu shadingMenu(boolean registerCommands, List<Runnable> syncs) {
        JMenu menu = new JMenu("Shading");
        ButtonGroup group = new ButtonGroup();
        Map<RenderPanel.Shading, JRadioButtonMenuItem> items = new LinkedHashMap<>();
        for (RenderPanel.Shading sh : RenderPanel.Shading.values()) {
            Action a = simpleAction(sh.toString(), () -> applyShading(sh));
            if (registerCommands) {
                a = menuCommand(SHADING_COMMANDS[sh.ordinal()], "Shading: " + sh, "View", a);
            }
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(a);
            group.add(item);
            items.put(sh, item);
            menu.add(item);
        }
        syncs.add(() -> {
            boolean hw = getClient() instanceof LWJGLRenderPanel;
            RenderPanel.Shading current = getClient().getShading();
            items.forEach((sh, item) -> {
                // The software renderer has no wireframe.
                item.setEnabled(hw || sh != RenderPanel.Shading.WIREFRAME);
                item.setSelected(sh == current);
            });
        });
        return menu;
    }

    /**
     * The viewport's ⋮ menu: quick toggles for the guides, camera and graphics,
     * so they're one click away without opening View or Preferences. Everything
     * here can also change from key bindings or the Preferences dialog, so the
     * ticks are re-read each time the menu opens.
     */
    private void addViewportOptions(JPopupMenu menu) {
        List<Runnable> syncs = new ArrayList<>();

        JCheckBoxMenuItem grid = new JCheckBoxMenuItem("Grid");
        grid.addActionListener(e -> getClient().setGrid(grid.isSelected()));
        syncs.add(() -> grid.setSelected(getClient().isGrid()));
        menu.add(grid);

        JCheckBoxMenuItem axis = new JCheckBoxMenuItem("Axis");
        axis.addActionListener(e -> getClient().setAxis(axis.isSelected()));
        syncs.add(() -> axis.setSelected(getClient().isAxis()));
        menu.add(axis);

        JCheckBoxMenuItem stats = new JCheckBoxMenuItem("Frame Stats");
        stats.setToolTipText("The renderer, frame rate and frame time under the viewport");
        stats.addActionListener(e -> {
            getClient().setStatsVisible(stats.isSelected());
            StarMadeLogic.getProps().setProperty(PROP_VIEWPORT_STATS, String.valueOf(stats.isSelected()));
            StarMadeLogic.saveProps();
        });
        syncs.add(() -> {
            boolean hw = getClient() instanceof LWJGLRenderPanel;
            stats.setEnabled(hw);
            stats.setSelected(getClient().isStatsVisible());
        });
        menu.add(stats);
        menu.addSeparator();

        menu.add(shadingMenu(false, syncs));

        JCheckBoxMenuItem quad = new JCheckBoxMenuItem("Quad View");
        quad.setToolTipText("Top, perspective, front and side panes. Space maximizes the pane under the mouse.");
        quad.addActionListener(e -> getClient().setQuadView(quad.isSelected()));
        syncs.add(() -> {
            quad.setEnabled(getClient() instanceof LWJGLRenderPanel);
            quad.setSelected(getClient().isQuadView());
        });
        menu.add(quad);

        JCheckBoxMenuItem ortho = new JCheckBoxMenuItem("Orthographic");
        ortho.addActionListener(e -> getClient().setOrthographic(ortho.isSelected()));
        syncs.add(() -> ortho.setSelected(getClient().isOrthographic()));
        menu.add(ortho);

        JCheckBoxMenuItem firstPerson = new JCheckBoxMenuItem("First-Person Camera");
        firstPerson.addActionListener(e -> getClient().setCameraMode(firstPerson.isSelected()
                ? RenderPanel.CameraMode.FIRST_PERSON : RenderPanel.CameraMode.ORBIT));
        syncs.add(() -> firstPerson.setSelected(getClient().getCameraMode() == RenderPanel.CameraMode.FIRST_PERSON));
        menu.add(firstPerson);

        JMenuItem resetCamera = new JMenuItem("Reset Camera");
        resetCamera.addActionListener(e -> getClient().resetCamera());
        menu.add(resetCamera);
        menu.addSeparator();

        // Graphics: the same knobs as Preferences > Graphics, applied and saved at once.
        JMenu preset = graphicsMenu("Graphics Preset", GraphicsSettings.Preset.values(),
                GraphicsSettings::preset, (g, p) -> p.apply(g), syncs);
        JMenu lighting = graphicsMenu("Lighting", GraphicsSettings.Lighting.values(),
                GraphicsSettings::lighting, (g, v) -> new GraphicsSettings(v, g.ambientOcclusion(), g.shadows(),
                        g.lightFollowsCamera(), g.ambientPercent(), g.brightnessPercent()), syncs);
        JMenu ao = graphicsMenu("Ambient Occlusion", GraphicsSettings.AmbientOcclusion.values(),
                GraphicsSettings::ambientOcclusion, (g, v) -> new GraphicsSettings(g.lighting(), v, g.shadows(),
                        g.lightFollowsCamera(), g.ambientPercent(), g.brightnessPercent()), syncs);
        JMenu shadows = graphicsMenu("Shadows", GraphicsSettings.Shadows.values(),
                GraphicsSettings::shadows, (g, v) -> new GraphicsSettings(g.lighting(), g.ambientOcclusion(), v,
                        g.lightFollowsCamera(), g.ambientPercent(), g.brightnessPercent()), syncs);
        JCheckBoxMenuItem cameraLight = new JCheckBoxMenuItem("Light Follows Camera");
        cameraLight.setToolTipText("On: lit from over your shoulder. Off: a fixed sun overhead.");
        cameraLight.addActionListener(e -> {
            GraphicsSettings g = GraphicsSettings.current();
            applyGraphics(new GraphicsSettings(g.lighting(), g.ambientOcclusion(), g.shadows(),
                    cameraLight.isSelected(), g.ambientPercent(), g.brightnessPercent()));
        });
        syncs.add(() -> {
            GraphicsSettings g = GraphicsSettings.current();
            boolean hw = getClient() instanceof LWJGLRenderPanel;
            for (JMenuItem item : new JMenuItem[]{preset, lighting, ao, cameraLight}) {
                item.setEnabled(hw);
            }
            // Shadows need the sun, i.e. some lighting.
            shadows.setEnabled(hw && g.lighting() != GraphicsSettings.Lighting.OFF);
            cameraLight.setSelected(g.lightFollowsCamera());
        });
        menu.add(preset);
        menu.add(lighting);
        menu.add(ao);
        menu.add(shadows);
        menu.add(cameraLight);
        menu.add(backgroundMenu());
        menu.addSeparator();

        JMenuItem more = new JMenuItem("Graphics Settings…");
        more.addActionListener(e -> openSettings());
        menu.add(more);

        menu.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                syncs.forEach(Runnable::run);
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
            }
        });
    }

    /** The lighting / shadow levels the quick-action toggles switch back to. */
    private GraphicsSettings.Lighting mLastLighting = GraphicsSettings.Lighting.FULL;
    private GraphicsSettings.Shadows mLastShadows = GraphicsSettings.Shadows.MEDIUM;

    /**
     * The viewport's corner icons: the one-click toggles from the ⋮ menu (guides,
     * shading, lighting, camera). Graded choices stay in the menu.
     */
    private List<ViewportOverlay.Action> quickActions() {
        BooleanSupplier hw = () -> getClient() instanceof LWJGLRenderPanel;
        List<ViewportOverlay.Action> list = new ArrayList<>();
        list.add(new ViewportOverlay.Action("Grid", ViewportOverlay.GRID,
                () -> getClient().isGrid(), null, () -> getClient().setGrid(!getClient().isGrid()), true));
        list.add(new ViewportOverlay.Action("Axis", ViewportOverlay.AXIS,
                () -> getClient().isAxis(), null, () -> getClient().setAxis(!getClient().isAxis()), false));

        ViewportOverlay.Glyph[] shadingGlyphs = {
            ViewportOverlay.TEXTURED, ViewportOverlay.SOLID, ViewportOverlay.WIREFRAME,
        };
        for (RenderPanel.Shading sh : RenderPanel.Shading.values()) {
            list.add(new ViewportOverlay.Action("Shading: " + sh, shadingGlyphs[sh.ordinal()],
                    () -> getClient().getShading() == sh, null, () -> applyShading(sh), sh.ordinal() == 0));
        }

        list.add(new ViewportOverlay.Action("Lighting", ViewportOverlay.LIGHTING,
                () -> GraphicsSettings.current().lighting() != GraphicsSettings.Lighting.OFF, hw, () -> {
                    GraphicsSettings g = GraphicsSettings.current();
                    GraphicsSettings.Lighting next = GraphicsSettings.Lighting.OFF;
                    if (g.lighting() == GraphicsSettings.Lighting.OFF) {
                        next = mLastLighting;
                    } else {
                        mLastLighting = g.lighting();
                    }
                    applyGraphics(new GraphicsSettings(next, g.ambientOcclusion(), g.shadows(),
                            g.lightFollowsCamera(), g.ambientPercent(), g.brightnessPercent()));
                }, true));
        list.add(new ViewportOverlay.Action("Shadows", ViewportOverlay.SHADOWS,
                () -> GraphicsSettings.current().shadows() != GraphicsSettings.Shadows.OFF,
                // Shadows need the sun, i.e. some lighting.
                () -> hw.getAsBoolean() && GraphicsSettings.current().lighting() != GraphicsSettings.Lighting.OFF,
                () -> {
                    GraphicsSettings g = GraphicsSettings.current();
                    GraphicsSettings.Shadows next = GraphicsSettings.Shadows.OFF;
                    if (g.shadows() == GraphicsSettings.Shadows.OFF) {
                        next = mLastShadows;
                    } else {
                        mLastShadows = g.shadows();
                    }
                    applyGraphics(new GraphicsSettings(g.lighting(), g.ambientOcclusion(), next,
                            g.lightFollowsCamera(), g.ambientPercent(), g.brightnessPercent()));
                }, false));

        list.add(new ViewportOverlay.Action("Orthographic", ViewportOverlay.ORTHOGRAPHIC,
                () -> getClient().isOrthographic(), null,
                () -> getClient().setOrthographic(!getClient().isOrthographic()), true));
        list.add(new ViewportOverlay.Action("Quad View", ViewportOverlay.QUAD_VIEW,
                () -> getClient().isQuadView(), hw, () -> getClient().toggleQuadView(), false));
        list.add(new ViewportOverlay.Action("Reset Camera", ViewportOverlay.FRAME,
                null, null, () -> getClient().resetCamera(), true));
        return list;
    }

    /** A radio submenu choosing one {@link GraphicsSettings} value; ticks re-read via {@code syncs}. */
    private <E extends Enum<E>> JMenu graphicsMenu(String title, E[] values,
            Function<GraphicsSettings, E> get,
            BiFunction<GraphicsSettings, E, GraphicsSettings> with, List<Runnable> syncs) {
        JMenu menu = new JMenu(title);
        ButtonGroup group = new ButtonGroup();
        Map<E, JRadioButtonMenuItem> items = new LinkedHashMap<>();
        for (E v : values) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(v.toString());
            if (v == GraphicsSettings.Preset.CUSTOM) {
                // Only a state you land in by hand-editing, never one you pick.
                item.setEnabled(false);
            }
            item.addActionListener(e -> applyGraphics(with.apply(GraphicsSettings.current(), v)));
            group.add(item);
            items.put(v, item);
            menu.add(item);
        }
        syncs.add(() -> {
            E current = get.apply(GraphicsSettings.current());
            items.forEach((v, item) -> item.setSelected(v == current));
        });
        return menu;
    }

    /** Makes {@code g} the viewport's graphics settings and saves them. */
    private static void applyGraphics(GraphicsSettings g) {
        GraphicsSettings.set(g);
        StarMadeLogic.saveProps();
    }

    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().contains("mac");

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
            d.setPreferencesHandler(e -> openSettings());
            d.setQuitHandler((e, response) -> {
                if (safeClose()) {
                    dispose();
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

    private void setupMenus() {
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
        setJMenuBar(menuBar);
        menuBar.add(menuFile);
        // Every menu action is a keymap command (stable id → current binding).
        menuFile.add(menuCommand(CommandIds.FILE_OPEN_BLUEPRINT, "Open Blueprint", "File", new OpenExistingAction(this)));
        menuFile.add(menuCommand(CommandIds.FILE_OPEN_FILE, "Open File", "File", new OpenFileAction(this)));
        menuFile.add(menuCommand(CommandIds.FILE_OPEN_SCENE, "Open Scene", "File", new OpenSceneAction(this)));
        menuFile.add(new JSeparator());
        // Save writes the whole scene (SMEdit's native document) as a .smedit file.
        menuFile.add(menuCommand(CommandIds.FILE_SAVE, "Save", "File", new SaveSceneAction(this)));
        JMenu saveAs = new JMenu("Save As");
        menuFile.add(saveAs);
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_SCENE, "Save As Scene", "File", new SaveAsSceneAction(this)));
        saveAs.addSeparator();
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_BLUEPRINT, "Save As Blueprint", "File",
                new SaveAsBlueprintAction(this, false)));
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_DEFAULT_BLUEPRINT, "Save As Default Blueprint", "File",
                new SaveAsBlueprintAction(this, true)));
        saveAs.add(menuCommand(CommandIds.FILE_SAVE_AS_SHIP_FILE, "Save As Ship File", "File", new SaveAsFileAction(this)));
        menuFile.add(menuCommand(CommandIds.FILE_MIGRATE, "Migrate Blueprints", "File", new MigrateBlueprintsAction(this)));
        menuFile.add(new JSeparator());
        menuFile.add(menuCommand(CommandIds.FILE_RENDER_IMAGE, "Render Image", "File", new RenderImageAction(this)));
        if (!macAppMenu) {
            // On macOS the app menu owns Quit / Preferences (and their Cmd+Q / Cmd+,).
            menuFile.add(new JSeparator());
            menuFile.add(menuCommand(CommandIds.FILE_QUIT, "Exit", "File", new QuitAction(this)));
        }
        menuBar.add(menuEdit);
        menuEdit.add(menuCommand(CommandIds.EDIT_UNDO, "Undo", "Edit", new UndoAction(this)));
        menuEdit.add(menuCommand(CommandIds.EDIT_REDO, "Redo", "Edit", new RedoAction(this)));
        menuEdit.add(new JSeparator());
        menuEdit.add(rotateEntityMenu());
        menuEdit.add(nudgeMenu());
        if (!macAppMenu) {
            menuEdit.add(new JSeparator());
            menuEdit.add(menuCommand(CommandIds.EDIT_PREFERENCES, "Preferences", "Edit",
                    simpleAction("Preferences…", this::openSettings)));
            menuEdit.add(new JSeparator());
        }
        menuBar.add(menuView);
        JCheckBoxMenuItem axisItem = new JCheckBoxMenuItem(
                menuCommand(CommandIds.VIEW_AXIS, "Toggle Axis", "View", new AxisAction(this)));
        JCheckBoxMenuItem gridItem = new JCheckBoxMenuItem(
                menuCommand(CommandIds.VIEW_GRID, "Toggle Grid", "View", new GridAction(this)));
        menuView.add(axisItem);
        menuView.add(gridItem);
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
        menuView.add(shadingMenu(true, viewSyncs));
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
                menuCommand(CommandIds.VIEW_FIRST_PERSON, "Toggle First-Person Camera", "View", new CameraModeAction(this)));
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
        menuView.add(backgroundMenu());
        // Operations menu — every one-shot plugin, grouped by category into
        // submenus. This is the durable home for operations without a left-rail
        // tool (Import, Export, …); tool-matched ones also appear here as
        // well as in the active tool's context bar. Rebuilt when the model changes.
        mOperationsMenu = new JMenu("Operations");
        mOperationsMenu.setMnemonic(KeyEvent.VK_O);
        rebuildOperationsMenu();
        menuBar.add(mOperationsMenu);
        // Window menu — items are added in populateWindowMenu() after the docking
        // layout is built (the panel toggles need the dockable instances).
        mWindowMenu = new JMenu("Window");
        mWindowMenu.setMnemonic(KeyEvent.VK_W);
        menuBar.add(mWindowMenu);
        menuHelp.add(new AbstractAction("Report a Bug…") {
            @Override
            public void actionPerformed(ActionEvent e) {
                BugReport.show(RenderFrame.this, null);
            }
        });
        menuHelp.add(new AbstractAction("Documentation") {
            @Override
            public void actionPerformed(ActionEvent e) {
                BugReport.browse(RenderFrame.this, "https://starmade-community.github.io/SMEdit3/");
            }
        });
        menuHelp.add(new AbstractAction("Check for Updates…") {
            @Override
            public void actionPerformed(ActionEvent e) {
                Updater.checkNow(RenderFrame.this);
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

    private void showAbout() {
        final Object[] options = {"GitHub", "Close"};
        final int choice = JOptionPane.showOptionDialog(this,
                GlobalConfiguration.NAME + " " + GlobalConfiguration.VERSION + "\n"
                        + "A blueprint editor for StarMade.\n\n"
                        + BugReport.environment() + "\n\n"
                        + "Original SMEdit by bobbybighoof, tambry, and csnewman.\n"
                        + "Licensed under the Apache License 2.0.",
                "About SMEdit", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE,
                null, options, options[1]);
        if (choice == 0) {
            BugReport.browse(this, BugReport.REPO);
        }
    }

    /**
     * Rebuilds the Operations menu from the plugins valid for the current model:
     * one submenu per {@link PluginCategories} category, each holding that
     * category's operations. Safe to call on the EDT at any time.
     */
    private void rebuildOperationsMenu() {
        if (mOperationsMenu == null) {
            return;
        }
        mOperationsMenu.removeAll();
        Map<String, List<IBlocksPlugin>> byCategory = PluginCategories.byCategory();
        // Operations are keymap commands too; drop those whose plugin is gone.
        Set<String> live = new HashSet<>();
        for (List<IBlocksPlugin> plugins : byCategory.values()) {
            for (IBlocksPlugin plugin : plugins) {
                live.add(CommandIds.operation(plugin));
            }
        }
        Keymap.get().removeIf(c -> c.id().startsWith("op.") && !live.contains(c.id()));
        for (Map.Entry<String, List<IBlocksPlugin>> entry : byCategory.entrySet()) {
            JMenu sub = new JMenu(entry.getKey());
            sub.setIcon(ShelfIcons.iconFor("", entry.getKey(), TOOLBAR_ICON_SIZE));
            for (IBlocksPlugin plugin : entry.getValue()) {
                sub.add(operationItem(plugin, entry.getKey()));
            }
            mOperationsMenu.add(sub);
        }
        if (mOperationsMenu.getMenuComponentCount() == 0) {
            JMenuItem none = new JMenuItem("No operations available");
            none.setEnabled(false);
            mOperationsMenu.add(none);
        }
    }

    /** A menu item that runs one operation (plugin), iconified and short-labelled. */
    private JMenuItem operationItem(IBlocksPlugin plugin, String category) {
        String label = PluginCategories.shortLabel(plugin.getName());
        JMenuItem item = new JMenuItem(menuCommand(CommandIds.operation(plugin), label,
                "Operations \u203A " + category, new BlocksPluginAction(getClient(), plugin)));
        item.setText(label);
        item.setIcon(ShelfIcons.iconFor(plugin.getName(), category, TOOLBAR_ICON_SIZE));
        item.setToolTipText(PluginCategories.tooltip(plugin));
        return item;
    }

    /**
     * Makes a JButton with the given icon and tooltop. If the icon cannot be
     * loaded, then the text will be used instead.
     *
     * Adds this RenderFame as an actionListener.
     *
     * @return a shiny new JButton
     *
     */
    private JButton getDefaultButton(final Action a, final String label, final String tip, final Icon i) {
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

    private boolean safeClose() {
        boolean pass;
        final int result = JOptionPane.showConfirmDialog(this,
                "Are you sure you would like to quit?", "Close",
                JOptionPane.WARNING_MESSAGE, JOptionPane.YES_NO_OPTION);
        pass = result == JOptionPane.YES_OPTION;
        return pass;
    }

    /**
     * Last-resort recovery when the hardware viewport dies (a lost Vulkan device,
     * or an OpenGL canvas that can't render): swap in the software renderer,
     * keeping the undo history, and tell the user why.
     */
    private void switchToSoftwareRenderer(Throwable cause) {
        RenderPanel old = mClient;
        old.setCloseRequested(true);
        AWTRenderPanel sw = new AWTRenderPanel();
        sw.setUndoer(old.getUndoer());
        mClient = sw;
        mViewportDock.remove(old);
        mViewportDock.add(sw, BorderLayout.CENTER);
        mViewportDock.revalidate();
        sw.updateTiles();
        JOptionPane.showMessageDialog(this,
                "The 3D viewport stopped working and has switched to the software renderer.\n\n"
                + cause.getClass().getSimpleName() + ": " + cause.getMessage(),
                "Renderer error", JOptionPane.ERROR_MESSAGE);
    }

    /**
     *
     * @return
     */
    public RenderPanel getClient() {
        return mClient;
    }

    /**
     *
     * @param client
     */
    public void setClient(RenderPanel client) {
        mClient = client;
    }

    /**
     *
     * @return
     */
    public JFrame getFrame() {
        for (Component c = this; c != null; c = c.getParent()) {
            if (c instanceof JFrame) {
                return (JFrame) c;
            }
        }
        return null;
    }

    /**
     * @return the compactToolbars
     */
    public boolean isCompactToolbars() {
        return compactToolbars;
    }

    /**
     * @param compactToolbars the compactToolbars to set
     */
    public void setCompactToolbars(boolean compactToolbars) {
        this.compactToolbars = compactToolbars;
    }

    /**
     * @return the borderedButtons
     */
    public boolean isBorderedButtons() {
        return borderedButtons;
    }

    /**
     * @param borderedButtons the borderedButtons to set
     */
    public void setBorderedButtons(boolean borderedButtons) {
        this.borderedButtons = borderedButtons;
    }

    /**
     * @return the outerToolBar
     */
    public JToolBar getOuterToolBar() {
        return outerToolBar;
    }

    /**
     * @param outerToolBar the outerToolBar to set
     */
    public void setOuterToolBar(JToolBar outerToolBar) {
        this.outerToolBar = outerToolBar;
    }

    /**
     * @return the innerToolBar
     */
    public JToolBar getInnerToolBar() {
        return innerToolBar;
    }

    /**
     * @param innerToolBar the innerToolBar to set
     */
    public void setInnerToolBar(JToolBar innerToolBar) {
        this.innerToolBar = innerToolBar;
    }

}
