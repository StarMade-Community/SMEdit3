package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.border.EmptyBorder;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.dock.LayoutPresets;
import smc.smedit.ui.keymap.KeyStrokes;
import smc.smedit.ui.keymap.KeymapPanel;
import smc.smedit.ui.lwjgl.sky.SkyPreset;
import smc.smedit.ui.tool.Snapping;
import smc.smedit.util.HeapSetting;
import smc.smedit.util.ThemeManager;
import smc.smedit.util.lwjgl.win.Backend;
import smc.smedit.util.lwjgl.win.GraphicsSettings;

/**
 * The in-app Preferences dialog: a tabbed panel for Appearance (theme), Graphics
 * (viewport lighting presets), Layout, StarMade folder, Performance, Snapping and Keymap (key bindings). Replaces the old startup options screen. All
 * settings persist to the shared prefs ({@link StarMadeLogic#getProps()}); the
 * theme applies live, the rest note that they take effect after a restart.
 */
@SuppressWarnings("serial")
public class SettingsDialog extends JDialog {

    private static final String BUILTIN_LAYOUT = "(Built-in default)";

    private final RenderFrame owner;
    private final Properties props = StarMadeLogic.getProps();

    private final String startTheme = ThemeManager.current();
    private boolean themeCommitted;

    private JComboBox<String> themeCombo;
    private JComboBox<Object> backgroundCombo;
    private static final String RANDOM_BACKGROUND = "Random Nebula";
    private JComboBox<String> layoutCombo;
    private JTextField homeField;
    private JSpinner heapSpinner;
    private JComboBox<String> textureCombo;
    private JCheckBox gpuCheck;
    private JComboBox<Backend> rendererCombo;
    private KeymapPanel keymapPanel;
    private JSpinner rotateSnapSpinner;
    private JSpinner rotateFineSpinner;
    private JComboBox<String> moveFineCombo;
    private static final double[] MOVE_FINE_STEPS = {0.25, 0.5};

    // Graphics previews live, like the theme: Cancel goes back to the last applied settings.
    private GraphicsSettings committedGraphics = GraphicsSettings.current();
    private JComboBox<GraphicsSettings.Preset> presetCombo;
    private JComboBox<GraphicsSettings.Lighting> lightingCombo;
    private JComboBox<GraphicsSettings.AmbientOcclusion> aoCombo;
    private JComboBox<GraphicsSettings.Shadows> shadowsCombo;
    private JCheckBox cameraLightCheck;
    private JSlider ambientSlider;
    private JSlider brightnessSlider;
    private boolean syncingGraphics;

    // Baseline for restart-only fields, to decide whether to show the restart note.
    private String baseHome;
    private String baseHeap;
    private String baseTexture;
    private boolean baseGpu;
    private Object baseRenderer;

    public SettingsDialog(RenderFrame owner) {
        super(owner, "Preferences", true);
        this.owner = owner;

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Appearance", appearanceTab());
        tabs.addTab("Graphics", graphicsTab());
        tabs.addTab("Layout", layoutTab());
        tabs.addTab("StarMade", starMadeTab());
        tabs.addTab("Performance", performanceTab());
        tabs.addTab("Snapping", snappingTab());
        keymapPanel = new KeymapPanel();
        tabs.addTab("Keymap", keymapPanel);

        snapshotBaseline();

        add(tabs, BorderLayout.CENTER);
        add(buttonBar(), BorderLayout.SOUTH);
        pack();
        setMinimumSize(new Dimension(480, 340));
        setLocationRelativeTo(owner);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                revertGraphics();
            }
        });
    }

    // ---- tabs ----

    private JPanel appearanceTab() {
        JPanel p = form();
        themeCombo = new JComboBox<>(ThemeManager.LABELS);
        themeCombo.setSelectedIndex(Math.max(0, indexOf(ThemeManager.IDS, startTheme)));
        // Live preview on change; persisted only on OK/Apply, reverted on Cancel.
        themeCombo.addActionListener(e -> previewTheme(selectedThemeId()));
        addRow(p, 0, "Theme:", themeCombo);
        addNote(p, 1, "Applies immediately.");

        backgroundCombo = new JComboBox<>();
        backgroundCombo.addItem(RANDOM_BACKGROUND);
        for (SkyPreset sky : SkyPreset.values()) {
            backgroundCombo.addItem(sky);
        }
        SkyPreset saved = SkyPreset.configuredDefault();
        backgroundCombo.setSelectedItem(saved != null ? saved : RANDOM_BACKGROUND);
        backgroundCombo.setToolTipText("Nebulae are StarMade's procedural sky, re-rolled each start");
        addRow(p, 2, "Default background:", backgroundCombo);
        addNote(p, 3, "What the viewport starts with; View > Background swaps it for the session.");
        return p;
    }

    /** StarMade's graphics presets, applied to how the viewport lights entities. */
    private JPanel graphicsTab() {
        JPanel p = form();
        presetCombo = new JComboBox<>(GraphicsSettings.Preset.values());
        presetCombo.addActionListener(e -> {
            if (syncingGraphics) {
                return;
            }
            GraphicsSettings.Preset preset = (GraphicsSettings.Preset) presetCombo.getSelectedItem();
            showGraphics(preset.apply(readGraphics()));
            previewGraphics();
        });
        addRow(p, 0, "Preset:", presetCombo);

        lightingCombo = new JComboBox<>(GraphicsSettings.Lighting.values());
        lightingCombo.setToolTipText("Off: flat textures. Basic: sun and ambient light. Full: adds the game's specular highlight.");
        addRow(p, 1, "Lighting:", lightingCombo);

        aoCombo = new JComboBox<>(GraphicsSettings.AmbientOcclusion.values());
        aoCombo.setToolTipText("Darkens block corners and creases. Changing it rebuilds the meshes.");
        addRow(p, 2, "Ambient occlusion:", aoCombo);

        shadowsCombo = new JComboBox<>(GraphicsSettings.Shadows.values());
        shadowsCombo.setToolTipText("Sun shadows cast by the blocks. Higher is sharper and softer-edged, and costs more GPU time.");
        addRow(p, 3, "Shadows:", shadowsCombo);

        ambientSlider = new JSlider(0, 100);
        addRow(p, 4, "Ambient light:", percentRow(ambientSlider));
        brightnessSlider = new JSlider(25, 200);
        addRow(p, 5, "Brightness:", percentRow(brightnessSlider));

        cameraLightCheck = new JCheckBox("Light follows the camera");
        cameraLightCheck.setToolTipText("On: lit from over your shoulder, whichever way you look. Off: a fixed sun overhead.");
        addRow(p, 6, "", cameraLightCheck);
        addNote(p, 7, "Previews in the viewport as you change it. Shadows need Basic or Full lighting.");

        showGraphics(committedGraphics);
        Runnable edited = () -> {
            if (!syncingGraphics) {
                syncingGraphics = true;
                presetCombo.setSelectedItem(readGraphics().preset());
                syncingGraphics = false;
                previewGraphics();
            }
        };
        lightingCombo.addActionListener(e -> edited.run());
        aoCombo.addActionListener(e -> edited.run());
        shadowsCombo.addActionListener(e -> edited.run());
        cameraLightCheck.addActionListener(e -> edited.run());
        ambientSlider.addChangeListener(e -> edited.run());
        brightnessSlider.addChangeListener(e -> edited.run());
        return p;
    }

    /** A slider with its value as a percentage beside it. */
    private static JPanel percentRow(JSlider slider) {
        JLabel value = new JLabel();
        value.setPreferredSize(new Dimension(44, value.getPreferredSize().height));
        Runnable show = () -> value.setText(slider.getValue() + "%");
        slider.addChangeListener(e -> show.run());
        show.run();
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.add(slider, BorderLayout.CENTER);
        row.add(value, BorderLayout.EAST);
        return row;
    }

    private GraphicsSettings readGraphics() {
        return new GraphicsSettings(
                (GraphicsSettings.Lighting) lightingCombo.getSelectedItem(),
                (GraphicsSettings.AmbientOcclusion) aoCombo.getSelectedItem(),
                (GraphicsSettings.Shadows) shadowsCombo.getSelectedItem(),
                cameraLightCheck.isSelected(), ambientSlider.getValue(), brightnessSlider.getValue());
    }

    private void showGraphics(GraphicsSettings g) {
        syncingGraphics = true;
        lightingCombo.setSelectedItem(g.lighting());
        aoCombo.setSelectedItem(g.ambientOcclusion());
        shadowsCombo.setSelectedItem(g.shadows());
        cameraLightCheck.setSelected(g.lightFollowsCamera());
        ambientSlider.setValue(g.ambientPercent());
        brightnessSlider.setValue(g.brightnessPercent());
        presetCombo.setSelectedItem(g.preset());
        syncingGraphics = false;
    }

    private void previewGraphics() {
        GraphicsSettings.set(readGraphics());
    }

    /** On Cancel, undo an unapplied live graphics preview. */
    private void revertGraphics() {
        GraphicsSettings.set(committedGraphics);
    }

    private JPanel layoutTab() {
        JPanel p = form();
        List<String> names = new ArrayList<>();
        names.add(BUILTIN_LAYOUT);
        names.addAll(LayoutPresets.names());
        layoutCombo = new JComboBox<>(names.toArray(new String[0]));
        String saved = props.getProperty("layout.default", "");
        layoutCombo.setSelectedItem(saved.isEmpty() ? BUILTIN_LAYOUT : saved);
        addRow(p, 0, "Default layout:", layoutCombo);

        JButton reset = new JButton("Reset to Default Layout");
        reset.addActionListener(e -> owner.resetLayout());
        addRow(p, 1, "", reset);
        addNote(p, 2, "Seeds the workspace on first start; afterwards your last-used layout reopens.");
        return p;
    }

    private JPanel starMadeTab() {
        JPanel p = form();
        homeField = new JTextField(props.getProperty("starmade.home", ""), 24);
        JButton browse = new JButton("Browse…");
        browse.addActionListener(e -> {
            File init = new File(homeField.getText());
            File chosen = StarMadeDirChooser.choose(this, init.isDirectory() ? init : null);
            if (chosen != null) {
                homeField.setText(chosen.getAbsolutePath());
            }
        });
        JPanel row = new JPanel(new BorderLayout(4, 0));
        row.add(homeField, BorderLayout.CENTER);
        row.add(browse, BorderLayout.EAST);
        addRow(p, 0, "StarMade folder:", row);
        addNote(p, 1, "Changing the install folder takes effect after a restart.");
        return p;
    }

    private JPanel performanceTab() {
        JPanel p = form();
        // Never saved: show what SMEdit is running with.
        int running = HeapSetting.parse(
                String.valueOf(Math.round(Runtime.getRuntime().maxMemory() / (double) (1L << 30))), HeapSetting.DEFAULT);
        heapSpinner = typedSpinner(new SpinnerNumberModel(HeapSetting.parse(props.getProperty(HeapSetting.PROP), running),
                HeapSetting.MIN, HeapSetting.max(), 1));
        addRow(p, 0, "Max heap (GB):", heapSpinner);

        textureCombo = new JComboBox<>(texturePacks());
        textureCombo.setSelectedItem(props.getProperty("texture", "Default"));
        addRow(p, 1, "Texture pack:", textureCombo);

        gpuCheck = new JCheckBox("Render on the discrete GPU",
                !"false".equalsIgnoreCase(props.getProperty("gpu.offload", "true")));
        addRow(p, 2, "", gpuCheck);

        // Like StarMade's G_RENDER_BACKEND: a request, tried once at startup;
        // Vulkan falls back to OpenGL if it can't start.
        rendererCombo = new JComboBox<>(Backend.values());
        rendererCombo.setSelectedItem(Backend.parse(
                props.getProperty(Backend.PROP)));
        addRow(p, 3, "Viewport renderer:", rendererCombo);
        addNote(p, 4, "These take effect after a restart.");
        return p;
    }

    private JPanel snappingTab() {
        JPanel p = form();
        rotateSnapSpinner = typedSpinner(new SpinnerNumberModel(
                Snapping.getRotate(), 1.0, 180.0, 1.0));
        addRow(p, 0, "Rotate step (°):", rotateSnapSpinner);
        rotateFineSpinner = typedSpinner(new SpinnerNumberModel(
                Snapping.getRotateFine(), 0.5, 90.0, 0.5));
        addRow(p, 1, "Fine rotate step (°):", rotateFineSpinner);
        moveFineCombo = new JComboBox<>(new String[]{"¼ block", "½ block"});
        moveFineCombo.setSelectedIndex(Snapping.getMoveFine() >= 0.5 ? 1 : 0);
        addRow(p, 2, "Fine move step:", moveFineCombo);
        addNote(p, 3, "<html>While dragging with the Move tool: Shift uses the fine step,<br>"
                + (KeyStrokes.isMacPlatform() ? "Ctrl or Cmd" : "Ctrl")
                + " turns snapping off. Entities move in whole blocks otherwise;<br>"
                + "block selections always move in whole blocks.</html>");
        return p;
    }

    // ---- buttons / commit ----

    private JPanel buttonBar() {
        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.LINE_AXIS));
        bar.setBorder(new EmptyBorder(8, 8, 8, 8));
        bar.add(Box.createHorizontalGlue());
        JButton ok = new JButton("OK");
        JButton cancel = new JButton("Cancel");
        JButton apply = new JButton("Apply");
        ok.addActionListener(e -> { commit(); dispose(); });
        apply.addActionListener(e -> commit());
        cancel.addActionListener(e -> { revertTheme(); revertGraphics(); dispose(); });
        bar.add(ok);
        bar.add(Box.createHorizontalStrut(6));
        bar.add(cancel);
        bar.add(Box.createHorizontalStrut(6));
        bar.add(apply);
        getRootPane().setDefaultButton(ok);
        return bar;
    }

    /** Writes every setting to the prefs, persists, and notes restart-only changes. */
    private void commit() {
        takeTyped(heapSpinner);
        takeTyped(rotateSnapSpinner);
        takeTyped(rotateFineSpinner);
        boolean restartNeeded =
                !homeField.getText().equals(baseHome)
                || !heapSpinner.getValue().toString().equals(baseHeap)
                || !String.valueOf(textureCombo.getSelectedItem()).equals(baseTexture)
                || gpuCheck.isSelected() != baseGpu
                || rendererCombo.getSelectedItem() != baseRenderer;

        props.setProperty("theme", selectedThemeId());
        committedGraphics = readGraphics();
        GraphicsSettings.set(committedGraphics);
        Object bg = backgroundCombo.getSelectedItem();
        String bgId = bg instanceof SkyPreset sky ? sky.id() : SkyPreset.RANDOM;
        if (!bgId.equals(props.getProperty(SkyPreset.PROP, SkyPreset.RANDOM)) && bg instanceof SkyPreset sky) {
            owner.getClient().setBackgroundPreset(sky); // a specific choice shows straight away
        }
        props.setProperty(SkyPreset.PROP, bgId);
        props.setProperty("layout.default",
                BUILTIN_LAYOUT.equals(layoutCombo.getSelectedItem()) ? "" : String.valueOf(layoutCombo.getSelectedItem()));
        props.setProperty("starmade.home", homeField.getText().trim());
        props.setProperty(HeapSetting.PROP, heapSpinner.getValue().toString());
        props.setProperty("texture", String.valueOf(textureCombo.getSelectedItem()));
        props.setProperty("gpu.offload", String.valueOf(gpuCheck.isSelected()));
        props.setProperty(Backend.PROP,
                String.valueOf(rendererCombo.getSelectedItem()).toLowerCase(Locale.ROOT));
        Snapping.set(((Number) rotateSnapSpinner.getValue()).doubleValue(),
                ((Number) rotateFineSpinner.getValue()).doubleValue(),
                MOVE_FINE_STEPS[Math.max(0, moveFineCombo.getSelectedIndex())]);
        Snapping.store(props);
        StarMadeLogic.saveProps();
        keymapPanel.commit(); // applies live; saves its own keys

        themeCommitted = true;
        snapshotBaseline();

        if (restartNeeded) {
            JOptionPane.showMessageDialog(this,
                    "Some changes (StarMade folder, heap, texture pack, GPU, renderer) take effect after restarting SMEdit.",
                    "Restart required", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /** Applies a theme live and re-tints the toolbar glyphs to the new foreground. */
    private void previewTheme(String id) {
        ThemeManager.applyLive(id);
        owner.refreshToolbarIcons();
    }

    /** On Cancel, undo an uncommitted live theme preview. */
    private void revertTheme() {
        if (!themeCommitted && !selectedThemeId().equals(startTheme)) {
            previewTheme(startTheme);
        }
    }

    // ---- helpers ----

    /** A spinner that keeps what was typed into it until {@link #takeTyped} reads it. */
    private static JSpinner typedSpinner(SpinnerNumberModel model) {
        JSpinner spinner = new JSpinner(model);
        // By default leaving the field silently puts the old value back when the typed one is out of range.
        ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField()
                .setFocusLostBehavior(JFormattedTextField.PERSIST);
        return spinner;
    }

    /** Takes the number typed into {@code spinner}, moved to the nearest one it allows. */
    private static void takeTyped(JSpinner spinner) {
        JFormattedTextField field = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
        try {
            spinner.commitEdit();
        } catch (ParseException e) {
            SpinnerNumberModel m = (SpinnerNumberModel) spinner.getModel();
            Number typed = NumberFormat.getInstance().parse(field.getText().trim(), new ParsePosition(0));
            if (typed != null) {
                double v = Math.min(Math.max(typed.doubleValue(), ((Number) m.getMinimum()).doubleValue()),
                        ((Number) m.getMaximum()).doubleValue());
                if (m.getValue() instanceof Integer) {
                    m.setValue((int) Math.round(v));
                } else {
                    m.setValue(v);
                }
            }
        }
        field.setValue(spinner.getValue());
    }

    private void snapshotBaseline() {
        baseHome = homeField != null ? homeField.getText() : props.getProperty("starmade.home", "");
        baseHeap = heapSpinner != null ? heapSpinner.getValue().toString() : props.getProperty(HeapSetting.PROP, "");
        baseTexture = textureCombo != null ? String.valueOf(textureCombo.getSelectedItem()) : props.getProperty("texture", "Default");
        baseGpu = gpuCheck != null ? gpuCheck.isSelected() : !"false".equalsIgnoreCase(props.getProperty("gpu.offload", "true"));
        baseRenderer = rendererCombo != null ? rendererCombo.getSelectedItem() : null;
    }

    private String selectedThemeId() {
        int i = themeCombo.getSelectedIndex();
        return ThemeManager.IDS[Math.max(0, i)];
    }

    private String[] texturePacks() {
        List<String> packs = new ArrayList<>();
        try {
            File dir = new File(StarMadeLogic.getInstance().getBaseDir(), "data/textures/block");
            File[] subs = dir.listFiles(File::isDirectory);
            if (subs != null) {
                for (File f : subs) {
                    packs.add(f.getName());
                }
            }
        } catch (RuntimeException ignored) {
            // base dir not set / not readable — fall back below
        }
        if (packs.isEmpty()) {
            packs.add("Default");
        }
        return packs.toArray(new String[0]);
    }

    private static JPanel form() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(new EmptyBorder(12, 12, 12, 12));
        return p;
    }

    private static void addRow(JPanel p, int row, String label, Component c) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(5, 5, 5, 5);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0;
        g.gridy = row;
        p.add(new JLabel(label), g);
        g.gridx = 1;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        p.add(c, g);
    }

    private static void addNote(JPanel p, int row, String text) {
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(2, 5, 2, 5);
        g.anchor = GridBagConstraints.WEST;
        g.gridx = 0;
        g.gridy = row;
        g.gridwidth = 2;
        JLabel note = new JLabel(text);
        note.setBorder(BorderFactory.createEmptyBorder(2, 0, 0, 0));
        note.setEnabled(false);
        p.add(note, g);
    }

    private static int indexOf(String[] arr, String v) {
        for (int i = 0; i < arr.length; i++) {
            if (arr[i].equals(v)) {
                return i;
            }
        }
        return -1;
    }
}
