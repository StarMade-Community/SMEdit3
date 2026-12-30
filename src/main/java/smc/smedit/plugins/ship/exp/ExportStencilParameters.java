package smc.smedit.plugins.ship.exp;

import smc.smedit.ui.act.plugin.Description;

@Description(displayName = "Image to Stencil", shortDescription = "Turn a picture into a stencil for the game's Paint tool. It is saved in the game's stencils folder and listed under Load there.")
public class ExportStencilParameters {

    /** One stencil, simplified to the shapes a stencil may have; or the whole picture as several to paste in order. */
    public static final int SINGLE = 0, SET = 1;

    @Description(displayName = "Picture", shortDescription = "PNG, JPG, GIF or BMP. Clean art with few colors works best", priority = 1)
    private String mFile;

    @Description(displayName = "Stencil name", shortDescription = "Letters, digits, spaces, _ and -. Leave empty to use the picture's name", priority = 2)
    private String mName = "";

    @Description(displayName = "Detail", shortDescription = "One stencil holds 64 shapes, so it simplifies the picture. A set keeps all detail, as stencils to paste on the same block in order", priority = 3)
    private int mDetail = SINGLE;

    @Description(displayName = "Size (blocks)", shortDescription = "Longest side of the picture in blocks, 1 to 16", priority = 4)
    private int mSize = 8;

    @Description(displayName = "Colors", shortDescription = "Most colors to keep, 1 to 16", priority = 5)
    private int mColors = 6;

    @Description(displayName = "Drop background", shortDescription = "Leave the color of the picture's top left corner unpainted", priority = 6)
    private boolean mDropBackground;

    @Description(displayName = "Gloss", shortDescription = "0 is matte, 255 shiny", priority = 7)
    private int mGloss = 40;

    @Description(displayName = "Replace existing", shortDescription = "Write over a stencil that has this name already", priority = 8)
    private boolean mReplace;

    public String getFile() {
        return mFile;
    }

    public void setFile(String file) {
        mFile = file;
    }

    public String getName() {
        return mName;
    }

    public void setName(String name) {
        mName = name;
    }

    public int getDetail() {
        return mDetail;
    }

    public void setDetail(int detail) {
        mDetail = detail;
    }

    public int getSize() {
        return mSize;
    }

    public void setSize(int size) {
        mSize = size;
    }

    public int getColors() {
        return mColors;
    }

    public void setColors(int colors) {
        mColors = colors;
    }

    public boolean isDropBackground() {
        return mDropBackground;
    }

    public void setDropBackground(boolean dropBackground) {
        mDropBackground = dropBackground;
    }

    public int getGloss() {
        return mGloss;
    }

    public void setGloss(int gloss) {
        mGloss = gloss;
    }

    public boolean isReplace() {
        return mReplace;
    }

    public void setReplace(boolean replace) {
        mReplace = replace;
    }
}
