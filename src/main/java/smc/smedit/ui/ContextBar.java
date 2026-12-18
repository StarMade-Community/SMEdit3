package smc.smedit.ui;

import static smc.smedit.ui.MenuSupport.TOOLBAR_ICON_SIZE;
import static smc.smedit.ui.MenuSupport.icon;

import java.awt.Color;
import java.awt.Font;
import java.awt.Insets;
import java.util.List;
import java.util.Map;

import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JToolBar;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;

import org.kordamp.ikonli.feather.Feather;

import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.plugins.ship.move.SelectCorePlugin;
import smc.smedit.ui.act.plugin.BlocksPluginAction;
import smc.smedit.ui.shelf.PluginCategories;
import smc.smedit.ui.shelf.ShelfIcons;
import smc.smedit.ui.tool.EditorTool;
import smc.smedit.ui.tool.ToolController;

/**
 * The per-tool options bar under the main toolbar (the frame's inner toolbar):
 * the active tool's name, its few tool-specific quick options, and its one-shot
 * operations. Most brush settings live in the Brush panel.
 */
final class ContextBar {

    private final RenderFrame mFrame;
    private final OperationsMenu mOperations;
    /** The selection-mode picker, if the active tool shows one. */
    private JComboBox<SelectionModel.Mode> mModeBox;
    private boolean mSyncingMode;

    ContextBar(RenderFrame frame, OperationsMenu operations) {
        mFrame = frame;
        mOperations = operations;
    }

    private JToolBar bar() {
        return mFrame.getInnerToolBar();
    }

    /** Rebuilds the bar for the active tool. */
    void update(EditorTool tool) {
        JToolBar innerToolBar = bar();
        innerToolBar.removeAll();
        mModeBox = null;
        JLabel name = new JLabel(tool.getDisplayName(),
                ThemedIcon.of(tool.getIcon(), 16), JLabel.LEFT);
        name.setFont(name.getFont().deriveFont(Font.BOLD));
        name.setBorder(new EmptyBorder(2, 6, 2, 10));
        innerToolBar.add(name);
        innerToolBar.addSeparator();
        switch (tool) {
            case SELECT:
                innerToolBar.add(hint("Click selects the whole entity; double-click a block to switch to Blocks. In Blocks, double-click selects its whole connected type."));
                addSelectionModeBox(true);
                break;
            case MOVE:
                innerToolBar.add(hint("Drag the gizmo or the object to move it. Switch to Blocks to move just the selection; "
                        + "with the core selected, the hull moves around it."));
                addSelectionModeBox(false);
                break;
            case FILL:
                innerToolBar.add(hint("Click to repaint the selection — or the connected same-type region — with the brush material."));
                break;
            case BUILD:
                innerToolBar.add(hint("Left-click a block face to place the active block."));
                break;
            case PAINT:
                innerToolBar.add(hint("Left-click to recolour. Select a region to confine painting to it."));
                innerToolBar.addSeparator();
                JCheckBox convert = new JCheckBox("Convert equivalent shapes",
                        ToolController.get().isConvertShapes());
                convert.setFocusable(false);
                convert.setToolTipText("Keep the painted block's shape / slab in the new material where possible.");
                convert.addActionListener(e -> ToolController.get().setConvertShapes(convert.isSelected()));
                innerToolBar.add(convert);
                break;
            case ERASE:
                innerToolBar.add(hint("Left-click (or drag) to remove blocks."));
                break;
            case PICKER:
                innerToolBar.add(hint("Click a block to load its type into the brush (Alt-click works from any tool)."));
                break;
            default:
                innerToolBar.add(hint(tool.getTooltip()));
                break;
        }
        addToolOperations(tool);
        innerToolBar.revalidate();
        innerToolBar.repaint();
    }

    /**
     * Shows the live selection mode in the picker. The mode can change from the
     * viewport (double-click drills into Blocks) or the inspector. Call on the EDT.
     */
    void syncSelectionMode() {
        JComboBox<SelectionModel.Mode> box = mModeBox;
        SelectionModel.Mode mode = StarMadeLogic.getInstance().getSelection().getMode();
        if (box != null && box.getSelectedItem() != mode) {
            mSyncingMode = true;
            box.setSelectedItem(mode);
            mSyncingMode = false;
        }
    }

    /**
     * Adds the "Mode: Blocks / Whole Entity" picker to the context bar. Select turns
     * Whole Entity into an immediate entity selection; Move only needs the mode.
     */
    private void addSelectionModeBox(boolean selectEntityOnPick) {
        JToolBar innerToolBar = bar();
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        innerToolBar.addSeparator();
        innerToolBar.add(new JLabel("Mode: "));
        JComboBox<SelectionModel.Mode> modeBox = new JComboBox<>(SelectionModel.Mode.values());
        modeBox.setSelectedItem(sel.getMode());
        modeBox.setMaximumSize(modeBox.getPreferredSize());
        modeBox.addActionListener(e -> {
            if (mSyncingMode) {
                return;
            }
            SelectionModel.Mode m = (SelectionModel.Mode) modeBox.getSelectedItem();
            sel.setMode(m);
            if (selectEntityOnPick && m == SelectionModel.Mode.ENTITY) {
                sel.selectEntity(StarMadeLogic.getModel());
            }
        });
        innerToolBar.add(modeBox);
        mModeBox = modeBox;
    }

    /**
     * Appends the active tool's one-shot operations to the context bar as compact
     * buttons (e.g. Select → Select All / None / Specific), followed by an
     * overflow "Operations ▾" button that opens every category regardless of the
     * active tool. Operations with no tool home are reached from that overflow (or
     * the Operations menu). The overflow is always added — even for tools that
     * carry no operations — so every operation stays one click away.
     */
    private void addToolOperations(EditorTool tool) {
        JToolBar innerToolBar = bar();
        Map<String, List<IBlocksPlugin>> byCategory = PluginCategories.byCategory();
        for (String category : tool.operationCategories()) {
            List<IBlocksPlugin> ops = byCategory.get(category);
            if (ops == null || ops.isEmpty()) {
                continue;
            }
            innerToolBar.addSeparator();
            for (IBlocksPlugin plugin : ops) {
                innerToolBar.add(operationButton(plugin, category));
            }
        }
        if (tool == EditorTool.MOVE) {
            // The core is usually buried in the hull: one click selects it for the gizmo to drag.
            for (IBlocksPlugin plugin : byCategory.getOrDefault("Select", List.of())) {
                if (SelectCorePlugin.NAME.equals(plugin.getName())) {
                    innerToolBar.addSeparator();
                    innerToolBar.add(operationButton(plugin, "Select"));
                }
            }
        }

        // Push the overflow to the far right; it exposes every operation category so
        // nothing is more than one click away even without a matching tool.
        innerToolBar.add(Box.createHorizontalGlue());
        JButton more = new JButton("Operations", icon(Feather.MORE_HORIZONTAL));
        more.setToolTipText("All operations, grouped by category");
        more.setFocusable(false);
        more.setHorizontalTextPosition(SwingConstants.LEFT);
        more.setEnabled(!byCategory.isEmpty());
        more.addActionListener(e -> buildOperationsPopup(byCategory).show(more, 0, more.getHeight()));
        innerToolBar.add(more);
    }

    /** A compact icon-over-label context-bar button that runs one operation. */
    private JButton operationButton(IBlocksPlugin plugin, String category) {
        JButton button = new JButton(new BlocksPluginAction(mFrame.getClient(), plugin));
        button.setText(PluginCategories.shortLabel(plugin.getName()));
        button.setIcon(ShelfIcons.iconFor(plugin.getName(), category, 18));
        button.setToolTipText(PluginCategories.tooltip(plugin));
        button.setVerticalTextPosition(SwingConstants.BOTTOM);
        button.setHorizontalTextPosition(SwingConstants.CENTER);
        button.setIconTextGap(2);
        button.setFocusable(false);
        button.setFont(button.getFont().deriveFont(Font.PLAIN, 10.0f));
        button.setMargin(new Insets(2, 6, 2, 6));
        return button;
    }

    /** Popup listing every operation category as a submenu (the context-bar overflow). */
    private JPopupMenu buildOperationsPopup(Map<String, List<IBlocksPlugin>> byCategory) {
        JPopupMenu popup = new JPopupMenu();
        for (Map.Entry<String, List<IBlocksPlugin>> entry : byCategory.entrySet()) {
            JMenu sub = new JMenu(entry.getKey());
            sub.setIcon(ShelfIcons.iconFor("", entry.getKey(), TOOLBAR_ICON_SIZE));
            for (IBlocksPlugin plugin : entry.getValue()) {
                sub.add(mOperations.operationItem(plugin, entry.getKey()));
            }
            popup.add(sub);
        }
        if (byCategory.isEmpty()) {
            JMenuItem none = new JMenuItem("No operations available");
            none.setEnabled(false);
            popup.add(none);
        }
        return popup;
    }

    /** A muted, non-interactive hint label for the context bar. */
    private static JLabel hint(String text) {
        JLabel l = new JLabel(text);
        Color fg = UIManager.getColor("Label.disabledForeground");
        if (fg != null) {
            l.setForeground(fg);
        }
        return l;
    }
}
