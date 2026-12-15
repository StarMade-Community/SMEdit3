package smc.smedit.util.lwjgl.win;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Point3f;

/**
 * One frame's sun shadow map: what casts, and the orthographic light view it is
 * drawn from. Like the game's shadow pass, the opaque lit blocks are drawn into
 * a depth map from the light first; the main pass then compares each fragment's
 * depth from the light against it and drops the sun terms where it is behind.
 *
 * <p>The light frustum is fitted around every caster's bounds, so the whole scene
 * is covered by one map with no cascades: an editor viewport frames one ship or
 * station, and its size sets the sharpness.
 */
public final class ShadowMap {

    /** One mesh to draw into the map, with its mesh-to-light-clip transform (GL conventions). */
    public record Caster(JGLObj obj, Matrix4f lightMvp) {
    }

    /**
     * @param size         the map's width and height in texels
     * @param filterRadius PCF kernel radius
     * @param lightViewProj world to light clip space, GL conventions
     * @param texelWorld   one map texel's width in world units (blocks)
     */
    public record Frame(int size, int filterRadius, Matrix4f lightViewProj, float texelWorld, List<Caster> casters) {
    }

    /** A candidate caster: an opaque lit mesh and its mesh-to-world transform. */
    public record Mesh(JGLObj obj, Matrix4f world) {
    }

    /** Margin around the casters, in blocks, so edge texels aren't clipped. */
    private static final float PAD = 1f;

    private ShadowMap() {
    }

    /** Whether {@code obj} belongs in the shadow map: lit, solid, filled geometry. */
    public static boolean casts(JGLObj obj) {
        return obj.isLit() && !MeshData.blend(obj) && !obj.isWireframe() && obj.getMode() != JGLObj.LINES;
    }

    /**
     * Fits the light frustum around {@code meshes} for light arriving from
     * {@code toLight} (world space, toward the light). Null if nothing casts.
     */
    public static Frame fit(GraphicsSettings.Shadows quality, Vector3f toLight, List<Mesh> meshes) {
        if (quality == GraphicsSettings.Shadows.OFF || meshes.isEmpty()) {
            return null;
        }
        Vector3f dir = new Vector3f(toLight).negate().normalize();
        Vector3f up = Math.abs(dir.y) > 0.99f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
        Matrix4f lightView = new Matrix4f().setLookAlong(dir, up);
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        Vector3f c = new Vector3f();
        Matrix4f toLightView = new Matrix4f();
        boolean any = false;
        for (Mesh m : meshes) {
            Point3f lo = m.obj().getLowBounds();
            Point3f hi = m.obj().getHighBounds();
            if (lo == null || hi == null) {
                continue;
            }
            lightView.mul(m.world(), toLightView);
            for (int k = 0; k < 8; k++) {
                c.set((k & 1) == 0 ? lo.x : hi.x, (k & 2) == 0 ? lo.y : hi.y, (k & 4) == 0 ? lo.z : hi.z);
                toLightView.transformPosition(c);
                minX = Math.min(minX, c.x);
                maxX = Math.max(maxX, c.x);
                minY = Math.min(minY, c.y);
                maxY = Math.max(maxY, c.y);
                minZ = Math.min(minZ, c.z);
                maxZ = Math.max(maxZ, c.z);
            }
            any = true;
        }
        if (!any) {
            return null;
        }
        // Square, so texels are square whatever way the light falls.
        float cx = (minX + maxX) / 2f, cy = (minY + maxY) / 2f;
        float half = Math.max(maxX - minX, maxY - minY) / 2f + PAD;
        // The light view looks down -z: the casters sit between z = minZ and maxZ.
        Matrix4f proj = new Matrix4f().setOrtho(cx - half, cx + half, cy - half, cy + half,
                -maxZ - PAD, -minZ + PAD);
        Matrix4f viewProj = proj.mul(lightView);
        List<Caster> casters = new ArrayList<>(meshes.size());
        for (Mesh m : meshes) {
            casters.add(new Caster(m.obj(), new Matrix4f(viewProj).mul(m.world())));
        }
        return new Frame(quality.size(), quality.filterRadius(), viewProj, 2f * half / quality.size(), casters);
    }

    /**
     * Light clip space to shadow-map lookup coordinates (uv, depth in [0,1]).
     * {@code flipY} for Vulkan, whose map is drawn with clip y pointing down.
     */
    static Matrix4f bias(boolean flipY) {
        return new Matrix4f().translation(0.5f, 0.5f, 0.5f).scale(0.5f, flipY ? -0.5f : 0.5f, 0.5f);
    }
}
