package smc.smedit.ui;

import java.awt.event.ActionEvent;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.Icon;

import org.kordamp.ikonli.Ikon;

import smc.smedit.ui.keymap.Command;
import smc.smedit.ui.keymap.Keymap;

/** Small helpers shared by the main window's menus and toolbars. */
final class MenuSupport {

    /** Size (px) of the toolbar glyph icons. */
    static final int TOOLBAR_ICON_SIZE = 18;

    private MenuSupport() {
    }

    /** Registers {@code action} as a keymap command shown in a menu, and returns it for the menu item. */
    static Action menuCommand(String id, String name, String category, Action action) {
        Keymap.get().register(Command.menu(id, name, category, action));
        return action;
    }

    static Action simpleAction(String name, Runnable run) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                run.run();
            }
        };
    }

    /** Builds a toolbar icon from an Ikonli glyph, tinted to the current theme foreground. */
    static Icon icon(Ikon glyph) {
        return ThemedIcon.of(glyph, TOOLBAR_ICON_SIZE);
    }
}
