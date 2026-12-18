/**
 * Copyright 2014 SMEdit https://github.com/StarMade/SMEdit SMTools
 * https://github.com/StarMade/SMTools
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
 */
package smc.smedit.ui.tool;

import java.awt.event.InputEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.logging.Logger;

import javax.swing.JOptionPane;

import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.plugins.ship.move.MovePlugin;
import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.ui.BlockShapes;
import smc.smedit.ui.BlockSlabs;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ShapeBuild;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ship.shape.SlopeShapes;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.lwjgl.MoveGizmo;
import smc.smedit.vecmath.AxisAngle4f;
import smc.smedit.vecmath.Matrix3f;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Vector3f;

/**
 * Owns the single <em>active tool</em> and the brush settings, and routes
 * viewport clicks to the right behaviour. This is the seam that decouples
 * <em>selecting</em> from <em>painting</em>: the {@link EditorTool#SELECT} tool
 * builds a region in the {@link SelectionModel}, and the paint-like tools
 * (PAINT, ERASE, …) treat that region as a <em>mask</em> — when a selection
 * exists, edits are restricted to it; otherwise they apply freely under the
 * cursor. A left-click is the active tool's action, never an implicit select.
 *
 * <p>A singleton so the viewport mouse adapter, the tool rail and (later) the
 * brush panel / command console all share one source of truth. All access is on
 * the EDT / AWT event thread, matching the rest of the editor UI.
 */
public final class ToolController {

    private static final Logger log = Logger.getLogger(ToolController.class.getName());

    /**
     * Symmetry mirrors about the ship core, which sits at 16 on each axis in the 32³ format
     * ({@link ShipLogic#core()}; it was 8 in the old 16³ one): mirror = 2·16 - c.
     */
    private static final int SYM_AXIS = ShipLogic.core().x;
    private static final int SYM_CENTER = 2 * SYM_AXIS;

    /** The footprint the brush stamps around the cursor. */
    public enum BrushShape {
        POINT("Point"), BOX("Box"), SPHERE("Sphere"), DISC("Disc");

        private final String label;

        BrushShape(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Which cells of the footprint an edit actually touches. */
    public enum FillMode {
        SOLID("Solid"),         // every cell in the footprint
        HOLLOW("Hollow"),       // only the footprint's outer shell
        SURFACE("Surface");     // only footprint cells on the model's skin (exposed to space)

        private final String label;

        FillMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Notified when the active tool or the active block changes, so the rail /
     * brush panel / status can re-sync. {@code activeBlockChanged} has a default
     * so listeners that only care about the tool can stay lambdas.
     */
    public interface Listener {
        void toolChanged(EditorTool tool);

        default void activeBlockChanged(short blockId) {
        }

        /**
         * The grid was changed by an edit stroke (build / erase / paint / fill), so
         * aggregate readouts (block count, type count, dimensions) may be stale.
         * Fired once per completed edit, not per touched cell.
         */
        default void modelEdited() {
        }

        /**
         * A brush setting changed from outside the brush panel (a key binding turned
         * the fixed orientation or the slab step), so the panel can re-sync.
         */
        default void brushSettingsChanged() {
        }
    }

    private static final ToolController INSTANCE = new ToolController();

    public static ToolController get() {
        return INSTANCE;
    }

    private EditorTool active = EditorTool.SELECT;
    private int brushSize = 1;              // radius in cells; 1 = a single block
    private BrushShape brushShape = BrushShape.BOX;
    private FillMode fillMode = FillMode.SOLID;
    private int blockStyle = BlockTypeColors.STYLE_NORMAL; // sub-shape for shape-family blocks
    private int slabLevel;                                 // 0 = full; 1=¾ 2=½ 3=¼ (mutually exclusive with a shape)
    private boolean autoOrient = true;                   // build: slab side / shape orientation from the clicked face
    private int fixedOrientation;                        // build: the orientation byte when not auto (slab: 0-5)
    private boolean slabMode = true;                     // Line: smooth its surface with slabs (StarMade's slab mode)
    private boolean slopeMode = true;                    // Line/Box/Sphere: round the surface off with shapes
    private int slabStep = 1;                            // slab mode's step in quarters: 1, 2 or 4
    private boolean fillGaps = true;                     // Line: join diagonal steps face to face
    private Point3i shapeStart;                          // Line/Box/Sphere drag: its two ends, and the face it began on
    private Point3i shapeEnd;
    private int shapeFace = -1;
    private SparseMatrix<Block> shapePlan;               // the blocks the drag shows, built on release
    private boolean convertShapes = true;                 // paint keeps the target's shape/slab in the new material
    private final List<Short> materials = new ArrayList<>(); // brush material set; first = primary
    private final Random random = new Random();
    private boolean symX;
    private boolean symY;
    private boolean symZ;
    private boolean floodDiagonals = true;         // double-click flood spreads through edge/corner touches too
    private boolean stroking;               // between press and release of an edit stroke

    // --- Move gesture (Move tool drag) ----------------------------------
    private boolean moving;                  // between beginMove and endMove
    private SelectionModel.Mode moveToolMode = SelectionModel.Mode.ENTITY;  // Move tool's own mode
    private SelectionModel.Mode otherToolsMode = SelectionModel.Mode.ENTITY; // restored on leaving Move
    private SelectionModel.Mode moveMode;    // whether we're sliding blocks or the whole entity
    private SceneObject moveObject;          // the entity being moved / whose blocks move
    private Point3f moveAnchorWorld;         // the world point grabbed at press
    private Vector3f movePlaneNormal;        // camera forward at press — the drag plane's normal
    private Point3f moveLocalAnchor;         // the anchor in the object's local grid space (blocks)
    private List<Point3i> moveCells;         // the selected cells captured at press (blocks)
    private Point3i moveOffset;              // last previewed integer cell offset (blocks)
    private Vector3f moveWorldOffset;        // last previewed snapped world offset (entity)
    // Gizmo constraint for the drag (null = free camera-plane drag).
    private MoveGizmo.Handle moveHandle;
    /** The Move drag is of a rail-docked object, which snaps from rail to rail. */
    private boolean moveDocked;
    private Point3f moveCenterWorld;         // gizmo centre (world) for constrained drags
    private Vector3f[] moveAxes;             // gizmo world axes for constrained drags
    private double moveGrabParam;            // grabbed distance along the axis (AXIS_*)
    private Point3f moveGrabPlanePt;         // grabbed point on the plane (PLANE_*)
    private double moveRingLast;             // last cursor angle on the ring, radians (RING_*)
    private double moveRingTotal;            // unwrapped turn since the grab, radians (RING_*)
    private double moveRingSnapped;          // last previewed (snapped) turn, degrees (RING_*)

    private final List<Listener> listeners = new ArrayList<>();

    private ToolController() {
    }

    // ------------------------------------------------------------------
    // Active tool + brush settings
    // ------------------------------------------------------------------

    public EditorTool getActive() {
        return active;
    }

    public void setActive(EditorTool tool) {
        if (tool != null && tool != active) {
            swapSelectionMode(active, tool);
            active = tool;
            for (Listener l : new ArrayList<>(listeners)) {
                l.toolChanged(active);
            }
        }
    }

    /**
     * The Move tool keeps its own selection mode, defaulting to Whole Entity (moving
     * the ship is the common case), while Select and the other tools keep theirs
     * (also Whole Entity by default). Entering Move swaps its mode in; leaving swaps it back.
     */
    private void swapSelectionMode(EditorTool from, EditorTool to) {
        if ((from == EditorTool.MOVE) == (to == EditorTool.MOVE)) {
            return;
        }
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        if (sel == null) {
            return;
        }
        if (to == EditorTool.MOVE) {
            otherToolsMode = sel.getMode();
            sel.setMode(moveToolMode);
        } else {
            moveToolMode = sel.getMode();
            sel.setMode(otherToolsMode);
        }
    }

    public int getBrushSize() {
        return brushSize;
    }

    public void setBrushSize(int size) {
        brushSize = Math.max(1, size);
    }

    public BrushShape getBrushShape() {
        return brushShape;
    }

    public void setBrushShape(BrushShape shape) {
        if (shape != null) {
            brushShape = shape;
        }
    }

    public FillMode getFillMode() {
        return fillMode;
    }

    public void setFillMode(FillMode mode) {
        if (mode != null) {
            fillMode = mode;
        }
    }

    /** The primary base block type — the first of the material set (a shape-family cube for hull/armor). */
    public short getActiveBlockType() {
        return materials.isEmpty() ? -1 : materials.get(0);
    }

    /** The full brush material set (first = primary). Build/Paint pick from it. */
    public List<Short> getMaterials() {
        return Collections.unmodifiableList(materials);
    }

    /** Replaces the material set with a single block (plain palette click, eyedropper). */
    public void setActiveBlockType(short blockId) {
        materials.clear();
        if (blockId >= 0) {
            materials.add(blockId);
        }
        materialsChanged();
    }

    /** Adds a block to the material set (Shift-click in the palette). */
    public void addMaterial(short blockId) {
        if (blockId >= 0 && !materials.contains(blockId)) {
            materials.add(blockId);
            materialsChanged();
        }
    }

    /** Removes a block from the material set (Ctrl-click); keeps at least one. */
    public void removeMaterial(short blockId) {
        if (materials.size() > 1 && materials.remove((Short) blockId)) {
            materialsChanged();
        }
    }

    private void materialsChanged() {
        short primary = getActiveBlockType();
        StarMadeLogic.getInstance().setSelectedBlockType(primary);
        for (Listener l : new ArrayList<>(listeners)) {
            l.activeBlockChanged(primary);
        }
    }

    /** A block chosen from the material set — random when there's more than one. */
    public short pickMaterial() {
        if (materials.isEmpty()) {
            return -1;
        }
        return materials.size() == 1 ? materials.get(0) : materials.get(random.nextInt(materials.size()));
    }

    /** Like {@link #pickMaterial()} but resolved to the chosen sub-shape / slab (for Build). */
    private short pickEffectiveBlockType() {
        short m = pickMaterial();
        if (m < 0) {
            return -1;
        }
        return slabLevel > 0 ? BlockSlabs.slabVariant(m, slabLevel) : BlockShapes.variant(m, blockStyle);
    }

    /** The chosen sub-shape ({@code STYLE_*}) applied when placing a shape-family block. */
    public int getBlockStyle() {
        return blockStyle;
    }

    public void setBlockStyle(int style) {
        blockStyle = style;
    }

    /** The chosen slab level (0 = full block; 1=¾ 2=½ 3=¼). Mutually exclusive with a shape. */
    public int getSlabLevel() {
        return slabLevel;
    }

    public void setSlabLevel(int level) {
        slabLevel = level;
    }

    /** Whether Paint keeps the target block's shape/slab in the new material where possible. */
    /** Whether Build orients slabs and shapes from the face clicked on (and the camera), rather than a fixed byte. */
    public boolean isAutoOrient() {
        return autoOrient;
    }

    public void setAutoOrient(boolean on) {
        autoOrient = on;
    }

    /** The orientation byte Build places with when not auto. */
    public int getFixedOrientation() {
        return fixedOrientation;
    }

    public void setFixedOrientation(int orientation) {
        fixedOrientation = Math.max(0, orientation);
    }

    /** How many orientations the active form has: 6 for a slab, the shape's count, or 1. */
    public int orientationCount() {
        if (slabLevel > 0) {
            return 6;
        }
        return ShapeTable.isShaped(blockStyle) ? ShapeTable.orientations(blockStyle) : 1;
    }

    /** Steps the fixed orientation on by one (wrapping) and turns auto off: the game's build-arrow wheel. */
    public void rotateFixedOrientation(int by) {
        int n = orientationCount();
        // the first turn out of auto keeps the byte last used; each one after steps it
        fixedOrientation = autoOrient ? fixedOrientation % n : Math.floorMod(fixedOrientation + by, n);
        autoOrient = false;
        fireBrushSettingsChanged();
    }

    /**
     * The orientation byte for a block of form {@code id} built against face {@code face} of the block clicked on
     * ({@code -1} if unknown), with {@code view} the camera's direction in the grid's space (or null).
     */
    public int orientationFor(short id, int face, float[] view) {
        boolean slab = BlockTypeColors.getBlockSlab(id) > 0;
        int style = BlockTypeColors.getBlockStyle(id);
        if (!slab && !ShapeTable.isShaped(style)) {
            return 0;
        }
        if (!autoOrient) {
            return slab ? fixedOrientation % 6 : ShapeTable.wrap(style, fixedOrientation);
        }
        int f = face >= 0 ? face : ShapeTable.TOP;
        return slab ? ShapeTable.slabOrientation(f) : ShapeTable.orientationOnFace(style, f, view);
    }

    public boolean isSlabMode() {
        return slabMode;
    }

    public void setSlabMode(boolean on) {
        slabMode = on;
    }

    public boolean isSlopeMode() {
        return slopeMode;
    }

    public void setSlopeMode(boolean on) {
        slopeMode = on;
    }

    /** Slab mode's step in quarter blocks: 1 (quarters), 2 (halves) or 4 (whole blocks). */
    public int getSlabStep() {
        return slabStep;
    }

    public void setSlabStep(int quarters) {
        int next = quarters == 2 || quarters == 4 ? quarters : 1;
        if (next != slabStep) {
            slabStep = next;
            fireBrushSettingsChanged();
        }
    }

    /** Steps the slab step on: quarter → half → whole → quarter. */
    public void cycleSlabStep() {
        setSlabStep(slabStep == 1 ? 2 : slabStep == 2 ? 4 : 1);
    }

    private void fireBrushSettingsChanged() {
        for (Listener l : new ArrayList<>(listeners)) {
            l.brushSettingsChanged();
        }
    }

    public boolean isFillGaps() {
        return fillGaps;
    }

    public void setFillGaps(boolean on) {
        fillGaps = on;
    }

    public boolean isConvertShapes() {
        return convertShapes;
    }

    public void setConvertShapes(boolean on) {
        convertShapes = on;
    }

    /** The concrete block placed: the active block resolved to the chosen sub-shape or slab. */
    public short getEffectiveBlockType() {
        short base = getActiveBlockType();
        if (slabLevel > 0) {
            return BlockSlabs.slabVariant(base, slabLevel);
        }
        return BlockShapes.variant(base, blockStyle);
    }

    public boolean isSymX() {
        return symX;
    }

    public void setSymX(boolean on) {
        symX = on;
    }

    public boolean isSymY() {
        return symY;
    }

    public void setSymY(boolean on) {
        symY = on;
    }

    public boolean isSymZ() {
        return symZ;
    }

    public void setSymZ(boolean on) {
        symZ = on;
    }

    /** Whether the double-click flood spreads through diagonal (edge/corner) touches, not just faces. */
    public boolean isFloodDiagonals() {
        return floodDiagonals;
    }

    public void setFloodDiagonals(boolean on) {
        floodDiagonals = on;
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ------------------------------------------------------------------
    // Viewport routing (called by the renderer's mouse adapter)
    // ------------------------------------------------------------------

    /**
     * A left-button press. {@code hit} is the block cell under the cursor (null on
     * empty space); {@code place} is the adjacent empty cell for building (null if
     * unavailable). {@code modifiers} are the AWT event modifiers — Alt = temporary
     * eyedropper from any tool; Shift/Ctrl = additive select.
     */
    public void onPress(Point3i hit, Point3i place, RenderPanel renderer, int modifiers) {
        if ((modifiers & InputEvent.ALT_MASK) != 0) {
            pick(hit);
            return;
        }
        switch (active) {
            case SELECT:
                boolean additive = (modifiers
                        & (InputEvent.SHIFT_MASK | InputEvent.CTRL_MASK)) != 0;
                StarMadeLogic.getInstance().getSelection()
                        .applyPick(hit, StarMadeLogic.getModel(), additive);
                break;
            case PAINT:
            case ERASE:
                if (hit != null) {
                    // Checkpoint once at the start of the stroke, then edit freely
                    // without flooding the undo buffer on every dragged cell.
                    renderer.getUndoer().checkpoint(StarMadeLogic.getModel());
                    stroking = true;
                    applyStroke(hit, renderer);
                }
                break;
            case BUILD:
                if (place != null) {
                    renderer.getUndoer().checkpoint(StarMadeLogic.getModel());
                    stroking = true;
                    buildAt(hit, place, renderer);
                }
                break;
            case FILL:
                fillAt(hit, renderer);
                fireEdited();
                break;
            case PICKER:
                pick(hit);
                break;
            case LINE:
            case BOX:
            case SPHERE: {
                Point3i at = place != null ? place : hit;
                if (at != null && getActiveBlockType() >= 0) {
                    shapeStart = new Point3i(at);
                    shapeEnd = new Point3i(at);
                    shapeFace = hit != null && place != null
                            ? ShapeTable.faceOf(place.x - hit.x, place.y - hit.y, place.z - hit.z) : -1;
                    previewShape(renderer);
                }
                break;
            }
            default:
                log.info(active.getDisplayName()
                        + " tool isn't wired up yet — coming in the next pass.");
                break;
        }
    }

    /**
     * A double-click. For the Select tool in Whole Entity mode it drills in: the mode
     * swaps to Blocks and the block under the cursor becomes the selection. In Blocks
     * mode it flood-selects every contiguous block of the same type (any shape / slab
     * of the same family) — the basis for a bucket fill. Plain replaces the selection;
     * Shift adds the region, Ctrl removes it.
     */
    public void onDoubleClick(Point3i hit, int modifiers) {
        if (hit == null || active != EditorTool.SELECT) {
            return;
        }
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        if (sel.getMode() == SelectionModel.Mode.ENTITY) {
            sel.setMode(SelectionModel.Mode.BLOCKS);
            sel.applyPick(hit, StarMadeLogic.getModel(), false);
            return;
        }
        Set<Point3i> region = contiguousByType(hit, StarMadeLogic.getModel(), floodDiagonals);
        if ((modifiers & InputEvent.CTRL_MASK) != 0) {
            sel.removeAll(region);
        } else if ((modifiers & InputEvent.SHIFT_MASK) != 0) {
            sel.addAll(region);
        } else {
            sel.select(region);
        }
    }

    /** Left-button drag: continues a paint/erase/build stroke (no new undo checkpoint). */
    public void onDrag(Point3i hit, Point3i place, RenderPanel renderer) {
        if (shapeStart != null) {
            Point3i at = place != null ? place : hit;
            if (at != null && !at.equals(shapeEnd)) {
                shapeEnd = new Point3i(at);
                previewShape(renderer);
            }
            return;
        }
        if (!stroking) {
            return;
        }
        if (active == EditorTool.PAINT || active == EditorTool.ERASE) {
            applyStroke(hit, renderer);
        } else if (active == EditorTool.BUILD) {
            buildAt(hit, place, renderer);
        }
    }

    /** Left-button release: ends any in-progress stroke. */
    public void onRelease() {
        onRelease(null);
    }

    /** Left-button release: ends a stroke, or builds the Line / Box / Sphere dragged out. */
    public void onRelease(RenderPanel renderer) {
        if (shapeStart != null) {
            if (renderer != null) {
                buildShape(renderer);
            }
            shapeStart = null;
            shapeEnd = null;
            shapePlan = null;
            setBuildPreview(renderer, null);
            fireEdited();
            return;
        }
        boolean wasStroke = stroking;
        stroking = false;
        if (wasStroke) {
            fireEdited();
        }
    }

    /** Notifies listeners that the grid changed, so status readouts can refresh. */
    public void fireEdited() {
        for (Listener l : new ArrayList<>(listeners)) {
            l.modelEdited();
        }
    }

    // ------------------------------------------------------------------
    // Move tool — drag the whole entity, or the block selection within it
    // ------------------------------------------------------------------

    /**
     * Begins a Move drag. {@code hit} is the cell grabbed under the cursor (the pick
     * has already made its object the active edit target). The drag slides on a plane
     * through the grab point facing the camera, so orbiting first lets you push along
     * different axes; the result snaps to whole cells. In {@link SelectionModel.Mode#ENTITY}
     * the whole entity translates; in {@code BLOCKS} the current selection relocates.
     */
    public void beginMove(LWJGLRenderPanel panel, double sx, double sy, Point3i hit) {
        moving = false;
        moveHandle = null;
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        SceneObject obj = sm != null ? sm.getActiveObject() : null;
        if (panel == null || obj == null) {
            return;
        }
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        SelectionModel.Mode mode = sel.getMode();
        Matrix4f world = new Matrix4f();
        world.set(obj.getTransform());
        if (mode != SelectionModel.Mode.ENTITY) {
            List<Point3i> cells = sel.getSelected();
            if (cells.isEmpty()) {
                return;   // nothing selected to move
            }
            moveCells = cells;
        }
        moveMode = mode;
        moveObject = obj;
        // A docked object moves rail to rail: the drag snaps to the nearest free rail.
        moveDocked = mode == SelectionModel.Mode.ENTITY && DockPick.snaps(obj);
        if (moveDocked) {
            DockPick.get().beginDrag(obj, panel);
        }
        moveOffset = new Point3i(0, 0, 0);
        moveWorldOffset = new Vector3f();

        // Prefer a gizmo handle under the cursor: it constrains the drag to one axis
        // or plane. Falling through to a free camera-plane drag when nothing's grabbed
        // keeps "grab the body and slide" working.
        MoveGizmo frame = panel.getGizmoFrame();
        MoveGizmo.Handle handle = panel.pickMoveHandle(sx, sy);
        if (handle != null && frame != null) {
            float[] ray = panel.worldRay(sx, sy);
            if (ray == null) {
                return;
            }
            moveHandle = handle;
            moveCenterWorld = frame.center();
            moveAxes = new Vector3f[]{frame.axis(0), frame.axis(1), frame.axis(2)};
            if (handle.isRing()) {
                if (mode != SelectionModel.Mode.ENTITY || moveDocked) {
                    return;   // rings only turn a free whole entity
                }
                Double a = ringAngle(ray, ringAxis(handle));
                if (a == null) {
                    return;   // ring seen edge-on — can't read an angle
                }
                moveRingLast = a;
                moveRingTotal = 0;
                moveRingSnapped = 0;
            } else if (handle.isPlane()) {
                moveGrabPlanePt = planeIntersect(ray, moveCenterWorld, moveAxes[planeNormalIndex(handle)]);
                if (moveGrabPlanePt == null) {
                    return;   // ray parallel to the handle plane — can't start
                }
            } else {
                moveGrabParam = closestParam(ray, moveCenterWorld, moveAxes[axisIndex(handle)]);
            }
            panel.setGizmoActive(handle);   // keep the grabbed handle highlighted during the drag
            moving = true;
            return;
        }

        // Free drag: a plane through the grab point facing the camera.
        Point3f anchorWorld;
        if (mode == SelectionModel.Mode.ENTITY) {
            anchorWorld = hit != null ? localToWorld(world, hit.x, hit.y, hit.z)
                    : new Point3f(world.m03, world.m13, world.m23);
        } else {
            List<Point3i> cells = moveCells;
            if (hit != null && cells.contains(hit)) {
                anchorWorld = localToWorld(world, hit.x, hit.y, hit.z);
            } else {
                double cx = 0, cy = 0, cz = 0;
                for (Point3i p : cells) {
                    cx += p.x;
                    cy += p.y;
                    cz += p.z;
                }
                int n = cells.size();
                anchorWorld = localToWorld(world, cx / n, cy / n, cz / n);
            }
            Matrix4f inv = new Matrix4f();
            inv.set(world);
            try {
                inv.invert();
            } catch (RuntimeException e) {
                return;   // singular transform — can't map back to local space
            }
            moveLocalAnchor = new Point3f(anchorWorld);
            inv.transform(moveLocalAnchor);
        }
        Vector3f normal = panel.cameraForward();
        normal.normalize();
        moveAnchorWorld = anchorWorld;
        movePlaneNormal = normal;
        moving = true;
    }

    /** Continues a Move drag with no snap modifiers held. */
    public void updateMove(LWJGLRenderPanel panel, double sx, double sy) {
        updateMove(panel, sx, sy, 0);
    }

    /**
     * Continues a Move drag: turns the cursor into a world delta and previews the
     * result. {@code modifiers} (the mouse event's) pick the snap step — see
     * {@link Snapping}: Shift fine, Ctrl / Cmd free.
     */
    public void updateMove(LWJGLRenderPanel panel, double sx, double sy, int modifiers) {
        if (!moving) {
            return;
        }
        Snapping.Mode snap = Snapping.mode(modifiers);
        if (moveHandle != null && moveHandle.isRing()) {
            updateRing(panel, sx, sy, snap);
            return;
        }
        Vector3f raw = dragWorldDelta(panel, sx, sy);
        if (raw == null) {
            return;   // ray parallel / nothing rendered yet — keep the last preview
        }
        if (moveDocked) {
            DockPick.get().drag(panel, raw);
        } else if (moveMode == SelectionModel.Mode.ENTITY) {
            Vector3f off = snapEntityDelta(raw, Snapping.moveStep(snap));
            if (!off.equals(moveWorldOffset)) {
                moveWorldOffset = off;
                panel.setEntityMovePreview(off);
            }
        } else {
            Point3i off = blockOffset(raw);
            if (off != null && !off.equals(moveOffset)) {
                moveOffset = off;
                panel.setBlockMovePreview(off);
            }
        }
    }

    /**
     * The raw (unsnapped) world-space translation the current cursor implies, per the
     * active constraint: along one axis, within one plane, or on the free camera plane.
     * Null when the cursor ray can't resolve a point (parallel / no frame yet).
     */
    private Vector3f dragWorldDelta(LWJGLRenderPanel panel, double sx, double sy) {
        if (moveHandle == null) {
            Point3f world = panel.pickPlane(sx, sy, moveAnchorWorld, movePlaneNormal);
            if (world == null) {
                return null;
            }
            return new Vector3f(world.x - moveAnchorWorld.x,
                    world.y - moveAnchorWorld.y, world.z - moveAnchorWorld.z);
        }
        float[] ray = panel.worldRay(sx, sy);
        if (ray == null) {
            return null;
        }
        if (moveHandle.isPlane()) {
            Point3f p = planeIntersect(ray, moveCenterWorld, moveAxes[planeNormalIndex(moveHandle)]);
            if (p == null) {
                return null;
            }
            return new Vector3f(p.x - moveGrabPlanePt.x,
                    p.y - moveGrabPlanePt.y, p.z - moveGrabPlanePt.z);
        }
        Vector3f a = moveAxes[axisIndex(moveHandle)];
        double d = closestParam(ray, moveCenterWorld, a) - moveGrabParam;
        return new Vector3f((float) (a.x * d), (float) (a.y * d), (float) (a.z * d));
    }

    /**
     * Snaps a world delta to multiples of {@code step} blocks (0 = free) along whichever
     * axes the constraint allows.
     */
    private Vector3f snapEntityDelta(Vector3f raw, double step) {
        if (moveHandle == null) {
            return new Vector3f(snapF(raw.x, step), snapF(raw.y, step), snapF(raw.z, step));
        }
        if (moveHandle.isPlane()) {
            int n = planeNormalIndex(moveHandle);
            Vector3f u = moveAxes[(n + 1) % 3];
            Vector3f v = moveAxes[(n + 2) % 3];
            float cu = snapF(dot(raw, u), step);
            float cv = snapF(dot(raw, v), step);
            return new Vector3f(u.x * cu + v.x * cv, u.y * cu + v.y * cv, u.z * cu + v.z * cv);
        }
        Vector3f a = moveAxes[axisIndex(moveHandle)];
        float s = snapF(dot(raw, a), step);
        return new Vector3f(a.x * s, a.y * s, a.z * s);
    }

    private static float snapF(float v, double step) {
        return (float) Snapping.snap(v, step);
    }

    /** Converts a world delta into an integer local-cell offset for the active object. */
    private Point3i blockOffset(Vector3f raw) {
        Matrix4f inv = new Matrix4f();
        inv.set(moveObject.getTransform());
        try {
            inv.invert();
        } catch (RuntimeException e) {
            return null;
        }
        Vector3f local = new Vector3f(raw);
        inv.transform(local);   // rotate the delta into local space (3x3 part only)
        return new Point3i(Math.round(local.x), Math.round(local.y), Math.round(local.z));
    }

    private static float dot(Vector3f a, Vector3f b) {
        return a.x * b.x + a.y * b.y + a.z * b.z;
    }

    private static int axisIndex(MoveGizmo.Handle h) {
        switch (h) {
            case X: return 0;
            case Y: return 1;
            default: return 2;
        }
    }

    private static int planeNormalIndex(MoveGizmo.Handle h) {
        switch (h) {
            case PLANE_X: return 0;
            case PLANE_Y: return 1;
            default: return 2;
        }
    }

    /** Distance along unit axis {@code a} (from {@code c}) of the point on it nearest the ray. */
    private static double closestParam(float[] ray, Point3f c, Vector3f a) {
        double ux = ray[3] - ray[0], uy = ray[4] - ray[1], uz = ray[5] - ray[2]; // ray dir
        double wx = ray[0] - c.x, wy = ray[1] - c.y, wz = ray[2] - c.z;          // near - c
        double uu = ux * ux + uy * uy + uz * uz;
        double uv = ux * a.x + uy * a.y + uz * a.z;
        double uw = ux * wx + uy * wy + uz * wz;
        double vw = a.x * wx + a.y * wy + a.z * wz;   // a is unit, so v·v = 1
        double denom = uu - uv * uv;
        if (Math.abs(denom) < 1e-9) {
            return -vw;   // ray parallel to axis — fall back to plain projection
        }
        return (uu * vw - uv * uw) / denom;
    }

    /** Intersection of the ray with the plane (point {@code c}, unit {@code normal}), or null. */
    private static Point3f planeIntersect(float[] ray, Point3f c, Vector3f normal) {
        double dx = ray[3] - ray[0], dy = ray[4] - ray[1], dz = ray[5] - ray[2];
        double denom = dx * normal.x + dy * normal.y + dz * normal.z;
        if (Math.abs(denom) < 1e-9) {
            return null;
        }
        double t = ((c.x - ray[0]) * normal.x + (c.y - ray[1]) * normal.y
                + (c.z - ray[2]) * normal.z) / denom;
        return new Point3f((float) (ray[0] + t * dx),
                (float) (ray[1] + t * dy), (float) (ray[2] + t * dz));
    }

    /** Ends a Move drag: commits the whole-entity translation or the block relocation. */
    public void endMove(LWJGLRenderPanel panel) {
        panel.setGizmoActive(null);   // drop the grabbed-handle highlight
        if (!moving) {
            return;
        }
        moving = false;
        if (moveDocked) {
            moveDocked = false;
            DockPick.get().endDrag(panel);
            fireEdited();
        } else if (moveHandle != null && moveHandle.isRing()) {
            panel.clearMovePreview();
            if (moveRingSnapped != 0) {
                rotateEntity(panel, moveObject, ringRotation(moveRingSnapped), moveCenterWorld);
            }
        } else if (moveMode == SelectionModel.Mode.ENTITY) {
            panel.clearMovePreview();
            translateEntity(panel, moveObject, moveWorldOffset);
        } else {
            // The preview stays up while an overlap prompt asks Replace / Cancel.
            relocateBlocks(panel, moveObject != null ? moveObject.getGrid() : null, moveCells, moveOffset);
            panel.clearMovePreview();
        }
        moveObject = null;
        moveCells = null;
        moveHandle = null;
        moveAxes = null;
    }

    /**
     * Translates a whole entity by a world-space offset as one undoable step
     * (rail-docked children ride along), then refreshes the viewport. Used by the
     * Move drag and by typing a position into the status bar.
     */
    public void translateEntity(LWJGLRenderPanel panel, SceneObject obj, Vector3f off) {
        if (obj == null || off == null || (off.x == 0 && off.y == 0 && off.z == 0)) {
            return;
        }
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        scene.checkpointMove();   // before the transform changes, so Undo restores it
        Matrix4f tr = obj.getTransform();
        tr.m03 += off.x;
        tr.m13 += off.y;
        tr.m23 += off.z;
        scene.reposeChildren(obj);
        if (panel != null) {
            panel.updateTiles();
        }
        fireEdited();
    }

    // ---- entity rotation ----

    private int ringAxis(MoveGizmo.Handle h) {
        switch (h) {
            case RING_X: return 0;
            case RING_Y: return 1;
            default: return 2;
        }
    }

    /**
     * The cursor ray's angle around ring {@code axis} (radians, from the next axis toward the one
     * after), or null when the ring is seen nearly edge-on.
     */
    private Double ringAngle(float[] ray, int axis) {
        Vector3f n = moveAxes[axis];
        double dx = ray[3] - ray[0], dy = ray[4] - ray[1], dz = ray[5] - ray[2];
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-9 || Math.abs((dx * n.x + dy * n.y + dz * n.z) / len) < 0.05) {
            return null;
        }
        Point3f p = planeIntersect(ray, moveCenterWorld, n);
        if (p == null) {
            return null;
        }
        Vector3f d = new Vector3f(p.x - moveCenterWorld.x, p.y - moveCenterWorld.y, p.z - moveCenterWorld.z);
        return Math.atan2(dot(d, moveAxes[(axis + 2) % 3]), dot(d, moveAxes[(axis + 1) % 3]));
    }

    private void updateRing(LWJGLRenderPanel panel, double sx, double sy, Snapping.Mode snap) {
        float[] ray = panel.worldRay(sx, sy);
        Double a = ray == null ? null : ringAngle(ray, ringAxis(moveHandle));
        if (a == null) {
            return;   // keep the last preview
        }
        double step = a - moveRingLast;   // unwrap, so turning past ±180° keeps counting
        if (step > Math.PI) {
            step -= 2 * Math.PI;
        } else if (step < -Math.PI) {
            step += 2 * Math.PI;
        }
        moveRingLast = a;
        moveRingTotal += step;
        // Turns in steps of the rotate snap (Shift: fine, Ctrl: free); an exact angle
        // can also be typed into the status bar.
        double deg = Snapping.snap(Math.toDegrees(moveRingTotal), Snapping.rotateStep(snap));
        if (deg != moveRingSnapped) {
            moveRingSnapped = deg;
            panel.setEntityTransformPreview(deg == 0 ? null
                    : rotationAbout(ringRotation(deg), moveCenterWorld));
        }
    }

    /** The world rotation a ring drag of {@code degrees} makes about its (world-space) axis. */
    private Matrix3f ringRotation(double degrees) {
        Vector3f n = moveAxes[ringAxis(moveHandle)];
        Matrix3f r = new Matrix3f();
        r.set(new AxisAngle4f(n.x, n.y, n.z, (float) Math.toRadians(degrees)));
        return r;
    }

    /** Why {@code obj}'s rotation can't be edited, or null when it can. */
    public static String entityRotateBlockedReason(SceneObject obj) {
        if (obj == null || obj.getGrid() == null || obj.getGrid().size() == 0) {
            return "No entity to rotate";
        }
        if (DockPick.snaps(obj)) {
            return "Docked on a rail — the rail sets its rotation";
        }
        return null;
    }

    /** The world point an entity turns about: its bounding-box centre, where the Move gizmo sits. */
    public static Point3f entityPivot(SceneObject obj) {
        Point3i lo = new Point3i();
        Point3i hi = new Point3i();
        obj.getGrid().getBounds(lo, hi);
        Point3f c = new Point3f((lo.x + hi.x) / 2f, (lo.y + hi.y) / 2f, (lo.z + hi.z) / 2f);
        obj.getTransform().transform(c);
        return c;
    }

    /** The world transform that turns by {@code rot} about {@code pivot}. */
    public static Matrix4f rotationAbout(Matrix3f rot, Point3f pivot) {
        Matrix4f m = new Matrix4f();
        m.setIdentity();
        m.setRotationScale(rot);
        Point3f rp = new Point3f(pivot);
        rot.transform(rp);
        m.m03 = pivot.x - rp.x;
        m.m13 = pivot.y - rp.y;
        m.m23 = pivot.z - rp.z;
        return m;
    }

    /**
     * Turns a whole entity by the world-space rotation {@code rot} about world point
     * {@code pivot}, as one undoable step (rail-docked children ride along). Entities
     * docked on a rail are left alone: their rail sets their rotation.
     */
    public void rotateEntity(LWJGLRenderPanel panel, SceneObject obj, Matrix3f rot, Point3f pivot) {
        if (obj == null || rot == null || pivot == null || entityRotateBlockedReason(obj) != null) {
            return;
        }
        Matrix4f turned = new Matrix4f();
        turned.mul(rotationAbout(rot, pivot), obj.getTransform());
        // Re-square the rotation so repeated turns don't drift into skew.
        Matrix3f r = new Matrix3f();
        turned.getRotationScale(r);
        r.normalize();
        turned.setRotationScale(r);
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        scene.checkpointMove();   // before the transform changes, so Undo restores it
        obj.getTransform().set(turned);
        scene.reposeChildren(obj);
        if (panel != null) {
            panel.updateTiles();
        }
        fireEdited();
    }

    /**
     * Nudges by {@code dir} blocks along {@code axis} (0 X, 1 Y, 2 Z): the block
     * selection (in its entity's own axes) in Blocks mode, otherwise the whole active
     * entity (world axes). One undo step; a rail-docked entity stays put.
     */
    public void nudge(LWJGLRenderPanel panel, int axis, int dir) {
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        SceneObject obj = scene == null ? null : scene.getActiveObject();
        if (panel == null || obj == null || dir == 0) {
            return;
        }
        SelectionModel sel = StarMadeLogic.getInstance().getSelection();
        if (sel.getMode() == SelectionModel.Mode.ENTITY) {
            if (DockPick.snaps(obj)) {
                return;   // the rail decides where a docked entity sits
            }
            Vector3f off = new Vector3f(axis == 0 ? dir : 0, axis == 1 ? dir : 0, axis == 2 ? dir : 0);
            translateEntity(panel, obj, off);
        } else {
            List<Point3i> cells = sel.getSelected();
            if (!cells.isEmpty()) {
                relocateBlocks(panel, obj.getGrid(), cells,
                        new Point3i(axis == 0 ? dir : 0, axis == 1 ? dir : 0, axis == 2 ? dir : 0));
            }
        }
    }

    /** Turns the active entity {@code quarterTurns} × 90° about world axis {@code axis} (0 X, 1 Y, 2 Z). */
    public void rotateActiveEntity(LWJGLRenderPanel panel, int axis, int quarterTurns) {
        SceneModel scene = StarMadeLogic.getInstance().getSceneModel();
        SceneObject obj = scene == null ? null : scene.getActiveObject();
        if (entityRotateBlockedReason(obj) != null) {
            return;
        }
        Matrix3f r = new Matrix3f();
        float a = (float) (quarterTurns * Math.PI / 2);
        if (axis == 0) {
            r.rotX(a);
        } else if (axis == 1) {
            r.rotY(a);
        } else {
            r.rotZ(a);
        }
        rotateEntity(panel, obj, r, entityPivot(obj));
    }

    /**
     * An entity's rotation as X, Y, Z angles in degrees, applied X first, then Y, then Z
     * about the world axes (Blender's XYZ Euler).
     */
    public static double[] eulerDegrees(Matrix4f t) {
        Matrix3f m = new Matrix3f();
        t.getRotationScale(m);
        m.normalize();
        double x, y, z;
        double s = Math.max(-1, Math.min(1, -m.m20));
        y = Math.asin(s);
        if (Math.abs(m.m20) < 0.99999) {
            x = Math.atan2(m.m21, m.m22);
            z = Math.atan2(m.m10, m.m00);
        } else {   // gimbal lock: fold the Z turn into X
            x = Math.atan2(-m.m12, m.m11);
            z = 0;
        }
        return new double[]{clean(Math.toDegrees(x)), clean(Math.toDegrees(y)), clean(Math.toDegrees(z))};
    }

    /** Rounds float noise off an angle (and reads -0 as 0, -180 as 180). */
    private static double clean(double deg) {
        double r = Math.round(deg * 1e4) / 1e4;
        return r == 0 ? 0 : r == -180 ? 180 : r;
    }

    /** The rotation {@link #eulerDegrees} reads back as {@code deg}. */
    public static Matrix3f fromEuler(double[] deg) {
        Matrix3f x = new Matrix3f();
        Matrix3f y = new Matrix3f();
        Matrix3f z = new Matrix3f();
        x.rotX((float) Math.toRadians(deg[0]));
        y.rotY((float) Math.toRadians(deg[1]));
        z.rotZ((float) Math.toRadians(deg[2]));
        Matrix3f r = new Matrix3f();
        r.mul(z, y);
        r.mul(x);
        return r;
    }

    /** Sets an entity's absolute rotation (see {@link #eulerDegrees}), turning about its centre. */
    public void setEntityEuler(LWJGLRenderPanel panel, SceneObject obj, double[] deg) {
        if (entityRotateBlockedReason(obj) != null) {
            return;
        }
        Matrix3f cur = new Matrix3f();
        obj.getTransform().getRotationScale(cur);
        cur.normalize();
        cur.transpose();   // inverse of a rotation
        Matrix3f delta = new Matrix3f();
        delta.mul(fromEuler(deg), cur);
        rotateEntity(panel, obj, delta, entityPivot(obj));
    }

    /**
     * Relocates {@code cells} of {@code grid} by {@code off}. Blocks that would land on
     * cells occupied by <em>other</em> (non-moving) blocks are a collision: the user is
     * asked to Replace them or Cancel — clipping two blocks into one cell is never
     * allowed. On commit the move is a single undoable edit and the selection follows.
     * Used by the Move drag and by typing a position into the status bar.
     *
     * @return whether the blocks moved
     */
    public boolean relocateBlocks(LWJGLRenderPanel panel, SparseMatrix<Block> grid,
                                  List<Point3i> cells, Point3i off) {
        if (panel == null || grid == null || off == null || (off.x == 0 && off.y == 0 && off.z == 0)
                || cells == null || cells.isEmpty()) {
            return false;
        }
        // A selection can include empty cells; only cells that actually hold a block move.
        LinkedHashMap<Point3i, Block> lifted = new LinkedHashMap<>();
        for (Point3i c : cells) {
            Block b = grid.get(c);
            if (b != null) {
                lifted.put(c, b);
            }
        }
        if (lifted.isEmpty()) {
            return false;
        }
        if (lifted.size() == 1 && lifted.keySet().contains(ShipLogic.core())
                && isProtectedCore(lifted.values().iterator().next())) {
            // The core can't leave the game's fixed position: move the hull around it instead.
            return moveCore(panel, grid, off);
        }
        Set<Point3i> movingSet = lifted.keySet();
        int overlaps = 0;
        int coreOverlaps = 0;
        for (Point3i c : movingSet) {
            Point3i dest = new Point3i(c.x + off.x, c.y + off.y, c.z + off.z);
            if (!movingSet.contains(dest)) {
                Block d = grid.get(dest);
                if (d != null) {
                    if (isProtectedCore(d)) {
                        coreOverlaps++;
                    } else {
                        overlaps++;
                    }
                }
            }
        }
        if (coreOverlaps > 0) {
            // A ship core is never replaceable — refuse the whole move rather than
            // destroy it (partially skipping cells would clip or lose blocks).
            JOptionPane.showMessageDialog(panel,
                    "That move would land on the ship core, which can't be replaced.\n"
                            + "Reposition the selection so it clears the core.",
                    "Ship core protected", JOptionPane.WARNING_MESSAGE);
            return false;
        }
        if (overlaps > 0) {
            int choice = JOptionPane.showOptionDialog(panel,
                    "Moving the selection would overlap " + overlaps
                            + " existing block(s).\nReplace them, or cancel the move?",
                    "Blocks overlap", JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE, null,
                    new Object[]{"Replace", "Cancel"}, "Cancel");
            if (choice != 0) {   // Cancel, or dialog closed
                return false;
            }
        }
        panel.getUndoer().checkpoint(grid);
        // Lift every moving block out first (so the source cells are free), then drop
        // them at the destination — overwriting any non-moving block there (Replace).
        for (Point3i c : movingSet) {
            grid.set(c, null);
        }
        List<Point3i> moved = new ArrayList<>(lifted.size());
        for (Map.Entry<Point3i, Block> e : lifted.entrySet()) {
            Point3i c = e.getKey();
            Point3i dest = new Point3i(c.x + off.x, c.y + off.y, c.z + off.z);
            grid.set(dest, e.getValue());
            moved.add(dest);
        }
        StarMadeLogic.getInstance().getSelection().select(moved);
        panel.updateTiles();
        fireEdited();
        return true;
    }

    /**
     * Moves the ship core by {@code off} within its hull (Move Core): the hull, wiring, text and docks
     * shift the other way around it. A free-standing entity's transform shifts by {@code off} to match,
     * so on screen the hull stays put and the core lands where it was dropped; a docked one stays put
     * through its updated dock. One undo step (the grid's snapshot carries the pose).
     */
    private boolean moveCore(LWJGLRenderPanel panel, SparseMatrix<Block> grid, Point3i off) {
        StarMade sm = StarMadeLogic.getInstance();
        SceneObject obj = PluginUtils.owner(sm, grid);
        panel.getUndoer().checkpoint(grid);
        List<String> notes = new ArrayList<>();
        SparseMatrix<Block> moved = MovePlugin.moveCore(grid, off, sm, notes);
        if (moved == null) {
            return false;
        }
        PluginUtils.handOver(sm, grid, moved);
        StarMadeLogic.setModel(moved);
        if (obj != null && obj.getDockParentId() == null) {
            Matrix4f tr = obj.getTransform();
            Vector3f w = new Vector3f(off.x, off.y, off.z);
            tr.transform(w);   // rotation only
            tr.m03 += w.x;
            tr.m13 += w.y;
            tr.m23 += w.z;
            sm.getSceneModel().reposeChildren(obj);
        }
        sm.getSelection().select(List.of(ShipLogic.core()));
        panel.updateTiles();
        fireEdited();
        if (!notes.isEmpty()) {
            JOptionPane.showMessageDialog(panel, String.join("\n", notes), "Core moved",
                    JOptionPane.INFORMATION_MESSAGE);
        }
        return true;
    }

    /** The ship core is load-bearing for the whole entity, so it's never overwritten. */
    private static boolean isProtectedCore(Block b) {
        return b != null && b.getBlockID() == Blocks.SHIP_CORE.getId();
    }

    /** A local grid point transformed into world space by {@code world}. */
    private static Point3f localToWorld(Matrix4f world, double x, double y, double z) {
        Point3f p = new Point3f((float) x, (float) y, (float) z);
        world.transform(p);
        return p;
    }

    // ------------------------------------------------------------------
    // Tool behaviours
    // ------------------------------------------------------------------

    private void pick(Point3i hit) {
        if (hit == null) {
            return;
        }
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        Block b = grid != null ? grid.get(hit) : null;
        if (b != null) {
            short picked = b.getBlockID();
            fixedOrientation = b.getOrientation();   // what Build places with once auto is off
            // Sample into the base block + its sub-form (shape or slab), so the brush
            // reflects exactly what was under the cursor.
            if (BlockSlabs.isSlab(picked)) {
                blockStyle = BlockTypeColors.STYLE_NORMAL;
                slabLevel = BlockSlabs.levelOf(picked);
                setActiveBlockType(BlockSlabs.baseOf(picked));
            } else {
                slabLevel = 0;
                blockStyle = BlockShapes.styleOf(picked);
                setActiveBlockType(BlockShapes.baseCube(picked));
            }
            log.info("Picked block type " + picked);
        }
    }

    /**
     * Applies the active edit tool over the brush footprint around {@code center}:
     * shape → fill-mode → selection mask → symmetry, then paint / erase.
     */
    private void applyStroke(Point3i center, RenderPanel renderer) {
        if (center == null) {
            return;
        }
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null) {
            return;
        }
        Set<Point3i> cells = applyFillMode(shapeFootprint(center), grid);

        List<Point3i> selected = StarMadeLogic.getInstance().getSelection().getSelected();
        if (!selected.isEmpty()) {
            cells.retainAll(new HashSet<>(selected));   // selection-as-mask
        }
        cells = withSymmetry(cells);

        boolean changed = false;
        for (Point3i p : cells) {
            if (active == EditorTool.PAINT) {
                Block b = grid.get(p);
                if (b == null) {
                    continue;
                }
                short material = pickMaterial();   // random from the material set (per cell)
                if (material < 0) {
                    continue;
                }
                // "Convert equivalent shapes" (default): keep the target's shape/slab
                // in the new material's family where it exists; otherwise replace the
                // block with the material's base form.
                short newID = convertShapes ? equivalentForm(material, b.getBlockID()) : material;
                if (newID != -1 && newID != b.getBlockID()) {
                    b.setBlockID(newID);
                    changed = true;
                }
            } else if (active == EditorTool.ERASE) {
                if (grid.get(p) != null) {
                    grid.set(p, null);
                    changed = true;
                }
            }
        }
        if (changed) {
            // Rebuild the mesh so the recolour / removal is visible (colours are
            // baked into the geometry at build time, so a plain repaint won't do).
            renderer.updateTiles();
        }
    }

    /**
     * Places the active (shaped/slabbed) block across the brush footprint around the
     * placement cell, filling only empty cells (never overwriting), clipped to the
     * selection mask and mirrored per symmetry.
     */
    private void buildAt(Point3i hit, Point3i place, RenderPanel renderer) {
        if (place == null) {
            return;
        }
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null) {
            return;
        }
        if (getActiveBlockType() < 0) {
            return;   // no material selected
        }
        // HOLLOW hollows the footprint; SOLID/SURFACE fill it (SURFACE is meaningless
        // when placing into empty space, so it behaves as solid here).
        Set<Point3i> cells = shapeFootprint(place);
        if (fillMode == FillMode.HOLLOW) {
            cells = shellOf(cells);
        }
        List<Point3i> selected = StarMadeLogic.getInstance().getSelection().getSelected();
        if (!selected.isEmpty()) {
            cells.retainAll(new HashSet<>(selected));
        }
        Map<Point3i, int[]> mirrored = withSymmetryMirrors(cells);
        int face = hit == null ? -1 : ShapeTable.faceOf(place.x - hit.x, place.y - hit.y, place.z - hit.z);
        float[] view = localView(renderer);

        boolean changed = false;
        for (Map.Entry<Point3i, int[]> e : mirrored.entrySet()) {
            Point3i p = e.getKey();
            if (grid.get(p) == null) {     // add into empty space only
                short eff = pickEffectiveBlockType();   // random from the material set (per cell)
                if (eff >= 0) {
                    Block b = new Block(eff);
                    b.setOrientation((short) orientationFor(eff, face, view));
                    ShapeTable.transform(b, e.getValue());   // a mirrored copy is the mirrored shape
                    grid.set(p, b);
                    changed = true;
                }
            }
        }
        if (changed) {
            renderer.updateTiles();
        }
    }

    /**
     * Bucket fill: repaints the current selection (or, if none, the contiguous
     * same-type region under the cursor) with the active material(s), preserving
     * each block's shape/slab like Paint.
     */
    private void fillAt(Point3i hit, RenderPanel renderer) {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null) {
            return;
        }
        List<Point3i> selected = StarMadeLogic.getInstance().getSelection().getSelected();
        Collection<Point3i> target = selected.isEmpty() ? contiguousByType(hit, grid, floodDiagonals) : selected;
        if (target.isEmpty() || getActiveBlockType() < 0) {
            return;
        }
        renderer.getUndoer().checkpoint(grid);
        boolean changed = false;
        for (Point3i p : target) {
            Block b = grid.get(p);
            if (b == null) {
                continue;
            }
            short material = pickMaterial();
            if (material < 0) {
                continue;
            }
            short newID = convertShapes ? equivalentForm(material, b.getBlockID()) : material;
            if (newID != -1 && newID != b.getBlockID()) {
                b.setBlockID(newID);
                changed = true;
            }
        }
        if (changed) {
            renderer.updateTiles();
        }
    }

    /** Safety cap on a flood-fill's size (a whole hull is well under this). */
    private static final int FLOOD_CAP = 500000;

    /**
     * Flood-fills from {@code start} through 6-connected neighbours, collecting every
     * block of the <em>same type</em> — any shape or slab of the same family (so a
     * grey-armor cube, wedge and ½-slab all count as one type).
     */
    private static Set<Point3i> contiguousByType(Point3i start, SparseMatrix<Block> grid, boolean diagonals) {
        Set<Point3i> found = new LinkedHashSet<>();
        if (start == null || grid == null) {
            return found;
        }
        Block seed = grid.get(start);
        if (seed == null) {
            return found;
        }
        short family = familyOf(seed.getBlockID());
        Deque<Point3i> queue = new ArrayDeque<>();
        queue.add(new Point3i(start));
        found.add(new Point3i(start));
        while (!queue.isEmpty() && found.size() < FLOOD_CAP) {
            Point3i p = queue.poll();
            for (Point3i n : (diagonals ? neighbours26(p) : neighbours(p))) {
                if (found.contains(n)) {
                    continue;
                }
                Block nb = grid.get(n);
                if (nb != null && familyOf(nb.getBlockID()) == family) {
                    found.add(n);
                    queue.add(n);
                }
            }
        }
        return found;
    }

    /** The block's "type" for flood-fill: its shape-family base (or slab base). */
    private static short familyOf(short id) {
        return BlockSlabs.isSlab(id) ? BlockSlabs.baseOf(id) : BlockShapes.baseCube(id);
    }

    /**
     * The {@code material} block converted to the {@code target}'s form (slab or
     * shape) where the material's family offers it, else the material's base form.
     * This is what makes Paint keep a wedge a wedge, a ½-slab a ½-slab, etc. — across
     * hull and armor families, not just standard hull.
     */
    public static short equivalentForm(short material, short target) {
        int slab = BlockTypeColors.getBlockSlab(target);
        if (slab > 0 && BlockSlabs.hasSlabs(material)) {
            return BlockSlabs.slabVariant(material, slab);
        }
        if (BlockShapes.supportsShapes(material)) {
            return BlockShapes.variant(material, BlockShapes.styleOf(target));
        }
        return material;
    }

    /** The raw brush footprint: cells of the chosen {@link BrushShape}, radius {@code brushSize-1}. */
    private Set<Point3i> shapeFootprint(Point3i c) {
        int rad = Math.max(0, brushSize - 1);
        Set<Point3i> cells = new LinkedHashSet<>();
        if (brushShape == BrushShape.POINT || rad == 0) {
            cells.add(new Point3i(c));
            return cells;
        }
        double r2 = (rad + 0.5) * (rad + 0.5);
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dy = -rad; dy <= rad; dy++) {
                for (int dz = -rad; dz <= rad; dz++) {
                    if (inShape(dx, dy, dz, r2)) {
                        cells.add(new Point3i(c.x + dx, c.y + dy, c.z + dz));
                    }
                }
            }
        }
        return cells;
    }

    private boolean inShape(int dx, int dy, int dz, double r2) {
        switch (brushShape) {
            case BOX:
                return true;
            case SPHERE:
                return dx * dx + dy * dy + dz * dz <= r2;
            case DISC:   // a single-layer disc in the X/Z plane through the cursor
                return dy == 0 && dx * dx + dz * dz <= r2;
            default:
                return dx == 0 && dy == 0 && dz == 0;
        }
    }

    /** Restricts the footprint per the fill mode (SOLID = no restriction). */
    private Set<Point3i> applyFillMode(Set<Point3i> footprint, SparseMatrix<Block> grid) {
        switch (fillMode) {
            case HOLLOW:
                return shellOf(footprint);
            case SURFACE:
                Set<Point3i> skin = new LinkedHashSet<>();
                for (Point3i p : footprint) {
                    if (grid.get(p) != null && hasEmptyNeighbour(grid, p)) {
                        skin.add(p);
                    }
                }
                return skin;
            default:
                return footprint;
        }
    }

    /** Footprint cells with at least one 6-neighbour outside the footprint. */
    private static Set<Point3i> shellOf(Set<Point3i> footprint) {
        Set<Point3i> shell = new LinkedHashSet<>();
        for (Point3i p : footprint) {
            for (Point3i n : neighbours(p)) {
                if (!footprint.contains(n)) {
                    shell.add(p);
                    break;
                }
            }
        }
        return shell;
    }

    private static boolean hasEmptyNeighbour(SparseMatrix<Block> grid, Point3i p) {
        for (Point3i n : neighbours(p)) {
            if (grid.get(n) == null) {
                return true;
            }
        }
        return false;
    }

    private static Point3i[] neighbours(Point3i p) {
        return new Point3i[]{
            new Point3i(p.x - 1, p.y, p.z), new Point3i(p.x + 1, p.y, p.z),
            new Point3i(p.x, p.y - 1, p.z), new Point3i(p.x, p.y + 1, p.z),
            new Point3i(p.x, p.y, p.z - 1), new Point3i(p.x, p.y, p.z + 1),
        };
    }

    /** All 26 face/edge/corner neighbours — the diagonal flood's connectivity. */
    private static Point3i[] neighbours26(Point3i p) {
        Point3i[] out = new Point3i[26];
        int i = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dy != 0 || dz != 0) {
                        out[i++] = new Point3i(p.x + dx, p.y + dy, p.z + dz);
                    }
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Line / Box / Sphere — drag tools with StarMade's slab and slope modes
    // ------------------------------------------------------------------

    /** Whether the active form is one the user picked outright (a slab or a shape), which the modes leave as it is. */
    private boolean explicitForm() {
        return slabLevel > 0 || blockStyle != BlockTypeColors.STYLE_NORMAL;
    }

    /**
     * The side slab mode smooths: the face the drag began on when orienting automatically (or up), else the fixed
     * orientation's slab side, as the game's build arrow sets it.
     */
    private Vector3f slabSide() {
        int face = autoOrient ? (shapeFace >= 0 ? shapeFace : ShapeTable.TOP) : ShapeTable.slabFace(fixedOrientation % 6);
        int[] d = ShapeTable.faceDir(face < 0 ? ShapeTable.TOP : face);
        return new Vector3f(d[0], d[1], d[2]);
    }

    /** What the dragged-out Line / Box / Sphere places: cell key -> {@link ShapeBuild} value. */
    private Map<Long, Integer> shapeValues() {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        short base = getActiveBlockType();
        if (grid == null || shapeStart == null || base < 0) {
            return Collections.emptyMap();
        }
        int[] a = {shapeStart.x, shapeStart.y, shapeStart.z};
        int[] b = {shapeEnd.x, shapeEnd.y, shapeEnd.z};
        boolean slopes = slopeMode && !explicitForm() && BlockShapes.supportsShapes(base);
        boolean slabs = slabMode && !explicitForm() && BlockSlabs.hasSlabs(base);
        SlopeShapes.Solid around = grid::contains;
        boolean hollow = fillMode == FillMode.HOLLOW;
        switch (active) {
            case LINE: {
                Vector3f side = slabSide();
                org.joml.Vector3f s = new org.joml.Vector3f(side.x, side.y, side.z);
                int radius = brushSize - 1;
                if (slabs) {
                    return ShapeBuild.slabLine(a, b, s, radius, slabStep, fillGaps, slopes, around);
                }
                Set<Long> cells = ShapeBuild.lineCells(a, b, radius, fillGaps, s);
                org.joml.Vector3f d = new org.joml.Vector3f(b[0] - a[0], b[1] - a[1], b[2] - a[2]);
                return slopes ? ShapeBuild.sloped(cells, SlopeShapes.sweptBox(d), around) : ShapeBuild.plain(cells);
            }
            case BOX: {
                Set<Long> cells = ShapeBuild.boxCells(a, b, hollow);
                return slopes ? ShapeBuild.sloped(cells, SlopeShapes.ANY, around) : ShapeBuild.plain(cells);
            }
            case SPHERE: {
                Set<Long> cells = ShapeBuild.ellipsoidCells(a, b, hollow);
                return slopes ? ShapeBuild.sloped(cells, null, around) : ShapeBuild.plain(cells);
            }
            default:
                return Collections.emptyMap();
        }
    }

    private void previewShape(RenderPanel renderer) {
        shapePlan = planShape(renderer);
        setBuildPreview(renderer, shapePlan);
    }

    private static void setBuildPreview(RenderPanel renderer, SparseMatrix<Block> blocks) {
        if (renderer instanceof LWJGLRenderPanel) {
            ((LWJGLRenderPanel) renderer).setBuildPreview(blocks);
        }
    }

    /**
     * The blocks the dragged-out shape would add: its cells that are empty, clipped to the selection and mirrored per
     * symmetry, each the form it gets (slab, shape or whole block, oriented). The preview draws this, and release
     * builds this same plan, so a material set's random picks don't change between them.
     */
    private SparseMatrix<Block> planShape(RenderPanel renderer) {
        SparseMatrix<Block> plan = new SparseMatrix<>();
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        Map<Long, Integer> values = shapeValues();
        if (grid == null || values.isEmpty()) {
            return plan;
        }
        Set<Point3i> mask = new HashSet<>(StarMadeLogic.getInstance().getSelection().getSelected());
        float[] view = localView(renderer);
        for (Map.Entry<Long, Integer> e : values.entrySet()) {
            long k = e.getKey();
            Point3i p = new Point3i(SlopeShapes.keyX(k), SlopeShapes.keyY(k), SlopeShapes.keyZ(k));
            if (!mask.isEmpty() && !mask.contains(p)) {
                continue;
            }
            int v = e.getValue();
            Block made;
            if (ShapeBuild.shape(v) < 0 && ShapeBuild.quarters(v) >= 4) {
                short eff = pickEffectiveBlockType();   // a whole cell: the active form, oriented like Build
                made = eff < 0 ? null : new Block(eff);
                if (made != null) {
                    made.setOrientation((short) orientationFor(eff, shapeFace, view));
                }
            } else {
                short m = pickMaterial();
                made = m < 0 ? null : ShapeBuild.blockFor(m, v);
            }
            if (made == null) {
                continue;
            }
            for (Map.Entry<Point3i, int[]> me : withSymmetryMirrors(Collections.singleton(p)).entrySet()) {
                Point3i q = me.getKey();
                if (grid.get(q) != null || plan.get(q) != null) {
                    continue;   // add into empty space only
                }
                Block b = new Block(made.getBlockID());
                b.setOrientation(made.getOrientation());
                ShapeTable.transform(b, me.getValue());
                plan.set(q, b);
            }
        }
        return plan;
    }

    /** Builds the planned shape (see {@link #planShape}) into the cells that are still empty. */
    private void buildShape(RenderPanel renderer) {
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        SparseMatrix<Block> plan = shapePlan != null ? shapePlan : planShape(renderer);
        if (grid == null || plan.size() == 0) {
            return;
        }
        renderer.getUndoer().checkpoint(grid);
        boolean changed = false;
        for (Iterator<Point3i> i = plan.iteratorNonNull(); i.hasNext();) {
            Point3i p = i.next();
            if (grid.get(p) == null) {
                grid.set(p, plan.get(p));
                changed = true;
            }
        }
        if (changed) {
            renderer.updateTiles();
        }
    }

    /**
     * The camera's view direction in the active object's grid space, or null when there is no camera (or the object's
     * transform can't be inverted).
     */
    static float[] localView(RenderPanel renderer) {
        if (!(renderer instanceof LWJGLRenderPanel)) {
            return null;
        }
        Vector3f v = ((LWJGLRenderPanel) renderer).cameraForward();
        if (v == null) {
            return null;
        }
        v = new Vector3f(v);
        SceneModel sm = StarMadeLogic.getInstance().getSceneModel();
        SceneObject obj = sm != null ? sm.getActiveObject() : null;
        if (obj != null) {
            Matrix4f inv = new Matrix4f();
            inv.set(obj.getTransform());
            try {
                inv.invert();
            } catch (RuntimeException e) {
                return null;
            }
            inv.transform(v);
        }
        return new float[]{v.x, v.y, v.z};
    }

    /**
     * Every cell with its mirror images across each enabled symmetry plane, each with the mirror that made it (the
     * identity for the cells themselves), so shapes and slabs can be mirrored with it.
     */
    private Map<Point3i, int[]> withSymmetryMirrors(Set<Point3i> cells) {
        Map<Point3i, int[]> out = new LinkedHashMap<>();
        for (Point3i p : cells) {
            out.put(p, ShapeTable.identity());
        }
        boolean[] on = {symX, symY, symZ};
        for (int axis = 0; axis < 3; axis++) {
            if (!on[axis]) {
                continue;
            }
            for (Map.Entry<Point3i, int[]> e : new ArrayList<>(out.entrySet())) {
                Point3i p = e.getKey();
                int c = axis == 0 ? p.x : axis == 1 ? p.y : p.z;
                if (c == SYM_AXIS) {
                    continue;
                }
                Point3i q = new Point3i(p);
                if (axis == 0) {
                    q.x = SYM_CENTER - p.x;
                } else if (axis == 1) {
                    q.y = SYM_CENTER - p.y;
                } else {
                    q.z = SYM_CENTER - p.z;
                }
                out.putIfAbsent(q, ShapeTable.mul(ShapeTable.mirror(axis), e.getValue()));
            }
        }
        return out;
    }

    /** Adds the mirror image of every cell across each enabled symmetry plane. */
    private Set<Point3i> withSymmetry(Set<Point3i> cells) {
        Set<Point3i> out = new LinkedHashSet<>(cells);
        if (symX) {
            mirror(out, 'x');
        }
        if (symY) {
            mirror(out, 'y');
        }
        if (symZ) {
            mirror(out, 'z');
        }
        return out;
    }

    private static void mirror(Set<Point3i> cells, char axis) {
        for (Point3i p : new ArrayList<>(cells)) {
            switch (axis) {
                case 'x':
                    if (p.x != SYM_AXIS) {
                        cells.add(new Point3i(SYM_CENTER - p.x, p.y, p.z));
                    }
                    break;
                case 'y':
                    if (p.y != SYM_AXIS) {
                        cells.add(new Point3i(p.x, SYM_CENTER - p.y, p.z));
                    }
                    break;
                case 'z':
                    if (p.z != SYM_AXIS) {
                        cells.add(new Point3i(p.x, p.y, SYM_CENTER - p.z));
                    }
                    break;
                default:
                    break;
            }
        }
    }
}
