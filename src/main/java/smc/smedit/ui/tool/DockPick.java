package smc.smedit.ui.tool;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JOptionPane;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneModel.RailSpot;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.logic.RailPose;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.lwjgl.LWJGLRenderPanel;
import smc.smedit.ui.lwjgl.PickResult;
import smc.smedit.vecmath.Matrix4f;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Vector3f;

/**
 * Docking an object onto a rail in the viewport, two ways: "Dock to rail…" (the next click on a
 * highlighted rail docks the object there; Esc cancels), and dragging a docked object with the
 * Move tool (it snaps to the nearest free rail and docks there on release). Free rails are
 * outlined while either is going on, with a box where the object would land.
 */
public final class DockPick {

    /** How far (blocks) a dragged docker may be from a rail for it to snap there. */
    private static final float SNAP_RANGE = 3f;

    private static final DockPick INSTANCE = new DockPick();

    public static DockPick get() {
        return INSTANCE;
    }

    private SceneObject mChild;
    private List<RailSpot> mSpots;
    private RailSpot mTarget;
    private boolean mPicking;
    /** Run if click-to-dock is cancelled (e.g. remove an object loaded only to be docked), or null. */
    private Runnable mOnCancel;
    /** While dragging: the docker's world position at the start, and each spot's contact cell. */
    private Point3f mDockerWorld;
    private List<Point3f> mSpotWorld;
    private final List<Runnable> mListeners = new ArrayList<>();

    private DockPick() {
    }

    /** Called when click-to-dock starts or stops (e.g. to relabel its button). */
    public void addListener(Runnable r) {
        mListeners.add(r);
    }

    public boolean isPicking() {
        return mPicking;
    }

    // ---- click a rail ----

    /** Starts click-to-dock for {@code child}: free rails are outlined until one is clicked or Esc. */
    public void start(SceneObject child, RenderPanel panel) {
        start(child, panel, null, null);
    }

    /**
     * As {@link #start(SceneObject, RenderPanel)}, offering only {@code onto}'s rails when it isn't
     * null; {@code onCancel} runs if no rail is picked (Esc, Cancel, or nothing to dock on). Returns
     * whether picking started.
     */
    public boolean start(SceneObject child, RenderPanel panel, SceneObject onto, Runnable onCancel) {
        List<RailSpot> spots = model().railSpots(child);
        if (onto != null) {
            spots.removeIf(s -> s.parent() != onto);
        }
        String problem = null;
        if (spots.isEmpty()) {
            problem = "There are no free rails " + (onto == null ? "" : "on \"" + onto.getName() + "\" ")
                    + "to dock \"" + child.getName() + "\" on.\nA rail needs an empty cell in front of it.";
        } else if (model().dockerFor(child, spots.get(0)) == null) {
            problem = "\"" + child.getName() + "\" has no rail docker block to dock with.";
        }
        if (problem != null) {
            JOptionPane.showMessageDialog(panel, problem, "Dock", JOptionPane.INFORMATION_MESSAGE);
            if (onCancel != null) {
                onCancel.run();
            }
            return false;
        }
        mChild = child;
        mSpots = spots;
        mTarget = null;
        mPicking = true;
        mOnCancel = onCancel;
        panel.showDocking(mSpots, null, null, null);
        fire();
        return true;
    }

    public void cancel(RenderPanel panel) {
        if (!mPicking) {
            return;
        }
        Runnable onCancel = mOnCancel;
        clear(panel);
        fire();
        if (onCancel != null) {
            onCancel.run();
        }
    }

    /** How near (pixels) the cursor must be to a rail's outline to pick it when the hull hides it. */
    private static final float PICK_RADIUS = 14f;

    /** Hovering: picks out the rail under the cursor and shows where the object would land. */
    public void hover(LWJGLRenderPanel panel, double x, double y) {
        RailSpot t = spotAt(panel, x, y);
        if (t != mTarget) {
            mTarget = t;
            panel.showDocking(mSpots, t, mChild, t == null ? null : model().dockedTransform(mChild, t));
        }
    }

    /** A click while picking: docks on the rail under the cursor (anything else is ignored). */
    public void click(LWJGLRenderPanel panel, double x, double y) {
        RailSpot t = spotAt(panel, x, y);
        if (t == null) {
            return;
        }
        SceneObject child = mChild;
        Runnable onCancel = mOnCancel;
        clear(panel);
        fire();
        if (!dock(panel, child, t) && onCancel != null) {
            onCancel.run(); // it couldn't dock (e.g. not a ship): treat as cancelled
        }
    }

    /**
     * The rail under the cursor: the one the pick ray hits, else (the outlines show through the
     * hull) the one whose outline is nearest the cursor on screen, within {@link #PICK_RADIUS}.
     */
    private RailSpot spotAt(LWJGLRenderPanel panel, double x, double y) {
        PickResult pr = panel.pickScene(x, y);
        if (pr != null && pr.object != null) {
            for (RailSpot s : mSpots) {
                if (s.parent() == pr.object && s.rail().pos().equals(pr.cell)) {
                    return s;
                }
            }
        }
        RailSpot best = null;
        double bestDist = PICK_RADIUS * PICK_RADIUS;
        for (RailSpot s : mSpots) {
            Point3f w = world(s.parent().getTransform(), s.rail().pos());
            float[] at = panel.toScreen(w.x, w.y, w.z);
            if (at == null || at[2] < 0f || at[2] > 1f) {
                continue; // behind the eye or past the far plane
            }
            double d = (at[0] - x) * (at[0] - x) + (at[1] - y) * (at[1] - y);
            if (d < bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }

    // ---- drag along rails ----

    /** Whether a Move drag of {@code obj} should snap to rails: it sits on one. */
    public static boolean snaps(SceneObject obj) {
        SceneModel sm = model();
        return obj != null && sm != null && sm.railDock(obj) != null;
    }

    public void beginDrag(SceneObject child, RenderPanel panel) {
        RailPose.Dock d = model().railDock(child);
        mChild = child;
        mSpots = model().railSpots(child);
        mTarget = null;
        mDockerWorld = world(child.getTransform(), d.docker().pos());
        mSpotWorld = new ArrayList<>();
        for (RailSpot s : mSpots) {
            mSpotWorld.add(world(s.parent().getTransform(), RailPose.dockingCell(s.rail())));
        }
        panel.showDocking(mSpots, null, null, null);
    }

    /** Drag by {@code offset} (world): snaps to the free rail nearest the moved docker, if any is close. */
    public void drag(RenderPanel panel, Vector3f offset) {
        Point3f at = new Point3f(mDockerWorld.x + offset.x, mDockerWorld.y + offset.y, mDockerWorld.z + offset.z);
        RailSpot best = null;
        double bestDist = SNAP_RANGE * SNAP_RANGE;
        for (int i = 0; i < mSpots.size(); i++) {
            double d = mSpotWorld.get(i).distanceSquared(at);
            if (d <= bestDist) {
                bestDist = d;
                best = mSpots.get(i);
            }
        }
        if (best != mTarget) {
            mTarget = best;
            panel.showDocking(mSpots, best, mChild, best == null ? null : model().dockedTransform(mChild, best));
        }
    }

    /** Release: docks on the snapped rail (if it's a different one); otherwise the object stays put. */
    public void endDrag(RenderPanel panel) {
        SceneObject child = mChild;
        RailSpot t = mTarget;
        clear(panel);
        RailPose.Dock now = child == null ? null : model().railDock(child);
        if (t != null && (now == null || !t.rail().pos().equals(now.rail().pos())
                || t.parent() != model().getScene().objectById(child.getDockParentId()))) {
            dock(panel, child, t);
        }
    }

    // ---- shared ----

    private static boolean dock(RenderPanel panel, SceneObject child, RailSpot spot) {
        try {
            model().dockTo(child, spot);
            panel.updateTiles();
            return true;
        } catch (IOException e) {
            JOptionPane.showMessageDialog(panel, e.getMessage(), "Dock", JOptionPane.WARNING_MESSAGE);
            return false;
        }
    }

    private void clear(RenderPanel panel) {
        mPicking = false;
        mOnCancel = null;
        mChild = null;
        mSpots = null;
        mTarget = null;
        mSpotWorld = null;
        panel.showDocking(null, null, null, null);
    }

    private void fire() {
        for (Runnable r : new ArrayList<>(mListeners)) {
            r.run();
        }
    }

    private static Point3f world(Matrix4f m, Point3i p) {
        Point3f w = new Point3f(p.x, p.y, p.z);
        m.transform(w);
        return w;
    }

    private static SceneModel model() {
        return StarMadeLogic.getInstance().getSceneModel();
    }
}
