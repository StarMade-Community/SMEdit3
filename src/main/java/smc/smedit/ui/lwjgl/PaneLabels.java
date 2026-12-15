package smc.smedit.ui.lwjgl;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.Map;

import smc.smedit.util.jgl.obj.JGLPane;
import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.util.lwjgl.win.JGLTextureCache;

/**
 * The quad view's pane name tags ("Top", "Persp", …): each a small text image
 * on a quad the renderer pins to its pane's top-left corner. Built once per name
 * and shared, as both backends upload a texture the first time it's drawn.
 */
final class PaneLabels {

    /** Texture ids for the tags (clear of the block atlas, skyboxes and LOD models). */
    private static final int TEXTURE_ID_BASE = 800_000;
    /** The image is drawn at this multiple of its on-screen size, so it stays sharp on HiDPI screens. */
    private static final int OVERSAMPLE = 2;
    private static final int PAD_X = 6;
    private static final int PAD_Y = 3;

    private static final Map<String, JGLPane.Label> sLabels = new HashMap<>();
    private static int sNextId = TEXTURE_ID_BASE;

    private PaneLabels() {
    }

    /** The tag for {@code name}, made on first use. Call on the EDT. */
    static JGLPane.Label get(String name) {
        return sLabels.computeIfAbsent(name, PaneLabels::make);
    }

    private static JGLPane.Label make(String name) {
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 12 * OVERSAMPLE);
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D pg = probe.createGraphics();
        FontMetrics fm = pg.getFontMetrics(font);
        pg.dispose();
        int w = fm.stringWidth(name) + 2 * PAD_X * OVERSAMPLE;
        int h = fm.getAscent() + fm.getDescent() + 2 * PAD_Y * OVERSAMPLE;

        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        // A dark rounded backing keeps the tag readable over any background.
        g.setColor(new Color(0f, 0f, 0f, 0.55f));
        g.fillRoundRect(0, 0, w, h, 6 * OVERSAMPLE, 6 * OVERSAMPLE);
        g.setFont(font);
        g.setColor(new Color(0.92f, 0.94f, 0.97f));
        g.drawString(name, PAD_X * OVERSAMPLE, PAD_Y * OVERSAMPLE + fm.getAscent());
        g.dispose();

        int id = sNextId++;
        JGLTextureCache.register(id, img);

        float qw = w / (float) OVERSAMPLE;
        float qh = h / (float) OVERSAMPLE;
        JGLObj quad = new JGLObj();
        quad.setMode(JGLObj.QUADS);
        // Texture rows are stored bottom row first, so v = 0 is the image's bottom edge.
        quad.setVertices(new float[]{0, 0, 0, qw, 0, 0, qw, qh, 0, 0, qh, 0});
        quad.setTextures(new float[]{0, 0, 1, 0, 1, 1, 0, 1});
        quad.setIndices(new int[]{0, 1, 2, 3});
        quad.setTextureID(id);
        quad.setTransparent(true);
        quad.setOnTop(true);
        return new JGLPane.Label(quad, qw, qh);
    }
}
