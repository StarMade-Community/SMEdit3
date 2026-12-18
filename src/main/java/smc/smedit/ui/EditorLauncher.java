package smc.smedit.ui;

import java.io.File;
import java.util.List;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.SwingUtilities;

import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.ui.logic.ShipTreeLogic;
import smc.smedit.util.GlobalConfiguration;
import smc.smedit.util.Updater;

/**
 * Starts the editor: resolves and loads the StarMade install, opens the main
 * window ({@link RenderFrame}) and loads a default blueprint into it.
 */
public final class EditorLauncher {

    private static final Logger log = Logger.getLogger(EditorLauncher.class.getName());

    private EditorLauncher() {
    }

    /**
     * Call on the EDT. Resolves the install folder here (it may show a chooser), then
     * registers plugins and loads the block config (~1s, see setBaseDir) on a worker
     * thread so the EDT stays responsive, and builds the editor back on the EDT.
     */
    public static void launch(String[] args) {
        String home = resolveHome();
        Thread loader = new Thread(() -> {
            try {
                StarMadeLogic.setBaseDir(home);
            } catch (Throwable t) {
                // Open the editor anyway (with whatever loaded) rather than leave no window.
                log.log(Level.SEVERE, "Loading the StarMade install failed: " + home, t);
            }
            SwingUtilities.invokeLater(() -> startup(args));
        }, "SMEdit preload");
        loader.start();
    }

    /**
     * Resolves the StarMade install folder (may prompt, so call on the EDT) and
     * returns it. Loading it is {@link StarMadeLogic#setBaseDir}'s job.
     */
    private static String resolveHome() {
        Properties props = StarMadeLogic.getProps();
        String home = props.getProperty("starmade.home", "");
        if (!StarMadeLogic.isStarMadeDirectory(home)) {
            if (StarMadeLogic.isStarMadeDirectory(System.getProperty("user.dir"))) {
                home = System.getProperty("user.dir");
            } else {
                File chosen = StarMadeDirChooser.choose(null,
                        home.isEmpty() ? null : new File(home));
                if (chosen == null) {
                    System.exit(0);
                }
                home = chosen.getAbsolutePath();
            }
            props.put("starmade.home", home);
            StarMadeLogic.saveProps();
        }
        return home;
    }

    /** Opens the main window and loads the default blueprint. Call on the EDT. */
    private static void startup(String[] args) {
        final RenderFrame f = new RenderFrame(args);
        f.setVisible(true);
        Updater.checkAsync(f);
        try {
            // Load the first available default blueprint (e.g. an Isanth from the
            // install's blueprints-default) rather than a hardcoded name — the old
            // "Omen-Navy-Class" was an empty auto-created folder that crashed the
            // renderer. Start with an empty editor if none are present.
            final String defaultName = firstDefaultBlueprint();
            if (defaultName != null) {
                final ShipSpec spec = ShipTreeLogic.getBlueprintSpec(defaultName, true);
                IRunnableWithProgress t = cb -> {
                    StarMadeLogic.getInstance().setCurrentModel(spec);
                    StarMadeLogic.setModel(ShipTreeLogic.loadShip(spec, cb));
                };
                log.log(Level.INFO, "Loading default blueprint: {0}", defaultName);
                f.loadInBackground("Loading " + defaultName + "…", t);
            } else {
                log.log(Level.INFO, "No default blueprint found; starting with an empty editor.");
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Ship load failed!", e);
        }
        log.config("Main application started: " + GlobalConfiguration.NAME);
    }

    /**
     * Picks a default blueprint to open on startup: the first valid blueprint in
     * the install's {@code blueprints-default} (one with a {@code header.smbph}),
     * preferring an "Isanth". Returns {@code null} if none are available.
     */
    private static String firstDefaultBlueprint() {
        try {
            List<String> names = BlueprintLogic.getDefaultBlueprintNames();
            if (names != null && !names.isEmpty()) {
                for (String n : names) {
                    if (n.toLowerCase().contains("isanth")) {
                        return n;
                    }
                }
                return names.get(0);
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not list default blueprints.", e);
        }
        return null;
    }
}
