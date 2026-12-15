package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableModel;

import smc.smedit.data.BlockGroups;
import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.logic.ConnectionLogic;
import smc.smedit.ship.logic.RailPose;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.WeaponLogic;
import smc.smedit.ship.logic.ConnectionLogic.Link;
import smc.smedit.ui.display.DisplayEditorDialog;
import smc.smedit.ui.display.DisplayPreview;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.vecmath.Point3i;

/**
 * The Inspector's per-block section, for the block in focus (the one picked in the selection
 * table, or the only one selected): its connections — what it controls and what controls it, with
 * linking and unlinking like C / V in game — and, for a display module, its text, edited in the
 * same kind of editor the game has.
 */
@SuppressWarnings("serial")
final class BlockDetailsPanel extends JPanel {

    private static final Pattern SET_VAR = Pattern.compile("\\[set:([A-Za-z_]\\w*)=", Pattern.CASE_INSENSITIVE);

    private final Supplier<RenderPanel> mRenderer;
    private final JLabel mTitle = new JLabel();
    private final JTabbedPane mTabs = new JTabbedPane();

    private final LinkTable mControls = new LinkTable(true);
    private final LinkTable mControlledBy = new LinkTable(false);
    private final JLabel mControlsLabel = section("Controls");
    private final JLabel mControlledByLabel = section("Controlled by");
    private final JButton mLink = new JButton("Link selection");
    private final JButton mUnlink = new JButton("Unlink");
    private final JButton mSelectLinked = new JButton("Select linked");

    private final DisplayPreview mPreview = new DisplayPreview();
    private final JLabel mDisplayNote = new JLabel();
    private final JButton mEditText = new JButton("Edit text…");
    private final JButton mClearText = new JButton("Clear");
    private final JButton mGoToRotator = new JButton("Go to rotator");
    /** The rotator block the focused display module sets the angle of, or null. */
    private Point3i mDrivenRotator;

    private final JPanel mRail = new JPanel();
    /** What {@link #mRail} shows, so angle edits don't rebuild it under the cursor. */
    private String mRailKey;

    private final JPanel mWeapon = new JPanel();
    /** Set while the Weapon tab's pickers are being filled, so that doesn't count as a pick. */
    private boolean mFillingWeapon;

    private Point3i mFocus;

    /** One inspector tab: its title and its page. */
    private record Tab(String title, Component page) {
    }

    private final Component mConnectionsPage;
    private final Component mDisplayPage;
    private final Component mRailPage;
    private final Component mWeaponPage;
    /** The Rail tab's title (counts what's docked on a rail). */
    private String mRailTitle = "Rail";
    /** Holds {@link #mTabs}, or {@link #mNoDetails} when nothing applies to the block in focus. */
    private final JPanel mCenter = new JPanel(new BorderLayout());
    private final JLabel mNoDetails = new JLabel();
    /** The page the user last picked, kept across blocks that have it; null until they pick one. */
    private Component mPreferredPage;
    /** Set while the tabs are being rebuilt, so that doesn't count as the user picking one. */
    private boolean mRebuildingTabs;

    BlockDetailsPanel(Supplier<RenderPanel> renderer) {
        super(new BorderLayout(0, 6));
        mRenderer = renderer;
        setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        mTitle.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        add(mTitle, BorderLayout.NORTH);

        mConnectionsPage = buildConnections();
        mDisplayPage = buildDisplay();
        mRail.setLayout(new BoxLayout(mRail, BoxLayout.Y_AXIS));
        mRail.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JPanel railHost = new JPanel(new BorderLayout());
        railHost.add(mRail, BorderLayout.NORTH);
        mRailPage = new JScrollPane(railHost);
        mWeapon.setLayout(new BoxLayout(mWeapon, BoxLayout.Y_AXIS));
        mWeapon.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        JPanel weaponHost = new JPanel(new BorderLayout());
        weaponHost.add(mWeapon, BorderLayout.NORTH);
        mWeaponPage = new JScrollPane(weaponHost);
        mTabs.addChangeListener(e -> {
            if (!mRebuildingTabs && mTabs.getSelectedComponent() != null) {
                mPreferredPage = mTabs.getSelectedComponent();
            }
        });
        mNoDetails.setForeground(muted());
        mNoDetails.setVerticalAlignment(JLabel.TOP);
        mNoDetails.setBorder(BorderFactory.createEmptyBorder(4, 1, 0, 0));
        add(mCenter, BorderLayout.CENTER);
        setMinimumSize(new Dimension(150, 120));
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        if (scene != null) {
            scene.addListener(() -> SwingUtilities.invokeLater(this::refresh));
        }
        refresh();
    }

    /** Shows {@code p}'s details, or a hint when null. */
    void setFocus(Point3i p) {
        mFocus = p;
        refresh();
    }

    Point3i getFocus() {
        return mFocus;
    }

    // ------------------------------------------------------------------ connections

    private JPanel buildConnections() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        mLink.setToolTipText("<html>Make this block control every other selected block<br>(like C on this block, then V on each in game)</html>");
        mUnlink.setToolTipText("Remove the links picked in the lists below");
        mSelectLinked.setToolTipText("Add every block linked to this one to the selection");
        mLink.addActionListener(e -> linkSelection());
        mUnlink.addActionListener(e -> unlinkPicked());
        mSelectLinked.addActionListener(e -> selectLinked());
        buttons.add(mLink);
        buttons.add(mUnlink);
        buttons.add(mSelectLinked);
        buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
        buttons.setMaximumSize(new Dimension(Integer.MAX_VALUE, buttons.getPreferredSize().height));
        p.add(buttons);

        p.add(mControlsLabel);
        p.add(mControls.scroll());
        p.add(mControlledByLabel);
        p.add(mControlledBy.scroll());
        mControls.table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        mControlledBy.table.getSelectionModel().addListSelectionListener(e -> updateButtons());
        return p;
    }

    private void linkSelection() {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (mFocus == null || grid == null) {
            return;
        }
        List<Point3i> targets = new ArrayList<>();
        for (Point3i p : StarMadeLogic.getInstance().getSelection().getSelected()) {
            if (!p.equals(mFocus) && grid.get(p) != null) {
                targets.add(p);
            }
        }
        if (targets.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Select the blocks this one should control as well "
                    + "(Shift-click them), then press Link selection.", "Link selection", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Block from = grid.get(mFocus);
        List<String> unusual = new ArrayList<>();
        for (Point3i t : targets) {
            if (!usualLink(from.getBlockID(), grid.get(t).getBlockID())) {
                unusual.add(name(grid.get(t).getBlockID()));
            }
        }
        if (!unusual.isEmpty()) {
            int ok = JOptionPane.showConfirmDialog(this, "<html>" + name(from.getBlockID())
                    + " doesn't normally control:<br><b>" + String.join(", ", new TreeSet<>(unusual))
                    + "</b><br><br>The game may ignore these links. Link anyway?</html>",
                    "Link selection", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.OK_OPTION) {
                return;
            }
        }
        checkpoint(grid);
        Logic logic = PluginUtils.getLogic(StarMadeLogic.getInstance(), grid, true);
        for (Point3i t : targets) {
            ConnectionLogic.connect(logic, grid, mFocus, t);
        }
        edited();
    }

    private void unlinkPicked() {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        List<Link> picked = new ArrayList<>(mControls.picked());
        picked.addAll(mControlledBy.picked());
        if (mFocus == null || grid == null || picked.isEmpty()) {
            return;
        }
        checkpoint(grid);
        Logic logic = PluginUtils.getLogic(StarMadeLogic.getInstance(), grid, false);
        for (Link l : picked) {
            ConnectionLogic.disconnect(logic, l.controller(), l.controlled());
        }
        edited();
    }

    private void selectLinked() {
        if (mFocus == null) {
            return;
        }
        Set<Point3i> cells = new LinkedHashSet<>();
        for (Link l : mControls.links) {
            cells.add(l.controlled());
        }
        for (Link l : mControlledBy.links) {
            cells.add(l.controller());
        }
        StarMadeLogic.getInstance().getSelection().addAll(cells);
    }

    /**
     * False only for the one mix-up the config tells us about: a computer linked to another
     * computer's modules (a cannon computer to missile tubes). Computer-to-computer (slaving,
     * effects) and anything logic, activation, rail or display is left to the game.
     */
    private static boolean usualLink(short controller, short controlled) {
        short[] modules = BlockGroups.CONTROLLING.get(controller);
        if (modules == null) {
            return true;
        }
        for (short m : modules) {
            if (m == controlled) {
                return true;
            }
        }
        for (short[] others : BlockGroups.CONTROLLING.values()) {
            for (short m : others) {
                if (m == controlled) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ display

    private JPanel buildDisplay() {
        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        mDisplayNote.setForeground(muted());
        p.add(mDisplayNote, BorderLayout.NORTH);
        mPreview.setPreferredSize(new Dimension(200, 110));
        mPreview.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && mEditText.isEnabled()) {
                    editText();
                }
            }
        });
        p.add(mPreview, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        mEditText.setToolTipText("Open the display editor (or double-click the preview)");
        mEditText.addActionListener(e -> editText());
        mClearText.setToolTipText("Remove this display's text");
        mClearText.addActionListener(e -> saveText(""));
        mGoToRotator.setToolTipText("Select the rotator rail this display sets the angle of");
        mGoToRotator.addActionListener(e -> {
            if (mDrivenRotator != null) {
                follow(mDrivenRotator);
            }
        });
        mGoToRotator.setVisible(false);
        buttons.add(mEditText);
        buttons.add(mClearText);
        buttons.add(mGoToRotator);
        p.add(buttons, BorderLayout.SOUTH);
        return p;
    }

    private void editText() {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        BlueprintMeta meta = grid == null ? null : PluginUtils.getMeta(StarMadeLogic.getInstance(), grid);
        if (mFocus == null || meta == null || !meta.canSetText()) {
            return;
        }
        Map<Point3i, String> all = meta.getText(grid);
        Set<String> variables = new TreeSet<>();
        for (String t : all.values()) {
            Matcher m = SET_VAR.matcher(t);
            while (m.find()) {
                variables.add(m.group(1).toLowerCase());
            }
        }
        DisplayEditorDialog dlg = new DisplayEditorDialog(SwingUtilities.getWindowAncestor(this),
                name(grid.get(mFocus).getBlockID()) + " at " + pos(mFocus), all.getOrDefault(mFocus, ""), variables);
        String text = dlg.showDialog();
        if (text != null && !text.equals(all.getOrDefault(mFocus, ""))) {
            saveText(text);
        }
    }

    private void saveText(String text) {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        BlueprintMeta meta = grid == null ? null : PluginUtils.getMeta(StarMadeLogic.getInstance(), grid);
        if (mFocus == null || meta == null) {
            return;
        }
        checkpoint(grid);
        try {
            meta.putText(Map.of(mFocus, text), grid);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Display text", JOptionPane.ERROR_MESSAGE);
        }
        edited();
    }

    // ------------------------------------------------------------------ refresh

    void refresh() {
        StarMade sm = StarMadeLogic.getInstance();
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        Block b = grid == null || mFocus == null ? null : grid.get(mFocus);
        if (b == null) {
            mTitle.setText("<html><span style='color:" + hex(muted()) + "'>"
                    + "Pick a row above (or select one block) to see its connections and display.</span></html>");
            mControls.show(List.of(), grid);
            mControlledBy.show(List.of(), grid);
            mControlsLabel.setText("CONTROLS");
            mControlledByLabel.setText("CONTROLLED BY");
            mLink.setEnabled(false);
            mUnlink.setEnabled(false);
            mSelectLinked.setEnabled(false);
            showDisplay(null, null, null);
            showRail(null, null);
            showWeapon(null, grid);
            setTabs(List.of(), "");
            return;
        }
        mTitle.setText("<html><b>" + name(b.getBlockID()) + "</b> <span style='color:" + hex(muted()) + "'>"
                + pos(mFocus) + "</span></html>");

        Logic logic = PluginUtils.getLogic(sm, grid, false);
        List<Link> out = ConnectionLogic.controlledBy(logic, mFocus);
        List<Link> in = ConnectionLogic.controllersOf(logic, mFocus);
        mControls.show(out, grid);
        mControlledBy.show(in, grid);
        mControlsLabel.setText("CONTROLS (" + out.size() + ")");
        mControlledByLabel.setText("CONTROLLED BY (" + in.size() + ")");
        mLink.setEnabled(true);
        mSelectLinked.setEnabled(!out.isEmpty() || !in.isEmpty());
        updateButtons();

        boolean display = showDisplay(b, grid, PluginUtils.getMeta(sm, grid));
        boolean rail = showRail(b, PluginUtils.owner(sm, grid));
        boolean weapon = showWeapon(b, grid);

        // Only the tabs that mean something for this block: the block's own settings first, then
        // its links (for blocks that can be linked, or that already are).
        List<Tab> tabs = new ArrayList<>();
        if (weapon) {
            tabs.add(new Tab("Weapon", mWeaponPage));
        }
        if (rail) {
            tabs.add(new Tab(mRailTitle, mRailPage));
        }
        if (display) {
            tabs.add(new Tab("Display", mDisplayPage));
        }
        if (!out.isEmpty() || !in.isEmpty() || linkable(b.getBlockID())) {
            tabs.add(new Tab("Connections (" + (out.size() + in.size()) + ")", mConnectionsPage));
        }
        setTabs(tabs, "No settings or links for this block.");
    }

    /**
     * Shows {@code tabs} (keeping the page the user last picked, when it's among them), or
     * {@code empty} in place of the tabs when there are none.
     */
    private void setTabs(List<Tab> tabs, String empty) {
        boolean same = tabs.size() == mTabs.getTabCount();
        for (int i = 0; same && i < tabs.size(); i++) {
            same = mTabs.getComponentAt(i) == tabs.get(i).page();
        }
        if (same) {
            for (int i = 0; i < tabs.size(); i++) {
                mTabs.setTitleAt(i, tabs.get(i).title());
            }
        } else {
            mRebuildingTabs = true;
            try {
                mTabs.removeAll();
                for (Tab t : tabs) {
                    mTabs.addTab(t.title(), t.page());
                }
                int pick = mPreferredPage == null ? -1 : mTabs.indexOfComponent(mPreferredPage);
                if (pick >= 0) {
                    mTabs.setSelectedIndex(pick);
                }
            } finally {
                mRebuildingTabs = false;
            }
        }
        Component show = tabs.isEmpty() ? mNoDetails : mTabs;
        mNoDetails.setText(empty);
        if (mCenter.getComponentCount() != 1 || mCenter.getComponent(0) != show) {
            mCenter.removeAll();
            mCenter.add(show, BorderLayout.CENTER);
            mCenter.revalidate();
            mCenter.repaint();
        }
    }

    /**
     * Whether a block takes part in links at all: a controller or one of its modules, the core,
     * anything that activates or can be activated (logic, buttons, doors, lights …), displays and
     * rails. Systems the core groups by itself (thrusters, power …) and plain hull don't.
     */
    private static boolean linkable(short id) {
        if (id == Blocks.SHIP_CORE.getId() || BlockGroups.CONTROLLING.containsKey(id)
                || BlockTypeColors.canActivate(id) || LOGIC.contains(id)
                || id == Blocks.DISPLAY_MODULE.getId() || id == Blocks.RAIL_DOCKER.getId() || RailPose.isRail(id)) {
            return true;
        }
        for (Map.Entry<Short, short[]> e : BlockGroups.CONTROLLING.entrySet()) {
            if (e.getKey() == Blocks.SHIP_CORE.getId()) {
                continue;
            }
            for (short m : e.getValue()) {
                if (m == id) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Logic blocks, in case the config doesn't mark them as activatable. */
    private static final Set<Short> LOGIC = Set.of(Blocks.ACTIVATION_MODULE.getId(),
            Blocks.SIGNAL_DELAY_NON_REPEATING.getId(), Blocks.DELAY_SIGNAL.getId(), Blocks.AND_SIGNAL.getId(),
            Blocks.OR_SIGNAL.getId(), Blocks.NOT_SIGNAL.getId(), Blocks.TRIGGER_AREA.getId(),
            Blocks.TRIGGER_STEP_ON.getId(), Blocks.TRIGGER_AREA_CONTROLLER.getId(), Blocks.BUTTON.getId(),
            Blocks.FLIP_FLOP.getId(), Blocks.WIRELESS_LOGIC_MODULE.getId(), Blocks.ACTIVATION_GATE_CONTROLLER.getId(),
            Blocks.ACTIVATION_GATE_MODULE.getId(), Blocks.RANDOMIZER.getId(), Blocks.SENSOR.getId(),
            Blocks.LOGIC_BEAM.getId(), Blocks.WIRELESS_TRANSCEIVER.getId());

    /** Fills the Display tab; returns whether it applies to {@code b}. */
    private boolean showDisplay(Block b, SparseMatrix<Block> grid, BlueprintMeta meta) {
        boolean display = b != null && b.getBlockID() == Blocks.DISPLAY_MODULE.getId();
        if (!display) {
            mPreview.setText("");
            mDisplayNote.setText("Only display modules hold text.");
            mEditText.setEnabled(false);
            mClearText.setEnabled(false);
            mGoToRotator.setVisible(false);
            mDrivenRotator = null;
            return false;
        }
        boolean editable = meta != null && meta.canSetText();
        String text = meta == null ? "" : meta.getText(grid).getOrDefault(mFocus, "");
        mPreview.setText(text);
        mDisplayNote.setText(editable
                ? (text.isEmpty() ? "No text yet." : text.length() + " characters")
                : "<html>This entity has no saved per-block data SMEdit can edit, so display text can't be "
                + "stored. Save it once from the game, then reopen it here.</html>");
        mEditText.setEnabled(editable);
        mClearText.setEnabled(editable && !text.isEmpty());

        // A display beside a rotator (or its activation module) is the rotator's angle, not a sign.
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        SceneObject obj = PluginUtils.owner(StarMadeLogic.getInstance(), grid);
        SceneObject driven = scene == null || obj == null ? null : scene.rotatorDrivenBy(obj, mFocus);
        RailPose.Dock d = driven == null ? null : scene.railDock(driven);
        mDrivenRotator = d == null ? null : d.rail().pos();
        mGoToRotator.setVisible(mDrivenRotator != null);
        if (mDrivenRotator != null) {
            mDisplayNote.setText("<html><b>Rotator angle.</b> This display sets how far the rotator at "
                    + pos(mDrivenRotator) + " turns \"" + driven.getName()
                    + "\" (a number, 0–360). Edit it from the rotator's Rail tab.</html>");
        }
        return true;
    }

    // ------------------------------------------------------------------ rail

    /**
     * The Rail tab: for a rail block, what's docked on it; for this entity's own docker, the rail it
     * sits on. Either way the dock's turret / rotator angle, and Undock. Returns whether it applies.
     */
    private boolean showRail(Block b, SceneObject obj) {
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        List<SceneObject> docked = List.of();
        boolean rail = false;
        boolean docker = false;
        if (b != null && obj != null && scene != null) {
            if (RailPose.isRail(b.getBlockID())) {
                rail = true;
                docked = scene.dockedOn(obj, mFocus);
            } else if (b.getBlockID() == Blocks.RAIL_DOCKER.getId()) {
                RailPose.Dock own = scene.railDock(obj);
                docker = own != null && own.docker().pos().equals(mFocus);
            }
        }
        boolean enabled = rail || docker;
        mRailTitle = rail && !docked.isEmpty() ? "Rail (" + docked.size() + ")" : "Rail";

        StringBuilder key = new StringBuilder(String.valueOf(mFocus)).append('|').append(b == null ? -1 : b.getBlockID());
        key.append('|').append(obj == null ? "" : obj.getId()).append('|').append(scene == null ? 0 : scene.getDockRevision());
        if (obj != null) {
            key.append('|').append(obj.getDockParentId()).append('|').append(obj.getAttachedName());
        }
        for (SceneObject c : docked) {
            key.append('|').append(c.getId()).append(c.getAttachedName()).append(scene.rotatorDisplayOf(c));
        }
        if (docker) {
            key.append('|').append(scene.rotatorDisplayOf(obj));
        }
        if (key.toString().equals(mRailKey)) {
            return enabled;
        }
        mRailKey = key.toString();
        mRail.removeAll();
        if (!enabled) {
            mRail.add(muted(b == null ? "" : b.getBlockID() == Blocks.RAIL_DOCKER.getId()
                    ? "This docker isn't the one this entity is docked by."
                    : "Only rails, rotators, turret axes and this entity's docker have rail settings."));
        } else if (rail) {
            if (docked.isEmpty()) {
                mRail.add(muted("<html>Nothing is docked here" + (b.getBlockID() == Blocks.RAIL_TURRET_AXIS.getId()
                        ? " yet." : ".") + " Dock something from the Scene panel (Dock blueprint here…), then "
                        + "set its angle here.</html>"));
            }
            for (SceneObject c : docked) {
                RailPose.Dock d = scene.railDock(c);
                mRail.add(line(new JLabel("<html><b>" + c.getName() + "</b> docked by its "
                        + name(d.docker().type()) + "</html>")));
                addAngleControls(scene, c, d, true);
                JPanel buttons = line(button("Edit " + c.getName(), "Make the docked entity the one being edited",
                        () -> scene.setActive(c)));
                buttons.add(button("Undock", "Take it off the rail; it stays where it is", () -> scene.setDockParent(c, null)));
                mRail.add(buttons);
            }
        } else {
            RailPose.Dock d = scene.railDock(obj);
            SceneObject parent = scene.getScene().objectById(obj.getDockParentId());
            mRail.add(line(new JLabel("<html>This entity is docked on the <b>" + name(d.rail().type()) + "</b> at "
                    + pos(d.rail().pos()) + " of <b>" + parent.getName() + "</b></html>")));
            addAngleControls(scene, obj, d, false);
            JPanel buttons = line(button("Edit " + parent.getName(), "Make the entity it's docked to the one being edited",
                    () -> scene.setActive(parent)));
            buttons.add(button("Undock", "Take this entity off the rail; it stays where it is", () -> scene.setDockParent(obj, null)));
            mRail.add(buttons);
        }
        mRail.revalidate();
        mRail.repaint();
        return enabled;
    }

    /**
     * Turret aim or rotator angle for {@code child}. {@code parentInspected}: the rail's entity is the
     * one in the Inspector, so the rotator's display module can be selected from here.
     */
    private void addAngleControls(SceneModel scene, SceneObject child, RailPose.Dock d, boolean parentInspected) {
        if (d.onTurretAxis()) {
            JSpinner turret = degrees(Math.round(d.turretDegrees() * 10) / 10.0, -180, 180);
            turret.setToolTipText("Turret aim about the rail's axis (saved with the blueprint; AI turrets re-aim in game)");
            turret.addChangeListener(e -> scene.setTurretDegrees(child, ((Number) turret.getValue()).doubleValue()));
            mRail.add(field("Turret angle", turret));
        } else if (d.onRotator()) {
            Float current = scene.rotatorDegrees(child);
            boolean cw = d.rail().type() == Blocks.RAIL_ROTATOR_CLOCK_WISE.getId();
            JSpinner rot = degrees(current != null ? current : 90, 0, 360);
            rot.setToolTipText(current != null
                    ? "Angle the rotator turns to, read from the display module beside it"
                    : "No display module beside the rotator, so the game turns 90°. Setting an angle places one.");
            rot.addChangeListener(e -> {
                try {
                    scene.setRotatorDegrees(child, ((Number) rot.getValue()).floatValue());
                    ToolController.get().fireEdited();
                } catch (IOException ex) {
                    JOptionPane.showMessageDialog(this, ex.getMessage(), "Rotator angle", JOptionPane.ERROR_MESSAGE);
                }
            });
            mRail.add(field("Rotator angle " + (cw ? "↻" : "↺"), rot));
            Point3i display = scene.rotatorDisplayOf(child);
            if (display == null) {
                mRail.add(line(muted("No angle display yet; the game turns 90°.")));
            } else if (parentInspected) {
                JPanel row = line(muted("Angle stored on the display at " + pos(display)));
                row.add(button("Go to display", "Select the display module that holds the angle", () -> follow(display)));
                mRail.add(row);
            }
        } else {
            mRail.add(line(muted("Plain rail: no angle to set.")));
        }
    }

    // ------------------------------------------------------------------ weapon

    /**
     * The Weapon tab, for a weapon or support computer: its module groups (and linking the modules
     * touching it), its support and effect computers, and what uses it as support.
     */
    private boolean showWeapon(Block b, SparseMatrix<Block> grid) {
        boolean enabled = b != null && WeaponLogic.isWeaponComputer(b.getBlockID());
        mWeapon.removeAll();
        if (!enabled) {
            mWeapon.revalidate();
            mWeapon.repaint();
            return false;
        }
        StarMade sm = StarMadeLogic.getInstance();
        Logic logic = PluginUtils.getLogic(sm, grid, false);
        short id = b.getBlockID();
        boolean main = BlockGroups.MAIN_COMBINATION.contains(id);
        Point3i core = coreOf(grid);

        // ---- modules
        mWeapon.add(section("Modules"));
        List<Set<Point3i>> groups = WeaponLogic.moduleGroups(logic, grid, mFocus);
        int modules = groups.stream().mapToInt(Set::size).sum();
        String moduleName = WeaponLogic.moduleTypes(id).stream().findFirst().map(BlockDetailsPanel::name).orElse("modules");
        mWeapon.add(line(new JLabel(modules == 0 ? "No " + moduleName + " linked"
                : String.format("<html><b>%,d</b> %s in <b>%d</b> group%s (largest %,d)</html>", modules, moduleName,
                        groups.size(), groups.size() == 1 ? "" : "s", groups.get(0).size()))));
        if (groups.size() > 1) {
            mWeapon.add(line(muted("Each touching group fires on its own, like a separate barrel.")));
        }
        JPanel mb = line(button("Link touching",
                "Link every " + moduleName + " block touching this computer or its linked modules, spreading through "
                + "touching ones (modules linked to another computer are left alone)", () -> {
                    edit(l -> {
                        int n = WeaponLogic.linkTouchingModules(l, grid, mFocus);
                        if (n == 0) {
                            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this,
                                    "No unlinked " + moduleName + " blocks touch this computer or its modules.",
                                    "Link modules", JOptionPane.INFORMATION_MESSAGE));
                        }
                    });
                }));
        JButton unlink = button("Unlink all", "Remove every module link of this computer", () ->
                edit(l -> WeaponLogic.unlinkModules(l, grid, mFocus)));
        unlink.setEnabled(modules > 0);
        mb.add(unlink);
        JButton select = button("Select", "Add every linked module to the selection", () -> {
            Set<Point3i> cells = new LinkedHashSet<>();
            groups.forEach(cells::addAll);
            sm.getSelection().addAll(cells);
        });
        select.setEnabled(modules > 0);
        mb.add(select);
        mWeapon.add(mb);

        // ---- combination
        mWeapon.add(section("Combination"));
        mWeapon.add(comboRow("Support", grid, logic, WeaponLogic.support(logic, grid, mFocus),
                WeaponLogic.candidates(grid, mFocus, true),
                "Another weapon computer whose modules add their effect to this one (main → support). "
                + "It leaves the hotbar while it's support.",
                t -> edit(l -> WeaponLogic.setSupport(l, grid, mFocus, t, core))));
        if (main) {
            mWeapon.add(comboRow("Effect", grid, logic, WeaponLogic.effect(logic, grid, mFocus),
                    WeaponLogic.candidates(grid, mFocus, false),
                    "An effect computer (EM, heat, kinetic) whose modules add their effect to this weapon",
                    t -> edit(l -> WeaponLogic.setEffect(l, grid, mFocus, t, core))));
        }
        for (Point3i user : WeaponLogic.usedBy(logic, grid, mFocus)) {
            JPanel row = line(new JLabel("<html>Used by <b>" + name(grid.get(user).getBlockID()) + "</b> " + pos(user) + "</html>"));
            row.add(button("Go to", "Select that computer", () -> follow(user)));
            mWeapon.add(row);
        }
        if (core != null) {
            boolean onBar = ConnectionLogic.controlledBy(logic, core).stream().anyMatch(l -> l.controlled().equals(mFocus));
            mWeapon.add(line(muted(onBar ? "On the core's hotbar." : "Not on the core's hotbar.")));
        }
        mWeapon.revalidate();
        mWeapon.repaint();
        return true;
    }

    /** A labelled picker of computers for one combination slot, with None and a Go to button. */
    private JPanel comboRow(String label, SparseMatrix<Block> grid, Logic logic, Point3i current, List<Point3i> options,
            String tip, Consumer<Point3i> pick) {
        List<Point3i> all = new ArrayList<>(options);
        if (current != null && !all.contains(current)) {
            all.add(0, current);
        }
        JComboBox<String> box = new JComboBox<>();
        box.setToolTipText(tip);
        mFillingWeapon = true;
        box.addItem("None");
        for (Point3i p : all) {
            List<Point3i> users = WeaponLogic.usedBy(logic, grid, p);
            users.remove(mFocus);
            box.addItem(name(grid.get(p).getBlockID()) + " " + pos(p) + (users.isEmpty() ? "" : " (in use)"));
        }
        box.setSelectedIndex(current == null ? 0 : all.indexOf(current) + 1);
        mFillingWeapon = false;
        box.addActionListener(e -> {
            if (!mFillingWeapon) {
                int i = box.getSelectedIndex();
                Point3i t = i <= 0 ? null : all.get(i - 1);
                if (t != null && !WeaponLogic.usedBy(logic, grid, t).stream().allMatch(mFocus::equals)) {
                    int ok = JOptionPane.showConfirmDialog(this, name(grid.get(t).getBlockID()) + " " + pos(t)
                            + " already serves another weapon; it will move to this one.", label,
                            JOptionPane.OK_CANCEL_OPTION);
                    if (ok != JOptionPane.OK_OPTION) {
                        SwingUtilities.invokeLater(this::refresh);
                        return;
                    }
                }
                pick.accept(t);
            }
        });
        JPanel row = field(label, box);
        if (current != null) {
            row.add(button("Go to", "Select the " + label.toLowerCase() + " computer", () -> follow(current)));
        }
        if (options.isEmpty() && current == null) {
            row.add(muted("none on this entity"));
            box.setEnabled(false);
        }
        return row;
    }

    /** The ship core this grid's hotbar hangs off, or null for entities without one. */
    private static Point3i coreOf(SparseMatrix<Block> grid) {
        if (!ShipLogic.hasCore(PluginUtils.getKind(StarMadeLogic.getInstance(), grid))) {
            return null;
        }
        Point3i c = ShipLogic.core();
        Block b = grid.get(c);
        return b != null && b.getBlockID() == Blocks.SHIP_CORE.getId() ? c : null;
    }

    /** Runs a control-map edit as one undo step, then refreshes. */
    private void edit(Consumer<Logic> change) {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null) {
            return;
        }
        checkpoint(grid);
        change.accept(PluginUtils.getLogic(StarMadeLogic.getInstance(), grid, true));
        edited();
    }

    private static JSpinner degrees(double value, double min, double max) {
        return new JSpinner(new SpinnerNumberModel(Math.max(min, Math.min(max, value)), min, max, 5.0));
    }

    private static JPanel field(String label, Component c) {
        JPanel p = line(new JLabel(label));
        p.add(c);
        return p;
    }

    private static JPanel line(Component c) {
        // As tall as what's in it now, however much is added later; as wide as there's room for.
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2)) {
            @Override
            public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.add(c);
        return p;
    }

    private static JLabel muted(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(muted());
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private static JButton button(String text, String tip, Runnable action) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.addActionListener(e -> action.run());
        return b;
    }

    private void updateButtons() {
        mUnlink.setEnabled(mFocus != null
                && (mControls.table.getSelectedRowCount() > 0 || mControlledBy.table.getSelectedRowCount() > 0));
    }

    // ------------------------------------------------------------------ helpers

    private void checkpoint(SparseMatrix<Block> grid) {
        RenderPanel r = mRenderer.get();
        if (r != null && r.getUndoer() != null) {
            r.getUndoer().checkpoint(grid);
        }
    }

    private void edited() {
        ToolController.get().fireEdited();
        refresh();
    }

    /** Selects just {@code p}, so the Inspector follows a link. */
    private void follow(Point3i p) {
        StarMadeLogic.getInstance().getSelection().select(List.of(p));
    }

    static String name(short id) {
        return BlockGroups.BLOCK_NAMES.getOrDefault(id, BlockGroups.MOD_NAMES.getOrDefault(id, "Block " + id));
    }

    static String pos(Point3i p) {
        return "(" + p.x + ", " + p.y + ", " + p.z + ")";
    }

    private static JLabel section(String text) {
        JLabel l = new JLabel(text.toUpperCase());
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setForeground(muted());
        l.setFont(l.getFont().deriveFont(l.getFont().getSize() - 1f));
        l.setBorder(BorderFactory.createEmptyBorder(8, 1, 3, 0));
        return l;
    }

    private static Color muted() {
        Color c = UIManager.getColor("Label.disabledForeground");
        return c != null ? c : new Color(0x88, 0x8D, 0x98);
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    /** A list of links: the block at the other end and where it is. Double-click goes to it. */
    private final class LinkTable {
        final JTable table = new JTable();
        final boolean outgoing;
        List<Link> links = List.of();

        LinkTable(boolean outgoing) {
            this.outgoing = outgoing;
            table.setRowHeight(Math.max(table.getRowHeight(), 20));
            table.setShowVerticalLines(false);
            table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
            table.setFillsViewportHeight(true);
            table.setToolTipText("Double-click to go to that block");
            table.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    int row = table.rowAtPoint(e.getPoint());
                    if (e.getClickCount() == 2 && row >= 0) {
                        Link l = links.get(table.convertRowIndexToModel(row));
                        follow(outgoing ? l.controlled() : l.controller());
                    }
                }
            });
        }

        JScrollPane scroll() {
            JScrollPane s = new JScrollPane(table);
            s.setAlignmentX(Component.LEFT_ALIGNMENT);
            s.setPreferredSize(new Dimension(200, 90));
            return s;
        }

        void show(List<Link> links, SparseMatrix<Block> grid) {
            this.links = links;
            DefaultTableModel m = new DefaultTableModel(new String[]{"Block", "Position"}, 0) {
                @Override
                public boolean isCellEditable(int r, int c) {
                    return false;
                }
            };
            for (Link l : links) {
                Point3i other = outgoing ? l.controlled() : l.controller();
                Block b = grid == null ? null : grid.get(other);
                String n = b == null ? name(l.type()) + " (missing)" : name(b.getBlockID());
                m.addRow(new Object[]{n, pos(other)});
            }
            table.setModel(m);
        }

        List<Link> picked() {
            List<Link> out = new ArrayList<>();
            for (int row : table.getSelectedRows()) {
                out.add(links.get(table.convertRowIndexToModel(row)));
            }
            return out;
        }
    }
}
