package smc.smedit.ui.display;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.regex.Matcher;

import javax.swing.JComponent;

/**
 * A flat approximation of how a display module shows its text: background colour, hologram scan
 * lines, and per-run colour and size from {@code <style>} tags. Tags in square brackets are drawn
 * as written, since their values only exist in game; position and rotation aren't drawn.
 */
@SuppressWarnings("serial")
public final class DisplayPreview extends JComponent {

    private static final Color DEFAULT_TEXT = Color.WHITE;
    /** Pixel size the game draws text at without an {@code f=} tag. */
    private static final int DEFAULT_PX = 20;

    private String text = "";

    public DisplayPreview() {
        setPreferredSize(new Dimension(420, 180));
        setMinimumSize(new Dimension(100, 80));
    }

    public void setText(String text) {
        this.text = text == null ? "" : text;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int h = getHeight();
        g.setColor(new Color(0x14, 0x16, 0x1A));
        g.fillRect(0, 0, w, h);

        String bg = DisplayStyleText.forSign(text, "bg");
        Color face = background(bg == null ? "blue" : bg);
        int pad = 8;
        if (face != null) {
            g.setColor(face);
            g.fillRoundRect(pad, pad, w - pad * 2, h - pad * 2, 8, 8);
        }

        float scale = Math.max(0.35f, Math.min(1f, w / 900f));
        Color color = DEFAULT_TEXT;
        int px = DEFAULT_PX;
        int x = pad * 2;
        int lineTop = pad * 2;
        int lineHeight = 0;
        g.setClip(pad, pad, w - pad * 2, h - pad * 2);

        String shown = text;
        int pw = shown.toLowerCase().indexOf("[password]");
        if (pw >= 0) {
            shown = shown.substring(0, pw);
        }
        for (String line : shown.split("\n", -1)) {
            // one pass to measure the line's tallest run, one to draw it
            int[] measured = measure(line, px, scale, g);
            lineHeight = Math.max(measured[0], fontFor(DEFAULT_PX, scale).getSize());
            int baseline = lineTop + lineHeight;
            Matcher m = DisplayStyleText.tagPattern().matcher(line);
            int pos = 0;
            while (true) {
                boolean found = m.find();
                String run = line.substring(pos, found ? m.start() : line.length());
                if (!run.isEmpty()) {
                    Font f = fontFor(px, scale);
                    g.setFont(f);
                    g.setColor(color);
                    g.drawString(run, x, baseline);
                    x += g.getFontMetrics().stringWidth(run);
                }
                if (!found) {
                    break;
                }
                String c = DisplayStyleText.valueIn(m.group(1), "c");
                if (c != null) {
                    color = parseColor(c, color);
                }
                String fs = DisplayStyleText.valueIn(m.group(1), "f");
                if (fs != null) {
                    px = fontPx(fs, px);
                }
                pos = m.end();
            }
            x = pad * 2;
            lineTop = baseline + 2;
            if (lineTop > h) {
                break;
            }
        }
        g.setClip(null);

        if (face != null && !"false".equalsIgnoreCase(DisplayStyleText.forSign(text, "h"))) {
            g.setColor(new Color(255, 255, 255, 18));
            g.setStroke(new BasicStroke(1f));
            for (int y = pad; y < h - pad; y += 3) {
                g.drawLine(pad, y, w - pad - 1, y);
            }
        }
        g.dispose();
    }

    /** {max font height} of a line's runs, applying the tags in it. */
    private static int[] measure(String line, int startPx, float scale, Graphics2D g) {
        int px = startPx;
        int max = 0;
        Matcher m = DisplayStyleText.tagPattern().matcher(line);
        int pos = 0;
        while (true) {
            boolean found = m.find();
            String run = line.substring(pos, found ? m.start() : line.length());
            if (!run.isEmpty()) {
                FontMetrics fm = g.getFontMetrics(fontFor(px, scale));
                max = Math.max(max, fm.getAscent());
            }
            if (!found) {
                break;
            }
            String fs = DisplayStyleText.valueIn(m.group(1), "f");
            if (fs != null) {
                px = fontPx(fs, px);
                if (pos == m.start() && run.isEmpty()) {
                    // a size set before any text still sizes the line
                    max = Math.max(max, g.getFontMetrics(fontFor(px, scale)).getAscent());
                }
            }
            pos = m.end();
        }
        return new int[]{max};
    }

    private static Font fontFor(int px, float scale) {
        return new Font(Font.SANS_SERIF, Font.BOLD, Math.max(6, Math.round(px * scale)));
    }

    private static int fontPx(String index, int current) {
        try {
            int i = Integer.parseInt(index.trim());
            if (i < 0) {
                return DEFAULT_PX;
            }
            return DisplayTags.SIZES[Math.min(i, DisplayTags.SIZES.length - 1)];
        } catch (NumberFormatException e) {
            return current;
        }
    }

    static Color parseColor(String s, Color fallback) {
        try {
            String hex = s.trim();
            if (hex.startsWith("#")) {
                hex = hex.substring(1);
            }
            if (hex.length() == 3) {
                hex = "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2);
            }
            return new Color(Integer.parseInt(hex.substring(0, 6), 16));
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static Color background(String name) {
        return switch (name.trim().toLowerCase()) {
            case "red" -> new Color(0x6A, 0x1E, 0x22);
            case "green" -> new Color(0x1E, 0x5A, 0x2C);
            case "yellow" -> new Color(0x6A, 0x5E, 0x1A);
            case "purple" -> new Color(0x4A, 0x24, 0x6A);
            case "false", "none" -> null;
            default -> new Color(0x1C, 0x3A, 0x6A);
        };
    }
}
