package smc.smedit.logic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.RailTag;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

/**
 * Moves what is keyed by block position (wiring, block text, rail docks) along with blocks that an
 * operation moved, so a Rotate, Reflect or Scale doesn't leave them pointing at the old cells.
 */
public final class AttachmentLogic {

    private AttachmentLogic() {
    }

    /**
     * Sends everything attached to {@code grid}'s blocks from position p to {@code map.apply(p)},
     * dropping what maps to null (its block is gone): wiring, block text, the rail positions of
     * docked children and this entity's own docker on its parent. With {@code turned}, the blocks
     * also changed facing, which rail tags can't follow. Returns notes about what couldn't follow,
     * for the user. Call with the grid the blocks were moved from, before it is replaced.
     */
    public static List<String> remap(StarMade sm, SparseMatrix<Block> grid, UnaryOperator<Point3i> map,
            boolean turned) {
        List<String> notes = new ArrayList<>();
        Logic logic = PluginUtils.getLogic(sm, grid, false);
        if (logic != null) {
            logic.setControllers(mapLogic(logic.getControllers(), map));
        }
        BlueprintMeta meta = PluginUtils.getMeta(sm, grid);
        boolean docks = false;
        if (meta != null) {
            try {
                meta.mapText(map);
            } catch (IOException e) {
                notes.add("Block text couldn't be moved: " + e.getMessage());
            }
            for (String child : meta.railChildren()) {
                byte[] tag = RailTag.mapped(meta.getRailTag(child), true, map);
                if (tag != null) {
                    meta.setRailTag(child, tag);
                    docks = true;
                }
            }
            if (meta.hasLegacyDocking()) {
                notes.add("Old-style (pre-rail) docks weren't moved; re-dock them in game.");
            }
            if (meta.getDraft() != null) {
                notes.add("The draft stays as it was.");
            }
            if (meta.hasManagerData()) {
                notes.add("Inventories and other per-block settings (cargo, factory and display settings) "
                        + "stay at their old positions; check them in game.");
            }
        }
        SceneObject obj = PluginUtils.owner(sm, grid);
        if (obj != null && sm.getSceneModel() != null) {
            SceneModel model = sm.getSceneModel();
            SceneObject parent = obj.getDockParentId() == null ? null
                    : model.getScene().objectById(obj.getDockParentId());
            if (parent != null && parent.getMeta() != null && obj.getAttachedName() != null) {
                byte[] tag = RailTag.mapped(parent.getMeta().getRailTag(obj.getAttachedName()), false, map);
                if (tag != null) {
                    parent.getMeta().setRailTag(obj.getAttachedName(), tag);
                    docks = true;
                }
            }
        }
        if (turned && docks) {
            notes.add("Docked entities follow their rails to the new positions but keep their old facing; "
                    + "check them in game.");
        }
        return notes;
    }

    /**
     * Where an attachment at p goes after {@link GridLogic#transform}: blocks in {@code scope} moved
     * to {@code map.apply(p)}; the others stayed, unless a moved block overwrote them (then null).
     */
    public static UnaryOperator<Point3i> follow(Predicate<Point3i> scope, UnaryOperator<Point3i> map,
            Set<Point3i> overwritten) {
        return p -> scope.test(p) ? map.apply(p) : overwritten.contains(p) ? null : p;
    }

    /** Shows {@code notes} from {@link #remap} to the user after the operation, if there are any. */
    public static void report(IPluginCallback cb, String title, List<String> notes) {
        if (!notes.isEmpty()) {
            cb.setErrorTitle(title);
            cb.setErrorDescription(String.join("<br/>", notes));
        }
    }

    /**
     * {@code controllers} with every position p moved to {@code map.apply(p)}, as new entries (undo
     * snapshots share the old ones). Entries whose block maps to null are dropped, and so are members
     * that land on the same cell twice.
     */
    public static List<ControllerEntry> mapLogic(List<ControllerEntry> controllers, UnaryOperator<Point3i> map) {
        List<ControllerEntry> out = new ArrayList<>();
        Set<Point3s> controllerCells = new LinkedHashSet<>();
        for (ControllerEntry c : controllers) {
            Point3s at = mapped(c.getPosition(), map);
            if (at == null || !controllerCells.add(at)) {
                continue;
            }
            ControllerEntry cc = new ControllerEntry();
            cc.setPosition(at);
            for (GroupEntry g : c.getGroups()) {
                GroupEntry gc = new GroupEntry();
                gc.setBlockID(g.getBlockID());
                Set<Point3s> seen = new LinkedHashSet<>();
                for (Point3s b : g.getBlocks()) {
                    Point3s to = mapped(b, map);
                    if (to != null && seen.add(to)) {
                        gc.getBlocks().add(to);
                    }
                }
                cc.getGroups().add(gc);
            }
            out.add(cc);
        }
        return out;
    }

    private static Point3s mapped(Point3s p, UnaryOperator<Point3i> map) {
        if (p == null) {
            return null;
        }
        Point3i to = map.apply(new Point3i(p.x, p.y, p.z));
        return to == null ? null : new Point3s((short) to.x, (short) to.y, (short) to.z);
    }
}
