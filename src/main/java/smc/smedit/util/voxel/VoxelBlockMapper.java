/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.util.voxel;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Map;

import smc.smedit.data.SparseMatrix;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;

/**
 * Turns a {@link VoxelGrid} into placed {@link Block}s.
 *
 * <p>When {@code hollow} is set (the default for StarMade ships), only voxels that
 * face air connected to the outside are kept, leaving just the outer shell;
 * enclosed pockets don't count, so they leave no internal walls. Combined with {@link MeshVoxelizer}'s solid fill this yields a clean,
 * watertight one-block-thick hull.
 *
 * @author SMEdit3
 **/
public final class VoxelBlockMapper {

    private VoxelBlockMapper() {
    }

    public static SparseMatrix<Block> toBlocks(VoxelGrid grid, boolean hollow, IPluginCallback cb) {
        return toBlocks(grid, hollow ? 1 : 0, Collections.emptyMap(), cb);
    }

    /** As {@link #toBlocks(VoxelGrid, int, Map, IPluginCallback)} with a one-block shell, or solid. */
    public static SparseMatrix<Block> toBlocks(VoxelGrid grid, boolean hollow,
            Map<Integer, Block> shaped, IPluginCallback cb) {
        return toBlocks(grid, hollow ? 1 : 0, shaped, cb);
    }

    /**
     * Maps the grid to blocks, keeping only a shell {@code shell} blocks thick ({@code 0} keeps it solid).
     * Cells in {@code shaped} (keyed by {@link VoxelGrid#index}) are placed as those blocks. Shaped cells
     * that can see outside are kept and don't count as covering their neighbours, since a partial block
     * leaves the cube behind it visible; buried ones are hollowed away with the interior.
     */
    public static SparseMatrix<Block> toBlocks(VoxelGrid grid, int shell,
            Map<Integer, Block> shaped, IPluginCallback cb) {
        BitSet keep = shell > 0 ? shell(grid, shaped, shell) : null;
        SparseMatrix<Block> out = new SparseMatrix<>();
        cb.setStatus("Mapping voxels to blocks");
        cb.startTask(grid.getSizeX());
        for (int x = 0; x < grid.getSizeX(); x++) {
            cb.workTask(1);
            for (int y = 0; y < grid.getSizeY(); y++) {
                for (int z = 0; z < grid.getSizeZ(); z++) {
                    if (!grid.isSet(x, y, z)) {
                        continue;
                    }
                    int i = grid.index(x, y, z);
                    Block s = shaped.get(i);
                    if (s != null) {
                        if (keep == null || keep.get(i)) {
                            out.set(x, y, z, s);
                        }
                        continue;
                    }
                    if (keep != null && !keep.get(i)) {
                        continue;
                    }
                    out.set(x, y, z, new Block(grid.getColor(x, y, z)));
                }
            }
            if (cb.isPleaseCancel()) {
                break;
            }
        }
        cb.endTask();
        return out;
    }

    /**
     * The cells within {@code depth} face-steps of the <em>outside</em>: layer 1 is every full cube with a
     * face open to exterior air (empty space connected to the grid border) or to an exposed shaped block,
     * each next layer the cubes touching the one before. Shaped blocks are exposed when they touch exterior
     * air or another exposed shaped block; those are set in the result too. Enclosed air pockets and buried
     * shaped blocks (left inside the volume by overlapping or non-manifold geometry) don't count as surface,
     * so they no longer leave internal walls behind.
     */
    private static BitSet shell(VoxelGrid grid, Map<Integer, Block> shaped, int depth) {
        BitSet open = exterior(grid, shaped);
        BitSet keep = new BitSet(grid.cellCount());
        IntList layer = new IntList();
        for (int x = 0; x < grid.getSizeX(); x++) {
            for (int y = 0; y < grid.getSizeY(); y++) {
                for (int z = 0; z < grid.getSizeZ(); z++) {
                    int i = grid.index(x, y, z);
                    if (grid.isSet(x, y, z) && !shaped.containsKey(i) && exposed(grid, open, x, y, z)) {
                        keep.set(i);
                        layer.add(x, y, z);
                    }
                }
            }
        }
        for (int d = 2; d <= depth && layer.size > 0; d++) {
            IntList next = new IntList();
            for (int k = 0; k < layer.size; k += 3) {
                int x = layer.data[k], y = layer.data[k + 1], z = layer.data[k + 2];
                for (int[] o : FACES) {
                    int nx = x + o[0], ny = y + o[1], nz = z + o[2];
                    if (neighbour(grid, shaped, nx, ny, nz)) {
                        int ni = grid.index(nx, ny, nz);
                        if (!keep.get(ni)) {
                            keep.set(ni);
                            next.add(nx, ny, nz);
                        }
                    }
                }
            }
            layer = next;
        }
        // Exposed shaped blocks survive the hollowing; buried ones are dropped with the interior.
        for (Integer i : shaped.keySet()) {
            if (open.get(i)) {
                keep.set(i);
            }
        }
        return keep;
    }

    /**
     * Cells that can see out: empty cells flood-filled (6-connected) from the grid border, then shaped cells
     * touching that air, then shaped cells touching those. The flood never passes from a shaped cell back
     * into empty space, so a cavity behind a sloped hull block stays interior.
     */
    private static BitSet exterior(VoxelGrid grid, Map<Integer, Block> shaped) {
        int sx = grid.getSizeX(), sy = grid.getSizeY(), sz = grid.getSizeZ();
        BitSet open = new BitSet(grid.cellCount());
        IntList stack = new IntList();
        for (int x = 0; x < sx; x++) {
            for (int y = 0; y < sy; y++) {
                for (int z = 0; z < sz; z++) {
                    boolean border = x == 0 || y == 0 || z == 0 || x == sx - 1 || y == sy - 1 || z == sz - 1;
                    if (border && !grid.isSet(x, y, z)) {
                        open.set(grid.index(x, y, z));
                        stack.add(x, y, z);
                    }
                }
            }
        }
        flood(grid, open, stack, false, shaped);
        // Shaped cells on the border, or touching exterior air, are exposed; spread through adjacent shaped cells.
        for (Integer i : shaped.keySet()) {
            int x = i / (sy * sz), y = (i / sz) % sy, z = i % sz;
            if (grid.isSet(x, y, z) && exposed(grid, open, x, y, z)) {
                open.set(i);
                stack.add(x, y, z);
            }
        }
        flood(grid, open, stack, true, shaped);
        return open;
    }

    /** Pops cells off {@code stack}, marking unvisited face-neighbours that are empty (or shaped) as open. */
    private static void flood(VoxelGrid grid, BitSet open, IntList stack, boolean throughShaped,
            Map<Integer, Block> shaped) {
        while (stack.size > 0) {
            int z = stack.data[--stack.size], y = stack.data[--stack.size], x = stack.data[--stack.size];
            for (int[] o : FACES) {
                int nx = x + o[0], ny = y + o[1], nz = z + o[2];
                if (!grid.inBounds(nx, ny, nz)) {
                    continue;
                }
                int ni = grid.index(nx, ny, nz);
                if (open.get(ni)) {
                    continue;
                }
                boolean pass = throughShaped
                        ? grid.isSet(nx, ny, nz) && shaped.containsKey(ni)
                        : !grid.isSet(nx, ny, nz);
                if (pass) {
                    open.set(ni);
                    stack.add(nx, ny, nz);
                }
            }
        }
    }

    /** A face of this cell is out of bounds or touches an open (exterior or exposed-shaped) cell. */
    private static boolean exposed(VoxelGrid grid, BitSet open, int x, int y, int z) {
        for (int[] o : FACES) {
            int nx = x + o[0], ny = y + o[1], nz = z + o[2];
            if (!grid.inBounds(nx, ny, nz) || open.get(grid.index(nx, ny, nz))) {
                return true;
            }
        }
        return false;
    }

    private static final int[][] FACES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** Growable list of packed x,y,z triples. */
    private static final class IntList {
        int[] data = new int[3 * 1024];
        int size;

        void add(int x, int y, int z) {
            if (size + 3 > data.length) {
                data = Arrays.copyOf(data, data.length * 2);
            }
            data[size++] = x;
            data[size++] = y;
            data[size++] = z;
        }
    }

    /** A full cube occupies this neighbour. */
    private static boolean neighbour(VoxelGrid grid, Map<Integer, Block> shaped, int x, int y, int z) {
        return grid.inBounds(x, y, z) && grid.isSet(x, y, z) && !shaped.containsKey(grid.index(x, y, z));
    }
}
