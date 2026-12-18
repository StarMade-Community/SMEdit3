package smc.smedit.plugins.ship.move;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.data.UndoBuffer;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.Scene;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point3s;

/** The steps ToolController runs when the core is dragged with the gizmo, and their single undo. */
class GizmoCoreMoveTest {

    @Test
    void draggingTheCoreShiftsTheHullAndPoseAndUndoesInOneStep() {
        StarMade sm = StarMadeLogic.getInstance();
        SparseMatrix<Block> grid = new SparseMatrix<>();
        grid.set(new Point3i(16, 16, 16), new Block(Blocks.SHIP_CORE.getId()));
        grid.set(new Point3i(20, 16, 16), new Block((short) 6));
        sm.getSceneModel().loadScene(new Scene());
        SceneObject obj = sm.getSceneModel().openEntity("Ship", grid, null);
        Logic logic = PluginUtils.getLogic(sm, grid, true);
        ControllerEntry c = new ControllerEntry();
        c.setPosition(new Point3s((short) 20, (short) 16, (short) 16));
        List<ControllerEntry> list = new ArrayList<>();
        list.add(c);
        logic.setControllers(list);
        Matrix4f before = new Matrix4f(obj.getTransform());

        UndoBuffer undo = new UndoBuffer();
        undo.checkpoint(grid);
        Point3i off = new Point3i(3, 0, 0);   // core dragged 3 toward the computer
        List<String> notes = new ArrayList<>();
        SparseMatrix<Block> moved = MovePlugin.moveCore(grid, off, sm, notes);
        assertNotNull(moved);
        PluginUtils.handOver(sm, grid, moved);
        StarMadeLogic.setModel(moved);
        obj.getTransform().m03 += off.x;   // identity rotation

        assertEquals(Blocks.SHIP_CORE.getId(), moved.get(16, 16, 16).getBlockID(), "core stays at 16");
        assertNotNull(moved.get(17, 16, 16), "hull shifted by -3, so the computer is now 1 from the core");
        assertNull(moved.get(20, 16, 16));
        assertEquals(new Point3s((short) 17, (short) 16, (short) 16),
                PluginUtils.getLogic(sm, moved, false).getControllers().get(0).getPosition(), "wiring follows");

        moved.set(undo.undo(moved));   // as the viewport's Undo does: blocks back into the live grid
        SparseMatrix<Block> restored = moved;
        assertNotNull(restored.get(20, 16, 16));
        assertEquals(before, obj.getTransform(), "one undo puts the pose back too");
        assertEquals(new Point3s((short) 20, (short) 16, (short) 16),
                PluginUtils.getLogic(sm, restored, false).getControllers().get(0).getPosition());
    }
}
