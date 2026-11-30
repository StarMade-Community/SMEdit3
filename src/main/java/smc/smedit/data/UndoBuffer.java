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
package smc.smedit.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import smc.smedit.logic.GridLogic;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;

/**
 * Undo/redo history for the block grid, as two stacks of serialized snapshots.
 *
 * <p>{@link #checkpoint} is called with the <em>pre-edit</em> grid right before a
 * change is applied; it pushes that snapshot onto the undo stack and discards any
 * redo history (a fresh edit forks the timeline). {@link #undo}/{@link #redo} take
 * the current (live) grid so the state being left can be banked onto the opposite
 * stack — that's what makes redo able to return to the most recent edit, which the
 * old single-pointer buffer could never do.
 *
 * <p>Each snapshot also carries the grid's wiring and meta text (as saved with it, see
 * {@link PluginUtils#getLogic}), so undoing a template paste takes its links and text back out.
 * Undo restores into the live grid in place, so those are restored into the live objects too.
 **/
public class UndoBuffer {

    /** Grids this big aren't snapshotted (serializing them each edit is too costly). */
    private static final int MAX_SNAPSHOT_BLOCKS = 10000;
    /** Cap on retained history, so a long session doesn't grow memory without bound. */
    private static final int MAX_DEPTH = 64;

    /** {@code controllers} null when the grid had no wiring; {@code meta} null when it had no meta. */
    private record Snapshot(byte[] grid, List<ControllerEntry> controllers, BlueprintMeta meta) {
    }

    private final Deque<Snapshot> mUndo = new ArrayDeque<>();
    private final Deque<Snapshot> mRedo = new ArrayDeque<>();

    public UndoBuffer() {
    }

    /** Records the pre-edit grid; call right before mutating the model. */
    public void checkpoint(SparseMatrix<Block> grid) {
        if (grid == null || grid.size() > MAX_SNAPSHOT_BLOCKS) {
            return;
        }
        mUndo.push(snapshot(grid));
        while (mUndo.size() > MAX_DEPTH) {
            mUndo.removeLast();
        }
        mRedo.clear();
    }

    /**
     * Restores the previous state, banking {@code current} (the live grid) for redo.
     * Returns the grid to install, or {@code null} if there's nothing to undo.
     */
    public SparseMatrix<Block> undo(SparseMatrix<Block> current) {
        if (mUndo.isEmpty()) {
            return null;
        }
        if (current != null) {
            mRedo.push(snapshot(current));
        }
        return apply(mUndo.pop(), current);
    }

    /**
     * Re-applies the next state, banking {@code current} (the live grid) for undo.
     * Returns the grid to install, or {@code null} if there's nothing to redo.
     */
    public SparseMatrix<Block> redo(SparseMatrix<Block> current) {
        if (mRedo.isEmpty()) {
            return null;
        }
        if (current != null) {
            mUndo.push(snapshot(current));
        }
        return apply(mRedo.pop(), current);
    }

    public boolean canUndo() {
        return !mUndo.isEmpty();
    }

    public boolean canRedo() {
        return !mRedo.isEmpty();
    }

    public void clear() {
        mUndo.clear();
        mRedo.clear();
    }

    private static Snapshot snapshot(SparseMatrix<Block> grid) {
        StarMade sm = StarMadeLogic.getInstance();
        Logic logic = PluginUtils.getLogic(sm, grid, false);
        BlueprintMeta meta = PluginUtils.getMeta(sm, grid);
        return new Snapshot(GridLogic.toBytes(grid), logic == null ? null : copy(logic.getControllers()),
                meta == null ? null : meta.copy());
    }

    /** Restores the snapshot's wiring and meta into what the live grid saves with; returns its blocks. */
    private static SparseMatrix<Block> apply(Snapshot s, SparseMatrix<Block> live) {
        if (live != null) {
            StarMade sm = StarMadeLogic.getInstance();
            Logic logic = PluginUtils.getLogic(sm, live, s.controllers() != null);
            if (logic != null) {
                logic.setControllers(s.controllers() == null ? new ArrayList<>() : copy(s.controllers()));
            }
            BlueprintMeta meta = PluginUtils.getMeta(sm, live);
            if (meta != null && s.meta() != null) {
                meta.restore(s.meta());
            }
        }
        return GridLogic.fromBytes(s.grid());
    }

    private static List<ControllerEntry> copy(List<ControllerEntry> controllers) {
        List<ControllerEntry> out = new ArrayList<>();
        for (ControllerEntry c : controllers) {
            ControllerEntry cc = new ControllerEntry();
            cc.setPosition(c.getPosition());
            for (GroupEntry g : c.getGroups()) {
                GroupEntry gc = new GroupEntry();
                gc.setBlockID(g.getBlockID());
                gc.getBlocks().addAll(g.getBlocks());
                cc.getGroups().add(gc);
            }
            out.add(cc);
        }
        return out;
    }
}
