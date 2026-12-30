package smc.smedit.ship.logic;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;

/**
 * Turns a picture into stencil designs for the game's Paint tool. The picture is brought down to a few flat colours on
 * the stencil grid (1/16 of a block face, the finest there is), and each colour is covered with rectangles.
 *
 * <p>MCPMod has the same conversion for painting straight onto blocks in game ({@code ImageDecals}); this one makes
 * designs to save and use again.
 */
public final class ImageStencilLogic {

    /** 1/16 block units to a block. */
    public static final int UNITS = StencilFile.UNITS;
    public static final int MAX_BLOCKS = StencilFile.MAX_SIZE / UNITS;
    public static final int MAX_COLORS = 16;
    /** How coarse one design may draw the picture, in units per cell. */
    private static final int[] CELLS = {1, 2, 3, 4, 5, 6, 8, 10, 12, 16};
    /** A picture that takes more shapes than this has too much fine detail to cover. */
    private static final int MAX_RECTS = 6000;
    /** Shapes for the picture in each design of a set: two are taken by the tint. */
    private static final int SET_SHAPES = StencilFile.MAX_SHAPES - 2;
    /** Differences between colours smaller than this (squared) are not worth a colour of their own. */
    private static final int SAME = 300;

    /**
     * @param width    in units
     * @param cells    what is painted: colour index per unit, row 0 at the bottom, -1 where nothing is
     * @param accuracy share of the picture's cells that come out in the right colour, 0 to 1
     * @param designs  to be pasted on the same spot in this order
     */
    public record Result(int width, int height, int[] palette, int[] cells, double accuracy, List<StencilFile> designs) {
    }

    /** @param gain cells it painted that no earlier rectangle of its colour had */
    private record Rect(int x, int y, int w, int h, int color, int gain) {
    }

    private ImageStencilLogic() {
    }

    /**
     * One design that comes as close to the picture as {@link StencilFile#MAX_SHAPES} shapes can.
     *
     * @param size longest side in 1/16 blocks, at most {@link StencilFile#MAX_SIZE}
     * @throws IllegalArgumentException if there is nothing to paint
     */
    public static Result single(BufferedImage image, int size, int colors, boolean dropBackground, int gloss) {
        Flat full = flat(image, size, colors, dropBackground);
        List<Rect> best = null;
        int[] bestCells = null;
        int bestWrong = Integer.MAX_VALUE;
        for (int cell : CELLS) {
            int w = Math.ceilDiv(full.w, cell), h = Math.ceilDiv(full.h, cell);
            List<Rect> rects = cover(coarse(full, cell, w, h), w, h, full.palette.length, MAX_RECTS);
            if (rects == null) {
                continue;
            }
            //the ones that paint most, still in painting order
            List<Rect> top = new ArrayList<>(rects);
            top.sort(Comparator.comparingInt(r -> -r.gain));
            Set<Rect> keep = new HashSet<>(top.subList(0, Math.min(top.size(), StencilFile.MAX_SHAPES)));
            List<Rect> scaled = new ArrayList<>();
            for (Rect r : rects) {
                if (keep.contains(r)) {
                    int x = r.x * cell, y = r.y * cell;
                    scaled.add(new Rect(x, y, Math.min(r.w * cell, full.w - x), Math.min(r.h * cell, full.h - y), r.color, r.gain));
                }
            }
            int[] painted = painted(scaled, full.w, full.h);
            int wrong = wrong(painted, full.cells);
            if (wrong < bestWrong) {
                best = scaled;
                bestCells = painted;
                bestWrong = wrong;
            }
        }
        if (best == null) {
            throw tooDetailed();
        }
        List<StencilFile.Shape> shapes = new ArrayList<>();
        for (Rect r : best) {
            shapes.add(square(r, full.palette[r.color], gloss));
        }
        return new Result(full.w, full.h, full.palette, bestCells, 1 - bestWrong / (double) full.cells.length,
                List.of(new StencilFile(full.w, full.h, shapes)));
    }

    /**
     * The picture exactly (at 1/16 block), as a set of designs of one colour each. All are the full size a stencil can
     * be, so that pasted on the same block they line up.
     */
    public static Result set(BufferedImage image, int size, int colors, boolean dropBackground, int gloss) {
        Flat full = flat(image, size, colors, dropBackground);
        List<Rect> rects = cover(full.cells, full.w, full.h, full.palette.length, MAX_RECTS);
        if (rects == null) {
            throw tooDetailed();
        }
        int side = StencilFile.MAX_SIZE, dx = (side - full.w) / 2, dy = (side - full.h) / 2;
        List<StencilFile> designs = new ArrayList<>();
        for (int k = 0; k < full.palette.length; k++) {
            int color = k;
            List<Rect> of = rects.stream().filter(r -> r.color == color).toList();
            for (int i = 0; i < of.size(); i += SET_SHAPES) {
                List<StencilFile.Shape> shapes = new ArrayList<>(tint(full.palette[k], gloss));
                for (Rect r : of.subList(i, Math.min(of.size(), i + SET_SHAPES))) {
                    shapes.add(square(new Rect(r.x + dx, r.y + dy, r.w, r.h, k, 0), full.palette[k], gloss));
                }
                designs.add(new StencilFile(side, side, shapes));
            }
        }
        return new Result(full.w, full.h, full.palette, full.cells, 1, designs);
    }

    /**
     * The game blends a design's pixels into their neighbours, see-through ones included, and those are black: a dark
     * line wherever two designs meet. So a design first gets its colour at the lowest opacity, then a star tiled so
     * finely that every pixel samples only its middle cuts that below what an 8 bit alpha can hold. What is left is
     * see-through, but has the right colour to blend with. Needs a design of the full size: one pixel to a unit.
     */
    private static List<StencilFile.Shape> tint(int rgb, int gloss) {
        int side = StencilFile.MAX_SIZE;
        return List.of(new StencilFile.Shape("starmade~square", 0, 0, side, side, false, rgb << 8 | 1, gloss, UNITS),
                new StencilFile.Shape("starmade~star", 0, 0, side, side, true, 0xFF, gloss, 1));
    }

    /** Tiled squares keep hard ends however long and thin they are; a stretched one fades out along its length. */
    private static StencilFile.Shape square(Rect r, int rgb, int gloss) {
        return new StencilFile.Shape("starmade~square", r.x, r.y, r.w, r.h, false, rgb << 8 | 0xFF, gloss, UNITS);
    }

    private static IllegalArgumentException tooDetailed() {
        return new IllegalArgumentException("This picture has too much fine detail. Use fewer colors or a smaller size.");
    }

    private static int[] painted(List<Rect> rects, int w, int h) {
        int[] out = new int[w * h];
        Arrays.fill(out, -1);
        for (Rect r : rects) {
            for (int y = r.y; y < r.y + r.h; y++) {
                Arrays.fill(out, y * w + r.x, y * w + r.x + r.w, r.color);
            }
        }
        return out;
    }

    private static int wrong(int[] a, int[] b) {
        int n = 0;
        for (int i = 0; i < a.length; i++) {
            n += a[i] == b[i] ? 0 : 1;
        }
        return n;
    }

    /** What the designs paint, right way up; see-through where nothing is. */
    public static BufferedImage preview(Result r, int maxSide) {
        int scale = Math.max(1, maxSide / Math.max(r.width, r.height));
        BufferedImage out = new BufferedImage(r.width * scale, r.height * scale, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < out.getHeight(); y++) {
            for (int x = 0; x < out.getWidth(); x++) {
                int c = r.cells[(r.height - 1 - y / scale) * r.width + x / scale];
                if (c >= 0) {
                    out.setRGB(x, y, 0xFF000000 | r.palette[c]);
                }
            }
        }
        return out;
    }

    // ---- the picture

    /** The picture in flat colours, the commonest first: it runs on under the others, which takes fewer rectangles. */
    private record Flat(int w, int h, int[] palette, int[] cells) {
    }

    private static Flat flat(BufferedImage image, int size, int colors, boolean dropBackground) {
        size = Math.clamp(size, 1, StencilFile.MAX_SIZE);
        int[] px = pixels(image, dropBackground);
        int[] box = visible(px, image.getWidth(), image.getHeight());
        if (box == null) {
            throw new IllegalArgumentException("There is nothing to paint in this picture: it is all see-through or background.");
        }
        int bw = box[2] - box[0], bh = box[3] - box[1];
        double scale = size / (double) Math.max(bw, bh);
        int w = Math.clamp(Math.round(bw * scale), 1, size), h = Math.clamp(Math.round(bh * scale), 1, size);
        int[] palette = palette(px, Math.clamp(colors, 1, MAX_COLORS));
        int[] cells = sample(px, image.getWidth(), box, palette, w, h);
        int[] area = new int[palette.length];
        for (int c : cells) {
            if (c >= 0) {
                area[c]++;
            }
        }
        Integer[] order = IntStream.range(0, palette.length).filter(c -> area[c] > 0).boxed().toArray(Integer[]::new);
        Arrays.sort(order, Comparator.comparingInt(c -> -area[c]));
        int[] rank = new int[palette.length], ranked = new int[order.length];
        for (int i = 0; i < order.length; i++) {
            rank[order[i]] = i;
            ranked[i] = palette[order[i]];
        }
        for (int i = 0; i < cells.length; i++) {
            cells[i] = cells[i] < 0 ? -1 : rank[cells[i]];
        }
        return new Flat(w, h, ranked, cells);
    }

    /** The commonest colour in each cell of {@code cell} units a side. */
    private static int[] coarse(Flat full, int cell, int w, int h) {
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            int[] votes = new int[full.palette.length + 1];
            int best = 0;
            for (int y = i / w * cell; y < Math.min(full.h, (i / w + 1) * cell); y++) {
                for (int x = i % w * cell; x < Math.min(full.w, (i % w + 1) * cell); x++) {
                    int c = full.cells[y * full.w + x] + 1;
                    if (++votes[c] > votes[best]) {
                        best = c;
                    }
                }
            }
            out[i] = best - 1;
        }
        return out;
    }

    /** ARGB with row 0 at the bottom; anything mostly see-through, or background, is 0. */
    private static int[] pixels(BufferedImage image, boolean dropBackground) {
        int w = image.getWidth(), h = image.getHeight();
        int[] in = image.getRGB(0, 0, w, h, null, 0, w);
        int back = in[0];
        boolean drop = dropBackground && back >>> 24 >= 128;
        int[] out = new int[in.length];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int c = in[(h - 1 - y) * w + x];
                if (c >>> 24 < 128 || drop && distance(c, back) < 3 * 24 * 24) {
                    continue;
                }
                out[y * w + x] = c | 0xFF000000;
            }
        }
        return out;
    }

    private static int[] visible(int[] px, int w, int h) {
        int[] b = {w, h, 0, 0};
        for (int i = 0; i < px.length; i++) {
            if (px[i] != 0) {
                int x = i % w, y = i / w;
                b[0] = Math.min(b[0], x);
                b[1] = Math.min(b[1], y);
                b[2] = Math.max(b[2], x + 1);
                b[3] = Math.max(b[3], y + 1);
            }
        }
        return b[2] == 0 ? null : b;
    }

    static int distance(int a, int b) {
        int r = (a >> 16 & 255) - (b >> 16 & 255), g = (a >> 8 & 255) - (b >> 8 & 255), l = (a & 255) - (b & 255);
        return r * r + g * g + l * l;
    }

    /** Up to {@code n} colours that stand for the picture best: the most common one, then whichever is worst served so far. */
    static int[] palette(int[] px, int n) {
        Map<Integer, long[]> bins = new HashMap<>(); //near-equal colours counted together: red, green, blue sums, count
        long total = 0;
        for (int c : px) {
            if (c != 0) {
                long[] b = bins.computeIfAbsent(c & 0xF8F8F8, k -> new long[4]);
                b[0] += c >> 16 & 255;
                b[1] += c >> 8 & 255;
                b[2] += c & 255;
                b[3]++;
                total++;
            }
        }
        List<long[]> list = new ArrayList<>();
        for (Map.Entry<Integer, long[]> e : new TreeMap<>(bins).entrySet()) {
            long[] b = e.getValue();
            list.add(new long[]{rgb(b), b[3]});
        }
        List<Integer> chosen = new ArrayList<>();
        while (chosen.size() < n) {
            double most = 0;
            int pick = -1;
            for (long[] b : list) {
                int near = Integer.MAX_VALUE;
                for (int c : chosen) {
                    near = Math.min(near, distance(c, (int) b[0]));
                }
                double need = chosen.isEmpty() ? b[1] : near < SAME ? 0 : (double) near * b[1];
                if (need > most) {
                    most = need;
                    pick = (int) b[0];
                }
            }
            //blended pixels along edges are few: they join the colours on either side
            if (pick == -1 && chosen.isEmpty() || !chosen.isEmpty() && most < total * 4.0) {
                break;
            }
            chosen.add(pick);
        }
        int[] out = chosen.stream().mapToInt(i -> i).toArray();
        for (int round = 0; round < 8; round++) {
            long[][] sum = new long[out.length][4];
            for (long[] b : list) {
                long[] t = sum[nearest(out, (int) b[0])];
                t[0] += (b[0] >> 16 & 255) * b[1];
                t[1] += (b[0] >> 8 & 255) * b[1];
                t[2] += (b[0] & 255) * b[1];
                t[3] += b[1];
            }
            for (int i = 0; i < out.length; i++) {
                if (sum[i][3] > 0) {
                    out[i] = rgb(sum[i]);
                }
            }
        }
        return out;
    }

    private static int rgb(long[] b) {
        return (int) ((b[0] + b[3] / 2) / b[3] << 16 | (b[1] + b[3] / 2) / b[3] << 8 | (b[2] + b[3] / 2) / b[3]);
    }

    private static int nearest(int[] palette, int c) {
        int best = 0;
        for (int i = 1; i < palette.length; i++) {
            if (distance(palette[i], c) < distance(palette[best], c)) {
                best = i;
            }
        }
        return best;
    }

    /** The commonest colour in each unit, so edges stay hard; -1 where the picture is see-through. */
    private static int[] sample(int[] px, int w, int[] box, int[] palette, int nw, int nh) {
        int sub = 4;
        double fx = (box[2] - box[0]) / (double) (nw * sub), fy = (box[3] - box[1]) / (double) (nh * sub);
        int[] out = new int[nw * nh];
        IntStream.range(0, nh).parallel().forEach(j -> {
            int[] votes = new int[palette.length + 1];
            for (int i = 0; i < nw; i++) {
                Arrays.fill(votes, 0);
                for (int k = 0; k < sub * sub; k++) {
                    int x = box[0] + (int) ((i * sub + k % sub + 0.5) * fx), y = box[1] + (int) ((j * sub + k / sub + 0.5) * fy);
                    int c = px[y * w + x];
                    votes[c == 0 ? palette.length : nearest(palette, c)]++;
                }
                int best = palette.length;
                for (int c = 0; c < palette.length; c++) {
                    if (votes[c] > votes[best]) {
                        best = c;
                    }
                }
                out[j * nw + i] = best == palette.length ? -1 : best;
            }
        });
        return out;
    }

    /** Rectangles that paint the cells exactly, in order: a colour may reach under a later one. Null if it takes more than {@code max}. */
    private static List<Rect> cover(int[] cells, int w, int h, int colors, int max) {
        List<Rect> out = new ArrayList<>();
        int[] lo = new int[w * h], hi = new int[w * h], sums = new int[(w + 1) * (h + 1)];
        boolean[] left = new boolean[w * h];
        for (int k = 0; k < colors; k++) {
            int todo = 0;
            for (int y = 0; y < h; y++) {
                int start = 0;
                for (int x = 0; x <= w; x++) { //the run of allowed cells each cell is in; an empty one where it is not allowed
                    if (x < w) {
                        int c = cells[y * w + x];
                        left[y * w + x] = c == k;
                        todo += c == k ? 1 : 0;
                        lo[y * w + x] = 1;
                        hi[y * w + x] = 0;
                        if (c >= k) {
                            continue;
                        }
                    }
                    for (int i = start; i < x; i++) {
                        lo[y * w + i] = start;
                        hi[y * w + i] = x;
                    }
                    start = x + 1;
                }
            }
            while (todo > 0) {
                for (int y = 0; y < h; y++) {
                    int row = 0;
                    for (int x = 0; x < w; x++) {
                        row += left[y * w + x] ? 1 : 0;
                        sums[(y + 1) * (w + 1) + x + 1] = sums[y * (w + 1) + x + 1] + row;
                    }
                }
                //the best rectangle around the first cell still to paint, or around the middle one
                int[] best = new int[5];
                int seen = 0, middle = todo / 2;
                for (int i = 0; i < left.length && seen <= middle; i++) {
                    if (left[i] && (seen++ == 0 || seen == middle + 1)) {
                        grow(i % w, i / w, w, h, lo, hi, sums, best);
                    }
                }
                for (int y = best[2]; y < best[4]; y++) {
                    Arrays.fill(left, y * w + best[1], y * w + best[3], false);
                }
                todo -= best[0];
                out.add(new Rect(best[1], best[2], best[3] - best[1], best[4] - best[2], k, best[0]));
                if (out.size() > max) {
                    return null;
                }
            }
        }
        return out;
    }

    /** Tries every rectangle of allowed cells holding (x, y); {@code best} is cells newly painted, left, bottom, right, top. */
    private static void grow(int x, int y, int w, int h, int[] lo, int[] hi, int[] sums, int[] best) {
        int l = lo[y * w + x], r = hi[y * w + x];
        for (int b = y; b >= 0 && lo[b * w + x] < hi[b * w + x]; b--) {
            l = Math.max(l, lo[b * w + x]);
            r = Math.min(r, hi[b * w + x]);
            int tl = l, tr = r;
            for (int t = y; t < h && lo[t * w + x] < hi[t * w + x]; t++) {
                tl = Math.max(tl, lo[t * w + x]);
                tr = Math.min(tr, hi[t * w + x]);
                int n = sums[(t + 1) * (w + 1) + tr] - sums[b * (w + 1) + tr] - sums[(t + 1) * (w + 1) + tl] + sums[b * (w + 1) + tl];
                if (n > best[0]) {
                    best[0] = n;
                    best[1] = tl;
                    best[2] = b;
                    best[3] = tr;
                    best[4] = t + 1;
                }
            }
        }
    }
}
