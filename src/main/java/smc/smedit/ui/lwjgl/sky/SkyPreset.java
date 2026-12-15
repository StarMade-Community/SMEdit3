package smc.smedit.ui.lwjgl.sky;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.vecmath.Color4f;

/**
 * The viewport backgrounds: a plain dark or light clear colour, or StarMade's
 * procedural nebula sky ({@code StarSkyNew}'s {@code G_PROD_BG} field, see
 * {@link SkyGenerator#nebula}) in one of several colours, with the game's star
 * field over it.
 */
public enum SkyPreset {
    DARK("No Background (Dark)", new Color4f(0f, 0f, 0f, 0f), null, null),
    LIGHT("No Background (Light)", new Color4f(0.80f, 0.82f, 0.85f, 1f), null, null),
    NEBULA_RED("Nebula (Red)", null, new float[]{1.00f, 0.22f, 0.10f}, new float[]{1.00f, 0.55f, 0.22f}),
    NEBULA_GOLD("Nebula (Gold)", null, new float[]{1.00f, 0.55f, 0.12f}, new float[]{1.00f, 0.85f, 0.45f}),
    NEBULA_GREEN("Nebula (Green)", null, new float[]{0.20f, 0.85f, 0.35f}, new float[]{0.65f, 1.00f, 0.40f}),
    NEBULA_TEAL("Nebula (Teal)", null, new float[]{0.08f, 0.70f, 0.75f}, new float[]{0.35f, 0.60f, 1.00f}),
    NEBULA_BLUE("Nebula (Blue)", null, new float[]{0.18f, 0.38f, 1.00f}, new float[]{0.60f, 0.40f, 1.00f}),
    NEBULA_PURPLE("Nebula (Purple)", null, new float[]{0.58f, 0.18f, 0.95f}, new float[]{1.00f, 0.30f, 0.62f});

    /** Prefs key for the background the viewport starts with. */
    public static final String PROP = "viewport.background";
    /** Prefs value: a random nebula colour on each start. */
    public static final String RANDOM = "random";

    private final String mLabel;
    private final Color4f mClear;
    private final float[] mPrimary;
    private final float[] mSecondary;

    SkyPreset(String label, Color4f clear, float[] primary, float[] secondary) {
        mLabel = label;
        mClear = clear;
        mPrimary = primary;
        mSecondary = secondary;
    }

    public String getLabel() {
        return mLabel;
    }

    @Override
    public String toString() {
        return mLabel;
    }

    /** The prefs value for this preset. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Whether this is a nebula sky rather than a plain clear colour. */
    public boolean isNebula() {
        return mPrimary != null;
    }

    /** The colour the viewport clears to: this preset's own, or black behind a sky. */
    public Color4f clearColor() {
        return new Color4f(mClear != null ? mClear : DARK.mClear);
    }

    /** The colour of the nebula's dense gas (the first field layer). */
    float[] primary() {
        return mPrimary;
    }

    /** The colour of its wisps (the second field layer). */
    float[] secondary() {
        return mSecondary;
    }

    /** A random nebula colour. */
    public static SkyPreset random(Random r) {
        List<SkyPreset> skies = new ArrayList<>();
        for (SkyPreset p : values()) {
            if (p.isNebula()) {
                skies.add(p);
            }
        }
        return skies.get(r.nextInt(skies.size()));
    }

    /** Parses a prefs value; null (meaning random) for {@link #RANDOM}, missing or unknown values. */
    public static SkyPreset parse(String v) {
        if (v != null) {
            for (SkyPreset p : values()) {
                if (p.id().equalsIgnoreCase(v.trim())) {
                    return p;
                }
            }
        }
        return null;
    }

    /** The configured default; null means random. */
    public static SkyPreset configuredDefault() {
        return parse(StarMadeLogic.getProps().getProperty(PROP, RANDOM));
    }
}
