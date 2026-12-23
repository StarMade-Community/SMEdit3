package smc.smedit.ui;

import static smc.smedit.ui.MenuSupport.menuCommand;
import static smc.smedit.ui.MenuSupport.simpleAction;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.act.view.DraftsAction;
import smc.smedit.ui.keymap.CommandIds;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.lwjgl.ViewportOverlay;
import smc.smedit.ui.lwjgl.sky.SkyPreset;
import smc.smedit.util.lwjgl.win.GraphicsSettings;

/**
 * The viewport's display controls: the Shading and Background submenus (shared
 * with the View menu), the viewport's ⋮ menu, and its corner quick-action icons.
 * All of them read the live viewport through {@link RenderFrame#getClient()},
 * since the renderer can be swapped at runtime.
 */
final class ViewportMenus {

    /** Pref: whether the viewport's backend / fps / frame-time line shows. */
    private static final String PROP_VIEWPORT_STATS = "viewport.stats";
    /** Pref: the viewport's shading mode ({@link RenderPanel.Shading} name). */
    private static final String PROP_VIEWPORT_SHADING = "viewport.shading";

    /** The shading command ids, in {@link RenderPanel.Shading} order. */
    private static final String[] SHADING_COMMANDS = {
        CommandIds.VIEW_SHADING_TEXTURED, CommandIds.VIEW_SHADING_UNTEXTURED, CommandIds.VIEW_SHADING_WIREFRAME,
    };

    private final RenderFrame mFrame;

    /** The lighting / shadow levels the quick-action toggles switch back to. */
    private GraphicsSettings.Lighting mLastLighting = GraphicsSettings.Lighting.FULL;
    private GraphicsSettings.Shadows mLastShadows = GraphicsSettings.Shadows.MEDIUM;

    ViewportMenus(RenderFrame frame) {
        mFrame = frame;
    }

    private RenderPanel getClient() {
        return mFrame.getClient();
    }

    /** Whether the saved preferences show the viewport's stats line. */
    static boolean savedStatsVisible() {
        return !"false".equalsIgnoreCase(
                StarMadeLogic.getProps().getProperty(PROP_VIEWPORT_STATS, "true"));
    }

    static RenderPanel.Shading savedShading() {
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

    /** Makes {@code g} the viewport's graphics settings and saves them. */
    private static void applyGraphics(GraphicsSettings g) {
        GraphicsSettings.set(g);
        StarMadeLogic.saveProps();
    }

    /**
     * View > Background: swaps the viewport's background for this session. The
     * one it starts with is set in Preferences (a random nebula by default).
     */
    JMenu backgroundMenu() {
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

    /**
     * A Shading radio submenu. The View menu's copy registers the key-bindable
     * commands; the ⋮ menu's copy reuses plain actions. Ticks re-read via {@code syncs}.
     */
    JMenu shadingMenu(boolean registerCommands, List<Runnable> syncs) {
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
    void addViewportOptions(JPopupMenu menu) {
        List<Runnable> syncs = new ArrayList<>();

        JCheckBoxMenuItem grid = new JCheckBoxMenuItem("Grid");
        grid.addActionListener(e -> getClient().setGrid(grid.isSelected()));
        syncs.add(() -> grid.setSelected(getClient().isGrid()));
        menu.add(grid);

        JCheckBoxMenuItem axis = new JCheckBoxMenuItem("Axis");
        axis.addActionListener(e -> getClient().setAxis(axis.isSelected()));
        syncs.add(() -> axis.setSelected(getClient().isAxis()));
        menu.add(axis);

        JCheckBoxMenuItem drafts = new JCheckBoxMenuItem("Drafts");
        drafts.addActionListener(e -> DraftsAction.toggle(getClient()));
        syncs.add(() -> {
            drafts.setEnabled(getClient() instanceof LWJGLRenderPanel);
            drafts.setSelected(getClient().isDrafts());
        });
        menu.add(drafts);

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
        more.addActionListener(e -> mFrame.openSettings());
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

    /**
     * The viewport's corner icons: the one-click toggles from the ⋮ menu (guides,
     * shading, lighting, camera). Graded choices stay in the menu.
     */
    List<ViewportOverlay.Action> quickActions() {
        BooleanSupplier hw = () -> getClient() instanceof LWJGLRenderPanel;
        List<ViewportOverlay.Action> list = new ArrayList<>();
        list.add(new ViewportOverlay.Action("Grid", ViewportOverlay.GRID,
                () -> getClient().isGrid(), null, () -> getClient().setGrid(!getClient().isGrid()), true));
        list.add(new ViewportOverlay.Action("Axis", ViewportOverlay.AXIS,
                () -> getClient().isAxis(), null, () -> getClient().setAxis(!getClient().isAxis()), false));
        list.add(new ViewportOverlay.Action("Drafts", ViewportOverlay.DRAFTS,
                () -> getClient().isDrafts(), hw, () -> DraftsAction.toggle(getClient()), false));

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
}
