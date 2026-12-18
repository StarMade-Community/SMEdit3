package smc.smedit.logic.script;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.ui.act.plugin.PluginProgressDlg;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.util.Paths;

/**
 * The GraalPy (Python 3) runtime that macros run on. It's ~160 MB, so SMEdit
 * doesn't bundle it: {@link #install} downloads the jars pinned in
 * {@code graalpy.lock} from Maven Central (each checked against its SHA-256)
 * into {@code <SMEdit home>/python/<version>}, and {@link #loader} loads them
 * in an isolated class loader so SMEdit never depends on GraalPy at compile time.
 */
public final class PythonRuntime {

    private static final Logger log = Logger.getLogger(PythonRuntime.class.getName());
    private static final String MAVEN = "https://repo1.maven.org/maven2/";
    /** Tests point this at the jars Gradle resolved, skipping the download. */
    private static final String CLASSPATH_PROPERTY = "smedit.graalpy.classpath";
    private static List<Jar> lock;
    private static ClassLoader loader;
    /** How long a download may go without data before it's abandoned; tests shorten it. */
    static long stallMillis = 60_000;

    /** One pinned jar: Maven coordinates, SHA-256 and size. */
    record Jar(String group, String artifact, String version, String sha256, long size) {
        String fileName() {
            return artifact + "-" + version + ".jar";
        }

        String url() {
            return MAVEN + group.replace('.', '/') + "/" + artifact + "/" + version + "/" + fileName();
        }
    }

    private PythonRuntime() {
    }

    /** True once every pinned jar is present (or a test classpath is set). */
    public static synchronized boolean isInstalled() {
        if (System.getProperty(CLASSPATH_PROPERTY) != null) {
            return true;
        }
        for (Jar j : lock()) {
            final File f = new File(dir(), j.fileName());
            if (f.length() != j.size()) {
                return false;
            }
        }
        return true;
    }

    /** Total download size in bytes. */
    public static long downloadSize() {
        return lock().stream().mapToLong(Jar::size).sum();
    }

    /**
     * Downloads and verifies every missing jar, reporting progress (in KB) to
     * {@code cb}. Returns false if the user cancelled through {@code cb}.
     */
    public static synchronized boolean install(final IPluginCallback cb) throws IOException {
        final File dir = dir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Could not create " + dir);
        }
        final HttpClient http = client();
        cb.startTask((int) (downloadSize() / 1024));
        for (Jar j : lock()) {
            final File target = new File(dir, j.fileName());
            if (target.length() == j.size()) {
                cb.workTask((int) (j.size() / 1024));
                continue;
            }
            cb.setStatus("Downloading " + j.fileName());
            final Path part = new File(dir, j.fileName() + ".part").toPath();
            try {
                if (!download(http, j, part, cb)) {
                    return false;
                }
                Files.move(part, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(part);
            }
        }
        cb.endTask();
        log.log(Level.INFO, "Installed GraalPy into {0}", dir);
        return true;
    }

    static HttpClient client() {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30)).build();
    }

    private static boolean download(final HttpClient http, final Jar j, final Path part, final IPluginCallback cb)
            throws IOException {
        final String actual = fetch(http, j.url(), part, cb);
        if (actual == null) {
            return false; // cancelled
        }
        if (!actual.equals(j.sha256())) {
            throw new IOException(j.fileName() + " failed its checksum check (got " + actual
                    + ", expected " + j.sha256() + "). Try again; if it keeps failing, report a bug.");
        }
        return true;
    }

    /**
     * Streams {@code url} to {@code part}, reporting KB to {@code cb}, and
     * returns its SHA-256, or null if the user cancelled. A watchdog closes the
     * connection when Cancel is pressed or no data arrives for
     * {@link #stallMillis}; otherwise a blocked read would never return and
     * Cancel would do nothing.
     */
    static String fetch(final HttpClient http, final String url, final Path part, final IPluginCallback cb)
            throws IOException {
        final HttpResponse<InputStream> resp;
        try {
            resp = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).build(),
                    HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Download interrupted", e);
        }
        if (resp.statusCode() != 200) {
            resp.body().close();
            throw new IOException("HTTP " + resp.statusCode() + " downloading " + url);
        }
        final MessageDigest sha = sha256();
        final AtomicLong lastData = new AtomicLong(System.nanoTime());
        final AtomicBoolean stalled = new AtomicBoolean();
        final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            final Thread t = new Thread(r, "graalpy-download-watchdog");
            t.setDaemon(true);
            return t;
        });
        final InputStream in = resp.body();
        watchdog.scheduleWithFixedDelay(() -> {
            final boolean stall = System.nanoTime() - lastData.get() > stallMillis * 1_000_000L;
            if (stall || cb.isPleaseCancel()) {
                stalled.set(stall);
                try {
                    in.close(); // unblocks the read below
                } catch (IOException ignored) {
                    // closing anyway
                }
            }
        }, 250, 250, TimeUnit.MILLISECONDS);
        long pending = 0;
        try (in; OutputStream out = Files.newOutputStream(part)) {
            final byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) {
                lastData.set(System.nanoTime());
                out.write(buf, 0, n);
                sha.update(buf, 0, n);
                pending += n;
                if (pending >= 1024) {
                    try {
                        cb.workTask((int) (pending / 1024));
                    } catch (PluginProgressDlg.Cancelled e) {
                        break; // reported below as a cancel, not a failed download
                    }
                    pending %= 1024;
                }
            }
        } catch (IOException e) {
            if (!cb.isPleaseCancel() && !stalled.get()) {
                throw e;
            }
            // closed by the watchdog; reported below
        } finally {
            watchdog.shutdownNow();
        }
        // Checked after the loop too: a closed stream may end with EOF rather than an exception.
        if (cb.isPleaseCancel()) {
            return null;
        }
        if (stalled.get()) {
            throw new IOException("The download stopped (no data for " + stallMillis / 1000
                    + " seconds). Check your internet connection and try again.");
        }
        return HexFormat.of().formatHex(sha.digest());
    }

    /** Isolated class loader over the GraalPy jars. Call only once {@link #isInstalled} is true. */
    public static synchronized ClassLoader loader() throws IOException {
        if (loader == null) {
            final List<URL> urls = new ArrayList<>();
            final String cp = System.getProperty(CLASSPATH_PROPERTY);
            if (cp != null) {
                for (String p : cp.split(File.pathSeparator)) {
                    urls.add(new File(p).toURI().toURL());
                }
            } else {
                for (Jar j : lock()) {
                    urls.add(new File(dir(), j.fileName()).toURI().toURL());
                }
            }
            // Parent is SMEdit's loader so Python can call SMEdit objects; GraalPy
            // itself is only visible through this loader.
            loader = new URLClassLoader("graalpy", urls.toArray(URL[]::new), PythonRuntime.class.getClassLoader());
        }
        return loader;
    }

    static File dir() {
        return new File(Paths.getHomeDirectory(), "python" + File.separator + lock().get(0).version());
    }

    static synchronized List<Jar> lock() {
        if (lock == null) {
            lock = parseLock(PythonRuntime.class.getResourceAsStream("graalpy.lock"));
        }
        return lock;
    }

    static List<Jar> parseLock(final InputStream in) {
        if (in == null) {
            throw new IllegalStateException("graalpy.lock is missing from SMEdit");
        }
        final List<Jar> jars = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                final String[] f = line.split("\\s+");
                final String[] gav = f[0].split(":");
                jars.add(new Jar(gav[0], gav[1], gav[2], f[1], Long.parseLong(f[2])));
            }
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("graalpy.lock is malformed", e);
        }
        return jars;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
