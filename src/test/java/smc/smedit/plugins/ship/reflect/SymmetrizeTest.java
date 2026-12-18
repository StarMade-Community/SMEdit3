package smc.smedit.plugins.ship.reflect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

class SymmetrizeTest {

    private static final short ARMOR = 5;

    private static SparseMatrix<Block> lopsided() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(16, 16, 16, new Block(Blocks.SHIP_CORE.getId()));
        g.set(18, 16, 16, new Block(ARMOR));   // +X side: kept
        g.set(19, 17, 16, new Block(ARMOR));
        g.set(13, 16, 16, new Block(ARMOR));   // -X side: replaced
        g.set(16, 20, 16, new Block(ARMOR));   // on the X plane: stays
        return g;
    }

    private static SymmetrizePlugin.Sym sym(int x, int y, int z) {
        return new SymmetrizePlugin.Sym(ShipLogic.core(), new int[] {x, y, z});
    }

    @Test
    void keepsOneSideAndMirrorsIt() {
        SparseMatrix<Block> out = sym(1, 0, 0).blocks(lopsided());
        assertNotNull(out.get(14, 16, 16), "mirror of (18,16,16)");
        assertNotNull(out.get(13, 17, 16), "mirror of (19,17,16)");
        assertNull(out.get(13, 16, 16), "the replaced side's own block is gone");
        assertNotNull(out.get(16, 20, 16), "plane blocks stay");
        assertEquals(Blocks.SHIP_CORE.getId(), out.get(16, 16, 16).getBlockID());
        assertEquals(6, out.size());
    }

    @Test
    void negativeSideCanBeKept() {
        SparseMatrix<Block> out = sym(-1, 0, 0).blocks(lopsided());
        assertNotNull(out.get(19, 16, 16), "mirror of (13,16,16)");
        assertNull(out.get(18, 16, 16));
    }

    @Test
    void twoAxesGiveFourWaySymmetry() {
        SparseMatrix<Block> g = new SparseMatrix<>();
        g.set(16, 16, 16, new Block(Blocks.SHIP_CORE.getId()));
        g.set(18, 16, 19, new Block(ARMOR));
        SparseMatrix<Block> out = sym(1, 0, 1).blocks(g);
        for (Point3i p : List.of(new Point3i(18, 16, 19), new Point3i(14, 16, 19),
                new Point3i(18, 16, 13), new Point3i(14, 16, 13))) {
            assertNotNull(out.get(p), p.toString());
        }
        assertEquals(5, out.size());
    }

    @Test
    void wiringIsMirroredAndPlaneControllersLinkBothSides() {
        ControllerEntry offPlane = controller(new Point3i(18, 16, 16), new Point3i(19, 16, 16));
        ControllerEntry onPlane = controller(new Point3i(16, 17, 16), new Point3i(20, 17, 16));
        List<ControllerEntry> out = sym(1, 0, 0).wiring(new ArrayList<>(List.of(offPlane, onPlane)));
        assertEquals(3, out.size(), "off-plane controller doubled, plane one stays single");
        ControllerEntry mirrored = out.stream().filter(c -> c.getPosition().equals(s(14, 16, 16)))
                .findFirst().orElseThrow();
        assertEquals(List.of(s(13, 16, 16)), mirrored.getGroups().get(0).getBlocks());
        ControllerEntry plane = out.stream().filter(c -> c.getPosition().equals(s(16, 17, 16)))
                .findFirst().orElseThrow();
        assertTrue(plane.getGroups().get(0).getBlocks().containsAll(List.of(s(20, 17, 16), s(12, 17, 16))));
    }

    private static ControllerEntry controller(Point3i at, Point3i member) {
        ControllerEntry c = new ControllerEntry();
        c.setPosition(s(at.x, at.y, at.z));
        GroupEntry g = new GroupEntry();
        g.setBlockID(ARMOR);
        g.getBlocks().add(s(member.x, member.y, member.z));
        c.getGroups().add(g);
        return c;
    }

    private static Point3s s(int x, int y, int z) {
        return new Point3s((short) x, (short) y, (short) z);
    }
}
