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
package smc.smedit.plugins.planet.gen;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.List;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.vecmath.logic.MathUtils;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class VolcanoPlugin implements IBlocksPlugin {

    public static final String NAME = "Shape/Volcano";
    public static final String DESC = "One single mountain";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.GENERATE, EntityType.PLANET);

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
        return new VolcanoParameters();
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
        VolcanoParameters params = (VolcanoParameters) p;
        SparseMatrix<Block> modified = new SparseMatrix<Block>();
        fillGrid(modified, params, cb);
        return modified;
    }

    private void fillGrid(SparseMatrix<Block> grid, VolcanoParameters params, IPluginCallback cb) {
        cb.setStatus("Filling in terrain");
        cb.startTask(params.getPlanetRadius() * 2);
        for (int x = -params.getPlanetRadius(); x <= params.getPlanetRadius(); x++) {
            cb.workTask(1);
            for (int y = -params.getPlanetRadius(); y <= params.getPlanetRadius(); y++) {
                fillColumn(x, y, grid, params);
            }
        }
        cb.endTask();
    }

    private void fillColumn(int x, int y, SparseMatrix<Block> grid, VolcanoParameters params) {
        double r = Math.sqrt(x * x + y * y);
        if (r > params.getPlanetRadius()) {
            return; // out of radius        
        }
        int calderaHeight;
        if (params.getPlanetHeight() < 0) {
            calderaHeight = params.getPlanetHeight() + Math.abs(params.getCalderaDepth());
        } else {
            calderaHeight = params.getPlanetHeight() - Math.abs(params.getCalderaDepth());
        }
        int columnHeight;
        if (r < params.getCalderaRadius()) {
            columnHeight = (int) MathUtils.interpolate(r, 0, params.getCalderaRadius(), calderaHeight, params.getPlanetHeight());
        } else {
            columnHeight = (int) MathUtils.interpolateCos(r, params.getPlanetRadius(), params.getCalderaRadius(), 0, params.getPlanetHeight());
        }
        PluginUtils.fill(grid, x, 0, y, x, columnHeight, y, params.getFillWith(), 0);
    }
}
