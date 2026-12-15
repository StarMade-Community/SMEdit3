package smc.smedit.ship.logic;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import smc.smedit.data.BooleanMatrix3D;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.shape.SlopeShapes;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ui.BlockShapes;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/**
 * StarMade's slope mode applied to blocks already placed: each full block on the surface whose family comes in shapes
 * becomes the wedge, tetra or hepta {@link SlopeShapes} picks for it, and the empty cells that close a three-way facet
 * get tetras. Unlike the classic smoothing ({@link SmoothLogic}), which adds shapes into the gaps beside the hull, this
 * cuts the hull's own surface cells, as the game's build tools do.
 */
public final class SlopeLogic {

    private SlopeLogic() {
    }

    /**
     * Shapes the hull in place: within the selection if there is one, else everywhere; on its outside, its inside or
     * both ({@link SmoothLogic#EXTERIOR} / {@link SmoothLogic#INTERIOR}).
     *
     * @return how many cells changed
     */
    public static int slope(SparseMatrix<Block> grid, int scope, StarMade sm, IPluginCallback cb) {
        Point3i lower = new Point3i(), upper = new Point3i();
        boolean selected = sm != null && sm.getSelectedLower() != null && sm.getSelectedUpper() != null;
        if (selected) {
            lower.set(sm.getSelectedLower());
            upper.set(sm.getSelectedUpper());
        } else {
            grid.getBounds(lower, upper);
        }
        BooleanMatrix3D exterior = scope == SmoothLogic.EVERYWHERE ? null : HullLogic.findExteriorMatrix(grid, cb);
        if (cb != null) {
            cb.setStatus("Sloping");
        }
        Set<Long> candidates = new HashSet<>();
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            if (p.x < lower.x || p.y < lower.y || p.z < lower.z || p.x > upper.x || p.y > upper.y || p.z > upper.z) {
                continue;
            }
            if (shapeable(grid.get(p)) && inScope(grid, exterior, scope, p.x, p.y, p.z)) {
                candidates.add(SlopeShapes.key(p.x, p.y, p.z));
            }
        }
        Map<Long, Integer> plan = SlopeShapes.plan(candidates, candidates, grid::contains, null);
        return apply(grid, plan);
    }

    /**
     * Places a {@link SlopeShapes#plan}: a full block becomes its family's shape, an empty cell (a facet's fill) gets
     * the tetra of the family it rests on. A shape a family lacks leaves the cell as it was.
     *
     * @return how many cells changed
     */
    public static int apply(SparseMatrix<Block> grid, Map<Long, Integer> plan) {
        List<Object[]> out = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : plan.entrySet()) {
            long k = e.getKey();
            int x = SlopeShapes.keyX(k), y = SlopeShapes.keyY(k), z = SlopeShapes.keyZ(k);
            int style = SlopeShapes.styleId(e.getValue());
            Block b = grid.get(x, y, z);
            short family = b != null ? b.getBlockID() : familyAround(grid, x, y, z);
            if (family < 0) {
                continue;
            }
            short shaped = BlockShapes.variant(family, style);
            if (BlockTypeColors.getBlockStyle(shaped) != style) {
                continue; // this family has no such shape
            }
            Block nb = new Block(shaped);
            nb.setOrientation((short) SlopeShapes.orientation(e.getValue()));
            out.add(new Object[]{x, y, z, nb});
        }
        for (Object[] o : out) {
            grid.set((int) o[0], (int) o[1], (int) o[2], (Block) o[3]);
        }
        return out.size();
    }

    /** A full block (no slab, no shape) whose family comes in shapes. */
    static boolean shapeable(Block b) {
        if (b == null) {
            return false;
        }
        short id = b.getBlockID();
        return BlockTypeColors.getBlockStyle(id) == BlockTypeColors.STYLE_NORMAL
                && BlockTypeColors.getBlockSlab(id) == 0
                && BlockShapes.supportsShapes(id);
    }

    /** The family of a shapeable full block beside an empty cell, or -1. */
    private static short familyAround(SparseMatrix<Block> grid, int x, int y, int z) {
        for (int f = 0; f < 6; f++) {
            int[] d = ShapeTable.faceDir(f);
            Block n = grid.get(x + d[0], y + d[1], z + d[2]);
            if (shapeable(n)) {
                return n.getBlockID();
            }
        }
        return -1;
    }

    /** Whether a cell faces the outside (an empty exterior neighbour) or the inside, as {@code scope} asks. */
    private static boolean inScope(SparseMatrix<Block> grid, BooleanMatrix3D exterior, int scope, int x, int y, int z) {
        if (exterior == null) {
            return true;
        }
        for (int f = 0; f < 6; f++) {
            int[] d = ShapeTable.faceDir(f);
            int nx = x + d[0], ny = y + d[1], nz = z + d[2];
            if (grid.contains(nx, ny, nz)) {
                continue;
            }
            boolean outside = exterior.get(nx, ny, nz);
            if (outside ? (scope & SmoothLogic.EXTERIOR) != 0 : (scope & SmoothLogic.INTERIOR) != 0) {
                return true;
            }
        }
        return false;
    }
}
