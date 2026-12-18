/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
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
 **/
package smc.smedit.ui;

import java.awt.Point;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

import javax.swing.JMenu;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import smc.smedit.data.Blocks;
import smc.smedit.ship.logic.RailPose;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import org.kordamp.ikonli.feather.Feather;

import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.scene.Scene;
import smc.smedit.scene.SceneGroup;
import smc.smedit.scene.SceneLogic;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ui.act.file.SaveFormatDialog;
import smc.smedit.ui.act.file.SceneIO;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.ui.logic.ShipTreeLogic;
import smc.smedit.ui.tool.DockPick;

/**
 * Blender-style outliner for the live {@link SceneModel}. Lists the scene's
 * objects (optionally under group folders), each with an eye toggle, an active
 * indicator and a "⋮" action menu (rename, move to group, dock, export, delete).
 * A header toolbar imports a blueprint as a new object and opens/saves the whole
 * {@code .smedit} scene.
 *
 * <p>Clicking an object activates it: its grid becomes the editable document and
 * the viewport re-frames on it, while every other visible object renders around it
 * as context (see {@code LWJGLRenderPanel.updateTiles}).
 */
@SuppressWarnings("serial")
public class ScenePanel extends JPanel implements SceneModel.Listener {

    private static final int ICON = 15;

    private final RenderFrame mFrame;
    private final JPanel mList = new JPanel();
    /** The active object's dock: where it sits, turret/rotator angles, Undock. */
    private final JPanel mDock = new JPanel();
    /** What {@link #mDock} shows (object + its dock), so value edits don't rebuild it under the cursor. */
    private String mDockKey;

    public ScenePanel(RenderFrame frame) {
        super(new BorderLayout(0, 6));
        this.mFrame = frame;
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        setMinimumSize(new Dimension(160, 0));

        add(buildHeader(), BorderLayout.NORTH);

        mList.setLayout(new BoxLayout(mList, BoxLayout.Y_AXIS));
        JPanel listHost = new JPanel(new BorderLayout());
        listHost.add(mList, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(listHost,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);

        mDock.setLayout(new BoxLayout(mDock, BoxLayout.Y_AXIS));
        add(mDock, BorderLayout.SOUTH);

        model().addListener(this);
        DockPick.get().addListener(() -> SwingUtilities.invokeLater(() -> {
            mDockKey = null;
            rebuildDock();
        }));
        // A freshly loaded model may create/replace the active object.
        StarMadeLogic.getInstance().addPropertyChangeListener("model", ev ->
                SwingUtilities.invokeLater(this::rebuild));
        rebuild();
    }

    // ---- header toolbar ----

    private JPanel buildHeader() {
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.add(sectionLabel("Scene"));

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        bar.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.add(textButton("Import", "Import a blueprint as a new object", e -> importBlueprint()));
        bar.add(textButton("Group", "New empty group", e -> newGroup()));
        bar.add(textButton("Ungroup", "Ungroup objects", e -> unGroup()));
        bar.add(textButton("Open", "Open a .smedit scene", e -> SceneIO.open(mFrame)));
        bar.add(textButton("Save", "Save the scene as .smedit", e -> SceneIO.save(mFrame)));
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, bar.getPreferredSize().height));
        header.add(bar);
        return header;
    }

    // ---- row list ----

    private void rebuild() {
        mList.removeAll();
        Scene scene = model().getScene();
        if (scene == null || scene.getObjects().isEmpty()) {
            JLabel empty = new JLabel("No objects. Open a blueprint or Import one.");
            empty.setForeground(muted());
            empty.setBorder(BorderFactory.createEmptyBorder(8, 2, 8, 2));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            mList.add(empty);
        } else {
            for (SceneGroup g : scene.getGroups()) {
                mList.add(new GroupRow(g));
                mList.add(Box.createVerticalStrut(3));
                for (SceneObject o : model().objectsInGroup(g)) {
                    mList.add(new ObjectRow(o, true));
                    mList.add(Box.createVerticalStrut(4));
                }
            }
            for (SceneObject o : model().ungroupedObjects()) {
                mList.add(new ObjectRow(o, false));
                mList.add(Box.createVerticalStrut(4));
            }
        }
        mList.revalidate();
        mList.repaint();
        rebuildDock();
    }

    // ---- dock section ----

    private void rebuildDock() {
        SceneObject o = model().getActiveObject();
        SceneObject parent = o == null ? null : model().getScene().objectById(o.getDockParentId());
        String key = o == null ? null : o.getId() + "|" + (parent == null ? "" : parent.getId()) + "|"
                + o.getAttachedName() + "|" + DockPick.get().isPicking()
                + "|" + model().getDockRevision();
        if (Objects.equals(key, mDockKey)) {
            return;
        }
        mDockKey = key;
        mDock.removeAll();
        if (o != null) {
            mDock.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, hairline()),
                    BorderFactory.createEmptyBorder(6, 0, 0, 0)));
            mDock.add(sectionLabel("Dock"));
            RailPose.Dock d = model().railDock(o);
            if (parent == null) {
                JLabel free = new JLabel("Not docked");
                free.setForeground(muted());
                mDock.add(line(free));
            } else if (d == null) {
                mDock.add(line(new JLabel("Docked to " + parent.getName())));
            } else {
                mDock.add(line(new JLabel("On " + blockName(d.rail().type()) + " of " + parent.getName())));
                JLabel at = new JLabel("Rail at " + d.rail().pos().x + ", " + d.rail().pos().y + ", "
                        + d.rail().pos().z + " · docker " + blockName(d.docker().type()));
                at.setForeground(muted());
                mDock.add(line(at));
                if (d.onTurretAxis()) {
                    JSpinner turret = degrees(Math.round(d.turretDegrees() * 10) / 10.0, -180, 180,
                            "Turret aim about the rail's axis (saved with the blueprint; AI turrets re-aim in game)");
                    turret.addChangeListener(e ->
                            model().setTurretDegrees(o, ((Number) turret.getValue()).doubleValue()));
                    mDock.add(field("Turret angle", turret));
                }
                if (d.onRotator()) {
                    Float current = model().rotatorDegrees(o);
                    boolean cw = d.rail().type() == Blocks.RAIL_ROTATOR_CLOCK_WISE.getId();
                    JSpinner rot = degrees(current != null ? current : 90, 0, 360, current != null
                            ? "Angle the rotator turns to, from the display module beside it"
                            : "No display module beside the rotator: the game turns 90°. Setting an angle places one.");
                    rot.addChangeListener(e -> {
                        try {
                            model().setRotatorDegrees(o, ((Number) rot.getValue()).floatValue());
                        } catch (IOException ex) {
                            error("Could not set the rotator angle", ex);
                        }
                    });
                    mDock.add(field("Rotator angle " + (cw ? "↻" : "↺"), rot));
                }
            }
            boolean picking = DockPick.get().isPicking();
            JButton dock = textButton(picking ? "Cancel docking" : d == null ? "Dock to rail…" : "Move to rail…",
                    picking ? "Stop picking a rail (Esc)"
                            : "Click a highlighted rail in the viewport to dock on it. With the Move tool you can "
                            + "also drag a docked object from rail to rail.",
                    e -> toggleDockPick(o));
            JPanel buttons = line(dock);
            buttons.add(textButton("Dock blueprint here…",
                    "Pick a blueprint, then click one of this object's highlighted rails to dock it there",
                    e -> dockBlueprintOnto(o)));
            if (parent != null) {
                buttons.add(textButton("Undock", "Leave the rail; the object stays where it is", e ->
                        model().setDockParent(o, null)));
            }
            mDock.add(buttons);
        } else {
            mDock.setBorder(null);
        }
        mDock.revalidate();
        mDock.repaint();
    }

    private void toggleDockPick(SceneObject o) {
        if (mFrame.getClient() == null) {
            return;
        }
        if (DockPick.get().isPicking()) {
            DockPick.get().cancel(mFrame.getClient());
        } else {
            DockPick.get().start(o, mFrame.getClient());
        }
    }

    private static JSpinner degrees(double value, double min, double max, String tip) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(Math.max(min, Math.min(max, value)), min, max, 5.0));
        s.setToolTipText(tip);
        return s;
    }

    private static JPanel field(String label, JComponent c) {
        JPanel p = line(new JLabel(label));
        p.add(c);
        return p;
    }

    private static JPanel line(JComponent c) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(c);
        return p;
    }

    private static String blockName(short id) {
        Blocks b = Blocks.fromId(id);
        if (b == Blocks.EMPTY_SPACE) {
            return "block " + id;
        }
        String n = b.name().replace('_', ' ').toLowerCase();
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    @Override
    public void sceneChanged() {
        SwingUtilities.invokeLater(() -> {
            rebuild();
            refreshViewport();
        });
    }

    // ---- one object row ----

    private final class ObjectRow extends JPanel {
        ObjectRow(SceneObject o, boolean grouped) {
            super(new BorderLayout(9, 0));
            boolean active = model().isActive(o);
            setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(active ? accent() : hairline()),
                    BorderFactory.createEmptyBorder(6, grouped ? 18 : 8, 6, 8)));
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, getPreferredSize().height + 16));

            JButton eye = flatIcon(o.isVisible() ? Feather.EYE : Feather.EYE_OFF,
                    o.isVisible() ? "Hide object" : "Show object");
            eye.addActionListener(e -> model().setVisible(o, !o.isVisible()));

            JPanel west = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
            west.setOpaque(false);
            west.add(eye);
            west.add(new Bullet(active));
            add(west, BorderLayout.WEST);

            JLabel name = new JLabel(o.getName());
            if (active) {
                name.setFont(name.getFont().deriveFont(Font.BOLD));
            }
            if (!o.isVisible()) {
                name.setForeground(muted());
            }
            add(name, BorderLayout.CENTER);

            JButton menu = textButton("⋮", "Object actions", null);
            menu.addActionListener(e -> objectMenu(o).show(menu, 0, menu.getHeight()));
            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            east.setOpaque(false);
            east.add(menu);
            add(east, BorderLayout.EAST);

            MouseAdapter click = new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return; // right-click is the menu (below)
                    }
                    if (e.getClickCount() == 2) {
                        renameObject(o);
                    } else {
                        activate(o);
                    }
                }

                // The popup trigger is the press on macOS / Linux and the release on Windows.
                @Override
                public void mousePressed(MouseEvent e) {
                    maybeShowContextMenu(o, e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    maybeShowContextMenu(o, e);
                }
            };
            addMouseListener(click);
            name.addMouseListener(click);
        }
    }

    /**
     * Right-clicking a row is right-clicking that entity in the viewport: it becomes the edit
     * target, and the menu offers the viewport menu's entity-level items (selection edits,
     * Operations) after the row's own actions. The block-specific items need a block under the
     * cursor, so they stay in the viewport.
     */
    private void maybeShowContextMenu(SceneObject o, MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        // Activating rebuilds the rows, so anchor the menu to the panel rather than the row.
        Point at = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), this);
        activate(o);
        JPopupMenu m = objectMenu(o);
        BlockInfoPanel.addEntityItems(m);
        m.show(this, at.x, at.y);
    }

    private JPopupMenu objectMenu(SceneObject o) {
        JPopupMenu m = new JPopupMenu();
        m.add(item("Activate", () -> activate(o)));
        m.add(item("Rename…", () -> renameObject(o)));

        JPopupMenu.Separator sep = new JPopupMenu.Separator();
        m.add(sep);

        // Move to group
        JMenu group = new JMenu("Move to group");
        group.add(item("(none)", () -> model().setObjectGroup(o, null)));
        for (SceneGroup g : model().getScene().getGroups()) {
            group.add(item(g.getName(), () -> model().setObjectGroup(o, g)));
        }
        group.addSeparator();
        group.add(item("New group…", () -> {
            SceneGroup g = promptNewGroup();
            if (g != null) {
                model().setObjectGroup(o, g);
            }
        }));
        m.add(group);

        m.add(item("Dock to rail…", () -> {
            activate(o);
            toggleDockPick(o);
        }));
        m.add(item("Dock blueprint here…", () -> dockBlueprintOnto(o)));
        if (o.getDockParentId() != null) {
            m.add(item("Undock", () -> model().setDockParent(o, null)));
        }

        m.addSeparator();
        m.add(item("Export…", () -> exportObject(o)));
        m.add(item("Delete", () -> deleteObject(o)));
        return m;
    }

    // ---- one group header row ----

    private final class GroupRow extends JPanel {
        GroupRow(SceneGroup g) {
            super(new BorderLayout(9, 0));
            setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
            setAlignmentX(Component.LEFT_ALIGNMENT);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, getPreferredSize().height + 14));

            JLabel name = new JLabel(g.getName().toUpperCase());
            name.setForeground(muted());
            name.setFont(name.getFont().deriveFont(Font.BOLD, name.getFont().getSize() - 1f));
            add(name, BorderLayout.CENTER);

            JButton menu = textButton("⋮", "Group actions", null);
            menu.addActionListener(e -> {
                JPopupMenu m = new JPopupMenu();
                m.add(item("Rename…", () -> {
                    String n = JOptionPane.showInputDialog(ScenePanel.this, "Group name:", g.getName());
                    model().renameGroup(g, n);
                }));
                m.add(item("Remove group", () -> model().removeGroup(g)));
                m.show(menu, 0, menu.getHeight());
            });
            JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            east.setOpaque(false);
            east.add(menu);
            add(east, BorderLayout.EAST);
        }
    }

    // ---- actions ----

    private void activate(SceneObject o) {
        if (o == model().getActiveObject()) {
            return; // already the document: keep its undo history
        }
        model().setActive(o);
        if (mFrame.getClient() != null && mFrame.getClient().getUndoer() != null) {
            mFrame.getClient().getUndoer().clear();
        }
    }

    private void renameObject(SceneObject o) {
        String n = JOptionPane.showInputDialog(this, "Object name:", o.getName());
        model().renameObject(o, n);
    }

    private void deleteObject(SceneObject o) {
        int r = JOptionPane.showConfirmDialog(this, "Remove \"" + o.getName() + "\" from the scene?",
                "Delete object", JOptionPane.OK_CANCEL_OPTION);
        if (r == JOptionPane.OK_OPTION) {
            model().removeObject(o);
        }
    }

    private void newGroup() {
        promptNewGroup();
    }

    /**
     * Dissolves a group, leaving its objects in the scene (ungrouped). Targets the
     * group holding the active object; if that object isn't grouped, ungroups the
     * scene's only group, or asks which one when there are several. Removing a single
     * object from a group is done from the object's own menu (Move to group → none).
     */
    private void unGroup() {
        List<SceneGroup> groups = model().getScene().getGroups();
        if (groups.isEmpty()) {
            JOptionPane.showMessageDialog(this, "There are no groups to ungroup.",
                    "Ungroup", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        SceneObject active = model().getActiveObject();
        SceneGroup target = active != null ? model().groupOf(active) : null;
        if (target == null) {
            target = groups.size() == 1 ? groups.get(0) : chooseGroup("Ungroup which group?");
        }
        if (target != null) {
            model().removeGroup(target);
        }
    }

    /** Prompts the user to pick one of the scene's groups; {@code null} if cancelled. */
    private SceneGroup chooseGroup(String prompt) {
        List<SceneGroup> groups = model().getScene().getGroups();
        String[] names = new String[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            names[i] = groups.get(i).getName();
        }
        String chosen = (String) JOptionPane.showInputDialog(this, prompt, "Ungroup",
                JOptionPane.QUESTION_MESSAGE, null, names, names[0]);
        if (chosen == null) {
            return null;
        }
        for (SceneGroup g : groups) {
            if (chosen.equals(g.getName())) {
                return g;
            }
        }
        return null;
    }

    private SceneGroup promptNewGroup() {
        String n = JOptionPane.showInputDialog(this, "Group name:", "");
        if (n == null) {
            return null;
        }
        return model().newGroup(n);
    }

    private void importBlueprint() {
        ShipChooser chooser = new ShipChooser(mFrame);
        chooser.setVisible(true);
        final ShipSpec spec = chooser.getSelected();
        if (spec == null) {
            return;
        }
        mFrame.loadInBackground("Importing " + spec.getName() + "…", new IRunnableWithProgress() {
            @Override
            public void run(IPluginCallback cb) {
                SparseMatrix<Block> grid = ShipTreeLogic.loadShip(spec, cb);
                SwingUtilities.invokeLater(() -> {
                    if (grid == null) {
                        error("Could not load " + spec.getName(), new IOException("see the log"));
                        return;
                    }
                    // Keep its type (station, planet...), as opening it would.
                    model().importObject(spec.getName(), grid, spec.getKind(), spec);
                });
            }
        });
    }

    /**
     * Loads a blueprint the user picks (with anything docked to it) as a new object, then has them
     * click one of {@code parent}'s free rails to dock it. Cancelling removes it again.
     */
    private void dockBlueprintOnto(SceneObject parent) {
        if (mFrame.getClient() == null) {
            return;
        }
        if (!model().hasFreeRails(parent)) {
            JOptionPane.showMessageDialog(this, "\"" + parent.getName() + "\" has no free rails to dock on.\n"
                    + "A rail needs an empty cell in front of it.", "Dock", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        ShipChooser chooser = new ShipChooser(mFrame);
        chooser.setVisible(true);
        final ShipSpec spec = chooser.getSelected();
        if (spec == null) {
            return;
        }
        mFrame.loadInBackground("Loading " + spec.getName() + "…", new IRunnableWithProgress() {
            @Override
            public void run(IPluginCallback cb) {
                SparseMatrix<Block> grid = ShipTreeLogic.loadShip(spec, cb);
                SwingUtilities.invokeLater(() -> {
                    if (grid == null) {
                        error("Could not load " + spec.getName(), new IOException("see the log"));
                        return;
                    }
                    SceneObject o = model().importForDocking(spec.getName(), grid, spec.getKind(), spec);
                    DockPick.get().start(o, mFrame.getClient(), parent,
                            () -> model().discardImport(o));
                });
            }
        });
    }

    private void exportObject(SceneObject o) {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("Export \"" + o.getName() + "\" as a blueprint (choose parent folder)");
        String dir = StarMadeLogic.getProps().getProperty("open.scene.dir", "");
        if (!dir.isEmpty()) {
            fc.setCurrentDirectory(new File(dir));
        }
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final SaveFormatDialog.Choice format = SaveFormatDialog.ask(this, "\"" + o.getName() + "\"",
                SceneLogic.treeGrids(model().getScene(), o), -1);
        if (format == null) {
            return;
        }
        final File parent = fc.getSelectedFile();
        final File target = new File(parent, safeName(o.getName()));
        mFrame.loadInBackground("Exporting " + o.getName() + "…", new IRunnableWithProgress() {
            @Override
            public void run(IPluginCallback cb) {
                try {
                    target.mkdirs();
                    SceneLogic.writeObjectAsBlueprint(model().getScene(), o, target, format.version(), format.strip());
                } catch (Exception ex) {
                    error("Could not export object", ex);
                }
            }
        });
    }

    // ---- helpers ----

    private static SceneModel model() {
        return StarMadeLogic.getInstance().getSceneModel();
    }

    private void refreshViewport() {
        if (mFrame.getClient() != null) {
            mFrame.getClient().updateTiles();
        }
    }

    private void error(String msg, Throwable ex) {
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                msg + ":\n" + ex.getMessage(), "Scene", JOptionPane.ERROR_MESSAGE));
    }

    private static String safeName(String name) {
        String s = name == null ? "" : name.trim();
        s = s.replaceAll("[\\\\/:*?\"<>|]", "_");
        return s.isEmpty() ? "Object" : s;
    }

    private JMenuItem item(String text, Runnable action) {
        JMenuItem mi = new JMenuItem(text);
        mi.addActionListener(e -> action.run());
        return mi;
    }

    private JButton textButton(String text, String tip, ActionListener onClick) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.setMargin(new Insets(2, 6, 2, 6));
        b.putClientProperty("JButton.buttonType", "toolBarButton");
        if (onClick != null) {
            b.addActionListener(onClick);
        }
        return b;
    }

    private JButton flatIcon(Feather glyph, String tip) {
        JButton b = new JButton(ThemedIcon.of(glyph, ICON));
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.setMargin(new Insets(2, 4, 2, 4));
        b.putClientProperty("JButton.buttonType", "toolBarButton");
        return b;
    }

    /** A small filled/hollow dot marking the active object. */
    private static final class Bullet extends JComponent {
        private final boolean filled;

        Bullet(boolean filled) {
            this.filled = filled;
            setPreferredSize(new Dimension(10, 10));
            setToolTipText(filled ? "Active object" : null);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(filled ? accent() : hairline());
            if (filled) {
                g2.fillOval(1, 1, 8, 8);
            } else {
                g2.drawOval(1, 1, 8, 8);
            }
            g2.dispose();
        }
    }


    private static Color accent() {
        Color c = UIManager.getColor("Component.focusColor");
        if (c == null) {
            c = UIManager.getColor("Component.accentColor");
        }
        return c != null ? c : new Color(0x4A, 0x90, 0xD9);
    }

    private static Color muted() {
        Color c = UIManager.getColor("Label.disabledForeground");
        return c != null ? c : new Color(0x88, 0x8D, 0x98);
    }

    private static Color hairline() {
        Color c = UIManager.getColor("Component.borderColor");
        return c != null ? c : new Color(0x3A, 0x3D, 0x41);
    }

    private static JLabel sectionLabel(String text) {
        JLabel l = new JLabel(text.toUpperCase());
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setForeground(muted());
        l.setFont(l.getFont().deriveFont(l.getFont().getSize() - 1f));
        l.setBorder(BorderFactory.createEmptyBorder(2, 1, 4, 0));
        l.setHorizontalAlignment(SwingConstants.LEFT);
        return l;
    }
}
