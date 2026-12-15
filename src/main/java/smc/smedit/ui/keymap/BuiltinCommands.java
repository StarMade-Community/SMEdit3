package smc.smedit.ui.keymap;

import java.awt.event.ActionEvent;

import javax.swing.AbstractAction;

import smc.smedit.ui.tool.EditorTool;
import smc.smedit.ui.tool.ToolController;

/**
 * Registers the commands that don't live in a menu: one per editor tool, and the
 * six held fly-camera moves. Menu commands are registered where their menus are
 * built ({@code RenderFrame}), block operations where the Operations menu is.
 */
public final class BuiltinCommands {

    private BuiltinCommands() {
    }

    public static void registerToolsAndCamera() {
        registerToolsAndCamera(Keymap.get());
    }

    static void registerToolsAndCamera(Keymap keymap) {
        for (EditorTool tool : EditorTool.values()) {
            keymap.register(Command.trigger(CommandIds.tool(tool), tool.getDisplayName() + " Tool", "Tools",
                    new AbstractAction(tool.getDisplayName()) {
                        @Override
                        public void actionPerformed(ActionEvent e) {
                            ToolController.get().setActive(tool);
                        }
                    }));
        }
        String[] names = {"Fly Forward", "Fly Back", "Fly Left", "Fly Right", "Fly Up", "Fly Down"};
        for (int i = 0; i < CommandIds.CAMERA_MOVES.length; i++) {
            keymap.register(Command.hold(CommandIds.CAMERA_MOVES[i], names[i], "Camera"));
        }
    }
}
