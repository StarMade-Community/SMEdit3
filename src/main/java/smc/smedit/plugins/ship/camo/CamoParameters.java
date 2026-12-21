package smc.smedit.plugins.ship.camo;

import smc.smedit.data.Blocks;
import smc.smedit.ui.act.plugin.Description;

/**
 * Settings of {@link CamoPlugin}.
 *
 * @author SMEdit3
 **/
@Description(displayName = "Camo", shortDescription = "Paint hull in a camouflage pattern")
public class CamoParameters {

    /** Repaint only blocks already in one of the camo's colors, so trim and other parts keep theirs. */
    public static final int OWN_COLORS = 0;
    /** Repaint all armor. */
    public static final int ALL_ARMOR = 1;

    @Description(displayName = "Background", shortDescription = "Full block; slabs and shapes follow it", priority = 1)
    private short mBackground;
    @Description(displayName = "Color 1", priority = 2)
    private short mColor1;
    @Description(displayName = "Color 1 %", shortDescription = "About how much of the pattern it takes; 0 = unused", priority = 3)
    private double mPercent1;
    @Description(displayName = "Color 2", shortDescription = "Lies on top of color 1", priority = 4)
    private short mColor2;
    @Description(displayName = "Color 2 %", priority = 5)
    private double mPercent2;
    @Description(displayName = "Color 3", shortDescription = "Lies on top of color 2", priority = 6)
    private short mColor3;
    @Description(displayName = "Color 3 %", priority = 7)
    private double mPercent3;
    @Description(displayName = "Pattern", priority = 8)
    private int mStyle;
    @Description(displayName = "Scale", shortDescription = "Size of the patches, 0.1 to 10; 1 suits a ship of a few hundred blocks", priority = 9)
    private double mScale;
    @Description(displayName = "Band Width", shortDescription = "0.1 to 10; slanted bands only: wider, without being longer", priority = 10)
    private double mBandWidth;
    @Description(displayName = "Rotation: Turn", shortDescription = "Degrees; positive swings the front of the pattern to the right (+X)", priority = 11)
    private double mTurn;
    @Description(displayName = "Rotation: Tilt", shortDescription = "Degrees; positive tips the front of the pattern up", priority = 12)
    private double mTilt;
    @Description(displayName = "Rotation: Roll", shortDescription = "Degrees; positive leans the top of the pattern to the right (+X)", priority = 13)
    private double mRoll;
    @Description(displayName = "Seed", shortDescription = "Another number gives another layout", priority = 14)
    private int mSeed;
    @Description(displayName = "Same Left and Right", priority = 15)
    private boolean mMirror;
    @Description(displayName = "Repaint", shortDescription = "Only within the selection, if there is one", priority = 16)
    private int mRepaint;

    public CamoParameters() {
        mBackground = Blocks.OLIVE_ADVANCED_ARMOR.getId();
        mColor1 = Blocks.OLIVE_STANDARD_ARMOR.getId();
        mPercent1 = 33;
        mColor2 = Blocks.OLIVE_HULL.getId();
        mPercent2 = 11;
        mColor3 = Blocks.DARK_GREY_STANDARD_ARMOR.getId();
        mPercent3 = 0;
        mStyle = CamoPattern.BANDS;
        mScale = 1;
        mBandWidth = 1;
        mTurn = 0;
        mTilt = 0;
        mRoll = 0;
        mSeed = 1;
        mMirror = false;
        mRepaint = OWN_COLORS;
    }

    public short getBackground() {
        return mBackground;
    }

    public void setBackground(short background) {
        mBackground = background;
    }

    public short getColor1() {
        return mColor1;
    }

    public void setColor1(short color1) {
        mColor1 = color1;
    }

    public double getPercent1() {
        return mPercent1;
    }

    public void setPercent1(double percent1) {
        mPercent1 = percent1;
    }

    public short getColor2() {
        return mColor2;
    }

    public void setColor2(short color2) {
        mColor2 = color2;
    }

    public double getPercent2() {
        return mPercent2;
    }

    public void setPercent2(double percent2) {
        mPercent2 = percent2;
    }

    public short getColor3() {
        return mColor3;
    }

    public void setColor3(short color3) {
        mColor3 = color3;
    }

    public double getPercent3() {
        return mPercent3;
    }

    public void setPercent3(double percent3) {
        mPercent3 = percent3;
    }

    public int getStyle() {
        return mStyle;
    }

    public void setStyle(int style) {
        mStyle = style;
    }

    public double getScale() {
        return mScale;
    }

    public void setScale(double scale) {
        mScale = scale;
    }

    public double getBandWidth() {
        return mBandWidth;
    }

    public void setBandWidth(double bandWidth) {
        mBandWidth = bandWidth;
    }

    public double getTurn() {
        return mTurn;
    }

    public void setTurn(double turn) {
        mTurn = turn;
    }

    public double getTilt() {
        return mTilt;
    }

    public void setTilt(double tilt) {
        mTilt = tilt;
    }

    public double getRoll() {
        return mRoll;
    }

    public void setRoll(double roll) {
        mRoll = roll;
    }

    public int getSeed() {
        return mSeed;
    }

    public void setSeed(int seed) {
        mSeed = seed;
    }

    public boolean isMirror() {
        return mMirror;
    }

    public void setMirror(boolean mirror) {
        mMirror = mirror;
    }

    public int getRepaint() {
        return mRepaint;
    }

    public void setRepaint(int repaint) {
        mRepaint = repaint;
    }
}
