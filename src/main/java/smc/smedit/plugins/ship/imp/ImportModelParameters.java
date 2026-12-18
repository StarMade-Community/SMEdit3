/**
 * Copyright 2014
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.plugins.ship.imp;

import smc.smedit.ui.act.plugin.Description;

/**
 * Parameters for {@link ImportModelPlugin}. The {@code palette} is stored as a
 * CSV of block ids (see {@link ConversionPalette#toText()}) so it round-trips
 * through the String-only parameter persistence; a custom editor lets the user
 * build/preview it.
 *
 * @author SMEdit3
 **/
@Description(displayName = "Import 3D Model",
        shortDescription = "Import and voxelize a 3D model (OBJ, VRML, DAE, or Binvox)")
public class ImportModelParameters {

    @Description(displayName = "File",
            shortDescription = "Model to import (.obj, .wrl/.vrml, .dae, .binvox)", priority = 10)
    private String mFile;

    @Description(displayName = "Longest Dimension",
            shortDescription = "Scale the model so its longest side is this many blocks", priority = 20)
    private int mLongestDimension;

    @Description(displayName = "Solid Fill",
            shortDescription = "Fill the interior of closed meshes before hollowing (cleaner hull)",
            priority = 30)
    private boolean mSolid;

    @Description(displayName = "Hole Tolerance",
            shortDescription = "Treat gaps in the mesh up to 2x this many blocks wide as closed, so the interior still fills (0 = off; also fills crevices that narrow)",
            priority = 32)
    private int mHoleTolerance;

    @Description(displayName = "Refined Shapes",
            shortDescription = "Fit wedges, corners, tetras, heptas and slabs to the model's slopes (needs a closed mesh)",
            priority = 35)
    private boolean mRefinedShapes;

    @Description(displayName = "Hollow",
            shortDescription = "Keep only an outer shell of blocks; off leaves the whole volume solid (needs Solid Fill or Refined Shapes)",
            priority = 37)
    private boolean mHollow;

    @Description(displayName = "Shell Thickness",
            shortDescription = "How many blocks thick the hollow shell is", priority = 38)
    private int mShellThickness;

    @Description(displayName = "Blocks",
            shortDescription = "Which StarMade blocks the import may use; click Edit to choose",
            priority = 40)
    private String mPalette;

    @Description(displayName = "Core X (left/right)",
            shortDescription = "Where the ship core goes across the model's width", priority = 50)
    private int mCoreX;

    @Description(displayName = "Core Y (up/down)",
            shortDescription = "Where the ship core goes along the model's height", priority = 51)
    private int mCoreY;

    @Description(displayName = "Core Z (front/back)",
            shortDescription = "Where the ship core goes along the model's length", priority = 52)
    private int mCoreZ;

    public ImportModelParameters() {
        mLongestDimension = 100;
        mSolid = true;
        mRefinedShapes = true;
        mHoleTolerance = 1;
        mHollow = true;
        mShellThickness = 1;
        mPalette = ConversionPalette.defaultPalette().toText();
    }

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

    public boolean isSolid() {
        return mSolid;
    }

    public void setSolid(boolean solid) {
        mSolid = solid;
    }

    public boolean isRefinedShapes() {
        return mRefinedShapes;
    }

    public void setRefinedShapes(boolean refinedShapes) {
        mRefinedShapes = refinedShapes;
    }

    public String getPalette() {
        return mPalette;
    }

    public void setPalette(String palette) {
        mPalette = palette;
    }

    /** A {@link CorePlacement} ordinal. */
    public int getCoreX() {
        return mCoreX;
    }

    public void setCoreX(int coreX) {
        mCoreX = coreX;
    }

    public int getCoreY() {
        return mCoreY;
    }

    public void setCoreY(int coreY) {
        mCoreY = coreY;
    }

    public int getCoreZ() {
        return mCoreZ;
    }

    public void setCoreZ(int coreZ) {
        mCoreZ = coreZ;
    }

    public boolean isHollow() {
        return mHollow;
    }

    public void setHollow(boolean hollow) {
        mHollow = hollow;
    }

    public int getShellThickness() {
        return mShellThickness;
    }

    public void setShellThickness(int shellThickness) {
        mShellThickness = shellThickness;
    }

    public int getHoleTolerance() {
        return mHoleTolerance;
    }

    public void setHoleTolerance(int holeTolerance) {
        mHoleTolerance = holeTolerance;
    }
}
