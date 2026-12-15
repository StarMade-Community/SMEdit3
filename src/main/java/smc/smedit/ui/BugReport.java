package smc.smedit.ui;

import java.awt.Component;
import java.awt.Desktop;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import smc.smedit.log.LogFormatter;
import smc.smedit.util.GlobalConfiguration;
import smc.smedit.util.Paths;

/**
 * Crash logging and bug reporting: writes the session log to disk, catches
 * uncaught exceptions, and opens a pre-filled GitHub issue (version, OS, Java,
 * stack trace) next to the log folder so the user can drag the log in.
 * GitHub URLs can't carry file attachments, hence the folder.
 */
public final class BugReport {

    public static final String REPO = "https://github.com/StarMade-Community/SMEdit3";
    /** Current session's log; the previous session's is {@code SMEdit1.log}. */
    public static final String LOG_NAME = "SMEdit0.log";
    private static final Logger log = Logger.getLogger(BugReport.class.getName());
    private static volatile boolean crashShown;

    private BugReport() {
    }

    /**
     * Logs every uncaught exception and offers a bug report for the first one
     * each session (later ones are only logged, so a repeating error can't bury
     * the user in dialogs). Call first thing in {@code main}.
     */
    public static void installCrashHandler() {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            log.log(Level.SEVERE, "Unhandled exception in thread " + t.getName(), e);
            if (!crashShown && !GraphicsEnvironment.isHeadless()) {
                crashShown = true;
                SwingUtilities.invokeLater(() -> show(null, e));
            }
        });
    }

    /**
     * Writes the log to {@code Logs/SMEdit0.log}, rotating the previous session
     * to {@code SMEdit1.log} (then {@code SMEdit2.log}). Call once the SMEdit
     * directories exist.
     */
    public static void startFileLog() {
        try {
            final FileHandler fh = new FileHandler(logDir().getPath() + "/SMEdit%g.log", 0, 3);
            fh.setFormatter(new LogFormatter());
            Logger.getLogger("").addHandler(fh);
            log.info(environment().replace("\n", "; "));
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Could not open the log file in " + logDir(), e);
        }
    }

    /**
     * Shows the report dialog. {@code crash} is the error to report, or null for
     * Help → Report a Bug. Must be called on the EDT.
     */
    public static void show(final Component parent, final Throwable crash) {
        final String intro = crash == null
                ? "Found a bug or something that doesn't work right?"
                : "SMEdit hit an unexpected error:\n" + crash + "\n\nYou can keep working, but save soon.";
        final Object[] options = {"Report on GitHub", "Open Log Folder", "Close"};
        final int choice = JOptionPane.showOptionDialog(parent,
                intro + "\n\n"
                        + "\"Report on GitHub\" opens a new issue with your SMEdit version and system\n"
                        + "details filled in, and opens your log folder. Please drag " + LOG_NAME + "\n"
                        + "(this session) or SMEdit1.log (the previous one) into the issue.",
                crash == null ? "Report a Bug" : "SMEdit error",
                JOptionPane.DEFAULT_OPTION,
                crash == null ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE,
                null, options, options[0]);
        if (choice == 0) {
            browse(parent, issueUrl(crash));
            openLogFolder(parent);
        } else if (choice == 1) {
            openLogFolder(parent);
        }
    }

    /** Opens {@code url} in the browser, or shows it for copying if that's unsupported. */
    public static void browse(final Component parent, final String url) {
        try {
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, new Object[]{"Couldn't open a browser. Open this link yourself:",
                    new JTextField(url)}, "Open link", JOptionPane.WARNING_MESSAGE);
        }
    }

    private static void openLogFolder(final Component parent) {
        final File dir = logDir();
        try {
            Desktop.getDesktop().open(dir);
        } catch (Exception e) {
            JOptionPane.showMessageDialog(parent, new Object[]{"Your logs are in:", new JTextField(dir.getPath())},
                    "Log folder", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    private static File logDir() {
        return new File(Paths.getLogsDirectory());
    }

    /** SMEdit version, OS and Java, one per line. */
    public static String environment() {
        return "SMEdit: " + GlobalConfiguration.VERSION
                + "\nOS: " + System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " (" + System.getProperty("os.arch") + ")"
                + "\nJava: " + System.getProperty("java.version") + " (" + System.getProperty("java.vendor") + ")";
    }

    /** New-issue URL for the bug form, with fields pre-filled (field ids match bug_report.yml). */
    static String issueUrl(final Throwable crash) {
        final Map<String, String> q = new LinkedHashMap<>();
        q.put("template", "bug_report.yml");
        if (crash != null) {
            final String title = "Crash: " + crash;
            q.put("title", title.length() > 120 ? title.substring(0, 117) + "..." : title);
            q.put("logs", stackTrace(crash, 40));
        }
        q.put("environment", environment());
        final StringBuilder url = new StringBuilder(REPO).append("/issues/new");
        char sep = '?';
        for (final Map.Entry<String, String> e : q.entrySet()) {
            url.append(sep).append(e.getKey()).append('=')
               .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8).replace("+", "%20"));
            sep = '&';
        }
        return url.toString();
    }

    /** The first {@code maxLines} lines of the stack trace (keeps the URL well under browser limits). */
    static String stackTrace(final Throwable t, final int maxLines) {
        final StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        final String[] lines = sw.toString().split("\\R");
        if (lines.length <= maxLines) {
            return String.join("\n", lines);
        }
        return String.join("\n", Arrays.copyOf(lines, maxLines))
                + "\n... (" + (lines.length - maxLines) + " more lines in the log)";
    }
}
