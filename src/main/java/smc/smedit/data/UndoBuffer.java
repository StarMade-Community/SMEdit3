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
import java.util.Objects;

import smc.smedit.logic.GridLogic;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.vecmath.Matrix4f;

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

    /** Cap on retained history, so a long session doesn't grow memory without bound. */
    private static final int MAX_DEPTH = 64;
    /**
     * Cap on the compressed bytes the undo history holds. Big grids keep fewer steps, but always at
     * least the latest one: every edit can be undone, whatever the grid's size.
     */
    private static final long MAX_UNDO_BYTES = 256L * 1024 * 1024;

    /**
     * {@code controllers} null when the grid had no wiring; {@code meta} null when it had no meta.
     * {@code kind} is the entity type, which Change Entity Type edits along with the core.
     * {@code dockTag} is the rail tag on the dock parent that holds this entity (null when it isn't
     * rail-docked): edits that shift the docker, like the Move operation, change it too.
     * {@code pose} is a free-standing entity's transform (null when docked or not in the scene): moving
     * the core with the gizmo shifts it along with the blocks, so the hull stays put on screen.
     */
    private record Snapshot(byte[] grid, List<ControllerEntry> controllers, BlueprintMeta meta,
            Smbp5Logic.EntityKind kind, byte[] dockTag, Matrix4f pose) {
    }

    private final Deque<Snapshot> mUndo = new ArrayDeque<>();
    private final Deque<Snapshot> mRedo = new ArrayDeque<>();
    /** Each snapshot's {@link EditHistory} place, parallel to {@link #mUndo} / {@link #mRedo}. */
    private final Deque<Long> mUndoSeq = new ArrayDeque<>();
    private final Deque<Long> mRedoSeq = new ArrayDeque<>();
    /**
     * The scene object this history belongs to. Snapshots restore into whatever grid is active, so
     * once another object becomes the document the history is dropped rather than applied to it.
     */
    private String mOwnerId;

    public UndoBuffer() {
        // Todo: never unregistered; there's one buffer per viewport for the app's life.
        EditHistory.onFork(() -> {
            mRedo.clear();
            mRedoSeq.clear();
        });
    }

    /** The timeline place of the edit {@link #undo} would take back, or -1 when there's none. */
    public long undoSeq() {
        syncOwner();
        return mUndoSeq.isEmpty() ? -1 : mUndoSeq.peek();
    }

    /** The timeline place of the edit {@link #redo} would re-apply, or {@code Long.MAX_VALUE} when none. */
    public long redoSeq() {
        syncOwner();
        return mRedoSeq.isEmpty() ? Long.MAX_VALUE : mRedoSeq.peek();
    }

    /** Records the pre-edit grid; call right before mutating the model. */
    public void checkpoint(SparseMatrix<Block> grid) {
        syncOwner();
        if (grid == null) {
            return;
        }
        Snapshot s = snapshot(grid);
        EditHistory.forked();
        mUndo.push(s);
        mUndoSeq.push(EditHistory.next());
        trimUndo();
    }

    /** Drops the oldest undo steps past {@link #MAX_DEPTH} or {@link #MAX_UNDO_BYTES}, keeping the newest. */
    private void trimUndo() {
        long bytes = 0;
        for (Snapshot s : mUndo) {
            bytes += s.grid().length;
        }
        while (mUndo.size() > 1 && (mUndo.size() > MAX_DEPTH || bytes > MAX_UNDO_BYTES)) {
            bytes -= mUndo.removeLast().grid().length;
            mUndoSeq.removeLast();
        }
    }

    /**
     * Restores the previous state, banking {@code current} (the live grid) for redo.
     * Returns the grid to install, or {@code null} if there's nothing to undo.
     */
    public SparseMatrix<Block> undo(SparseMatrix<Block> current) {
        syncOwner();
        if (mUndo.isEmpty()) {
            return null;
        }
        long seq = mUndoSeq.pop();
        if (current != null) {
            mRedo.push(snapshot(current));
            mRedoSeq.push(seq);
        }
        return apply(mUndo.pop(), current);
    }

    /**
     * Re-applies the next state, banking {@code current} (the live grid) for undo.
     * Returns the grid to install, or {@code null} if there's nothing to redo.
     */
    public SparseMatrix<Block> redo(SparseMatrix<Block> current) {
        syncOwner();
        if (mRedo.isEmpty()) {
            return null;
        }
        long seq = mRedoSeq.pop();
        if (current != null) {
            mUndo.push(snapshot(current));
            mUndoSeq.push(seq);
            trimUndo();
        }
        return apply(mRedo.pop(), current);
    }

    public boolean canUndo() {
        syncOwner();
        return !mUndo.isEmpty();
    }

    public boolean canRedo() {
        syncOwner();
        return !mRedo.isEmpty();
    }

    public void clear() {
        mUndo.clear();
        mRedo.clear();
        mUndoSeq.clear();
        mRedoSeq.clear();
    }

    /** Drops the history when the active scene object is no longer the one it was recorded on. */
    private void syncOwner() {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm == null ? null : sm.getSceneModel();
        SceneObject active = scene == null ? null : scene.getActiveObject();
        String id = active == null ? null : active.getId();
        if (!Objects.equals(id, mOwnerId)) {
            clear();
            mOwnerId = id;
        }
    }

    private static Snapshot snapshot(SparseMatrix<Block> grid) {
        StarMade sm = StarMadeLogic.getInstance();
        Logic logic = PluginUtils.getLogic(sm, grid, false);
        BlueprintMeta meta = PluginUtils.getMeta(sm, grid);
        byte[] tag = null;
        SceneObject parent = dockParent(sm, grid);
        if (parent != null) {
            byte[] t = parent.getMeta().getRailTag(PluginUtils.owner(sm, grid).getAttachedName());
            tag = t == null ? null : t.clone();
        }
        SceneObject owner = PluginUtils.owner(sm, grid);
        Matrix4f pose = owner == null || parent != null || owner.getDockParentId() != null ? null
                : new Matrix4f(owner.getTransform());
        return new Snapshot(GridLogic.toBytes(grid), logic == null ? null : copy(logic.getControllers()),
                meta == null ? null : meta.copy(), PluginUtils.getKind(sm, grid), tag, pose);
    }

    /** The parent whose rail holds {@code grid}'s object, when it's rail-docked; else null. */
    private static SceneObject dockParent(StarMade sm, SparseMatrix<Block> grid) {
        SceneObject obj = PluginUtils.owner(sm, grid);
        SceneModel scene = sm.getSceneModel();
        if (obj == null || scene == null || obj.getDockParentId() == null || obj.getAttachedName() == null) {
            return null;
        }
        SceneObject parent = scene.getScene().objectById(obj.getDockParentId());
        return parent == null || parent.getMeta() == null ? null : parent;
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
            if (s.kind() != null && !s.kind().equals(PluginUtils.getKind(sm, live))) {
                PluginUtils.setKind(sm, live, s.kind());
            }
            // Put the dock back where the parent held it, then re-place this entity and
            // everything docked below it from the restored tags.
            SceneObject owner = PluginUtils.owner(sm, live);
            SceneObject parent = dockParent(sm, live);
            if (parent != null && s.dockTag() != null) {
                parent.getMeta().setRailTag(owner.getAttachedName(), s.dockTag().clone());
                sm.getSceneModel().reposeChildren(parent);
            } else if (owner != null && sm.getSceneModel() != null) {
                if (s.pose() != null && owner.getDockParentId() == null) {
                    owner.getTransform().set(s.pose());
                }
                sm.getSceneModel().reposeChildren(owner);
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
