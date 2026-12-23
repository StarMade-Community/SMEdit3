package smc.smedit.util.draft;

/** The grid a converted model's corners are put on; the same choices the game's drafting tool has. */
public enum DraftGrid {
    /** Block corners: flat sides lie between blocks, so a hull built from the draft fits it exactly. */
    CORNERS(2, 1),
    /** Block centers: the draft runs through the middle of the blocks. */
    CENTERS(2, 0),
    /** Both: twice as fine, for small models. */
    HALF(1, 0);

    private final int mStep;
    private final int mOrigin;

    DraftGrid(int step, int origin) {
        mStep = step;
        mOrigin = origin;
    }

    public static DraftGrid of(int ordinal) {
        return ordinal >= 0 && ordinal < values().length ? values()[ordinal] : CORNERS;
    }

    /** Where 0 lands, in half blocks: the plane a symmetric model is mirrored at. */
    int origin() {
        return mOrigin;
    }

    /** The grid point nearest to a position in blocks, in half blocks; the same distance off for v and -v. */
    int snap(double v) {
        int steps = (int) Math.floor(Math.abs(v) * 2 / mStep + 0.5);
        return mOrigin + mStep * (v < 0 ? -steps : steps);
    }
}
