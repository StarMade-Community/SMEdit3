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

import smc.smedit.logic.AttachmentLogic;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.GridLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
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

    /** {@code original} turned as a whole about {@code around}. */
    public static SparseMatrix<Block> rotateAround(SparseMatrix<Block> original, RotateParameters params, Point3i around) {
        return GridLogic.transform(original, p -> true, rotation(params, around), turnOf(params), null);
    }

    /** Where the block at p goes when turned by {@code params} about {@code around}. */
    static UnaryOperator<Point3i> rotation(RotateParameters params, Point3i around) {
        TransformInteger t = new TransformInteger();
        t.setIdentity();
        t.translate(-around.x, -around.y, -around.z);
        t.rotateEuler(params.getXRotate(), params.getYRotate(), params.getZRotate());
        t.translate(around.x, around.y, around.z);
        return p -> {
            Point4i out = new Point4i();
            t.transform(new Point4i(p.x, p.y, p.z, 1), out);
            return new Point3i(out.x, out.y, out.z);
        };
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
        RotateParameters params = (RotateParameters) p;
        Point3i core = findCore(original);
        Point3i lower = sm.getSelectedLower();
        Point3i upper = sm.getSelectedUpper();
        boolean selection = lower != null && upper != null;
        Point3i around = core;
        if (selection) {
            // A selection turns in place about its own centre.
            around = new Point3i(lower);
            around.add(upper);
            around.scale(1, 2);
        }
        // The core stays where the game needs it.
        Predicate<Point3i> scope = selection
                ? q -> GridLogic.inBox(q, lower, upper) && !q.equals(core)
                : q -> !q.equals(core);
        UnaryOperator<Point3i> turn = rotation(params, around);
        Set<Point3i> overwritten = new HashSet<>();
        SparseMatrix<Block> modified = GridLogic.transform(original, scope, turn, turnOf(params), overwritten);
        ShipLogic.ensureCore(modified, PluginUtils.getKind(sm, original));
        // Wiring, text and docks follow the blocks.
        AttachmentLogic.report(cb, "Check after rotating", AttachmentLogic.remap(sm, original,
                AttachmentLogic.follow(scope, turn, overwritten), true));
        return modified;
    }

    private Point3i findCore(SparseMatrix<Block> grid) {
        Point3i core = ShipLogic.findCore(grid);
        return core != null ? core : ShipLogic.core(); // a coreless entity turns about its origin
    }
}
