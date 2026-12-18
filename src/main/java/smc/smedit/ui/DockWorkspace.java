package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.File;
import java.util.EnumSet;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.Timer;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;

import io.github.andrewauclair.moderndocking.DockableTabPreference;
import io.github.andrewauclair.moderndocking.DockingRegion;
import io.github.andrewauclair.moderndocking.app.AppState;
import io.github.andrewauclair.moderndocking.app.Docking;
import io.github.andrewauclair.moderndocking.app.DockingState;
import io.github.andrewauclair.moderndocking.app.LayoutPersistence;
import io.github.andrewauclair.moderndocking.app.RootDockingPanel;
import io.github.andrewauclair.moderndocking.ext.ui.DockingUI;
import io.github.andrewauclair.moderndocking.internal.DockedSplitPanel;
import io.github.andrewauclair.moderndocking.internal.DockingPanel;
import io.github.andrewauclair.moderndocking.layouts.ApplicationLayout;
import io.github.andrewauclair.moderndocking.layouts.DockingLayoutNode;
import io.github.andrewauclair.moderndocking.layouts.DockingSplitPanelNode;
import io.github.andrewauclair.moderndocking.settings.Settings;
import io.github.andrewauclair.moderndocking.ui.ToolbarLocation;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.dock.DockPanel;
import smc.smedit.ui.dock.LayoutPresets;
import smc.smedit.util.Paths;

/**
 * The main window's dockable (Modern Docking) panels: builds the default
 * layout, restores and persists the user's arrangement, and fills the Window
 * menu (panel toggles, Reset Layout, named layout presets).
 */
final class DockWorkspace {

    private static final Logger log = Logger.getLogger(DockWorkspace.class.getName());

    private final RenderFrame mFrame;
    private final ViewportMenus mViewportMenus;

    // The dockable panels + the default layout, kept for Reset Layout.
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

    DockWorkspace(RenderFrame frame, ViewportMenus viewportMenus) {
        mFrame = frame;
        mViewportMenus = viewportMenus;
    }

    PythonConsolePanel getPythonPanel() {
        return mPythonPanel;
    }

    /**
     * Builds the dockable layout: registers the viewport, brush and console as
     * dockables, arranges a sensible default (viewport centre, brush left,
     * console bottom), then restores any previously-saved layout and enables
     * auto-persistence. The default is remembered for {@code Window > Reset
     * Layout}. The viewport is neither closable nor floatable — tearing the
     * heavyweight OpenGL canvas into a separate window would break its context.
     */
    RootDockingPanel setup(BrushPanel brushPanel) {
        Docking.initialize(mFrame);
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
        RootDockingPanel dockRoot = new RootDockingPanel(mFrame,
                EnumSet.of(ToolbarLocation.WEST, ToolbarLocation.EAST, ToolbarLocation.SOUTH));
        mDockRoot = dockRoot;

        // args: closable, floatable, collapsible(auto-hide). The viewport stays
        // put — it's the main editing surface (and a heavyweight GL canvas).
        mViewportDock = new DockPanel("viewport", "Viewport", mFrame.getClient(), false, false, false);
        mViewportDock.setMoreOptions(mViewportMenus::addViewportOptions);
        mBrushDock = new DockPanel("brush", "Brush", brushPanel, true, true, true);
        mConsoleDock = new DockPanel("console", "Console", mFrame.textScroll, true, true, true);
        mBlockInfoDock = new DockPanel("blockinfo", "Inspector", new BlockInfoPanel(mFrame::getClient), true, true, true);
        mLayersDock = new DockPanel("layers", "Layers", new LayersPanel(mFrame.getClient()), true, true, true);
        mSceneDock = new DockPanel("scene", "Scene", new ScenePanel(mFrame), true, true, true);
        mPythonPanel = new PythonConsolePanel(mFrame.getClient());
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
        Docking.dock(mViewportDock, mFrame);
        Docking.dock(mConsoleDock, mFrame, DockingRegion.SOUTH, 0.22);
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
                        Docking.dock(mPythonDock, mFrame, DockingRegion.SOUTH, 0.25);
                    }
                }
                StarMadeLogic.setProperty("python.introduced", true);
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not restore docking layout; using default.", e);
        }
        return dockRoot;
    }

    /** Swaps the viewport dock's content (the software-renderer fallback). */
    void replaceViewport(RenderPanel old, RenderPanel replacement) {
        mViewportDock.remove(old);
        mViewportDock.add(replacement, BorderLayout.CENTER);
        mViewportDock.revalidate();
    }

    /**
     * Recursively fattens every docking split divider and forces continuous
     * layout, so dividers are grabbable and resize live — important next to the
     * heavyweight GL canvas, whose peer otherwise makes a thin lightweight divider
     * awkward to drag. Best-effort: called after the initial layout is built.
     */
    static void tuneSplitPanes(Container root) {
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
        // Todo: fixed 3s settle window; covers startup maximize/zoom, later resizes behave normally.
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
    void resetLayout() {
        if (mDefaultLayout != null) {
            DockingState.restoreApplicationLayout(mDefaultLayout);
        }
    }

    /**
     * Fills the Window menu: a show/hide toggle per collapsible panel, Reset
     * Layout, and the named-preset submenu. Called after {@link #setup}.
     */
    void populateWindowMenu(JMenu windowMenu) {
        windowMenu.removeAll();
        JCheckBoxMenuItem brushToggle = panelToggle(mBrushDock, DockingRegion.WEST, 0.20);
        JCheckBoxMenuItem consoleToggle = panelToggle(mConsoleDock, DockingRegion.SOUTH, 0.25);
        JCheckBoxMenuItem blockInfoToggle = panelToggle(mBlockInfoDock, DockingRegion.WEST, 0.20);
        JCheckBoxMenuItem layersToggle = panelToggle(mLayersDock, DockingRegion.WEST, 0.20);
        JCheckBoxMenuItem sceneToggle = panelToggle(mSceneDock, DockingRegion.EAST, 0.20);
        JCheckBoxMenuItem pythonToggle = panelToggle(mPythonDock, DockingRegion.SOUTH, 0.25);
        windowMenu.add(brushToggle);
        windowMenu.add(consoleToggle);
        windowMenu.add(blockInfoToggle);
        windowMenu.add(layersToggle);
        windowMenu.add(sceneToggle);
        windowMenu.add(pythonToggle);
        windowMenu.addSeparator();
        JMenuItem reset = new JMenuItem("Reset Layout");
        reset.addActionListener(e -> resetLayout());
        windowMenu.add(reset);
        windowMenu.addSeparator();
        windowMenu.add(buildLayoutsMenu());

        // Keep the checkboxes in sync with the real docked state (a panel may have
        // been closed via its header X since the menu was last shown).
        windowMenu.addMenuListener(new MenuListener() {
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
                    Docking.dock(dock, mFrame, region, split);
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
            String name = JOptionPane.showInputDialog(mFrame, "Layout preset name:",
                    "Save Layout", JOptionPane.PLAIN_MESSAGE);
            if (name != null && !name.trim().isEmpty()) {
                try {
                    LayoutPresets.save(name);
                } catch (Exception ex) {
                    log.log(Level.WARNING, "Could not save layout preset", ex);
                    JOptionPane.showMessageDialog(mFrame, "Could not save layout: " + ex.getMessage(),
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
}
