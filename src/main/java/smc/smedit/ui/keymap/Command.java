package smc.smedit.ui.keymap;

import javax.swing.Action;

/**
 * One bindable command in the {@link Keymap}: a menu action, an editor tool, a
 * block operation or a fly-camera key.
 *
 * <p>{@link Kind#TRIGGER} commands run their {@link #action()} once per key
 * press. {@link Kind#HOLD} commands (the fly-camera moves) have no action: the
 * viewport polls whether their key is held, and Shift held with them means "faster",
 * so a hold key also claims its Shift variant.
 */
public final class Command {

    public enum Kind { TRIGGER, HOLD }

    private final String id;
    private final String name;
    private final String category;
    private final Kind kind;
    private final Action action;
    private final boolean inMenu;

    private Command(String id, String name, String category, Kind kind, Action action, boolean inMenu) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.kind = kind;
        this.action = action;
        this.inMenu = inMenu;
    }

    /** A command run by a key press, not shown in any menu. */
    public static Command trigger(String id, String name, String category, Action action) {
        return new Command(id, name, category, Kind.TRIGGER, action, false);
    }

    /**
     * A command whose {@link Action} sits in a menu. Its first binding is installed
     * as the menu accelerator (when it isn't a single key), so the menu both shows
     * and handles it.
     */
    public static Command menu(String id, String name, String category, Action action) {
        return new Command(id, name, category, Kind.TRIGGER, action, true);
    }

    /** A held key, polled by the viewport (no action). */
    public static Command hold(String id, String name, String category) {
        return new Command(id, name, category, Kind.HOLD, null, false);
    }

    /** Stable id: the key for presets and stored overrides. Never shown. */
    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String category() {
        return category;
    }

    public Kind kind() {
        return kind;
    }

    public Action action() {
        return action;
    }

    public boolean inMenu() {
        return inMenu;
    }

    @Override
    public String toString() {
        return category + " › " + name;
    }
}
