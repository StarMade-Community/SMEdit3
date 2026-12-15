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
package smc.smedit.plugins.ship.rotate;

import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.List;
import java.util.Iterator;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.GridLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3i;
import smc.smedit.vecmath.Point4i;
import smc.smedit.vecmath.logic.TransformInteger;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 * @Auther Robert Barefoot for SMEdit - version 1.1
 **/
public class RotatePlugin implements IBlocksPlugin {

    public static final String NAME = "Rotate";
    public static final String DESC = "Rotate ship around the core.";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.MODIFY, EntityType.SHIP, EntityType.STATION);
    private static final Logger log = Logger.getLogger(RotatePlugin.class.getName());

    public static SparseMatrix<Block> rotateAround(SparseMatrix<Block> original, RotateParameters params, Point3i around) {
        Point4i inPoint;
        inPoint = new Point4i();
        Point4i outPoint;
        outPoint = new Point4i();
        TransformInteger t;
        t = new TransformInteger();
        t.setIdentity();
        t.translate(-around.x, -around.y, -around.z);
        t.rotateEuler(params.getXRotate(), params.getYRotate(), params.getZRotate());
        t.translate(around.x, around.y, around.z);
        log.log(Level.INFO, "Matrix: ", t);
        int[] turn = turnOf(params);
        SparseMatrix<Block> modified = new SparseMatrix<Block>();
        for (Iterator<Point3i> i = original.iteratorNonNull(); i.hasNext();) {
            Point3i xyz;
            xyz = i.next();
            inPoint.x = xyz.x;
            inPoint.y = xyz.y;
            inPoint.z = xyz.z;
            inPoint.w = 1;
            Block b;
            b = original.get(xyz);
            t.transform(inPoint, outPoint);
            log.log(Level.INFO, "  "+inPoint+" -> "+outPoint);
            if (!ShapeTable.transform(b, turn)) {
                log.log(Level.INFO, "Could not turn block " + b.getBlockID() + " ori=" + b.getOrientation());
            }
            modified.set(outPoint.x, outPoint.y, outPoint.z, b);
        }
        return modified;
    }

    /** The quarter-turn the positions go through, as a 3x3 signed permutation (new = m * old). */
    static int[] turnOf(RotateParameters params) {
        TransformInteger r = new TransformInteger();
        r.setIdentity();
        r.rotateEuler(params.getXRotate(), params.getYRotate(), params.getZRotate());
        return new int[]{r.m00, r.m01, r.m02, r.m10, r.m11, r.m12, r.m20, r.m21, r.m22};
    }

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
        return new RotateParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        RotateParameters params;
        params = (RotateParameters) p;
        SparseMatrix<Block> modified;
        if ((sm.getSelectedLower() == null) || (sm.getSelectedUpper() == null)) {
            Point3i core;
            core = findCore(original);
            log.log(Level.INFO, "Core at: ", core);
            modified = rotateAround(original, params, core);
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
            SparseMatrix<Block> grid;
            grid = GridLogic.extract(modified, lower, upper);
            GridLogic.delete(modified, lower, upper);
            grid = rotateAround(grid, params, center);
            GridLogic.insert(modified, grid, lower);
        }
        ShipLogic.ensureCore(modified, PluginUtils.getKind(sm, original));
        return modified;
    }

    private Point3i findCore(SparseMatrix<Block> grid) {
        Point3i core = ShipLogic.findCore(grid);
        return core != null ? core : ShipLogic.core(); // a coreless entity turns about its origin
    }
}
