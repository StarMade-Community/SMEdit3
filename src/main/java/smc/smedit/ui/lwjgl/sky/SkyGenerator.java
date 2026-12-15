package smc.smedit.ui.lwjgl.sky;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.IntStream;

import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * Bakes a background into six cube faces on the CPU, so either backend draws it
 * as six plain textured quads.
 *
 * <p>The pieces follow StarMade's {@code StarSkyNew}:
 * <ul>
 * <li>{@link #nebula} is its procedural background ({@code G_PROD_BG}): the
 * {@code starsExt/field.frag.glsl} fractal rendered into two square textures,
 * seeded the way {@code createField()} seeds them, and wrapped onto two spheres
 * at the same fixed rotations, the second blended over the first as the
 * {@code bg} shader does. The game's colours come out of its random draw; here
 * each layer's brightness is recoloured with a preset's palette instead, so a
 * nebula can be asked for in a colour;</li>
 * <li>{@link #addStars} is its non-galaxy star field ({@code randomVector2}): a
 * spiral over the sphere with half the stars squeezed into a band.</li>
 * </ul>
 *
 * <p>Faces are in GL cube-map order (+X, -X, +Y, -Y, +Z, -Z) and orientation,
 * row 0 at the top, the same as the game's PNGs.
 */
final class SkyGenerator {

    /** Edge length of each baked face. */
    static final int FACE_SIZE = 1024;
    /** The field textures' resolution ({@code G_PROD_BG_QUALITY}). */
    private static final int FIELD_SIZE = 1024;
    private static final int FIELD_ITERATIONS = 30;
    private static final int FIELD2_ITERATIONS = 24;
    private static final int STAR_COUNT = 4096;

    private SkyGenerator() {
    }

    // ------------------------------------------------------------------
    // Cube geometry
    // ------------------------------------------------------------------

    /**
     * The direction through face {@code f} at (s, t) in [0,1], t down from the
     * face's top row: the inverse of the GL cube-map lookup.
     */
    static void faceDirection(int f, float s, float t, Vector3f out) {
        float a = 2f * s - 1f;
        float b = 2f * t - 1f;
        switch (f) {
            case 0 -> out.set(1, -b, -a);
            case 1 -> out.set(-1, -b, a);
            case 2 -> out.set(a, 1, b);
            case 3 -> out.set(a, -1, -b);
            case 4 -> out.set(a, -b, 1);
            default -> out.set(-a, -b, -1);
        }
    }

    /** The GL cube-map lookup: writes {face, s, t} for direction (x, y, z). */
    private static void faceOf(float x, float y, float z, float[] out) {
        float ax = Math.abs(x), ay = Math.abs(y), az = Math.abs(z);
        float sc, tc, ma;
        int f;
        if (ax >= ay && ax >= az) {
            ma = ax;
            f = x > 0 ? 0 : 1;
            sc = x > 0 ? -z : z;
            tc = -y;
        } else if (ay >= az) {
            ma = ay;
            f = y > 0 ? 2 : 3;
            sc = x;
            tc = y > 0 ? z : -z;
        } else {
            ma = az;
            f = z > 0 ? 4 : 5;
            sc = z > 0 ? x : -x;
            tc = -y;
        }
        out[0] = f;
        out[1] = (sc / ma + 1f) * 0.5f;
        out[2] = (tc / ma + 1f) * 0.5f;
    }

    // ------------------------------------------------------------------
    // Procedural nebula (G_PROD_BG)
    // ------------------------------------------------------------------

    /** What {@code createField()} draws from its {@code Random} before rendering. */
    private record FieldParams(float time, float[] color, float[] color2, float rotA, float rotB) {
    }

    private static FieldParams fieldParams(long seed) {
        Random r = new Random(seed);
        float time = r.nextFloat() * 10000f;
        float[] color = {r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat()};
        float[] color2 = {r.nextFloat() * 2f, r.nextFloat() * 2f, r.nextFloat() * 2f, r.nextFloat()};
        float rotA = r.nextFloat();
        float rotB = r.nextFloat();
        // The game takes whatever opacity it rolls, which now and then is an empty
        // sky; an editor background should always show something.
        color[3] = 0.55f + 0.45f * color[3];
        return new FieldParams(time, color, color2, rotA, rotB);
    }

    /**
     * Six faces of a procedural nebula sky for {@code seed}: the dense first layer
     * in {@code primary}, the wispy second layer in {@code secondary}.
     */
    static BufferedImage[] nebula(long seed, float[] primary, float[] secondary) {
        FieldParams p = fieldParams(seed);
        // The second texture is the first with the seed's time moved on by 1000.
        float[] field0 = renderField(p, p.time(), false);
        float[] field1 = renderField(p, p.time() + 1000f, true);

        // Sphere 0 turns about Y; sphere 1 is drawn inside sphere 0's matrix with two more turns.
        Matrix3f sphere0 = new Matrix3f().rotationY((float) Math.toRadians(p.rotA() * 360f));
        Matrix3f sphere1 = new Matrix3f(sphere0)
                .rotateX((float) Math.toRadians(90f + p.rotB() * 180f))
                .rotateZ((float) Math.toRadians(70f + p.rotB() * 180f));
        // World direction -> sphere-local: the inverse (transpose) of each rotation.
        Matrix3f inv0 = new Matrix3f(sphere0).transpose();
        Matrix3f inv1 = new Matrix3f(sphere1).transpose();

        // Per face pixel: how much of each layer shows. Coloured in a second pass,
        // once the whole sky's brightness is known.
        int n = FACE_SIZE * FACE_SIZE;
        float[][] dense = new float[6][n];
        float[][] wisp = new float[6][n];
        for (int f = 0; f < 6; f++) {
            int fi = f;
            IntStream.range(0, FACE_SIZE).parallel().forEach(y -> {
                Vector3f d = new Vector3f();
                Vector3f local = new Vector3f();
                float[] c0 = new float[4];
                float[] c1 = new float[4];
                for (int x = 0; x < FACE_SIZE; x++) {
                    faceDirection(fi, (x + 0.5f) / FACE_SIZE, (y + 0.5f) / FACE_SIZE, d);
                    d.normalize();
                    sampleSphere(field0, inv0.transform(d, local), c0);
                    sampleSphere(field1, inv1.transform(d, local), c1);
                    // bg shader with glBlendFunc(ONE, ONE_MINUS_SRC_ALPHA). The first
                    // field went to an RGB8 target, so it reads back opaque and simply
                    // covers the clear; the second keeps its alpha and goes over it.
                    int i = y * FACE_SIZE + x;
                    dense[fi][i] = Math.max(c0[0], Math.max(c0[1], c0[2])) * (1f - c1[3]);
                    wisp[fi][i] = Math.max(c1[0], Math.max(c1[1], c1[2]));
                }
            });
        }

        // The game's random draw ranges from faint to blown out; scale every sky so
        // its brightest parts land in the same place.
        float scale = 0.75f / Math.max(0.05f, brightPercentile(dense, wisp));
        BufferedImage[] faces = new BufferedImage[6];
        for (int f = 0; f < 6; f++) {
            int[] pixels = new int[n];
            for (int i = 0; i < n; i++) {
                float a = dense[f][i] * scale;
                float b = wisp[f][i] * scale;
                // Where the gas is thickest it burns towards white.
                float hot = Math.max(0f, a + b - 0.6f);
                hot = hot * hot * 0.6f;
                pixels[i] = rgb(
                        primary[0] * (a + 0.015f) + secondary[0] * b + hot,
                        primary[1] * (a + 0.015f) + secondary[1] * b + hot,
                        primary[2] * (a + 0.015f) + secondary[2] * b + hot);
            }
            BufferedImage face = new BufferedImage(FACE_SIZE, FACE_SIZE, BufferedImage.TYPE_INT_RGB);
            face.setRGB(0, 0, FACE_SIZE, FACE_SIZE, pixels, 0, FACE_SIZE);
            faces[f] = face;
        }
        return faces;
    }

    /** The 99.5th percentile of the two layers' combined brightness, from a sample of the sky. */
    private static float brightPercentile(float[][] dense, float[][] wisp) {
        int n = dense[0].length;
        int step = 37;
        float[] sample = new float[6 * ((n + step - 1) / step)];
        int k = 0;
        for (int f = 0; f < 6; f++) {
            for (int i = 0; i < n; i += step) {
                sample[k++] = dense[f][i] + wisp[f][i];
            }
        }
        Arrays.sort(sample, 0, k);
        return sample[(int) (k * 0.995f)];
    }

    /**
     * Where a UV sphere maps a (sphere-local, unit) direction in its texture:
     * longitude across, latitude up. Bilinear, clamped; writes premultiplied RGBA.
     */
    private static void sampleSphere(float[] field, Vector3f d, float[] out) {
        float u = (float) (0.5 + Math.atan2(d.z, d.x) / (2 * Math.PI));
        float v = (float) (0.5 + Math.asin(Math.max(-1f, Math.min(1f, d.y))) / Math.PI);
        float fx = u * FIELD_SIZE - 0.5f;
        float fy = v * FIELD_SIZE - 0.5f;
        int x0 = (int) Math.floor(fx);
        int y0 = (int) Math.floor(fy);
        float tx = fx - x0;
        float ty = fy - y0;
        for (int c = 0; c < 4; c++) {
            float a = texel(field, x0, y0, c) * (1 - tx) + texel(field, x0 + 1, y0, c) * tx;
            float b = texel(field, x0, y0 + 1, c) * (1 - tx) + texel(field, x0 + 1, y0 + 1, c) * tx;
            out[c] = a * (1 - ty) + b * ty;
        }
    }

    private static float texel(float[] field, int x, int y, int c) {
        x = Math.max(0, Math.min(FIELD_SIZE - 1, x));
        y = Math.max(0, Math.min(FIELD_SIZE - 1, y));
        return field[(y * FIELD_SIZE + x) * 4 + c];
    }

    /**
     * {@code field.frag.glsl} over a {@link #FIELD_SIZE}² target, row 0 at the
     * bottom like the FBO it was drawn into. Values are clamped to [0,1] as an
     * 8-bit target would; {@code keepAlpha} false reads back as opaque (RGB8).
     */
    private static float[] renderField(FieldParams p, float time, boolean keepAlpha) {
        float[] out = new float[FIELD_SIZE * FIELD_SIZE * 4];
        float[] color = p.color();
        float[] color2 = p.color2();
        float strength1 = (float) (7.0 + 0.03 * Math.log(1e-6 + fract(Math.sin(time) * 12000.11)));
        float strength2 = (float) (7.0 + 0.03 * Math.log(1e-6 + fract(Math.sin(time) * 4373.11)));
        float[] w1 = weights(FIELD_ITERATIONS, 0.192857);
        float[] w2 = weights(FIELD2_ITERATIONS, 0.162857);
        float sx = (float) Math.sin(time * 0.0625);
        float sy = (float) Math.sin(time * 0.083333);
        float sz = (float) Math.sin(time * 0.0078125);
        float zoom = (float) (4.0 + Math.sin(time * 0.11) * 0.2 + 0.2 + Math.sin(time * 0.15) * 0.3 + 0.4);
        float freq0 = 0.04f, freq1 = color[0], freq2 = color[1], freq3 = color[2];

        IntStream.range(0, FIELD_SIZE).parallel().forEach(py -> {
            float tcy = (py + 0.5f) / FIELD_SIZE;
            for (int px = 0; px < FIELD_SIZE; px++) {
                float tcx = (px + 0.5f) / FIELD_SIZE;
                float ux = 2f * tcx - 1f;
                float uy = 2f * tcy - 1f;

                float t = field(ux * 0.25f + 1f + 0.2f * sx, uy * 0.25f - 1.3f + 0.2f * sy, 0.2f * sz,
                        freq2 / 6f, strength1, w1);
                float v = (float) ((1 - Math.exp((Math.abs(ux) - 1) * 6)) * (1 - Math.exp((Math.abs(uy) - 1) * 6)));

                float t2 = field(ux / zoom + 2f + 0.25f * sx, uy / zoom - 1.3f + 0.25f * sy, 1.5f - 1f + 0.25f * sz,
                        freq3 * 0.25f, strength2, w2);
                float m = 0.4f + 0.6f * v; // mix(.4, 1., v)
                float c2r = m * color2[0] * t2 * t2 * t2;
                float c2g = m * color2[1] * t2 * t2 * t2 * t2;
                float c2b = m * color2[2] * t2 * freq0;
                float c2a = m * color2[3] * t2;

                float a = (float) Math.min(1.0, Math.pow(Math.abs(Math.abs(tcy - 0.5) - 0.5), 2.0) * 5.0);
                float b = (float) Math.min(1.0, Math.abs(Math.abs(tcx - 0.5) - 0.5) * 10.0);
                float k = color[3] * ((freq3 - 0.3f) + (1f - (freq3 - 0.3f)) * v); // color.a * mix(freqs[3]-.3, 1., v)

                int i = (py * FIELD_SIZE + px) * 4;
                out[i] = clamp01(a * b * (k * 1.5f * freq2 * t * t * t + color[3] * c2r));
                out[i + 1] = clamp01(a * b * (k * 1.1f * freq1 * t * t + color[3] * c2g));
                out[i + 2] = clamp01(a * b * (k * freq3 * t + color[3] * c2b));
                out[i + 3] = keepAlpha ? clamp01(a * b * (k + color[3] * c2a)) : 1f;
            }
        });
        return out;
    }

    /** {@code field()} / {@code field2()} of the shader; they differ only in their constants. */
    private static float field(float x, float y, float z, float accum, float strength, float[] w) {
        float prev = 0f;
        float tw = 0f;
        for (float wi : w) {
            float mag = x * x + y * y + z * z;
            x = Math.abs(x) / mag - 0.5f;
            y = Math.abs(y) / mag - 0.4f;
            z = Math.abs(z) / mag - 1.5f;
            accum += wi * (float) Math.exp(-strength * Math.pow(Math.abs(mag - prev), 2.2));
            tw += wi;
            prev = mag;
        }
        return Math.max(0f, 5f * accum / tw - 0.7f);
    }

    private static float[] weights(int n, double falloff) {
        float[] w = new float[n];
        for (int i = 0; i < n; i++) {
            w[i] = (float) Math.exp(-i * falloff);
        }
        return w;
    }

    // ------------------------------------------------------------------
    // Star field
    // ------------------------------------------------------------------

    /**
     * Adds {@code randomVector2}'s star field: a golden-angle spiral over the
     * sphere, with half the stars pulled towards the equator into a band.
     */
    static void addStars(BufferedImage[] faces, long seed) {
        Random r = new Random(seed ^ 0x5DEECE66DL);
        int[][] px = new int[6][];
        for (int f = 0; f < 6; f++) {
            px[f] = faces[f].getRGB(0, 0, FACE_SIZE, FACE_SIZE, null, 0, FACE_SIZE);
        }
        double incFac = Math.PI * (3.0 - Math.sqrt(5));
        double off = 2.0 / STAR_COUNT;
        double inc = 0;
        // The band runs round a random great circle, not always the cube's equator.
        Matrix3f tilt = new Matrix3f().rotationXYZ(r.nextFloat() * 6.2832f, r.nextFloat() * 6.2832f, r.nextFloat() * 6.2832f);
        Vector3f d = new Vector3f();
        float[] hit = new float[3];
        for (int k = 0; k < STAR_COUNT; k++) {
            double y = k * off - 1.0 + off / 2.0;
            double rad = Math.sqrt(1.0 - y * y);
            double phi = inc;
            inc += (0.5 + r.nextDouble()) * incFac;
            d.set((float) (Math.cos(phi) * rad), (float) (r.nextBoolean() ? y / 5.5 : y), (float) (Math.sin(phi) * rad));
            if (r.nextBoolean()) {
                d.negate();
            }
            tilt.transform(d.normalize());
            faceOf(d.x, d.y, d.z, hit);

            // Mostly faint, a few bright; brighter stars are a touch bigger and bluer.
            float lum = (float) Math.pow(r.nextFloat(), 3.0);
            float bright = 0.25f + 0.75f * lum;
            float radius = 0.6f + 1.2f * lum;
            float warm = r.nextFloat();
            float cr = bright * (warm < 0.2f ? 1.0f : warm > 0.85f ? 0.75f : 0.92f);
            float cg = bright * (warm < 0.2f ? 0.88f : 0.92f);
            float cb = bright * (warm < 0.2f ? 0.7f : warm > 0.85f ? 1.0f : 0.95f);
            splat(px[(int) hit[0]], hit[1] * FACE_SIZE, hit[2] * FACE_SIZE, radius, cr, cg, cb);
        }
        for (int f = 0; f < 6; f++) {
            faces[f].setRGB(0, 0, FACE_SIZE, FACE_SIZE, px[f], 0, FACE_SIZE);
        }
    }

    /** Adds a soft round dot at (cx, cy). */
    private static void splat(int[] px, float cx, float cy, float radius, float r, float g, float b) {
        int reach = (int) Math.ceil(radius * 2.5f);
        int x0 = (int) cx;
        int y0 = (int) cy;
        float inv = 1f / (2f * radius * radius);
        for (int y = Math.max(0, y0 - reach); y <= Math.min(FACE_SIZE - 1, y0 + reach); y++) {
            for (int x = Math.max(0, x0 - reach); x <= Math.min(FACE_SIZE - 1, x0 + reach); x++) {
                float dx = x + 0.5f - cx;
                float dy = y + 0.5f - cy;
                float k = (float) Math.exp(-(dx * dx + dy * dy) * inv);
                if (k < 0.01f) {
                    continue;
                }
                int i = y * FACE_SIZE + x;
                int p = px[i];
                px[i] = rgb(((p >> 16) & 0xFF) / 255f + r * k, ((p >> 8) & 0xFF) / 255f + g * k, (p & 0xFF) / 255f + b * k);
            }
        }
    }

    // ------------------------------------------------------------------

    private static double fract(double v) {
        return v - Math.floor(v);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static int rgb(float r, float g, float b) {
        return 0xFF000000 | ((int) (clamp01(r) * 255f + 0.5f) << 16) | ((int) (clamp01(g) * 255f + 0.5f) << 8)
                | (int) (clamp01(b) * 255f + 0.5f);
    }
}
