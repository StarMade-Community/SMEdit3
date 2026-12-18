package smc.smedit.logic.script;

import java.awt.EventQueue;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Collection;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.vecmath.Point3i;

/**
 * What the {@code smedit} Python module (smedit.py) calls into. Public with
 * public methods: GraalPy can only call those.
 *
 * <p>Each console command or script run is one undo step: the first edit to the
 * active grid checkpoints it, and the viewport refreshes when the command ends.
 * Scene and selection changes run on the Swing thread, since their listeners
 * update Swing panels.
 */
public final class ScriptHost {

    /** The viewport, for undo and refresh; null when there's no UI (tests). */
    private final RenderPanel mPanel;
    private boolean mTouched;

    /** Receives labels from {@code smedit.menu_item}; null when there's no UI (tests). */
    private volatile Consumer<String> mMenuSink;

    public ScriptHost(RenderPanel panel) {
        mPanel = panel;
    }

    /** Where {@link #addMenuItem} labels go (the Scripts menu). */
    public void setMenuSink(Consumer<String> sink) {
        mMenuSink = sink;
    }

    /** Called by {@code smedit.menu_item}; the Python side keeps the function. */
    public void addMenuItem(String label) {
        Consumer<String> sink = mMenuSink;
        if (sink != null) {
            sink.accept(label);
        }
    }

    void beginCommand() {
        mTouched = false;
    }

    void endCommand() {
        if (mTouched && mPanel != null) {
            EventQueue.invokeLater(() -> {
                mPanel.updateTiles();
                ToolController.get().fireEdited(); // status bar block counts
            });
        }
        mTouched = false;
    }

    /** Called before any edit to {@code grid}; the first edit to the active grid makes an undo step. */
    public void touch(SparseMatrix<Block> grid) {
        if (!mTouched) {
            mTouched = true;
            if (mPanel != null && grid == StarMadeLogic.getModel()) {
                mPanel.getUndoer().checkpoint(grid);
            }
        }
    }

    // ---- context ----

    public SparseMatrix<Block> grid() {
        return StarMadeLogic.getModel();
    }

    public SceneObject activeObject() {
        return scene().getActiveObject();
    }

    public List<Point3i> selection() {
        return new ArrayList<>(StarMadeLogic.getInstance().getSelection().getSelected());
    }

    /** Replaces the selection; {@code xyz} is flat: x, y, z, x, y, z, ... */
    public void select(List<Number> xyz) {
        final List<Point3i> cells = new ArrayList<>(xyz.size() / 3);
        for (int i = 0; i + 2 < xyz.size(); i += 3) {
            cells.add(new Point3i(xyz.get(i).intValue(), xyz.get(i + 1).intValue(), xyz.get(i + 2).intValue()));
        }
        onEdt(() -> StarMadeLogic.getInstance().getSelection().select(cells));
    }

    // ---- data ----

    public List<SceneObject> objects() {
        return new ArrayList<>(scene().getScene().getObjects());
    }

    public SceneObject newObject(String name) {
        return onEdt(() -> scene().importObject(name, new SparseMatrix<>()));
    }

    public void removeObject(SceneObject o) {
        onEdt(() -> scene().removeObject(o));
    }

    public void activate(SceneObject o) {
        onEdt(() -> scene().setActive(o));
    }

    public void rename(SceneObject o, String name) {
        onEdt(() -> scene().renameObject(o, name));
    }

    public void setVisible(SceneObject o, boolean visible) {
        onEdt(() -> scene().setVisible(o, visible));
    }

    // ---- blocks ----

    public Block block(int id) {
        return new Block((short) id);
    }

    /** Block names to ids, for {@code smedit.blocks}. */
    public Map<String, Integer> blockIds() {
        final Map<String, Integer> ids = new LinkedHashMap<>();
        for (Blocks b : Blocks.values()) {
            ids.put(b.name(), (int) b.getId());
        }
        return ids;
    }

    public String blockName(int id) {
        final Blocks b = Blocks.fromId((short) id);
        return b == null ? null : b.name();
    }

    /** {lower x, y, z, upper x, y, z}, or null for an empty grid. */
    public int[] bounds(SparseMatrix<Block> grid) {
        if (grid.size() == 0) {
            return null;
        }
        final Point3i lo = new Point3i();
        final Point3i hi = new Point3i();
        grid.getBounds(lo, hi);
        return new int[]{lo.x, lo.y, lo.z, hi.x, hi.y, hi.z};
    }

    // ---- tools ----

    public List<String> toolNames() {
        return Tools.names();
    }

    public boolean hasTool(String name) {
        return Tools.has(name);
    }

    public String describeTool(String name) {
        return Tools.describe(name);
    }

    /**
     * Runs a tool. With {@code grid} null it runs on the active object like the
     * menu does: an undo step, and its result replaces the active grid (or, for
     * File tools, becomes a new object). Given a grid, it only returns the result.
     */
    public SparseMatrix<Block> runTool(String name, SparseMatrix<Block> grid, List<Object> args,
            List<String> kwNames, List<Object> kwValues) {
        final Map<String, Object> kwargs = new LinkedHashMap<>();
        for (int i = 0; i < kwNames.size(); i++) {
            kwargs.put(kwNames.get(i), kwValues.get(i));
        }
        final boolean active = grid == null;
        final SparseMatrix<Block> target = active ? StarMadeLogic.getModel() : grid;
        if (target == null) {
            throw new IllegalStateException("Nothing is open to run " + name + " on.");
        }
        if (active) {
            touch(target);
        }
        final SparseMatrix<Block> result = Tools.run(name, target, args, kwargs);
        if (result == null || result == target) {
            if (active) {
                selectAfter(name, target);
            }
            return target;
        }
        if (Tools.makesNewObject(name)) {
            onEdt(() -> scene().openEntity(name, result, null));
            if (mPanel != null) {
                mPanel.getUndoer().clear(); // like the menu: no undo across objects yet
            }
        } else if (active) {
            onEdt(() -> {
                PluginUtils.handOver(StarMadeLogic.getInstance(), target, result); // keep wiring and meta
                StarMadeLogic.setModel(result);
            });
            selectAfter(name, result);
        }
        return result;
    }

    /** As the menu does: selects what the tool points at afterwards (e.g. Select Core's core), in Blocks mode. */
    private static void selectAfter(String name, SparseMatrix<Block> grid) {
        final Collection<Point3i> cells = Tools.get(name).selectAfter(grid);
        if (cells != null && !cells.isEmpty()) {
            onEdt(() -> {
                final SelectionModel sel = StarMadeLogic.getInstance().getSelection();
                sel.setMode(SelectionModel.Mode.BLOCKS);
                sel.select(cells);
            });
        }
    }

    private static SceneModel scene() {
        return StarMadeLogic.getInstance().getSceneModel();
    }

    private static void onEdt(Runnable r) {
        onEdt(() -> {
            r.run();
            return null;
        });
    }

    private static <T> T onEdt(Supplier<T> s) {
        if (EventQueue.isDispatchThread()) {
            return s.get();
        }
        final List<T> out = new ArrayList<>(1);
        try {
            EventQueue.invokeAndWait(() -> out.add(s.get()));
        } catch (InvocationTargetException e) {
            throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        }
        return out.get(0);
    }
}
