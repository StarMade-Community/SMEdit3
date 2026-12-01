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
package smc.smedit.plugins.all.props;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import java.util.List;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class PropsPlugin implements IBlocksPlugin {

    public static final String NAME = "Properties...";
    public static final String DESC = "System Proeprties";
    public static final String AUTH = "Jo Jaquinta";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.FILE, EntityType.ALL);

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
        return new PropsParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params,
            StarMade sm, IPluginCallback cb) {
        PropsParameters p = (PropsParameters) params;
        p.setInvertXAxis(StarMadeLogic.isProperty(StarMadeLogic.INVERT_X_AXIS));
        p.setInvertYAxis(StarMadeLogic.isProperty(StarMadeLogic.INVERT_Y_AXIS));
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original,
            Object p, StarMade sm, IPluginCallback cb) {
        PropsParameters params = (PropsParameters) p;
        StarMadeLogic.setProperty(StarMadeLogic.INVERT_X_AXIS, params.isInvertXAxis());
        StarMadeLogic.setProperty(StarMadeLogic.INVERT_Y_AXIS, params.isInvertYAxis());
        return null;
    }
}
