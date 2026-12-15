package smc.smedit.util.lwjgl.win;

import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;

import smc.smedit.logic.StarMadeLogic;

/**
 * How the viewport shades entities, after StarMade's graphics options
 * ({@code EngineSettings} with its {@code GraphicsPreset*} classes). The game
 * lights blocks with a sun (diffuse plus a GGX highlight) over an ambient term
 * darkened by baked occlusion; this is the editor's version of those knobs, with
 * the same named presets.
 *
 * <p>One immutable snapshot is current at a time. The render thread reads it
 * every frame, so lighting changes show at once; a change to
 * {@link #ambientOcclusion} is baked into block meshes, so listeners rebuild them.
 */
public record GraphicsSettings(Lighting lighting, AmbientOcclusion ambientOcclusion, Shadows shadows,
        boolean lightFollowsCamera, int ambientPercent, int brightnessPercent) {

    /** How faces are lit. */
    public enum Lighting {
        /** Flat texture colour, the editor's old look. */
        OFF("Off"),
        /** Sun diffuse over an ambient floor, as the game's vertex-lighting path. */
        BASIC("Basic"),
        /** Basic plus the game's GGX sun highlight. */
        FULL("Full");

        private final String label;

        Lighting(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Darkening of block corners and creases, baked per vertex like the game's occlusion. */
    public enum AmbientOcclusion {
        OFF("Off", new float[]{1f, 1f, 1f, 1f}),
        LOW("Low", new float[]{0.70f, 0.80f, 0.90f, 1f}),
        HIGH("High", new float[]{0.45f, 0.62f, 0.80f, 1f});

        private final String label;
        /** Shade by the number of open neighbours around a vertex (0..3). */
        private final float[] levels;

        AmbientOcclusion(String label, float[] levels) {
            this.label = label;
            this.levels = levels;
        }

        public float shade(int open) {
            return levels[Math.max(0, Math.min(3, open))];
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * Sun shadows from a shadow map, as the game's G_SHADOWS / G_SHADOW_QUALITY: the
     * map's resolution, and how many depth comparisons soften each edge (PCF).
     */
    public enum Shadows {
        OFF("Off", 0, 0),
        LOW("Low", 1024, 0),
        MEDIUM("Medium", 2048, 1),
        HIGH("High", 4096, 2);

        private final String label;
        private final int size;
        private final int filterRadius;

        Shadows(String label, int size, int filterRadius) {
            this.label = label;
            this.size = size;
            this.filterRadius = filterRadius;
        }

        /** Shadow map width and height in texels; 0 when off. */
        public int size() {
            return size;
        }

        /** PCF kernel radius: (2r+1)² filtered taps per fragment. */
        public int filterRadius() {
            return filterRadius;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /** Named bundles, after the game's Very Low .. Ultra; CUSTOM is whatever was hand-edited. */
    public enum Preset {
        VERY_LOW("Very Low", Lighting.OFF, AmbientOcclusion.OFF, Shadows.OFF),
        LOW("Low", Lighting.BASIC, AmbientOcclusion.OFF, Shadows.OFF),
        MEDIUM("Medium", Lighting.BASIC, AmbientOcclusion.LOW, Shadows.LOW),
        HIGH("High", Lighting.FULL, AmbientOcclusion.LOW, Shadows.MEDIUM),
        ULTRA("Ultra", Lighting.FULL, AmbientOcclusion.HIGH, Shadows.HIGH),
        CUSTOM("Custom", null, null, null);

        private final String label;
        private final Lighting lighting;
        private final AmbientOcclusion ao;
        private final Shadows shadows;

        Preset(String label, Lighting lighting, AmbientOcclusion ao, Shadows shadows) {
            this.label = label;
            this.lighting = lighting;
            this.ao = ao;
            this.shadows = shadows;
        }

        /** The preset's settings, keeping {@code base}'s light direction and levels; CUSTOM returns base. */
        public GraphicsSettings apply(GraphicsSettings base) {
            if (this == CUSTOM) {
                return base;
            }
            return new GraphicsSettings(lighting, ao, shadows, base.lightFollowsCamera, DEFAULT_AMBIENT, DEFAULT_BRIGHTNESS);
        }

        /** The preset {@code s} matches, or CUSTOM. */
        public static Preset of(GraphicsSettings s) {
            for (Preset p : values()) {
                if (p != CUSTOM && p.lighting == s.lighting && p.ao == s.ambientOcclusion && p.shadows == s.shadows
                        && s.ambientPercent == DEFAULT_AMBIENT && s.brightnessPercent == DEFAULT_BRIGHTNESS) {
                    return p;
                }
            }
            return CUSTOM;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static final int DEFAULT_AMBIENT = 35;
    public static final int DEFAULT_BRIGHTNESS = 100;
    /** The High preset, with the light over the viewer's shoulder. */
    public static final GraphicsSettings DEFAULT =
            new GraphicsSettings(Lighting.FULL, AmbientOcclusion.LOW, Shadows.MEDIUM, true, DEFAULT_AMBIENT, DEFAULT_BRIGHTNESS);

    private static final String P_LIGHTING = "gfx.lighting";
    private static final String P_AO = "gfx.ao";
    private static final String P_SHADOWS = "gfx.shadows";
    private static final String P_CAMERA_LIGHT = "gfx.light.camera";
    private static final String P_AMBIENT = "gfx.ambient";
    private static final String P_BRIGHTNESS = "gfx.brightness";

    private static volatile GraphicsSettings sCurrent;
    private static final List<Runnable> sListeners = new CopyOnWriteArrayList<>();

    public GraphicsSettings {
        if (shadows == null) {
            shadows = Shadows.OFF;
        }
        ambientPercent = Math.max(0, Math.min(100, ambientPercent));
        brightnessPercent = Math.max(25, Math.min(200, brightnessPercent));
    }

    public Preset preset() {
        return Preset.of(this);
    }

    /** The settings in force, loaded from the prefs on first use. */
    public static GraphicsSettings current() {
        GraphicsSettings s = sCurrent;
        if (s == null) {
            s = load(StarMadeLogic.getProps());
            sCurrent = s;
        }
        return s;
    }

    /** Makes {@code s} current, saves it to the prefs, and notifies listeners if anything changed. */
    public static void set(GraphicsSettings s) {
        GraphicsSettings old = current();
        sCurrent = s;
        Properties p = StarMadeLogic.getProps();
        p.setProperty(P_LIGHTING, s.lighting.name().toLowerCase(Locale.ROOT));
        p.setProperty(P_AO, s.ambientOcclusion.name().toLowerCase(Locale.ROOT));
        p.setProperty(P_SHADOWS, s.shadows.name().toLowerCase(Locale.ROOT));
        p.setProperty(P_CAMERA_LIGHT, String.valueOf(s.lightFollowsCamera));
        p.setProperty(P_AMBIENT, String.valueOf(s.ambientPercent));
        p.setProperty(P_BRIGHTNESS, String.valueOf(s.brightnessPercent));
        if (!s.equals(old)) {
            for (Runnable r : sListeners) {
                r.run();
            }
        }
    }

    /** Called (on the caller's thread) after the settings change. */
    public static void addListener(Runnable r) {
        sListeners.add(r);
    }

    public static void removeListener(Runnable r) {
        sListeners.remove(r);
    }

    static GraphicsSettings load(Properties p) {
        GraphicsSettings d = DEFAULT;
        return new GraphicsSettings(
                parse(Lighting.class, p.getProperty(P_LIGHTING), d.lighting),
                parse(AmbientOcclusion.class, p.getProperty(P_AO), d.ambientOcclusion),
                parse(Shadows.class, p.getProperty(P_SHADOWS), d.shadows),
                !"false".equalsIgnoreCase(p.getProperty(P_CAMERA_LIGHT, "true")),
                parseInt(p.getProperty(P_AMBIENT), d.ambientPercent),
                parseInt(p.getProperty(P_BRIGHTNESS), d.brightnessPercent));
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String v, E def) {
        if (v == null) {
            return def;
        }
        try {
            return Enum.valueOf(type, v.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return def;
        }
    }

    private static int parseInt(String v, int def) {
        try {
            return v == null ? def : Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
