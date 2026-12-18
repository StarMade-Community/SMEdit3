package smc.smedit.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import smc.smedit.logic.GridLogic;
import smc.smedit.ship.data.Block;

class UndoBufferTest {

    private static Block block(short id, int ori, short hp, boolean active, byte extra) {
        Block b = new Block(id);
        b.setOrientation((short) ori);
        b.setHitPoints(hp);
        b.setActive(active);
        b.setExtra(extra);
        return b;
    }

    private static void assertSameState(Block want, Block got) {
        assertNotNull(got);
        assertEquals(want.getBlockID(), got.getBlockID());
        assertEquals(want.getOrientation(), got.getOrientation());
        assertEquals(want.getStoredHitPoints(), got.getStoredHitPoints());
        assertEquals(want.isActive(), got.isActive());
        assertEquals(want.getExtra(), got.getExtra());
    }

    @Test
    void snapshotsKeepEveryBlocksState() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        Block a = block((short) 5, 3, (short) 42, true, (byte) 7);
        Block b = block((short) 2, 0, (short) -1, false, (byte) 0);
        grid.set(-3, 0, 17, a);
        grid.set(1, -2, 0, b);

        SparseMatrix<Block> back = GridLogic.fromBytes(GridLogic.toBytes(grid));
        assertEquals(2, back.size());
        assertSameState(a, back.get(-3, 0, 17));
        assertSameState(b, back.get(1, -2, 0));
    }

    @Test
    void clipboardXmlKeepsEveryBlocksState() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        Block a = block((short) 5, 3, (short) 42, false, (byte) 7);
        grid.set(0, 0, 0, a);
        assertSameState(a, GridLogic.fromString(GridLogic.toString(grid)).get(0, 0, 0));
    }

    @Test
    void largeGridsCanBeUndone() {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        for (int x = 0; x < 30; x++) {
            for (int y = 0; y < 30; y++) {
                for (int z = 0; z < 30; z++) {
                    grid.set(x, y, z, new Block((short) 5));
                }
            }
        }
        assertTrue(grid.size() > 10_000, "bigger than the old snapshot cap");
        UndoBuffer undo = new UndoBuffer();
        undo.checkpoint(grid);
        assertTrue(undo.canUndo());
        grid.set(0, 0, 0, null);

        SparseMatrix<Block> restored = undo.undo(grid);
        assertNotNull(restored);
        assertEquals(27_000, restored.size());
        assertNotNull(restored.get(0, 0, 0));
        assertFalse(undo.canUndo());
    }
}
