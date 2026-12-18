/**
 * Copyright 2014 
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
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
 **/
package smc.smedit.logic;

import smc.smedit.ui.logic.ShipSpec;
import java.util.Iterator;

import smc.smedit.data.CubeIterator;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.vecmath.Point3i;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class PluginUtils {

    public static void getEffectiveSelection(StarMade sm, SparseMatrix<Block> grid, Point3i lower, Point3i upper) {
        if ((sm.getSelectedLower() != null) && (sm.getSelectedUpper() != null)) {
            lower.set(sm.getSelectedLower());
            upper.set(sm.getSelectedUpper());
        } else {
            grid.getBounds(lower, upper);
        }
    }

    public static Iterator<Point3i> getEffectiveSelectionIterator(StarMade sm, SparseMatrix<Block> grid) {
        Point3i lower = new Point3i();
        Point3i upper = new Point3i();
        getEffectiveSelection(sm, grid, lower, upper);
        return new CubeIterator(lower, upper);
    }

    public static int getVolume(Point3i lower, Point3i upper) {
        return (upper.x - lower.x + 1) * (upper.y - lower.y + 1) * (upper.z - lower.z + 1);
    }

    public static void fill(SparseMatrix<Block> grid, int x1, int y1, int z1,
            int x2, int y2, int z2, int blockID, int orientation) {
        fill(grid, new Point3i(x1, y1, z1), new Point3i(x2, y2, z2), blockID, orientation);
    }

    public static void fill(SparseMatrix<Block> grid, Point3i lower,
            Point3i upper, int blockID, int orientation) {
        for (Iterator<Point3i> i = new CubeIterator(lower, upper); i.hasNext();) {
            Block b = new Block((short) blockID);
            b.setOrientation((short) orientation);
            grid.set(i.next(), b);
        }
    }

    /**
     * The control map that will be saved with {@code grid}: the owning scene object's, else the one
     * registered as loaded with it. With {@code create}, makes an empty one when there is none and
     * attaches it to the owner (or registers it when there's no scene object), so pasted wiring is saved.
     */
    public static Logic getLogic(StarMade sm, SparseMatrix<Block> grid, boolean create) {
        SceneObject obj = owner(sm, grid);
        Logic logic = obj == null ? null : obj.getLogic();
        if (logic == null) {
            logic = sm.getLogicFor(grid);
        }
        if (logic == null && create) {
            logic = new Logic();
        }
        if (create) {
            if (obj != null) {
                obj.setLogic(logic);
            } else {
                sm.setLoadedLogic(logic, grid);
            }
        }
        return logic;
    }

    /** The meta.smbpm that will be saved with {@code grid} (see {@link #getLogic}), or null when it has none. */
    public static BlueprintMeta getMeta(StarMade sm, SparseMatrix<Block> grid) {
        SceneObject obj = owner(sm, grid);
        BlueprintMeta meta = obj == null ? null : obj.getMeta();
        return meta != null ? meta : sm.getMetaFor(grid);
    }

    /** The blueprint type/classification {@code grid} saves as: its scene object's, else the current spec's. */
    public static Smbp5Logic.EntityKind getKind(StarMade sm, SparseMatrix<Block> grid) {
        SceneObject obj = owner(sm, grid);
        if (obj != null) {
            return obj.getKind();
        }
        return sm.getCurrentModel() != null ? sm.getCurrentModel().getKind() : Smbp5Logic.EntityKind.SHIP;
    }

    /**
     * Makes {@code grid} save as {@code kind}: on its scene object, and on the current spec too, so the
     * Operations menu (filtered by entity type) is rebuilt for the new type.
     */
    public static void setKind(StarMade sm, SparseMatrix<Block> grid, Smbp5Logic.EntityKind kind) {
        SceneObject obj = owner(sm, grid);
        if (obj != null) {
            obj.setKind(kind);
        }
        ShipSpec spec = sm.getCurrentModel();
        if (spec != null) {
            spec.setKind(kind);
            sm.setCurrentModel(spec);
        }
    }

    /**
     * Carries {@code from}'s wiring and meta over to {@code to}, a plugin's or script's result that
     * replaces it as the same ship. Without this the scene treats the new grid as a different ship
     * and drops them (see {@code SceneModel.onExternalModelChanged}), so the next save would lose
     * every control link, block text and rail dock. Call before {@link StarMadeLogic#setModel}.
     */
    public static void handOver(StarMade sm, SparseMatrix<Block> from, SparseMatrix<Block> to) {
        if (from == null || to == null || from == to) {
            return;
        }
        Logic logic = getLogic(sm, from, false);
        if (logic != null) {
            sm.setLoadedLogic(logic, to);
        }
        BlueprintMeta meta = getMeta(sm, from);
        if (meta != null) {
            sm.setLoadedMeta(meta, to);
        }
    }

    /** The scene object whose grid this is (only the active one can be edited), or null. */
    public static SceneObject owner(StarMade sm, SparseMatrix<Block> grid) {
        SceneObject obj = sm.getSceneModel() == null ? null : sm.getSceneModel().getActiveObject();
        return obj != null && obj.getGrid() == grid ? obj : null;
    }
}
