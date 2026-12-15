package smc.smedit.ui.keymap;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * The Keymap tab of Preferences: pick a preset, search the commands, and record,
 * clear or reset a command's keys. Edits are held here until {@link #commit()}
 * (OK / Apply), which applies them live and saves them.
 */
@SuppressWarnings("serial")
public class KeymapPanel extends JPanel {

    private static final String[] CATEGORY_ORDER = {"File", "Edit", "Entity", "View", "Tools", "Brush", "Camera", "Operations"};
    private static final Color CONFLICT = new Color(0xE0, 0x52, 0x52);

    private final List<Command> all;
    private final List<Command> rows = new ArrayList<>();
    private KeymapPreset preset;
    private final Map<String, List<KeyStroke>> overrides;
    private final Set<String> conflicted = new HashSet<>();

    private final JComboBox<KeymapPreset> presetCombo = new JComboBox<>(KeymapPreset.values());
    private final JTextField search = new JTextField(18);
    private final Model model = new Model();
    private final JTable table = new JTable(model);

    public KeymapPanel() {
        super(new BorderLayout(0, 6));
        setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        Keymap km = Keymap.get();
        preset = km.preset();
        overrides = km.overrides();
        all = new ArrayList<>(km.commands());
        all.sort(Comparator.comparingInt(KeymapPanel::categoryRank));

        // --- top: preset + search ---
        JPanel top = new JPanel(new BorderLayout(8, 0));
        JPanel presetRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        presetRow.add(new JLabel("Preset:"));
        presetCombo.setSelectedItem(preset);
        presetCombo.addActionListener(e -> switchPreset());
        presetRow.add(presetCombo);
        top.add(presetRow, BorderLayout.WEST);
        search.putClientProperty("JTextField.placeholderText", "Search commands or keys");
        search.putClientProperty("JTextField.showClearButton", true);
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refilter();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refilter();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refilter();
            }
        });
        top.add(search, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);

        // --- table ---
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(1).setPreferredWidth(130);
        table.getColumnModel().getColumn(2).setPreferredWidth(170);
        table.setDefaultRenderer(Object.class, new Renderer());
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    record(false);
                }
            }
        });
        JScrollPane scroll = new JScrollPane(table);
        scroll.setPreferredSize(new Dimension(560, 320));
        add(scroll, BorderLayout.CENTER);

        // --- buttons + note ---
        JPanel south = new JPanel(new BorderLayout());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        buttons.add(button("Set Key…", "Record a new key, replacing the current ones (or double-click a row)",
                () -> record(false)));
        buttons.add(button("Add Key…", "Record an extra key for this command", () -> record(true)));
        buttons.add(button("Clear", "Unbind this command", this::clearSelected));
        buttons.add(button("Reset", "Back to the preset's keys for this command", this::resetSelected));
        buttons.add(button("Reset All", "Discard every custom binding", this::resetAll));
        south.add(buttons, BorderLayout.NORTH);
        JLabel note = new JLabel("<html>Single keys (no Ctrl / Alt / " + (KeyStrokes.isMac() ? "Cmd" : "Meta")
                + ") work while the viewport has focus. Bold = customised, red = conflict.</html>");
        note.setEnabled(false);
        note.setBorder(BorderFactory.createEmptyBorder(6, 4, 0, 4));
        south.add(note, BorderLayout.SOUTH);
        add(south, BorderLayout.SOUTH);

        refilter();
    }

    /** Applies the edited preset + overrides live and saves them. */
    public void commit() {
        Keymap.get().apply(preset, overrides);
    }

    // ------------------------------------------------------------------
    // Editing
    // ------------------------------------------------------------------

    private List<KeyStroke> bindings(String id) {
        return Keymap.resolve(preset, overrides, id);
    }

    private Command selected() {
        int r = table.getSelectedRow();
        return r < 0 ? null : rows.get(table.convertRowIndexToModel(r));
    }

    private void switchPreset() {
        KeymapPreset chosen = (KeymapPreset) presetCombo.getSelectedItem();
        if (chosen == null || chosen == preset) {
            return;
        }
        if (!overrides.isEmpty()) {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Switch to the " + chosen + " preset?\nYour " + overrides.size()
                            + " custom binding(s) will be cleared.",
                    "Switch Keymap Preset", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) {
                presetCombo.setSelectedItem(preset);
                return;
            }
        }
        preset = chosen;
        overrides.clear();
        refresh();
    }

    private void record(boolean add) {
        Command c = selected();
        if (c == null) {
            return;
        }
        KeyStroke ks = KeyCapture.capture(SwingUtilities.getWindowAncestor(this), c);
        if (ks == null) {
            return;
        }
        List<KeyStroke> current = bindings(c.id());
        if (add && current.contains(ks)) {
            return;
        }
        List<Keymap.Conflict> conflicts = Keymap.conflicts(all, this::bindings, c, ks);
        if (!conflicts.isEmpty()) {
            StringBuilder msg = new StringBuilder(KeyStrokes.display(ks)).append(" is already used by:\n");
            for (Keymap.Conflict k : conflicts) {
                msg.append("    ").append(k.command()).append("  (").append(KeyStrokes.display(k.stroke())).append(")\n");
            }
            msg.append("\nReassign it to ").append(c.name()).append("?");
            int answer = JOptionPane.showConfirmDialog(this, msg.toString(), "Shortcut Conflict",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) {
                return;
            }
            for (Keymap.Conflict k : conflicts) {
                List<KeyStroke> theirs = new ArrayList<>(bindings(k.command().id()));
                theirs.remove(k.stroke());
                setOverride(k.command().id(), theirs);
            }
        }
        List<KeyStroke> next = add ? new ArrayList<>(current) : new ArrayList<>();
        next.add(ks);
        setOverride(c.id(), next);
        refresh();
    }

    private void clearSelected() {
        Command c = selected();
        if (c != null) {
            setOverride(c.id(), List.of());
            refresh();
        }
    }

    private void resetSelected() {
        Command c = selected();
        if (c != null) {
            overrides.remove(c.id());
            refresh();
        }
    }

    private void resetAll() {
        if (overrides.isEmpty()) {
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this,
                "Discard all " + overrides.size() + " custom binding(s) and use the " + preset + " keys?",
                "Reset All Bindings", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer == JOptionPane.OK_OPTION) {
            overrides.clear();
            refresh();
        }
    }

    /** Stores an override, or drops it when it equals the preset default. */
    private void setOverride(String id, List<KeyStroke> keys) {
        if (keys.equals(preset.defaults(id))) {
            overrides.remove(id);
        } else {
            overrides.put(id, List.copyOf(keys));
        }
    }

    // ------------------------------------------------------------------
    // Table
    // ------------------------------------------------------------------

    private void refresh() {
        conflicted.clear();
        Map<String, List<KeyStroke>> cache = new HashMap<>();
        for (Command c : all) {
            cache.put(c.id(), bindings(c.id()));
        }
        for (Command c : all) {
            for (KeyStroke ks : cache.get(c.id())) {
                if (!Keymap.conflicts(all, cache::get, c, ks).isEmpty()) {
                    conflicted.add(c.id());
                }
            }
        }
        Command keep = selected();
        model.fireTableDataChanged();
        if (keep != null) {
            int i = rows.indexOf(keep);
            if (i >= 0) {
                table.getSelectionModel().setSelectionInterval(i, i);
            }
        }
    }

    private void refilter() {
        String q = search.getText().trim().toLowerCase(Locale.ROOT);
        rows.clear();
        for (Command c : all) {
            String hay = (c.name() + " " + c.category() + " " + KeyStrokes.display(bindings(c.id())))
                    .toLowerCase(Locale.ROOT);
            if (q.isEmpty() || hay.contains(q)) {
                rows.add(c);
            }
        }
        refresh();
    }

    private static int categoryRank(Command c) {
        for (int i = 0; i < CATEGORY_ORDER.length; i++) {
            if (c.category().startsWith(CATEGORY_ORDER[i])) {
                return i;
            }
        }
        return CATEGORY_ORDER.length;
    }

    private static JButton button(String text, String tip, Runnable r) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.addActionListener(e -> r.run());
        return b;
    }

    private final class Model extends AbstractTableModel {
        private final String[] cols = {"Command", "Category", "Keys"};

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return cols.length;
        }

        @Override
        public String getColumnName(int c) {
            return cols[c];
        }

        @Override
        public Object getValueAt(int r, int c) {
            Command cmd = rows.get(r);
            switch (c) {
                case 0:
                    return cmd.name();
                case 1:
                    return cmd.category();
                default:
                    return KeyStrokes.display(bindings(cmd.id()));
            }
        }
    }

    private final class Renderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus,
                int row, int col) {
            super.getTableCellRendererComponent(t, value, selected, focus, row, col);
            Command cmd = rows.get(t.convertRowIndexToModel(row));
            boolean custom = overrides.containsKey(cmd.id());
            setFont(getFont().deriveFont(col == 2 && custom ? Font.BOLD : Font.PLAIN));
            if (!selected) {
                setForeground(col == 2 && conflicted.contains(cmd.id()) ? CONFLICT : t.getForeground());
            }
            setToolTipText(col == 2 && conflicted.contains(cmd.id()) ? "Shares a key with another command" : null);
            return this;
        }
    }

    // ------------------------------------------------------------------
    // Key capture
    // ------------------------------------------------------------------

    /** A small modal prompt that records one key stroke. */
    static final class KeyCapture {

        private KeyCapture() {
        }

        /** The stroke pressed, or null if cancelled (Esc / closed). */
        static KeyStroke capture(Window owner, Command c) {
            JDialog d = new JDialog(owner, "Set Key", Dialog.ModalityType.APPLICATION_MODAL);
            boolean hold = c.kind() == Command.Kind.HOLD;
            JLabel prompt = new JLabel("<html><div style='text-align:center'>Press the new key for<br><b>"
                    + c.name() + "</b>"
                    + (hold ? "<br><small>(camera keys take no modifiers; Shift flies faster)</small>" : "")
                    + "<br><br><small>Esc cancels</small></div></html>", SwingConstants.CENTER);
            prompt.setBorder(BorderFactory.createEmptyBorder(16, 28, 16, 28));
            prompt.setFocusable(true);
            prompt.setFocusTraversalKeysEnabled(false); // let Tab be recorded
            Color fg = UIManager.getColor("Label.foreground");
            if (fg != null) {
                prompt.setForeground(fg);
            }
            KeyStroke[] out = new KeyStroke[1];
            prompt.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    e.consume();
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE && e.getModifiersEx() == 0) {
                        d.dispose();
                        return;
                    }
                    KeyStroke ks = KeyStrokes.of(e);
                    if (ks == null) {
                        return; // a lone modifier: wait for the real key
                    }
                    out[0] = hold ? KeyStrokes.of(ks.getKeyCode(), 0) : ks;
                    d.dispose();
                }
            });
            d.add(prompt);
            d.pack();
            d.setResizable(false);
            d.setLocationRelativeTo(owner);
            d.addWindowListener(new WindowAdapter() {
                @Override
                public void windowOpened(WindowEvent e) {
                    prompt.requestFocusInWindow();
                }
            });
            d.setVisible(true);
            return out[0];
        }
    }
}
