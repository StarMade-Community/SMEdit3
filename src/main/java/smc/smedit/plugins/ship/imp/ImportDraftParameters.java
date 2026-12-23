package smc.smedit.plugins.ship.imp;

import smc.smedit.ui.act.plugin.Description;
import smc.smedit.util.draft.DraftGrid;

/** Parameters for {@link ImportDraftPlugin}. */
@Description(displayName = "Import 3D Model as Draft",
        shortDescription = "Turn a 3D model into a draft to build along in the game")
public class ImportDraftParameters {

    @Description(displayName = "File",
            shortDescription = "Model to convert (.obj, .wrl/.vrml, .dae)", priority = 10)
    private String mFile;

    @Description(displayName = "Longest Dimension",
            shortDescription = "Scale the model so its longest side is this many blocks", priority = 20)
    private int mLongestDimension = 100;

    @Description(displayName = "Detail (%)",
            shortDescription = "How much of the 8192 corners a draft can have the model may use; less gives simpler shapes that are easier to edit",
            priority = 30)
    private int mDetail = 50;

    @Description(displayName = "Snap To",
            shortDescription = "Where corners go: block corners fit hulls best, half blocks keep more of small models",
            priority = 40)
    private int mGrid = DraftGrid.CORNERS.ordinal();

    @Description(displayName = "Up Axis",
            shortDescription = "Which way is up in the file; try Z if the model lies on its back", priority = 50)
    private int mUpAxis;

    @Description(displayName = "Turn",
            shortDescription = "Turn the model around so that its front points forward (+Z)", priority = 60)
    private int mTurn;

    public String getFile() {
        return mFile;
    }

    public void setFile(String file) {
        mFile = file;
    }

    public int getLongestDimension() {
        return mLongestDimension;
    }

    public void setLongestDimension(int longestDimension) {
        mLongestDimension = longestDimension;
    }

    public int getDetail() {
        return mDetail;
    }

    public void setDetail(int detail) {
        mDetail = detail;
    }

    /** A {@link DraftGrid} ordinal. */
    public int getGrid() {
        return mGrid;
    }

    public void setGrid(int grid) {
        mGrid = grid;
    }

    /** 0 for y, 1 for z. */
    public int getUpAxis() {
        return mUpAxis;
    }

    public void setUpAxis(int upAxis) {
        mUpAxis = upAxis;
    }

    /** Quarter turns around the up axis, each taking +Z to +X. */
    public int getTurn() {
        return mTurn;
    }

    public void setTurn(int turn) {
        mTurn = turn;
    }
}
