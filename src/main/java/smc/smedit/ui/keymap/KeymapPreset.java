package smc.smedit.ui.keymap;

import static smc.smedit.ui.keymap.CommandIds.*;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.KeyStroke;

import smc.smedit.ui.tool.EditorTool;

/**
 * Built-in default keymaps. A preset gives every command its default bindings;
 * the user's overrides sit on top of whichever preset is chosen.
 *
 * <p>Bindings are in {@link KeyStrokes} syntax: {@code menu} is Cmd on macOS and
 * Ctrl elsewhere, a literal {@code ctrl} is Ctrl everywhere. Commands a preset
 * leaves out are unbound under it.
 *
 * <p>The Blender- and Maya-like presets borrow those programs' muscle memory where
 * SMEdit has a matching command. Neither program flies the camera with WASD, so
 * both move the fly camera to the arrow keys (Page Up / Down for up and down),
 * freeing the letters for tools.
 */
public enum KeymapPreset {

    DEFAULT("default", "SMEdit (default)") {
        @Override
        void define(Map<String, String> m) {
            common(m);
            m.put(EDIT_REDO, "menu Y|menu shift Z");
            m.put(VIEW_FIRST_PERSON, "C");
            m.put(VIEW_QUAD, "SPACE");
            m.put(tool(EditorTool.SELECT), "V");
            m.put(tool(EditorTool.MOVE), "M");
            m.put(tool(EditorTool.BUILD), "B");
            m.put(tool(EditorTool.PAINT), "P");
            // Erase (E) and Sphere (S) would clash with the fly camera: unbound.
            m.put(tool(EditorTool.FILL), "G");
            m.put(tool(EditorTool.LINE), "L");
            m.put(tool(EditorTool.BOX), "X");
            m.put(tool(EditorTool.PICKER), "I");
            m.put(tool(EditorTool.MIRROR), "R");
            // The arrows are free here (the camera flies on WASD): Alt+arrows turn the entity 90°.
            m.put(ENTITY_ROTATE_Y_POS, "alt LEFT");
            m.put(ENTITY_ROTATE_Y_NEG, "alt RIGHT");
            m.put(ENTITY_ROTATE_X_POS, "alt UP");
            m.put(ENTITY_ROTATE_X_NEG, "alt DOWN");
            m.put(ENTITY_ROTATE_Z_POS, "alt COMMA");
            m.put(ENTITY_ROTATE_Z_NEG, "alt PERIOD");
            // Plain arrows nudge one block (Up/Down = ±Z, fore/aft), Page Up/Down = ±Y.
            m.put(NUDGE_X_NEG, "LEFT");
            m.put(NUDGE_X_POS, "RIGHT");
            m.put(NUDGE_Z_POS, "UP");
            m.put(NUDGE_Z_NEG, "DOWN");
            m.put(NUDGE_Y_POS, "PAGE_UP");
            m.put(NUDGE_Y_NEG, "PAGE_DOWN");
            m.put(BRUSH_ROTATE, "T");
            m.put(BRUSH_ROTATE_BACK, "shift T");
            m.put(BRUSH_SLAB_STEP, "J");
            m.put(CAMERA_FORWARD, "W");
            m.put(CAMERA_BACK, "S");
            m.put(CAMERA_LEFT, "A");
            m.put(CAMERA_RIGHT, "D");
            m.put(CAMERA_UP, "E");
            m.put(CAMERA_DOWN, "Q");
        }
    },

    BLENDER("blender", "Blender-like") {
        @Override
        void define(Map<String, String> m) {
            common(m);
            m.put(EDIT_REDO, "menu shift Z");
            m.put(FILE_QUIT, "menu Q");
            // Numpad views: 1 front, 3 side, 7 top; Ctrl flips to the opposite side.
            m.put(VIEW_FRONT, "NUMPAD1");
            m.put(VIEW_BACK, "ctrl NUMPAD1");
            m.put(VIEW_SIDE_POS_X, "NUMPAD3");
            m.put(VIEW_SIDE_NEG_X, "ctrl NUMPAD3");
            m.put(VIEW_TOP, "NUMPAD7");
            m.put(VIEW_BOTTOM, "ctrl NUMPAD7");
            m.put(VIEW_ORTHOGRAPHIC, "NUMPAD5");
            m.put(VIEW_QUAD, "ctrl alt Q");                   // Toggle Quad View
            m.put(VIEW_RESET_CAMERA, "HOME");                // View All
            m.put(VIEW_FIRST_PERSON, "shift BACK_QUOTE");     // Walk navigation
            m.put(tool(EditorTool.SELECT), "W");               // cycle select tools
            m.put(tool(EditorTool.MOVE), "G");                 // Grab
            m.put(tool(EditorTool.BUILD), "shift A");          // Add
            m.put(tool(EditorTool.PAINT), "P");
            m.put(tool(EditorTool.ERASE), "X");                // Delete
            m.put(tool(EditorTool.FILL), "F");                 // Fill
            m.put(tool(EditorTool.LINE), "L");
            m.put(tool(EditorTool.BOX), "B");
            m.put(tool(EditorTool.SPHERE), "O");
            m.put(tool(EditorTool.PICKER), "E");               // Eyedropper
            m.put(tool(EditorTool.MIRROR), "ctrl M");          // Mirror
            m.put(BRUSH_ROTATE, "R");                          // Rotate
            m.put(BRUSH_ROTATE_BACK, "shift R");
            m.put(BRUSH_SLAB_STEP, "shift S");                 // Snap menu
            entityRotateAndNudge(m);
            arrowCamera(m);
        }
    },

    MAYA("maya", "Maya-like") {
        @Override
        void define(Map<String, String> m) {
            common(m);
            m.put(EDIT_REDO, "shift Z|menu shift Z");
            m.put(FILE_QUIT, "menu Q");
            m.put(VIEW_RESET_CAMERA, "A");                    // Frame All
            m.put(VIEW_QUAD, "SPACE");                        // tap: maximize / restore the pane
            m.put(VIEW_SHADING_WIREFRAME, "4");               // 4 / 5 / 6: wireframe, shaded, textured
            m.put(VIEW_SHADING_UNTEXTURED, "5");
            m.put(VIEW_SHADING_TEXTURED, "6");
            m.put(VIEW_FIRST_PERSON, "C");
            m.put(tool(EditorTool.SELECT), "Q");              // Q W E: select, move, (rotate)
            m.put(tool(EditorTool.MOVE), "W");
            m.put(tool(EditorTool.MIRROR), "E");
            m.put(tool(EditorTool.BUILD), "B");
            m.put(tool(EditorTool.PAINT), "P");
            m.put(tool(EditorTool.ERASE), "DELETE");
            m.put(tool(EditorTool.FILL), "G");
            m.put(tool(EditorTool.LINE), "L");
            m.put(tool(EditorTool.BOX), "X");
            m.put(tool(EditorTool.SPHERE), "O");
            m.put(tool(EditorTool.PICKER), "I");
            m.put(BRUSH_ROTATE, "R");
            m.put(BRUSH_ROTATE_BACK, "shift R");
            m.put(BRUSH_SLAB_STEP, "J");                      // J: Maya's step-snap key
            entityRotateAndNudge(m);
            arrowCamera(m);
        }
    };

    private final String id;
    private final String label;
    private Map<String, List<KeyStroke>> defaults;

    KeymapPreset(String id, String label) {
        this.id = id;
        this.label = label;
    }

    abstract void define(Map<String, String> m);

    /** Bindings every preset shares: the near-universal file / edit shortcuts. */
    static void common(Map<String, String> m) {
        m.put(FILE_OPEN_SCENE, "menu O");
        m.put(FILE_SAVE, "menu S");
        m.put(FILE_SAVE_AS_SCENE, "menu shift S");
        m.put(EDIT_UNDO, "menu Z");
        m.put(EDIT_PREFERENCES, "menu COMMA");
    }

    /**
     * For presets that fly on the arrows: Alt+arrows turn the entity 90°, and
     * Ctrl/Cmd+arrows nudge one block (Page Up / Down for ±Y).
     */
    static void entityRotateAndNudge(Map<String, String> m) {
        m.put(ENTITY_ROTATE_Y_POS, "alt LEFT");
        m.put(ENTITY_ROTATE_Y_NEG, "alt RIGHT");
        m.put(ENTITY_ROTATE_X_POS, "alt UP");
        m.put(ENTITY_ROTATE_X_NEG, "alt DOWN");
        m.put(ENTITY_ROTATE_Z_POS, "alt COMMA");
        m.put(ENTITY_ROTATE_Z_NEG, "alt PERIOD");
        m.put(NUDGE_X_NEG, "menu LEFT");
        m.put(NUDGE_X_POS, "menu RIGHT");
        m.put(NUDGE_Z_POS, "menu UP");
        m.put(NUDGE_Z_NEG, "menu DOWN");
        m.put(NUDGE_Y_POS, "menu PAGE_UP");
        m.put(NUDGE_Y_NEG, "menu PAGE_DOWN");
    }

    static void arrowCamera(Map<String, String> m) {
        m.put(CAMERA_FORWARD, "UP");
        m.put(CAMERA_BACK, "DOWN");
        m.put(CAMERA_LEFT, "LEFT");
        m.put(CAMERA_RIGHT, "RIGHT");
        m.put(CAMERA_UP, "PAGE_UP");
        m.put(CAMERA_DOWN, "PAGE_DOWN");
    }

    /** Stored in the prefs as {@code keymap.preset}. */
    public String id() {
        return id;
    }

    /** Default bindings for a command under this preset (empty when unbound). */
    public synchronized List<KeyStroke> defaults(String commandId) {
        return all().getOrDefault(commandId, List.of());
    }

    /** Every binding this preset defines, by command id. */
    public synchronized Map<String, List<KeyStroke>> all() {
        if (defaults == null) {
            Map<String, String> raw = new LinkedHashMap<>();
            define(raw);
            Map<String, List<KeyStroke>> parsed = new LinkedHashMap<>();
            raw.forEach((k, v) -> parsed.put(k, List.copyOf(KeyStrokes.parseList(v))));
            defaults = Collections.unmodifiableMap(parsed);
        }
        return defaults;
    }

    public static KeymapPreset byId(String id) {
        for (KeymapPreset p : values()) {
            if (p.id.equalsIgnoreCase(String.valueOf(id))) {
                return p;
            }
        }
        return DEFAULT;
    }

    @Override
    public String toString() {
        return label;
    }
}
