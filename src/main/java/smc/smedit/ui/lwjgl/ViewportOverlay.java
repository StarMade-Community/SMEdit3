package smc.smedit.ui.lwjgl;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.BooleanSupplier;

import smc.smedit.util.jgl.obj.JGLPane;
import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.util.lwjgl.win.JGLTextureCache;

/**
 * The viewport's quick-action strip: a row of semi-transparent icon buttons
 * (grid, shading, camera, …) pinned to the canvas's top-right corner. The
 * surface is heavyweight, so Swing can't paint over it: the strip is a texture
 * on one quad the renderer draws last, repainted when a button's state or the
 * hover changes, and the mouse adapter hit-tests it before the tools see a click.
 *
 * <p>Everything here runs on the EDT; the renderer only reads {@link #label()}.
 */
public final class ViewportOverlay {

    /** Paints an icon in a 16 x 16 box; the graphics is already scaled and translated to it. */
    @FunctionalInterface
    public interface Glyph {
        void paint(Graphics2D g, Color ink);
    }

    /**
     * One button. {@code selected} null makes a plain push button; {@code groupStart}
     * begins a new pill (a visual group, e.g. the three shading modes).
     */
    public record Action(String tip, Glyph glyph, BooleanSupplier selected, BooleanSupplier enabled,
            Runnable run, boolean groupStart) {
    }

    /** Clear of the block atlas, skyboxes, LOD models and the pane tags. */
    private static final int TEXTURE_ID = 799_990;
    private static final int OVERSAMPLE = 2;
    /** Logical pixels. */
    private static final int BTN = 24;
    private static final int GAP = 2;
    private static final int GROUP_GAP = 6;
    private static final int PAD = 3;
    private static final int TIP_GAP = 4;
    private static final int TIP_H = 20;
    private static final int MIN_W = 200;
    /** Between the strip and its pane's corner. */
    public static final int MARGIN = 6;
    /** The whole strip's opacity while the mouse is elsewhere. */
    private static final float IDLE_ALPHA = 0.6f;

    private static final Color PILL = new Color(0f, 0f, 0f, 0.45f);
    private static final Color HOVER = new Color(1f, 1f, 1f, 0.2f);
    private static final Color SELECTED = new Color(0.35f, 0.62f, 1f, 0.85f);
    private static final Color INK = new Color(0.94f, 0.95f, 0.97f);
    private static final Color INK_OFF = new Color(0.94f, 0.95f, 0.97f, 0.3f);

    private List<Action> mActions = List.of();
    /** Each button's left edge, in image pixels from the left (logical). */
    private int[] mButtonX = new int[0];
    private int mWidth;
    private int mHeight;
    private int mStripW;
    private JGLPane.Label mLabel;
    private int mHover = -1;
    private boolean mStripHover;
    private String mDrawnKey;

    /** Replaces the buttons. */
    public void setActions(List<Action> actions) {
        mActions = List.copyOf(actions);
        mButtonX = new int[mActions.size()];
        int x = 0;
        for (int i = 0; i < mActions.size(); i++) {
            if (i > 0) {
                x += mActions.get(i).groupStart() ? PAD + GROUP_GAP + PAD : GAP;
            } else {
                x += PAD;
            }
            mButtonX[i] = x;
            x += BTN;
        }
        mStripW = mActions.isEmpty() ? 0 : x + PAD;
        mWidth = Math.max(mStripW, MIN_W);
        mHeight = BTN + 2 * PAD + TIP_GAP + TIP_H;
        // The strip sits on the image's right edge, like the corner it's pinned to.
        int shift = mWidth - mStripW;
        for (int i = 0; i < mButtonX.length; i++) {
            mButtonX[i] += shift;
        }
        mLabel = mActions.isEmpty() ? null : new JGLPane.Label(quad(mWidth, mHeight), mWidth, mHeight);
        mHover = -1;
        mDrawnKey = null;
        refresh();
    }

    /** The quad the renderer pins to the top-right corner; null with no buttons. */
    public JGLPane.Label label() {
        return mLabel;
    }

    /**
     * The button at a point, or -1. {@code x, y} are in the pane's pixels with a
     * top-left origin, {@code paneW} its width (the strip hugs its right edge).
     */
    public int buttonAt(int x, int y, int paneW) {
        int ix = x - (paneW - MARGIN - mWidth);
        int iy = y - MARGIN;
        if (iy < PAD || iy >= PAD + BTN) {
            return -1;
        }
        for (int i = 0; i < mButtonX.length; i++) {
            if (ix >= mButtonX[i] && ix < mButtonX[i] + BTN) {
                return i;
            }
        }
        return -1;
    }

    /** Whether a point (as {@link #buttonAt}) is over the strip's pills. */
    private boolean overStrip(int x, int y, int paneW) {
        int ix = x - (paneW - MARGIN - mWidth);
        int iy = y - MARGIN;
        return iy >= 0 && iy < BTN + 2 * PAD && ix >= mWidth - mStripW && ix < mWidth;
    }

    /**
     * Tracks the mouse (null: it left the viewport). Returns whether it's over a
     * button, i.e. whether the viewport's own hover feedback should stand down.
     */
    public boolean hover(int x, int y, int paneW, boolean inside) {
        int over = inside ? buttonAt(x, y, paneW) : -1;
        mHover = over;
        mStripHover = inside && overStrip(x, y, paneW);
        refresh();
        return over >= 0;
    }

    /** Runs the button under a press, if any; returns whether the press was the strip's. */
    public boolean press(int x, int y, int paneW) {
        int i = buttonAt(x, y, paneW);
        if (i < 0) {
            return false;
        }
        Action a = mActions.get(i);
        if (a.enabled() == null || a.enabled().getAsBoolean()) {
            a.run().run();
        }
        refresh();
        return true;
    }

    /** Repaints the strip if a button's state or the hover changed since it was last drawn. */
    public void refresh() {
        if (mLabel == null) {
            return;
        }
        StringBuilder key = new StringBuilder().append(mHover).append(mStripHover ? 'h' : '-');
        for (Action a : mActions) {
            key.append(enabled(a) ? 'e' : 'd').append(selected(a) ? 's' : '-');
        }
        String k = key.toString();
        if (k.equals(mDrawnKey)) {
            return;
        }
        mDrawnKey = k;
        JGLTextureCache.register(TEXTURE_ID, paint());
    }

    private static boolean enabled(Action a) {
        return a.enabled() == null || a.enabled().getAsBoolean();
    }

    private static boolean selected(Action a) {
        return a.selected() != null && a.selected().getAsBoolean();
    }

    private BufferedImage paint() {
        BufferedImage img = new BufferedImage(mWidth * OVERSAMPLE, mHeight * OVERSAMPLE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(OVERSAMPLE, OVERSAMPLE);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, mStripHover ? 1f : IDLE_ALPHA));

        // A dark pill behind each group keeps the icons readable over any background.
        g.setColor(PILL);
        int start = 0;
        for (int i = 1; i <= mActions.size(); i++) {
            if (i == mActions.size() || mActions.get(i).groupStart()) {
                int x0 = mButtonX[start] - PAD;
                int x1 = mButtonX[i - 1] + BTN + PAD;
                g.fillRoundRect(x0, 0, x1 - x0, BTN + 2 * PAD, 10, 10);
                start = i;
            }
        }

        for (int i = 0; i < mActions.size(); i++) {
            Action a = mActions.get(i);
            boolean on = enabled(a);
            int x = mButtonX[i];
            if (on && selected(a)) {
                g.setColor(SELECTED);
                g.fillRoundRect(x, PAD, BTN, BTN, 7, 7);
            } else if (on && i == mHover) {
                g.setColor(HOVER);
                g.fillRoundRect(x, PAD, BTN, BTN, 7, 7);
            }
            Graphics2D ig = (Graphics2D) g.create();
            ig.translate(x + (BTN - 16) / 2.0, PAD + (BTN - 16) / 2.0);
            ig.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Color ink = on ? INK : INK_OFF;
            ig.setColor(ink);
            a.glyph().paint(ig, ink);
            ig.dispose();
        }

        if (mHover >= 0) {
            // The tooltip: Swing's own can't show over the heavyweight canvas.
            String tip = mActions.get(mHover).tip();
            Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
            g.setFont(font);
            FontMetrics fm = g.getFontMetrics();
            int tw = Math.min(mWidth, fm.stringWidth(tip) + 14);
            int ty = BTN + 2 * PAD + TIP_GAP;
            int tx = Math.max(0, Math.min(mWidth - tw, mButtonX[mHover] + BTN / 2 - tw / 2));
            g.setComposite(AlphaComposite.SrcOver);
            g.setColor(new Color(0f, 0f, 0f, 0.7f));
            g.fillRoundRect(tx, ty, tw, TIP_H, 8, 8);
            g.setColor(INK);
            g.drawString(tip, tx + 7, ty + (TIP_H - fm.getHeight()) / 2 + fm.getAscent());
        }
        g.dispose();
        return img;
    }

    private static JGLObj quad(float w, float h) {
        JGLObj quad = new JGLObj();
        quad.setMode(JGLObj.QUADS);
        // Texture rows are stored bottom row first, so v = 0 is the image's bottom edge.
        quad.setVertices(new float[]{0, 0, 0, w, 0, 0, w, h, 0, 0, h, 0});
        quad.setTextures(new float[]{0, 0, 1, 0, 1, 1, 0, 1});
        quad.setIndices(new int[]{0, 1, 2, 3});
        quad.setTextureID(TEXTURE_ID);
        quad.setTransparent(true);
        quad.setOnTop(true);
        return quad;
    }

    // ---- Glyphs (16 x 16 boxes) ----

    public static final Glyph GRID = (g, ink) -> {
        g.drawRoundRect(2, 2, 12, 12, 2, 2);
        g.drawLine(6, 2, 6, 14);
        g.drawLine(10, 2, 10, 14);
        g.drawLine(2, 6, 14, 6);
        g.drawLine(2, 10, 14, 10);
    };

    public static final Glyph AXIS = (g, ink) -> {
        float a = ink.getAlpha() / 255f;
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(0.95f, 0.4f, 0.4f, a));
        g.drawLine(6, 11, 15, 11);
        g.setColor(new Color(0.45f, 0.9f, 0.45f, a));
        g.drawLine(6, 11, 6, 1);
        g.setColor(new Color(0.45f, 0.65f, 1f, a));
        g.drawLine(6, 11, 1, 15);
    };

    /** A drafted outline with its corner points. */
    public static final Glyph DRAFTS = (g, ink) -> {
        int[] xs = {3, 9, 13, 5};
        int[] ys = {6, 3, 11, 13};
        g.drawPolygon(xs, ys, xs.length);
        for (int i = 0; i < xs.length; i++) {
            g.fillOval(xs[i] - 2, ys[i] - 2, 4, 4);
        }
    };

    /** The cube's outline points: top, upper right, lower right, bottom, lower left, upper left, centre. */
    private static final float[][] CUBE = {{8, 1.5f}, {14, 4.8f}, {14, 11.2f}, {8, 14.5f}, {2, 11.2f}, {2, 4.8f}, {8, 8.1f}};

    private static Path2D face(int... idx) {
        Path2D p = new Path2D.Float();
        p.moveTo(CUBE[idx[0]][0], CUBE[idx[0]][1]);
        for (int i = 1; i < idx.length; i++) {
            p.lineTo(CUBE[idx[i]][0], CUBE[idx[i]][1]);
        }
        p.closePath();
        return p;
    }

    private static final Path2D TOP = face(0, 1, 6, 5);
    private static final Path2D LEFT = face(5, 6, 3, 4);
    private static final Path2D RIGHT = face(6, 1, 2, 3);

    private static void shadedCube(Graphics2D g, Color ink) {
        float a = ink.getAlpha() / 255f;
        g.setColor(new Color(1f, 1f, 1f, 0.95f * a));
        g.fill(TOP);
        g.setColor(new Color(1f, 1f, 1f, 0.6f * a));
        g.fill(LEFT);
        g.setColor(new Color(1f, 1f, 1f, 0.35f * a));
        g.fill(RIGHT);
    }

    public static final Glyph WIREFRAME = (g, ink) -> {
        g.draw(face(0, 1, 2, 3, 4, 5));
        g.draw(face(5, 6, 1));
        g.drawLine(8, 8, 8, 14);
    };

    public static final Glyph SOLID = (g, ink) -> shadedCube(g, ink);

    public static final Glyph TEXTURED = (g, ink) -> {
        shadedCube(g, ink);
        // A checker on each face reads as "texture".
        float a = ink.getAlpha() / 255f;
        g.setColor(new Color(0.1f, 0.12f, 0.16f, 0.75f * a));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Line2D.Float(5, 3.15f, 11, 6.45f));
        g.draw(new Line2D.Float(11, 3.15f, 5, 6.45f));
        g.draw(new Line2D.Float(5, 6.45f, 5, 12.85f));
        g.draw(new Line2D.Float(2, 8f, 8, 11.3f));
        g.draw(new Line2D.Float(11, 6.45f, 11, 12.85f));
        g.draw(new Line2D.Float(14, 8f, 8, 11.3f));
    };

    public static final Glyph ORTHOGRAPHIC = (g, ink) -> {
        // Front and back squares the same size, edges parallel: no perspective.
        g.drawRect(1, 6, 9, 9);
        g.drawRect(6, 1, 9, 9);
        g.drawLine(1, 6, 6, 1);
        g.drawLine(10, 6, 15, 1);
        g.drawLine(10, 15, 15, 10);
        g.drawLine(1, 15, 6, 10);
    };

    public static final Glyph QUAD_VIEW = (g, ink) -> {
        g.drawRoundRect(1, 1, 6, 6, 2, 2);
        g.drawRoundRect(9, 1, 6, 6, 2, 2);
        g.drawRoundRect(1, 9, 6, 6, 2, 2);
        g.drawRoundRect(9, 9, 6, 6, 2, 2);
    };

    public static final Glyph LIGHTING = (g, ink) -> {
        g.drawOval(5, 5, 6, 6);
        for (int k = 0; k < 8; k++) {
            double t = k * Math.PI / 4;
            g.draw(new Line2D.Double(8 + Math.cos(t) * 5, 8 + Math.sin(t) * 5,
                    8 + Math.cos(t) * 7, 8 + Math.sin(t) * 7));
        }
    };

    public static final Glyph SHADOWS = (g, ink) -> {
        float a = ink.getAlpha() / 255f;
        g.setColor(new Color(1f, 1f, 1f, 0.35f * a));
        g.fillOval(3, 11, 12, 4);
        g.setColor(ink);
        g.fillOval(4, 2, 8, 8);
    };

    public static final Glyph FRAME = (g, ink) -> {
        g.drawLine(1, 5, 1, 1);
        g.drawLine(1, 1, 5, 1);
        g.drawLine(11, 1, 15, 1);
        g.drawLine(15, 1, 15, 5);
        g.drawLine(15, 11, 15, 15);
        g.drawLine(15, 15, 11, 15);
        g.drawLine(5, 15, 1, 15);
        g.drawLine(1, 15, 1, 11);
        g.fillOval(6, 6, 4, 4);
    };
}
