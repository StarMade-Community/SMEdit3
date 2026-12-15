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

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.List;
import java.util.function.Supplier;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.AbstractAction;
import javax.swing.JProgressBar;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.tool.DockPick;
import smc.smedit.ui.keymap.Keymap;
import smc.smedit.ui.tool.EditorTool;
import smc.smedit.ui.tool.ToolHints;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Vector3f;


public class StatusPanel extends JPanel {

    /** Right-aligned slot in the status bar (e.g. the memory-usage bar). */
    private final JPanel rightPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
    /** Non-modal loading indicator (left of the status bar); hidden when idle. */
    private final JPanel loadingPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    private final JLabel loadingLabel = new JLabel();
    private final JProgressBar loadingBar = new JProgressBar();

    /** Grouped, thousands-separated integers (e.g. {@code 1,024}). */
    private static final NumberFormat NUM = NumberFormat.getIntegerInstance();
    /** Pixel size of the active-block swatch shown in the block stat. */
    private static final int STAT_ICON = 12;

    // Live-cursor stats (left cluster).
    /** Position of the selection: x / y / z, each click-to-edit. */
    private final AxisField[] axes = {new AxisField(0), new AxisField(1), new AxisField(2)};
    /** Rotation of the entity: about x / y / z in degrees (XYZ Euler), each click-to-edit. */
    private final AxisField[] rots = {new AxisField(3), new AxisField(4), new AxisField(5)};
    /** The readout's current rotation, degrees (whole entity only). */
    private final double[] rotDeg = new double[3];
    /** What the coordinate readout currently describes (and what an edit moves). */
    private CoordTarget coordTarget = CoordTarget.NONE;
    /** The readout's current position (entity origin, or block-selection centre). */
    private final double[] coordPos = new double[3];
    /** The viewport an edit is applied through (null when only the software renderer runs). */
    private Supplier<RenderPanel> renderPanel = () -> null;
    private final JLabel hoverLabel = statLabel();
    private final JLabel toolLabel = statLabel();
    /** Mouse / key hints for the active tool (see {@link ToolHints}). */
    private final JLabel hintLabel = new JLabel();
    private final JLabel blockLabel = statLabel();
    // Aggregate model stats (right cluster).
    private final JLabel blocksLabel = statLabel();
    private final JLabel typesLabel = statLabel();
    private final JLabel dimLabel = statLabel();

    /**
     * A single thin status row. Left: the live-cursor readout (hovered x/y/z, active
     * tool, active block) and the loading indicator. Right: the aggregate model stats
     * (block count, type count, dimensions), the memory-usage bar and the window
     * resize grip. Application logging goes to the Console panel.
     */
    public StatusPanel() {
        setLayout(new BorderLayout());
        setBorder(BorderFactory.createEmptyBorder(1, 4, 1, 2));

        loadingBar.setIndeterminate(true);
        loadingBar.setPreferredSize(new Dimension(150, 14));
        loadingPanel.add(loadingLabel);
        loadingPanel.add(loadingBar);
        loadingPanel.setVisible(false);

        JPanel leftStats = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        leftStats.setOpaque(false);
        JPanel coords = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        coords.setOpaque(false);
        String[] names = {"x ", "  y ", "  z "};
        for (int i = 0; i < 3; i++) {
            JLabel name = statLabel();
            name.setText(names[i]);
            coords.add(name);
            coords.add(axes[i]);
        }
        leftStats.add(coords);
        leftStats.add(sep());
        JPanel angles = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        angles.setOpaque(false);
        String[] rotNames = {"rx ", "  ry ", "  rz "};
        for (int i = 0; i < 3; i++) {
            JLabel name = statLabel();
            name.setText(rotNames[i]);
            angles.add(name);
            angles.add(rots[i]);
        }
        leftStats.add(angles);
        leftStats.add(sep());
        leftStats.add(hoverLabel);
        leftStats.add(sep());
        leftStats.add(toolLabel);
        leftStats.add(sep());
        leftStats.add(blockLabel);

        // Fixed width for the hovered-block readout, so moving over blocks with
        // longer or shorter names doesn't shift everything to its right.
        hoverLabel.setPreferredSize(new Dimension(170,
                Math.max(hoverLabel.getPreferredSize().height, STAT_ICON + 2)));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        left.add(leftStats);
        left.add(loadingPanel);
        add(left, BorderLayout.WEST);

        // Control hints for the active tool, filling the space between the stat
        // clusters. Plain text on purpose: an HTML label re-wraps (and grows the
        // bar taller) whenever the space it gets changes; plain text just ends in
        // "…" when the window is narrow, and the tooltip has the whole line.
        hintLabel.setMinimumSize(new Dimension(0, 0));
        hintLabel.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 8));
        hintLabel.setFont(hintLabel.getFont().deriveFont(11f));
        Color hintFg = UIManager.getColor("Label.disabledForeground");
        if (hintFg != null) {
            hintLabel.setForeground(hintFg);
        }
        add(hintLabel, BorderLayout.CENTER);

        JPanel rightStats = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightStats.setOpaque(false);
        rightStats.add(blocksLabel);
        rightStats.add(sep());
        rightStats.add(typesLabel);
        rightStats.add(sep());
        rightStats.add(dimLabel);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        right.add(rightStats);
        right.add(rightPanel);
        right.add(new JLabel(new TriangleSquareWindowsCornerIcon()));
        add(right, BorderLayout.EAST);

        wireStats();
    }

    /**
     * Sets where the viewport comes from, so typing a coordinate can move the
     * selection through it (undo, refresh, overlap prompts).
     */
    public void setRenderPanelSource(Supplier<RenderPanel> source) {
        renderPanel = source != null ? source : () -> null;
        refreshCoords();
    }

    /** Adds a component to the bottom-right of the status bar (left of the resize grip). */
    public void addRightComponent(Component c) {
        rightPanel.add(c);
        rightPanel.revalidate();
    }

    /** Shows the non-modal loading indicator with the given text. Call on the EDT. */
    public void showLoading(String text) {
        loadingLabel.setText(text);
        loadingPanel.setVisible(true);
        loadingPanel.revalidate();
        loadingPanel.repaint();
    }

    /** Updates the loading indicator's text (e.g. from a progress callback). Call on the EDT. */
    public void setLoadingText(String text) {
        loadingLabel.setText(text);
    }

    /** Hides the loading indicator. Call on the EDT. */
    public void hideLoading() {
        loadingPanel.setVisible(false);
        loadingPanel.revalidate();
        loadingPanel.repaint();
    }

    // ------------------------------------------------------------------
    // Live stats
    // ------------------------------------------------------------------

    /**
     * Subscribes the stat labels to their data sources and seeds their initial
     * values: the active tool / block from {@link ToolController}, the hovered cell
     * from {@link CursorStatus}, and the aggregate counts from the loaded model
     * (refreshed on load / import and after each edit stroke).
     */
    private void wireStats() {
        updateTool(ToolController.get().getActive());
        updateBlock();
        updateCursor(null);
        refreshModelStats();

        // Hints name the bound keys, so refresh them when the keymap changes.
        Keymap.get().addListener(() -> onEdt(() -> updateTool(ToolController.get().getActive())));
        ToolController.get().addListener(new ToolController.Listener() {
            @Override
            public void toolChanged(EditorTool tool) {
                onEdt(() -> updateTool(tool));
            }

            @Override
            public void activeBlockChanged(short blockId) {
                onEdt(StatusPanel.this::updateBlock);
            }

            @Override
            public void modelEdited() {
                refreshModelStats();
                onEdt(StatusPanel.this::refreshCoords);
            }
        });
        CursorStatus.get().addListener(cell -> onEdt(() -> updateCursor(cell)));
        StarMadeLogic.getInstance().addPropertyChangeListener("model", evt -> {
            refreshModelStats();
            onEdt(this::refreshCoords);
        });
        // The readout follows the selection (and its mode), the active entity, and
        // anything that moves them (Move drags, undo, docking).
        StarMadeLogic.getInstance().getSelection().addListener(() -> onEdt(this::refreshCoords));
        StarMadeLogic.getInstance().getSceneModel().addListener(() -> onEdt(this::refreshCoords));
        refreshCoords();
    }

    private void updateTool(EditorTool tool) {
        toolLabel.setText(tool.getDisplayName() + " tool");
        String hints = ToolHints.text(tool);
        hintLabel.setText(hints);
        hintLabel.setToolTipText(hints);
    }

    /** Block stat: the swatch + name of the <em>effective</em> active block. */
    private void updateBlock() {
        short base = ToolController.get().getActiveBlockType();
        if (base < 0) {
            blockLabel.setIcon(null);
            blockLabel.setText("no block");
            return;
        }
        short eff = ToolController.get().getEffectiveBlockType();
        blockLabel.setIcon(BlockIcons.icon(eff, STAT_ICON));
        blockLabel.setText(BlockIcons.name(eff));
    }

    private void updateCursor(Point3i cell) {
        if (cell == null) {
            hoverLabel.setIcon(null);
            hoverLabel.setText("—");
            hoverLabel.setToolTipText(null);
            return;
        }
        hoverLabel.setToolTipText("Hovered block at " + cell.x + ", " + cell.y + ", " + cell.z);
        // The pick lands on a solid block, so look up its type at that cell.
        SparseMatrix<Block> model = StarMadeLogic.getModel();
        Block b = model == null ? null : model.get(cell);
        if (b == null) {
            hoverLabel.setIcon(null);
            hoverLabel.setText("—");
        } else {
            short id = b.getBlockID();
            hoverLabel.setIcon(BlockIcons.icon(id, STAT_ICON));
            hoverLabel.setText(BlockIcons.name(id));
        }
    }

    /**
     * Recomputes the block count, distinct-type count and bounding-box dimensions
     * from the current model. Iterates every block, so it runs off the caller's
     * thread (the "model" change fires on the load thread) and only touches the
     * labels back on the EDT.
     */
    private void refreshModelStats() {
        SparseMatrix<Block> model = StarMadeLogic.getModel();
        final String blocksText;
        final String typesText;
        final String dimText;
        if (model == null || model.size() == 0) {
            blocksText = "0 blocks";
            typesText = "0 types";
            dimText = "dim —";
        } else {
            Set<Short> types = new HashSet<>();
            for (Iterator<Point3i> it = model.iteratorNonNull(); it.hasNext();) {
                Block b = model.get(it.next());
                if (b != null) {
                    types.add(b.getBlockID());
                }
            }
            Point3i lower = new Point3i();
            Point3i upper = new Point3i();
            model.getBounds(lower, upper);
            int dx = upper.x - lower.x + 1;
            int dy = upper.y - lower.y + 1;
            int dz = upper.z - lower.z + 1;
            blocksText = NUM.format(model.size()) + " blocks";
            typesText = NUM.format(types.size()) + " types";
            dimText = "dim " + dx + "×" + dy + "×" + dz;
        }
        onEdt(() -> {
            blocksLabel.setText(blocksText);
            typesLabel.setText(typesText);
            dimLabel.setText(dimText);
        });
    }

    // ------------------------------------------------------------------
    // Selection position readout (click a value to type a new one)
    // ------------------------------------------------------------------

    private enum CoordTarget { NONE, ENTITY, BLOCKS }

    /**
     * Recomputes the readout: in Whole Entity mode the active entity's scene
     * position; in Blocks mode the selected block's cell, or the centre of a
     * multi-block selection; otherwise blank.
     */
    private void refreshCoords() {
        SceneObject obj = StarMadeLogic.getInstance().getSceneModel().getActiveObject();
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        coordTarget = CoordTarget.NONE;
        if (obj != null && sel.getMode() == SelectionModel.Mode.ENTITY) {
            Matrix4f t = obj.getTransform();
            coordPos[0] = t.m03;
            coordPos[1] = t.m13;
            coordPos[2] = t.m23;
            System.arraycopy(ToolController.eulerDegrees(t), 0, rotDeg, 0, 3);
            coordTarget = CoordTarget.ENTITY;
        } else if (obj != null && !sel.isEmpty()) {
            double[] c = blockCentre(sel.getSelected());
            System.arraycopy(c, 0, coordPos, 0, 3);
            coordTarget = CoordTarget.BLOCKS;
        }
        String why = editBlockedReason(obj);
        for (AxisField f : axes) {
            f.refresh(why);
        }
        String rotWhy = coordTarget != CoordTarget.ENTITY ? why
                : ToolController.entityRotateBlockedReason(obj) != null ? ToolController.entityRotateBlockedReason(obj)
                : !(renderPanel.get() instanceof LWJGLRenderPanel) ? "Rotating needs the hardware viewport" : null;
        for (AxisField f : rots) {
            f.refresh(rotWhy);
        }
    }

    /** Turns the entity so rotation axis {@code axis} reads {@code degrees}. */
    private void applyRot(int axis, double degrees) {
        if (!(renderPanel.get() instanceof LWJGLRenderPanel panel) || coordTarget != CoordTarget.ENTITY) {
            return;
        }
        SceneObject obj = StarMadeLogic.getInstance().getSceneModel().getActiveObject();
        if (obj == null || Math.abs(degrees - rotDeg[axis]) < 1e-6) {
            return;
        }
        double[] e = rotDeg.clone();
        e[axis] = degrees;
        ToolController.get().setEntityEuler(panel, obj, e);
        refreshCoords();
    }

    /** The centre of a cell set: the middle of its bounding box. */
    private static double[] blockCentre(List<Point3i> cells) {
        int[] lo = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] hi = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (Point3i p : cells) {
            int[] v = {p.x, p.y, p.z};
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(lo[i], v[i]);
                hi[i] = Math.max(hi[i], v[i]);
            }
        }
        return new double[]{(lo[0] + hi[0]) / 2.0, (lo[1] + hi[1]) / 2.0, (lo[2] + hi[2]) / 2.0};
    }

    /** Why the readout can't be edited right now, or null when it can. */
    private String editBlockedReason(SceneObject obj) {
        if (coordTarget == CoordTarget.NONE) {
            return "Select an entity or blocks to see their position";
        }
        if (!(renderPanel.get() instanceof LWJGLRenderPanel)) {
            return "Moving by coordinate needs the hardware viewport";
        }
        if (coordTarget == CoordTarget.ENTITY && DockPick.snaps(obj)) {
            return "Docked on a rail — move it with the Move tool to change rails";
        }
        return null;
    }

    /**
     * Moves the selection so axis {@code axis} reads {@code value}: the entity
     * translates there exactly; blocks shift by the nearest whole-cell offset.
     */
    private void applyCoord(int axis, double value) {
        if (!(renderPanel.get() instanceof LWJGLRenderPanel panel)) {
            return;
        }
        SceneObject obj = StarMadeLogic.getInstance().getSceneModel().getActiveObject();
        if (obj == null) {
            return;
        }
        double delta = value - coordPos[axis];
        if (coordTarget == CoordTarget.ENTITY) {
            if (DockPick.snaps(obj) || Math.abs(delta) < 1e-6) {
                return;
            }
            Vector3f off = new Vector3f();
            off.x = axis == 0 ? (float) delta : 0f;
            off.y = axis == 1 ? (float) delta : 0f;
            off.z = axis == 2 ? (float) delta : 0f;
            ToolController.get().translateEntity(panel, obj, off);
        } else if (coordTarget == CoordTarget.BLOCKS) {
            int d = (int) Math.round(delta);
            if (d == 0) {
                return;
            }
            Point3i off = new Point3i(axis == 0 ? d : 0, axis == 1 ? d : 0, axis == 2 ? d : 0);
            ToolController.get().relocateBlocks(panel, obj.getGrid(),
                    StarMadeLogic.getInstance().getSelection().getSelected(), off);
        }
        refreshCoords();
    }

    /** {@code 12}, {@code 12.5} or {@code 12.25} — no trailing zeros. */
    private static String fmt(double v) {
        double r = Math.round(v * 100) / 100.0;
        if (r == Math.rint(r)) {
            return String.valueOf((long) r);
        }
        return BigDecimal.valueOf(r).stripTrailingZeros().toPlainString();
    }

    /**
     * Parses typed input: a number, or simple arithmetic like {@code 10+4},
     * {@code 32/2} or {@code -3*2}. A leading {@code +=} / {@code -=} is relative
     * to {@code current}. Returns null when it doesn't parse.
     */
    static Double parseCoord(String text, double current) {
        String t = text.trim().replace(" ", "");
        if (t.isEmpty()) {
            return null;
        }
        boolean relative = false;
        if (t.startsWith("+=") || t.startsWith("-=")) {
            relative = true;
            t = t.charAt(0) + t.substring(2);
        }
        try {
            double v = new Expr(t).parse();
            return relative ? current + v : v;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Tiny recursive-descent evaluator for + - * / and parentheses. */
    private static final class Expr {
        private final String s;
        private int i;

        Expr(String s) {
            this.s = s;
        }

        double parse() {
            double v = sum();
            if (i != s.length()) {
                throw new IllegalArgumentException("trailing input");
            }
            return v;
        }

        private double sum() {
            double v = product();
            while (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                char op = s.charAt(i++);
                double r = product();
                v = op == '+' ? v + r : v - r;
            }
            return v;
        }

        private double product() {
            double v = unary();
            while (i < s.length() && (s.charAt(i) == '*' || s.charAt(i) == '/')) {
                char op = s.charAt(i++);
                double r = unary();
                v = op == '*' ? v * r : v / r;
            }
            return v;
        }

        private double unary() {
            if (i < s.length() && (s.charAt(i) == '-' || s.charAt(i) == '+')) {
                char op = s.charAt(i++);
                double v = unary();
                return op == '-' ? -v : v;
            }
            if (i < s.length() && s.charAt(i) == '(') {
                i++;
                double v = sum();
                if (i >= s.length() || s.charAt(i) != ')') {
                    throw new IllegalArgumentException("missing )");
                }
                i++;
                return v;
            }
            int start = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
                i++;
            }
            if (start == i) {
                throw new IllegalArgumentException("number expected");
            }
            return Double.parseDouble(s.substring(start, i));
        }
    }

    /**
     * One axis of the position readout: an accent-coloured value that turns into a
     * text field when clicked (Blender-style). Enter or clicking away applies, Escape
     * cancels, Tab / Shift-Tab apply and move to the next / previous axis.
     */
    private final class AxisField extends JPanel {
        private static final String VIEW = "view";
        private static final String EDIT = "edit";

        private final int axis;
        private final CardLayout cards = new CardLayout();
        private final JLabel value = statLabel();
        private final JTextField field = new JTextField(7);
        private boolean editable;
        private boolean editing;

        AxisField(int axis) {
            this.axis = axis;
            setLayout(cards);
            setOpaque(false);
            value.setFont(value.getFont().deriveFont(Font.BOLD));
            field.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            field.setMargin(new Insets(0, 2, 0, 2));
            add(value, VIEW);
            add(field, EDIT);

            value.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (editable && SwingUtilities.isLeftMouseButton(e)) {
                        startEdit();
                    }
                }
            });
            field.addActionListener(e -> finishEdit(true));
            field.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    if (editing) {
                        finishEdit(true);
                    }
                }
            });
            field.setFocusTraversalKeysEnabled(false);
            bind("ESCAPE", "cancel", () -> finishEdit(false));
            bind("TAB", "next", () -> hop(1));
            bind("shift TAB", "prev", () -> hop(2));
        }

        private void bind(String key, String name, Runnable r) {
            field.getInputMap().put(KeyStroke.getKeyStroke(key), name);
            field.getActionMap().put(name, new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    r.run();
                }
            });
        }

        private boolean isRot() {
            return axis >= 3;
        }

        /** The value this field shows: a position coordinate or a rotation angle. */
        private double current() {
            return isRot() ? rotDeg[axis - 3] : coordPos[axis];
        }

        /** Applies this axis and opens the axis {@code step} along (wrapping within its row). */
        private void hop(int step) {
            finishEdit(true);
            AxisField next = (isRot() ? rots : axes)[(axis % 3 + step) % 3];
            if (next.editable) {
                next.startEdit();
            }
        }

        /** Updates the shown value; {@code blockedReason} null means it's editable. */
        void refresh(String blockedReason) {
            if (editing) {
                return;   // don't yank the text out from under the user
            }
            boolean has = isRot() ? coordTarget == CoordTarget.ENTITY : coordTarget != CoordTarget.NONE;
            String a = accentHex();
            value.setText("<html><font color='" + a + "'>" + (has ? fmt(current()) + (isRot() ? "°" : "") : "—")
                    + "</font></html>");
            editable = has && blockedReason == null;
            value.setCursor(editable ? Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR) : Cursor.getDefaultCursor());
            if (isRot()) {
                String what = "Entity rotation about " + "XYZ".charAt(axis - 3)
                        + " in degrees (applied X, then Y, then Z)";
                value.setToolTipText(!has ? "Rotation — select a whole entity"
                        : blockedReason != null ? what + " — " + blockedReason
                        : what + " — click to type a new angle (e.g. 90, +=15, 360/8)");
                return;
            }
            String what = coordTarget == CoordTarget.ENTITY ? "Entity position"
                    : coordTarget == CoordTarget.BLOCKS ? "Selection position (local cell"
                    + (StarMadeLogic.getInstance().getSelection().size() > 1 ? ", centre)" : ")") : null;
            value.setToolTipText(blockedReason != null ? (what != null ? what + " — " : "") + blockedReason
                    : what + " — click to type a new value (e.g. 12, +=4, 32/2)");
        }

        void startEdit() {
            if (editing) {
                return;
            }
            editing = true;
            field.setText(fmt(current()));
            cards.show(this, EDIT);
            revalidate();
            field.requestFocusInWindow();
            field.selectAll();
        }

        void finishEdit(boolean apply) {
            if (!editing) {
                return;
            }
            editing = false;
            String text = field.getText();
            cards.show(this, VIEW);
            revalidate();
            if (apply) {
                Double v = parseCoord(text, current());
                if (v != null && !v.isNaN() && !v.isInfinite()) {
                    if (isRot()) {
                        applyRot(axis - 3, v);
                    } else {
                        applyCoord(axis, v);
                    }
                } else if (!text.trim().isEmpty()) {
                    Toolkit.getDefaultToolkit().beep();
                }
            }
            refreshCoords();
        }
    }

    // ------------------------------------------------------------------
    // Styling helpers
    // ------------------------------------------------------------------

    /** A muted, monospaced stat label. */
    private static JLabel statLabel() {
        JLabel l = new JLabel();
        l.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        Color fg = UIManager.getColor("Label.disabledForeground");
        if (fg != null) {
            l.setForeground(fg);
        }
        return l;
    }

    /** A thin vertical divider sized to the status row. */
    private static JComponent sep() {
        JSeparator s = new JSeparator(SwingConstants.VERTICAL);
        s.setPreferredSize(new Dimension(1, 14));
        return s;
    }

    /** The current theme's accent colour as a {@code #rrggbb} string. */
    private static String accentHex() {
        Color c = UIManager.getColor("Component.accentColor");
        if (c == null) {
            c = UIManager.getColor("Component.focusColor");
        }
        if (c == null) {
            c = new Color(0x4d, 0x7c, 0xff);
        }
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    /** Runs {@code r} on the EDT (now if already there, else queued). */
    private static void onEdt(Runnable r) {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeLater(r);
        }
    }
}
