package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.BiConsumer;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.undo.UndoManager;

/**
 * A small Python editor window: open, edit, save and run a script. Running sends
 * the text to the Python console's session (output shows in the console), so the
 * script needn't be saved first. Ctrl/Cmd+Enter runs, Ctrl/Cmd+S saves.
 */
@SuppressWarnings("serial")
public final class ScriptEditor extends JFrame {

    private static final String TEMPLATE = "import smedit\n\ng = smedit.context.grid\nprint(len(g), 'blocks')\n";

    private final JTextArea mText = new JTextArea(TEMPLATE, 30, 90);
    private final UndoManager mUndo = new UndoManager();
    private final BiConsumer<String, String> mRunner;
    private final File mDefaultDir;
    private File mFile;
    private boolean mDirty;

    /** {@code runner} gets (source, name) and runs it in the console session. */
    public ScriptEditor(Window owner, File scriptsDir, BiConsumer<String, String> runner) {
        mRunner = runner;
        mDefaultDir = scriptsDir;
        mText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        mText.setTabSize(4);
        mText.getDocument().addUndoableEditListener(mUndo);
        mText.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                setDirty(true);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                setDirty(true);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });

        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        bar.add(button("New", e -> newScript()));
        bar.add(button("Open…", e -> open()));
        bar.add(button("Save", e -> save(false)));
        bar.add(button("Save As…", e -> save(true)));
        JButton run = button("Run", e -> run());
        run.setToolTipText("Run in the Python console's session (Ctrl/Cmd+Enter)");
        bar.add(run);

        int menu = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menu), "run", this::run);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_S, menu), "save", () -> save(false));
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_Z, menu), "undo", () -> {
            if (mUndo.canUndo()) {
                mUndo.undo();
            }
        });
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_Z, menu | KeyEvent.SHIFT_DOWN_MASK), "redo", () -> {
            if (mUndo.canRedo()) {
                mUndo.redo();
            }
        });

        add(bar, BorderLayout.NORTH);
        add(new JScrollPane(mText), BorderLayout.CENTER);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(owner);
        setDirty(false);
    }

    private void run() {
        mRunner.accept(mText.getText(), mFile != null ? mFile.getPath() : "<editor>");
    }

    private void newScript() {
        if (!confirmDiscard()) {
            return;
        }
        mFile = null;
        mText.setText(TEMPLATE);
        mUndo.discardAllEdits();
        setDirty(false);
    }

    private void open() {
        if (!confirmDiscard()) {
            return;
        }
        JFileChooser fc = chooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            File f = fc.getSelectedFile();
            mText.setText(Files.readString(f.toPath(), StandardCharsets.UTF_8));
            mText.setCaretPosition(0);
            mFile = f;
            mUndo.discardAllEdits();
            setDirty(false);
        } catch (IOException ex) {
            error("Couldn't open the script", ex);
        }
    }

    /** Saves to the current file, or asks where when there is none (or {@code ask}). */
    private boolean save(boolean ask) {
        File f = mFile;
        if (f == null || ask) {
            JFileChooser fc = chooser();
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
                return false;
            }
            f = fc.getSelectedFile();
            if (!f.getName().contains(".")) {
                f = new File(f.getParentFile(), f.getName() + ".py");
            }
        }
        try {
            f.getParentFile().mkdirs();
            Files.writeString(f.toPath(), mText.getText(), StandardCharsets.UTF_8);
            mFile = f;
            setDirty(false);
            return true;
        } catch (IOException ex) {
            error("Couldn't save the script", ex);
            return false;
        }
    }

    /** True when there are no unsaved edits, or the user chose to save or drop them. */
    private boolean confirmDiscard() {
        if (!mDirty) {
            return true;
        }
        int r = JOptionPane.showConfirmDialog(this, "Save changes to " + title() + "?", "Script Editor",
                JOptionPane.YES_NO_CANCEL_OPTION);
        return r == JOptionPane.NO_OPTION || (r == JOptionPane.YES_OPTION && save(false));
    }

    private JFileChooser chooser() {
        mDefaultDir.mkdirs();
        JFileChooser fc = new JFileChooser(mFile != null ? mFile.getParentFile() : mDefaultDir);
        fc.setFileFilter(new FileNameExtensionFilter("Python scripts (*.py)", "py"));
        return fc;
    }

    private void setDirty(boolean dirty) {
        mDirty = dirty;
        setTitle((dirty ? "• " : "") + title() + " — Script Editor");
    }

    private String title() {
        return mFile != null ? mFile.getName() : "Untitled";
    }

    private void error(String what, Exception ex) {
        JOptionPane.showMessageDialog(this, what + ": " + ex.getMessage(), "Script Editor",
                JOptionPane.ERROR_MESSAGE);
    }

    private void bind(KeyStroke key, String name, Runnable r) {
        mText.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
        mText.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    private static JButton button(String text, ActionListener l) {
        JButton b = new JButton(text);
        b.addActionListener(l);
        return b;
    }
}
