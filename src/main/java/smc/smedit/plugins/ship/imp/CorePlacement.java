package smc.smedit.plugins.ship.imp;

import java.util.Iterator;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.Point3i;

/**
 * Where an import puts the ship core along one axis of the model. Stored in
 * {@link ImportModelParameters} by ordinal, so keep the order.
 *
 * @author SMEdit3
 **/
public enum CorePlacement {
    /** Middle of the model's bounding box. */
    CENTER,
    /** The model's center of mass (mean block position); off-center for lopsided hulls. */
    MASS,
    /** The model's low side (left, bottom or back), on the first block inward from that face. */
    LOW,
    /** The model's high side (right, top or front), on the first block inward from that face. */
    HIGH;

    public static CorePlacement of(int ordinal) {
        CorePlacement[] all = values();
        return ordinal >= 0 && ordinal < all.length ? all[ordinal] : CENTER;
    }

    /**
     * The cell, in the grid's own coordinates, where the core goes for these per-axis placements.
     * Edge placements are resolved last, along the line through the other axes' choice, so the core
     * sits on the hull's surface block instead of in empty bounding-box corner space.
     */
    public static Point3i locate(SparseMatrix<Block> grid, CorePlacement[] axes) {
        return locate(grid, axes, null);
    }

    /**
     * As {@link #locate(SparseMatrix, CorePlacement[])}, leaving out the block at {@code ignore} (an
     * existing core, so it doesn't pull the result toward itself); {@code null} ignores nothing.
     */
    public static Point3i locate(SparseMatrix<Block> grid, CorePlacement[] axes, Point3i ignore) {
        Point3i lower = new Point3i();
        Point3i upper = new Point3i();
        grid.getBounds(lower, upper);
        int[] lo = {lower.x, lower.y, lower.z};
        int[] hi = {upper.x, upper.y, upper.z};
        double[] mass = new double[3];
        long n = 0;
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            if (p.equals(ignore)) {
                continue;
            }
            mass[0] += p.x;
            mass[1] += p.y;
            mass[2] += p.z;
            n++;
        }
        int[] at = new int[3];
        for (int a = 0; a < 3; a++) {
            switch (axes[a]) {
                case MASS:
                    at[a] = n == 0 ? (lo[a] + hi[a]) / 2 : (int) Math.round(mass[a] / n);
                    break;
                case LOW:
                    at[a] = lo[a];
                    break;
                case HIGH:
                    at[a] = hi[a];
                    break;
                default:
                    at[a] = Math.floorDiv(lo[a] + hi[a], 2);
                    break;
            }
        }
        for (int a = 0; a < 3; a++) {
            if (axes[a] == CorePlacement.LOW || axes[a] == CorePlacement.HIGH) {
                int step = axes[a] == CorePlacement.LOW ? 1 : -1;
                int[] probe = at.clone();
                for (int v = at[a]; v >= lo[a] && v <= hi[a]; v += step) {
                    probe[a] = v;
                    if (grid.get(probe[0], probe[1], probe[2]) != null
                            && (ignore == null || !ignore.equals(new Point3i(probe[0], probe[1], probe[2])))) {
                        at[a] = v;
                        break;
                    }
                }
            }
        }
        return new Point3i(at[0], at[1], at[2]);
    }
}
