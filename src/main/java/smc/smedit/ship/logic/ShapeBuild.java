package smc.smedit.ship.logic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

import org.joml.Vector3f;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ship.shape.SlopeShapes;
import smc.smedit.ui.BlockShapes;
import smc.smedit.ui.BlockSlabs;
import smc.smedit.ui.BlockTypeColors;

/**
 * StarMade's slab and slope modes for the Line, Box and Sphere tools, ported from the game's build mode handlers: the
 * cells a tool places, as values of {@code quarters | slab face << 4 | (shape + 1) << 8}, keyed by
 * {@link SlopeShapes#key}. Quarters 4 is a whole cell; 1-3 a slab that thick, against {@code slab face}'s opposite side
 * (the face it smooths points out); a shape replaces a whole cell with that wedge, tetra or hepta.
 */
public final class ShapeBuild {

    /** The value bits above the slab face that hold a shape, plus one. */
    public static final int SHAPE_SHIFT = 8;
    /** How many samples a line takes per block of its length. */
    private static final int SAMPLES_PER_BLOCK = 4;

    private ShapeBuild() {
    }

    public static int quarters(int value) {
        return value & 0xF;
    }

    public static int slabFace(int value) {
        return (value >> 4) & 0xF;
    }

    /** The {@link SlopeShapes} shape in a value, or -1. */
    public static int shape(int value) {
        return (value >>> SHAPE_SHIFT) - 1;
    }

    private static int whole() {
        return 4 | ShapeTable.TOP << 4;
    }

    // ---------------------------------------------------------------- the tools' cells

    /**
     * A straight line of cells from {@code start} to {@code end}, each with a cube brush of {@code radius} (0 = one
     * cell) around it; with {@code fillGaps}, cells only meeting at an edge or corner are joined by a step on the side
     * away from {@code side}.
     */
    public static Set<Long> lineCells(int[] start, int[] end, int radius, boolean fillGaps, Vector3f side) {
        Vector3f d = new Vector3f(end[0] - start[0], end[1] - start[1], end[2] - start[2]);
        int steps = Math.max(1, (int) Math.ceil(d.length() * SAMPLES_PER_BLOCK));
        List<int[]> points = new ArrayList<>();
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            int[] p = {Math.round(start[0] + d.x * t), Math.round(start[1] + d.y * t), Math.round(start[2] + d.z * t)};
            if (points.isEmpty() || !Arrays.equals(points.get(points.size() - 1), p)) {
                points.add(p);
            }
        }
        if (fillGaps) {
            points = fillDiagonalGaps(points, List.of(lineOutward(d, side)));
        }
        Set<Long> out = new LinkedHashSet<>();
        for (int[] p : points) {
            stamp(out, p[0], p[1], p[2], radius);
        }
        return out;
    }

    /** The cells of a box between two corners, or only its shell. */
    public static Set<Long> boxCells(int[] a, int[] b, boolean hollow) {
        int[] lo = {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2])};
        int[] hi = {Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])};
        Set<Long> out = new LinkedHashSet<>();
        for (int x = lo[0]; x <= hi[0]; x++) {
            for (int y = lo[1]; y <= hi[1]; y++) {
                for (int z = lo[2]; z <= hi[2]; z++) {
                    boolean shell = x == lo[0] || x == hi[0] || y == lo[1] || y == hi[1] || z == lo[2] || z == hi[2];
                    if (!hollow || shell) {
                        out.add(SlopeShapes.key(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    /** The cells of the ellipsoid filling the box between two corners, or only its shell. */
    public static Set<Long> ellipsoidCells(int[] a, int[] b, boolean hollow) {
        int[] lo = {Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2])};
        int[] hi = {Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2])};
        float[] c = new float[3], r = new float[3];
        for (int i = 0; i < 3; i++) {
            c[i] = (lo[i] + hi[i]) / 2f;
            r[i] = (hi[i] - lo[i]) / 2f + 0.5f;
        }
        Set<Long> in = new HashSet<>();
        for (int x = lo[0]; x <= hi[0]; x++) {
            for (int y = lo[1]; y <= hi[1]; y++) {
                for (int z = lo[2]; z <= hi[2]; z++) {
                    float dx = (x - c[0]) / r[0], dy = (y - c[1]) / r[1], dz = (z - c[2]) / r[2];
                    if (dx * dx + dy * dy + dz * dz <= 1) {
                        in.add(SlopeShapes.key(x, y, z));
                    }
                }
            }
        }
        if (!hollow) {
            return in;
        }
        Set<Long> out = new LinkedHashSet<>();
        for (long k : in) {
            int x = SlopeShapes.keyX(k), y = SlopeShapes.keyY(k), z = SlopeShapes.keyZ(k);
            for (int f = 0; f < 6; f++) {
                int[] d = ShapeTable.faceDir(f);
                if (!in.contains(SlopeShapes.key(x + d[0], y + d[1], z + d[2]))) {
                    out.add(k);
                    break;
                }
            }
        }
        return out;
    }

    /** Every cell whole: what a tool places with neither mode on. */
    public static Map<Long, Integer> plain(Collection<Long> cells) {
        Map<Long, Integer> out = new HashMap<>();
        for (long k : cells) {
            out.put(k, whole());
        }
        return out;
    }

    /**
     * Slope mode for tools that place whole cells: {@code cells}, their surface rounded off (and the empty cells that
     * close a three-way facet, with their tetras). Cells {@code around} counts (those already built) are solid around
     * them.
     *
     * @param gate which slopes may go where; null for any
     */
    public static Map<Long, Integer> sloped(Set<Long> cells, SlopeShapes.Gate gate, SlopeShapes.Solid around) {
        Map<Long, Integer> values = plain(cells);
        applySlopes(values, SlopeShapes.plan(cells, cells, solidWith(cells, around), gate));
        return values;
    }

    /**
     * The Line tool in slab mode: the exact segment from {@code start} to {@code end} (block centres), its outer surface
     * (the side {@code side} points to, made square to the line) rounded to the slab step.
     *
     * @param step   the slab step in quarters: 1 (quarters), 2 (halves) or 4 (whole blocks)
     * @param slopes with slope mode on too, the shapes rounding the whole cells off; else slabs only
     */
    public static Map<Long, Integer> slabLine(int[] start, int[] end, Vector3f side, int radius, int step, boolean fillGaps,
            boolean slopes, SlopeShapes.Solid around) {
        Vector3f d = new Vector3f(end[0] - start[0], end[1] - start[1], end[2] - start[2]);
        int steps = Math.max(1, (int) Math.ceil(d.length() * SAMPLES_PER_BLOCK));
        Vector3f outward = lineOutward(d, side);
        List<Vector3f> path = new ArrayList<>(steps + 1);
        List<Vector3f> normals = new ArrayList<>(steps + 1);
        for (int i = 0; i <= steps; i++) {
            path.add(new Vector3f(start[0], start[1], start[2]).fma((float) i / steps, d));
            normals.add(outward);
        }
        return slabPath(path, normals, radius, step, fillGaps, slopes ? SlopeShapes.sweptBox(d) : null, around);
    }

    /**
     * Slab mode for a path ({@code path} block-centre coordinates, {@code outward} the surface's side at each sample):
     * its outer surface rounded to the slab step. One sample per column across that surface, the one nearest a cell
     * centre, decides the column. Port of the game's BuildModeHandler.buildSlabPath.
     *
     * @param slopes with slope mode on, where shapes may round the whole cells off; null for slabs only. Samples nearer
     *               a diagonal than an axis get whole cells for the slopes to shape.
     */
    public static Map<Long, Integer> slabPath(List<Vector3f> path, List<Vector3f> outward, int radius, int step,
            boolean fillGaps, SlopeShapes.Gate slopes, SlopeShapes.Solid around) {
        // column key -> {distance, x, y, z, face, sample index}
        Map<Long, float[]> columns = new HashMap<>();
        for (int i = 0; i < path.size(); i++) {
            Vector3f p = path.get(i);
            Vector3f n = outward.get(i);
            int axis = majorAxis(n);
            float[] pc = {p.x, p.y, p.z};
            int face = faceOf(axis, component(n, axis) >= 0);
            int[] key = {Math.round(p.x), Math.round(p.y), Math.round(p.z)};
            float dist = 0;
            for (int a = 0; a < 3; a++) {
                if (a != axis) {
                    dist += Math.abs(pc[a] - key[a]);
                }
            }
            key[axis] = face;
            long k = SlopeShapes.key(key[0], key[1], key[2]);
            float[] best = columns.get(k);
            if (best == null || dist < best[0]) {
                columns.put(k, new float[]{dist, p.x, p.y, p.z, face, i});
            }
        }
        // cell -> quarters (1..4) | face << 4
        Map<Long, Integer> cells = new HashMap<>();
        for (float[] c : columns.values()) {
            int face = (int) c[4];
            int axis = axisOf(face);
            int sign = signOf(face);
            int[] centre = {Math.round(c[1]), Math.round(c[2]), Math.round(c[3])};
            float e = sign * (c[1 + axis] - centre[axis]);
            // rounded to the slab step: quarters, halves or whole blocks
            int outerQuarters = e < 0 ? Math.max(step, Math.round((1 + e) * 4 / step) * step) : 4;
            int bumpQuarters = e > 0 ? Math.round(e * 4 / step) * step : 0;
            if (slopes != null && isDiagonal(outward.get((int) c[5]))) {
                // steeper than halfway to 45 degrees: whole steps, which the slopes cut back
                outerQuarters = 4;
                bumpQuarters = 0;
            }
            int outer = centre[axis] + sign * radius;
            for (int x = centre[0] - radius; x <= centre[0] + radius; x++) {
                for (int y = centre[1] - radius; y <= centre[1] + radius; y++) {
                    for (int z = centre[2] - radius; z <= centre[2] + radius; z++) {
                        int along = axis == 0 ? x : axis == 1 ? y : z;
                        if (along != outer) {
                            mergeCell(cells, x, y, z, 4, face);
                            continue;
                        }
                        mergeCell(cells, x, y, z, outerQuarters, face);
                        if (bumpQuarters > 0) {
                            mergeCell(cells, x + (axis == 0 ? sign : 0), y + (axis == 1 ? sign : 0), z + (axis == 2 ? sign : 0),
                                    bumpQuarters, face);
                        }
                    }
                }
            }
        }
        // risers: a side neighbour on the same face two or more cells lower leaves a see-through step; fill it
        for (float[] c : columns.values()) {
            int face = (int) c[4];
            int axis = axisOf(face);
            int sign = signOf(face);
            int[] centre = {Math.round(c[1]), Math.round(c[2]), Math.round(c[3])};
            for (int a = 0; a < 3; a++) {
                if (a == axis) {
                    continue;
                }
                for (int d = -1; d <= 1; d += 2) {
                    int[] nk = centre.clone();
                    nk[a] += d;
                    nk[axis] = face;
                    float[] nb = columns.get(SlopeShapes.key(nk[0], nk[1], nk[2]));
                    if (nb == null) {
                        continue;
                    }
                    // capped: a taller drop is a fold, not a step
                    int drop = Math.min(5, sign * (centre[axis] - Math.round(nb[1 + axis])));
                    for (int s = 1; s < drop; s++) {
                        mergeCell(cells, centre[0] - (axis == 0 ? sign * s : 0), centre[1] - (axis == 1 ? sign * s : 0),
                                centre[2] - (axis == 2 ? sign * s : 0), 4, face);
                    }
                }
            }
        }
        if (fillGaps) {
            // the columns in path order, then a full brush at every cell the gap fill adds between them
            List<float[]> ordered = new ArrayList<>(columns.values());
            ordered.sort((a, b) -> Float.compare(a[5], b[5]));
            List<int[]> centres = new ArrayList<>(ordered.size());
            List<Vector3f> normals = new ArrayList<>(ordered.size());
            Set<Long> original = new HashSet<>();
            for (float[] c : ordered) {
                int[] p = {Math.round(c[1]), Math.round(c[2]), Math.round(c[3])};
                centres.add(p);
                normals.add(outward.get((int) c[5]));
                original.add(SlopeShapes.key(p[0], p[1], p[2]));
            }
            for (int[] p : fillDiagonalGaps(centres, normals)) {
                if (original.contains(SlopeShapes.key(p[0], p[1], p[2]))) {
                    continue;
                }
                for (int x = p[0] - radius; x <= p[0] + radius; x++) {
                    for (int y = p[1] - radius; y <= p[1] + radius; y++) {
                        for (int z = p[2] - radius; z <= p[2] + radius; z++) {
                            mergeCell(cells, x, y, z, 4, ShapeTable.TOP);
                        }
                    }
                }
            }
        }
        if (slopes != null) {
            List<Long> whole = new ArrayList<>();
            for (Map.Entry<Long, Integer> e : cells.entrySet()) {
                if (quarters(e.getValue()) >= 4) {
                    whole.add(e.getKey());
                }
            }
            // slabs count as solid around the whole cells, but keep their own shape
            Set<Long> all = cells.keySet();
            applySlopes(cells, SlopeShapes.plan(whole, all, solidWith(all, around), slopes));
        }
        return cells;
    }

    // ---------------------------------------------------------------- placing

    /**
     * Places tool values into empty cells of {@code grid}: shapes as {@code root}'s variant, slabs as its slab of that
     * thickness, the rest whole. A shape or slab the family lacks is placed whole. {@code root} is asked per cell, so a
     * material set can mix.
     *
     * @return how many blocks were placed
     */
    public static int place(SparseMatrix<Block> grid, Map<Long, Integer> values, IntSupplier root) {
        int count = 0;
        for (Map.Entry<Long, Integer> e : values.entrySet()) {
            long k = e.getKey();
            int x = SlopeShapes.keyX(k), y = SlopeShapes.keyY(k), z = SlopeShapes.keyZ(k);
            if (grid.get(x, y, z) != null) {
                continue;   // tools add into empty space only
            }
            short full = (short) root.getAsInt();
            if (full < 0) {
                continue;
            }
            Block b = blockFor(full, e.getValue());
            if (b != null) {
                grid.set(x, y, z, b);
                count++;
            }
        }
        return count;
    }

    /** The block a value stands for in {@code full}'s family, or null for a value with nothing to place. */
    public static Block blockFor(short full, int value) {
        int q = quarters(value);
        int shape = shape(value);
        if (q <= 0) {
            return null;
        }
        if (shape >= 0) {
            short variant = BlockShapes.variant(full, SlopeShapes.styleId(shape));
            if (BlockTypeColors.getBlockStyle(variant) == SlopeShapes.styleId(shape)) {
                Block b = new Block(variant);
                b.setOrientation((short) SlopeShapes.orientation(shape));
                return b;
            }
        }
        if (q < 4) {
            short slab = BlockSlabs.slabVariant(full, 4 - q);
            if (slab != full) {
                Block b = new Block(slab);
                // faces are true directions; slab orientation RIGHT/LEFT cut the opposite face
                b.setOrientation((short) ShapeTable.slabOrientation(slabFace(value)));
                return b;
            }
        }
        return new Block(full);
    }

    // ---------------------------------------------------------------- helpers (ported from BuildModeHandler)

    /**
     * Outward for a straight segment: {@code side} made perpendicular to it, or any perpendicular if they are parallel.
     */
    public static Vector3f lineOutward(Vector3f tangent, Vector3f side) {
        Vector3f t = new Vector3f(tangent);
        if (t.lengthSquared() < 1e-6f) {
            return new Vector3f(side);
        }
        t.normalize();
        Vector3f n = new Vector3f(side);
        n.fma(-n.dot(t), t);
        if (n.lengthSquared() < 1e-4f) {
            n.set(Math.abs(t.x) < 0.9f ? 1 : 0, Math.abs(t.x) < 0.9f ? 0 : 1, 0);
            n.fma(-n.dot(t), t);
        }
        return n;
    }

    /**
     * Whether a direction is nearer a two- or three-way diagonal than an axis: its second largest part over tan 22.5
     * degrees of the largest.
     */
    public static boolean isDiagonal(Vector3f n) {
        float a = Math.abs(n.x), b = Math.abs(n.y), c = Math.abs(n.z);
        float max = Math.max(a, Math.max(b, c));
        float mid = a + b + c - max - Math.min(a, Math.min(b, c));
        return mid > 0.4142f * max;
    }

    /**
     * Makes a path of cells face-connected: wherever consecutive cells only meet at an edge or corner (or skip cells),
     * steps in between are inserted one axis at a time, each taking the step that goes most against {@code outward} so
     * fill lands under a ramp or inside a bend, not on its outer surface.
     *
     * @param outward one direction per cell, or a single direction for the whole path
     */
    public static List<int[]> fillDiagonalGaps(List<int[]> cells, List<Vector3f> outward) {
        List<int[]> out = new ArrayList<>(cells.size() * 2);
        for (int i = 0; i < cells.size(); i++) {
            int[] target = cells.get(i);
            if (!out.isEmpty()) {
                Vector3f n = outward.get(Math.min(i, outward.size() - 1));
                int[] cur = out.get(out.size() - 1).clone();
                int[] diff = {target[0] - cur[0], target[1] - cur[1], target[2] - cur[2]};
                while (Math.abs(diff[0]) + Math.abs(diff[1]) + Math.abs(diff[2]) > 1) {
                    int best = -1;
                    float bestScore = Float.MAX_VALUE;
                    for (int a = 0; a < 3; a++) {
                        if (diff[a] != 0) {
                            // against outward first; ties go to the axis with the most left to cover
                            float score = Integer.signum(diff[a]) * component(n, a) - Math.abs(diff[a]) * 1e-3f;
                            if (score < bestScore) {
                                bestScore = score;
                                best = a;
                            }
                        }
                    }
                    int s = Integer.signum(diff[best]);
                    diff[best] -= s;
                    cur[best] += s;
                    out.add(cur.clone());
                }
            }
            if (out.isEmpty() || !Arrays.equals(out.get(out.size() - 1), target)) {
                out.add(target.clone());
            }
        }
        return out;
    }

    /** Thicker wins, so a full block from one column is never thinned by a neighbour's slab. */
    private static void mergeCell(Map<Long, Integer> cells, int x, int y, int z, int quarters, int face) {
        long k = SlopeShapes.key(x, y, z);
        Integer v = cells.get(k);
        if (v == null || quarters(v) < quarters) {
            cells.put(k, quarters | face << 4);
        }
    }

    private static void applySlopes(Map<Long, Integer> cells, Map<Long, Integer> shapes) {
        for (Map.Entry<Long, Integer> e : shapes.entrySet()) {
            long k = e.getKey();
            // a cell not in the operation is a fill outside it: a whole cell, shaped
            Integer v = cells.get(k);
            int base = v != null ? v & 0xFF : whole();
            cells.put(k, base | (e.getValue() + 1) << SHAPE_SHIFT);
        }
    }

    private static SlopeShapes.Solid solidWith(Set<Long> cells, SlopeShapes.Solid around) {
        return (x, y, z) -> cells.contains(SlopeShapes.key(x, y, z)) || around != null && around.at(x, y, z);
    }

    private static void stamp(Set<Long> out, int cx, int cy, int cz, int radius) {
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int y = cy - radius; y <= cy + radius; y++) {
                for (int z = cz - radius; z <= cz + radius; z++) {
                    out.add(SlopeShapes.key(x, y, z));
                }
            }
        }
    }

    private static int majorAxis(Vector3f n) {
        return Math.abs(n.x) >= Math.abs(n.y) && Math.abs(n.x) >= Math.abs(n.z) ? 0 : Math.abs(n.y) >= Math.abs(n.z) ? 1 : 2;
    }

    private static float component(Vector3f v, int axis) {
        return axis == 0 ? v.x : axis == 1 ? v.y : v.z;
    }

    private static int faceOf(int axis, boolean positive) {
        switch (axis) {
            case 0:
                return positive ? ShapeTable.RIGHT : ShapeTable.LEFT;
            case 1:
                return positive ? ShapeTable.TOP : ShapeTable.BOTTOM;
            default:
                return positive ? ShapeTable.FRONT : ShapeTable.BACK;
        }
    }

    private static int axisOf(int face) {
        return face == ShapeTable.RIGHT || face == ShapeTable.LEFT ? 0 : face == ShapeTable.TOP || face == ShapeTable.BOTTOM ? 1 : 2;
    }

    private static int signOf(int face) {
        return face == ShapeTable.RIGHT || face == ShapeTable.TOP || face == ShapeTable.FRONT ? 1 : -1;
    }
}
