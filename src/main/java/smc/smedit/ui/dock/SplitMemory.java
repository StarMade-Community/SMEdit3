package smc.smedit.ui.dock;

import smc.smedit.util.Paths;

import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Remembers the divider of a plain {@link JSplitPane} (one that lives inside a
 * panel, so Modern Docking's layout.xml doesn't cover it) between launches.
 * Proportions are kept in {@code splits.properties} next to layout.xml.
 */
public final class SplitMemory {

    private static final Logger LOG = Logger.getLogger(SplitMemory.class.getName());
    private static final String FILE_NAME = "splits.properties";
    private static final Properties PROPS = new Properties();
    private static boolean sLoaded;
    private static Timer sSaveTimer;

    private SplitMemory() {
    }

    /**
     * Restores {@code split}'s saved proportion the first time it is laid out
     * with a real size, then saves it whenever the user moves the divider.
     */
    public static void remember(JSplitPane split, String key) {
        load();
        boolean[] restored = {false};
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (restored[0] || extent(split) <= 0) {
                    return;
                }
                restored[0] = true;
                Double saved = saved(key);
                if (saved != null) {
                    split.setDividerLocation(saved);
                }
            }
        });
        split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
            int extent = extent(split);
            // Skip the layout passes before restore, and hidden / collapsed panes.
            if (!restored[0] || extent <= 0 || !split.isShowing()) {
                return;
            }
            double p = split.getDividerLocation() / (double) extent;
            if (p > 0 && p < 1) {
                PROPS.setProperty(key, Double.toString(p));
                scheduleSave();
            }
        });
    }

    static Double saved(String key) {
        String v = PROPS.getProperty(key);
        if (v == null) {
            return null;
        }
        try {
            double p = Double.parseDouble(v);
            return p > 0 && p < 1 ? p : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static int extent(JSplitPane split) {
        int size = split.getOrientation() == JSplitPane.VERTICAL_SPLIT ? split.getHeight() : split.getWidth();
        return size - split.getDividerSize();
    }

    private static File file() {
        return new File(Paths.getSettingsDirectory(), FILE_NAME);
    }

    private static synchronized void load() {
        if (sLoaded) {
            return;
        }
        sLoaded = true;
        File f = file();
        if (!f.isFile()) {
            return;
        }
        try (Reader r = new FileReader(f)) {
            PROPS.load(r);
        } catch (IOException | IllegalArgumentException ex) {
            LOG.log(Level.WARNING, "Couldn't read " + f, ex);
        }
    }

    /** Divider drags fire many events; write once things settle. */
    private static void scheduleSave() {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(SplitMemory::scheduleSave);
            return;
        }
        if (sSaveTimer == null) {
            sSaveTimer = new Timer(500, e -> save());
            sSaveTimer.setRepeats(false);
        }
        sSaveTimer.restart();
    }

    private static synchronized void save() {
        File f = file();
        try (Writer w = new FileWriter(f)) {
            PROPS.store(w, "SMEdit split pane positions");
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "Couldn't write " + f, ex);
        }
    }
}
