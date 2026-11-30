package smc.smedit.util.lwjgl.win;

import java.util.Locale;

import smc.smedit.logic.StarMadeLogic;

/**
 * Which graphics API the 3D viewport asks for, after StarMade's
 * {@code org.schema.schine.graphicsengine.device.Backend}. The choice is a
 * <em>request</em>: {@link JGLCanvas} tries it once when the viewport is created
 * and falls back to OpenGL (then to the software renderer) if it can't start.
 * Ask the canvas which backend actually runs ({@link JGLCanvas#getActiveBackend()}).
 */
public enum Backend {
    OPENGL,
    VULKAN;

    /** Prefs key; applied on restart (the viewport picks its backend once). */
    public static final String PROP = "renderer";

    /**
     * The requested backend: {@code -Dsmedit.renderer=vulkan|opengl} wins, then the
     * persisted {@value #PROP} setting, then {@link #VULKAN}.
     */
    public static Backend requested() {
        String v = System.getProperty("smedit.renderer");
        if (v == null) {
            v = StarMadeLogic.getProps().getProperty(PROP);
        }
        return parse(v);
    }

    public static Backend parse(String v) {
        return v != null && v.trim().toLowerCase(Locale.ROOT).startsWith("opengl") ? OPENGL : VULKAN;
    }
}
