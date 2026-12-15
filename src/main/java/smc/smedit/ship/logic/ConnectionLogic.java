package smc.smedit.ship.logic;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

/**
 * Reads and edits the block-to-block links of a control map ({@link Logic}): what a block controls
 * (C → V in game) and what controls it. Positions are grid positions, as the map stores them.
 */
public final class ConnectionLogic {

    /** One link. {@code type} is the controlled block's id as the map groups it. */
    public record Link(Point3i controller, Point3i controlled, short type) {
    }

    private ConnectionLogic() {
    }

    /** Every block {@code at} controls, in map order. */
    public static List<Link> controlledBy(Logic logic, Point3i at) {
        List<Link> out = new ArrayList<>();
        if (logic == null) {
            return out;
        }
        for (ControllerEntry c : logic.getControllers()) {
            if (!same(c.getPosition(), at)) {
                continue;
            }
            for (GroupEntry g : c.getGroups()) {
                for (Point3s p : g.getBlocks()) {
                    out.add(new Link(at, toI(p), g.getBlockID()));
                }
            }
        }
        return out;
    }

    /** Every block that controls {@code at}. */
    public static List<Link> controllersOf(Logic logic, Point3i at) {
        List<Link> out = new ArrayList<>();
        if (logic == null) {
            return out;
        }
        for (ControllerEntry c : logic.getControllers()) {
            for (GroupEntry g : c.getGroups()) {
                for (Point3s p : g.getBlocks()) {
                    if (same(p, at)) {
                        out.add(new Link(toI(c.getPosition()), at, g.getBlockID()));
                    }
                }
            }
        }
        return out;
    }

    /**
     * Links {@code controller} to {@code controlled}, grouped under the controlled block's current
     * type in {@code grid}. Returns false when either cell is empty, they're the same cell, or the
     * link already exists.
     */
    public static boolean connect(Logic logic, SparseMatrix<Block> grid, Point3i controller, Point3i controlled) {
        Block from = grid.get(controller);
        Block to = grid.get(controlled);
        if (from == null || to == null || controller.equals(controlled)) {
            return false;
        }
        for (Link l : controlledBy(logic, controller)) {
            if (l.controlled().equals(controlled)) {
                return false;
            }
        }
        TemplateLogic.connect(logic, toS(controller), toS(controlled), to.getBlockID());
        return true;
    }

    /** Removes the link; drops groups and controller entries it leaves empty. Returns whether it existed. */
    public static boolean disconnect(Logic logic, Point3i controller, Point3i controlled) {
        if (logic == null) {
            return false;
        }
        boolean removed = false;
        for (Iterator<ControllerEntry> ci = logic.getControllers().iterator(); ci.hasNext();) {
            ControllerEntry c = ci.next();
            if (!same(c.getPosition(), controller)) {
                continue;
            }
            for (Iterator<GroupEntry> gi = c.getGroups().iterator(); gi.hasNext();) {
                GroupEntry g = gi.next();
                removed |= g.getBlocks().removeIf(p -> same(p, controlled));
                if (g.getBlocks().isEmpty()) {
                    gi.remove();
                }
            }
            if (c.getGroups().isEmpty()) {
                ci.remove();
            }
        }
        return removed;
    }

    private static boolean same(Point3s s, Point3i i) {
        return s != null && s.x == i.x && s.y == i.y && s.z == i.z;
    }

    private static Point3i toI(Point3s p) {
        return new Point3i(p.x, p.y, p.z);
    }

    private static Point3s toS(Point3i p) {
        return new Point3s((short) p.x, (short) p.y, (short) p.z);
    }
}
