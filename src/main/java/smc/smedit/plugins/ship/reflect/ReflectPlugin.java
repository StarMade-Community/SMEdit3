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
package smc.smedit.plugins.ship.reflect;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.List;
import java.util.Iterator;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.GridLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.CornerLogic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.WedgeLogic;
import smc.smedit.vecmath.Point3i;


public class ReflectPlugin implements IBlocksPlugin {

    public static final String NAME = "Reflect";
    public static final String DESC = "Reflect ship around the core.";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.MODIFY, EntityType.SHIP);
    private static final Logger log = Logger.getLogger(ReflectPlugin.class.getName());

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
        return new ReflectParameters();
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
        ReflectParameters params;
        params = (ReflectParameters) p;
        SparseMatrix<Block> modified;
        if ((sm.getSelectedLower() == null) || (sm.getSelectedUpper() == null)) {
            Point3i core;
            core = findCore(original);
            log.log(Level.INFO, "Core at: ", core);
            modified = reflectAround(original, params, core);
        } else {
            Point3i lower;
            lower = sm.getSelectedLower();
            Point3i upper;
            upper = sm.getSelectedUpper();
            Point3i center;
            center = new Point3i(lower);
            center.add(upper);
            center.scale(1, 2);
            modified = new SparseMatrix<>(original);
            SparseMatrix<Block> grid = GridLogic.extract(modified, lower, upper);
            GridLogic.delete(modified, lower, upper);
            grid = reflectAround(grid, params, center);
            GridLogic.insert(modified, grid, lower);
        }
        ShipLogic.ensureCore(modified);
        return modified;
    }

    private SparseMatrix<Block> reflectAround(SparseMatrix<Block> original,
            ReflectParameters params, Point3i around) {
        SparseMatrix<Block> modified;
        modified = new SparseMatrix<>();
        for (Iterator<Point3i> i = original.iteratorNonNull(); i.hasNext();) {
            Point3i inPoint;
            inPoint = i.next();
            Point3i outPoint = reflect(inPoint, around, params);
            Block b;
            b = original.get(inPoint);
            log.log(Level.INFO, "  "+inPoint+" -> "+outPoint);
            if (BlockGroups.isWedge(b.getBlockID()) || BlockGroups.isPowerWedge(b.getBlockID()) || (b.getBlockID() == Blocks.GLASS_WEDGE.getId())) {
                short ori;
                ori = b.getOrientation();
                ori = WedgeLogic.reflect(ori, params.isXReflect(), params.isYReflect(), params.isZReflect());
                if (ori >= 0) {
                    b.setOrientation(ori);
                } else {
                    log.log(Level.WARNING, "Could not rotate wedge ori=" + b.getOrientation());
                }
            }
            if (BlockGroups.isCorner(b.getBlockID()) || BlockGroups.isPowerCorner(b.getBlockID()) || (b.getBlockID() == Blocks.GLASS_CORNER.getId())) {
                short ori;
                ori = b.getOrientation();
                ori = CornerLogic.reflect(ori, params.isXReflect(), params.isYReflect(), params.isZReflect());
                if (ori >= 0) {
                    b.setOrientation(ori);
                } else {
                    log.log(Level.WARNING, "Could not rotate corner ori=" + b.getOrientation());
                }
            }
            modified.set(outPoint, b);
        }
        Point3i core;
        core = ShipLogic.findCore(modified);
        if (core != null) {
            if ((core.x != 8) || (core.y != 8) || (core.z != 8)) {
                Block c;
                c = modified.get(core);
                modified.set(core, null);
                modified.set(8, 8, 8, c);
            }
        }
        return modified;
    }

    private Point3i reflect(Point3i p, Point3i around, ReflectParameters params) {
        Point3i n;
        n = new Point3i(p);
        n.sub(around);
        if (params.isXReflect()) {
            n.x = -n.x;
        }
        if (params.isYReflect()) {
            n.y = -n.y;
        }
        if (params.isZReflect()) {
            n.z = -n.z;
        }
        n.add(around);
        return n;
    }

    private Point3i findCore(SparseMatrix<Block> grid) {
        for (Iterator<Point3i> i = grid.iteratorNonNull(); i.hasNext();) {
            Point3i xyz;
            xyz = i.next();
            if (grid.get(xyz).getBlockID() == Blocks.SHIP_CORE.getId()) {
                return xyz;
            }
        }
        return null;
    }
}
