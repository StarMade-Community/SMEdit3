package smc.smedit.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Desktop;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.logic.script.PythonRuntime;
import smc.smedit.logic.script.ScriptEngine;
import smc.smedit.logic.script.ScriptHost;
import smc.smedit.util.Paths;

/**
 * The Python console (Window &gt; Python): a REPL on the {@code smedit} API,
 * like Blender's, plus Run Script. Python runs on its own thread so a long
 * script doesn't freeze the editor; Stop interrupts it.
 */
@SuppressWarnings("serial")
public class PythonConsolePanel extends JPanel {

    private static final String BANNER = "Python console. smedit is SMEdit's API; C is smedit.context, "
            + "D is smedit.data.\nTry: C.grid, dir(smedit.ops), help(smedit). Tab completes, Up/Down recalls.\n";
    private static final Pattern COMPLETABLE = Pattern.compile("[\\w.]*$");

    private final ScriptEngine mEngine;
    private final ExecutorService mPython = Executors.newSingleThreadExecutor(r -> {
        final Thread t = new Thread(r, "python");
        t.setDaemon(true);
        return t;
    });
    private final JTextArea mOutput = new JTextArea();
    private final JTextField mInput = new JTextField();
    private final JLabel mPrompt = new JLabel(">>> ");
    private final CardLayout mCards = new CardLayout();
    private final JPanel mBody = new JPanel(mCards);
    private final List<String> mHistory = new ArrayList<>();
    private int mHistoryPos;
    private boolean mStarted;

    public PythonConsolePanel(RenderPanel viewport) {
        super(new BorderLayout());
        final ScriptHost host = new ScriptHost(viewport);
        host.setMenuSink(label -> SwingUtilities.invokeLater(() -> addScriptItem(label)));
        mEngine = new ScriptEngine(host, this::print, this::print);
        buildScriptsMenu();

        final Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
        mOutput.setEditable(false);
        mOutput.setFont(mono);
        mOutput.setText(BANNER);
        mInput.setFont(mono);
        mPrompt.setFont(mono);
        mInput.addActionListener(e -> submit());
        mInput.setFocusTraversalKeysEnabled(false); // Tab completes instead of moving focus
        mInput.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_UP -> recall(-1);
                    case KeyEvent.VK_DOWN -> recall(1);
                    case KeyEvent.VK_TAB -> complete();
                    default -> {
                        return;
                    }
                }
                e.consume();
            }
        });

        final JPanel inputRow = new JPanel(new BorderLayout());
        inputRow.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 2));
        inputRow.add(mPrompt, BorderLayout.WEST);
        inputRow.add(mInput, BorderLayout.CENTER);
        final JPanel console = new JPanel(new BorderLayout());
        console.add(toolbar(), BorderLayout.NORTH);
        console.add(new JScrollPane(mOutput), BorderLayout.CENTER);
        console.add(inputRow, BorderLayout.SOUTH);

        mBody.add(console, "console");
        mBody.add(installPanel(), "install");
        add(mBody, BorderLayout.CENTER);
        mCards.show(mBody, PythonRuntime.isInstalled() ? "console" : "install");
        if (PythonRuntime.isInstalled()) {
            runStartupScripts();
        }
    }

    // ---- Scripts menu, editor, startup scripts ----

    private final JMenu mScriptsMenu = new JMenu("Scripts");
    /** Labels added by {@code smedit.menu_item}, so re-registering one doesn't duplicate it. */
    private final Set<String> mScriptItems = new HashSet<>();
    private ScriptEditor mEditor;

    /** The menu-bar Scripts menu: editor, run, folder, then items scripts register. */
    public JMenu getScriptsMenu() {
        return mScriptsMenu;
    }

    private static File scriptsDir() {
        return new File(Paths.getHomeDirectory(), "scripts");
    }

    /** Every .py here runs, in name order, when Python starts with SMEdit. */
    private static File startupDir() {
        return new File(scriptsDir(), "startup");
    }

    private void buildScriptsMenu() {
        final JMenuItem editor = new JMenuItem("Script Editor…");
        editor.addActionListener(e -> showEditor());
        final JMenuItem run = new JMenuItem("Run Script…");
        run.addActionListener(e -> runScript());
        final JMenuItem folder = new JMenuItem("Open Startup Scripts Folder");
        folder.setToolTipText("Scripts here run when SMEdit starts; use smedit.menu_item() in them to add entries below");
        folder.addActionListener(e -> {
            startupDir().mkdirs();
            try {
                Desktop.getDesktop().open(startupDir());
            } catch (Exception ex) {
                print("Couldn't open " + startupDir() + ": " + ex.getMessage() + "\n");
            }
        });
        mScriptsMenu.add(editor);
        mScriptsMenu.add(run);
        mScriptsMenu.add(folder);
        mScriptsMenu.addSeparator();
    }

    private void addScriptItem(String label) {
        if (!mScriptItems.add(label)) {
            return;
        }
        final JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> python(() -> mEngine.runMenuItem(label)));
        mScriptsMenu.add(item);
    }

    private void showEditor() {
        if (mEditor == null || !mEditor.isDisplayable()) {
            mEditor = new ScriptEditor(frame(), scriptsDir(),
                    (src, name) -> {
                        print("Running " + new File(name).getName() + "\n");
                        python(() -> mEngine.runSource(src, name));
                    });
        }
        mEditor.setVisible(true);
        mEditor.toFront();
    }

    private void runStartupScripts() {
        final File[] files = startupDir().listFiles((d, n) -> n.endsWith(".py"));
        if (files == null || files.length == 0) {
            return;
        }
        Arrays.sort(files);
        for (File f : files) {
            print("Startup: " + f.getName() + "\n");
            python(() -> mEngine.runFile(f));
        }
    }

    private JPanel toolbar() {
        final JButton run = new JButton("Run Script…");
        run.setToolTipText("Run a .py file in this console's Python session");
        run.addActionListener(e -> runScript());
        final JButton stop = new JButton("Stop");
        stop.setToolTipText("Interrupt the running command or script");
        stop.addActionListener(e -> new Thread(mEngine::interrupt, "python-stop").start());
        final JButton clear = new JButton("Clear");
        clear.addActionListener(e -> mOutput.setText(""));
        final JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        bar.add(run);
        bar.add(stop);
        bar.add(clear);
        return bar;
    }

    /** Shown until GraalPy is downloaded. One row, so it fits the console's short default height. */
    private JPanel installPanel() {
        final long mb = Math.round(PythonRuntime.downloadSize() / 1048576.0);
        final JButton download = new JButton("Download Python (" + mb + " MB)");
        download.setToolTipText("GraalPy, from Maven Central; every file is checked against a checksum built into SMEdit");
        download.addActionListener(e -> install());
        final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        row.add(new JLabel("Python scripting needs a one-time download."));
        row.add(download);
        return row;
    }

    private void install() {
        final boolean[] ok = {false};
        RunnableLogic.run(frame(), "Downloading Python", cb -> {
            try {
                ok[0] = PythonRuntime.install(cb);
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> DlgError.showError(frame(), "Python download failed",
                        ex.getMessage(), ex));
            }
        });
        if (ok[0]) {
            mCards.show(mBody, "console");
            mInput.requestFocusInWindow();
            runStartupScripts();
        }
    }

    private void submit() {
        final String line = mInput.getText();
        mInput.setText("");
        if (!line.isBlank()) {
            mHistory.add(line);
        }
        mHistoryPos = mHistory.size();
        print(mPrompt.getText() + line + "\n");
        python(() -> {
            final boolean more = mEngine.push(line);
            SwingUtilities.invokeLater(() -> mPrompt.setText(more ? "... " : ">>> "));
        });
    }

    private void recall(int step) {
        if (mHistory.isEmpty()) {
            return;
        }
        mHistoryPos = Math.max(0, Math.min(mHistory.size(), mHistoryPos + step));
        mInput.setText(mHistoryPos < mHistory.size() ? mHistory.get(mHistoryPos) : "");
    }

    /** Completes the dotted name before the caret; several matches are listed and their common prefix filled in. */
    private void complete() {
        final String line = mInput.getText();
        final Matcher m = COMPLETABLE.matcher(line);
        m.find();
        final String head = line.substring(0, m.start());
        final String word = m.group();
        python(() -> {
            final List<String> matches = mEngine.complete(word);
            SwingUtilities.invokeLater(() -> {
                if (matches.isEmpty() || !mInput.getText().equals(line)) {
                    return;
                }
                String prefix = matches.get(0);
                for (String s : matches) {
                    int i = 0;
                    while (i < prefix.length() && i < s.length() && prefix.charAt(i) == s.charAt(i)) {
                        i++;
                    }
                    prefix = prefix.substring(0, i);
                }
                if (matches.size() > 1) {
                    print(String.join("  ", matches) + "\n");
                }
                mInput.setText(head + prefix);
            });
        });
    }

    private void runScript() {
        final JFileChooser chooser = new JFileChooser(StarMadeLogic.getProps().getProperty("script.dir",
                new File(Paths.getHomeDirectory(), "scripts").getPath()));
        chooser.setFileFilter(new FileNameExtensionFilter("Python scripts (*.py)", "py"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        final File f = chooser.getSelectedFile();
        StarMadeLogic.setProperty("script.dir", f.getParent());
        print("Running " + f.getName() + "\n");
        python(() -> mEngine.runFile(f));
    }

    private interface PythonTask {
        void run() throws Exception;
    }

    /** Runs on the Python thread; Python failing to start is shown in the console. */
    private void python(PythonTask task) {
        mPython.submit(() -> {
            try {
                if (!mStarted) {
                    mStarted = true;
                    print("Starting Python…\n");
                }
                task.run();
            } catch (Exception e) {
                print("Error: " + e.getMessage() + "\n");
            }
        });
    }

    private void print(String text) {
        SwingUtilities.invokeLater(() -> {
            mOutput.append(text);
            mOutput.setCaretPosition(mOutput.getDocument().getLength());
        });
    }

    private JFrame frame() {
        return (JFrame) SwingUtilities.getWindowAncestor(this);
    }
}
