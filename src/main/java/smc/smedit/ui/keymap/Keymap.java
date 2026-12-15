package smc.smedit.ui.keymap;

import java.awt.Component;
import java.awt.Dialog;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

import smc.smedit.logic.StarMadeLogic;

/**
 * The registry of bindable commands and their current key bindings.
 *
 * <p>A binding is resolved as: the user's override for the command if there is
 * one, else the chosen {@link KeymapPreset}'s default. Only the preset id and the
 * overrides are stored ({@code keymap.preset}, {@code keymap.key.<command id>} in
 * {@link StarMadeLogic#getProps()}); defaults stay in code.
 *
 * <p>Key presses reach commands two ways. A menu command's first modified binding
 * is installed as its menu accelerator, so Swing (or the macOS menu bar) runs it as
 * before. Everything else goes through one {@link KeyEventDispatcher} on the main
 * window: single-key bindings only while the viewport has focus (they would
 * otherwise type into fields or trip list type-ahead), modified ones anywhere in
 * the window except text fields. Held fly-camera keys are polled by the viewport
 * through {@link #heldCommand}.
 */
public final class Keymap {

    public static final String PROP_PRESET = "keymap.preset";
    public static final String PROP_PREFIX = "keymap.key.";

    private static final Keymap INSTANCE = new Keymap();

    public static Keymap get() {
        return INSTANCE;
    }

    private final Map<String, Command> commands = new LinkedHashMap<>();
    private KeymapPreset preset = KeymapPreset.DEFAULT;
    private final Map<String, List<KeyStroke>> overrides = new HashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Window window;
    private Component viewport;
    private KeyEventDispatcher dispatcher;

    Keymap() {
    }

    // ------------------------------------------------------------------
    // Registry
    // ------------------------------------------------------------------

    /** Adds a command, or replaces the one with the same id. Installs its accelerator. */
    public void register(Command c) {
        synchronized (this) {
            commands.put(c.id(), c);
        }
        updateAccelerator(c);
    }

    /** Drops every registered command the predicate matches (e.g. stale operations). */
    public synchronized void removeIf(Predicate<Command> p) {
        commands.values().removeIf(p);
    }

    /** All registered commands, in registration order. */
    public synchronized List<Command> commands() {
        return new ArrayList<>(commands.values());
    }

    public synchronized Command command(String id) {
        return commands.get(id);
    }

    /** The registered action for a command, or null. */
    public Action action(String id) {
        Command c = command(id);
        return c == null ? null : c.action();
    }

    // ------------------------------------------------------------------
    // Bindings
    // ------------------------------------------------------------------

    public synchronized KeymapPreset preset() {
        return preset;
    }

    /** A copy of the user's overrides (an empty list means "explicitly unbound"). */
    public synchronized Map<String, List<KeyStroke>> overrides() {
        return new HashMap<>(overrides);
    }

    /** The effective bindings of a command (empty when unbound). */
    public synchronized List<KeyStroke> bindings(String id) {
        return resolve(preset, overrides, id);
    }

    /** Display text of a command's bindings, e.g. "⌘Z" or "Ctrl+Y, Ctrl+Shift+Z"; "" if unbound. */
    public String bindingText(String id) {
        return KeyStrokes.display(bindings(id));
    }

    /** The first binding's display text, or "" if unbound — for compact hints. */
    public String primaryText(String id) {
        List<KeyStroke> b = bindings(id);
        return b.isEmpty() ? "" : KeyStrokes.display(b.get(0));
    }

    public static List<KeyStroke> resolve(KeymapPreset preset, Map<String, List<KeyStroke>> overrides, String id) {
        List<KeyStroke> o = overrides.get(id);
        return o != null ? o : preset.defaults(id);
    }

    /**
     * Replaces the preset and overrides, re-installs accelerators, persists, and
     * notifies listeners. Overrides equal to the preset's default are dropped.
     */
    public void apply(KeymapPreset newPreset, Map<String, List<KeyStroke>> newOverrides) {
        synchronized (this) {
            preset = newPreset;
            overrides.clear();
            newOverrides.forEach((id, ks) -> {
                if (!ks.equals(newPreset.defaults(id))) {
                    overrides.put(id, List.copyOf(ks));
                }
            });
        }
        for (Command c : commands()) {
            updateAccelerator(c);
        }
        saveToPrefs();
        fireChanged();
    }

    // ------------------------------------------------------------------
    // Persistence
    // ------------------------------------------------------------------

    /** Loads preset + overrides from {@code props} (no listeners fired, nothing saved). */
    public void load(Properties props) {
        synchronized (this) {
            preset = KeymapPreset.byId(props.getProperty(PROP_PRESET, KeymapPreset.DEFAULT.id()));
            overrides.clear();
            for (String key : props.stringPropertyNames()) {
                if (key.startsWith(PROP_PREFIX)) {
                    overrides.put(key.substring(PROP_PREFIX.length()),
                            List.copyOf(KeyStrokes.parseList(props.getProperty(key))));
                }
            }
        }
        for (Command c : commands()) {
            updateAccelerator(c);
        }
    }

    /** Writes preset + overrides into {@code props}, replacing any stored before. */
    public synchronized void store(Properties props) {
        for (String key : props.stringPropertyNames()) {
            if (key.startsWith(PROP_PREFIX)) {
                props.remove(key);
            }
        }
        props.setProperty(PROP_PRESET, preset.id());
        overrides.forEach((id, ks) -> props.setProperty(PROP_PREFIX + id, KeyStrokes.format(ks)));
    }

    public void loadFromPrefs() {
        load(StarMadeLogic.getProps());
    }

    private void saveToPrefs() {
        if (this != INSTANCE) {
            return; // scratch keymaps (tests) never touch the user's prefs
        }
        try {
            store(StarMadeLogic.getProps());
            StarMadeLogic.saveProps();
        } catch (RuntimeException ignored) {
            // no prefs store (tests / headless) — bindings still apply for this session
        }
    }

    // ------------------------------------------------------------------
    // Listeners
    // ------------------------------------------------------------------

    /** Called (on the caller's thread) after the bindings change. */
    public void addListener(Runnable l) {
        listeners.add(l);
    }

    public void removeListener(Runnable l) {
        listeners.remove(l);
    }

    private void fireChanged() {
        for (Runnable l : listeners) {
            l.run();
        }
    }

    // ------------------------------------------------------------------
    // Conflicts
    // ------------------------------------------------------------------

    /** Another command that already uses a key stroke. */
    public record Conflict(Command command, KeyStroke stroke) {
    }

    /**
     * Whether binding {@code ka} to {@code a} would collide with {@code kb} on {@code b}.
     * A held camera key claims its key with or without Shift (Shift flies faster),
     * so it collides with any plain or Shift-only stroke on the same key.
     */
    public static boolean clash(Command a, KeyStroke ka, Command b, KeyStroke kb) {
        boolean holdA = a.kind() == Command.Kind.HOLD;
        boolean holdB = b.kind() == Command.Kind.HOLD;
        if (!holdA && !holdB) {
            return ka.equals(kb);
        }
        if (ka.getKeyCode() != kb.getKeyCode()) {
            return false;
        }
        if (holdA && holdB) {
            return true;
        }
        KeyStroke trigger = holdA ? kb : ka;
        return (trigger.getModifiers() & KeyStrokes.MODIFIER_MASK & ~InputEvent.SHIFT_DOWN_MASK) == 0;
    }

    /** Commands (other than {@code target}) whose bindings clash with {@code stroke} on {@code target}. */
    public static List<Conflict> conflicts(Collection<Command> all, Function<String, List<KeyStroke>> bindings,
            Command target, KeyStroke stroke) {
        List<Conflict> out = new ArrayList<>();
        for (Command other : all) {
            if (other.id().equals(target.id())) {
                continue;
            }
            for (KeyStroke ks : bindings.apply(other.id())) {
                if (clash(target, stroke, other, ks)) {
                    out.add(new Conflict(other, ks));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Dispatch
    // ------------------------------------------------------------------

    /**
     * The HOLD command whose key is {@code keyCode}, or null. Ctrl/Alt/Meta
     * combinations never fly the camera; Shift is allowed (it means faster).
     */
    public String heldCommand(int keyCode, int modifiersEx) {
        if ((modifiersEx & (InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0) {
            return null;
        }
        for (Command c : commands()) {
            if (c.kind() == Command.Kind.HOLD) {
                for (KeyStroke ks : bindings(c.id())) {
                    if (ks.getKeyCode() == keyCode) {
                        return c.id();
                    }
                }
            }
        }
        return null;
    }

    /** Whether any of a HOLD command's keys is in {@code pressedKeyCodes}. */
    public boolean isHeld(String id, Set<Integer> pressedKeyCodes) {
        for (KeyStroke ks : bindings(id)) {
            if (pressedKeyCodes.contains(ks.getKeyCode())) {
                return true;
            }
        }
        return false;
    }

    /** The TRIGGER command bound to {@code ks}, or null. */
    public Command triggerFor(KeyStroke ks) {
        for (Command c : commands()) {
            if (c.kind() == Command.Kind.TRIGGER && bindings(c.id()).contains(ks)) {
                return c;
            }
        }
        return null;
    }

    /** The binding installed as a menu command's accelerator: its first non-single-key one. */
    public KeyStroke menuAccelerator(Command c) {
        if (!c.inMenu()) {
            return null;
        }
        for (KeyStroke ks : bindings(c.id())) {
            if (!KeyStrokes.isPlain(ks)) {
                return ks;
            }
        }
        return null;
    }

    private void updateAccelerator(Command c) {
        if (c.action() != null && c.inMenu()) {
            KeyStroke ks = menuAccelerator(c);
            if (SwingUtilities.isEventDispatchThread()) {
                c.action().putValue(Action.ACCELERATOR_KEY, ks);
            } else {
                SwingUtilities.invokeLater(() -> c.action().putValue(Action.ACCELERATOR_KEY, ks));
            }
        }
    }

    /** The component whose focus enables single-key bindings (the GL viewport). */
    public void setViewport(Component viewport) {
        this.viewport = viewport;
    }

    /** Starts routing key presses in {@code mainWindow} (and its non-dialog children) to commands. */
    public synchronized void install(Window mainWindow) {
        this.window = mainWindow;
        if (dispatcher == null) {
            dispatcher = this::dispatch;
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(dispatcher);
        }
    }

    private boolean dispatch(KeyEvent e) {
        if (e.getID() != KeyEvent.KEY_PRESSED || e.isConsumed() || window == null) {
            return false;
        }
        Component src = e.getComponent();
        Window w = src instanceof Window sw ? sw : SwingUtilities.getWindowAncestor(src);
        if (w == null || (w != window && (w instanceof Dialog || w.getOwner() != window))) {
            return false; // Preferences, script editor, … keep their keys
        }
        Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (focus instanceof JTextComponent) {
            return false; // typing; real menu accelerators still work through Swing
        }
        KeyStroke ks = KeyStrokes.of(e);
        if (ks == null) {
            return false;
        }
        boolean inViewport = viewport != null && focus != null && SwingUtilities.isDescendingFrom(focus, viewport);
        if (KeyStrokes.isPlain(ks) && !inViewport) {
            return false;
        }
        Command c = triggerFor(ks);
        if (c == null || c.action() == null) {
            return false;
        }
        if (ks.equals(menuAccelerator(c)) && menuHandles(focus)) {
            return false;
        }
        if (!c.action().isEnabled()) {
            return false;
        }
        c.action().actionPerformed(new ActionEvent(src, ActionEvent.ACTION_PERFORMED, c.id()));
        e.consume();
        return true;
    }

    /**
     * Whether the menu bar will see an accelerator itself: always with the macOS
     * screen menu bar; otherwise only when a Swing component has focus (the GL
     * viewport's heavyweight surface never reaches Swing's key bindings).
     */
    private static boolean menuHandles(Component focus) {
        if (KeyStrokes.isMac() && Boolean.getBoolean("apple.laf.useScreenMenuBar")) {
            return true;
        }
        return focus instanceof JComponent;
    }
}
