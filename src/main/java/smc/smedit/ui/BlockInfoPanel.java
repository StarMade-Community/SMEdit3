package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.vecmath.Point3i;

/**
 * Dockable panel that lists data for the current block selection. The selection
 * mode drives what a viewport click selects (blocks vs. the whole entity); the
 * detail control widens the columns; the filter narrows visible rows. Summary
 * chips give the running block / type / HP totals, and the Name column carries a
 * colour dot for the block type.
 */
@SuppressWarnings("serial")
public class BlockInfoPanel extends JPanel {

    private final JComboBox<SelectionModel.Mode> mModeBox = new JComboBox<>(SelectionModel.Mode.values());
    private final JComboBox<String> mDetailBox = new JComboBox<>(new String[]{"Basic", "Full", "Types"});
    /** Types view: list wedges / corners / slabs / … separately instead of under their base block. */
    private final javax.swing.JCheckBox mSubShapes = new javax.swing.JCheckBox("Show sub shapes", false);
    private final JTextField mFilter = new JTextField(12);
    private final JTable mTable = new JTable();
    private final Chip mBlocksChip = new Chip();
    private final Chip mTypesChip = new Chip();
    private final Chip mHpChip = new Chip();
    private boolean mSyncingMode;
    /** Grid position of each table model row, in model order. */
    private final List<Point3i> mRowCells = new ArrayList<>();
    /** Types view: the type key (block ID, or base block ID when sub shapes are folded) of each model row. */
    private final List<Short> mRowTypes = new ArrayList<>();
    /** Types view: the type whose blocks the last row click selected, and how many it selected. */
    private Short mFocusType;
    private int mFocusTypeCount = -1;
    private final BlockDetailsPanel mDetails;
    private final Supplier<RenderPanel> mRenderer;
    private boolean mRebuilding;

    /** The live inspector, so the viewport can show the same per-block menu (there's one per window). */
    private static java.lang.ref.WeakReference<BlockInfoPanel> sInstance = new java.lang.ref.WeakReference<>(null);

    /**
     * The right-click menu for the block at {@code p} on the active entity — the same one the
     * inspector's rows show — or null if there's no block there (or no inspector).
     */
    public static javax.swing.JPopupMenu menuForBlock(Point3i p) {
        BlockInfoPanel panel = sInstance.get();
        return panel == null || p == null ? null : panel.blockMenu(p);
    }

    /** @param renderer the viewport, for its undo history (it can be swapped, so it's looked up each edit) */
    public BlockInfoPanel(Supplier<RenderPanel> renderer) {
        super(new BorderLayout(0, 6));
        sInstance = new java.lang.ref.WeakReference<>(this);
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        // Don't let the header dictate a wide minimum — otherwise, when tabbed with
        // the Brush panel, the whole group can't be shrunk.
        setMinimumSize(new Dimension(150, 0));

        add(buildHeader(), BorderLayout.NORTH);

        mTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        mTable.setShowVerticalLines(false);
        mTable.setRowHeight(Math.max(mTable.getRowHeight(), 20));
        // Below the selection table: the focused block's connections and display text.
        mRenderer = renderer;
        mDetails = new BlockDetailsPanel(renderer);
        mTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                maybePopup(e);
            }
        });
        mTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        mTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !mRebuilding) {
                if (isTypesView()) {
                    selectFocusedType();
                } else {
                    mDetails.setFocus(focusedRowCell());
                }
            }
        });
        JScrollPane scroll = new JScrollPane(mTable);
        scroll.setBorder(BorderFactory.createLineBorder(hairline()));
        scroll.setMinimumSize(new Dimension(100, 60));

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll, mDetails);
        split.setResizeWeight(0.45);
        split.setBorder(null);
        split.setContinuousLayout(true);
        smc.smedit.ui.dock.SplitMemory.remember(split, "inspector.details");
        add(split, BorderLayout.CENTER);

        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        syncModeBox(sel.getMode());
        // Selection changes may fire off the render thread — marshal to the EDT.
        sel.addListener(() -> SwingUtilities.invokeLater(this::rebuild));
        // Edits (incl. links / text set here) and undo / redo / reload can change what's shown.
        ToolController.get().addListener(new ToolController.Listener() {
            @Override
            public void toolChanged(smc.smedit.ui.tool.EditorTool tool) {
            }

            @Override
            public void modelEdited() {
                SwingUtilities.invokeLater(mDetails::refresh);
            }
        });
        StarMadeLogic.getInstance().addPropertyChangeListener(e -> SwingUtilities.invokeLater(this::rebuild));
        rebuild();
    }

    private JPanel buildHeader() {
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));

        header.add(sectionLabel("Selection"));

        // Mode / Detail in a compact two-column grid so the controls stack and stay
        // full-width when the dock is narrow.
        JPanel controls = new JPanel(new GridBagLayout());
        controls.setAlignmentX(Component.LEFT_ALIGNMENT);
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 0, 2, 6);
        gc.anchor = GridBagConstraints.WEST;
        addControlRow(controls, gc, 0, "Mode", mModeBox);
        addControlRow(controls, gc, 1, "Detail", mDetailBox);
        gc.gridx = 1;
        gc.gridy = 2;
        mSubShapes.setToolTipText("In the Types view, list each wedge, corner, slab, … variant separately"
                + " instead of counting it under its base block");
        mSubShapes.setEnabled(false);
        controls.add(mSubShapes, gc);
        controls.setMaximumSize(new Dimension(Integer.MAX_VALUE, controls.getPreferredSize().height));
        header.add(controls);

        // Summary chips.
        JPanel chips = new JPanel();
        chips.setLayout(new BoxLayout(chips, BoxLayout.X_AXIS));
        chips.setAlignmentX(Component.LEFT_ALIGNMENT);
        chips.setBorder(BorderFactory.createEmptyBorder(8, 0, 6, 0));
        chips.add(mBlocksChip);
        chips.add(Box.createHorizontalStrut(6));
        chips.add(mTypesChip);
        chips.add(Box.createHorizontalStrut(6));
        chips.add(mHpChip);
        chips.add(Box.createHorizontalGlue());
        // Seed the pills with representative HTML content before measuring: an empty
        // chip is much shorter than a filled one, and clamping the row's max height to
        // the empty measurement clips the pills once rebuild() fills them in.
        mBlocksChip.set(0, "blocks");
        mTypesChip.set(0, "types");
        mHpChip.set(0, "HP");
        chips.setMaximumSize(new Dimension(Integer.MAX_VALUE, chips.getPreferredSize().height));
        header.add(chips);

        // Filter row.
        JPanel filterRow = new JPanel(new BorderLayout(6, 0));
        filterRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel filterIcon = new JLabel("🔍"); // magnifier
        filterIcon.setForeground(muted());
        mFilter.putClientProperty("JTextField.placeholderText", "Filter rows…");
        filterRow.add(filterIcon, BorderLayout.WEST);
        filterRow.add(mFilter, BorderLayout.CENTER);
        JButton clear = new JButton("Clear");
        clear.setToolTipText("Clear the selection");
        filterRow.add(clear, BorderLayout.EAST);
        filterRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, filterRow.getPreferredSize().height));
        header.add(filterRow);

        mModeBox.addActionListener(e -> {
            if (mSyncingMode) {
                return;
            }
            SelectionModel sel = StarMadeLogic.getInstance().getSelection();
            SelectionModel.Mode m = (SelectionModel.Mode) mModeBox.getSelectedItem();
            sel.setMode(m);
            // "Whole Entity" applies immediately; the others wait for a click.
            if (m == SelectionModel.Mode.ENTITY) {
                sel.selectEntity(StarMadeLogic.getModel());
            }
        });
        mDetailBox.addActionListener(e -> rebuild());
        mSubShapes.addActionListener(e -> rebuild());
        mFilter.getDocument().addDocumentListener(new SimpleDoc(this::applyFilter));
        clear.addActionListener(e -> StarMadeLogic.getInstance().getSelection().clear());

        return header;
    }

    private static void addControlRow(JPanel grid, GridBagConstraints gc, int row, String label, Component field) {
        gc.gridx = 0;
        gc.gridy = row;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        JLabel l = new JLabel(label.toUpperCase());
        l.setForeground(muted());
        l.setFont(l.getFont().deriveFont(l.getFont().getSize() - 1f));
        grid.add(l, gc);
        gc.gridx = 1;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        grid.add(field, gc);
    }

    private void syncModeBox(SelectionModel.Mode mode) {
        mSyncingMode = true;
        mModeBox.setSelectedItem(mode);
        mSyncingMode = false;
    }

    /** Rebuilds the table from the current selection, group and detail settings. */
    private void rebuild() {
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        syncModeBox(sel.getMode());
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        List<Point3i> selected = sel.getSelected();
        boolean full = mDetailBox.getSelectedIndex() == 1;
        boolean typesView = isTypesView();
        mSubShapes.setEnabled(typesView);
        // A selection made elsewhere (viewport, Clear, …) drops the type row highlight.
        if (mFocusType != null && selected.size() != mFocusTypeCount) {
            mFocusType = null;
        }

        String[] cols = typesView
                ? new String[]{"ID", "Name", "Count", "HP"}
                : full
                ? new String[]{"Pos", "ID", "Name", "Orient", "Style", "Slab", "Transp", "Sides", "HP", "Active", "Face Tex"}
                : new String[]{"Pos", "ID", "Name", "Orient", "Active"};
        Point3i keep = mDetails.getFocus();
        mRowCells.clear();
        mRowTypes.clear();
        List<Object[]> rows = typesView ? typeRows(grid, mSubShapes.isSelected()) : perBlockRows(selected, grid, full);

        DefaultTableModel dm = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }

            // Report the real column type so numeric columns sort numerically.
            @Override
            public Class<?> getColumnClass(int c) {
                Object v = getRowCount() > 0 ? getValueAt(0, c) : null;
                return v != null ? v.getClass() : Object.class;
            }
        };
        for (Object[] row : rows) {
            dm.addRow(row);
        }
        mRebuilding = true;
        try {
            mTable.setModel(dm);
            TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(dm);
            if (typesView) {
                // Most common type first.
                sorter.setSortKeys(List.of(new RowSorter.SortKey(2, javax.swing.SortOrder.DESCENDING)));
            }
            mTable.setRowSorter(sorter);
            installNameDot();
            applyFilter();
            packColumns();
            // Keep the focused block if it's still selected; a lone block is focused by itself.
            int focusRow = typesView
                    ? (mFocusType == null ? -1 : mRowTypes.indexOf(mFocusType))
                    : keep == null ? -1 : mRowCells.indexOf(keep);
            if (!typesView && focusRow < 0 && mRowCells.size() == 1) {
                focusRow = 0;
            }
            if (focusRow >= 0) {
                int view = mTable.convertRowIndexToView(focusRow);
                if (view >= 0) {
                    mTable.setRowSelectionInterval(view, view);
                    mTable.scrollRectToVisible(mTable.getCellRect(view, 0, true));
                }
            }
        } finally {
            mRebuilding = false;
        }
        mDetails.setFocus(focusedRowCell());

        int types = distinctTypeCount(selected, grid);
        long hp = totalHp(selected, grid);
        mBlocksChip.set(selected.size(), selected.size() == 1 ? "block" : "blocks");
        mTypesChip.set(types, types == 1 ? "type" : "types");
        mHpChip.set(hp, "HP");
    }

    /** Attaches the colour-dot renderer to the Name column (if present). */
    private void installNameDot() {
        int nameCol = columnIndex("Name");
        if (nameCol >= 0) {
            mTable.getColumnModel().getColumn(nameCol).setCellRenderer(new ColorDotRenderer());
        }
    }

    /** The grid cell of the table's selected row, or null. */
    private Point3i focusedRowCell() {
        int view = mTable.getSelectedRow();
        if (view < 0) {
            return null;
        }
        int model = mTable.convertRowIndexToModel(view);
        return model >= 0 && model < mRowCells.size() ? mRowCells.get(model) : null;
    }

    private int columnIndex(String header) {
        for (int c = 0; c < mTable.getColumnCount(); c++) {
            if (header.equals(mTable.getColumnName(c))) {
                return c;
            }
        }
        return -1;
    }

    private List<Object[]> perBlockRows(List<Point3i> selected, SparseMatrix<Block> grid, boolean full) {
        List<Object[]> rows = new ArrayList<>();
        if (grid == null) {
            return rows;
        }
        for (Point3i p : selected) {
            Block b = grid.get(p);
            if (b == null) {
                continue;
            }
            mRowCells.add(p);
            short id = b.getBlockID();
            String pos = "(" + p.x + ", " + p.y + ", " + p.z + ")";
            String name = BlockGroups.BLOCK_NAMES.getOrDefault(id, BlockGroups.MOD_NAMES.getOrDefault(id, "?"));
            if (full) {
                rows.add(new Object[]{pos, id, name, (int) b.getOrientation(),
                    styleName(BlockTypeColors.getBlockStyle(id)), BlockTypeColors.getBlockSlab(id),
                    yesNo(BlockTypeColors.isTransparent(id)),
                    BlockTypeColors.BLOCK_INDIVIDUAL_SIDES.getOrDefault(id, 1),
                    (int) b.getHitPoints(), yesNo(b.isActive()), faceTex(id)});
            } else {
                rows.add(new Object[]{pos, id, name, (int) b.getOrientation(), yesNo(b.isActive())});
            }
        }
        return rows;
    }

    private boolean isTypesView() {
        return mDetailBox.getSelectedIndex() == 2;
    }

    /** The type key {@code id} is listed under in the Types view. */
    private static short typeKey(short id, boolean subShapes) {
        return subShapes ? id : BlockShapes.baseCube(BlockSlabs.baseOf(id));
    }

    /** Types view row click: selects every block of that row's type on the entity. */
    private void selectFocusedType() {
        int view = mTable.getSelectedRow();
        if (view < 0) {
            return;
        }
        int model = mTable.convertRowIndexToModel(view);
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null || model < 0 || model >= mRowTypes.size()) {
            return;
        }
        selectType(mRowTypes.get(model));
    }

    /** Replaces the selection with every block of type {@code key} on the entity. */
    private void selectType(short key) {
        List<Point3i> cells = cellsOfType(key);
        mFocusType = key;
        mFocusTypeCount = cells.size();
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        // Whole Entity mode would just reselect everything — a type pick is a block selection.
        sel.setMode(SelectionModel.Mode.BLOCKS);
        sel.select(cells);
    }

    /** Every cell on the entity whose block falls under type {@code key} (per the sub-shapes setting). */
    private List<Point3i> cellsOfType(short key) {
        List<Point3i> cells = new ArrayList<>();
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null) {
            return cells;
        }
        boolean subShapes = mSubShapes.isSelected();
        java.util.Map<Short, Boolean> matches = new java.util.HashMap<>(); // per-ID cache
        for (java.util.Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            Block b = grid.get(p);
            if (b != null && matches.computeIfAbsent(b.getBlockID(), id -> typeKey(id, subShapes) == key)) {
                cells.add(p);
            }
        }
        return cells;
    }

    // ------------------------------------------------------------------
    // Right-click menus
    // ------------------------------------------------------------------

    private void maybePopup(java.awt.event.MouseEvent e) {
        if (!e.isPopupTrigger()) {
            return;
        }
        int view = mTable.rowAtPoint(e.getPoint());
        if (view < 0) {
            return;
        }
        int model = mTable.convertRowIndexToModel(view);
        javax.swing.JPopupMenu menu;
        if (isTypesView()) {
            // Don't move the row highlight: in this view that would reselect the type
            // before the user picks, say, "Add to Selection".
            if (model >= mRowTypes.size()) {
                return;
            }
            menu = typeMenu(mRowTypes.get(model));
        } else {
            if (model >= mRowCells.size()) {
                return;
            }
            mTable.setRowSelectionInterval(view, view);   // focuses the block in the details pane
            menu = blockMenu(mRowCells.get(model));
        }
        if (menu != null) {
            menu.show(mTable, e.getX(), e.getY());
        }
    }

    /** Menu for a single block row (Basic / Full views). */
    private javax.swing.JPopupMenu blockMenu(Point3i p) {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        Block b = grid == null ? null : grid.get(p);
        if (b == null) {
            return null;
        }
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        short id = b.getBlockID();
        short key = typeKey(id, mSubShapes.isSelected());
        int selCount = sel.size();
        javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();

        m.add(item("Select Only This Block", () -> {
            sel.setMode(SelectionModel.Mode.BLOCKS);
            sel.select(List.of(p));
        }));
        m.add(item("Remove From Selection", () -> {
            sel.setMode(SelectionModel.Mode.BLOCKS);
            sel.removeAll(List.of(p));
        }));
        m.add(item("Select All " + nameOf(key), () -> selectType(key)));
        m.addSeparator();
        m.add(item("Use as Brush Material", () -> ToolController.get().setActiveBlockType(typeKey(id, false))));
        m.add(item("Copy Position", () -> copy(p.x + ", " + p.y + ", " + p.z)));
        m.add(item("Copy Block ID", () -> copy(String.valueOf(id))));
        m.addSeparator();
        addReplaceItem(m, "Replace Selected With ", sel::getSelected, selCount > 0);
        m.add(item("Delete Block", () -> deleteCells(List.of(p))));
        javax.swing.JMenuItem delSel = item("Delete Selected (" + String.format("%,d", selCount) + ")",
                () -> deleteCells(sel.getSelected()));
        delSel.setEnabled(selCount > 0);
        m.add(delSel);
        addActivationItems(m, grid, p, b, sel);
        addOperations(m);
        return m;
    }

    /**
     * Open / close a door (its whole group, as the game does) or switch an activatable block,
     * plus the same for the selection. Doors are closed while active.
     */
    private void addActivationItems(javax.swing.JPopupMenu m, SparseMatrix<Block> grid, Point3i p, Block b,
            SelectionModel sel) {
        short id = b.getBlockID();
        List<Point3i> selActivatable = new ArrayList<>();
        int selDoors = 0;
        if (sel.size() > 1) {
            for (Point3i q : sel.getSelected()) {
                Block sb = grid.get(q);
                if (sb != null && BlockTypeColors.canActivate(sb.getBlockID())) {
                    selActivatable.add(q);
                    if (BlockTypeColors.isDoor(sb.getBlockID())) {
                        selDoors++;
                    }
                }
            }
        }
        boolean here = BlockTypeColors.canActivate(id);
        if (!here && selActivatable.isEmpty()) {
            return;
        }
        m.addSeparator();
        if (BlockTypeColors.isDoor(id)) {
            List<Point3i> group = doorGroup(grid, p);
            boolean open = !b.isActive();
            String size = group.size() > 1 ? " (" + String.format("%,d", group.size()) + " blocks)" : "";
            m.add(item((open ? "Close Door" : "Open Door") + size, () -> setActive(group, open)));
            m.add(item("Open All Doors", () -> setActive(allDoors(grid), false)));
            m.add(item("Close All Doors", () -> setActive(allDoors(grid), true)));
        } else if (here) {
            m.add(item(b.isActive() ? "Deactivate" : "Activate", () -> setActive(List.of(p), !b.isActive())));
        }
        if (!selActivatable.isEmpty()) {
            String n = " (" + String.format("%,d", selActivatable.size()) + ")";
            boolean allDoors = selDoors == selActivatable.size();
            m.add(item((allDoors ? "Open Selected Doors" : "Deactivate Selected") + n,
                    () -> setActive(selActivatable, false)));
            m.add(item((allDoors ? "Close Selected Doors" : "Activate Selected") + n,
                    () -> setActive(selActivatable, true)));
        }
    }

    /** Most blocks a door group fills before stopping (the game's own bulk-fill cap). */
    private static final int MAX_DOOR_GROUP = 100_000;

    /** The door blocks touching {@code start} face-to-face, of any door type: what one activation opens in-game. */
    private static List<Point3i> doorGroup(SparseMatrix<Block> grid, Point3i start) {
        List<Point3i> out = new ArrayList<>();
        java.util.Set<Point3i> seen = new java.util.HashSet<>();
        java.util.ArrayDeque<Point3i> open = new java.util.ArrayDeque<>();
        seen.add(start);
        open.add(start);
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!open.isEmpty() && out.size() < MAX_DOOR_GROUP) {
            Point3i c = open.poll();
            out.add(c);
            for (int[] d : dirs) {
                Point3i n = new Point3i(c.x + d[0], c.y + d[1], c.z + d[2]);
                Block nb = grid.get(n);
                if (nb != null && BlockTypeColors.isDoor(nb.getBlockID()) && seen.add(n)) {
                    open.add(n);
                }
            }
        }
        return out;
    }

    /** Every door block on the entity. */
    private static List<Point3i> allDoors(SparseMatrix<Block> grid) {
        List<Point3i> out = new ArrayList<>();
        for (java.util.Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i q = it.next();
            Block qb = grid.get(q);
            if (qb != null && BlockTypeColors.isDoor(qb.getBlockID())) {
                out.add(q);
            }
        }
        return out;
    }

    /** Switches the blocks at {@code cells} on / off (doors: on = closed), as one undo step. */
    private void setActive(java.util.Collection<Point3i> cells, boolean active) {
        editCells(grid -> {
            boolean changed = false;
            for (Point3i q : cells) {
                Block qb = grid.get(q);
                if (qb != null && qb.isActive() != active) {
                    qb.setActive(active);
                    changed = true;
                }
            }
            return changed;
        });
    }

    /** Menu for a block-type row (Types view). */
    private javax.swing.JPopupMenu typeMenu(short key) {
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        String name = nameOf(key);
        javax.swing.JPopupMenu m = new javax.swing.JPopupMenu();

        m.add(item("Select All " + name, () -> selectType(key)));
        m.add(item("Add to Selection", () -> {
            sel.setMode(SelectionModel.Mode.BLOCKS);
            sel.addAll(cellsOfType(key));
        }));
        m.add(item("Remove From Selection", () -> {
            sel.setMode(SelectionModel.Mode.BLOCKS);
            sel.removeAll(cellsOfType(key));
        }));
        m.addSeparator();
        m.add(item("Use as Brush Material", () -> ToolController.get().setActiveBlockType(typeKey(key, false))));
        m.add(item("Copy Name", () -> copy(name)));
        m.add(item("Copy Block ID", () -> copy(String.valueOf(key))));
        m.addSeparator();
        addReplaceItem(m, "Replace All With ", () -> cellsOfType(key), true);
        m.add(item("Delete All " + name + "…", () -> {
            List<Point3i> cells = cellsOfType(key);
            int ok = javax.swing.JOptionPane.showConfirmDialog(this,
                    "Delete all " + String.format("%,d", cells.size()) + " " + name + " blocks?",
                    "Delete Blocks", javax.swing.JOptionPane.OK_CANCEL_OPTION);
            if (ok == javax.swing.JOptionPane.OK_OPTION) {
                deleteCells(cells);
            }
        }));
        addOperations(m);
        return m;
    }

    /** "Replace … With <brush material>", disabled when there's no material or no target. */
    private void addReplaceItem(javax.swing.JPopupMenu m, String prefix, Supplier<List<Point3i>> target,
            boolean enabled) {
        short material = ToolController.get().getActiveBlockType();
        String label = prefix + (material < 0 ? "Brush Material" : nameOf(material));
        javax.swing.JMenuItem it = item(label, () -> replaceCells(target.get(), material));
        it.setEnabled(enabled && material >= 0);
        if (material < 0) {
            it.setToolTipText("Pick a material in the Brush panel first");
        }
        m.add(it);
    }

    /** The editor's operations (the same plugins as the Operations menu), run on the current selection. */
    private void addOperations(javax.swing.JPopupMenu m) {
        java.util.Map<String, List<smc.smedit.mods.IBlocksPlugin>> byCategory =
                smc.smedit.ui.shelf.PluginCategories.byCategory();
        RenderPanel r = mRenderer.get();
        if (byCategory.isEmpty() || r == null) {
            return;
        }
        m.addSeparator();
        javax.swing.JMenu ops = new javax.swing.JMenu("Operations");
        for (java.util.Map.Entry<String, List<smc.smedit.mods.IBlocksPlugin>> e : byCategory.entrySet()) {
            javax.swing.JMenu sub = new javax.swing.JMenu(e.getKey());
            for (smc.smedit.mods.IBlocksPlugin plugin : e.getValue()) {
                sub.add(new javax.swing.JMenuItem(new smc.smedit.ui.act.plugin.BlocksPluginAction(r, plugin)));
            }
            ops.add(sub);
        }
        m.add(ops);
    }

    /** Removes the blocks at {@code cells} (never the ship core), as one undo step. */
    private void deleteCells(java.util.Collection<Point3i> cells) {
        List<Point3i> removed = new ArrayList<>();
        editCells(grid -> {
            for (Point3i p : new ArrayList<>(cells)) {
                Block b = grid.get(p);
                if (b != null && b.getBlockID() != Blocks.SHIP_CORE.getId()) {
                    grid.set(p, null);
                    removed.add(p);
                }
            }
            return !removed.isEmpty();
        });
        if (!removed.isEmpty()) {
            StarMadeLogic.getInstance().getSelection().removeAll(removed);
        }
    }

    /**
     * Repaints the blocks at {@code cells} with {@code material}, keeping each block's
     * shape / slab when the brush's "convert shapes" option is on (as Paint does).
     */
    private void replaceCells(java.util.Collection<Point3i> cells, short material) {
        boolean convert = ToolController.get().isConvertShapes();
        editCells(grid -> {
            boolean changed = false;
            for (Point3i p : cells) {
                Block b = grid.get(p);
                if (b == null || b.getBlockID() == Blocks.SHIP_CORE.getId()) {
                    continue;
                }
                short newId = convert ? ToolController.equivalentForm(material, b.getBlockID()) : material;
                if (newId >= 0 && newId != b.getBlockID()) {
                    b.setBlockID(newId);
                    changed = true;
                }
            }
            return changed;
        });
    }

    /** Runs a grid edit with an undo checkpoint, then remeshes and notifies listeners if it changed anything. */
    private void editCells(java.util.function.Predicate<SparseMatrix<Block>> edit) {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        RenderPanel r = mRenderer.get();
        if (grid == null) {
            return;
        }
        if (r != null && r.getUndoer() != null) {
            r.getUndoer().checkpoint(grid);
        }
        if (edit.test(grid)) {
            if (r != null) {
                r.updateTiles();
            }
            ToolController.get().fireEdited();
            rebuild();
        }
    }

    private static String nameOf(short id) {
        return BlockGroups.BLOCK_NAMES.getOrDefault(id, BlockGroups.MOD_NAMES.getOrDefault(id, "Block " + id));
    }

    private static javax.swing.JMenuItem item(String label, Runnable action) {
        javax.swing.JMenuItem it = new javax.swing.JMenuItem(label);
        it.addActionListener(e -> action.run());
        return it;
    }

    private static void copy(String text) {
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(text), null);
    }

    /**
     * One row per block type on the entity: ID, name, block count, total HP.
     * Unless {@code subShapes}, shape and slab variants are folded into their base block.
     * Covers the whole entity (not the selection) so a row click can select that type.
     */
    private List<Object[]> typeRows(SparseMatrix<Block> grid, boolean subShapes) {
        List<Object[]> rows = new ArrayList<>();
        if (grid == null) {
            return rows;
        }
        java.util.Map<Short, long[]> byId = new java.util.HashMap<>(); // id -> {count, hp}
        for (java.util.Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            Block b = grid.get(p);
            if (b == null) {
                continue;
            }
            long[] acc = byId.computeIfAbsent(b.getBlockID(), k -> new long[2]);
            acc[0]++;
            acc[1] += b.getHitPoints();
        }
        if (!subShapes) {
            java.util.Map<Short, long[]> merged = new java.util.HashMap<>();
            for (java.util.Map.Entry<Short, long[]> e : byId.entrySet()) {
                short base = typeKey(e.getKey(), false);
                long[] acc = merged.computeIfAbsent(base, k -> new long[2]);
                acc[0] += e.getValue()[0];
                acc[1] += e.getValue()[1];
            }
            byId = merged;
        }
        for (java.util.Map.Entry<Short, long[]> e : byId.entrySet()) {
            short id = e.getKey();
            String name = BlockGroups.BLOCK_NAMES.getOrDefault(id, BlockGroups.MOD_NAMES.getOrDefault(id, "?"));
            mRowTypes.add(id);
            rows.add(new Object[]{id, name, (int) e.getValue()[0], e.getValue()[1]});
        }
        return rows;
    }

    private int distinctTypeCount(List<Point3i> selected, SparseMatrix<Block> grid) {
        if (grid == null) {
            return 0;
        }
        java.util.Set<Short> ids = new java.util.HashSet<>();
        for (Point3i p : selected) {
            Block b = grid.get(p);
            if (b != null) {
                ids.add(b.getBlockID());
            }
        }
        return ids.size();
    }

    private long totalHp(List<Point3i> selected, SparseMatrix<Block> grid) {
        if (grid == null) {
            return 0;
        }
        long hp = 0;
        for (Point3i p : selected) {
            Block b = grid.get(p);
            if (b != null) {
                hp += b.getHitPoints();
            }
        }
        return hp;
    }

    /**
     * Sizes each column to fit its header and cells (up to a cap; overflow scrolls
     * horizontally). Columns stay user-resizable — this just gives a readable
     * starting width so the full name / face-texture list isn't truncated.
     */
    private void packColumns() {
        for (int col = 0; col < mTable.getColumnCount(); col++) {
            TableColumn column = mTable.getColumnModel().getColumn(col);
            TableCellRenderer hr = column.getHeaderRenderer();
            if (hr == null) {
                hr = mTable.getTableHeader().getDefaultRenderer();
            }
            int width = hr.getTableCellRendererComponent(mTable, column.getHeaderValue(), false, false, -1, col)
                    .getPreferredSize().width;
            for (int row = 0; row < mTable.getRowCount(); row++) {
                Component c = mTable.prepareRenderer(mTable.getCellRenderer(row, col), row, col);
                width = Math.max(width, c.getPreferredSize().width);
            }
            width += 14; // breathing room (+ dot for the Name column)
            column.setPreferredWidth(Math.min(width, 600));
        }
    }

    private void applyFilter() {
        RowSorter<?> rs = mTable.getRowSorter();
        if (!(rs instanceof TableRowSorter)) {
            return;
        }
        @SuppressWarnings("unchecked")
        TableRowSorter<DefaultTableModel> sorter = (TableRowSorter<DefaultTableModel>) rs;
        String txt = mFilter.getText().trim();
        if (txt.isEmpty()) {
            sorter.setRowFilter(null);
        } else {
            try {
                sorter.setRowFilter(RowFilter.regexFilter("(?i)" + Pattern.quote(txt)));
            } catch (RuntimeException ex) {
                sorter.setRowFilter(null);
            }
        }
    }

    private static String styleName(int style) {
        switch (style) {
            case BlockTypeColors.STYLE_NORMAL: return "Normal";
            case BlockTypeColors.STYLE_WEDGE: return "Wedge";
            case BlockTypeColors.STYLE_CORNER: return "Corner";
            case BlockTypeColors.STYLE_SPRITE: return "Sprite";
            case BlockTypeColors.STYLE_TETRA: return "Tetra";
            case BlockTypeColors.STYLE_HEPTA: return "Hepta";
            case BlockTypeColors.STYLE_NORMAL24: return "Normal24";
            case BlockTypeColors.STYLE_INNER_CORNER: return "Inner Corner";
            default: return String.valueOf(style);
        }
    }

    private static String faceTex(short id) {
        short[] f = BlockTypeColors.BLOCK_TEXTURE_IDS_PER_FACE.get(id);
        if (f == null) {
            Integer t = BlockTypeColors.BLOCK_TEXTURE_IDS.get(id);
            return t == null ? "" : String.valueOf(t);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < f.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(f[i]);
        }
        return sb.toString();
    }

    private static String yesNo(boolean b) {
        return b ? "Yes" : "";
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

    /** A rounded summary pill like the prototype's chips: bold value + muted unit. */
    private static final class Chip extends JLabel {
        Chip() {
            setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
            setForeground(muted());
        }

        void set(long value, String unit) {
            setText("<html><b>" + String.format("%,d", value) + "</b> " + unit + "</html>");
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(hairline());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(g);
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }
    }

    /** Small rounded colour square drawn before the block name. */
    private static final class SquareIcon implements Icon {
        private final Color color;

        SquareIcon(Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(color);
            g2.fillRoundRect(x, y, 10, 10, 3, 3);
            g2.setColor(hairline());
            g2.drawRoundRect(x, y, 10, 10, 3, 3);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 12;
        }

        @Override
        public int getIconHeight() {
            return 10;
        }
    }

    /** Name-column renderer that prefixes each row with the block type's colour. */
    private static final class ColorDotRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean sel,
                boolean focus, int row, int col) {
            super.getTableCellRendererComponent(table, value, sel, focus, row, col);
            Object idVal = null;
            for (int c = 0; c < table.getColumnCount(); c++) {
                if ("ID".equals(table.getColumnName(c))) {
                    idVal = table.getValueAt(row, c);
                    break;
                }
            }
            if (idVal instanceof Number) {
                setIcon(new SquareIcon(BlockTypeColors.getFillColor(((Number) idVal).shortValue())));
            } else {
                setIcon(null);
            }
            return this;
        }
    }

    /** DocumentListener that runs one action on any text change. */
    private static final class SimpleDoc implements DocumentListener {
        private final Runnable action;

        SimpleDoc(Runnable action) {
            this.action = action;
        }

        @Override
        public void insertUpdate(DocumentEvent e) {
            action.run();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            action.run();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            action.run();
        }
    }
}
