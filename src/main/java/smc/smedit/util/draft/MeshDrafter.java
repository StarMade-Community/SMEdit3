package smc.smedit.util.draft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Draft;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.ext.Hull3f;
import smc.smedit.vecmath.ext.Triangle3f;

/**
 * Turns a triangle mesh into a StarMade {@link Draft} around the core: the mesh is simplified until it fits
 * into a draft, triangles that lie in one plane are joined to polygons, and the corners are put on the
 * block grid. A model that is the same left and right is worked out on one side and mirrored, so that its
 * draft can be edited with the game's symmetry planes.
 */
public final class MeshDrafter {

    public static final int MAX_LONGEST_DIM = 4096;
    /** What may be off anywhere, in blocks: far less than putting the corners on the grid moves them. */
    private static final double TOLERANCE = 0.05;
    /** How far the corners of a polygon may be off its plane, in blocks. */
    private static final double FLATNESS = 0.1;
    private static final double SAME_FACING = 0.98;
    /** Separate parts smaller than this many blocks are left out. */
    private static final double MIN_PART = 1;
    /** How far off a vertex may be from the mirrored one in a symmetric model, in blocks. */
    private static final double SYMMETRY_TOLERANCE = 0.1;
    /** What is this near to the middle of a symmetric model counts as on it. */
    private static final double ON_PLANE = SYMMETRY_TOLERANCE / 2;
    /** Beyond this many triangles, vertices closer than {@link #DENSE_WELD} are joined first. */
    private static final int DENSE = 400_000;
    private static final double DENSE_WELD = 0.125;
    private static final double WELD = 1.0 / 1024;

    /**
     * @param longest    how many blocks long the model's longest side becomes
     * @param zUp        whether the file has z as up instead of y
     * @param turns      quarter turns around the up axis, each taking +z to +x
     * @param maxCorners how many corners the draft may have, at most {@link Draft#MAX_CORNERS}
     */
    public record Settings(int longest, boolean zUp, int turns, DraftGrid grid, int maxCorners) {
    }

    /**
     * @param symmetric  whether the model was found to be the same left and right
     * @param smallParts how many separate parts were left out for being under a block in size
     * @param noRoom     how many larger parts were left out because the draft was full
     */
    public record Result(Draft draft, boolean symmetric, int smallParts, int noRoom) {
    }

    /** Vertices and the triangles between them. */
    private record Mesh(double[] pos, int[] tris) {
        double x(int v) {
            return pos[v * 3];
        }

        double[] at(int v) {
            return new double[] {pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2]};
        }
    }

    private MeshDrafter() {
    }

    public static Result draft(Hull3f hull, Settings settings, IPluginCallback cb) {
        cb.setStatus("Reading " + hull.getTriangles().size() + " triangles");
        Mesh mesh = scaled(hull, settings);
        boolean symmetric = isSymmetric(mesh);
        boolean[] onPlane;
        if (symmetric) {
            mesh = half(mesh);
            onPlane = new boolean[mesh.pos.length / 3];
            for (int v = 0; v < onPlane.length; v++) {
                onPlane[v] = mesh.x(v) == 0;
            }
        } else {
            onPlane = new boolean[mesh.pos.length / 3];
        }
        int room = Math.max(3, Math.min(settings.maxCorners, Draft.MAX_CORNERS));

        cb.setStatus("Simplifying " + mesh.tris.length / 3 + " triangles");
        MeshSimplifier simplifier = new MeshSimplifier(mesh.pos, mesh.tris, onPlane);
        int target = symmetric ? room / 2 : room;
        int small = 0;
        while (true) {
            simplifier.simplify(target, TOLERANCE);
            if (cb.isPleaseCancel()) {
                return new Result(new Draft(List.of(), List.of()), symmetric, 0, 0);
            }
            Mesh now = new Mesh(simplifier.positions(), null);
            List<List<int[]>> parts = parts(now, simplifier.triangles());
            small = 0;
            while (!parts.isEmpty() && extent(now, parts.get(parts.size() - 1)) < MIN_PART) {
                parts.remove(parts.size() - 1);
                small++;
            }
            List<Draft.Shape> shapes = shapes(now, flat(parts), settings.grid, symmetric);
            int corners = corners(shapes);
            if (corners <= room) {
                return new Result(new Draft(shapes, List.of()), symmetric, small, 0);
            }
            int before = simplifier.size();
            target = (int) Math.min(before - 1, before * 0.98 * room / corners);
            simplifier.simplify(Math.max(target, 1), TOLERANCE);
            if (simplifier.size() == before) { // nothing more to simplify: only the largest parts fit
                return largestParts(now, parts, settings.grid, symmetric, room, small);
            }
        }
    }

    private static Result largestParts(Mesh mesh, List<List<int[]>> parts, DraftGrid grid, boolean symmetric,
            int room, int small) {
        int low = 0, high = parts.size();
        while (low < high) {
            int mid = (low + high + 1) / 2;
            if (corners(shapes(mesh, flat(parts.subList(0, mid)), grid, symmetric)) <= room) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        List<Draft.Shape> shapes = shapes(mesh, flat(parts.subList(0, low)), grid, symmetric);
        return new Result(new Draft(shapes, List.of()), symmetric, small, parts.size() - low);
    }

    private static int corners(Collection<Draft.Shape> shapes) {
        return shapes.stream().mapToInt(Draft.Shape::size).sum();
    }

    private static List<int[]> flat(List<List<int[]>> parts) {
        List<int[]> all = new ArrayList<>();
        parts.forEach(all::addAll);
        return all;
    }

    // ---- reading ----

    /** The mesh in blocks around the core, with vertices in the same place joined. */
    private static Mesh scaled(Hull3f hull, Settings settings) {
        List<Triangle3f> from = hull.getTriangles();
        double[] raw = new double[from.size() * 9];
        double[] lo = new double[3], hi = new double[3];
        Arrays.fill(lo, Double.POSITIVE_INFINITY);
        Arrays.fill(hi, Double.NEGATIVE_INFINITY);
        int n = 0;
        for (Triangle3f t : from) {
            for (Point3f p : new Point3f[] {t.getA(), t.getB(), t.getC()}) {
                double x = p.x, y = settings.zUp ? p.z : p.y, z = settings.zUp ? -p.y : p.z;
                for (int i = Math.floorMod(settings.turns, 4); i > 0; i--) {
                    double was = x;
                    x = z;
                    z = -was;
                }
                double[] at = {x, y, z};
                for (int k = 0; k < 3; k++) {
                    if (!Double.isFinite(at[k])) {
                        throw new IllegalArgumentException("The model has a vertex that is not a number.");
                    }
                    raw[n++] = at[k];
                    lo[k] = Math.min(lo[k], at[k]);
                    hi[k] = Math.max(hi[k], at[k]);
                }
            }
        }
        double longest = Math.max(hi[0] - lo[0], Math.max(hi[1] - lo[1], hi[2] - lo[2]));
        if (!(longest > 0)) {
            throw new IllegalArgumentException("The model has no size; there is nothing to draft.");
        }
        double scale = Math.max(1, Math.min(MAX_LONGEST_DIM, settings.longest)) / longest;
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (raw[i] - (lo[i % 3] + hi[i % 3]) / 2) * scale;
        }
        return welded(raw, from.size() > DENSE ? DENSE_WELD : WELD);
    }

    private static Mesh welded(double[] corners, double cell) {
        Map<List<Long>, Integer> index = new HashMap<>();
        double[] pos = new double[corners.length];
        int[] tris = new int[corners.length / 3];
        Set<List<Integer>> seen = new HashSet<>();
        int vertices = 0, used = 0;
        for (int t = 0; t < tris.length; t += 3) {
            int[] v = new int[3];
            for (int k = 0; k < 3; k++) {
                int o = (t + k) * 3;
                List<Long> key = List.of(Math.round(corners[o] / cell), Math.round(corners[o + 1] / cell),
                        Math.round(corners[o + 2] / cell));
                Integer at = index.get(key);
                if (at == null) {
                    at = vertices++;
                    index.put(key, at);
                    System.arraycopy(corners, o, pos, at * 3, 3);
                }
                v[k] = at;
            }
            // Some files have every face twice, once per side.
            if (v[0] != v[1] && v[1] != v[2] && v[2] != v[0] && seen.add(sorted(v))) {
                System.arraycopy(v, 0, tris, used, 3);
                used += 3;
            }
        }
        return new Mesh(Arrays.copyOf(pos, vertices * 3), Arrays.copyOf(tris, used));
    }

    private static List<Integer> sorted(int[] v) {
        List<Integer> s = new ArrayList<>(v.length);
        for (int i : v) {
            s.add(i);
        }
        Collections.sort(s);
        return s;
    }

    // ---- symmetry ----

    /** Whether every vertex has one across x = 0, and there is as much surface on both sides. */
    private static boolean isSymmetric(Mesh mesh) {
        Map<List<Long>, List<Integer>> cells = new HashMap<>();
        int n = mesh.pos.length / 3;
        for (int v = 0; v < n; v++) {
            cells.computeIfAbsent(cell(mesh.at(v), 0, 0, 0), k -> new ArrayList<>()).add(v);
        }
        for (int v = 0; v < n; v++) {
            double[] p = mesh.at(v);
            p[0] = -p[0];
            if (!hasVertexAt(mesh, cells, p)) {
                return false;
            }
        }
        double[] side = new double[2], up = new double[2], along = new double[2];
        double total = 0;
        for (int t = 0; t < mesh.tris.length; t += 3) {
            double[] a = mesh.at(mesh.tris[t]), b = mesh.at(mesh.tris[t + 1]), c = mesh.at(mesh.tris[t + 2]);
            double x = (a[0] + b[0] + c[0]) / 3;
            double[] normal = cross(a, b, c);
            double area = length(normal) / 2;
            total += area;
            if (Math.min(a[0], Math.min(b[0], c[0])) < -ON_PLANE && Math.max(a[0], Math.max(b[0], c[0])) > ON_PLANE) {
                continue; // across the middle; only its cut would tell
            }
            int s = x < 0 ? 0 : 1;
            side[s] += area;
            up[s] += area * (a[1] + b[1] + c[1]) / 3;
            along[s] += area * (a[2] + b[2] + c[2]) / 3;
        }
        double slack = total * 0.002;
        return Math.abs(side[0] - side[1]) <= slack && Math.abs(up[0] - up[1]) <= slack * 10
                && Math.abs(along[0] - along[1]) <= slack * 10;
    }

    private static boolean hasVertexAt(Mesh mesh, Map<List<Long>, List<Integer>> cells, double[] p) {
        for (int i = 0; i < 27; i++) {
            for (int v : cells.getOrDefault(cell(p, i % 3 - 1, i / 3 % 3 - 1, i / 9 - 1), List.of())) {
                double[] q = mesh.at(v);
                if (Math.hypot(Math.hypot(p[0] - q[0], p[1] - q[1]), p[2] - q[2]) <= SYMMETRY_TOLERANCE) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<Long> cell(double[] p, int dx, int dy, int dz) {
        return List.of((long) Math.floor(p[0] / SYMMETRY_TOLERANCE) + dx,
                (long) Math.floor(p[1] / SYMMETRY_TOLERANCE) + dy, (long) Math.floor(p[2] / SYMMETRY_TOLERANCE) + dz);
    }

    /** What is on the side of x &gt;= 0, with the triangles across the middle cut there. */
    private static Mesh half(Mesh mesh) {
        double[] pos = mesh.pos.clone();
        for (int i = 0; i < pos.length; i += 3) {
            if (Math.abs(pos[i]) < ON_PLANE) {
                pos[i] = 0;
            }
        }
        List<double[]> added = new ArrayList<>();
        Map<Long, Integer> cuts = new HashMap<>();
        int n = pos.length / 3;
        List<int[]> tris = new ArrayList<>();
        for (int t = 0; t < mesh.tris.length; t += 3) {
            List<Integer> kept = new ArrayList<>();
            boolean beside = false;
            for (int k = 0; k < 3; k++) {
                int a = mesh.tris[t + k], b = mesh.tris[t + (k + 1) % 3];
                double xa = pos[a * 3], xb = pos[b * 3];
                if (xa >= 0) {
                    kept.add(a);
                    beside |= xa > 0;
                }
                if (xa < 0 && xb > 0 || xa > 0 && xb < 0) {
                    kept.add(cuts.computeIfAbsent((long) Math.min(a, b) << 32 | Math.max(a, b), e -> {
                        double f = xa / (xa - xb);
                        added.add(new double[] {0, pos[a * 3 + 1] + f * (pos[b * 3 + 1] - pos[a * 3 + 1]),
                            pos[a * 3 + 2] + f * (pos[b * 3 + 2] - pos[a * 3 + 2])});
                        return n + added.size() - 1;
                    }));
                }
            }
            if (beside || kept.size() == 3) { // three in the middle: a wall there
                for (int k = 2; k < kept.size(); k++) {
                    tris.add(new int[] {kept.get(0), kept.get(k - 1), kept.get(k)});
                }
            }
        }
        double[] all = Arrays.copyOf(pos, pos.length + added.size() * 3);
        for (int i = 0; i < added.size(); i++) {
            System.arraycopy(added.get(i), 0, all, pos.length + i * 3, 3);
        }
        int[] flat = new int[tris.size() * 3];
        for (int i = 0; i < flat.length; i++) {
            flat[i] = tris.get(i / 3)[i % 3];
        }
        return new Mesh(all, flat);
    }

    // ---- parts ----

    /** The triangles by what hangs together, the largest part first. */
    private static List<List<int[]>> parts(Mesh mesh, List<int[]> tris) {
        Map<Integer, Integer> parent = new HashMap<>();
        for (int[] t : tris) {
            int root = root(parent, t[0]);
            parent.put(root(parent, t[1]), root);
            parent.put(root(parent, t[2]), root(parent, t[0]));
        }
        Map<Integer, List<int[]>> parts = new LinkedHashMap<>();
        for (int[] t : tris) {
            parts.computeIfAbsent(root(parent, t[0]), k -> new ArrayList<>()).add(t);
        }
        Map<List<int[]>, Double> extents = new IdentityHashMap<>();
        parts.values().forEach(p -> extents.put(p, extent(mesh, p)));
        List<List<int[]>> sorted = new ArrayList<>(parts.values());
        sorted.sort(Comparator.comparingDouble(p -> -extents.get(p)));
        return sorted;
    }

    private static int root(Map<Integer, Integer> parent, int v) {
        int root = v;
        while (parent.getOrDefault(root, root) != root) {
            root = parent.get(root);
        }
        while (v != root) {
            int next = parent.getOrDefault(v, v);
            parent.put(v, root);
            v = next;
        }
        return root;
    }

    /** The part's longest side. */
    private static double extent(Mesh mesh, List<int[]> part) {
        double[] lo = mesh.at(part.get(0)[0]), hi = lo.clone();
        for (int[] t : part) {
            for (int v : t) {
                for (int k = 0; k < 3; k++) {
                    lo[k] = Math.min(lo[k], mesh.pos[v * 3 + k]);
                    hi[k] = Math.max(hi[k], mesh.pos[v * 3 + k]);
                }
            }
        }
        return Math.max(hi[0] - lo[0], Math.max(hi[1] - lo[1], hi[2] - lo[2]));
    }

    // ---- polygons ----

    /** The triangles as polygons on the grid, those of the mirrored side included. */
    private static List<Draft.Shape> shapes(Mesh mesh, List<int[]> tris, DraftGrid grid, boolean mirrored) {
        List<Polygon> polygons = join(mesh, tris);
        straighten(mesh, polygons);
        Map<Set<List<Integer>>, Draft.Shape> shapes = new LinkedHashMap<>();
        for (Polygon p : polygons) {
            List<int[]> corners = snapped(mesh, p.corners, grid);
            if (PolygonFill.isFillable(corners)) {
                add(shapes, corners, grid, mirrored);
            } else if (p.tris.size() > 1) {
                for (int[] t : p.tris) {
                    List<int[]> single = snapped(mesh, List.of(t[0], t[1], t[2]), grid);
                    if (PolygonFill.isFillable(single)) {
                        add(shapes, single, grid, mirrored);
                    }
                }
            }
        }
        return new ArrayList<>(shapes.values());
    }

    private static void add(Map<Set<List<Integer>>, Draft.Shape> shapes, List<int[]> corners, DraftGrid grid,
            boolean mirrored) {
        put(shapes, corners);
        if (mirrored) {
            List<int[]> other = new ArrayList<>();
            for (int[] c : corners) {
                other.add(0, new int[] {2 * grid.origin() - c[0], c[1], c[2]});
            }
            put(shapes, other);
        }
    }

    /** Adds the polygon unless there is one with the same corners. */
    private static void put(Map<Set<List<Integer>>, Draft.Shape> shapes, List<int[]> corners) {
        Set<List<Integer>> key = new HashSet<>();
        int[] flat = new int[corners.size() * 3];
        for (int i = 0; i < corners.size(); i++) {
            int[] c = corners.get(i);
            key.add(List.of(c[0], c[1], c[2]));
            System.arraycopy(c, 0, flat, i * 3, 3);
        }
        shapes.putIfAbsent(key, new Draft.Shape(flat, (short) 0));
    }

    /** The corners on the grid, without those that fall together. */
    private static List<int[]> snapped(Mesh mesh, List<Integer> corners, DraftGrid grid) {
        List<int[]> out = new ArrayList<>();
        for (int v : corners) {
            int[] c = {grid.snap(mesh.pos[v * 3]), grid.snap(mesh.pos[v * 3 + 1]), grid.snap(mesh.pos[v * 3 + 2])};
            if (out.isEmpty() || !Arrays.equals(c, out.get(out.size() - 1))) {
                out.add(c);
            }
        }
        while (out.size() > 1 && Arrays.equals(out.get(0), out.get(out.size() - 1))) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    /** A polygon that grows by one triangle after the other. */
    private static final class Polygon {
        private final List<Integer> corners = new ArrayList<>();
        private final List<int[]> tris = new ArrayList<>();
    }

    /** Joins triangles that lie in one plane, the largest first, to polygons without holes. */
    private static List<Polygon> join(Mesh mesh, List<int[]> tris) {
        Map<Long, List<Integer>> beside = new HashMap<>();
        double[][] normals = new double[tris.size()][];
        double[] areas = new double[tris.size()];
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < tris.size(); i++) {
            int[] t = tris.get(i);
            normals[i] = cross(mesh.at(t[0]), mesh.at(t[1]), mesh.at(t[2]));
            areas[i] = length(normals[i]);
            for (int k = 0; k < 3; k++) {
                normals[i][k] /= Math.max(areas[i], 1e-300);
                beside.computeIfAbsent(edge(t[k], t[(k + 1) % 3]), e -> new ArrayList<>()).add(i);
            }
            order.add(i);
        }
        order.sort(Comparator.comparingDouble(i -> -areas[i]));
        boolean[] taken = new boolean[tris.size()];
        List<Polygon> out = new ArrayList<>();
        for (int seed : order) {
            if (taken[seed]) {
                continue;
            }
            taken[seed] = true;
            Polygon p = new Polygon();
            int[] s = tris.get(seed);
            p.tris.add(s);
            p.corners.addAll(List.of(s[0], s[1], s[2]));
            double[] normal = normals[seed], at = mesh.at(s[0]);
            for (int i = 0, passed = 0; passed < p.corners.size(); passed++, i++) {
                int a = p.corners.get(i % p.corners.size()), b = p.corners.get((i + 1) % p.corners.size());
                List<Integer> both = beside.get(edge(a, b));
                if (both == null || both.size() != 2) {
                    continue;
                }
                int t = taken[both.get(0)] ? both.get(1) : both.get(0);
                if (taken[t]) {
                    continue;
                }
                int c = Arrays.stream(tris.get(t)).filter(v -> v != a && v != b).findFirst().orElseThrow();
                // Its edge runs the other way round there, unless the file has the triangle inside out.
                double facing = dot(normal, normals[t]) * (runs(tris.get(t), a, b) ? -1 : 1);
                double off = 0;
                for (int k = 0; k < 3; k++) {
                    off += normal[k] * (mesh.pos[c * 3 + k] - at[k]);
                }
                boolean sliver = areas[t] < 1e-6;
                if (Math.abs(off) > FLATNESS || !sliver && facing < SAME_FACING || !grow(p, a, b, c)) {
                    continue;
                }
                taken[t] = true;
                p.tris.add(tris.get(t));
                passed = -1;
            }
            out.add(p);
        }
        return out;
    }

    /** Whether the triangle has a right before b. */
    private static boolean runs(int[] t, int a, int b) {
        return t[0] == a && t[1] == b || t[1] == a && t[2] == b || t[2] == a && t[0] == b;
    }

    /** Adds triangle a-b-c on the polygon's edge a-b; false if it would touch itself then or have too many corners. */
    private static boolean grow(Polygon p, int a, int b, int c) {
        List<Integer> v = p.corners;
        int n = v.size(), i = -1;
        for (int k = 0; k < n; k++) {
            if (v.get(k) == a && v.get((k + 1) % n) == b) {
                i = k;
            }
        }
        int at = v.indexOf(c);
        if (at < 0) {
            if (n >= Draft.MAX_POLYGON) {
                return false;
            }
            v.add(i + 1, c);
            return true;
        }
        if (n > 3 && at == (i + 2) % n) {
            v.remove((Integer) b); // enclosed now
            return true;
        }
        if (n > 3 && at == Math.floorMod(i - 1, n)) {
            v.remove((Integer) a);
            return true;
        }
        return false;
    }

    /** Takes out corners halfway along an edge, where all polygons there run straight on. */
    private static void straighten(Mesh mesh, List<Polygon> polygons) {
        Map<Integer, List<Polygon>> at = new HashMap<>();
        for (Polygon p : polygons) {
            for (int v : p.corners) {
                at.computeIfAbsent(v, k -> new ArrayList<>()).add(p);
            }
        }
        for (int v : new TreeSet<>(at.keySet())) {
            Set<Integer> ends = new HashSet<>();
            boolean spare = true;
            for (Polygon p : at.get(v)) {
                int i = p.corners.indexOf(v), n = p.corners.size();
                spare &= n > 3;
                ends.add(p.corners.get((i + 1) % n));
                ends.add(p.corners.get((i + n - 1) % n));
            }
            if (!spare || ends.size() != 2) {
                continue;
            }
            List<Integer> e = List.copyOf(ends);
            double[] a = mesh.at(e.get(0)), b = mesh.at(e.get(1));
            double[] across = cross(a, mesh.at(v), b);
            double base = Math.hypot(Math.hypot(a[0] - b[0], a[1] - b[1]), a[2] - b[2]);
            if (base > 0 && length(across) / base <= FLATNESS / 2) {
                for (Polygon p : at.get(v)) {
                    p.corners.remove((Integer) v);
                }
            }
        }
    }

    private static long edge(int a, int b) {
        return (long) Math.min(a, b) << 32 | Math.max(a, b);
    }

    private static double[] cross(double[] a, double[] b, double[] c) {
        double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        double vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        return new double[] {uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double length(double[] v) {
        return Math.sqrt(dot(v, v));
    }
}
