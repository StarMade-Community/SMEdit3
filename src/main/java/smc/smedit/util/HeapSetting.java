package smc.smedit.util;

import com.sun.management.OperatingSystemMXBean;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Applies Preferences &gt; Performance &gt; Max heap. A running JVM can't change
 * its maximum heap, and the installers and {@code java -jar} command lines start
 * with a fixed one, so when the saved value differs SMEdit starts itself again
 * with it. If that fails (say, more than the machine allows) it carries on with
 * the heap it has.
 */
public final class HeapSetting {

    public static final String PROP = "memory";
    /** In GB. Low enough for small machines, with room for the editor to open so it can be raised again. */
    public static final int MIN = 2;
    public static final int DEFAULT = 8;

    private static final Logger log = Logger.getLogger(HeapSetting.class.getName());
    /** Set on the restarted JVM, so it never restarts again. */
    private static final String MARKER = "smedit.heap.applied";
    private static final long GB = 1L << 30;

    private HeapSetting() {
    }

    /** The largest heap that can be chosen, in GB: this machine's memory, or 64 if that's more. */
    public static int max() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean os) {
            return (int) Math.max(64, os.getTotalMemorySize() / GB);
        }
        return 64;
    }

    /** A saved value as GB, kept within the limits; {@code fallback} when it's missing or unreadable. */
    public static int parse(String saved, int fallback) {
        try {
            return Math.min(Math.max(Integer.parseInt(saved.trim()), MIN), max());
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    /** Whether this JVM was started by {@link #apply}, and so has a parent waiting for it. */
    static boolean restarted() {
        return Boolean.getBoolean(MARKER);
    }

    /**
     * Starts SMEdit again with the saved heap when this JVM has another. Call first
     * thing in {@code main}. When it restarts it doesn't return: it waits for the
     * new process and exits with its code.
     */
    public static void apply(String[] args) {
        try {
            int gb = parse(GpuOffload.pref(PROP), 0);
            List<String> jvm = ManagementFactory.getRuntimeMXBean().getInputArguments();
            if (gb == 0 || restarted() || maxHeap(jvm) == gb * GB || debugged(jvm)) {
                return;
            }
            List<String> cmd = new ArrayList<>();
            cmd.add(javaBin());
            cmd.addAll(restartArgs(jvm, gb));
            cmd.add("-cp");
            cmd.add(System.getProperty("java.class.path"));
            cmd.add(GpuOffload.MAIN_CLASS);
            Collections.addAll(cmd, args);
            log.log(Level.INFO, "Restarting with a {0} GB heap", gb);
            Process p = new ProcessBuilder(cmd).inheritIO().start();
            // A JVM that can't have this heap gives up straight away.
            if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() != 0) {
                log.log(Level.WARNING, "SMEdit could not start with a {0} GB heap; using the default.", gb);
                return;
            }
            System.exit(p.waitFor());
        } catch (Exception e) {
            log.log(Level.WARNING, "The saved heap size could not be applied", e);
        }
    }

    /** The last {@code -Xmx} among some JVM arguments in bytes, or -1 without one. */
    static long maxHeap(List<String> jvm) {
        long bytes = -1;
        for (String a : jvm) {
            if (a.matches("-Xmx\\d+[kKmMgGtT]?")) {
                String digits = a.replaceAll("\\D", "");
                int unit = "kmgt".indexOf(Character.toLowerCase(a.charAt(a.length() - 1)));
                bytes = Long.parseLong(digits) << (10 * (unit + 1));
            }
        }
        return bytes;
    }

    /** {@code jvm} with the heap replaced. */
    static List<String> restartArgs(List<String> jvm, int gb) {
        List<String> out = new ArrayList<>(jvm);
        out.removeIf(a -> a.startsWith("-Xmx"));
        out.add("-Xmx" + gb + "g");
        out.add("-D" + MARKER + "=true");
        // The jar's manifest grants this, but only to java -jar.
        if (out.stream().noneMatch(a -> a.startsWith("--enable-native-access"))) {
            out.add("--enable-native-access=ALL-UNNAMED");
        }
        return out;
    }

    /** A debugger or profiler is attached to this JVM, and would be left behind. */
    private static boolean debugged(List<String> jvm) {
        return jvm.stream().anyMatch(a -> a.startsWith("-agent") || a.startsWith("-javaagent") || a.startsWith("-Xrun"));
    }

    private static String javaBin() {
        String name = "java";
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            // java.exe would open a console window unless SMEdit already runs in one.
            String self = ProcessHandle.current().info().command().orElse("").toLowerCase(Locale.ROOT);
            name = self.endsWith("java.exe") ? "java.exe" : "javaw.exe";
        }
        return System.getProperty("java.home") + File.separator + "bin" + File.separator + name;
    }
}
