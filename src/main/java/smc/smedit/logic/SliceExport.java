package smc.smedit.logic;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Iterator;

import javax.imageio.ImageIO;

import smc.smedit.data.SparseMatrix;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.BlockTypeColors;
import smc.smedit.vecmath.Point3i;

/**
 * Writes a blueprint's cross-sections as PNGs: one image per layer along an
 * axis, each block a {@code scale}-pixel square in its fill colour, empty cells
 * transparent. Image rows run top-down with +Y (or +Z for a Y slice) at the top,
 * so a slice reads the way the matching 2D view shows it.
 */
public final class SliceExport {

    private SliceExport() {
    }

    /**
     * Exports layers {@code lo..hi} (inclusive) along {@code axis} (0=X 1=Y 2=Z)
     * to {@code dir} as {@code <prefix>_<axis><coord>.png}.
     *
     * @return the number of images written
     */
    public static int write(SparseMatrix<Block> grid, int axis, int lo, int hi,
            File dir, String prefix, int scale) throws IOException {
        Point3i gl = new Point3i();
        Point3i gh = new Point3i();
        grid.getBounds(gl, gh);
        // The two in-plane axes: u is the image column, v the image row (flipped).
        int u = axis == 0 ? 2 : 0;
        int v = axis == 1 ? 2 : 1;
        int uMin = get(gl, u), vMin = get(gl, v);
        int w = (get(gh, u) - uMin + 1) * scale;
        int h = (get(gh, v) - vMin + 1) * scale;
        BufferedImage[] imgs = new BufferedImage[hi - lo + 1];
        for (Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            int c = get(p, axis);
            Block b = grid.get(p);
            if (c < lo || c > hi || b == null) {
                continue;
            }
            BufferedImage img = imgs[c - lo];
            if (img == null) {
                img = imgs[c - lo] = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            }
            int rgb = colorOf(b.getBlockID()).getRGB() | 0xFF000000;
            int px = (get(p, u) - uMin) * scale;
            int py = h - (get(p, v) - vMin + 1) * scale;
            for (int dy = 0; dy < scale; dy++) {
                for (int dx = 0; dx < scale; dx++) {
                    img.setRGB(px + dx, py + dy, rgb);
                }
            }
        }
        String name = "XYZ".substring(axis, axis + 1);
        int written = 0;
        for (int i = 0; i < imgs.length; i++) {
            // Keep empty layers too, so the files form an unbroken numbered sequence.
            BufferedImage img = imgs[i] != null ? imgs[i]
                    : new BufferedImage(Math.max(w, 1), Math.max(h, 1), BufferedImage.TYPE_INT_ARGB);
            ImageIO.write(img, "png", new File(dir, prefix + "_" + name + (lo + i) + ".png"));
            written++;
        }
        return written;
    }

    private static Color colorOf(short id) {
        Color c = BlockTypeColors.getFillColor(id);
        return c != null ? c : Color.GRAY;
    }

    private static int get(Point3i p, int axis) {
        return axis == 0 ? p.x : axis == 1 ? p.y : p.z;
    }
}
