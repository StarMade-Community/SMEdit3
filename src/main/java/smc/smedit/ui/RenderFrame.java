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
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Image;
import java.awt.Taskbar;
import java.awt.Toolkit;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URL;
import java.util.Arrays;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuBar;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.SwingUtilities;

import io.github.andrewauclair.moderndocking.app.RootDockingPanel;

import smc.smedit.log.TextAreaLogHandler;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ui.act.view.DraftsAction;
import smc.smedit.ui.keymap.BuiltinCommands;
import smc.smedit.ui.keymap.Keymap;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.tool.Snapping;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.ui.tool.ToolRail;
import smc.smedit.util.GlobalConfiguration;

/**
 * The main editor window. It wires the pieces together and owns the viewport
 * ({@link #getClient()}), the status bar and background loads; the rest lives in
 * its collaborators: {@link MainMenuBar}, {@link MainToolBar}, {@link ContextBar},
 * {@link OperationsMenu}, {@link ViewportMenus} and {@link DockWorkspace}.
 * {@link EditorLauncher} opens it.
 */
@SuppressWarnings("serial")
public class RenderFrame extends JFrame {

    private static final Logger log = Logger.getLogger(RenderFrame.class.getName());
    private static String[] mArgs;
    private static boolean debugLogging = true;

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
    public final JScrollPane textScroll;

    private final ViewportMenus mViewportMenus = new ViewportMenus(this);
    private final MainMenuBar mMenuBar = new MainMenuBar(this, mViewportMenus);
    private final DockWorkspace mWorkspace = new DockWorkspace(this, mViewportMenus);
    private ContextBar mContextBar;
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
            hw.setStatsVisible(ViewportMenus.savedStatsVisible());
            hw.setShading(ViewportMenus.savedShading());
            hw.setDrafts(DraftsAction.saved());
            mClient = hw;
            // After mClient: the buttons read their state through getClient().
            hw.setQuickActions(mViewportMenus.quickActions());
        }

        // Key bindings: load the chosen preset + overrides before menus register
        // their commands, then route key presses in this window to them.
        Keymap.get().loadFromPrefs();
        Snapping.loadFromPrefs();
        BuiltinCommands.registerToolsAndCamera();
        mMenuBar.install();
        setOuterToolBar(MainToolBar.build(this));
        setInnerToolBar(new JToolBar());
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
        RootDockingPanel dockRoot = mWorkspace.setup(brushPanel);
        mWorkspace.populateWindowMenu(mMenuBar.getWindowMenu());
        // The Scripts menu lives on the Python panel (scripts add items to it); it
        // goes just before Window, now that the panel exists.
        JMenuBar bar = getJMenuBar();
        bar.add(mWorkspace.getPythonPanel().getScriptsMenu(),
                Arrays.asList(bar.getComponents()).indexOf(mMenuBar.getWindowMenu()));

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
        mContextBar = new ContextBar(this, mMenuBar.getOperations());
        ToolController.get().addListener(mContextBar::update);
        mContextBar.update(ToolController.get().getActive());
        // The mode can change from the viewport (double-click drills into Blocks) or
        // the inspector, so keep the context bar's picker showing the live mode.
        StarMadeLogic.getInstance().getSelection().addListener(
                () -> SwingUtilities.invokeLater(mContextBar::syncSelectionMode));
        // A different model may expose a different operation set; rebuild the
        // Operations menu and the active tool's context-bar operations when it changes.
        StarMadeLogic.getInstance().addPropertyChangeListener("currentModel",
                e -> SwingUtilities.invokeLater(() -> {
                    mMenuBar.getOperations().rebuild();
                    mContextBar.update(ToolController.get().getActive());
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
        SwingUtilities.invokeLater(() -> DockWorkspace.tuneSplitPanes(getContentPane()));

        // JFrame's default HIDE_ON_CLOSE would hide the window even when the user cancels the quit
        // prompt, leaving the JVM running with no window; quitting is decided in windowClosing.
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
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

    /** Restores the default panel arrangement (Window &gt; Reset Layout, Settings &gt; Layout). */
    public void resetLayout() {
        mWorkspace.resetLayout();
    }

    /** Opens the tabbed Preferences dialog (Edit &gt; Preferences… and the toolbar gear). */
    void openSettings() {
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
     * Refreshes theme-dependent chrome after a live theme switch. Glyphs are
     * {@link ThemedIcon}s that pick their tint at paint time, so a repaint is
     * enough for the toolbar; the context bar and Operations menu are rebuilt.
     */
    public void refreshToolbarIcons() {
        outerToolBar.repaint();
        // The context bar's operation glyphs and the Operations menu are tinted at
        // creation too; rebuild them to re-tint for the new theme.
        mMenuBar.getOperations().rebuild();
        mContextBar.update(ToolController.get().getActive());
    }

    public boolean safeClose() {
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
        mWorkspace.replaceViewport(old, sw);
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
