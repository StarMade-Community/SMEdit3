/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License").
 **/
package smc.smedit.util.voxel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.util.voxel.ShapeTemplates.Template;

/**
 * Refines a conservative {@link MeshVoxelizer} grid with shaped blocks. For each
 * surface cell it samples which of its 4x4x4 sub-points lie inside the mesh,
 * then picks whichever of cube / empty / {@link ShapeTemplates#ALL} matches best
 * (fewest differing sub-points). Wedges, corners, tetras, heptas and slabs thus
 * follow the model's slopes instead of a staircase.
 *
 * <p>Inside/outside comes from ray parity along +X, so it needs a closed mesh.
 * Any block row where a ray crosses the surface an odd number of times is left
 * as plain cubes (the conservative result).
 *
 * @author SMEdit3
 **/
public final class ShapeRefiner {

    /** Maps a cube id + template to the matching shaped block id, or 0 when that block has no such shape. */
    public interface VariantLookup {
        short variant(short cubeId, Template t);
    }

    private static final Logger log = Logger.getLogger(ShapeRefiner.class.getName());
    private static final int N = ShapeTemplates.N;
    /** A shape must beat the cube by more than this many sub-points to be used. */
    static final int SHAPE_BIAS = 2;
    /**
     * A cell may be emptied only next to a neighbour with at least this many
     * inside sub-points. Plates thinner than the sample spacing sample as all
     * empty, so their cells keep each other.
     */
    static final int SUPPORT_FILL = 1;

    private ShapeRefiner() {
    }

    /**
     * Refines {@code grid} in place: cells that are best left empty are cleared,
     * and the returned map (keyed by {@link VoxelGrid#index}) holds the shaped
     * blocks to place. Pass the result to
     * {@link VoxelBlockMapper#toBlocks(VoxelGrid, boolean, Map, IPluginCallback)}.
     *
     * @param tris the mesh in {@code grid}'s voxel space, from {@link MeshVoxelizer#toVoxelSpace}
     */
    public static Map<Integer, Block> refine(VoxelGrid grid, double[] tris, VariantLookup variants,
            IPluginCallback cb) {
        Map<Integer, Long> masks = sample(grid, tris, cb);
        int sy = grid.getSizeY();
        int sz = grid.getSizeZ();
        Map<Integer, Block> shaped = new HashMap<>();
        List<int[]> emptied = new ArrayList<>();
        cb.setStatus("Fitting block shapes");
        for (Map.Entry<Integer, Long> e : masks.entrySet()) {
            int idx = e.getKey();
            long m = e.getValue();
            int x = idx / (sy * sz);
            int y = (idx / sz) % sy;
            int z = idx % sz;
            int fill = Long.bitCount(m);
            int bestCost = N * N * N - fill; // cube
            boolean empty = false;
            if (supported(grid, masks, x, y, z)) {
                if (fill < bestCost) {
                    bestCost = fill;
                    empty = true;
                }
            } else if (fill == 0) {
                continue; // sub-sample-thin feature: keep the conservative cube
            }
            short cube = grid.getColor(x, y, z);
            Template best = null;
            short bestId = 0;
            for (Template t : ShapeTemplates.ALL) {
                int cost = Long.bitCount(m ^ t.mask) + SHAPE_BIAS;
                if (cost < bestCost) {
                    short v = variants.variant(cube, t);
                    if (v > 0) {
                        bestCost = cost;
                        best = t;
                        bestId = v;
                        empty = false;
                    }
                }
            }
            if (best != null) {
                Block b = new Block(bestId);
                b.setOrientation((short) best.orientation);
                shaped.put(idx, b);
            } else if (empty) {
                emptied.add(new int[] {x, y, z});
            }
        }
        for (int[] p : emptied) {
            grid.clear(p[0], p[1], p[2]);
        }
        log.log(Level.INFO, "Shape refinement: {0} shaped, {1} emptied of {2} surface cells",
                new Object[] {shaped.size(), emptied.size(), masks.size()});
        return shaped;
    }

    /** Some face-neighbour holds real volume, so emptying this cell won't punch a hole in a thin plate. */
    private static boolean supported(VoxelGrid grid, Map<Integer, Long> masks, int x, int y, int z) {
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] d : dirs) {
            int nx = x + d[0], ny = y + d[1], nz = z + d[2];
            if (!grid.inBounds(nx, ny, nz) || !grid.isSet(nx, ny, nz)) {
                continue;
            }
            Long nm = masks.get(grid.index(nx, ny, nz));
            if (nm == null || Long.bitCount(nm) >= SUPPORT_FILL) {
                return true; // absent = full interior cell (or an unrefined row)
            }
        }
        return false;
    }

    /**
     * Sub-point occupancy of every occupied, not-completely-full cell in rows
     * where parity was consistent. Full cells and unreliable rows are omitted.
     */
    // ponytail: boxed HashMap of surface cells; switch to a primitive long map if huge imports run short of heap.
    static Map<Integer, Long> sample(VoxelGrid grid, double[] tris, IPluginCallback cb) {
        int sx = grid.getSizeX();
        int sy = grid.getSizeY();
        int sz = grid.getSizeZ();
        int[][] rows = bucketByRow(tris, sy, sz);
        Map<Integer, Long> masks = new HashMap<>();
        long[] row = new long[sx];
        double[] hits = new double[16];
        int unreliable = 0;
        cb.setStatus("Sampling shape detail");
        cb.startTask(sy);
        for (int y = 0; y < sy; y++) {
            cb.workTask(1);
            for (int z = 0; z < sz; z++) {
                int[] bucket = rows[y * sz + z];
                if (bucket == null) {
                    continue;
                }
                java.util.Arrays.fill(row, 0L);
                boolean reliable = true;
                for (int j = 0; j < N && reliable; j++) {
                    double py = y + 0.5 + ShapeTemplates.sample(1, j);
                    for (int k = 0; k < N && reliable; k++) {
                        double pz = z + 0.5 + ShapeTemplates.sample(2, k);
                        int n = 0;
                        for (int t : bucket) {
                            double hx = hitX(tris, t * 9, py, pz);
                            if (!Double.isNaN(hx)) {
                                if (n == hits.length) {
                                    hits = java.util.Arrays.copyOf(hits, n * 2);
                                }
                                hits[n++] = hx;
                            }
                        }
                        if ((n & 1) != 0) {
                            reliable = false; // open mesh along this ray
                            break;
                        }
                        java.util.Arrays.sort(hits, 0, n);
                        for (int h = 0; h < n; h += 2) {
                            fillSpan(row, hits[h], hits[h + 1], j, k);
                        }
                    }
                }
                if (!reliable) {
                    unreliable++;
                    continue;
                }
                for (int x = 0; x < sx; x++) {
                    if (grid.isSet(x, y, z) && row[x] != ShapeTemplates.FULL) {
                        masks.put(grid.index(x, y, z), row[x]);
                    }
                }
            }
            if (cb.isPleaseCancel()) {
                break;
            }
        }
        cb.endTask();
        if (unreliable > 0) {
            log.log(Level.INFO, "{0} block rows crossed an open mesh; left as cubes", unreliable);
        }
        return masks;
    }

    /** Sets the sub-point bits whose x lies strictly inside (x0, x1). */
    private static void fillSpan(long[] row, double x0, double x1, int j, int k) {
        int from = Math.max(0, (int) Math.floor(x0));
        int to = Math.min(row.length - 1, (int) Math.floor(x1));
        for (int x = from; x <= to; x++) {
            for (int i = 0; i < N; i++) {
                double px = x + 0.5 + ShapeTemplates.sample(0, i);
                if (px > x0 && px < x1) {
                    row[x] |= ShapeTemplates.bit(i, j, k);
                }
            }
        }
    }

    /** X where the line through (py,pz) parallel to X crosses triangle {@code o}, or NaN. */
    private static double hitX(double[] v, int o, double py, double pz) {
        double ay = v[o + 1] - py, az = v[o + 2] - pz;
        double by = v[o + 4] - py, bz = v[o + 5] - pz;
        double cy = v[o + 7] - py, cz = v[o + 8] - pz;
        double w0 = by * cz - bz * cy; // weight of a
        double w1 = cy * az - cz * ay; // weight of b
        double w2 = ay * bz - az * by; // weight of c
        boolean pos = w0 >= 0 && w1 >= 0 && w2 >= 0;
        boolean neg = w0 <= 0 && w1 <= 0 && w2 <= 0;
        double sum = w0 + w1 + w2;
        if ((!pos && !neg) || sum == 0) {
            return Double.NaN;
        }
        return (w0 * v[o] + w1 * v[o + 3] + w2 * v[o + 6]) / sum;
    }

    /** Triangle indices per block row (y*sz + z) whose YZ bounds touch that row. */
    private static int[][] bucketByRow(double[] tris, int sy, int sz) {
        int count = tris.length / 9;
        int[] counts = new int[sy * sz];
        int[][] range = new int[count][];
        for (int t = 0; t < count; t++) {
            int o = t * 9;
            int y0 = clamp((int) Math.floor(Math.min(tris[o + 1], Math.min(tris[o + 4], tris[o + 7]))), sy);
            int y1 = clamp((int) Math.floor(Math.max(tris[o + 1], Math.max(tris[o + 4], tris[o + 7]))), sy);
            int z0 = clamp((int) Math.floor(Math.min(tris[o + 2], Math.min(tris[o + 5], tris[o + 8]))), sz);
            int z1 = clamp((int) Math.floor(Math.max(tris[o + 2], Math.max(tris[o + 5], tris[o + 8]))), sz);
            range[t] = new int[] {y0, y1, z0, z1};
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    counts[y * sz + z]++;
                }
            }
        }
        int[][] rows = new int[sy * sz][];
        int[] fill = new int[sy * sz];
        for (int t = 0; t < count; t++) {
            int[] r = range[t];
            for (int y = r[0]; y <= r[1]; y++) {
                for (int z = r[2]; z <= r[3]; z++) {
                    int i = y * sz + z;
                    if (rows[i] == null) {
                        rows[i] = new int[counts[i]];
                    }
                    rows[i][fill[i]++] = t;
                }
            }
        }
        return rows;
    }

    private static int clamp(int v, int size) {
        return v < 0 ? 0 : (v >= size ? size - 1 : v);
    }
}
