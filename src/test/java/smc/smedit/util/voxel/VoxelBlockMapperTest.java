package smc.smedit.util.voxel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;

class VoxelBlockMapperTest {

    private static IPluginCallback cb() {
        return new IPluginCallback() {
            @Override public void setStatus(String status) { }
            @Override public void startTask(int size) { }
            @Override public void workTask(int amnt) { }
            @Override public void endTask() { }
            @Override public boolean isPleaseCancel() { return false; }
            @Override public void setErrorTitle(String title) { }
            @Override public void setErrorDescription(String desc) { }
            @Override public void setError(Throwable t) { }
        };
    }

    private static VoxelGrid cube(int n) {
        VoxelGrid g = new VoxelGrid(n, n, n);
        for (int x = 0; x < n; x++) {
            for (int y = 0; y < n; y++) {
                for (int z = 0; z < n; z++) {
                    g.set(x, y, z, (short) 5);
                }
            }
        }
        return g;
    }

    private static int count(VoxelGrid g, int shell) {
        return VoxelBlockMapper.toBlocks(g, shell, Collections.emptyMap(), cb()).size();
    }

    @Test
    void shellThicknessPeelsLayers() {
        VoxelGrid g = cube(10);
        assertEquals(1000, count(g, 0), "solid keeps everything");
        assertEquals(1000 - 512, count(g, 1));
        assertEquals(1000 - 216, count(g, 2));
        assertEquals(1000 - 64, count(g, 3));
        assertEquals(1000, count(g, 5), "thicker than half the cube is solid");
    }

    @Test
    void booleanOverloadMatchesOneBlockShell() {
        VoxelGrid g = cube(6);
        assertEquals(count(g, 1), VoxelBlockMapper.toBlocks(g, true, cb()).size());
        SparseMatrix<Block> twoThick = VoxelBlockMapper.toBlocks(g, 2, Collections.emptyMap(), cb());
        assertNotNull(twoThick.get(1, 1, 1));
        assertNull(twoThick.get(2, 2, 2));
    }

    @Test
    void enclosedCavityLeavesNoInternalWalls() {
        // 10^3 solid with a sealed 2x2x2 air pocket in the middle (as overlapping parts leave behind).
        VoxelGrid g = cube(10);
        for (int x = 4; x < 6; x++) {
            for (int y = 4; y < 6; y++) {
                for (int z = 4; z < 6; z++) {
                    g.clear(x, y, z);
                }
            }
        }
        assertEquals(1000 - 512, count(g, 1), "only the outer skin survives");
    }

    @Test
    void buriedShapedBlockIsHollowedAway() {
        VoxelGrid g = cube(10);
        Map<Integer, Block> shaped = new HashMap<>();
        shaped.put(g.index(5, 5, 5), new Block((short) 7));
        shaped.put(g.index(0, 5, 5), new Block((short) 7)); // on the hull: kept, exposes the cube behind it
        SparseMatrix<Block> out = VoxelBlockMapper.toBlocks(g, 1, shaped, cb());
        assertNull(out.get(5, 5, 5), "buried shaped block removed");
        assertNull(out.get(4, 5, 5), "no wall around the buried shaped block");
        assertNotNull(out.get(0, 5, 5));
        assertNotNull(out.get(1, 5, 5));
    }
}
