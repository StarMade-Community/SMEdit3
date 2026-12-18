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
package smc.smedit.plugins.ship.scale;

import smc.smedit.logic.AttachmentLogic;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.ArrayList;
import java.util.List;
import java.util.Iterator;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.logic.Point3fLogic;


public class ScalePlugin implements IBlocksPlugin {

    public static final String NAME = "Scale";
    public static final String DESC = "Scale ship's size.";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.MODIFY, EntityType.SHIP, EntityType.STATION, EntityType.SHOP);
    private static final Logger log = Logger.getLogger(ScalePlugin.class.getName());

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
        return new ScaleParameters();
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
        ScaleParameters params;
        params = (ScaleParameters) p;
        //System.out.println("Params: X="+params.getXRotate()
        //        +", Y="+params.getYRotate()
        //        +", Z="+params.getZRotate());
        Point3i core;
        core = findCore(original);
        log.log(Level.INFO, "  Core at ", core);
        SparseMatrix<Block> modified;
        modified = new SparseMatrix<>();
        Point3f size;
        size = new Point3f(1, 1, 1);
        size.x *= params.getXScale();
        size.y *= params.getYScale();
        size.z *= params.getZScale();
        size = Point3fLogic.abs(size);
        size = Point3fLogic.ceil(size);
        log.log(Level.INFO, "Block size", size);
        for (Iterator<Point3i> i = original.iteratorNonNull(); i.hasNext();) {
            Point3i xyz;
            xyz = i.next();
            Block b;
            b = original.get(xyz);
            Point3f fPoint;
            fPoint = transform(xyz, core, params);
            log.log(Level.FINE, "  {0} -> {1}", new Object[]{xyz, fPoint});
            if (b.getBlockID() != Blocks.SHIP_CORE.getId()) {
                for (int x = 0; x < size.x; x++) {
                    for (int y = 0; y < size.y; y++) {
                        for (int z = 0; z < size.z; z++) {
                            Block newB;
                            newB = new Block(b);
                            if (BlockGroups.isController(newB.getBlockID())) {
                                newB.setBlockID(BlockGroups.controlledBlock(newB.getBlockID()));
                            }
                            set(fPoint, x, y, z, modified, newB);
                        }
                    }
                }
            }
        }
        ShipLogic.ensureCore(modified, PluginUtils.getKind(sm, original));
        // Text and docks go to the first cell of their block's scaled copy. Wiring can't follow:
        // scaling turns controllers into the blocks they control (copies would duplicate them).
        final Point3i at = core;
        List<String> notes = new ArrayList<>(AttachmentLogic.remap(sm, original, q -> q.equals(at) ? q : round(transform(q, at, params)), false));
        Logic logic = PluginUtils.getLogic(sm, original, false);
        if (logic != null && !logic.getControllers().isEmpty()) {
            logic.setControllers(new ArrayList<>());
            notes.add(0, "Scaling replaces controllers (computers, the core's links) with plain blocks, "
                    + "so the wiring was cleared; re-link them in game.");
        }
        AttachmentLogic.report(cb, "Check after scaling", notes);
        return modified;
    }

    private static Point3i round(Point3f f) {
        return new Point3i(Math.round(f.x), Math.round(f.y), Math.round(f.z));
    }

    private void set(Point3f iPoint, int x, int y, int z,
            SparseMatrix<Block> grid, Block b) {
        // Round to the nearest cell; a cast truncates toward zero, which shifted every negative
        // coordinate by one onto its neighbour.
        x = Math.round(iPoint.x + x);
        y = Math.round(iPoint.y + y);
        z = Math.round(iPoint.z + z);
        grid.set(x, y, z, b);
    }

    private static Point3f transform(Point3i ori, Point3i core, ScaleParameters params) {
        Point3f trans;
        trans = new Point3f();
        trans.x = transform(ori.x, core.x, params.getXScale());
        trans.y = transform(ori.y, core.y, params.getYScale());
        trans.z = transform(ori.z, core.z, params.getZScale());
        return trans;
    }

    private static float transform(int ori, int core, float scale) {
        return (ori - core) * scale + core; // in float: an int would truncate the scaled offset
    }

    private Point3i findCore(SparseMatrix<Block> grid) {
        Point3i core = ShipLogic.findCore(grid);
        return core != null ? core : ShipLogic.core(); // a coreless entity turns about its origin
    }
}
