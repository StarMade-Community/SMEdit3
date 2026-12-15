package smc.smedit.ui.tool;

import java.util.ArrayList;
import java.util.List;

import smc.smedit.ui.keymap.CommandIds;
import smc.smedit.ui.keymap.Keymap;

/**
 * One-line control hints for the active tool, shown in the status bar: what the
 * mouse does with this tool, then the camera controls. Keyboard parts come from
 * the {@link Keymap}, so they follow the user's bindings.
 */
public final class ToolHints {

    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().startsWith("mac");
    private static final String ALT = MAC ? "⌥" : "Alt+";
    private static final String SHIFT = MAC ? "⇧" : "Shift+";
    private static final String CTRL = MAC ? "⌃" : "Ctrl+";
    /** The key that turns snapping off while dragging (see {@link Snapping}). */
    private static final String FREE = MAC ? "⌃/⌘" : "Ctrl";

    private ToolHints() {
    }

    /** Hint segments ({@code [action, what it does]}) for the tool, then the camera. */
    public static List<String[]> forTool(EditorTool tool) {
        List<String[]> h = new ArrayList<>();
        switch (tool) {
            case SELECT:
                h.add(new String[]{"Click", "select"});
                h.add(new String[]{"Drag", "box-select"});
                h.add(new String[]{SHIFT + "Click", "add"});
                h.add(new String[]{"Double-click", "select connected (" + CTRL + " removes)"});
                break;
            case MOVE:
                h.add(new String[]{"Drag", "move the selection or entity"});
                h.add(new String[]{"Drag gizmo", "move along an axis / turn on a ring"});
                h.add(new String[]{SHIFT.replace("+", ""), "fine steps"});
                h.add(new String[]{FREE, "no snapping"});
                addKeys(h, "nudge", CommandIds.NUDGE_X_NEG, CommandIds.NUDGE_X_POS, CommandIds.NUDGE_Z_POS,
                        CommandIds.NUDGE_Z_NEG, CommandIds.NUDGE_Y_POS, CommandIds.NUDGE_Y_NEG);
                addKeys(h, "turn 90°", CommandIds.ENTITY_ROTATE_Y_POS, CommandIds.ENTITY_ROTATE_Y_NEG,
                        CommandIds.ENTITY_ROTATE_X_POS, CommandIds.ENTITY_ROTATE_X_NEG);
                break;
            case BUILD:
                h.add(new String[]{"Click / drag", "place blocks"});
                addKeys(h, "rotate block", CommandIds.BRUSH_ROTATE);
                break;
            case PAINT:
                h.add(new String[]{"Click / drag", "recolour blocks"});
                break;
            case ERASE:
                h.add(new String[]{"Click / drag", "remove blocks"});
                break;
            case FILL:
                h.add(new String[]{"Click", "flood-fill"});
                break;
            case LINE:
                h.add(new String[]{"Drag", "draw a line"});
                addKeys(h, "slab step", CommandIds.BRUSH_SLAB_STEP);
                break;
            case BOX:
                h.add(new String[]{"Drag", "corner to corner"});
                break;
            case SPHERE:
                h.add(new String[]{"Drag", "size the sphere"});
                break;
            case PICKER:
                h.add(new String[]{"Click", "sample a block into the brush"});
                break;
            case MIRROR:
                h.add(new String[]{"", "not available yet"});
                break;
            default:
                break;
        }
        if (tool != EditorTool.PICKER && tool != EditorTool.MIRROR) {
            h.add(new String[]{ALT + "Click", "pick block"});
        }
        h.add(new String[]{"Right-drag", "orbit"});
        h.add(new String[]{"Middle-drag", "pan"});
        h.add(new String[]{"Wheel", "zoom"});
        String fly = flyKeys();
        if (!fly.isEmpty()) {
            h.add(new String[]{fly, "fly (" + SHIFT.replace("+", "") + " faster)"});
        }
        String fp = Keymap.get().primaryText(CommandIds.VIEW_FIRST_PERSON);
        if (!fp.isEmpty()) {
            h.add(new String[]{fp, "first-person"});
        }
        return h;
    }

    /** The hints as one plain line: "Click select  ·  Drag box-select  ·  …". */
    public static String text(EditorTool tool) {
        StringBuilder sb = new StringBuilder();
        for (String[] seg : forTool(tool)) {
            if (sb.length() > 0) {
                sb.append("  \u00B7  ");
            }
            if (!seg[0].isEmpty()) {
                sb.append(seg[0]).append(' ');
            }
            sb.append(seg[1]);
        }
        return sb.toString();
    }

    /** The hints as HTML for a {@code JLabel}: actions in bold, separated by dots. */
    public static String html(EditorTool tool) {
        StringBuilder sb = new StringBuilder("<html>");
        boolean first = true;
        for (String[] seg : forTool(tool)) {
            if (!first) {
                sb.append(" &nbsp;·&nbsp; ");
            }
            first = false;
            if (!seg[0].isEmpty()) {
                sb.append("<b>").append(escape(seg[0])).append("</b> ");
            }
            sb.append(escape(seg[1]));
        }
        return sb.append("</html>").toString();
    }

    /** Adds "{keys} what" for the commands' first bindings, joined with "/"; nothing if none is bound. */
    private static void addKeys(List<String[]> h, String what, String... ids) {
        List<String> keys = new ArrayList<>();
        for (String id : ids) {
            String k = Keymap.get().primaryText(id);
            if (!k.isEmpty()) {
                keys.add(k);
            }
        }
        if (!keys.isEmpty()) {
            h.add(new String[]{String.join("/", keys), what});
        }
    }

    /** The fly-camera keys, e.g. "WASDEQ" or "↑/↓/←/→/PgUp/PgDn"; "" if none bound. */
    static String flyKeys() {
        List<String> keys = new ArrayList<>();
        boolean allSingle = true;
        for (String id : CommandIds.CAMERA_MOVES) {
            String k = Keymap.get().primaryText(id);
            if (!k.isEmpty()) {
                keys.add(k);
                allSingle &= k.length() == 1;
            }
        }
        return String.join(allSingle ? "" : "/", keys);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
