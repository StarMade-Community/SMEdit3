package smc.smedit.ui.keymap;

import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.KeyStroke;

/**
 * Parsing, persisting and displaying key strokes.
 *
 * <p>Presets and stored overrides use AWT's own key stroke syntax
 * ({@code "ctrl shift pressed Z"}, see {@link KeyStroke#getKeyStroke(String)}),
 * with one extra modifier token, {@code menu}, meaning the platform's menu
 * shortcut key: Cmd on macOS, Ctrl elsewhere. A binding list is several of those
 * joined with {@code |}; {@code none} is an explicit empty list.
 */
public final class KeyStrokes {

    /** The modifier bits a binding can carry; everything else (mouse buttons, …) is ignored. */
    public static final int MODIFIER_MASK = InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK
            | InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK;

    /** Stored value of an explicitly unbound command. */
    public static final String NONE = "none";

    private KeyStrokes() {
    }

    /** Whether this is macOS (Cmd is the menu key). */
    public static boolean isMacPlatform() {
        return isMac();
    }

    static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac");
    }

    /** The menu shortcut modifier (Cmd on macOS, Ctrl elsewhere) as an extended mask. */
    public static int menuMask() {
        if (!GraphicsEnvironment.isHeadless()) {
            try {
                return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
            } catch (RuntimeException ignored) {
                // fall through to the OS guess
            }
        }
        return isMac() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
    }

    /** One key stroke, or null if {@code spec} is blank or unparseable. */
    public static KeyStroke parse(String spec) {
        if (spec == null || spec.isBlank()) {
            return null;
        }
        String menu = menuMask() == InputEvent.META_DOWN_MASK ? "meta" : "ctrl";
        String s = (" " + spec.trim() + " ").replace(" menu ", " " + menu + " ").trim();
        KeyStroke ks = KeyStroke.getKeyStroke(s);
        return ks == null ? null : normalize(ks);
    }

    /** A {@code |}-separated binding list; {@code none} or blank is empty. Bad entries are dropped. */
    public static List<KeyStroke> parseList(String spec) {
        List<KeyStroke> out = new ArrayList<>();
        if (spec == null || spec.isBlank() || NONE.equalsIgnoreCase(spec.trim())) {
            return out;
        }
        for (String part : spec.split("\\|")) {
            KeyStroke ks = parse(part);
            if (ks != null && !out.contains(ks)) {
                out.add(ks);
            }
        }
        return out;
    }

    /** The storable form of a binding list (round-trips through {@link #parseList}). */
    public static String format(List<KeyStroke> strokes) {
        if (strokes == null || strokes.isEmpty()) {
            return NONE;
        }
        StringBuilder sb = new StringBuilder();
        for (KeyStroke ks : strokes) {
            if (sb.length() > 0) {
                sb.append('|');
            }
            sb.append(ks.toString());
        }
        return sb.toString();
    }

    /** A key-pressed stroke for {@code code} with only the binding modifiers kept. */
    public static KeyStroke of(int keyCode, int modifiersEx) {
        return KeyStroke.getKeyStroke(keyCode, modifiersEx & MODIFIER_MASK);
    }

    /** The key-pressed stroke a key event matches, or null for a lone modifier key. */
    public static KeyStroke of(KeyEvent e) {
        if (isModifierKey(e.getKeyCode()) || e.getKeyCode() == KeyEvent.VK_UNDEFINED) {
            return null;
        }
        return of(e.getKeyCode(), e.getModifiersEx());
    }

    static KeyStroke normalize(KeyStroke ks) {
        return of(ks.getKeyCode(), ks.getModifiers());
    }

    public static boolean isModifierKey(int code) {
        return code == KeyEvent.VK_SHIFT || code == KeyEvent.VK_CONTROL || code == KeyEvent.VK_ALT
                || code == KeyEvent.VK_META || code == KeyEvent.VK_ALT_GRAPH || code == KeyEvent.VK_CAPS_LOCK;
    }

    /**
     * Whether a stroke is a "single key": no Ctrl/Alt/Meta and not a function key.
     * Those would type into a text field or trip list type-ahead, so they only
     * fire while the viewport has focus, and are never installed as menu accelerators.
     */
    public static boolean isPlain(KeyStroke ks) {
        int mods = ks.getModifiers() & (InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK
                | InputEvent.META_DOWN_MASK | InputEvent.ALT_GRAPH_DOWN_MASK);
        if (mods != 0) {
            return false;
        }
        int c = ks.getKeyCode();
        boolean fKey = (c >= KeyEvent.VK_F1 && c <= KeyEvent.VK_F12) || (c >= KeyEvent.VK_F13 && c <= KeyEvent.VK_F24);
        return !fKey;
    }

    /** Human-readable text for one stroke, in the platform's style (⇧⌘Z / Ctrl+Shift+Z). */
    public static String display(KeyStroke ks) {
        if (ks == null) {
            return "";
        }
        int m = ks.getModifiers();
        String key = keyName(ks.getKeyCode());
        if (isMac()) {
            StringBuilder sb = new StringBuilder();
            if ((m & InputEvent.CTRL_DOWN_MASK) != 0) {
                sb.append('⌃');
            }
            if ((m & InputEvent.ALT_DOWN_MASK) != 0) {
                sb.append('⌥');
            }
            if ((m & InputEvent.SHIFT_DOWN_MASK) != 0) {
                sb.append('⇧');
            }
            if ((m & InputEvent.META_DOWN_MASK) != 0) {
                sb.append('⌘');
            }
            return sb + key;
        }
        StringBuilder sb = new StringBuilder();
        if ((m & InputEvent.CTRL_DOWN_MASK) != 0) {
            sb.append("Ctrl+");
        }
        if ((m & InputEvent.ALT_DOWN_MASK) != 0) {
            sb.append("Alt+");
        }
        if ((m & InputEvent.SHIFT_DOWN_MASK) != 0) {
            sb.append("Shift+");
        }
        if ((m & InputEvent.META_DOWN_MASK) != 0) {
            sb.append("Meta+");
        }
        return sb + key;
    }

    /** Display text for a binding list, comma-joined; empty when unbound. */
    public static String display(List<KeyStroke> strokes) {
        StringBuilder sb = new StringBuilder();
        for (KeyStroke ks : strokes) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(display(ks));
        }
        return sb.toString();
    }

    /** Short display name for a key code ("A", "Num 1", "`", "Page Up"). */
    public static String keyName(int code) {
        if (code >= KeyEvent.VK_NUMPAD0 && code <= KeyEvent.VK_NUMPAD9) {
            return "Num " + (code - KeyEvent.VK_NUMPAD0);
        }
        switch (code) {
            case KeyEvent.VK_UP:
                return "\u2191";
            case KeyEvent.VK_DOWN:
                return "\u2193";
            case KeyEvent.VK_LEFT:
                return "\u2190";
            case KeyEvent.VK_RIGHT:
                return "\u2192";
            case KeyEvent.VK_PAGE_UP:
                return "PgUp";
            case KeyEvent.VK_PAGE_DOWN:
                return "PgDn";
            case KeyEvent.VK_BACK_QUOTE:
                return "`";
            case KeyEvent.VK_COMMA:
                return ",";
            case KeyEvent.VK_PERIOD:
                return ".";
            case KeyEvent.VK_DECIMAL:
                return "Num .";
            case KeyEvent.VK_SLASH:
                return "/";
            case KeyEvent.VK_SEMICOLON:
                return ";";
            case KeyEvent.VK_OPEN_BRACKET:
                return "[";
            case KeyEvent.VK_CLOSE_BRACKET:
                return "]";
            case KeyEvent.VK_MINUS:
                return "-";
            case KeyEvent.VK_EQUALS:
                return "=";
            default:
                return KeyEvent.getKeyText(code);
        }
    }
}
