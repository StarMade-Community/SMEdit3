/**
 * Copyright 2014 SMEdit https://github.com/StarMade/SMEdit SMTools
 * https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */
package smc.smedit.ui.tool;

import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.feather.Feather;

/**
 * The interactive editing tools shown on the left tool rail — the "active tool"
 * model shared by paint / voxel-modelling programs (MagicaVoxel, Aseprite,
 * Blender). Exactly one is active at a time (see {@link ToolController}); a
 * left-click in the viewport is routed to whichever tool that is.
 *
 * <p>This is deliberately separate from one-shot <em>operations</em> (import,
 * generate, export), which stay in the plugin shelf / menus / command
 * palette. A tool is a persistent mode you paint with; an operation is a command
 * you run once.
 *
 * <p>Not every tool is wired up yet — {@link ToolController} implements SELECT,
 * PAINT, ERASE and PICKER, and logs a "coming soon" note for the rest so the
 * rail stays complete while the behaviours land incrementally.
 */
public enum EditorTool {

    SELECT("Select", Feather.MOUSE_POINTER,
            "Select blocks — the selected region restricts where other tools apply"),
    MOVE("Move", Feather.MOVE,
            "Move the whole entity, or the current block selection"),
    BUILD("Build", Feather.BOX,
            "Place the active block"),
    PAINT("Paint", Feather.DROPLET,
            "Recolour blocks with the active material"),
    ERASE("Erase", Feather.TRASH_2,
            "Remove blocks"),
    FILL("Fill", Feather.GRID,
            "Flood-fill a region with the active block"),
    LINE("Line", Feather.MINUS,
            "Drag a straight line of blocks (slab and slope modes smooth it)"),
    BOX("Box", Feather.SQUARE,
            "Drag out a box between two corners"),
    SPHERE("Sphere", Feather.CIRCLE,
            "Drag out a sphere / ellipsoid (slope mode rounds it)"),
    PICKER("Picker", Feather.CROSSHAIR,
            "Eyedropper — sample a block type into the brush (also Alt-click)"),
    MIRROR("Mirror", Feather.COPY,
            "Mirror / reflect the current selection");

    private final String displayName;
    private final Ikon icon;
    private final String tooltip;

    EditorTool(String displayName, Ikon icon, String tooltip) {
        this.displayName = displayName;
        this.icon = icon;
        this.tooltip = tooltip;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Ikon getIcon() {
        return icon;
    }

    public String getTooltip() {
        return tooltip;
    }

    /**
     * The operation categories (see {@code PluginCategories}) whose one-shot
     * plugins are surfaced in this tool's context bar. Categories with no tool
     * home (Import, Export, …) are reached from the Operations menu / the
     * context bar's overflow instead. Empty for tools that carry no operations.
     */
    public String[] operationCategories() {
        switch (this) {
            case SELECT:
                return new String[]{"Select"};
            case BUILD:
                return new String[]{"Build", "Shape", "Generate"};
            case FILL:
                return new String[]{"Build"};
            case PAINT:
                return new String[]{"Paint", "Surface"};
            case MOVE:
            case MIRROR:
                return new String[]{"Transform"};
            default:
                return new String[0];
        }
    }
}
