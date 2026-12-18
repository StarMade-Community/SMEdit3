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
import smc.smedit.ship.shape.ShapeTable;
import smc.smedit.ship.logic.ShipLogic;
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
        ReflectParameters params = (ReflectParameters) p;
        Point3i core = findCore(original);
        Point3i lower = sm.getSelectedLower();
        Point3i upper = sm.getSelectedUpper();
        boolean selection = lower != null && upper != null;
        Point3i around = core;
        if (selection) {
            // A selection flips in place: about its own centre, so it stays in its box.
            around = new Point3i(lower);
            around.add(upper);
        } else {
            around = new Point3i(core);
            around.scale(2);
        }
        // The core stays where the game needs it.
        Predicate<Point3i> scope = selection
                ? q -> GridLogic.inBox(q, lower, upper) && !q.equals(core)
                : q -> !q.equals(core);
        Point3i twiceAround = around;
        UnaryOperator<Point3i> flip = q -> reflect(q, twiceAround, params);
        Set<Point3i> overwritten = new HashSet<>();
        SparseMatrix<Block> modified = GridLogic.transform(original, scope, flip, mirrorOf(params), overwritten);
        ShipLogic.ensureCore(modified, PluginUtils.getKind(sm, original));
        // Wiring, text and docks follow the blocks.
        AttachmentLogic.report(cb, "Check after reflecting", AttachmentLogic.remap(sm, original,
                AttachmentLogic.follow(scope, flip, overwritten), true));
        return modified;
    }

    private static int[] mirrorOf(ReflectParameters params) {
        return ShapeTable.mul(ShapeTable.mul(
                params.isXReflect() ? ShapeTable.mirror(0) : ShapeTable.identity(),
                params.isYReflect() ? ShapeTable.mirror(1) : ShapeTable.identity()),
                params.isZReflect() ? ShapeTable.mirror(2) : ShapeTable.identity());
    }

    /**
     * {@code p} mirrored on the reflected axes about the plane through {@code twiceAround}/2. Taking
     * twice the centre keeps it exact for a box with an even width: lower + upper - p maps the box
     * onto itself.
     */
    private Point3i reflect(Point3i p, Point3i twiceAround, ReflectParameters params) {
        return new Point3i(params.isXReflect() ? twiceAround.x - p.x : p.x,
                params.isYReflect() ? twiceAround.y - p.y : p.y,
                params.isZReflect() ? twiceAround.z - p.z : p.z);
    }

    private Point3i findCore(SparseMatrix<Block> grid) {
        Point3i core = ShipLogic.findCore(grid);
        return core != null ? core : ShipLogic.core(); // a coreless entity turns about its origin
    }
}
