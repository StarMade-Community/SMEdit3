package smc.smedit.ui;

import static smc.smedit.ui.MenuSupport.TOOLBAR_ICON_SIZE;
import static smc.smedit.ui.MenuSupport.menuCommand;

import java.awt.event.KeyEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.JMenu;
import javax.swing.JMenuItem;

import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.ui.act.plugin.BlocksPluginAction;
import smc.smedit.ui.keymap.CommandIds;
import smc.smedit.ui.keymap.Keymap;
import smc.smedit.ui.shelf.PluginCategories;
import smc.smedit.ui.shelf.ShelfIcons;

/**
 * The menu bar's Operations menu — every one-shot plugin, grouped by category
 * into submenus. This is the durable home for operations without a left-rail
 * tool (Import, Export, …); tool-matched ones also appear in the active tool's
 * {@link ContextBar}. Rebuilt when the model changes.
 */
final class OperationsMenu {

    private final RenderFrame mFrame;
    private final JMenu mMenu = new JMenu("Operations");

    OperationsMenu(RenderFrame frame) {
        mFrame = frame;
        mMenu.setMnemonic(KeyEvent.VK_O);
        rebuild();
    }

    JMenu getMenu() {
        return mMenu;
    }

    /**
     * Rebuilds the menu from the plugins valid for the current model: one submenu
     * per {@link PluginCategories} category, each holding that category's
     * operations. Safe to call on the EDT at any time.
     */
    void rebuild() {
        mMenu.removeAll();
        Map<String, List<IBlocksPlugin>> byCategory = PluginCategories.byCategory();
        // Operations are keymap commands too; drop those whose plugin is gone.
        Set<String> live = new HashSet<>();
        for (List<IBlocksPlugin> plugins : byCategory.values()) {
            for (IBlocksPlugin plugin : plugins) {
                live.add(CommandIds.operation(plugin));
            }
        }
        Keymap.get().removeIf(c -> c.id().startsWith("op.") && !live.contains(c.id()));
        for (Map.Entry<String, List<IBlocksPlugin>> entry : byCategory.entrySet()) {
            JMenu sub = new JMenu(entry.getKey());
            sub.setIcon(ShelfIcons.iconFor("", entry.getKey(), TOOLBAR_ICON_SIZE));
            for (IBlocksPlugin plugin : entry.getValue()) {
                sub.add(operationItem(plugin, entry.getKey()));
            }
            mMenu.add(sub);
        }
        if (mMenu.getMenuComponentCount() == 0) {
            JMenuItem none = new JMenuItem("No operations available");
            none.setEnabled(false);
            mMenu.add(none);
        }
    }

    /** A menu item that runs one operation (plugin), iconified and short-labelled. */
    JMenuItem operationItem(IBlocksPlugin plugin, String category) {
        String label = PluginCategories.shortLabel(plugin.getName());
        JMenuItem item = new JMenuItem(menuCommand(CommandIds.operation(plugin), label,
                "Operations \u203A " + category, new BlocksPluginAction(mFrame.getClient(), plugin)));
        item.setText(label);
        item.setIcon(ShelfIcons.iconFor(plugin.getName(), category, TOOLBAR_ICON_SIZE));
        item.setToolTipText(PluginCategories.tooltip(plugin));
        return item;
    }
}
