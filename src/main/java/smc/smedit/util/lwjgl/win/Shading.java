package smc.smedit.util.lwjgl.win;

import java.util.Arrays;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import smc.smedit.util.jgl.obj.tri.JGLObj;

/**
 * The per-draw lighting inputs both backends hand their shader, as four vec4s:
 * <ol>
 * <li>{@code light}: xyz the unit direction to the light in the mesh's own space,
 *     w the {@link GraphicsSettings.Lighting} ordinal (0 = unlit)</li>
 * <li>{@code eye}: xyz the eye position in mesh space with w = 1, or for an
 *     orthographic view the direction to the eye with w = 0</li>
 * <li>{@code params}: x ambient, y diffuse gain, z specular strength, w brightness</li>
 * <li>{@code shadow}: x 1 if this draw samples the shadow map, y one map texel in
 *     uv, z the normal offset in mesh units, w the PCF radius</li>
 * </ol>
 * plus, for shadowed draws, the mesh-to-shadow-map matrix ({@link #shadowMatrix}).
 * Lighting runs in mesh space so no normal matrix is needed: the fragment shader
 * takes a flat face normal from its position derivatives (blocks are faceted, so
 * flat normals are the correct ones) and turns it toward the eye, which also
 * covers the double-sided faces of shaped blocks.
 */
public final class Shading {

    public static final int FLOATS = 16;

    /** Over the viewer's left shoulder, in eye space: every view the camera takes is lit. */
    private static final Vector3f CAMERA_LIGHT = new Vector3f(-0.4f, 0.65f, 0.65f).normalize();
    /** A fixed sun high over the +X/+Z side, in world space. */
    private static final Vector3f SUN = new Vector3f(0.45f, 0.8f, 0.4f).normalize();
    /** StarMade's cube shader boosts N.L by 1.3 before clamping, so faces near the sun saturate. */
    private static final float DIFFUSE_GAIN = 1.3f;
    /** How far along its normal a fragment is pushed before the shadow lookup, in map texels (against acne). */
    private static final float NORMAL_OFFSET_TEXELS = 1.5f;

    private final GraphicsSettings mSettings;
    /** The light direction in eye space for this frame. */
    private final Vector3f mLightEye;
    /** The light direction in world space for this frame. */
    private final Vector3f mLightWorld;
    private final Matrix4f mInverseView;
    private final boolean mOrtho;
    private ShadowMap.Frame mShadows;
    /** Eye space to light clip space, while {@link #mShadows} is set. */
    private Matrix4f mShadowFromEye;

    /**
     * @param settings the frame's settings, or null for an unlit frame
     * @param view     the camera's world-to-eye transform
     */
    public Shading(GraphicsSettings settings, Matrix4f view, boolean ortho) {
        mSettings = settings;
        mOrtho = ortho;
        mInverseView = new Matrix4f(view).invert();
        Matrix3f viewRot = new Matrix3f(view);
        if (settings == null || settings.lightFollowsCamera()) {
            mLightEye = new Vector3f(CAMERA_LIGHT);
            mLightWorld = new Matrix3f(viewRot).invert().transform(new Vector3f(CAMERA_LIGHT)).normalize();
        } else {
            mLightWorld = new Vector3f(SUN);
            mLightEye = viewRot.transform(new Vector3f(SUN)).normalize();
        }
    }

    /**
     * A view lit from a given world direction: another pane of the same frame,
     * sharing the first view's light so one shadow map serves both.
     */
    public Shading(GraphicsSettings settings, Matrix4f view, boolean ortho, Vector3f lightWorld) {
        mSettings = settings;
        mOrtho = ortho;
        mInverseView = new Matrix4f(view).invert();
        mLightWorld = new Vector3f(lightWorld).normalize();
        mLightEye = new Matrix3f(view).transform(new Vector3f(mLightWorld)).normalize();
    }

    /** An unlit frame, for draws that never shade (the sky). */
    public static Shading unlit() {
        return new Shading(null, new Matrix4f(), false);
    }

    /** Whether lit meshes are shaded this frame (so shadows are worth drawing). */
    public boolean isLighting() {
        return mSettings != null && mSettings.lighting() != GraphicsSettings.Lighting.OFF;
    }

    /** World-space direction toward the light. */
    public Vector3f lightWorld() {
        return new Vector3f(mLightWorld);
    }

    /** Lit draws this frame sample {@code frame}'s map (null: no shadows). */
    public void setShadows(ShadowMap.Frame frame) {
        mShadows = frame;
        mShadowFromEye = frame == null ? null : new Matrix4f(frame.lightViewProj()).mul(mInverseView);
    }

    public ShadowMap.Frame shadows() {
        return mShadows;
    }

    /** Writes the draw's four vec4s into {@code out} (length {@link #FLOATS}). */
    public float[] params(JGLObj obj, boolean lines, Matrix4f modelView, float[] out) {
        GraphicsSettings s = mSettings;
        Arrays.fill(out, 0f);
        if (s == null || !obj.isLit() || lines || s.lighting() == GraphicsSettings.Lighting.OFF) {
            out[11] = 1f;
            return out;
        }
        Matrix3f toMesh = new Matrix3f(modelView).invert();
        Vector3f l = toMesh.transform(new Vector3f(mLightEye)).normalize();
        out[0] = l.x;
        out[1] = l.y;
        out[2] = l.z;
        out[3] = s.lighting().ordinal();
        if (mOrtho) {
            Vector3f e = toMesh.transform(new Vector3f(0, 0, 1)).normalize();
            out[4] = e.x;
            out[5] = e.y;
            out[6] = e.z;
            out[7] = 0f;
        } else {
            Vector3f e = new Matrix4f(modelView).invert().transformPosition(new Vector3f());
            out[4] = e.x;
            out[5] = e.y;
            out[6] = e.z;
            out[7] = 1f;
        }
        out[8] = s.ambientPercent() / 100f;
        out[9] = DIFFUSE_GAIN;
        out[10] = s.lighting() == GraphicsSettings.Lighting.FULL ? 1f : 0f;
        out[11] = s.brightnessPercent() / 100f;
        ShadowMap.Frame f = mShadows;
        if (f != null) {
            out[12] = 1f;
            out[13] = 1f / f.size();
            out[14] = f.texelWorld() * NORMAL_OFFSET_TEXELS;
            out[15] = f.filterRadius();
        }
        return out;
    }

    /**
     * Mesh space to shadow-map lookup (uv, depth) for a draw at {@code modelView};
     * identity when there are no shadows. {@code flipY} for Vulkan's map.
     */
    public Matrix4f shadowMatrix(Matrix4f modelView, boolean flipY, Matrix4f out) {
        if (mShadowFromEye == null) {
            return out.identity();
        }
        return ShadowMap.bias(flipY).mul(mShadowFromEye).mul(modelView, out);
    }
}
