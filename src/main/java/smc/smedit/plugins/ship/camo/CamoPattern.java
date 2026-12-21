package smc.smedit.plugins.ship.camo;

import java.util.Arrays;

/**
 * Camouflage patterns: which of several colors a cell gets, from smooth noise over its position, so
 * patches run on around corners and over steps. A cell's color depends on nothing but its position and
 * the settings, so a hull painted in several goes, or added to later, has no seams.
 *
 * <p>Color 0 is the background; each one after it lies on top of those before.
 *
 * @author SMEdit3
 **/
public final class CamoPattern {

    /** Rounded patches, as woodland camouflage. */
    public static final int WOODLAND = 0;
    /** The same in squares of 3 blocks. */
    public static final int DIGITAL = 1;
    /** Wavy stripes leaning back over the hull, meeting in a V along the middle. */
    public static final int BANDS = 2;

    private static final int SAMPLES = 40_000;
    private static final int SAMPLE_REACH = 2000;

    private final int mStyle;
    private final double mScale;
    private final double mBandWidth;
    private final int mSeed;
    private final int mSquare;
    private final boolean mMirror;
    /** Cosines and sines of the turn, tilt and roll. */
    private final double[] mCos = new double[3];
    private final double[] mSin = new double[3];
    /** How high each color's noise has to be for the color to show; none for the background. */
    private final double[] mThreshold;

    /**
     * @param shares how much of the whole each color after the background takes, 0 to 1, together less than 1
     * @param scale size of the patches; 1 suits a ship of a few hundred blocks
     * @param bandWidth how much wider than usual the stripes of {@link #BANDS} are, on top of the scale
     * @param rotation degrees the pattern is rolled, then tilted, then turned on the hull, in the order
     *     {turn, tilt, roll}: turn brings its front (+z) towards +x, tilt its front up (+y), roll its top towards +x
     * @param mirror whether -x looks as +x
     */
    public CamoPattern(int style, double[] shares, double scale, double bandWidth, double[] rotation, int seed,
            boolean mirror) {
        mStyle = style;
        mScale = scale;
        mBandWidth = bandWidth;
        mSeed = seed;
        mMirror = mirror;
        mSquare = Math.max(1, (int) Math.round(3 * scale));
        for (int i = 0; i < 3; i++) {
            mCos[i] = Math.cos(Math.toRadians(rotation[i]));
            mSin[i] = Math.sin(Math.toRadians(rotation[i]));
        }
        mThreshold = new double[shares.length];
        double above = 0; // taken by the colors on top
        for (int i = shares.length - 1; i >= 0; i--) {
            if (shares[i] <= 0) {
                mThreshold[i] = Double.POSITIVE_INFINITY;
                continue;
            }
            // The colors' noises are independent, so this one also takes its part of what the others will cover.
            double part = shares[i] / (1 - above);
            double[] v = new double[SAMPLES];
            for (int n = 0; n < SAMPLES; n++) {
                v[n] = field(i, snap(sample(n, 0)), snap(sample(n, 1)), snap(sample(n, 2)));
            }
            Arrays.sort(v);
            mThreshold[i] = v[Math.clamp(Math.round((1 - part) * SAMPLES), 0, SAMPLES - 1)];
            above += shares[i];
        }
    }

    /** The color at a cell (relative to the pattern's center): 0 the background, else 1 + its place in the shares. */
    public int at(int x, int y, int z) {
        if (mMirror) {
            x = Math.abs(x);
        }
        // Digital's squares are made before rotating, so they stay in line with the blocks.
        double px = snap(x);
        double py = snap(y);
        double pz = snap(z);
        // Undo the turn, the tilt and the roll to find the place in the pattern.
        double a = mCos[0] * px - mSin[0] * pz;
        pz = mSin[0] * px + mCos[0] * pz;
        px = a;
        a = mCos[1] * py - mSin[1] * pz;
        pz = mSin[1] * py + mCos[1] * pz;
        py = a;
        a = mCos[2] * px - mSin[2] * py;
        py = mSin[2] * px + mCos[2] * py;
        px = a;
        for (int i = mThreshold.length - 1; i >= 0; i--) {
            if (mThreshold[i] != Double.POSITIVE_INFINITY && field(i, px, py, pz) > mThreshold[i]) {
                return i + 1;
            }
        }
        return 0;
    }

    private static int sample(int n, int axis) {
        return (int) (hash(n, axis, 0, 77) * 2 * SAMPLE_REACH) - SAMPLE_REACH;
    }

    private int snap(int v) {
        return mStyle == DIGITAL ? Math.floorDiv(v, mSquare) * mSquare : v;
    }

    private double field(int color, double bx, double by, double bz) {
        int s = 1 + color + (mSeed - 1) * 1000;
        boolean first = color == 0; // the colors on top come in smaller patches
        double x = bx / mScale;
        double y = by / mScale;
        double z = bz / mScale;
        switch (mStyle) {
            case WOODLAND:
                return first ? patch(x / 15, y / 11, z / 24, s) : patch(x / 11, y / 8, z / 17, s);
            case DIGITAL:
                return first ? patch(x / 13, y / 11, z / 20, s) : patch(x / 10, y / 8, z / 14, s);
            default:
                double across = z + 0.8 * y + 0.7 * Math.abs(x)
                        + 22 * (noise(x / 14, y / 14, z / 18, 7 + (mSeed - 1) * 1000) - 0.5);
                return first ? patch(across / (11 * mBandWidth), y / 40, x / 45, s)
                        : patch(across / (8 * mBandWidth), y / 34, x / 38, s);
        }
    }

    /** Noise with some finer noise in it, for ragged edges. */
    private static double patch(double x, double y, double z, int seed) {
        return 0.72 * noise(x, y, z, seed) + 0.28 * noise(x * 2.3 + 9, y * 2.3, z * 2.3, seed + 50);
    }

    /** Random values at whole coordinates, smooth between them; 0 to 1. */
    private static double noise(double x, double y, double z, int seed) {
        int a = (int) Math.floor(x);
        int b = (int) Math.floor(y);
        int c = (int) Math.floor(z);
        double u = ease(x - a);
        double v = ease(y - b);
        double w = ease(z - c);
        double sum = 0;
        for (int i = 0; i < 8; i++) {
            sum += hash(a + (i & 1), b + (i >> 1 & 1), c + (i >> 2), seed)
                    * ((i & 1) == 0 ? 1 - u : u) * ((i >> 1 & 1) == 0 ? 1 - v : v) * (i >> 2 == 0 ? 1 - w : w);
        }
        return sum;
    }

    private static double ease(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double hash(int x, int y, int z, int seed) {
        int n = x * 374761393 + y * 668265263 + z * 1274126177 + seed * 974634777;
        n = (n ^ n >>> 13) * 1274126177;
        n ^= n >>> 16;
        return (n & 0xffffff) / (double) 0xffffff;
    }
}
