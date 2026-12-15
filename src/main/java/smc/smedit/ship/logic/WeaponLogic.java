package smc.smedit.ship.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ConnectionLogic.Link;
import smc.smedit.vecmath.Point3i;

/**
 * A weapon computer's setup, read from and written to the control map the way the game does it
 * (SM {@code UsableControllableElementManager}): its module groups, its one support computer and
 * its one effect computer.
 *
 * <p>On a ship, a computer that is nobody's support or effect sits on the core's hotbar (the core
 * controls it); making it one takes it off, and freeing it puts it back. {@code core} is null for
 * entities without one.
 */
public final class WeaponLogic {

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private WeaponLogic() {
    }

    /** Whether the block at {@code at} has a weapon setup to show (a main or support computer). */
    public static boolean isWeaponComputer(short id) {
        return BlockGroups.MAIN_COMBINATION.contains(id) || BlockGroups.SUPPORT_COMBINATION.contains(id);
    }

    /** The computer {@code at} uses as support, or null. */
    public static Point3i support(Logic logic, SparseMatrix<Block> grid, Point3i at) {
        return combo(logic, grid, at, true);
    }

    /** The effect computer {@code at} uses, or null. */
    public static Point3i effect(Logic logic, SparseMatrix<Block> grid, Point3i at) {
        return combo(logic, grid, at, false);
    }

    private static Point3i combo(Logic logic, SparseMatrix<Block> grid, Point3i at, boolean support) {
        Block self = grid.get(at);
        if (self == null) {
            return null;
        }
        for (Link l : ConnectionLogic.controlledBy(logic, at)) {
            Block to = grid.get(l.controlled());
            if (to == null) {
                continue;
            }
            if (support ? BlockGroups.canTakeSupport(self.getBlockID(), to.getBlockID())
                    : BlockGroups.canTakeEffect(self.getBlockID(), to.getBlockID())) {
                return l.controlled();
            }
        }
        return null;
    }

    /** The computers that use {@code at} as their support or effect (normally at most one). */
    public static List<Point3i> usedBy(Logic logic, SparseMatrix<Block> grid, Point3i at) {
        List<Point3i> out = new ArrayList<>();
        Block self = grid.get(at);
        if (self == null) {
            return out;
        }
        for (Link l : ConnectionLogic.controllersOf(logic, at)) {
            Block from = grid.get(l.controller());
            if (from != null && (BlockGroups.canTakeSupport(from.getBlockID(), self.getBlockID())
                    || BlockGroups.canTakeEffect(from.getBlockID(), self.getBlockID()))) {
                out.add(l.controller());
            }
        }
        return out;
    }

    /** Makes {@code target} (or nothing, when null) {@code at}'s support computer. */
    public static void setSupport(Logic logic, SparseMatrix<Block> grid, Point3i at, Point3i target, Point3i core) {
        setCombo(logic, grid, at, target, core, true);
    }

    /** Makes {@code target} (or nothing, when null) {@code at}'s effect computer. */
    public static void setEffect(Logic logic, SparseMatrix<Block> grid, Point3i at, Point3i target, Point3i core) {
        setCombo(logic, grid, at, target, core, false);
    }

    private static void setCombo(Logic logic, SparseMatrix<Block> grid, Point3i at, Point3i target, Point3i core,
            boolean support) {
        Point3i old = combo(logic, grid, at, support);
        if (old != null && old.equals(target)) {
            return;
        }
        if (old != null) {
            ConnectionLogic.disconnect(logic, at, old);
            free(logic, grid, old, core);
        }
        if (target == null) {
            return;
        }
        // A computer serves one weapon: leave whatever it served before.
        for (Point3i other : usedBy(logic, grid, target)) {
            ConnectionLogic.disconnect(logic, other, target);
        }
        ConnectionLogic.connect(logic, grid, at, target);
        if (core != null) {
            ConnectionLogic.disconnect(logic, core, target); // off the hotbar
        }
        // SM disconnectAllSupportAndEffectAndLight: a support computer keeps no combos of its own.
        if (support) {
            for (boolean s : new boolean[]{true, false}) {
                Point3i own = combo(logic, grid, target, s);
                if (own != null) {
                    ConnectionLogic.disconnect(logic, target, own);
                    free(logic, grid, own, core);
                }
            }
        }
    }

    /** Back on the core's hotbar, unless something else still uses it. */
    private static void free(Logic logic, SparseMatrix<Block> grid, Point3i computer, Point3i core) {
        if (core != null && usedBy(logic, grid, computer).isEmpty()) {
            ConnectionLogic.connect(logic, grid, core, computer);
        }
    }

    /** Every computer on the grid {@code at} could take as support / effect, nearest first. */
    public static List<Point3i> candidates(SparseMatrix<Block> grid, Point3i at, boolean support) {
        List<Point3i> out = new ArrayList<>();
        Block self = grid.get(at);
        if (self == null) {
            return out;
        }
        for (var it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            Block b = grid.get(p);
            if (!p.equals(at) && (support ? BlockGroups.canTakeSupport(self.getBlockID(), b.getBlockID())
                    : BlockGroups.canTakeEffect(self.getBlockID(), b.getBlockID()))) {
                out.add(new Point3i(p));
            }
        }
        out.sort(Comparator.comparingLong(p -> dist2(p, at)));
        return out;
    }

    // ---- modules ----

    /** The module block ids this computer drives, from the block config (empty if unknown). */
    public static Set<Short> moduleTypes(short computer) {
        Set<Short> out = new HashSet<>();
        short[] m = BlockGroups.CONTROLLING.get(computer);
        if (m != null) {
            for (short s : m) {
                out.add(s);
            }
        }
        return out;
    }

    /**
     * The modules linked to {@code at}, split into touching groups (each fires as one barrel /
     * beam / launcher in game), largest first.
     */
    public static List<Set<Point3i>> moduleGroups(Logic logic, SparseMatrix<Block> grid, Point3i at) {
        Block self = grid.get(at);
        Set<Point3i> linked = new HashSet<>();
        if (self != null) {
            Set<Short> types = moduleTypes(self.getBlockID());
            for (Link l : ConnectionLogic.controlledBy(logic, at)) {
                Block b = grid.get(l.controlled());
                if (b != null && types.contains(b.getBlockID())) {
                    linked.add(l.controlled());
                }
            }
        }
        List<Set<Point3i>> groups = new ArrayList<>();
        Set<Point3i> seen = new HashSet<>();
        for (Point3i start : linked) {
            if (!seen.add(start)) {
                continue;
            }
            Set<Point3i> group = new HashSet<>();
            Deque<Point3i> todo = new ArrayDeque<>();
            todo.add(start);
            while (!todo.isEmpty()) {
                Point3i p = todo.poll();
                group.add(p);
                for (int[] s : SIDES) {
                    Point3i n = new Point3i(p.x + s[0], p.y + s[1], p.z + s[2]);
                    if (linked.contains(n) && seen.add(n)) {
                        todo.add(n);
                    }
                }
            }
            groups.add(group);
        }
        groups.sort(Comparator.comparingInt((Set<Point3i> g) -> g.size()).reversed());
        return groups;
    }

    /**
     * Links every module of this computer's type that touches the computer or one of its linked
     * modules, spreading through touching modules, like placing them with the computer selected.
     * Modules already linked to another computer are left alone (the game lets a module serve one).
     * Returns how many were linked.
     */
    public static int linkTouchingModules(Logic logic, SparseMatrix<Block> grid, Point3i at) {
        Block self = grid.get(at);
        if (self == null) {
            return 0;
        }
        Set<Short> types = moduleTypes(self.getBlockID());
        if (types.isEmpty()) {
            return 0;
        }
        Set<Point3i> mine = new HashSet<>();
        for (Link l : ConnectionLogic.controlledBy(logic, at)) {
            mine.add(l.controlled());
        }
        Set<Point3i> seen = new HashSet<>(mine);
        Deque<Point3i> todo = new ArrayDeque<>();
        todo.add(at);
        for (Point3i p : mine) {
            Block b = grid.get(p);
            if (b != null && types.contains(b.getBlockID())) {
                todo.add(p);
            }
        }
        int added = 0;
        while (!todo.isEmpty()) {
            Point3i p = todo.poll();
            for (int[] s : SIDES) {
                Point3i n = new Point3i(p.x + s[0], p.y + s[1], p.z + s[2]);
                Block b = grid.get(n);
                if (b == null || !types.contains(b.getBlockID()) || !seen.add(n)) {
                    continue;
                }
                if (!ConnectionLogic.controllersOf(logic, n).isEmpty()) {
                    continue; // someone else's module
                }
                ConnectionLogic.connect(logic, grid, at, n);
                added++;
                todo.add(n);
            }
        }
        return added;
    }

    /** Removes every module link of {@code at} (support, effect and other links stay). Returns how many. */
    public static int unlinkModules(Logic logic, SparseMatrix<Block> grid, Point3i at) {
        Block self = grid.get(at);
        if (self == null) {
            return 0;
        }
        Set<Short> types = moduleTypes(self.getBlockID());
        int n = 0;
        for (Link l : ConnectionLogic.controlledBy(logic, at)) {
            Block b = grid.get(l.controlled());
            if (b != null && types.contains(b.getBlockID()) && ConnectionLogic.disconnect(logic, at, l.controlled())) {
                n++;
            }
        }
        return n;
    }

    private static long dist2(Point3i a, Point3i b) {
        long dx = a.x - b.x;
        long dy = a.y - b.y;
        long dz = a.z - b.z;
        return dx * dx + dy * dy + dz * dz;
    }
}
