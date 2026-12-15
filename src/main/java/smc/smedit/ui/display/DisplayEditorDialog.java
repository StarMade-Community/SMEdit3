package smc.smedit.ui.display;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import smc.smedit.ui.dock.SplitMemory;

/**
 * Edits a display module's text with the controls the game's sign editor has: text size and colour
 * for the selection, the sign's background, hologram, position, rotation and background size, a
 * list of tags to insert, and a preview. Every control writes the same {@code <style>} tags the
 * game's editor writes, so the text stays plain and editable by hand.
 */
@SuppressWarnings("serial")
public final class DisplayEditorDialog extends JDialog {

    private static final String DEFAULT_COLOR = "#FFFFFF";
    private static final String DEFAULT_SIZE = "-1";

    private final JTextArea mText = new JTextArea(10, 48);
    private final DisplayPreview mPreview = new DisplayPreview();
    private final JComboBox<String> mBackground = new JComboBox<>(new String[]{"Blue", "Red", "Green", "Yellow", "Purple", "None"});
    private final JCheckBox mHologram = new JCheckBox("Hologram");
    private final JLabel mCounter = new JLabel();
    private final JButton mSave = new JButton("Save");
    private final List<Runnable> mSyncers = new ArrayList<>();
    private JComponent mTagPanel;
    private boolean mSyncing;
    private String mResult;

    /**
     * @param title what's being edited, e.g. "Display Module at (16, 18, 20)"
     * @param variables variable names already {@code [set:]} on this entity, offered as {@code [var:]} tags
     */
    public DisplayEditorDialog(Window owner, String title, String text, Set<String> variables) {
        super(owner, "Edit Display — " + title, ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        mText.setText(text == null ? "" : text);
        mText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, mText.getFont().getSize()));
        mText.setLineWrap(false);
        mText.setTabSize(4);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(buildToolbar(), BorderLayout.NORTH);

        JScrollPane textScroll = new JScrollPane(mText);
        JPanel previewBox = new JPanel(new BorderLayout(0, 4));
        JLabel previewLabel = caption("Preview (position and rotation aren't drawn; [tags] show their name)");
        previewBox.add(previewLabel, BorderLayout.NORTH);
        previewBox.add(mPreview, BorderLayout.CENTER);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, textScroll, previewBox);
        split.setResizeWeight(0.5);
        split.setBorder(null);
        SplitMemory.remember(split, "displayEditor.preview");
        root.add(split, BorderLayout.CENTER);

        mTagPanel = buildTagPanel(variables);
        mTagPanel.setVisible(false);
        root.add(mTagPanel, BorderLayout.EAST);
        root.add(buildFooter(), BorderLayout.SOUTH);
        setContentPane(root);

        mText.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                syncFromText();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                syncFromText();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                syncFromText();
            }
        });
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        syncFromText();
        pack();
        setMinimumSize(new Dimension(640, 560));
        setLocationRelativeTo(owner);
    }

    /** Shows the editor; returns the new text, or null when cancelled. */
    public String showDialog() {
        mText.requestFocusInWindow();
        setVisible(true);
        return mResult;
    }

    // ------------------------------------------------------------------ toolbar

    private JComponent buildToolbar() {
        JPanel bar = new JPanel();
        bar.setLayout(new BoxLayout(bar, BoxLayout.Y_AXIS));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JComboBox<String> size = new JComboBox<>();
        size.addItem("Text size…");
        size.addItem("Normal");
        for (int px : DisplayTags.SIZES) {
            size.addItem(px + " pixels");
        }
        size.setToolTipText("Size of the selected text, or of everything after the caret");
        size.addActionListener(e -> {
            int i = size.getSelectedIndex();
            if (i <= 0) {
                return;
            }
            setForSelection("f", i == 1 ? DEFAULT_SIZE : String.valueOf(i - 2), DEFAULT_SIZE);
            size.setSelectedIndex(0);
        });
        row1.add(size);

        row1.add(new JLabel("Background"));
        mBackground.addActionListener(e -> {
            if (!mSyncing) {
                setForSign("bg", DisplayTags.BACKGROUNDS[mBackground.getSelectedIndex()]);
            }
        });
        row1.add(mBackground);

        mHologram.setToolTipText("Screen lines over the background and text");
        mHologram.addActionListener(e -> {
            if (!mSyncing) {
                setForSign("h", String.valueOf(mHologram.isSelected()));
            }
        });
        row1.add(mHologram);

        JButton reset = new JButton("Reset all");
        reset.setToolTipText("Reset position, rotation and background size");
        reset.addActionListener(e -> {
            for (String key : new String[]{"o", "r"}) {
                if (forSign(key) != null) {
                    setForSign(key, "0:0:0");
                }
            }
            if (forSign("bgs") != null) {
                setForSign("bgs", "1");
            }
        });
        row1.add(reset);

        JToggleButton tags = new JToggleButton("Tags ▸");
        tags.setToolTipText("All tags and variables; double-click one to put it in at the caret");
        tags.addActionListener(e -> {
            mTagPanel.setVisible(tags.isSelected());
            tags.setText(tags.isSelected() ? "Tags ◂" : "Tags ▸");
            pack();
        });
        row1.add(tags);
        row1.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.add(row1);
        bar.add(Box.createVerticalStrut(6));

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        row2.add(new JLabel("Color"));
        for (int i = 0; i < DisplayTags.COLORS.length; i++) {
            String hex = DisplayTags.COLORS[i];
            JButton swatch = new JButton();
            swatch.setPreferredSize(new Dimension(22, 20));
            swatch.setBackground(Color.decode(hex));
            swatch.setOpaque(true);
            swatch.setBorder(BorderFactory.createLineBorder(hairline()));
            swatch.setFocusable(false);
            swatch.setToolTipText(DisplayTags.COLOR_NAMES[i] + " — color of the selected text, or of everything after the caret");
            swatch.addActionListener(e -> setForSelection("c", hex, DEFAULT_COLOR));
            row2.add(swatch);
        }
        JButton more = new JButton("More…");
        more.addActionListener(e -> {
            String now = DisplayStyleText.valueAt(mText.getText(), "c", mText.getSelectionStart());
            Color picked = JColorChooser.showDialog(this, "Text color",
                    DisplayPreview.parseColor(now == null ? DEFAULT_COLOR : now, Color.WHITE));
            if (picked != null) {
                setForSelection("c", String.format("#%02X%02X%02X", picked.getRed(), picked.getGreen(), picked.getBlue()),
                        DEFAULT_COLOR);
            }
        });
        row2.add(more);
        row2.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.add(row2);
        bar.add(Box.createVerticalStrut(6));

        JPanel sliders = new JPanel(new GridLayout(1, 2, 16, 0));
        JPanel left = new JPanel(new GridBagLayout());
        JPanel right = new JPanel(new GridBagLayout());
        String[] moves = {"Out", "Up", "Side"};
        String[] turns = {"Turn X", "Turn Y", "Turn Z"};
        for (int i = 0; i < 3; i++) {
            int axis = i;
            addSlider(left, i, moves[i], -10, 10, 0.05, () -> axes("o")[axis], v -> setAxis("o", axis, v), 0);
            addSlider(right, i, turns[i], -180, 180, 1, () -> axes("r")[axis], v -> setAxis("r", axis, v), 0);
        }
        addSlider(left, 3, "Width", 0.1, 16, 0.05, () -> bgSize()[0], v -> setBgSize(0, v), 1);
        addSlider(right, 3, "Height", 0.1, 16, 0.05, () -> bgSize()[1], v -> setBgSize(1, v), 1);
        sliders.add(left);
        sliders.add(right);
        sliders.setAlignmentX(Component.LEFT_ALIGNMENT);
        bar.add(sliders);
        return bar;
    }

    /** A labelled slider bound to a number in the text, with its value and a reset button. */
    private void addSlider(JPanel grid, int row, String name, double min, double max, double step,
            DoubleSupplier get, DoubleConsumer set, double resetTo) {
        int lo = (int) Math.round(min / step);
        int hi = (int) Math.round(max / step);
        JSlider slider = new JSlider(lo, hi, (int) Math.round(Math.max(min, Math.min(max, get.getAsDouble())) / step));
        JLabel value = new JLabel("-180.00");
        value.setPreferredSize(new Dimension(44, value.getPreferredSize().height));
        value.setHorizontalAlignment(JLabel.RIGHT);
        JButton reset = new JButton("↺");
        reset.setMargin(new Insets(0, 4, 0, 4));
        reset.setToolTipText("Reset " + name);
        reset.addActionListener(e -> set.accept(resetTo));
        slider.addChangeListener(e -> {
            double v = slider.getValue() * step;
            value.setText(format(v));
            if (!mSyncing) {
                set.accept(v);
            }
        });
        mSyncers.add(() -> {
            double v = get.getAsDouble();
            slider.setValue((int) Math.round(Math.max(min, Math.min(max, v)) / step));
            value.setText(format(v));
        });

        GridBagConstraints gc = new GridBagConstraints();
        gc.gridy = row;
        gc.insets = new Insets(1, 0, 1, 4);
        gc.anchor = GridBagConstraints.WEST;
        gc.gridx = 0;
        JLabel label = new JLabel(name);
        label.setPreferredSize(new Dimension(52, label.getPreferredSize().height));
        grid.add(label, gc);
        gc.gridx = 1;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        grid.add(slider, gc);
        gc.gridx = 2;
        gc.weightx = 0;
        gc.fill = GridBagConstraints.NONE;
        grid.add(value, gc);
        gc.gridx = 3;
        grid.add(reset, gc);
    }

    // ------------------------------------------------------------------ tags

    private JComponent buildTagPanel(Set<String> variables) {
        List<DisplayTags.Entry> all = new ArrayList<>(DisplayTags.entries());
        for (String v : variables) {
            all.add(new DisplayTags.Entry("Variables", "[var:" + v + "]", 0, "[var:" + v + "]",
                    "Set elsewhere on this entity"));
        }
        Set<String> categories = new LinkedHashSet<>();
        categories.add("All");
        for (DisplayTags.Entry e : all) {
            categories.add(e.category());
        }
        JComboBox<String> category = new JComboBox<>(categories.toArray(new String[0]));
        DefaultListModel<DisplayTags.Entry> model = new DefaultListModel<>();
        JList<DisplayTags.Entry> list = new JList<>(model);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                super.getListCellRendererComponent(l, value, index, sel, focus);
                DisplayTags.Entry e = (DisplayTags.Entry) value;
                setText(e.label());
                setToolTipText(e.description());
                setForeground(e.insert() == null && !sel ? muted() : getForeground());
                return this;
            }
        });
        Runnable fill = () -> {
            model.clear();
            String c = (String) category.getSelectedItem();
            for (DisplayTags.Entry e : all) {
                if ("All".equals(c) || e.category().equals(c)) {
                    model.addElement(e);
                }
            }
        };
        category.addActionListener(e -> fill.run());
        fill.run();

        JTextArea description = new JTextArea(4, 22);
        description.setEditable(false);
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setOpaque(false);
        list.addListSelectionListener(e -> {
            DisplayTags.Entry s = list.getSelectedValue();
            description.setText(s == null ? "" : s.description());
        });
        Runnable insert = () -> {
            DisplayTags.Entry s = list.getSelectedValue();
            if (s != null && s.insert() != null) {
                insert(s.insert(), s.caretBack());
            }
        };
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    insert.run();
                }
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "insertTag");
        list.getActionMap().put("insertTag", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                insert.run();
            }
        });
        JButton put = new JButton("Insert");
        put.addActionListener(e -> insert.run());

        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setPreferredSize(new Dimension(260, 300));
        p.add(category, BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout(0, 4));
        south.add(description, BorderLayout.CENTER);
        south.add(put, BorderLayout.SOUTH);
        p.add(south, BorderLayout.SOUTH);
        return p;
    }

    private JComponent buildFooter() {
        JPanel footer = new JPanel(new BorderLayout());
        footer.add(mCounter, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton clear = new JButton("Clear");
        clear.setToolTipText("Remove all text (the display stays)");
        clear.addActionListener(e -> mText.setText(""));
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> dispose());
        mSave.addActionListener(e -> {
            mResult = mText.getText();
            dispose();
        });
        buttons.add(clear);
        buttons.add(cancel);
        buttons.add(mSave);
        footer.add(buttons, BorderLayout.EAST);
        getRootPane().setDefaultButton(null); // Enter types a new line in the text
        return footer;
    }

    // ------------------------------------------------------------------ text edits

    private void syncFromText() {
        String text = mText.getText();
        mSyncing = true;
        try {
            String bg = forSign("bg");
            int bgIndex = 0;
            for (int i = 0; i < DisplayTags.BACKGROUNDS.length; i++) {
                if (DisplayTags.BACKGROUNDS[i].equalsIgnoreCase(bg == null ? "blue" : bg.trim())) {
                    bgIndex = i;
                }
            }
            mBackground.setSelectedIndex(bgIndex);
            mHologram.setSelected(!"false".equalsIgnoreCase(forSign("h")));
            for (Runnable r : mSyncers) {
                r.run();
            }
        } finally {
            mSyncing = false;
        }
        mPreview.setText(text);
        int lines = text.isEmpty() ? 0 : text.split("\n", -1).length;
        boolean over = text.length() > DisplayTags.CHAR_LIMIT || lines > DisplayTags.LINE_LIMIT;
        mCounter.setText(String.format("%,d / %,d characters · %d / %d lines%s", text.length(), DisplayTags.CHAR_LIMIT,
                lines, DisplayTags.LINE_LIMIT, over ? " — too long for the game" : ""));
        mCounter.setForeground(over ? new Color(0xE0, 0x60, 0x60) : muted());
        mSave.setEnabled(!over);
    }

    private String forSign(String key) {
        return DisplayStyleText.forSign(mText.getText(), key);
    }

    private void setForSign(String key, String value) {
        String old = mText.getText();
        int fromEnd = old.length() - mText.getCaretPosition();
        String now = DisplayStyleText.setForSign(old, key, value);
        if (now.equals(old)) {
            return;
        }
        mText.setText(now);
        mText.setCaretPosition(Math.max(0, now.length() - fromEnd));
    }

    private void setForSelection(String key, String value, String unset) {
        DisplayStyleText.Edit e = DisplayStyleText.setForSelection(mText.getText(), mText.getSelectionStart(),
                mText.getSelectionEnd(), key, value, unset);
        mText.setText(e.text());
        mText.setCaretPosition(e.from());
        if (e.from() < e.to()) {
            mText.moveCaretPosition(e.to()); // stays selected, to try another value
        }
        mText.requestFocusInWindow();
    }

    private void insert(String tag, int caretBack) {
        mText.replaceSelection(tag);
        mText.setCaretPosition(mText.getCaretPosition() - caretBack);
        mText.requestFocusInWindow();
    }

    private double[] axes(String key) {
        double[] v = new double[3];
        String value = forSign(key);
        if (value == null) {
            return v;
        }
        String[] parts = value.split(":");
        try {
            if (parts.length == 3) {
                for (int i = 0; i < 3; i++) {
                    v[i] = Double.parseDouble(parts[i].trim());
                }
            } else if (parts.length == 1 && "r".equals(key)) {
                v[2] = Double.parseDouble(parts[0].trim());
            }
        } catch (NumberFormatException e) {
            // still being typed
        }
        return v;
    }

    private void setAxis(String key, int axis, double value) {
        double[] v = axes(key);
        if (format(v[axis]).equals(format(value))) {
            return;
        }
        v[axis] = value;
        setForSign(key, format(v[0]) + ":" + format(v[1]) + ":" + format(v[2]));
    }

    /** The bgs= style's width and height: one number is a square, none is the display's own face. */
    private double[] bgSize() {
        double[] v = {1, 1};
        String value = forSign("bgs");
        if (value == null) {
            return v;
        }
        String[] parts = value.split(":");
        try {
            if (parts.length == 1) {
                v[0] = v[1] = Double.parseDouble(parts[0].trim());
            } else if (parts.length == 2) {
                v[0] = Double.parseDouble(parts[0].trim());
                v[1] = Double.parseDouble(parts[1].trim());
            }
        } catch (NumberFormatException e) {
            // still being typed
        }
        return v;
    }

    private void setBgSize(int axis, double value) {
        double[] v = bgSize();
        if (format(v[axis]).equals(format(value)) && forSign("bgs") != null) {
            return;
        }
        v[axis] = value;
        String w = format(v[0]);
        String h = format(v[1]);
        setForSign("bgs", w.equals(h) ? w : w + ":" + h);
    }

    private static String format(double v) {
        double rounded = Math.round(v * 100) / 100.0;
        return rounded == (long) rounded ? String.valueOf((long) rounded) : String.format(Locale.ENGLISH, "%.2f", rounded);
    }

    private static JLabel caption(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(muted());
        l.setFont(l.getFont().deriveFont(l.getFont().getSize() - 1f));
        return l;
    }

    private static Color muted() {
        Color c = UIManager.getColor("Label.disabledForeground");
        return c != null ? c : new Color(0x88, 0x8D, 0x98);
    }

    private static Color hairline() {
        Color c = UIManager.getColor("Component.borderColor");
        return c != null ? c : new Color(0x3A, 0x3D, 0x41);
    }
}
