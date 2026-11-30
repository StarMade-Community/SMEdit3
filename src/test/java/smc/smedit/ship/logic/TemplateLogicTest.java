package smc.smedit.ship.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

class TemplateLogicTest {

    @Test
    void roundTripsBlocksAndConnectionsRelativeToMinCorner() throws IOException {
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(10, 20, 30, block(5, 100, true, 7, 3));   // controller
        grid.set(12, 21, 30, block(1962, 40, false, 2, 0)); // controlled, inside
        grid.set(99, 99, 99, block(8, 50, false, 0, 0));   // controlled, outside the selection
        Logic logic = new Logic();
        TemplateLogic.connect(logic, s(10, 20, 30), s(12, 21, 30), (short) 1962);
        TemplateLogic.connect(logic, s(10, 20, 30), s(99, 99, 99), (short) 8);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TemplateLogic.write(grid, logic, Map.of(new Point3i(12, 21, 30), "Hi", new Point3i(99, 99, 99), "out"),
                new Point3i(10, 20, 30), new Point3i(12, 22, 31), baos);
        byte[] bytes = baos.toByteArray();

        // Wire layout the game's CopyArea.load expects: version, bounds, pieces,
        // connections (controlled -> [controllers]), then 6 empty sections.
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        assertEquals(8, buf.get());
        assertEquals(10, buf.getInt());
        buf.position(1 + 6 * 4);
        assertEquals(2, buf.getInt());
        buf.position(1 + 6 * 4 + 4 + 2 * 16);
        assertEquals(1, buf.getInt(), "only the in-selection connection");
        assertEquals(TemplateLogic.pack(2, 1, 0), buf.getLong(), "keyed by the controlled block");
        assertEquals(1, buf.getInt());
        assertEquals(TemplateLogic.pack(0, 0, 0), buf.getLong());
        assertEquals(1, buf.getInt(), "only the in-selection text");
        assertEquals(TemplateLogic.pack(2, 1, 0), buf.getLong());
        buf.position(buf.position() + 2 + 2); // writeUTF("Hi")
        assertEquals(buf.position() + 5 * 4, bytes.length);

        TemplateLogic.Template t = TemplateLogic.read(new ByteArrayInputStream(bytes));
        assertEquals(2, t.blocks().size());
        Block a = t.blocks().get(0, 0, 0);
        assertEquals(5, a.getBlockID());
        assertEquals(100, a.getHitPoints());
        assertTrue(a.isActive());
        assertEquals(7, a.getOrientation());
        assertEquals(3, a.getExtra());
        assertEquals(1962, t.blocks().get(2, 1, 0).getBlockID());
        assertNull(t.blocks().get(89, 79, 69));
        assertEquals(List.of(new Point3i(2, 1, 0)), t.connections().get(new Point3i(0, 0, 0)));
        assertEquals(Map.of(new Point3i(2, 1, 0), "Hi"), t.text());
    }

    @Test
    void pasteOffsetsBlocksAndWiringAndMergesIntoExistingController() throws IOException {
        SparseMatrix<Block> src = new SparseMatrix<>();
        src.set(0, 0, 0, block(5, 100, false, 0, 0));
        src.set(1, 0, 0, block(6, 100, false, 0, 0));
        Logic srcLogic = new Logic();
        TemplateLogic.connect(srcLogic, s(0, 0, 0), s(1, 0, 0), (short) 6);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TemplateLogic.write(src, srcLogic, Map.of(), new Point3i(0, 0, 0), new Point3i(1, 0, 0), baos);
        TemplateLogic.Template t = TemplateLogic.read(new ByteArrayInputStream(baos.toByteArray()));

        SparseMatrix<Block> grid = new SparseMatrix<>();
        Logic logic = new Logic();
        TemplateLogic.connect(logic, s(-5, 4, 2), s(-5, 4, 3), (short) 7); // existing wiring on the paste target
        TemplateLogic.paste(t, new Point3i(-5, 4, 2), grid, logic, null);
        TemplateLogic.paste(t, new Point3i(-5, 4, 2), grid, logic, null); // pasting twice must not duplicate links

        assertEquals(5, grid.get(-5, 4, 2).getBlockID());
        assertEquals(6, grid.get(-4, 4, 2).getBlockID());
        assertEquals(1, logic.getControllers().size());
        ControllerEntry c = logic.getControllers().get(0);
        assertEquals(2, c.getGroups().size());
        GroupEntry g = c.getGroups().get(1);
        assertEquals(6, g.getBlockID());
        assertEquals(List.of(s(-4, 4, 2)), g.getBlocks());
    }

    @Test
    void pasteRefusesTextWithoutMetaButKeepsBlocksAndWiring() throws IOException {
        SparseMatrix<Block> blocks = new SparseMatrix<>();
        blocks.set(0, 0, 0, block(479, 100, false, 0, 0));
        TemplateLogic.Template t = new TemplateLogic.Template(blocks, Map.of(), Map.of(new Point3i(0, 0, 0), "x"));
        SparseMatrix<Block> grid = new SparseMatrix<>();
        assertThrows(IOException.class, () -> TemplateLogic.paste(t, new Point3i(1, 1, 1), grid, null, null));
        assertEquals(479, grid.get(1, 1, 1).getBlockID());
    }

    @Test
    void packMatchesStarMadeIndexIncludingNegatives() {
        assertEquals(new Point3i(-3, 7, -32768), TemplateLogic.unpack(TemplateLogic.pack(-3, 7, -32768)));
        assertEquals((2L << 32) + (1L << 16) + 3, TemplateLogic.pack(3, 1, 2));
    }

    @Test
    void rejectsThreeByteEraTemplates() {
        byte[] v5 = {5, 0, 0, 0, 0};
        assertThrows(IOException.class, () -> TemplateLogic.read(new ByteArrayInputStream(v5)));
    }

    private static Point3s s(int x, int y, int z) {
        return new Point3s((short) x, (short) y, (short) z);
    }

    private static Block block(int id, int hp, boolean active, int orient, int extra) {
        Block b = new Block((short) id);
        b.setHitPoints((short) hp);
        b.setActive(active);
        b.setOrientation((short) orient);
        b.setExtra((byte) extra);
        return b;
    }
}
