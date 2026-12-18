package smc.smedit.plugins.ship.reflect;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.AttachmentLogic;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.Classification;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.Subtype;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

/**
 * Makes an entity symmetric: on each chosen axis, the kept side of the plane through the core is
 * mirrored onto the other side, replacing it. Several axes at once give 4- or 8-way symmetry. Shaped
 * blocks are turned to match, and wiring on the kept side is mirrored with its blocks; what was on the
 * replaced side (wiring, text, docks) is dropped. Blocks on a plane stay as they are.
 *
 * @author SMEdit3
 **/
public class SymmetrizePlugin implements IBlocksPlugin {

    public static final String NAME = "Symmetrize";
    public static final String DESC = "Mirror one side onto the other across the core, making the entity symmetric "
            + "(wiring is mirrored; block text and docks aren't copied).";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.MODIFY, EntityType.SHIP, EntityType.SHOP, EntityType.STATION);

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
        return new SymmetrizeParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        SymmetrizeParameters params = (SymmetrizeParameters) p;
        Sym sym = new Sym(ShipLogic.core(),
                new int[] {Integer.signum(params.getXKeep()), Integer.signum(params.getYKeep()),
                    Integer.signum(params.getZKeep())});
        if (sym.axes.isEmpty()) {
            return null;
        }
        cb.setStatus("Symmetrizing");
        SparseMatrix<Block> modified = sym.blocks(original);

        // What sat on the replaced side goes; then the kept side's wiring is mirrored with its blocks.
        List<String> notes = AttachmentLogic.remap(sm, original, q -> sym.kept(q) ? q : null, false);
        Logic logic = PluginUtils.getLogic(sm, original, false);
        if (logic != null) {
            logic.setControllers(sym.wiring(logic.getControllers()));
        }
        AttachmentLogic.report(cb, "Check after symmetrizing", notes);
        return modified;
    }

    /** The symmetry: the plane point and, per axis, the kept side (+1 / -1) or 0 when the axis is off. */
    static final class Sym {
        final int[] c;
        final int[] keep;
        /** Indices of the active axes. */
        final List<Integer> axes = new ArrayList<>();

        Sym(Point3i plane, int[] keep) {
            this.c = new int[] {plane.x, plane.y, plane.z};
            this.keep = keep;
            for (int a = 0; a < 3; a++) {
                if (keep[a] != 0) {
                    axes.add(a);
                }
            }
        }

        private static int get(Point3i p, int a) {
            return a == 0 ? p.x : a == 1 ? p.y : p.z;
        }

        /** On the kept side (or on the plane) of every active axis. */
        boolean kept(Point3i p) {
            for (int a : axes) {
                if (keep[a] * (get(p, a) - c[a]) < 0) {
                    return false;
                }
            }
            return true;
        }

        /** Strictly off the plane of every axis in {@code mask} (bit a = axis a). */
        boolean offPlanes(Point3i p, int mask) {
            for (int a = 0; a < 3; a++) {
                if ((mask & (1 << a)) != 0 && get(p, a) == c[a]) {
                    return false;
                }
            }
            return true;
        }

        /** On the plane of every axis in {@code mask}. */
        boolean onPlanes(Point3i p, int mask) {
            for (int a = 0; a < 3; a++) {
                if ((mask & (1 << a)) != 0 && get(p, a) != c[a]) {
                    return false;
                }
            }
            return true;
        }

        Point3i mirror(Point3i p, int mask) {
            return new Point3i((mask & 1) != 0 ? 2 * c[0] - p.x : p.x,
                    (mask & 2) != 0 ? 2 * c[1] - p.y : p.y,
                    (mask & 4) != 0 ? 2 * c[2] - p.z : p.z);
        }

        /** Every non-empty combination of the active axes, as bit masks. */
        List<Integer> masks() {
            int all = 0;
            for (int a : axes) {
                all |= 1 << a;
            }
            List<Integer> out = new ArrayList<>();
            for (int m = all; m > 0; m = (m - 1) & all) {
                out.add(m);
            }
            return out;
        }

        private static int[] turn(int mask) {
            int[] t = ShapeTable.identity();
            for (int a = 0; a < 3; a++) {
                if ((mask & (1 << a)) != 0) {
                    t = ShapeTable.mul(t, ShapeTable.mirror(a));
                }
            }
            return t;
        }

        /** The kept blocks plus their mirror images; the replaced side's own blocks are gone. */
        SparseMatrix<Block> blocks(SparseMatrix<Block> grid) {
            SparseMatrix<Block> out = new SparseMatrix<>();
            List<Integer> masks = masks();
            for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
                Point3i p = i.next();
                if (!kept(p)) {
                    continue;
                }
                Block b = grid.get(p);
                out.set(p, b);
                for (int m : masks) {
                    if (offPlanes(p, m)) {
                        Block mb = new Block(b);
                        ShapeTable.transform(mb, turn(m));
                        out.set(mirror(p, m), mb);
                    }
                }
            }
            return out;
        }

        /**
         * {@code controllers} (already limited to the kept side) plus their mirror images. A controller
         * mirrors with its links; one sitting on a plane stays single and links the mirrored blocks too.
         */
        List<ControllerEntry> wiring(List<ControllerEntry> controllers) {
            List<ControllerEntry> out = new ArrayList<>();
            List<Integer> masks = masks();
            for (ControllerEntry c : controllers) {
                Point3i at = new Point3i(c.getPosition().x, c.getPosition().y, c.getPosition().z);
                // The controller itself, also linking its members' mirrors across planes it sits on.
                ControllerEntry self = new ControllerEntry();
                self.setPosition(c.getPosition());
                for (GroupEntry g : c.getGroups()) {
                    Set<Point3i> members = new LinkedHashSet<>();
                    for (Point3s s : g.getBlocks()) {
                        Point3i q = new Point3i(s.x, s.y, s.z);
                        members.add(q);
                        for (int m : masks) {
                            if (onPlanes(at, m) && offPlanes(q, m)) {
                                members.add(mirror(q, m));
                            }
                        }
                    }
                    self.getGroups().add(group(g.getBlockID(), members, p -> p));
                }
                out.add(self);
                // Its mirror images, across the planes it is off.
                for (int m : masks) {
                    if (!offPlanes(at, m)) {
                        continue;
                    }
                    final int mask = m;
                    ControllerEntry mc = new ControllerEntry();
                    mc.setPosition(s(mirror(at, m)));
                    for (GroupEntry g : c.getGroups()) {
                        Set<Point3i> members = new LinkedHashSet<>();
                        for (Point3s s : g.getBlocks()) {
                            members.add(new Point3i(s.x, s.y, s.z));
                        }
                        mc.getGroups().add(group(g.getBlockID(), members, q -> mirror(q, mask)));
                    }
                    out.add(mc);
                }
            }
            return out;
        }

        private static GroupEntry group(short id, Set<Point3i> members, UnaryOperator<Point3i> map) {
            GroupEntry g = new GroupEntry();
            g.setBlockID(id);
            Set<Point3s> seen = new LinkedHashSet<>();
            for (Point3i q : members) {
                Point3s to = s(map.apply(q));
                if (seen.add(to)) {
                    g.getBlocks().add(to);
                }
            }
            return g;
        }

        private static Point3s s(Point3i p) {
            return new Point3s((short) p.x, (short) p.y, (short) p.z);
        }
    }
}
