package smc.smedit.plugins.ship.reflect;

import smc.smedit.ui.act.plugin.Description;

/**
 * Parameters for {@link SymmetrizePlugin}: per axis, which side of the core to keep ({@code 1} the
 * positive side, {@code -1} the negative side) and mirror onto the other, or {@code 0} to leave it.
 *
 * @author SMEdit3
 **/
@Description(displayName = "Symmetrize",
        shortDescription = "Mirror one side of the entity onto the other, across the plane through the core")
public class SymmetrizeParameters {

    @Description(displayName = "Port/Starboard (X)", shortDescription = "Side kept and mirrored across X", priority = 10)
    private int mXKeep;
    @Description(displayName = "Dorsal/Ventral (Y)", shortDescription = "Side kept and mirrored across Y", priority = 11)
    private int mYKeep;
    @Description(displayName = "Fore/Aft (Z)", shortDescription = "Side kept and mirrored across Z", priority = 12)
    private int mZKeep;

    public int getXKeep() {
        return mXKeep;
    }

    public void setXKeep(int xKeep) {
        mXKeep = xKeep;
    }

    public int getYKeep() {
        return mYKeep;
    }

    public void setYKeep(int yKeep) {
        mYKeep = yKeep;
    }

    public int getZKeep() {
        return mZKeep;
    }

    public void setZKeep(int zKeep) {
        mZKeep = zKeep;
    }
}
