package smc.smedit.ui.keymap;

import java.util.Locale;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.ui.tool.EditorTool;

/**
 * Stable ids of the built-in commands. These are the keys for preset defaults
 * and for the overrides stored in the preferences, so never rename one: add a
 * new id and drop the old.
 */
public final class CommandIds {

    private CommandIds() {
    }

    public static final String FILE_OPEN_BLUEPRINT = "file.open-blueprint";
    public static final String FILE_OPEN_FILE = "file.open-file";
    public static final String FILE_OPEN_SCENE = "file.open-scene";
    public static final String FILE_SAVE = "file.save";
    public static final String FILE_SAVE_AS_SCENE = "file.save-as-scene";
    public static final String FILE_SAVE_AS_BLUEPRINT = "file.save-as-blueprint";
    public static final String FILE_SAVE_AS_DEFAULT_BLUEPRINT = "file.save-as-default-blueprint";
    public static final String FILE_SAVE_AS_SHIP_FILE = "file.save-as-ship-file";
    public static final String FILE_MIGRATE = "file.migrate-blueprints";
    public static final String FILE_RENDER_IMAGE = "file.render-image";
    public static final String FILE_QUIT = "file.quit";

    public static final String EDIT_UNDO = "edit.undo";
    public static final String EDIT_REDO = "edit.redo";
    public static final String EDIT_PREFERENCES = "edit.preferences";

    /** Turn the active entity 90° about a world axis, + or − (X, Y, Z order). */
    public static final String ENTITY_ROTATE_X_POS = "entity.rotate-x-pos";
    public static final String ENTITY_ROTATE_X_NEG = "entity.rotate-x-neg";
    public static final String ENTITY_ROTATE_Y_POS = "entity.rotate-y-pos";
    public static final String ENTITY_ROTATE_Y_NEG = "entity.rotate-y-neg";
    public static final String ENTITY_ROTATE_Z_POS = "entity.rotate-z-pos";
    public static final String ENTITY_ROTATE_Z_NEG = "entity.rotate-z-neg";

    /** Nudge the block selection (Blocks mode) or the active entity one block along an axis. */
    public static final String NUDGE_X_POS = "edit.nudge-x-pos";
    public static final String NUDGE_X_NEG = "edit.nudge-x-neg";
    public static final String NUDGE_Y_POS = "edit.nudge-y-pos";
    public static final String NUDGE_Y_NEG = "edit.nudge-y-neg";
    public static final String NUDGE_Z_POS = "edit.nudge-z-pos";
    public static final String NUDGE_Z_NEG = "edit.nudge-z-neg";

    /** Step the brush's fixed block orientation on / back (turns Auto off). */
    public static final String BRUSH_ROTATE = "brush.rotate-orientation";
    public static final String BRUSH_ROTATE_BACK = "brush.rotate-orientation-back";
    /** Cycle slab mode's step: quarter → half → whole. */
    public static final String BRUSH_SLAB_STEP = "brush.cycle-slab-step";

    public static final String VIEW_AXIS = "view.axis";
    public static final String VIEW_GRID = "view.grid";
    public static final String VIEW_DRAFTS = "view.drafts";
    public static final String VIEW_RESET_CAMERA = "view.reset-camera";
    public static final String VIEW_FRONT = "view.front";
    public static final String VIEW_BACK = "view.back";
    public static final String VIEW_TOP = "view.top";
    public static final String VIEW_BOTTOM = "view.bottom";
    public static final String VIEW_SIDE_POS_X = "view.side-pos-x";
    public static final String VIEW_SIDE_NEG_X = "view.side-neg-x";
    public static final String VIEW_FIRST_PERSON = "view.first-person";
    public static final String VIEW_ORTHOGRAPHIC = "view.orthographic";
    /** One viewport pane ↔ four (Maya's spacebar). */
    public static final String VIEW_QUAD = "view.quad";
    public static final String VIEW_SHADING_TEXTURED = "view.shading-textured";
    public static final String VIEW_SHADING_UNTEXTURED = "view.shading-untextured";
    public static final String VIEW_SHADING_WIREFRAME = "view.shading-wireframe";

    public static final String CAMERA_FORWARD = "camera.forward";
    public static final String CAMERA_BACK = "camera.back";
    public static final String CAMERA_LEFT = "camera.left";
    public static final String CAMERA_RIGHT = "camera.right";
    public static final String CAMERA_UP = "camera.up";
    public static final String CAMERA_DOWN = "camera.down";

    /** The fly-camera moves, in display order. */
    public static final String[] CAMERA_MOVES = {
        CAMERA_FORWARD, CAMERA_BACK, CAMERA_LEFT, CAMERA_RIGHT, CAMERA_UP, CAMERA_DOWN,
    };

    /** {@code tool.select}, {@code tool.paint}, … */
    public static String tool(EditorTool tool) {
        return "tool." + tool.name().toLowerCase(Locale.ROOT);
    }

    /**
     * {@code op.<class>} for a block operation. Plugin factories (scripts) can make
     * several plugins of one class, so those also carry the plugin's name.
     */
    public static String operation(IBlocksPlugin plugin) {
        String id = "op." + plugin.getClass().getName();
        boolean fromFactory = !StarMadeLogic.getInstance().getBlocksPlugins().contains(plugin);
        return fromFactory ? id + "#" + plugin.getName() : id;
    }
}
