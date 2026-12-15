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
package smc.smedit.plugins.ship.edit;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.List;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.SlopeLogic;
import smc.smedit.ship.logic.SmoothLogic;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class SmoothPlugin implements IBlocksPlugin {

    public static final String NAME = "Smooth";
    public static final String DESC = "Smooth the hull: slope its surface as StarMade does, or fill the gaps beside it with wedges and corners.";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.EDIT, EntityType.SHIP);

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
        return new SmoothParameters();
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
        SmoothParameters params = (SmoothParameters) p;
        SparseMatrix<Block> modified = new SparseMatrix<>(original);
        if (params.getMethod() == SmoothLogic.SLOPE) {
            SlopeLogic.slope(modified, params.getScope(), sm, cb);
        } else {
            SmoothLogic.smooth(modified, params.getScope(), params.getType(), sm, cb);
        }
        return modified;
    }
}
