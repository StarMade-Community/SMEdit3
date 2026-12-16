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
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableRowSorter;
import javax.swing.tree.DefaultMutableTreeNode;

import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.ui.logic.ShipTreeLogic;

/**
 * Picks a blueprint or world entity to open or import: a flat, sortable table of every ship
 * with a live name filter and a source filter. The last filter and sort are kept for the
 * next time it opens.
 */
@SuppressWarnings("serial")
public class ShipChooser extends JDialog {

    private static final String ALL_SOURCES = "All sources";
    private static final String ALL_TYPES = "All types";

    // Remembered between openings (per run).
    private static String sLastQuery = "";
    private static String sLastSource = ALL_SOURCES;
    private static String sLastType = ALL_TYPES;
    private static List<? extends RowSorter.SortKey> sLastSort;

    private ShipSpec mSelected;

    private final ShipTableModel mModel;
    private final JTable mTable;
    private final TableRowSorter<ShipTableModel> mSorter;
    private final JTextField mSearch;
    private final JComboBox<String> mSource;
    private final JComboBox<String> mType;
    private final JLabel mCount;
    private final JButton mOk;

    public ShipChooser(JFrame base) {
        super(base, "Choose Ship", Dialog.ModalityType.DOCUMENT_MODAL);
        mModel = new ShipTableModel(collectRows());

        // --- filter bar
        mSearch = new JTextField(sLastQuery, 24);
        mSearch.putClientProperty("JTextField.placeholderText", "Search by name…");
        mSearch.putClientProperty("JTextField.showClearButton", true);
        mSearch.putClientProperty("JTextField.variant", "search");
        mSource = new JComboBox<>(distinct(ALL_SOURCES, true));
        mSource.setSelectedItem(sLastSource);
        mType = new JComboBox<>(distinct(ALL_TYPES, false));
        mType.setSelectedItem(sLastType);
        mCount = new JLabel();

        JPanel filters = new JPanel();
        filters.setLayout(new BoxLayout(filters, BoxLayout.X_AXIS));
        filters.setBorder(BorderFactory.createEmptyBorder(8, 8, 6, 8));
        filters.add(mSearch);
        filters.add(Box.createHorizontalStrut(6));
        filters.add(mSource);
        filters.add(Box.createHorizontalStrut(6));
        filters.add(mType);

        // --- table
        mTable = new JTable(mModel);
        mTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        mTable.setFillsViewportHeight(true);
        mTable.setShowGrid(false);
        mTable.setAutoCreateRowSorter(false);
        mSorter = new TableRowSorter<>(mModel);
        mSorter.setComparator(ShipTableModel.COL_NAME, String.CASE_INSENSITIVE_ORDER);
        mSorter.setSortsOnUpdates(true);
        mTable.setRowSorter(mSorter);
        if (sLastSort != null) {
            mSorter.setSortKeys(sLastSort);
        } else {
            mSorter.setSortKeys(List.of(new RowSorter.SortKey(ShipTableModel.COL_NAME, SortOrder.ASCENDING)));
        }
        mTable.getColumnModel().getColumn(ShipTableModel.COL_NAME).setPreferredWidth(360);
        mTable.getColumnModel().getColumn(ShipTableModel.COL_SOURCE).setPreferredWidth(140);
        mTable.getColumnModel().getColumn(ShipTableModel.COL_TYPE).setPreferredWidth(100);
        mTable.getColumnModel().getColumn(ShipTableModel.COL_MODIFIED).setPreferredWidth(150);
        mTable.getColumnModel().getColumn(ShipTableModel.COL_MODIFIED).setCellRenderer(new DateRenderer());

        // --- buttons
        mOk = new JButton("Open");
        JButton cancel = new JButton("Cancel");
        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(4, 8, 6, 8));
        JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        buttonBar.add(cancel);
        buttonBar.add(mOk);
        south.add(BorderLayout.WEST, mCount);
        south.add(BorderLayout.EAST, buttonBar);

        JPanel client = new JPanel(new BorderLayout());
        client.add(BorderLayout.NORTH, filters);
        JScrollPane scroll = new JScrollPane(mTable);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        client.add(BorderLayout.CENTER, scroll);
        client.add(BorderLayout.SOUTH, south);
        setContentPane(client);
        getRootPane().setDefaultButton(mOk);

        // --- link
        mSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { applyFilter(); }
            @Override public void removeUpdate(DocumentEvent e) { applyFilter(); }
            @Override public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });
        mSource.addActionListener(ev -> applyFilter());
        mType.addActionListener(ev -> applyFilter());
        // Arrow keys in the search box move the table selection, so you can type then pick.
        mSearch.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                int code = e.getKeyCode();
                if (code == KeyEvent.VK_DOWN || code == KeyEvent.VK_UP
                        || code == KeyEvent.VK_PAGE_DOWN || code == KeyEvent.VK_PAGE_UP) {
                    moveSelection(code);
                    e.consume();
                }
            }
        });
        mTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && mTable.rowAtPoint(e.getPoint()) >= 0) {
                    doOK();
                }
            }
        });
        // Enter in the table opens rather than moving to the next row.
        mTable.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "smedit.open");
        mTable.getActionMap().put("smedit.open", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                doOK();
            }
        });
        getRootPane().registerKeyboardAction(ev -> doCancel(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        mTable.getSelectionModel().addListSelectionListener(ev -> mOk.setEnabled(mTable.getSelectedRow() >= 0));
        mOk.addActionListener(ev -> doOK());
        cancel.addActionListener(ev -> doCancel());

        applyFilter();
        setSize(820, 560);
        setLocationRelativeTo(base);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                mSearch.requestFocusInWindow();
                mSearch.selectAll();
            }
        });
    }

    private static List<Row> collectRows() {
        List<Row> rows = new ArrayList<>();
        DefaultMutableTreeNode root = ShipTreeLogic.getShipTree();
        for (Enumeration<?> groups = root.children(); groups.hasMoreElements();) {
            DefaultMutableTreeNode group = (DefaultMutableTreeNode) groups.nextElement();
            String source = String.valueOf(group.getUserObject());
            for (Enumeration<?> items = group.children(); items.hasMoreElements();) {
                Object o = ((DefaultMutableTreeNode) items.nextElement()).getUserObject();
                if (o instanceof ShipSpec spec) {
                    rows.add(new Row(spec, source, typeOf(spec), modifiedOf(spec)));
                }
            }
        }
        return rows;
    }

    private static String typeOf(ShipSpec spec) {
        return spec.getClassification() != null ? spec.getClassification().toString() : "";
    }

    private static Date modifiedOf(ShipSpec spec) {
        File f = spec.getFile();
        if (f == null && spec.getEntity() != null) {
            f = spec.getEntity().getFile();
        }
        if (f == null) {
            return null;
        }
        // A blueprint folder's own time doesn't change when its files are rewritten.
        File header = new File(f, "header.smbph");
        long t = header.isFile() ? header.lastModified() : f.lastModified();
        return t > 0 ? new Date(t) : null;
    }

    private String[] distinct(String all, boolean source) {
        List<String> values = new ArrayList<>();
        values.add(all);
        for (Row r : mModel.mRows) {
            String v = source ? r.source : r.type;
            if (!v.isEmpty() && !values.contains(v)) {
                values.add(v);
            }
        }
        return values.toArray(new String[0]);
    }

    private void applyFilter() {
        String query = mSearch.getText().trim().toLowerCase(Locale.ROOT);
        String source = (String) mSource.getSelectedItem();
        String type = (String) mType.getSelectedItem();
        String[] terms = query.isEmpty() ? new String[0] : query.split("\\s+");
        mSorter.setRowFilter(new RowFilter<ShipTableModel, Integer>() {
            @Override
            public boolean include(Entry<? extends ShipTableModel, ? extends Integer> entry) {
                Row r = mModel.mRows.get(entry.getIdentifier());
                if (source != null && !ALL_SOURCES.equals(source) && !source.equals(r.source)) {
                    return false;
                }
                if (type != null && !ALL_TYPES.equals(type) && !type.equals(r.type)) {
                    return false;
                }
                // Every word must appear somewhere in the name, in any order.
                for (String t : terms) {
                    if (!r.lowerName.contains(t)) {
                        return false;
                    }
                }
                return true;
            }
        });
        int shown = mTable.getRowCount();
        mCount.setText(shown == mModel.getRowCount()
                ? shown + " ships"
                : shown + " of " + mModel.getRowCount() + " ships");
        if (shown > 0 && mTable.getSelectedRow() < 0) {
            mTable.setRowSelectionInterval(0, 0);
        }
        mOk.setEnabled(mTable.getSelectedRow() >= 0);
    }

    private void moveSelection(int keyCode) {
        int n = mTable.getRowCount();
        if (n == 0) {
            return;
        }
        int page = Math.max(1, mTable.getVisibleRect().height / Math.max(1, mTable.getRowHeight()) - 1);
        int row = mTable.getSelectedRow();
        row = switch (keyCode) {
            case KeyEvent.VK_DOWN -> row + 1;
            case KeyEvent.VK_UP -> row - 1;
            case KeyEvent.VK_PAGE_DOWN -> row + page;
            default -> row - page;
        };
        row = Math.max(0, Math.min(n - 1, row));
        mTable.setRowSelectionInterval(row, row);
        mTable.scrollRectToVisible(mTable.getCellRect(row, 0, true));
    }

    private void remember() {
        sLastQuery = mSearch.getText();
        sLastSource = (String) mSource.getSelectedItem();
        sLastType = (String) mType.getSelectedItem();
        sLastSort = new ArrayList<>(mSorter.getSortKeys());
    }

    private void doOK() {
        int view = mTable.getSelectedRow();
        if (view < 0) {
            return; // nothing picked yet: keep the chooser open
        }
        mSelected = mModel.mRows.get(mTable.convertRowIndexToModel(view)).spec;
        remember();
        setVisible(false);
        dispose();
    }

    private void doCancel() {
        mSelected = null;
        remember();
        setVisible(false);
        dispose();
    }

    public ShipSpec getSelected() {
        return mSelected;
    }

    public void setSelected(ShipSpec selected) {
        mSelected = selected;
    }

    private record Row(ShipSpec spec, String source, String type, Date modified, String lowerName) {
        Row(ShipSpec spec, String source, String type, Date modified) {
            this(spec, source, type, modified,
                    spec.getName() == null ? "" : spec.getName().toLowerCase(Locale.ROOT));
        }
    }

    private static final class ShipTableModel extends AbstractTableModel {
        static final int COL_NAME = 0;
        static final int COL_SOURCE = 1;
        static final int COL_TYPE = 2;
        static final int COL_MODIFIED = 3;
        private static final String[] NAMES = {"Name", "Source", "Type", "Modified"};

        final List<Row> mRows;

        ShipTableModel(List<Row> rows) {
            mRows = rows;
        }

        @Override public int getRowCount() { return mRows.size(); }
        @Override public int getColumnCount() { return NAMES.length; }
        @Override public String getColumnName(int c) { return NAMES[c]; }

        @Override
        public Class<?> getColumnClass(int c) {
            return c == COL_MODIFIED ? Date.class : String.class;
        }

        @Override
        public Object getValueAt(int r, int c) {
            Row row = mRows.get(r);
            return switch (c) {
                case COL_NAME -> row.spec.getName();
                case COL_SOURCE -> row.source;
                case COL_TYPE -> row.type;
                default -> row.modified;
            };
        }
    }

    private static final class DateRenderer extends DefaultTableCellRenderer {
        private final DateFormat mFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setText(value instanceof Date d ? mFormat.format(d) : "");
            return this;
        }
    }
}
