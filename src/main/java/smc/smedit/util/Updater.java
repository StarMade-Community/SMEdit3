package smc.smedit.util;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.BorderFactory;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * Checks GitHub Releases for a newer SMEdit and, if the user agrees, downloads
 * the matching installer and hands off to a small shell/PowerShell script that
 * waits for this process to exit, installs the update and relaunches SMEdit.
 *
 * <p>Install kind is detected from how we were launched: jpackage launchers set
 * {@code jpackage.app-path} (.dmg / .msi / .deb installs); otherwise we're a
 * plain {@code java -jar} and the jar itself is replaced. Dev runs (no
 * manifest version) never check. Every failure is logged and swallowed.
 */
public final class Updater {

    private static final Logger log = Logger.getLogger(Updater.class.getName());
    private static final String API = "https://api.github.com/repos/StarMade-Community/SMEdit3/releases/latest";
    private static final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    private Updater() {
    }

    /** Checks in the background; prompts on the EDT if an update is available. */
    public static void checkAsync(final Component parent) {
        if (!GlobalConfiguration.VERSION.equals("dev")) {
            start(parent, false);
        }
    }

    /** Help → Check for Updates: like {@link #checkAsync} but also reports "up to date" and errors. */
    public static void checkNow(final Component parent) {
        if (GlobalConfiguration.VERSION.equals("dev")) {
            JOptionPane.showMessageDialog(parent, "This is a development build, so it can't be updated.\n"
                    + "Download a release from GitHub instead.", "Check for Updates", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        start(parent, true);
    }

    private static void start(final Component parent, final boolean manual) {
        Thread t = new Thread(() -> {
            try {
                check(parent, manual);
            } catch (Exception e) {
                log.log(Level.INFO, "Update check failed: {0}", e.toString());
                if (manual) {
                    tell(parent, "Couldn't check for updates: " + e.getMessage());
                }
            }
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    private static void tell(final Component parent, final String msg) {
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(parent, msg,
                "Check for Updates", JOptionPane.INFORMATION_MESSAGE));
    }

    private static void check(final Component parent, final boolean manual) throws Exception {
        final String json = http.send(HttpRequest.newBuilder(URI.create(API))
                        .header("Accept", "application/vnd.github+json").build(),
                HttpResponse.BodyHandlers.ofString()).body();
        final Matcher tag = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?([^\"]+)\"").matcher(json);
        if (!tag.find()) {
            throw new IllegalStateException("GitHub returned no release");
        }
        if (compare(tag.group(1), GlobalConfiguration.VERSION) <= 0) {
            if (manual) {
                tell(parent, "You're on the latest version (" + GlobalConfiguration.VERSION + ").");
            }
            return;
        }
        final String latest = tag.group(1);
        final String asset = assetUrl(json, installerExtension());
        if (asset == null) {
            log.log(Level.INFO, "SMEdit {0} has no {1} asset; skipping update", new Object[]{latest, installerExtension()});
            if (manual) {
                tell(parent, "SMEdit " + latest + " is out, but has no download for this platform yet.");
            }
            return;
        }
        SwingUtilities.invokeLater(() -> {
            final int choice = JOptionPane.showConfirmDialog(parent,
                    "SMEdit " + latest + " is available (you have " + GlobalConfiguration.VERSION + ").\n"
                            + "Download, install and restart now? Unsaved changes will be lost.",
                    "Update available", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
            if (choice == JOptionPane.YES_OPTION) {
                install(parent, asset);
            }
        });
    }

    /**
     * Downloads behind a modal progress dialog (so nothing can be edited and then
     * lost when we exit), then hands off to the install script and exits.
     * Must be called on the EDT.
     */
    private static void install(final Component parent, final String url) {
        final JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        bar.setStringPainted(true);
        bar.setString("Connecting…");
        final JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(parent), "Downloading update",
                Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        final JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        panel.add(new JLabel("Downloading the update. SMEdit will restart when it finishes."), BorderLayout.NORTH);
        panel.add(bar, BorderLayout.CENTER);
        dialog.setContentPane(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(parent);

        new Thread(() -> {
            try {
                final Path dir = Files.createTempDirectory("smedit-update");
                final Path file = dir.resolve(url.substring(url.lastIndexOf('/') + 1));
                download(url, file, bar);
                final Path script = writeScript(dir, file);
                final List<String> cmd = isWindows()
                        ? List.of("powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", script.toString())
                        : List.of("/bin/sh", script.toString());
                new ProcessBuilder(cmd).redirectErrorStream(true)
                        .redirectOutput(dir.resolve("update.log").toFile()).start();
                System.exit(0); // the script waits for us to exit before installing
            } catch (Exception e) {
                log.log(Level.WARNING, "Update failed", e);
                SwingUtilities.invokeLater(() -> {
                    dialog.dispose();
                    JOptionPane.showMessageDialog(parent, "Update failed: " + e.getMessage(),
                            "Update", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "update-install").start();
        dialog.setVisible(true); // blocks (modal) until success exits or failure disposes
    }

    private static void download(final String url, final Path file, final JProgressBar bar) throws Exception {
        final HttpResponse<InputStream> resp = http.send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        if (resp.statusCode() != 200) {
            resp.body().close();
            throw new IllegalStateException("HTTP " + resp.statusCode() + " downloading " + url);
        }
        final long total = resp.headers().firstValueAsLong("Content-Length").orElse(-1);
        try (InputStream in = resp.body(); OutputStream out = Files.newOutputStream(file)) {
            final byte[] buf = new byte[1 << 16];
            long done = 0;
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                done += n;
                final long d = done;
                SwingUtilities.invokeLater(() -> {
                    bar.setString((d >> 20) + " MB" + (total > 0 ? " of " + (total >> 20) + " MB" : ""));
                    if (total > 0) {
                        bar.setIndeterminate(false);
                        bar.setValue((int) (d * 100 / total));
                    }
                });
            }
        }
    }

    /**
     * Script that waits for this PID to exit, installs {@code file}, then
     * relaunches. Install steps may fail (cancelled admin prompt, unwritable
     * dir); the script keeps going so SMEdit always comes back, old or new.
     */
    private static Path writeScript(final Path dir, final Path file) throws Exception {
        final long pid = ProcessHandle.current().pid();
        final String appPath = System.getProperty("jpackage.app-path");
        final String f = file.toString();
        if (isWindows()) {
            final StringBuilder ps = new StringBuilder("Wait-Process -Id " + pid
                    // The process that restarted us with the saved heap has the files open too.
                    + (HeapSetting.restarted()
                            ? ProcessHandle.current().parent().map(p -> "," + p.pid()).orElse("") : "")
                    + " -ErrorAction SilentlyContinue\n");
            if (appPath != null) {
                ps.append("Start-Process msiexec -ArgumentList '/i',").append(psq('"' + f + '"'))
                  .append(",'/passive' -Wait\n")
                  .append("Start-Process ").append(psq(appPath)).append('\n');
            } else {
                final String jar = ownJar();
                ps.append("Move-Item -Force ").append(psq(f)).append(' ').append(psq(jar)).append('\n')
                  .append("Start-Process ").append(psq(javaBin())).append(" -ArgumentList ");
                final List<String> args = new ArrayList<>(GpuOffload.jvmArgs());
                args.add("-jar");
                args.add(jar);
                for (int i = 0; i < args.size(); i++) {
                    ps.append(i == 0 ? "" : ",").append(psq('"' + args.get(i) + '"'));
                }
                ps.append('\n');
            }
            return Files.writeString(dir.resolve("update.ps1"), ps);
        }
        final StringBuilder sh = new StringBuilder("while kill -0 " + pid + " 2>/dev/null; do sleep 0.5; done\n");
        if (appPath == null) {
            final String jar = ownJar();
            sh.append("mv -f ").append(q(f)).append(' ').append(q(jar)).append('\n')
              .append("exec ").append(q(javaBin()));
            for (final String a : GpuOffload.jvmArgs()) {
                sh.append(' ').append(q(a));
            }
            sh.append(" -jar ").append(q(jar)).append('\n');
        } else if (isMac()) {
            // .../SMEdit.app/Contents/MacOS/SMEdit -> .../SMEdit.app
            final String app = new File(appPath).getParentFile().getParentFile().getParent();
            final String fresh = app + ".new";
            final String mnt = dir.resolve("mnt").toString();
            // Copy beside the old app first; only swap once the copy succeeded.
            sh.append("rm -rf ").append(q(fresh)).append('\n')
              .append("hdiutil attach -nobrowse -noautoopen -mountpoint ").append(q(mnt)).append(' ').append(q(f))
              .append(" && ditto ").append(q(mnt + "/SMEdit.app")).append(' ').append(q(fresh))
              .append(" && rm -rf ").append(q(app)).append(" && mv ").append(q(fresh)).append(' ').append(q(app)).append('\n')
              .append("hdiutil detach ").append(q(mnt)).append('\n')
              .append("open ").append(q(app)).append('\n');
        } else {
            // Todo: needs a polkit agent for pkexec; headless/WM-only setups must install the .deb by hand.
            sh.append("pkexec dpkg -i ").append(q(f)).append('\n')
              .append(q(appPath)).append(" >/dev/null 2>&1 &\n");
        }
        return Files.writeString(dir.resolve("update.sh"), sh);
    }

    private static String installerExtension() {
        if (System.getProperty("jpackage.app-path") == null) {
            return ".jar";
        }
        return isWindows() ? ".msi" : isMac() ? ".dmg" : ".deb";
    }

    static String assetUrl(final String json, final String ext) {
        final Matcher m = Pattern.compile("\"browser_download_url\"\\s*:\\s*\"([^\"]+" + Pattern.quote(ext) + ")\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }

    /** Numeric dotted-version compare; non-digit runs are separators ("3.0.1-beta" ~ 3.0.1). */
    static int compare(final String a, final String b) {
        final String[] x = a.split("\\D+");
        final String[] y = b.split("\\D+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            final long p = i < x.length && !x[i].isEmpty() ? Long.parseLong(x[i]) : 0;
            final long r = i < y.length && !y[i].isEmpty() ? Long.parseLong(y[i]) : 0;
            if (p != r) {
                return Long.compare(p, r);
            }
        }
        return 0;
    }

    private static String ownJar() throws Exception {
        return new File(Updater.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsolutePath();
    }

    private static String javaBin() {
        return System.getProperty("java.home") + File.separator + "bin" + File.separator + (isWindows() ? "javaw.exe" : "java");
    }

    /** PowerShell single-quoted literal ({@code '} is escaped by doubling it). */
    static String psq(final String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    private static String q(final String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase().contains("mac");
    }
}
