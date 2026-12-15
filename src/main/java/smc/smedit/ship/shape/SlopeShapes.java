package smc.smedit.ship.shape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Vector3f;

/**
 * Slope mode's choice of shape for a cell: a port of StarMade's {@code buildtools.SlopeShapes}, kept line for line so
 * the two pick the same shapes. Where the game reads each shape's corners from its collision hull, this reads them
 * from {@link ShapeTable}, which holds the same corner sets.
 *
 * <p>Each of the cell's eight corners counts as inside when at least four of the eight cells around it are solid.
 * The wedge, tetra or hepta whose hull has exactly those corners is the cell's shape; where only a corner (square
 * based) has them, the tetra inside that corner is placed instead. A tetra only goes where the corners it cuts are
 * clearly outside (a real three-way corner, as on a box); on the stair steps of a curve it would stick out as a
 * tooth, so the best wedge or hepta goes there, unless the cell stands out of the surface on all three sides it cuts
 * (see {@link #sticksOut}). Edges are skipped: a shape only goes where the surface continues past the cell along its
 * slope (see {@link #continues}), so box edges, cylinder rims and sheet borders stay square, and where a slope meets a
 * flat cut it slopes along the cut only. Empty cells just outside a three-way facet get tetras too (see
 * {@link #fillAt}). All eight inside keeps the full block. A set no shape has gets the shape that cuts away the most
 * outside and the least inside (see {@link #shapeAt}).
 *
 * <p>A shape is one int: style id in the high byte, orientation in the low one (see {@link #pack}). Cells are keyed by
 * {@link #key}.
 */
public final class SlopeShapes {

    /** The styles slope mode places, and corners it reads (a corner becomes the tetra inside it, see {@link #shapeAt}). */
    public static final int[] STYLES = {ShapeTable.WEDGE, ShapeTable.CORNER, ShapeTable.TETRA, ShapeTable.HEPTA};

    /** How close (cosine) a shape's slope must be to a surface direction a {@link #sweptBox} gate allows. */
    public static final float GATE_COS = 0.9f;

    /** How far along a path (blocks) {@link #sweptPath} looks either way for its direction. */
    private static final float TANGENT_SPAN = 2.5f;

    /** How far (cosine) towards a swept face a step's slope must lean, and how little out of the face and sweep's plane. */
    private static final float STEP_COS = 0.5f, STEP_ACROSS = 0.1f;

    /** Whether a cell is solid, in block coordinates. */
    public interface Solid {
        boolean at(int x, int y, int z);
    }

    /** Whether a shape whose slope faces {@code normal} (unit length, pointing out) may go at a cell. */
    public interface Gate {
        boolean allows(int x, int y, int z, Vector3f normal);
    }

    /** Allows every slope. */
    public static final Gate ANY = (x, y, z, n) -> true;

    private static int[] byMask;
    private static int[] tetraIn;
    private static int[][] masks;
    private static Vector3f[][] normals;
    private static float[][][] edges;

    private SlopeShapes() {
    }

    // ---------------------------------------------------------------- cell keys

    private static final int BITS = 21, MASK = (1 << BITS) - 1;

    /** A cell as one long (21 bits a coordinate, so about a million blocks either way). */
    public static long key(int x, int y, int z) {
        return (long) (x & MASK) << (2 * BITS) | (long) (y & MASK) << BITS | z & MASK;
    }

    private static int unpack(long v) {
        int i = (int) (v & MASK);
        return i << (32 - BITS) >> (32 - BITS);
    }

    public static int keyX(long k) {
        return unpack(k >>> (2 * BITS));
    }

    public static int keyY(long k) {
        return unpack(k >>> BITS);
    }

    public static int keyZ(long k) {
        return unpack(k);
    }

    // ---------------------------------------------------------------- shapes as ints

    /** A shape as one int: style id in the high byte, orientation in the low one. */
    public static int pack(int style, int orientation) {
        return style << 8 | orientation;
    }

    public static int styleId(int shape) {
        return shape >> 8;
    }

    public static int orientation(int shape) {
        return shape & 0xFF;
    }

    /** The corners a shape's hull has: bit {@code (x > 0) | (y > 0) << 1 | (z > 0) << 2} per cube corner. */
    public static int cornerMask(int shape) {
        init();
        return masks[styleId(shape)][orientation(shape)];
    }

    /** The shape with exactly these corners, or -1. */
    public static int shapeWithCorners(int mask) {
        init();
        return byMask[mask & 0xFF];
    }

    /**
     * The shape at the cell read as a slice across {@code axis} (0 x, 1 y, 2 z): as if the shape carried on unchanged
     * past the cell that way, so its slopes don't lean along it.
     */
    public static int sliceAt(Solid solid, int x, int y, int z, int axis) {
        Solid slice = (sx, sy, sz) -> solid.at(axis == 0 ? x : sx, axis == 1 ? y : sy, axis == 2 ? z : sz);
        return shapeAt(slice, x, y, z);
    }

    /** The shapes cutting only some of the corners {@code shape} cuts, most cut first. */
    public static int[] gentler(int shape) {
        init();
        int keep = cornerMask(shape);
        List<Integer> out = new ArrayList<>();
        for (int s : STYLES) {
            if (s == ShapeTable.CORNER) {
                continue;
            }
            for (int o = 0; o < ShapeTable.orientations(s); o++) {
                int m = masks[s][o];
                if ((m & keep) == keep && m != keep) {
                    out.add(pack(s, o));
                }
            }
        }
        out.sort((a, b) -> Integer.bitCount(cornerMask(a)) - Integer.bitCount(cornerMask(b)));
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) {
            r[i] = out.get(i);
        }
        return r;
    }

    /** Which way a shape's slope faces: towards its missing corners, unit length. */
    public static Vector3f normal(int shape) {
        init();
        return new Vector3f(normals[styleId(shape)][orientation(shape)]);
    }

    /** A shape's hull edges, six floats (two points about the block centre) per edge, for previews. */
    public static float[] edges(int shape) {
        init();
        return edges[styleId(shape)][orientation(shape)];
    }

    /**
     * The shape for the solid cell at x, y, z from the cells around it, or -1 for a full block.
     *
     * <p>Without an exact match, each shape is scored by the corners it cuts away: {@code 7 - 2n} for a corner n of whose
     * eight cells are solid, so outside corners (n under 4) count for it and inside ones against. The best positive
     * score wins.
     */
    public static int shapeAt(Solid solid, int x, int y, int z) {
        init();
        int shape = rawShapeAt(solid, x, y, z);
        if (shape < 0) {
            return underTetras(solid, x, y, z);
        }
        int ended = endedAxes(solid, x, y, z, normal(shape));
        if (ended == 0) {
            return shape;
        }
        if (ended == leaning(normal(shape))) {
            return -1; // an edge: the surface carries on past it along none of the slope's axes
        }
        // a cut face: the surface carries on along some of the slope's axes but ends along the others, so the cell is
        // read as a slice across those (as a one-cell-thick layer is) and slopes with the surface, keeping the face flat
        Solid slice = (sx, sy, sz) -> solid.at((ended & 1) != 0 ? x : sx, (ended & 2) != 0 ? y : sy, (ended & 4) != 0 ? z : sz);
        shape = rawShapeAt(slice, x, y, z);
        return shape >= 0 && endedAxes(solid, x, y, z, normal(shape)) == 0 ? shape : -1;
    }

    /**
     * The hepta for a full cell whose three neighbours towards one corner are tetras sloping away from it, with that
     * corner's diagonal cell empty, or -1.
     */
    private static int underTetras(Solid solid, int x, int y, int z) {
        for (int c = 0; c < 8; c++) {
            int sx = (c & 1) == 0 ? -1 : 1, sy = (c & 2) == 0 ? -1 : 1, sz = (c & 4) == 0 ? -1 : 1;
            if (solid.at(x + sx, y + sy, z + sz)) {
                continue;
            }
            int[][] beside = {{x + sx, y, z}, {x, y + sy, z}, {x, y, z + sz}};
            boolean all = true;
            for (int[] b : beside) {
                int t = solid.at(b[0], b[1], b[2]) ? rawShapeAt(solid, b[0], b[1], b[2]) : -1;
                if (t < 0 || styleId(t) != ShapeTable.TETRA || !slopesWith(t, sx, sy, sz) || Integer.bitCount(leaning(normal(t))) != 3) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return byMask[0xFF & ~(1 << c)];
            }
        }
        return -1;
    }

    /** {@link #shapeAt} before the edge check: the shape from the corners alone, or -1. */
    private static int rawShapeAt(Solid solid, int x, int y, int z) {
        if (solid.at(x + 1, y, z) && solid.at(x - 1, y, z) && solid.at(x, y + 1, z) && solid.at(x, y - 1, z) && solid.at(x, y, z + 1) && solid.at(x, y, z - 1)) {
            return -1; // buried
        }
        int[] counts = new int[8];
        int mask = cornerCounts(solid, x, y, z, counts);
        if (mask == 0xFF) {
            return -1;
        }
        int shape = byMask[mask];
        if (shape < 0) {
            shape = bestScoring(counts, true, solid, x, y, z);
        }
        if (shape >= 0 && styleId(shape) == ShapeTable.TETRA && !clearlyOutside(cutOf(shape), counts) && !sticksOut(solid, x, y, z, normal(shape))) {
            // a stair step of a curve, not a three-way corner: a tetra there sticks out as a tooth
            shape = bestScoring(counts, false, solid, x, y, z);
        }
        if (shape >= 0 && styleId(shape) == ShapeTable.CORNER) {
            shape = tetraIn[orientation(shape)];
        }
        return shape;
    }

    /** Per corner, how many of the eight cells around it are solid (into {@code counts}); returns the corners with four or more. */
    private static int cornerCounts(Solid solid, int x, int y, int z, int[] counts) {
        int mask = 0;
        for (int c = 0; c < 8; c++) {
            int cx = c & 1, cy = c >> 1 & 1, cz = c >> 2 & 1;
            int around = 0;
            for (int dx = cx - 1; dx <= cx; dx++) {
                for (int dy = cy - 1; dy <= cy; dy++) {
                    for (int dz = cz - 1; dz <= cz; dz++) {
                        if (solid.at(x + dx, y + dy, z + dz)) {
                            around++;
                        }
                    }
                }
            }
            if (counts != null) {
                counts[c] = around;
            }
            if (around >= 4) {
                mask |= 1 << c;
            }
        }
        return mask;
    }

    /** Whether the surface carries on past the cell along a slope facing {@code n} (see {@link #endedAxes}). */
    private static boolean continues(Solid solid, int x, int y, int z, Vector3f n) {
        return n != null && endedAxes(solid, x, y, z, n) != leaning(n);
    }

    /** The axes (bit 0 x, 1 y, 2 z) a slope facing {@code n} leans along. */
    private static int leaning(Vector3f n) {
        return (sign(n.x) != 0 ? 1 : 0) | (sign(n.y) != 0 ? 2 : 0) | (sign(n.z) != 0 ? 4 : 0);
    }

    /**
     * The axes a slope facing {@code n} leans along that no continuing pair covers: those the surface ends along at the
     * cell, as at a cut face. A pair is a solid cell one step back along one of the slope's axes and out along others.
     */
    private static int endedAxes(Solid solid, int x, int y, int z, Vector3f n) {
        int covered = 0;
        int[] sign = {sign(n.x), sign(n.y), sign(n.z)};
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int[] d = {dx * sign[0], dy * sign[1], dz * sign[2]};
                    int[] along = {dx, dy, dz};
                    int back = 0, out = 0, axes = 0;
                    for (int a = 0; a < 3; a++) {
                        back += along[a] < 0 && sign[a] != 0 ? 1 : 0;
                        out += along[a] > 0 && sign[a] != 0 ? 1 : 0;
                        axes |= d[a] != 0 ? 1 << a : 0;
                    }
                    if (back == 1 && out >= 1 && (axes & ~covered) != 0 && solid.at(x + d[0], y + d[1], z + d[2])) {
                        covered |= axes;
                    }
                }
            }
        }
        return leaning(n) & ~covered;
    }

    /** Whether the cell is open on every side a slope facing {@code n} leans towards. */
    private static boolean sticksOut(Solid solid, int x, int y, int z, Vector3f n) {
        int sx = sign(n.x), sy = sign(n.y), sz = sign(n.z);
        return sx != 0 && sy != 0 && sz != 0 && !solid.at(x + sx, y, z) && !solid.at(x, y + sy, z) && !solid.at(x, y, z + sz);
    }

    /**
     * The shape for the empty cell at x, y, z beside solid ones, or -1: the tetra that closes a three-way facet between
     * the heptas around it, standing on three solid cells under its slope, where the surface continues past it.
     */
    public static int fillAt(Solid solid, int x, int y, int z) {
        init();
        int mask = cornerCounts(solid, x, y, z, null);
        int shape = byMask[mask];
        if (shape < 0 || styleId(shape) != ShapeTable.TETRA) {
            return -1;
        }
        Vector3f n = normal(shape);
        int sx = sign(n.x), sy = sign(n.y), sz = sign(n.z);
        int[][] under = {{x - sx, y, z}, {x, y - sy, z}, {x, y, z - sz}};
        for (int[] u : under) {
            if (!solid.at(u[0], u[1], u[2]) || !slopesWith(shapeAt(solid, u[0], u[1], u[2]), sx, sy, sz)) {
                return -1; // not inside a facet: at a cut or a base the cells under it keep their faces
            }
        }
        return shape;
    }

    /** Whether a shape slopes along at least two of the axes, and the same way as these signs on each it leans along. */
    private static boolean slopesWith(int shape, int sx, int sy, int sz) {
        if (shape < 0) {
            return false;
        }
        Vector3f n = normal(shape);
        int[] s = {sign(n.x), sign(n.y), sign(n.z)};
        int[] want = {sx, sy, sz};
        for (int a = 0; a < 3; a++) {
            if (s[a] != 0 && s[a] != want[a]) {
                return false;
            }
        }
        return Integer.bitCount(leaning(n)) >= 2;
    }

    private static int sign(float v) {
        return v > 0.1f ? 1 : v < -0.1f ? -1 : 0;
    }

    /** Most solid cells around a corner a tetra may cut away: where three wedged edges really meet, its cut corners have two. */
    private static final int TETRA_CUT_MAX = 2;

    private static int cutOf(int shape) {
        return ~masks[styleId(shape)][orientation(shape)] & 0xFF;
    }

    private static boolean clearlyOutside(int cut, int[] counts) {
        for (int c = 0; c < 8; c++) {
            if ((cut & 1 << c) != 0 && counts[c] > TETRA_CUT_MAX) {
                return false;
            }
        }
        return true;
    }

    /**
     * The shape scoring best on {@code counts} (see {@link #shapeAt}), or -1 if none scores above the full block. Of equal
     * scores, one whose surface continues wins, so mirror-image cells get mirror-image shapes.
     */
    private static int bestScoring(int[] counts, boolean tetras, Solid solid, int x, int y, int z) {
        int best = -1, bestScore = 0;
        boolean bestContinues = false;
        for (int s : STYLES) {
            if (!tetras && (s == ShapeTable.TETRA || s == ShapeTable.CORNER)) {
                continue;
            }
            for (int o = 0; o < ShapeTable.orientations(s); o++) {
                int shape = pack(s, o);
                int cut = cutOf(shape);
                if (s == ShapeTable.TETRA && !clearlyOutside(cut, counts)) {
                    continue;
                }
                int score = 0;
                for (int c = 0; c < 8; c++) {
                    if ((cut & 1 << c) != 0) {
                        score += 7 - 2 * counts[c];
                    }
                }
                if (score > bestScore || score == bestScore && best >= 0 && !bestContinues) {
                    boolean c = continues(solid, x, y, z, normal(shape));
                    if (score > bestScore || c) {
                        bestScore = score;
                        best = shape;
                        bestContinues = c;
                    }
                }
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- gates

    /**
     * Allows the slopes of a box swept along {@code dir}: within {@link #GATE_COS} of a brush face direction with the
     * sweep direction taken out. A straight axis-aligned bar keeps its square edges; a diagonal one gets its stepped
     * sides smoothed.
     */
    public static Gate sweptBox(Vector3f dir) {
        List<Vector3f> allowed = new ArrayList<>(6);
        List<Vector3f> across = new ArrayList<>(6);
        Vector3f d = new Vector3f(dir);
        boolean sweeps = d.lengthSquared() > 1e-6f;
        if (sweeps) {
            d.normalize();
        }
        for (int a = 0; a < 3; a++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                Vector3f face = new Vector3f(a == 0 ? sign : 0, a == 1 ? sign : 0, a == 2 ? sign : 0);
                Vector3f e = new Vector3f(face);
                if (sweeps) {
                    e.fma(-e.dot(d), d);
                }
                if (e.lengthSquared() > 1e-4f) {
                    e.normalize();
                    allowed.add(e);
                    Vector3f c = new Vector3f();
                    if (sweeps && Math.abs(face.dot(d)) > 0.05f) { // only where the sweep climbs along the face's axis
                        c.set(face).cross(d);
                        if (c.lengthSquared() > 1e-6f) {
                            c.normalize();
                        }
                    }
                    across.add(c);
                }
            }
        }
        return (x, y, z, n) -> {
            for (int i = 0; i < allowed.size(); i++) {
                Vector3f e = allowed.get(i), c = across.get(i);
                // near the face's direction; or a step along the sweep in the plane of the face and the sweep
                if (e.dot(n) >= GATE_COS || c.lengthSquared() > 0.5f && Math.abs(c.dot(n)) < STEP_ACROSS && e.dot(n) >= STEP_COS) {
                    return true;
                }
            }
            return false;
        };
    }

    private static float dist2(Vector3f a, Vector3f b) {
        return a.distanceSquared(b);
    }

    /**
     * {@link #sweptBox} along a path: each cell is judged by the path's direction at the nearest of {@code points}
     * (block coordinates, in path order).
     */
    public static Gate sweptPath(List<Vector3f> points) {
        List<Vector3f> pts = new ArrayList<>(points);
        List<Gate> gates = new ArrayList<>(pts.size());
        for (int i = 0; i < pts.size(); i++) {
            int back = i, ahead = i;
            while (back > 0 && dist2(pts.get(back), pts.get(i)) < TANGENT_SPAN * TANGENT_SPAN) {
                back--;
            }
            while (ahead < pts.size() - 1 && dist2(pts.get(ahead), pts.get(i)) < TANGENT_SPAN * TANGENT_SPAN) {
                ahead++;
            }
            Vector3f t = new Vector3f(pts.get(ahead)).sub(pts.get(back));
            gates.add(sweptBox(t));
        }
        return (x, y, z, n) -> {
            int best = -1;
            float bestD = Float.MAX_VALUE;
            for (int i = 0; i < pts.size(); i++) {
                Vector3f p = pts.get(i);
                float d = (p.x - x) * (p.x - x) + (p.y - y) * (p.y - y) + (p.z - z) * (p.z - z);
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            return best >= 0 && gates.get(best).allows(x, y, z, n);
        };
    }

    // ---------------------------------------------------------------- planning a whole operation

    /**
     * Slope mode's shapes for {@code candidates}: cell key -> shape, for those that get one. Cells in {@code solid}
     * and those {@code around} has count as solid around them. A shape only one cell thick along an axis is read as a
     * slice of a thick one, so a flat line or outline slopes within its plane. Empty cells beside them that close a
     * three-way facet are in it too, with their tetras: placing them adds those cells.
     *
     * <p>The game also shapes one-block-thick sheets (its Loft, Surface and Polygon tools) as the top of a mass under
     * them. SMEdit3 has no sheet tools, so that part is not ported.
     *
     * @param around solid cells, those of {@code solid} included
     * @param gate   which slopes may go where; null for any
     */
    public static Map<Long, Integer> plan(Collection<Long> candidates, Collection<Long> solid, Solid around, Gate gate) {
        Map<Long, Integer> out = new HashMap<>();
        // a layer one cell thick along an axis stands in for the cells beside it
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (long k : solid) {
            int[] c = {keyX(k), keyY(k), keyZ(k)};
            for (int a = 0; a < 3; a++) {
                min[a] = Math.min(min[a], c[a]);
                max[a] = Math.max(max[a], c[a]);
            }
        }
        boolean tx = min[0] == max[0], ty = min[1] == max[1], tz = min[2] == max[2];
        Solid read = !tx && !ty && !tz ? around : (x, y, z) -> around.at(tx ? min[0] : x, ty ? min[1] : y, tz ? min[2] : z);
        for (long k : candidates) {
            int px = keyX(k), py = keyY(k), pz = keyZ(k);
            int shape = shapeAt(read, px, py, pz);
            boolean allowed = shape >= 0 && allows(gate, px, py, pz, shape);
            if (shape >= 0 && !allowed) {
                // turned down: the gentlest cut that's allowed, as a stair step's wedge where its tetra would lean off a side
                for (int g : gentler(shape)) {
                    if (allows(gate, px, py, pz, g)) {
                        shape = g;
                        allowed = true;
                        break;
                    }
                }
                // or the shape as if the cells carried on past it along one of the axes it leaned on (a brush's side)
                Vector3f n = normal(shape);
                float[] lean = {n.x, n.y, n.z};
                for (int a = 0; a < 3 && !allowed; a++) {
                    if (Math.abs(lean[a]) < 0.1f) {
                        continue;
                    }
                    int sliced = sliceAt(read, px, py, pz, a);
                    if (sliced >= 0 && allows(gate, px, py, pz, sliced)) {
                        shape = sliced;
                        allowed = true;
                    }
                }
            }
            if (allowed) {
                out.put(k, shape);
            }
        }
        if (tx || ty || tz) {
            return out; // a slice has no three-way facets to close
        }
        // the empty cells just outside a three-way facet, whose tetras close it between the heptas (see fillAt)
        Set<Long> tried = new HashSet<>();
        for (long k : candidates) {
            if (!out.containsKey(k)) {
                continue; // only beside cells that slope
            }
            int px = keyX(k), py = keyY(k), pz = keyZ(k);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int x = px + dx, y = py + dy, z = pz + dz;
                        long e = key(x, y, z);
                        if (!tried.add(e) || read.at(x, y, z)) {
                            continue;
                        }
                        int shape = fillAt(read, x, y, z);
                        if (shape >= 0 && allows(gate, x, y, z, shape)) {
                            out.put(e, shape);
                        }
                    }
                }
            }
        }
        return out;
    }

    private static boolean allows(Gate gate, int x, int y, int z, int shape) {
        return gate == null || gate.allows(x, y, z, normal(shape));
    }

    // ---------------------------------------------------------------- tables

    private static synchronized void init() {
        if (byMask != null) {
            return;
        }
        int maxId = 0;
        for (int s : STYLES) {
            maxId = Math.max(maxId, s);
        }
        int[] table = new int[256];
        Arrays.fill(table, -1);
        int[][] m = new int[maxId + 1][];
        Vector3f[][] n = new Vector3f[maxId + 1][];
        float[][][] e = new float[maxId + 1][][];
        for (int s : STYLES) {
            int count = ShapeTable.orientations(s);
            m[s] = new int[count];
            n[s] = new Vector3f[count];
            e[s] = new float[count][];
            for (int o = 0; o < count; o++) {
                int mask = ShapeTable.mask(s, o);
                m[s][o] = mask;
                if (table[mask] < 0) {
                    table[mask] = pack(s, o);
                }
                Vector3f out = new Vector3f();
                for (int c = 0; c < 8; c++) {
                    if ((mask & 1 << c) == 0) {
                        out.x += (c & 1) == 0 ? -1 : 1;
                        out.y += (c & 2) == 0 ? -1 : 1;
                        out.z += (c & 4) == 0 ? -1 : 1;
                    }
                }
                out.normalize();
                n[s][o] = out;
                e[s][o] = hullEdges(mask);
            }
        }
        // a corner's base is a square with one apex corner above it; the tetra inside keeps the apex and the base
        // corners around the one under it
        int[] tetras = new int[ShapeTable.orientations(ShapeTable.CORNER)];
        for (int o = 0; o < tetras.length; o++) {
            tetras[o] = -1;
            for (int t = 0; t < ShapeTable.orientations(ShapeTable.TETRA); t++) {
                int tm = m[ShapeTable.TETRA][t];
                if ((tm & m[ShapeTable.CORNER][o]) == tm) {
                    tetras[o] = pack(ShapeTable.TETRA, t);
                }
            }
        }
        masks = m;
        normals = n;
        edges = e;
        tetraIn = tetras;
        byMask = table;
    }

    private static Vector3f corner(int c) {
        return new Vector3f((c & 1) == 0 ? -0.5f : 0.5f, (c & 2) == 0 ? -0.5f : 0.5f, (c & 4) == 0 ? -0.5f : 0.5f);
    }

    /**
     * Edges of the convex hull of some cube corners: every supporting plane through three of them is a face, and a
     * face's corners in order around it give its edges.
     */
    static float[] hullEdges(int mask) {
        List<Integer> in = new ArrayList<>();
        for (int c = 0; c < 8; c++) {
            if ((mask & 1 << c) != 0) {
                in.add(c);
            }
        }
        boolean[] seenFace = new boolean[256];
        boolean[][] edge = new boolean[8][8];
        for (int i = 0; i < in.size(); i++) {
            for (int j = i + 1; j < in.size(); j++) {
                for (int k = j + 1; k < in.size(); k++) {
                    Vector3f a = corner(in.get(i));
                    Vector3f ab = corner(in.get(j)).sub(a);
                    Vector3f ac = corner(in.get(k)).sub(a);
                    Vector3f nrm = new Vector3f(ab).cross(ac);
                    if (nrm.lengthSquared() < 1e-6f) {
                        continue;
                    }
                    int face = 0, above = 0, below = 0;
                    for (int c : in) {
                        Vector3f p = corner(c).sub(a);
                        float s = nrm.dot(p);
                        if (Math.abs(s) < 1e-4f) {
                            face |= 1 << c;
                        } else if (s > 0) {
                            above++;
                        } else {
                            below++;
                        }
                    }
                    if (above > 0 && below > 0 || seenFace[face]) {
                        continue;
                    }
                    seenFace[face] = true;
                    linkAround(face, nrm, edge);
                }
            }
        }
        List<Float> out = new ArrayList<>();
        for (int a = 0; a < 8; a++) {
            for (int b = a + 1; b < 8; b++) {
                if (edge[a][b]) {
                    Vector3f p = corner(a), q = corner(b);
                    out.addAll(List.of(p.x, p.y, p.z, q.x, q.y, q.z));
                }
            }
        }
        float[] f = new float[out.size()];
        for (int i = 0; i < f.length; i++) {
            f[i] = out.get(i);
        }
        return f;
    }

    /** Marks the edges of the convex polygon through these coplanar corners, by angle around their centre. */
    private static void linkAround(int face, Vector3f nrm, boolean[][] edge) {
        List<Integer> cs = new ArrayList<>();
        Vector3f centre = new Vector3f();
        for (int c = 0; c < 8; c++) {
            if ((face & 1 << c) != 0) {
                cs.add(c);
                centre.add(corner(c));
            }
        }
        centre.mul(1f / cs.size());
        Vector3f u = corner(cs.get(0)).sub(centre).normalize();
        Vector3f v = new Vector3f(nrm).cross(u).normalize();
        cs.sort((p, q) -> Double.compare(angle(p, centre, u, v), angle(q, centre, u, v)));
        for (int i = 0; i < cs.size(); i++) {
            int a = cs.get(i), b = cs.get((i + 1) % cs.size());
            edge[Math.min(a, b)][Math.max(a, b)] = true;
        }
    }

    private static double angle(int c, Vector3f centre, Vector3f u, Vector3f v) {
        Vector3f p = corner(c).sub(centre);
        return Math.atan2(p.dot(v), p.dot(u));
    }
}
