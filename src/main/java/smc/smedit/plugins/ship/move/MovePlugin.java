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
package smc.smedit.plugins.ship.move;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.logic.PluginUtils;
import smc.smedit.scene.SceneModel;
import smc.smedit.logic.script.NullPluginCallback;
import smc.smedit.plugins.ship.imp.CorePlacement;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.RailTag;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3s;
import smc.smedit.vecmath.Point3i;


public class MovePlugin implements IBlocksPlugin {

    public static final String NAME = "Move Core";
    public static final String DESC = "Move the ship's core within the hull (the hull, wiring, text and docks shift around it).";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.MODIFY, EntityType.SHIP);
    private static final Logger log = Logger.getLogger(MovePlugin.class.getName());

    public static SparseMatrix<Block> shift(SparseMatrix<Block> original, int dx, int dy, int dz, IPluginCallback cb) {
        cb.startTask(original.size());
        SparseMatrix<Block> modified;
        modified = new SparseMatrix<>();
        for (Iterator<Point3i> i = original.iteratorNonNull(); i.hasNext();) {
            cb.workTask(1);
            Point3i from;
            from = i.next();
            Point3i to;
            to = new Point3i(from.x - dx, from.y - dy, from.z - dz);
            Block b;
            b = original.get(from);
            if (b.getBlockID() == Blocks.SHIP_CORE.getId()) {
                short newID = getFiller(original, from);
                if (newID == -1) {
                    continue;
                }
                b = new Block(newID);
            }
            modified.set(to, b);
        }
        return modified;
    }

    private static short getFiller(SparseMatrix<Block> grid, Point3i p) {
        Map<Short, Integer> votes = new HashMap<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((dx != 0) || (dy != 0) || (dz != 0)) {
                        Block b = grid.get(p.x + dx, p.y + dy, p.z + dz);
                        if (b != null) {
                            Integer v = votes.get(b.getBlockID());
                            if (v == null) {
                                v = 1;
                            } else {
                                v = v + 1;
                            }
                            votes.put(b.getBlockID(), v);
                        }
                    }
                }
            }
        }
        short best = -1;
        int bestv;
        bestv = 0;
        for (Short test : votes.keySet()) {
            if (votes.get(test) > bestv) {
                best = test;
                bestv = votes.get(best);
            }
        }
        return best;
    }

    public static Point3i findCore(SparseMatrix<Block> grid) {
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i xyz = i.next();
            if (grid.get(xyz).getBlockID() == Blocks.SHIP_CORE.getId()) {
                return xyz;
            }
        }
        return null;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return DESC;
    }

    @Override
    public String getAuthor() {
        return AUTH;
    }

    @Override
    public Object newParameterBean() {
        return new MoveParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    /**
     * The {@link #shift} amount for these parameters: per axis the typed offset, or, for a placement,
     * how far the chosen spot of the hull (core left out) is from the core.
     */
    static Point3i offset(SparseMatrix<Block> grid, Point3i core, MoveParameters params) {
        int[] place = {params.getXPlace(), params.getYPlace(), params.getZPlace()};
        int[] typed = {params.getXMove(), params.getYMove(), params.getZMove()};
        CorePlacement[] axes = new CorePlacement[3];
        boolean any = false;
        for (int a = 0; a < 3; a++) {
            axes[a] = place[a] == MoveParameters.OFFSET ? CorePlacement.CENTER : CorePlacement.of(place[a] - 1);
            any |= place[a] != MoveParameters.OFFSET;
        }
        int[] c = {core.x, core.y, core.z};
        int[] d = typed.clone();
        if (any) {
            Point3i at = CorePlacement.locate(grid, axes, core);
            int[] t = {at.x, at.y, at.z};
            for (int a = 0; a < 3; a++) {
                if (place[a] != MoveParameters.OFFSET) {
                    d[a] = t[a] - c[a];
                }
            }
        }
        return new Point3i(d[0], d[1], d[2]);
    }

    /** Selects the core afterwards, so it's visible where it ended up (outlined through the hull). */
    @Override
    public Collection<Point3i> selectAfter(SparseMatrix<Block> result) {
        Point3i core = ShipLogic.findCore(result);
        return core == null ? null : List.of(core);
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        MoveParameters params = (MoveParameters) p;
        Point3i core = findCore(original);
        if (core == null) {
            cb.setErrorTitle("No ship core");
            cb.setErrorDescription("This entity has no core to move.");
            return null;
        }
        Point3i d = offset(original, core, params);
        if (d.x == 0 && d.y == 0 && d.z == 0) {
            return null;
        }
        SparseMatrix<Block> modified = shift(original, d.x, d.y, d.z, cb);
        modified.set(core, original.get(core)); // the core stays where the game needs it; the hull moves
        List<String> notes = moveAttachments(sm, original, core,
                new Point3i(-d.x, -d.y, -d.z));
        if (!notes.isEmpty()) {
            cb.setErrorTitle("Core moved");
            cb.setErrorDescription(String.join("<br/>", notes));
        }
        return modified;
    }

    /**
     * Moves the core by {@code d} relative to the hull, as the viewport's Move gizmo does when the core
     * is dragged: the hull, wiring, text and docks shift by {@code -d} around it (the core stays at the
     * game's fixed position). Notes about what couldn't follow go into {@code notes}. Returns the new
     * grid, or {@code null} if there's no core or nothing to do.
     */
    public static SparseMatrix<Block> moveCore(SparseMatrix<Block> original, Point3i d, StarMade sm,
            List<String> notes) {
        Point3i core = findCore(original);
        if (core == null || (d.x == 0 && d.y == 0 && d.z == 0)) {
            return null;
        }
        SparseMatrix<Block> modified = shift(original, d.x, d.y, d.z, new NullPluginCallback());
        modified.set(core, original.get(core));
        notes.addAll(moveAttachments(sm, original, core, new Point3i(-d.x, -d.y, -d.z)));
        return modified;
    }

    /**
     * Moves what is keyed by block position along with the blocks (all but the core move by
     * {@code delta}): wiring, text, the rail tags of docked children, and this entity's own dock on its
     * parent. Returns notes about what couldn't follow, for the user.
     */
    static List<String> moveAttachments(StarMade sm, SparseMatrix<Block> grid, Point3i core, Point3i delta) {
        List<String> notes = new ArrayList<>();
        Logic logic = PluginUtils.getLogic(sm, grid, false);
        if (logic != null) {
            logic.setControllers(shiftLogic(logic.getControllers(), core, delta));
        }
        BlueprintMeta meta = PluginUtils.getMeta(sm, grid);
        if (meta != null) {
            try {
                meta.moveText(delta);
            } catch (IOException e) {
                notes.add("Block text couldn't be moved: " + e.getMessage());
            }
            try {
                meta.moveDraft(delta);
            } catch (IOException e) {
                notes.add("The draft couldn't be moved: " + e.getMessage());
            }
            for (String child : meta.railChildren()) {
                byte[] tag = RailTag.shifted(meta.getRailTag(child), true, delta);
                if (tag != null) {
                    meta.setRailTag(child, tag);
                }
            }
            if (meta.hasLegacyDocking()) {
                notes.add("Old-style (pre-rail) docks weren't moved; re-dock them in game.");
            }
            if (meta.hasManagerData()) {
                notes.add("Inventories and other per-block settings (cargo, factory and display settings) "
                        + "stay at their old positions; check them in game.");
            }
        }
        SceneObject obj = PluginUtils.owner(sm, grid);
        if (obj != null && sm.getSceneModel() != null) {
            SceneModel model = sm.getSceneModel();
            model.reposeChildren(obj);
            SceneObject parent = obj.getDockParentId() == null ? null : model.getScene().objectById(obj.getDockParentId());
            if (parent != null && parent.getMeta() != null && obj.getAttachedName() != null) {
                byte[] tag = RailTag.shifted(parent.getMeta().getRailTag(obj.getAttachedName()), false, delta);
                if (tag != null) {
                    parent.getMeta().setRailTag(obj.getAttachedName(), tag);
                    model.reposeChildren(parent);
                    notes.add("Its dock on \"" + parent.getName() + "\" was updated too.");
                }
            }
        }
        return notes;
    }

    /**
     * {@code controllers} with every position but {@code core} moved by {@code delta}, as new entries
     * (undo snapshots share the old ones). A block that lands on the core was overwritten by it, so its
     * entries are dropped.
     */
    static List<ControllerEntry> shiftLogic(List<ControllerEntry> controllers, Point3i core, Point3i delta) {
        List<ControllerEntry> out = new ArrayList<>();
        for (ControllerEntry c : controllers) {
            Point3s at = shifted(c.getPosition(), core, delta);
            if (at == null) {
                continue;
            }
            ControllerEntry cc = new ControllerEntry();
            cc.setPosition(at);
            for (GroupEntry g : c.getGroups()) {
                GroupEntry gc = new GroupEntry();
                gc.setBlockID(g.getBlockID());
                for (Point3s b : g.getBlocks()) {
                    Point3s to = shifted(b, core, delta);
                    if (to != null) {
                        gc.getBlocks().add(to);
                    }
                }
                cc.getGroups().add(gc);
            }
            out.add(cc);
        }
        return out;
    }

    private static Point3s shifted(Point3s p, Point3i core, Point3i delta) {
        if (p == null) {
            return null;
        }
        if (p.x == core.x && p.y == core.y && p.z == core.z) {
            return new Point3s(p.x, p.y, p.z);
        }
        Point3s to = new Point3s((short) (p.x + delta.x), (short) (p.y + delta.y), (short) (p.z + delta.z));
        return to.x == core.x && to.y == core.y && to.z == core.z ? null : to;
    }
}
