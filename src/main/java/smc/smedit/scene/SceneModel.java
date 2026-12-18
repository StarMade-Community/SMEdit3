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
package smc.smedit.scene;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

import smc.smedit.ship.logic.RailTag;
import smc.smedit.ui.logic.ShipTreeLogic;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.ship.logic.RailPose;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.ship.data.Blueprint;
import java.io.File;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.data.UndoBuffer;
import smc.smedit.data.EditHistory;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

import smc.smedit.data.Blocks;
import smc.smedit.ship.data.ControllerEntry;
import smc.smedit.ship.data.GroupEntry;
import smc.smedit.vecmath.Point3s;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.vecmath.Matrix4f;

/**
 * The live, in-editor {@link Scene}: the multi-entity document the Scene outliner
 * edits. Analogous to {@code SelectionModel}/{@code LayerModel}, it wraps the
 * current scene, tracks the <em>active</em> object, exposes structural operations
 * (add/remove/rename/visibility/group), and notifies listeners.
 *
 * <p><b>Active object ↔ legacy single-grid document.</b> The editor's paint/select
 * tools still operate on one grid ({@code StarMadeLogic.getModel()}). That grid is,
 * by reference, the <em>active</em> scene object's grid. Activating a different
 * object swaps the editable grid to it (rendered at the origin); every other
 * visible object renders around it as read-only context. When something external
 * replaces the model grid (open/undo/plugin), the active object's grid is repointed
 * so the scene stays consistent.
 */
public final class SceneModel {

    public interface Listener {
        void sceneChanged();
    }

    /** Grid spacing used to stagger imported objects so they don't overlap. */
    private static final float IMPORT_SPACING = 32f;

    private final StarMade mStarMade;
    private Scene mScene = new Scene();
    private String mActiveId;
    /** The {@code .smedit} file this scene was last opened from / saved to, or {@code null}. */
    private File mSceneFile;
    private final List<Listener> mListeners = new ArrayList<>();
    /** True while this model is the one driving a {@code StarMadeLogic.setModel} call. */
    private boolean mInternalSwap;
    /** Last-seen current-model spec, to tell a genuine open from an in-place grid swap. */
    private ShipSpec mLastSpec;

    public SceneModel(StarMade starMade) {
        this.mStarMade = starMade;
        mLastSpec = starMade.getCurrentModel();
        // Mirror an already-loaded entity as the first object.
        SparseMatrix<Block> current = starMade.getModel();
        if (current != null) {
            mScene.getObjects().add(mirrorObject(current));
            mActiveId = mScene.getObjects().get(0).getId();
        }
        // Track external model replacements (open a blueprint, undo/redo, plugins).
        starMade.addPropertyChangeListener("model", ev -> {
            if (!mInternalSwap) {
                onExternalModelChanged();
            }
        });
    }

    // ---- listeners ----

    public void addListener(Listener l) {
        mListeners.add(l);
    }

    public void removeListener(Listener l) {
        mListeners.remove(l);
    }

    private void fireChanged() {
        for (Listener l : new ArrayList<>(mListeners)) {
            l.sceneChanged();
        }
    }

    // ---- queries ----

    public Scene getScene() {
        return mScene;
    }

    /** The file this scene is bound to (drives a no-prompt {@code Save}), or {@code null}. */
    public File getSceneFile() {
        return mSceneFile;
    }

    public void setSceneFile(File file) {
        mSceneFile = file;
    }

    public String getActiveId() {
        return mActiveId;
    }

    public SceneObject getActiveObject() {
        return mScene.objectById(mActiveId);
    }

    public boolean isActive(SceneObject o) {
        return o != null && o.getId().equals(mActiveId);
    }

    /** The group an object belongs to (first group listing it), or {@code null}. */
    public SceneGroup groupOf(SceneObject o) {
        for (SceneGroup g : mScene.getGroups()) {
            if (g.getMemberIds().contains(o.getId())) {
                return g;
            }
        }
        return null;
    }

    public List<SceneObject> objectsInGroup(SceneGroup g) {
        List<SceneObject> out = new ArrayList<>();
        for (String id : g.getMemberIds()) {
            SceneObject o = mScene.objectById(id);
            if (o != null) {
                out.add(o);
            }
        }
        return out;
    }

    public List<SceneObject> ungroupedObjects() {
        List<SceneObject> out = new ArrayList<>();
        for (SceneObject o : mScene.getObjects()) {
            if (groupOf(o) == null) {
                out.add(o);
            }
        }
        return out;
    }

    // ---- active-object swap ----

    /**
     * Makes {@code o} the editable document: its grid becomes {@code StarMadeLogic}'s
     * model (rendered at the origin, fully editable). Other visible objects become
     * context. No-op if already active.
     */
    public void setActive(SceneObject o) {
        if (o == null || o.getId().equals(mActiveId)) {
            return;
        }
        mActiveId = o.getId();
        // The selection is cells of the previous object's grid; kept, the selection edits (Delete
        // Selected, Fill, ...) would act on this object's blocks at those coordinates.
        mStarMade.getSelection().clear();
        mInternalSwap = true;
        try {
            StarMadeLogic.setModel(o.getGrid());
        } finally {
            mInternalSwap = false;
        }
        syncCurrentSpec(o);
        fireChanged();
    }

    /**
     * Makes the app's current spec (what Save As offers, the format readout, the Operations
     * menu's entity type) the active object's own: its save target, or for an object that
     * has none, an unsaved stand-in with its name and type.
     */
    private void syncCurrentSpec(SceneObject o) {
        ShipSpec spec = o.getSaveTarget();
        if (spec == null) {
            spec = new ShipSpec();
            spec.setType(ShipSpec.BLUEPRINT);
            spec.setName(o.getName());
            spec.setKind(o.getKind());
        }
        mLastSpec = spec;
        if (spec != mStarMade.getCurrentModel()) {
            mStarMade.setCurrentModel(spec);
        }
    }

    /**
     * Records that {@code o} now saves to {@code spec} (after a Save As). When it's the
     * active object, the app's current spec follows.
     */
    public void setSaveTarget(SceneObject o, ShipSpec spec) {
        if (o == null) {
            return;
        }
        o.setSaveTarget(spec);
        if (isActive(o)) {
            syncCurrentSpec(o);
        }
    }

    /** Whether {@code spec} names a blueprint folder that Save can write in place. */
    public static boolean isSavableTarget(ShipSpec spec) {
        return spec != null && spec.getFile() != null
                && (spec.getType() == ShipSpec.BLUEPRINT || spec.getType() == ShipSpec.DEFAULT_BLUEPRINT);
    }

    /** External code replaced the model grid: keep the active object pointing at it. */
    private void onExternalModelChanged() {
        SparseMatrix<Block> grid = mStarMade.getModel();
        ShipSpec spec = mStarMade.getCurrentModel();
        boolean newLoad = spec != null && spec != mLastSpec; // open, not an undo/redo/plugin swap
        mLastSpec = spec;
        if (newLoad) {
            // Opening a fresh blueprint starts a document not yet bound to a scene file, and the old
            // selection's cells mean nothing in it.
            mStarMade.getSelection().clear();
            mSceneFile = null;
            clearDockHistory(); // it replaces the active object's grid and children outside the history
        }
        SceneObject active = getActiveObject();
        if (grid == null) {
            fireChanged();
            return;
        }
        if (active == null) {
            clearDockHistory(); // an object appears outside the history
            SceneObject o = mirrorObject(grid);
            mScene.getObjects().add(o);
            mActiveId = o.getId();
        } else {
            if (active.getGrid() != grid) {
                // A new grid (opened blueprint, or a plugin's result) carries only what was registered for
                // it; the old wiring/meta would be stale or another ship's.
                active.setGrid(grid);
                adoptLoaded(active);
            }
            if (newLoad && spec.getName() != null && !spec.getName().isEmpty()) {
                active.setName(spec.getName()); // opening a blueprint into the active slot renames it
            }
            if (newLoad) {
                active.setSaveTarget(spec);
            }
        }
        fireChanged();
    }

    // ---- structural ops ----

    /**
     * Opens a freshly-loaded entity (blueprint / file / imported model) as a NEW
     * scene object and makes it the active editable document — the "add to scene"
     * counterpart to {@link #loadScene} (which replaces the whole scene). Staggers
     * the object in space so it doesn't overlap existing ones, points the current
     * spec at it, and activates it via an internal swap (so this doesn't re-enter
     * {@link #onExternalModelChanged}). Returns the new object.
     */
    public SceneObject openEntity(String name, SparseMatrix<Block> grid, ShipSpec spec) {
        if (grid == null) {
            return null;
        }
        // Opening is one undoable step: Undo takes the entity back out (and restores a
        // placeholder it replaced).
        checkpointScene();
        // Replace a lone empty placeholder (the startup blank document) rather than
        // leaving it as a stray beside the new object; otherwise add a fresh object,
        // staggered so it doesn't overlap the existing ones. The placeholder is swapped
        // out, not refilled, so the history's object list can bring it back.
        SceneObject placeholder = loneEmptyPlaceholder();
        SceneObject o = new SceneObject();
        o.getTransform().setIdentity();
        if (placeholder == null) {
            o.getTransform().m03 = IMPORT_SPACING * mScene.getObjects().size();
            mScene.getObjects().add(o);
        } else {
            mScene.getObjects().set(0, o);
            for (SceneGroup g : mScene.getGroups()) {
                Collections.replaceAll(g.getMemberIds(), placeholder.getId(), o.getId());
            }
        }
        o.setName(name == null || name.isEmpty() ? "Object " + mScene.getObjects().size() : name);
        o.setGrid(grid);
        adoptLoaded(o);
        o.setKind(spec != null ? spec.getKind() : null);
        o.setSaveTarget(spec);
        if (spec != null) {
            mStarMade.setCurrentModel(spec);
            mLastSpec = spec;
        }
        // Make it the editable document (setActive swaps the model internally, so this
        // doesn't re-enter onExternalModelChanged).
        setActive(o);
        return o;
    }

    /** The sole object when it's an empty placeholder, else {@code null}. */
    private SceneObject loneEmptyPlaceholder() {
        if (mScene.getObjects().size() != 1) {
            return null;
        }
        SceneObject only = mScene.getObjects().get(0);
        return (only.getGrid() == null || only.getGrid().size() == 0) ? only : null;
    }

    /** Adds an imported object, staggered in space, and returns it (does not activate). */
    public SceneObject importObject(String name, SparseMatrix<Block> grid) {
        return importObject(name, grid, null);
    }

    /**
     * {@link #importObject(String, SparseMatrix)} as {@code kind} (null = ship), keeping the wiring,
     * meta and rail-docked children loaded with {@code grid}, as opening it would.
     */
    public SceneObject importObject(String name, SparseMatrix<Block> grid, Smbp5Logic.EntityKind kind) {
        return importObject(name, grid, kind, null);
    }

    /** {@link #importObject(String, SparseMatrix, Smbp5Logic.EntityKind)}, saving back to {@code spec}. */
    public SceneObject importObject(String name, SparseMatrix<Block> grid, Smbp5Logic.EntityKind kind,
            ShipSpec spec) {
        // Like openEntity, an import takes the place of a lone empty placeholder (the blank
        // left by startup or by removing the last object) instead of landing beside it.
        SceneObject placeholder = loneEmptyPlaceholder();
        int count = placeholder == null ? mScene.getObjects().size() : 0;
        SceneObject o = new SceneObject();
        o.setSaveTarget(spec);
        o.setName(name == null || name.isEmpty() ? "Object " + (count + 1) : name);
        o.setGrid(grid);
        o.setKind(kind);
        Matrix4f t = o.getTransform();
        t.setIdentity();
        t.m03 = IMPORT_SPACING * count;
        checkpointScene();
        if (placeholder == null) {
            mScene.getObjects().add(o);
        } else {
            mScene.getObjects().set(0, o);
            for (SceneGroup g : mScene.getGroups()) {
                Collections.replaceAll(g.getMemberIds(), placeholder.getId(), o.getId());
            }
        }
        adoptLoaded(o); // after placing it: its docked children are placed relative to it
        if (placeholder != null && isActive(placeholder)) {
            mActiveId = null;
            setActive(o); // the document it replaced was the editable one; fires
        } else {
            fireChanged();
        }
        return o;
    }

    /** Removes {@code o} and everything rail-docked below it, as one undoable edit. */
    public void removeWithDocked(SceneObject o) {
        if (o == null) {
            return;
        }
        checkpointScene();
        removeTree(o);
    }

    /**
     * {@link #importObject} for an object about to be docked by a rail pick: if the dock
     * follows with no edit in between, import and dock are one undo step.
     */
    public SceneObject importForDocking(String name, SparseMatrix<Block> grid, Smbp5Logic.EntityKind kind,
            ShipSpec spec) {
        SceneObject o = importObject(name, grid, kind, spec);
        mJoinDock = o;
        mJoinDockSeq = EditHistory.last();
        return o;
    }

    /** The object {@link #importForDocking} brought in, and the import's history place. */
    private SceneObject mJoinDock;
    private long mJoinDockSeq = -1;

    /**
     * Takes back an {@link #importObject} that was abandoned before anything else happened (a
     * cancelled dock-onto): removes it and its docked children and drops the import's undo step,
     * so Undo doesn't bring it back.
     */
    public void discardImport(SceneObject o) {
        if (o == null) {
            return;
        }
        if (o == mJoinDock) {
            mJoinDock = null;
        }
        DockSnapshot top = mDockUndo.peek();
        if (top != null && !top.order().contains(o) && mScene.getObjects().contains(o)) {
            mDockUndo.pop(); // the state from before the import
        }
        removeTree(o);
    }

    private void removeTree(SceneObject o) {
        for (SceneObject c : mScene.childrenOf(o.getId())) {
            removeTree(c);
        }
        detach(o);
    }

    public void removeObject(SceneObject o) {
        if (o == null) {
            return;
        }
        checkpointScene();
        // Take it off its parent's rail: the parent's meta still listing it would bring it back on
        // the next save (its ATTACHED_n folder is still on disk) and on reopen.
        SceneObject parent = mScene.objectById(o.getDockParentId());
        if (o.getAttachedName() != null && parent != null && parent.getMeta() != null) {
            parent.getMeta().removeRailChild(o.getAttachedName());
        }
        // What was docked on it stays, released where it is, rather than pointing at a removed parent.
        for (SceneObject child : new ArrayList<>(mScene.childrenOf(o.getId()))) {
            release(child, o);
            child.setDockParentId(null);
        }
        detach(o);
    }

    private void detach(SceneObject o) {
        mScene.getObjects().remove(o);
        for (SceneGroup g : mScene.getGroups()) {
            g.getMemberIds().remove(o.getId());
        }
        if (o.getId().equals(mActiveId)) {
            List<SceneObject> rest = mScene.getObjects();
            // Reactivate another object so there is always an editable document. With none
            // left, a blank one takes over: the model grid is what the viewport draws and
            // the tools edit, so leaving it pointed at the removed object would keep that
            // object on screen (and editable) with no row in the scene.
            mActiveId = null;
            setActive(rest.isEmpty() ? addBlankObject() : rest.get(0));
            return; // setActive already fired
        }
        fireChanged();
    }

    /** Adds an empty object, like the startup blank document; opening an entity replaces it. */
    private SceneObject addBlankObject() {
        SceneObject o = new SceneObject();
        o.getTransform().setIdentity();
        o.setName("Object 1");
        o.setGrid(new SparseMatrix<>());
        o.setPlaceholder(true); // scene saves leave it out while it stays empty
        mScene.getObjects().add(o);
        return o;
    }

    public void renameObject(SceneObject o, String name) {
        if (o != null && name != null && !name.isEmpty() && !name.equals(o.getName())) {
            checkpointScene();
            o.setName(name);
            fireChanged();
        }
    }

    public void setVisible(SceneObject o, boolean visible) {
        if (o != null && o.isVisible() != visible) {
            checkpointScene();
            o.setVisible(visible);
            fireChanged();
        }
    }

    public void setDockParent(SceneObject child, SceneObject parent) {
        if (child != null) {
            SceneObject old = mScene.objectById(child.getDockParentId());
            if (old == parent) {
                return;
            }
            checkpointDock(Map.of());
            release(child, old);
            child.setDockParentId(parent == null ? null : parent.getId());
            fireChanged();
        }
    }

    /** Takes {@code child} off {@code old}'s rail, if it is rail-docked there; it keeps its place in space. */
    private void release(SceneObject child, SceneObject old) {
        if (child.getAttachedName() != null) {
            if (child.getMeta() != null) {
                child.getMeta().markRailChanged(); // a root again: its saved rail bounds are recomputed
            }
            // Leaving its rail: the old parent no longer lists it.
            if (old != null && old.getMeta() != null) {
                old.getMeta().removeRailChild(child.getAttachedName());
            }
            child.setAttachedName(null);
            child.setVisible(true);
        }
    }

    // ---- scene edit history ----
    // Dock edits, entity moves and scene structure (add / remove / rename / visibility / groups).
    // The grid's own block edits live in the viewport's UndoBuffer; EditHistory orders the two.

    /** One object's scene state; {@code meta} a {@link BlueprintMeta#copy}, null when it had none. */
    private record ObjectState(SceneObject object, String name, String dockParentId, String attachedName,
            boolean visible, Matrix4f transform, BlueprintMeta meta) {
    }

    /** One group: its name and members at the time. */
    private record GroupState(SceneGroup group, String name, List<String> members) {
    }

    /**
     * The scene's objects (in order: a removed object is held here so Undo can put it back) and
     * groups, plus the blocks an edit touches (null = empty cell), by object id.
     */
    private record DockSnapshot(List<SceneObject> order, List<ObjectState> objects, List<GroupState> groups,
            Map<String, Map<Point3i, Block>> cells, long seq) {
    }

    private static final int MAX_DOCK_HISTORY = 64;
    private final Deque<DockSnapshot> mDockUndo = new ArrayDeque<>();
    private final Deque<DockSnapshot> mDockRedo = new ArrayDeque<>();
    /** Bumped by dock undo/redo so views showing dock values refresh them. */
    private int mDockRevision;

    {
        EditHistory.onFork(mDockRedo::clear);
    }

    /** Records the dock state before an edit that will change {@code cells} (object id → positions). */
    private void checkpointDock(Map<String, Set<Point3i>> cells) {
        Map<String, Map<Point3i, Block>> touched = new HashMap<>();
        cells.forEach((id, ps) -> {
            Map<Point3i, Block> m = new HashMap<>();
            ps.forEach(p -> m.put(p, null)); // capture() reads the current blocks
            touched.put(id, m);
        });
        EditHistory.forked();
        mDockUndo.push(capture(touched, EditHistory.next()));
        while (mDockUndo.size() > MAX_DOCK_HISTORY) {
            mDockUndo.removeLast();
        }
    }

    /** Records every object's pose before an entity move or rotation, so it is one undoable edit. */
    public void checkpointMove() {
        checkpointDock(Map.of());
    }

    /** Records the scene before a structural edit (add, remove, rename, visibility, groups). */
    private void checkpointScene() {
        checkpointDock(Map.of());
    }

    /** The current state, with the current blocks at {@code cells}' positions. */
    private DockSnapshot capture(Map<String, Map<Point3i, Block>> cells, long seq) {
        List<ObjectState> objects = new ArrayList<>();
        for (SceneObject o : mScene.getObjects()) {
            objects.add(new ObjectState(o, o.getName(), o.getDockParentId(), o.getAttachedName(), o.isVisible(),
                    new Matrix4f(o.getTransform()), o.getMeta() == null ? null : o.getMeta().copy()));
        }
        List<GroupState> groups = new ArrayList<>();
        for (SceneGroup g : mScene.getGroups()) {
            groups.add(new GroupState(g, g.getName(), new ArrayList<>(g.getMemberIds())));
        }
        Map<String, Map<Point3i, Block>> now = new HashMap<>();
        cells.forEach((id, ps) -> {
            SceneObject o = mScene.objectById(id);
            Map<Point3i, Block> m = new HashMap<>();
            for (Point3i p : ps.keySet()) {
                Block b = o == null ? null : o.getGrid().get(p);
                m.put(p, b == null ? null : new Block(b));
            }
            now.put(id, m);
        });
        return new DockSnapshot(new ArrayList<>(mScene.getObjects()), objects, groups, now, seq);
    }

    private void apply(DockSnapshot s) {
        // Objects added since go; objects removed since come back, in their old order.
        mScene.getObjects().clear();
        mScene.getObjects().addAll(s.order());
        mScene.getGroups().clear();
        for (GroupState gs : s.groups()) {
            gs.group().setName(gs.name());
            gs.group().getMemberIds().clear();
            gs.group().getMemberIds().addAll(gs.members());
            mScene.getGroups().add(gs.group());
        }
        for (ObjectState st : s.objects()) {
            SceneObject o = st.object();
            o.setName(st.name());
            o.setDockParentId(st.dockParentId());
            o.setAttachedName(st.attachedName());
            o.setVisible(st.visible());
            o.getTransform().set(st.transform());
            if (st.meta() == null) {
                o.setMeta(null);
            } else if (o.getMeta() == null) {
                o.setMeta(st.meta().copy());
            } else {
                o.getMeta().restore(st.meta());
            }
        }
        s.cells().forEach((id, ps) -> {
            SceneObject o = mScene.objectById(id);
            if (o != null) {
                ps.forEach((p, b) -> o.getGrid().set(p, b == null ? null : new Block(b)));
            }
        });
        mDockRevision++;
        if (getActiveObject() == null && !mScene.getObjects().isEmpty()) {
            // The active object was an import this took back: another becomes the document.
            mActiveId = null;
            setActive(mScene.getObjects().get(0)); // fires
            return;
        }
        fireChanged();
    }

    /** The timeline place of the dock edit Undo would take back, or -1. */
    public long dockUndoSeq() {
        return mDockUndo.isEmpty() ? -1 : mDockUndo.peek().seq();
    }

    /** The timeline place of the dock edit Redo would re-apply, or {@code Long.MAX_VALUE}. */
    public long dockRedoSeq() {
        return mDockRedo.isEmpty() ? Long.MAX_VALUE : mDockRedo.peek().seq();
    }

    /** Undoes the last dock edit if it's newer than {@code grid}'s last edit; whether it did. */
    public boolean undoDockIfLatest(UndoBuffer grid) {
        if (mDockUndo.isEmpty() || dockUndoSeq() < (grid == null ? -1 : grid.undoSeq())) {
            return false;
        }
        DockSnapshot s = mDockUndo.pop();
        mDockRedo.push(capture(s.cells(), s.seq()));
        apply(s);
        return true;
    }

    /** Redoes the next dock edit if it comes before {@code grid}'s next redo; whether it did. */
    public boolean redoDockIfNext(UndoBuffer grid) {
        if (mDockRedo.isEmpty() || dockRedoSeq() > (grid == null ? Long.MAX_VALUE : grid.redoSeq())) {
            return false;
        }
        DockSnapshot s = mDockRedo.pop();
        mDockUndo.push(capture(s.cells(), s.seq()));
        apply(s);
        return true;
    }

    public int getDockRevision() {
        return mDockRevision;
    }

    private void clearDockHistory() {
        mDockUndo.clear();
        mDockRedo.clear();
    }

    // ---- rail docks ----

    /** The rail dock {@code child} sits on (from its parent's rail tag), or null. */
    public RailPose.Dock railDock(SceneObject child) {
        SceneObject parent = mScene.objectById(child.getDockParentId());
        if (parent == null || parent.getMeta() == null || child.getAttachedName() == null) {
            return null;
        }
        return RailPose.dock(parent.getMeta().getRailTag(child.getAttachedName()));
    }

    /** A free rail block on {@code parent} a docker can go on (object-local position). */
    public record RailSpot(SceneObject parent, RailPose.Piece rail) {
    }

    /**
     * Every rail block {@code child} could dock on: on any visible object that isn't the child or
     * docked below it, with nothing in the cell in front of it, and no other child already on it.
     */
    public List<RailSpot> railSpots(SceneObject child) {
        List<RailSpot> out = new ArrayList<>();
        for (SceneObject o : mScene.getObjects()) {
            if (!o.isVisible() || o.getGrid() == null || isDockedUnder(o, child)) {
                continue;
            }
            Set<Point3i> taken = new HashSet<>();
            for (SceneObject c : mScene.childrenOf(o.getId())) {
                RailPose.Dock d = c == child ? null : railDock(c);
                if (d != null) {
                    taken.add(d.rail().pos());
                }
            }
            SparseMatrix<Block> g = o.getGrid();
            for (Iterator<Point3i> it = g.iteratorNonNull(); it.hasNext();) {
                Point3i p = it.next();
                Block b = g.get(p);
                if (!RailPose.isRail(b.getBlockID()) || taken.contains(p)) {
                    continue;
                }
                RailPose.Piece rail = new RailPose.Piece(new Point3i(p), b.getBlockID(), b.getOrientation());
                if (g.get(RailPose.dockingCell(rail)) == null) {
                    out.add(new RailSpot(o, rail));
                }
            }
        }
        return out;
    }

    /** Whether anything could dock on {@code parent}: it has a free rail. */
    public boolean hasFreeRails(SceneObject parent) {
        return railSpots(new SceneObject()).stream().anyMatch(s -> s.parent() == parent);
    }

    /** Whether {@code o} is {@code ancestor} or docked somewhere below it. */
    private boolean isDockedUnder(SceneObject o, SceneObject ancestor) {
        for (SceneObject at = o; at != null; at = mScene.objectById(at.getDockParentId())) {
            if (at == ancestor) {
                return true;
            }
        }
        return false;
    }

    /**
     * The docker block {@code child} docks to {@code spot} with: the one it docks by now, else the
     * one nearest the rail as the child sits. Null when it has none.
     */
    public RailPose.Piece dockerFor(SceneObject child, RailSpot spot) {
        RailPose.Dock d = railDock(child);
        if (d != null) {
            Block b = child.getGrid().get(d.docker().pos());
            if (b != null && b.getBlockID() == Blocks.RAIL_DOCKER.getId()) {
                return d.docker();
            }
        }
        Point3f target = new Point3f(spot.rail().pos().x,
                spot.rail().pos().y, spot.rail().pos().z);
        spot.parent().getTransform().transform(target);
        RailPose.Piece best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (Iterator<Point3i> it = child.getGrid().iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            Block b = child.getGrid().get(p);
            if (b.getBlockID() != Blocks.RAIL_DOCKER.getId()) {
                continue;
            }
            Point3f w = new Point3f(p.x, p.y, p.z);
            child.getTransform().transform(w);
            double dist = w.distanceSquared(target);
            if (dist < bestDist) {
                bestDist = dist;
                best = new RailPose.Piece(new Point3i(p), b.getBlockID(), b.getOrientation());
            }
        }
        return best;
    }

    /** Where {@code child} would sit docked on {@code spot} (scene transform), or null without a docker. */
    public Matrix4f dockedTransform(SceneObject child, RailSpot spot) {
        RailPose.Piece docker = dockerFor(child, spot);
        return docker == null ? null
                : RailPose.sceneTransform(spot.parent().getTransform(), RailPose.childToParent(spot.rail(), docker));
    }

    /**
     * Docks {@code child} on {@code spot}: it leaves any rail it was on, gets a rail entry (a new
     * ATTACHED_n folder, or its old one when it stays on the same parent) in the parent's meta, and
     * moves onto the rail; anything docked to it comes along.
     */
    public void dockTo(SceneObject child, RailSpot spot) throws IOException {
        SceneObject parent = spot.parent();
        if (isDockedUnder(parent, child)) {
            throw new IOException("Can't dock an object onto itself or onto something docked to it");
        }
        if (child.getKind().entityType() != Smbp5Logic.EntityKind.SHIP.entityType()) {
            throw new IOException("Only ships can dock; \"" + child.getName() + "\" isn't one");
        }
        RailPose.Piece docker = dockerFor(child, spot);
        if (docker == null) {
            throw new IOException("\"" + child.getName() + "\" has no rail docker block to dock with");
        }
        // Docking what importForDocking just brought in joins the import's undo step.
        boolean joined = child == mJoinDock && mJoinDockSeq == EditHistory.last()
                && !mDockUndo.isEmpty() && mDockUndo.peek().seq() == mJoinDockSeq;
        mJoinDock = null;
        if (!joined) {
            checkpointDock(Map.of());
        }
        SceneObject old = mScene.objectById(child.getDockParentId());
        byte[] previous = null;
        String folder = null;
        if (child.getAttachedName() != null && old != null && old.getMeta() != null) {
            previous = old.getMeta().getRailTag(child.getAttachedName());
            if (old == parent) {
                folder = child.getAttachedName(); // sliding along: keep its folder
            } else {
                old.getMeta().removeRailChild(child.getAttachedName());
            }
        }
        if (folder == null) {
            folder = freeAttachedName(parent);
        }
        if (parent.getMeta() == null) {
            parent.setMeta(BlueprintMeta.blank());
        }
        String uid = "ENTITY_SHIP_" + parent.getName();
        byte[] tag = RailTag.docked(previous, uid, uid + "rl" + folder.substring(folder.indexOf('_') + 1),
                spot.rail(), docker);
        Point3i lo = new Point3i();
        Point3i hi = new Point3i();
        parent.getGrid().getBounds(lo, hi);
        parent.getMeta().addRailChild(parent.getName() + "/" + folder, tag,
                new float[]{lo.x - 16.5f, lo.y - 16.5f, lo.z - 16.5f},
                new float[]{hi.x - 15.5f, hi.y - 15.5f, hi.z - 15.5f});
        if (child.getMeta() != null) {
            child.getMeta().setRailBounds(new float[6]); // the game saves zeros for a docked entity
            child.getMeta().markRailChanged();
        }
        child.setDockParentId(parent.getId());
        child.setAttachedName(folder);
        child.setVisible(true);
        child.getTransform().set(RailPose.sceneTransform(parent.getTransform(), RailPose.childToParent(tag)));
        repose(child);
        fireChanged();
    }

    /** The first ATTACHED_n not used by a child of {@code parent} or named in its meta. */
    private String freeAttachedName(SceneObject parent) {
        Set<String> used = new HashSet<>();
        for (SceneObject c : mScene.childrenOf(parent.getId())) {
            used.add(c.getAttachedName());
        }
        if (parent.getMeta() != null) {
            used.addAll(parent.getMeta().getChildFolders());
        }
        for (int n = 0;; n++) {
            if (!used.contains("ATTACHED_" + n)) {
                return "ATTACHED_" + n;
            }
        }
    }

    /** Aims a turret-axis child {@code degrees} about its rail; it and its own children move with it. */
    public void setTurretDegrees(SceneObject child, double degrees) {
        SceneObject parent = mScene.objectById(child.getDockParentId());
        if (railDock(child) == null) {
            return;
        }
        byte[] tag = RailPose.withTurretDegrees(parent.getMeta().getRailTag(child.getAttachedName()), degrees);
        if (tag != null) {
            checkpointDock(Map.of());
            parent.getMeta().setRailTag(child.getAttachedName(), tag);
            repose(parent);
            fireChanged();
        }
    }

    /** Re-places everything rail-docked below {@code parent} after it moved. */
    public void reposeChildren(SceneObject parent) {
        repose(parent);
    }

    /** Re-places every rail-docked child under {@code parent} from its rail tag. */
    private void repose(SceneObject parent) {
        for (SceneObject c : mScene.childrenOf(parent.getId())) {
            double[] pose = c.getAttachedName() == null || parent.getMeta() == null ? null
                    : RailPose.childToParent(parent.getMeta().getRailTag(c.getAttachedName()));
            if (pose != null) {
                c.getTransform().set(RailPose.sceneTransform(parent.getTransform(), pose));
                repose(c);
            }
        }
    }

    /**
     * The angle a rotator rail turns {@code child} to, from the display module the game reads it from
     * ({@link #rotatorDisplay}), or null when there is none or it holds no number (the game then turns
     * by 90°, or by the number of active activation modules).
     */
    public Float rotatorDegrees(SceneObject child) {
        RailPose.Dock d = railDock(child);
        SceneObject parent = mScene.objectById(child.getDockParentId());
        Point3i at = d == null || !d.onRotator() ? null : rotatorDisplay(parent, d.rail().pos());
        if (at == null) {
            return null;
        }
        try {
            return Float.parseFloat(parent.getMeta().getText(parent.getGrid()).getOrDefault(at, "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Sets the angle (0–360) {@code child}'s rotator turns it to, in the display module the game reads
     * it from. Without one, places a display module in a free cell beside the rotator, or else beside
     * an active activation module linked to it.
     */
    public void setRotatorDegrees(SceneObject child, float degrees) throws IOException {
        RailPose.Dock d = railDock(child);
        if (d == null || !d.onRotator() || degrees < 0 || degrees > 360) {
            return;
        }
        SceneObject parent = mScene.objectById(child.getDockParentId());
        if (!parent.getMeta().canSetText()) {
            throw new IOException("This blueprint's text data can't be edited safely");
        }
        SparseMatrix<Block> grid = parent.getGrid();
        Point3i at = rotatorDisplay(parent, d.rail().pos());
        boolean place = at == null;
        if (place) {
            Point3i front = RailPose.dockingCell(d.rail());
            for (Point3i anchor : rotatorAnchors(parent, d.rail().pos())) {
                at = freeBeside(grid, anchor, front);
                if (at != null) {
                    break;
                }
            }
            if (at == null) {
                throw new IOException("There is no free cell beside the rotator for a display module.\n"
                        + "Place a Display Module next to it (or next to an activation module linked to it), "
                        + "then set the angle again.");
            }
        }
        checkpointDock(Map.of(parent.getId(), Set.of(at)));
        if (place) {
            grid.set(at, new Block(Blocks.DISPLAY_MODULE.getId()));
        }
        String text = degrees == Math.rint(degrees) ? String.valueOf((int) degrees) : String.valueOf(degrees);
        parent.getMeta().putText(Map.of(at, text), grid);
        fireChanged();
    }

    /** The children docked on {@code parent}'s rail block at {@code rail} (normally one), in scene order. */
    public List<SceneObject> dockedOn(SceneObject parent, Point3i rail) {
        List<SceneObject> out = new ArrayList<>();
        for (SceneObject c : mScene.childrenOf(parent.getId())) {
            RailPose.Dock d = railDock(c);
            if (d != null && d.rail().pos().equals(rail)) {
                out.add(c);
            }
        }
        return out;
    }

    /**
     * The child whose rotator angle the display module at {@code display} on {@code parent} sets
     * (see {@link #rotatorDegrees}), or null when it drives none.
     */
    public SceneObject rotatorDrivenBy(SceneObject parent, Point3i display) {
        for (SceneObject c : mScene.childrenOf(parent.getId())) {
            RailPose.Dock d = railDock(c);
            if (d != null && d.onRotator() && display.equals(rotatorDisplay(parent, d.rail().pos()))) {
                return c;
            }
        }
        return null;
    }

    /** Where the display module setting {@code child}'s rotator angle is on its parent, or null. */
    public Point3i rotatorDisplayOf(SceneObject child) {
        RailPose.Dock d = railDock(child);
        SceneObject parent = mScene.objectById(child.getDockParentId());
        return d == null || !d.onRotator() ? null : rotatorDisplay(parent, d.rail().pos());
    }

    /**
     * The display module the game reads a rotator's angle from (SM: RailController.calcRotationDecision):
     * one beside an active activation module linked to the rotator, else one beside the rotator.
     * Todo: the game also takes one linked to the rotator, which its block config doesn't let
     * players make; not looked for.
     */
    private static Point3i rotatorDisplay(SceneObject parent, Point3i rail) {
        for (Point3i anchor : rotatorAnchors(parent, rail)) {
            for (int[] s : SIDES) {
                Point3i n = new Point3i(anchor.x + s[0], anchor.y + s[1], anchor.z + s[2]);
                Block b = parent.getGrid().get(n);
                if (b != null && b.getBlockID() == Blocks.DISPLAY_MODULE.getId()) {
                    return n;
                }
            }
        }
        return null;
    }

    /** Where a rotator's display module may sit beside: its active linked activation modules, then itself. */
    private static List<Point3i> rotatorAnchors(SceneObject parent, Point3i rail) {
        List<Point3i> out = new ArrayList<>();
        if (parent.getLogic() != null) {
            for (ControllerEntry c : parent.getLogic().getControllers()) {
                Point3s p = c.getPosition();
                if (p == null || p.x != rail.x || p.y != rail.y || p.z != rail.z) {
                    continue;
                }
                for (GroupEntry g : c.getGroups()) {
                    if (g.getBlockID() != Blocks.ACTIVATION_MODULE.getId()) {
                        continue;
                    }
                    for (Point3s a : g.getBlocks()) {
                        Block b = parent.getGrid().get(a.x, a.y, a.z);
                        if (b != null && b.getBlockID() == Blocks.ACTIVATION_MODULE.getId() && b.isActive()) {
                            out.add(new Point3i(a.x, a.y, a.z));
                        }
                    }
                }
            }
        }
        out.add(rail);
        return out;
    }

    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    private static Point3i displayBeside(SparseMatrix<Block> grid, Point3i p) {
        for (int[] s : SIDES) {
            Point3i n = new Point3i(p.x + s[0], p.y + s[1], p.z + s[2]);
            Block b = grid.get(n);
            if (b != null && b.getBlockID() == Blocks.DISPLAY_MODULE.getId()) {
                return n;
            }
        }
        return null;
    }

    /** An empty cell beside {@code p}, other than {@code front} (where the docked child sits). */
    private static Point3i freeBeside(SparseMatrix<Block> grid, Point3i p, Point3i front) {
        for (int[] s : SIDES) {
            Point3i n = new Point3i(p.x + s[0], p.y + s[1], p.z + s[2]);
            if (!n.equals(front) && grid.get(n) == null) {
                return n;
            }
        }
        return null;
    }

    // ---- groups ----

    public SceneGroup newGroup(String name) {
        SceneGroup g = new SceneGroup();
        g.setName(name == null || name.isEmpty() ? "Group " + (mScene.getGroups().size() + 1) : name);
        checkpointScene();
        mScene.getGroups().add(g);
        fireChanged();
        return g;
    }

    public void renameGroup(SceneGroup g, String name) {
        if (g != null && name != null && !name.isEmpty() && !name.equals(g.getName())) {
            checkpointScene();
            g.setName(name);
            fireChanged();
        }
    }

    /** Removes the group; its members become ungrouped (objects are kept). */
    public void removeGroup(SceneGroup g) {
        if (g != null && mScene.getGroups().contains(g)) {
            checkpointScene();
            mScene.getGroups().remove(g);
            fireChanged();
        }
    }

    /** Puts {@code o} in exactly {@code group} (or none), removing it from any other group. */
    public void setObjectGroup(SceneObject o, SceneGroup group) {
        if (o == null || groupOf(o) == group) {
            return;
        }
        checkpointScene();
        for (SceneGroup g : mScene.getGroups()) {
            g.getMemberIds().remove(o.getId());
        }
        if (group != null && !group.getMemberIds().contains(o.getId())) {
            group.getMemberIds().add(o.getId());
        }
        fireChanged();
    }

    // ---- whole-scene replace (Open Scene) ----

    /** Replaces the scene and activates its first object (swapping the editable grid). */
    public void loadScene(Scene scene) {
        clearDockHistory();
        mScene = scene != null ? scene : new Scene();
        // Each object saves back to the blueprint it remembers coming from.
        for (SceneObject o : mScene.getObjects()) {
            boolean def = SceneObject.SOURCE_DEFAULT_BLUEPRINT.equals(o.getSourceType());
            if (o.getSourceName() != null && (def || SceneObject.SOURCE_BLUEPRINT.equals(o.getSourceType()))) {
                ShipSpec spec = ShipTreeLogic.getBlueprintSpec(o.getSourceName(), def);
                spec.setKind(o.getKind());
                o.setSaveTarget(spec);
            }
        }
        mActiveId = null;
        SceneObject first = null;
        if (!mScene.getObjects().isEmpty()) {
            List<SceneObject> roots = mScene.roots();
            first = roots.isEmpty() ? mScene.getObjects().get(0) : roots.get(0);
        }
        // An empty scene still gets a blank document, so the previous scene's grid
        // doesn't stay behind as the model.
        setActive(first != null ? first : addBlankObject()); // fires + swaps the model
    }

    // ---- helpers ----

    private SceneObject mirrorObject(SparseMatrix<Block> grid) {
        ShipSpec spec = mStarMade.getCurrentModel();
        String name = spec != null && spec.getName() != null && !spec.getName().isEmpty()
                ? spec.getName() : "Object 1";
        SceneObject o = new SceneObject();
        o.setName(name);
        o.setGrid(grid);
        adoptLoaded(o);
        o.setKind(spec != null ? spec.getKind() : null);
        o.setSaveTarget(spec);
        return o;
    }

    /**
     * Gives {@code o} the wiring, meta and rail-docked children loaded with its grid, if it came
     * from a blueprint, so saves keep them.
     */
    private void adoptLoaded(SceneObject o) {
        o.setLogic(mStarMade.getLogicFor(o.getGrid()));
        o.setMeta(mStarMade.getMetaFor(o.getGrid()));
        List<Blueprint> children = mStarMade.takeChildrenFor(o.getGrid());
        if (!children.isEmpty()) {
            Point3i lower = new Point3i();
            Point3i upper = new Point3i();
            o.getGrid().getBounds(lower, upper);
            addDockedChildren(o, o, children, new int[]{upper.x + CHILD_GAP});
        }
    }

    /** Gap (blocks) between parked docked children. */
    private static final int CHILD_GAP = 4;

    /**
     * Adds {@code children} (and theirs) as objects docked to {@code parent}, each placed where its
     * rail tag (in the parent's meta) docks it. A child whose tag can't be read is hidden and
     * parked in a row beside the root instead.
     */
    private void addDockedChildren(SceneObject root, SceneObject parent, List<Blueprint> children, int[] cursorX) {
        for (Blueprint bp : children) {
            SceneObject c = new SceneObject();
            c.setName(bp.getName());
            c.setAttachedName(bp.getName());
            c.setGrid(ShipLogic.getBlocks(bp.getData()));
            c.setLogic(bp.getLogic());
            c.setMeta(bp.getMeta());
            c.setKind(bp.getKind());
            c.setDockParentId(parent.getId());
            double[] pose = parent.getMeta() == null ? null
                    : RailPose.childToParent(parent.getMeta().getRailTag(bp.getName()));
            if (pose != null) {
                c.getTransform().set(RailPose.sceneTransform(parent.getTransform(), pose));
            } else {
                c.setVisible(false);
                Point3i lower = new Point3i();
                Point3i upper = new Point3i();
                c.getGrid().getBounds(lower, upper);
                c.getTransform().set(root.getTransform());
                c.getTransform().m03 += cursorX[0] - lower.x;
                cursorX[0] += upper.x - lower.x + 1 + CHILD_GAP;
            }
            mScene.getObjects().add(c);
            addDockedChildren(root, c, bp.getChildren(), cursorX);
        }
    }
}
