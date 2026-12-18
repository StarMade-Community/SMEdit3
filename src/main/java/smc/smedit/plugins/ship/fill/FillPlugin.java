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
package smc.smedit.plugins.ship.fill;

import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.Blocks;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.BooleanMatrix3D;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.HullLogic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3i;


public class FillPlugin implements IBlocksPlugin {

    public static final String NAME = "Fill";
    public static final String DESC = "Autofill Ship Interior";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.MODIFY, EntityType.SHIP);
    private static final Logger log = Logger.getLogger(FillPlugin.class.getName());

    public static void fill(SparseMatrix<Block> modified, List<Point3i> interior, int numBlocks, short controllerID, short blockID, FillStrategy fillStrategy) {
        fill(modified, interior, numBlocks, controllerID, blockID, fillStrategy, null);
    }

    public static void fill(SparseMatrix<Block> modified, List<Point3i> interior, int numBlocks, short controllerID, short blockID, FillStrategy fillStrategy, IPluginCallback cb) {
        if (numBlocks <= 0) {
            return;
        }
        // Sorted last-first, so each placement takes the list's end: removing from the front was O(n)
        // per block, which hung on ships with a large interior.
        Collections.sort(interior, fillStrategy.reversed());
        log.log(Level.FINE, "Filling {0} into {1} interior cells", new Object[]{BlockGroups.BLOCK_NAMES.get(blockID), interior.size()});
        if ((controllerID > 0) && (interior.size() > 0)) {
            place(modified, interior, controllerID);
        }
        while ((numBlocks-- > 0) && (interior.size() > 0)) {
            place(modified, interior, blockID);
            if (cb != null) {
                cb.workTask(1);
            }
        }
    }

    private static void place(SparseMatrix<Block> modified, List<Point3i> interior, short blockID) {
        Block b = new Block();
        b.setBlockID(blockID);
        Point3i p = interior.remove(interior.size() - 1); // the next cell in fill order (see fill)
        modified.set(p, b);
    }

    public static void scopeInterior(SparseMatrix<Block> original, SparseMatrix<Block> modified, List<Point3i> interior, BooleanMatrix3D exterior, Point3i lower, Point3i upper, IPluginCallback cb) {
        cb.setStatus("Calculating interior");
        cb.startTask(original.size());
        for (Iterator<Point3i> i = original.iterator(); i.hasNext();) {
            Point3i p = i.next();
            if (exterior.contains(p)) {
                continue;
            }
            Block b = original.get(p);
            if (b != null) {
                modified.set(p, b);
                cb.workTask(1);
            } else {
                interior.add(p);
            }
        }
        cb.endTask();
        Point3i core = ShipLogic.findCore(modified);
        if (core == null) {
            core = ShipLogic.core(); // modify() adds it for ships; others are reached from the origin
        }
        int accessRadius = (int) (Math.pow(interior.size(), .333) / 200);
        for (Iterator<Point3i> i = interior.iterator(); i.hasNext();) {
            Point3i p = i.next();
            if ((Math.abs(p.x - core.x) <= accessRadius) || (Math.abs(p.y - core.y) <= accessRadius) || (Math.abs(p.z - core.z) <= accessRadius)) {
                i.remove();
            }
        }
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
        return new FillParameters();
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
        FillParameters params = (FillParameters) p;
        SparseMatrix<Block> modified = new SparseMatrix<>();
        List<Point3i> interior = new ArrayList<>();
        //Set<Point3i> exterior = HullLogic.findExterior(original, cb);
        BooleanMatrix3D exterior = HullLogic.findExteriorMatrix(original, cb);
        Point3i lower = new Point3i();
        Point3i upper = new Point3i();
        original.getBounds(lower, upper);
        scopeInterior(original, modified, interior, exterior, lower, upper, cb);
        ShipLogic.ensureCore(modified, PluginUtils.getKind(sm, original));
        int interiorSize = interior.size();
        int oneHundredPercent = params.getEmpty() + params.getMissileDumb()
                + params.getPower() + params.getSalvage()
                + params.getShield() + params.getThrusters() + params.getWeapon();
        cb.setStatus("Filling");
        cb.startTask(oneHundredPercent);
        fill(modified, interior, params.getThrusters() * interiorSize / oneHundredPercent, (short) -1, Blocks.THRUSTER_MODULE.getId(),
                new FillStrategy(FillStrategy.MINUS, FillStrategy.Z, lower, upper));
        cb.workTask(params.getThrusters());
        fill(modified, interior, params.getMissileDumb() * interiorSize / oneHundredPercent, Blocks.MISSILE_COMPUTER.getId(), Blocks.MISSILE_TUBE.getId(),
                new FillStrategy(FillStrategy.PLUS, FillStrategy.Z, lower, upper));
        cb.workTask(params.getMissileDumb());
        fill(modified, interior, params.getWeapon() * interiorSize / oneHundredPercent, Blocks.CANNON_COMPUTER.getId(), Blocks.CANNON_BARREL.getId(),
                new FillStrategy(FillStrategy.OUTSIDE, FillStrategy.X, lower, upper));
        cb.workTask(params.getWeapon());
        fill(modified, interior, params.getSalvage() * interiorSize / oneHundredPercent, Blocks.SALVAGE_COMPUTER.getId(), Blocks.SALVAGE_MODULE.getId(),
                new FillStrategy(FillStrategy.OUTSIDE, FillStrategy.Y, lower, upper));
        cb.workTask(params.getSalvage());
        // Power reactors are standalone modules (no controller block).
        fill(modified, interior, params.getPower() * interiorSize / oneHundredPercent, (short) -1, Blocks.POWER_REACTOR.getId(),
                new FillStrategy(FillStrategy.CENTER, FillStrategy.X | FillStrategy.Y | FillStrategy.Z, lower, upper));
        cb.workTask(params.getPower());
        fill(modified, interior, params.getShield() * interiorSize / oneHundredPercent, (short) -1, Blocks.SHIELD_CAPACITOR.getId(),
                new FillStrategy(FillStrategy.OUTSIDE, FillStrategy.X | FillStrategy.Y | FillStrategy.Z, lower, upper));
        cb.workTask(params.getShield());
        cb.endTask();
        return modified;
    }
}
