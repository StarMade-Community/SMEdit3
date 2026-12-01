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
 */
package smc.smedit.plugins.ship.text;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.List;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.plugins.ship.imp.PlotLogic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3i;


/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 */
public class ImagePlugin implements IBlocksPlugin {

    public static final String NAME = "Image";
    public static final String DESC = "Paint image on the hull.";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.PAINT, EntityType.SHIP, EntityType.STATION, EntityType.SHOP);
    private static final Logger log = Logger.getLogger(ImagePlugin.class.getName());

    private Point3i mStartingPoint;
    private Point3i mAdvanceVector;
    private int mAdvanceLength;
    private Point3i mHeightVector;
    private int mHeightLength;
    private Point3i mDepthVector;
    private int mDepthLength;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return DESC;
    }

    @Override
    public String getAuthor() {
        return AUTH;
    }

    @Override
    public Object newParameterBean() {
        return new ImageParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params,
            StarMade sm, IPluginCallback cb) {
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original,
            Object p, StarMade sm, IPluginCallback cb) {
        ImageParameters params;
        params = (ImageParameters) p;
        Point3i lower;
        lower = new Point3i();
        Point3i upper;
        upper = new Point3i();
        PluginUtils.getEffectiveSelection(sm, original, lower, upper);
        if (cb != null) {
            cb.setStatus("Adding text");
        }
        setupExtent(lower, upper);
        BufferedImage text;
        text = setupImage(params, cb);
        if (text == null) {
            return null;
        }

        if (cb != null) {
            cb.startTask(mAdvanceLength);
        }
        SparseMatrix<Block> modified;
        modified = new SparseMatrix<>(original);
        Point3i advance;
        advance = new Point3i(mStartingPoint);
        for (int x = 0; x < mAdvanceLength; x++) {
            Point3i height;
            height = new Point3i(advance);
            for (int y = 0; y < mHeightLength; y++) {
                int rgb;
                rgb = text.getRGB(x, y);
                if ((rgb & 0xFF000000) != 0) {
                    
                    log.log(Level.INFO, "X");
                    short id;
                    id = PlotLogic.mapColor(rgb);
                    Point3i depth;
                    depth = new Point3i(height);
                    for (int z = 0; z < mDepthLength; z++) {
                        Block oldBlock;
                        oldBlock = modified.get(depth);
                        if (oldBlock != null) {
                            Block newBlock;
                            newBlock = BlockGroups.colorize(oldBlock, id);
                            modified.set(depth, newBlock);
                        }
                        depth.add(mDepthVector);
                    }
                } else {
                    log.log(Level.INFO, " ");
                }
                height.add(mHeightVector);
            }
            advance.add(mAdvanceVector);
            if (cb != null) {
                cb.workTask(1);
            }
        }
        ShipLogic.ensureCore(modified, PluginUtils.getKind(sm, original));
        if (cb != null) {
            cb.endTask();
        }
        return modified;
    }

    private BufferedImage setupImage(ImageParameters params, IPluginCallback cb) {
        BufferedImage picture;
        picture = null;
        try {
            picture = ImageIO.read(new File(params.getFile()));
            BufferedImage img;
            img = new BufferedImage(mAdvanceLength, mHeightLength, BufferedImage.TYPE_4BYTE_ABGR);
            Graphics g;
            g = img.getGraphics();
            g.drawImage(picture, 0, 0, mAdvanceLength, mHeightLength, 0, 0, picture.getWidth(), picture.getHeight(), null);
            g.dispose();
            return img;
        } catch (IOException e) {
            cb.setError(e);
            return null;
        }
    }

    private void setupExtent(Point3i lower, Point3i upper) {
        int xSpan;
        xSpan = upper.x - lower.x + 1;
        int ySpan;
        ySpan = upper.y - lower.y + 1;
        int zSpan;
        zSpan = upper.z - lower.z + 1;
        mStartingPoint = lower;
        mAdvanceLength = Math.max(xSpan, Math.max(ySpan, zSpan));
        if (mAdvanceLength == xSpan) {
            mAdvanceVector = new Point3i(1, 0, 0);
            if (ySpan >= zSpan) {
                mHeightVector = new Point3i(0, 1, 0);
                mHeightLength = ySpan;
                mDepthVector = new Point3i(0, 0, 1);
                mDepthLength = zSpan;
            } else {
                mHeightVector = new Point3i(0, 0, 1);
                mHeightLength = zSpan;
                mDepthVector = new Point3i(0, 1, 0);
                mDepthLength = ySpan;
            }
        } else if (mAdvanceLength == ySpan) {
            mAdvanceVector = new Point3i(0, 1, 0);
            if (xSpan >= zSpan) {
                mHeightVector = new Point3i(1, 0, 0);
                mHeightLength = xSpan;
                mDepthVector = new Point3i(0, 0, 1);
                mDepthLength = zSpan;
            } else {
                mHeightVector = new Point3i(0, 0, 1);
                mHeightLength = zSpan;
                mDepthVector = new Point3i(1, 0, 0);
                mDepthLength = xSpan;
            }
        } else if (mAdvanceLength == zSpan) {
            mAdvanceVector = new Point3i(0, 0, 1);
            if (xSpan >= ySpan) {
                mHeightVector = new Point3i(1, 0, 0);
                mHeightLength = xSpan;
                mDepthVector = new Point3i(0, 1, 0);
                mDepthLength = ySpan;
            } else {
                mHeightVector = new Point3i(0, 1, 0);
                mHeightLength = ySpan;
                mDepthVector = new Point3i(1, 0, 0);
                mDepthLength = xSpan;
            }
        }
        log.log(Level.INFO, "Advance={0} x {1}", new Object[]{mAdvanceVector, mAdvanceLength});
        log.log(Level.INFO, "Height={0} x {1}", new Object[]{mHeightVector, mHeightLength});
        log.log(Level.INFO, "Depth={0} x {1}", new Object[]{mDepthVector, mDepthLength});
    }
}
