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
 * <p>When {@code hollow} is set (the default for StarMade ships), a voxel whose
 * six face-neighbours are all occupied is skipped, leaving only the outer shell
 * — the same interior-culling the original binvox importer did, centralized
 * here. Combined with {@link MeshVoxelizer}'s solid fill this yields a clean,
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
     * are never hollowed away and don't count as covering their neighbours, since a partial block leaves
     * the cube behind it visible.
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
                        out.set(x, y, z, s);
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
     * The full-cube cells within {@code depth} face-steps of the surface: layer 1 is every cube with a
     * face open to air (or a shaped block), each next layer the cubes touching the one before.
     */
    private static BitSet shell(VoxelGrid grid, Map<Integer, Block> shaped, int depth) {
        BitSet keep = new BitSet(grid.cellCount());
        IntList layer = new IntList();
        for (int x = 0; x < grid.getSizeX(); x++) {
            for (int y = 0; y < grid.getSizeY(); y++) {
                for (int z = 0; z < grid.getSizeZ(); z++) {
                    int i = grid.index(x, y, z);
                    if (grid.isSet(x, y, z) && !shaped.containsKey(i) && !surrounded(grid, shaped, x, y, z)) {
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
        return keep;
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

    /** True only when all six face-neighbours exist and are full cubes. */
    private static boolean surrounded(VoxelGrid grid, Map<Integer, Block> shaped, int x, int y, int z) {
        return neighbour(grid, shaped, x - 1, y, z)
                && neighbour(grid, shaped, x + 1, y, z)
                && neighbour(grid, shaped, x, y - 1, z)
                && neighbour(grid, shaped, x, y + 1, z)
                && neighbour(grid, shaped, x, y, z - 1)
                && neighbour(grid, shaped, x, y, z + 1);
    }

    /** A full cube occupies this neighbour. */
    private static boolean neighbour(VoxelGrid grid, Map<Integer, Block> shaped, int x, int y, int z) {
        return grid.inBounds(x, y, z) && grid.isSet(x, y, z) && !shaped.containsKey(grid.index(x, y, z));
    }
}
