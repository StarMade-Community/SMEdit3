package smc.smedit.ui.tool;

import java.awt.event.InputEvent;
import java.util.Locale;
import java.util.Properties;

import smc.smedit.logic.StarMadeLogic;

/**
 * Snap steps for Move-tool drags, and how the keys held during a drag change them.
 *
 * <ul>
 *   <li>No modifier: the normal step. An entity moves in whole blocks, and a ring
 *       turns by the rotate step (15° unless changed in Preferences).</li>
 *   <li>Shift: the fine step (¼ block, 1° unless changed).</li>
 *   <li>Ctrl (or Cmd on macOS): no snapping.</li>
 * </ul>
 *
 * A block selection always moves in whole cells, and an entity docked on a rail
 * always snaps from rail to rail, whatever is held.
 */
public final class Snapping {

    public static final String PROP_ROTATE = "snap.rotate";
    public static final String PROP_ROTATE_FINE = "snap.rotate.fine";
    public static final String PROP_MOVE_FINE = "snap.move.fine";

    public static final double DEFAULT_ROTATE = 15;
    public static final double DEFAULT_ROTATE_FINE = 1;
    public static final double DEFAULT_MOVE_FINE = 0.25;

    /** What the held keys ask for. */
    public enum Mode { NORMAL, FINE, FREE }

    private static volatile double rotate = DEFAULT_ROTATE;
    private static volatile double rotateFine = DEFAULT_ROTATE_FINE;
    private static volatile double moveFine = DEFAULT_MOVE_FINE;

    private Snapping() {
    }

    /** The mode for a drag's modifiers (old- or new-style masks). Free wins over fine. */
    public static Mode mode(int modifiers) {
        int free = InputEvent.CTRL_MASK | InputEvent.CTRL_DOWN_MASK | InputEvent.META_DOWN_MASK;
        if (isMac()) {
            free |= InputEvent.META_MASK;
        }
        if ((modifiers & free) != 0) {
            return Mode.FREE;
        }
        if ((modifiers & (InputEvent.SHIFT_MASK | InputEvent.SHIFT_DOWN_MASK)) != 0) {
            return Mode.FINE;
        }
        return Mode.NORMAL;
    }

    /** Degrees a ring turns in; 0 = free. */
    public static double rotateStep(Mode m) {
        return m == Mode.FREE ? 0 : m == Mode.FINE ? rotateFine : rotate;
    }

    /** Blocks an entity moves in; 0 = free. */
    public static double moveStep(Mode m) {
        return m == Mode.FREE ? 0 : m == Mode.FINE ? moveFine : 1;
    }

    /** {@code v} rounded to a multiple of {@code step}; unchanged when the step is 0. */
    public static double snap(double v, double step) {
        return step <= 0 ? v : Math.round(v / step) * step;
    }

    public static double getRotate() {
        return rotate;
    }

    public static double getRotateFine() {
        return rotateFine;
    }

    public static double getMoveFine() {
        return moveFine;
    }

    /** Sets the steps for this session (Preferences stores them with {@link #store}). */
    public static void set(double rotateDeg, double rotateFineDeg, double moveFineBlocks) {
        rotate = clamp(rotateDeg, 1, 180, DEFAULT_ROTATE);
        rotateFine = clamp(rotateFineDeg, 0.1, 90, DEFAULT_ROTATE_FINE);
        moveFine = clamp(moveFineBlocks, 0.05, 1, DEFAULT_MOVE_FINE);
    }

    public static void load(Properties p) {
        set(parse(p.getProperty(PROP_ROTATE), DEFAULT_ROTATE),
                parse(p.getProperty(PROP_ROTATE_FINE), DEFAULT_ROTATE_FINE),
                parse(p.getProperty(PROP_MOVE_FINE), DEFAULT_MOVE_FINE));
    }

    public static void store(Properties p) {
        p.setProperty(PROP_ROTATE, String.valueOf(rotate));
        p.setProperty(PROP_ROTATE_FINE, String.valueOf(rotateFine));
        p.setProperty(PROP_MOVE_FINE, String.valueOf(moveFine));
    }

    /** Loads the saved steps from the app's preferences; keeps the defaults if there are none. */
    public static void loadFromPrefs() {
        try {
            load(StarMadeLogic.getProps());
        } catch (RuntimeException ignored) {
            // no prefs store — defaults stand
        }
    }

    private static double parse(String s, double def) {
        try {
            return s == null ? def : Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static double clamp(double v, double lo, double hi, double def) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return def;
        }
        return Math.max(lo, Math.min(hi, v));
    }

    private static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac");
    }
}
