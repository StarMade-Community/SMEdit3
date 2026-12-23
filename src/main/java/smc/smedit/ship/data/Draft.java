package smc.smedit.ship.data;

import java.util.List;

/**
 * A StarMade draft: the points, lines and polygons a player sketches around an entity as a guide for
 * building (SM: {@code buildtools.Draft}). Coordinates are whole half blocks from the centre of the core
 * block, so block centres are even and block corners odd.
 */
public record Draft(List<Shape> shapes, List<Label> labels) {

    /** Most corners one polygon may have, and all shapes together; the game refuses a draft with more. */
    public static final int MAX_POLYGON = 64;
    public static final int MAX_CORNERS = 8192;

    /**
     * A point (1 corner), line (2) or polygon (3 or more).
     *
     * @param corners x, y, z of each corner in turn
     * @param block   the block type it is to be built of, or 0 for none
     */
    public record Shape(int[] corners, short block) {
        public int size() {
            return corners.length / 3;
        }
    }

    /**
     * A text on a part of the draft, given by that part's corners; without text it shows a measurement.
     *
     * @param line whether it is on a line of its own that is no shape
     */
    public record Label(int[] corners, String text, boolean line) {
    }

    public Draft {
        shapes = List.copyOf(shapes);
        labels = List.copyOf(labels);
    }

    public boolean isEmpty() {
        return shapes.isEmpty() && labels.isEmpty();
    }

    /** The corners of all shapes together, which {@link #MAX_CORNERS} limits. */
    public int cornerCount() {
        return shapes.stream().mapToInt(Shape::size).sum();
    }
}
