package smc.smedit.ship.shape;

import smc.smedit.ship.data.Block;
import smc.smedit.ui.BlockTypeColors;

/**
 * What each shaped block's orientation byte means, as StarMade has it: for every wedge, corner, tetra and hepta
 * orientation, the cube corners its collision hull keeps. Everything else here (which faces a wedge cuts, which way a
 * shape slopes, turning and mirroring a shape) is worked out from those corners, so it can't disagree with the game.
 *
 * <p>The corner sets are read from StarMade's recorded shape dump ({@code testdata/block-shapes/legacy-shapes.txt},
 * the {@code hull} lines). A corner is bit {@code (x > 0) | (y > 0) << 1 | (z > 0) << 2}; +x is RIGHT, +y TOP and +z
 * FRONT. Orientation bytes past a style's count repeat: wedge bytes 12-23 are 0-11 again and 24-31 are 0-7, and so on
 * (see {@link #wrap}).
 *
 * <p>The inner corner (style 7) is a corner filled in on the inside: the corner's two wedges joined rather than
 * intersected, in the corner's own frame, so its bytes mean the same as the corner's.
 */
public final class ShapeTable {

    public static final int WEDGE = BlockTypeColors.STYLE_WEDGE;
    public static final int CORNER = BlockTypeColors.STYLE_CORNER;
    public static final int TETRA = BlockTypeColors.STYLE_TETRA;
    public static final int HEPTA = BlockTypeColors.STYLE_HEPTA;
    public static final int INNER_CORNER = BlockTypeColors.STYLE_INNER_CORNER;

    /** Element faces, StarMade's order. */
    public static final int FRONT = 0, BACK = 1, TOP = 2, BOTTOM = 3, RIGHT = 4, LEFT = 5;

    static final int[] WEDGE_MASKS = {
        0xF3, 0xBB, 0x3F, 0x77, 0xFC, 0xDD, 0xCF, 0xEE, 0xF5, 0x5F, 0xFA, 0xAF,
    };
    static final int[] CORNER_MASKS = {
        0x73, 0x37, 0x3B, 0xB3, 0xDC, 0xCD, 0xCE, 0xEC, 0x4F, 0x8F, 0x2F, 0x1F,
        0xF1, 0xF4, 0xF8, 0xF2, 0x57, 0x5D, 0xD5, 0x75, 0xAB, 0xAE, 0xEA, 0xBA,
    };
    static final int[] TETRA_MASKS = {0x71, 0x17, 0x2B, 0xB2, 0xD4, 0x4D, 0x8E, 0xE8};
    static final int[] HEPTA_MASKS = {0xF7, 0x7F, 0xBF, 0xFB, 0xFD, 0xDF, 0xEF, 0xFE};

    /** Per corner orientation, the two wedge orientations whose union is the inner corner (their intersection is the corner). */
    private static final int[][] INNER_CORNER_WEDGES = new int[24][];

    static {
        for (int o = 0; o < 24; o++) {
            for (int a = 0; a < 12 && INNER_CORNER_WEDGES[o] == null; a++) {
                for (int b = a + 1; b < 12; b++) {
                    int and = WEDGE_MASKS[a] & WEDGE_MASKS[b], or = WEDGE_MASKS[a] | WEDGE_MASKS[b];
                    if (and == CORNER_MASKS[o] && Integer.bitCount(or) == 7) {
                        INNER_CORNER_WEDGES[o] = new int[]{a, b};
                        break;
                    }
                }
            }
            if (INNER_CORNER_WEDGES[o] == null) {
                throw new IllegalStateException("no wedge pair for corner " + o);
            }
        }
    }

    private ShapeTable() {
    }

    /** Whether a style is one of the shapes here (wedge, corner, tetra, hepta, inner corner). */
    public static boolean isShaped(int style) {
        return style == WEDGE || style == CORNER || style == TETRA || style == HEPTA || style == INNER_CORNER;
    }

    /** How many distinct orientations a shaped style has, or 0. */
    public static int orientations(int style) {
        switch (style) {
            case WEDGE:
                return 12;
            case CORNER:
            case INNER_CORNER:
                return 24;
            case TETRA:
            case HEPTA:
                return 8;
            default:
                return 0;
        }
    }

    /** The orientation a stored byte means (bytes past the style's count repeat). */
    public static int wrap(int style, int orientation) {
        int n = orientations(style);
        return n == 0 ? orientation : Math.floorMod(orientation, n);
    }

    private static int[] masks(int style) {
        switch (style) {
            case WEDGE:
                return WEDGE_MASKS;
            case CORNER:
            case INNER_CORNER:
                return CORNER_MASKS;
            case TETRA:
                return TETRA_MASKS;
            case HEPTA:
                return HEPTA_MASKS;
            default:
                return null;
        }
    }

    /**
     * The corners a shape keeps. For an inner corner, the seven corners of its two wedges (it is concave, so they are
     * not its hull); its orientation is the corner's, see {@link #frameMask}.
     */
    public static int mask(int style, int orientation) {
        if (style == INNER_CORNER) {
            int[] w = innerCornerWedges(orientation);
            return WEDGE_MASKS[w[0]] | WEDGE_MASKS[w[1]];
        }
        int[] m = masks(style);
        return m == null ? 0xFF : m[wrap(style, orientation)];
    }

    /** The corners that pin down an orientation: the shape's own, or for an inner corner its corner's. */
    static int frameMask(int style, int orientation) {
        int[] m = masks(style);
        return m == null ? 0xFF : m[wrap(style, orientation)];
    }

    /** The orientation of {@code style} whose {@link #frameMask} is {@code mask}, or -1. */
    public static int orientationWithMask(int style, int mask) {
        int[] m = masks(style);
        if (m != null) {
            for (int o = 0; o < m.length; o++) {
                if (m[o] == mask) {
                    return o;
                }
            }
        }
        return -1;
    }

    /** The two wedge orientations an inner corner is made of. */
    public static int[] innerCornerWedges(int orientation) {
        return INNER_CORNER_WEDGES[wrap(INNER_CORNER, orientation)].clone();
    }

    /** The unit direction of an Element face. */
    public static int[] faceDir(int face) {
        switch (face) {
            case FRONT:
                return new int[]{0, 0, 1};
            case BACK:
                return new int[]{0, 0, -1};
            case TOP:
                return new int[]{0, 1, 0};
            case BOTTOM:
                return new int[]{0, -1, 0};
            case RIGHT:
                return new int[]{1, 0, 0};
            default:
                return new int[]{-1, 0, 0};
        }
    }

    /** The Element face pointing along a unit axis direction, or -1. */
    public static int faceOf(int x, int y, int z) {
        for (int f = 0; f < 6; f++) {
            int[] d = faceDir(f);
            if (d[0] == x && d[1] == y && d[2] == z) {
                return f;
            }
        }
        return -1;
    }

    /** The corners (bits) on an Element face. */
    public static int faceCorners(int face) {
        int[] d = faceDir(face);
        int out = 0;
        for (int c = 0; c < 8; c++) {
            int[] p = corner(c);
            if (p[0] * d[0] + p[1] * d[1] + p[2] * d[2] == 1) {
                out |= 1 << c;
            }
        }
        return out;
    }

    /** A cube corner as -1/+1 per axis. */
    static int[] corner(int c) {
        return new int[]{(c & 1) == 0 ? -1 : 1, (c & 2) == 0 ? -1 : 1, (c & 4) == 0 ? -1 : 1};
    }

    static int cornerBit(int x, int y, int z) {
        return 1 << ((x > 0 ? 1 : 0) | (y > 0 ? 2 : 0) | (z > 0 ? 4 : 0));
    }

    /** The two faces a wedge's slope replaces (those missing both of its missing corners), Element order. */
    public static int[] wedgeCutFaces(int orientation) {
        int m = WEDGE_MASKS[wrap(WEDGE, orientation)];
        int[] out = new int[2];
        int n = 0;
        for (int f = 0; f < 6; f++) {
            if (Integer.bitCount(faceCorners(f) & ~m) == 2) { // the triangular ends lose only one
                out[n++] = f;
            }
        }
        return out;
    }

    /** Which way a shape slopes: towards its missing corners, unit length. */
    public static float[] normal(int style, int orientation) {
        int m = style == INNER_CORNER ? mask(style, orientation) : frameMask(style, orientation);
        float x = 0, y = 0, z = 0;
        for (int c = 0; c < 8; c++) {
            if ((m & 1 << c) == 0) {
                int[] p = corner(c);
                x += p[0];
                y += p[1];
                z += p[2];
            }
        }
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        return len == 0 ? new float[3] : new float[]{x / len, y / len, z / len};
    }

    // ---------------------------------------------------------------- turning and mirroring

    /**
     * The orientation a shape has after the grid it's in goes through {@code m}: a signed permutation matrix, row-major
     * (new = m * old), such as a quarter turn or a mirror. -1 if the style has no such orientation.
     */
    public static int transform(int style, int orientation, int[] m) {
        if (!isShaped(style)) {
            return orientation;
        }
        int mask = transformMask(frameMask(style, orientation), m);
        int o = orientationWithMask(style, mask);
        if (o < 0 && style == INNER_CORNER) {
            o = orientationWithMask(CORNER, mask);
        }
        return o;
    }

    /** A corner set put through {@code m}. */
    public static int transformMask(int mask, int[] m) {
        int out = 0;
        for (int c = 0; c < 8; c++) {
            if ((mask & 1 << c) != 0) {
                int[] p = corner(c);
                int[] q = apply(m, p);
                out |= cornerBit(q[0], q[1], q[2]);
            }
        }
        return out;
    }

    static int[] apply(int[] m, int[] v) {
        return new int[]{
            m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
            m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
            m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
        };
    }

    /** RIGHT and LEFT swapped: the slab byte that pushes a face, from the face (StarMade's Element.switchLeftRight). */
    public static int switchLeftRight(int face) {
        return face == RIGHT ? LEFT : face == LEFT ? RIGHT : face;
    }

    /** The face a slab's orientation byte pushes in, or -1 for bytes 6-31 (StarMade draws those as a plain cube). */
    public static int slabFace(int orientation) {
        return orientation >= 0 && orientation < 6 ? switchLeftRight(orientation) : -1;
    }

    /** The slab orientation byte that pushes {@code face} in. */
    public static int slabOrientation(int face) {
        return switchLeftRight(face);
    }

    /** A slab's orientation after {@code m} (bytes 6-31 stay). */
    public static int transformSlab(int orientation, int[] m) {
        int face = slabFace(orientation);
        if (face < 0) {
            return orientation;
        }
        int[] d = apply(m, faceDir(face));
        return slabOrientation(faceOf(d[0], d[1], d[2]));
    }

    /**
     * The orientation for a shape placed onto a surface facing {@code face} (the side of the block it was placed on that
     * it touches, pointing out at the new block): the one that rests on the most of that surface, and of those the one
     * whose slope faces the viewer most ({@code view} the direction looked in, or null). A wedge so sits flat on what it
     * is built on and ramps up away from the camera, as the game's build arrow would show it.
     */
    public static int orientationOnFace(int style, int face, float[] view) {
        int base = faceCorners(face ^ 1); // the new block's side against the surface
        int best = 0;
        float bestScore = -Float.MAX_VALUE;
        for (int o = 0; o < orientations(style); o++) {
            float[] n = normal(style, o);
            float facing = view == null ? 0 : -(n[0] * view[0] + n[1] * view[1] + n[2] * view[2]);
            float score = Integer.bitCount(mask(style, o) & base) * 10 + facing;
            if (score > bestScore) {
                bestScore = score;
                best = o;
            }
        }
        return best;
    }

    /**
     * Turns or mirrors a block's orientation in place, for whatever it is: a slab, a wedge, corner, tetra, hepta or
     * inner corner. Other blocks are left alone. Returns false if its shape has no orientation that fits.
     */
    public static boolean transform(Block b, int[] m) {
        short id = b.getBlockID();
        int slab = BlockTypeColors.getBlockSlab(id);
        int o;
        if (slab > 0) {
            o = transformSlab(b.getOrientation(), m);
        } else {
            int style = BlockTypeColors.getBlockStyle(id);
            if (!isShaped(style)) {
                return true;
            }
            o = transform(style, b.getOrientation(), m);
        }
        if (o < 0) {
            return false;
        }
        b.setOrientation((short) o);
        return true;
    }

    /** The identity matrix. */
    public static int[] identity() {
        return new int[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
    }

    /** The mirror across the plane normal to an axis (0 x, 1 y, 2 z). */
    public static int[] mirror(int axis) {
        int[] m = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        m[axis * 4] = -1;
        return m;
    }

    /** The product a * b (b applied first). */
    public static int[] mul(int[] a, int[] b) {
        int[] out = new int[9];
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                for (int k = 0; k < 3; k++) {
                    out[r * 3 + c] += a[r * 3 + k] * b[k * 3 + c];
                }
            }
        }
        return out;
    }
}
