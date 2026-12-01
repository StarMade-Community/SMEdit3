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
package smc.smedit.data;

import smc.smedit.ship.data.Blueprint;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import smc.smedit.logic.LayerModel;
import smc.smedit.logic.SelectionModel;
import smc.smedit.scene.SceneModel;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IStarMadePluginFactory;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.vecmath.Point3i;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class StarMade extends PCSBean {

    private File mBaseDir;
    private List<String> mBlueprints;
    private List<String> mDefaultBlueprints;
    private List<Entity> mEntities;
    private ClassLoader mModLoader;
    private List<IBlocksPlugin> mBlocksPlugins;
    private List<IStarMadePluginFactory> mPluginFactories;
    private Properties mProps;
    private short mSelectedBlockType;
    private Point3i mSelectedUpper;
    private Point3i mSelectedLower;
    private final SelectionModel mSelection = new SelectionModel();
    private final LayerModel mLayers = new LayerModel();
    private SceneModel mSceneModel;
    private String mStatusMessage;
    private IBlocksPlugin mViewFilter;
    private ShipSpec mCurrentModel;
    private SparseMatrix<Block> mModel;
    /** Control map from the loaded blueprint, and the exact grid it belongs to. */
    private Logic mLoadedLogic;
    private SparseMatrix<Block> mLoadedLogicModel;
    /** meta.smbpm from the loaded blueprint, and the exact grid it belongs to. */
    private BlueprintMeta mLoadedMeta;
    private List<Blueprint> mLoadedChildren;
    private SparseMatrix<Block> mLoadedChildrenModel;
    private SparseMatrix<Block> mLoadedMetaModel;

    public StarMade() {
        mBlocksPlugins = new ArrayList<>();
        mPluginFactories = new ArrayList<>();
        mSelectedBlockType = -1;
    }

    public File getBaseDir() {
        return mBaseDir;
    }

    public void setBaseDir(File baseDir) {
        mBaseDir = baseDir;
    }

    public List<String> getBlueprints() {
        return mBlueprints;
    }

    public void setBlueprints(List<String> blueprints) {
        mBlueprints = blueprints;
    }

    public List<String> getDefaultBlueprints() {
        return mDefaultBlueprints;
    }

    public void setDefaultBlueprints(List<String> defaultBlueprints) {
        mDefaultBlueprints = defaultBlueprints;
    }

    public List<Entity> getEntities() {
        return mEntities;
    }

    public void setEntities(List<Entity> entities) {
        mEntities = entities;
    }

    public ClassLoader getModLoader() {
        return mModLoader;
    }

    public void setModLoader(ClassLoader modLoader) {
        mModLoader = modLoader;
    }

    public List<IBlocksPlugin> getBlocksPlugins() {
        return mBlocksPlugins;
    }

    public void setBlocksPlugins(List<IBlocksPlugin> blocksPlugins) {
        mBlocksPlugins = blocksPlugins;
    }

    public Properties getProps() {
        return mProps;
    }

    public void setProps(Properties props) {
        mProps = props;
    }

    /** The shared block-selection model (selection modes + the current selected set). */
    public SelectionModel getSelection() {
        return mSelection;
    }

    /** The shared layer/visibility model (block groups that can be hidden in the viewport). */
    public LayerModel getLayers() {
        return mLayers;
    }

    /**
     * The live multi-entity scene document (lazily created). Its active object's
     * grid is, by reference, the editor's single working grid ({@link #getModel()}).
     */
    public SceneModel getSceneModel() {
        if (mSceneModel == null) {
            mSceneModel = new SceneModel(this);
        }
        return mSceneModel;
    }

    public short getSelectedBlockType() {
        return mSelectedBlockType;
    }

    public void setSelectedBlockType(short selectedBlockType) {
        mSelectedBlockType = selectedBlockType;
    }

    public Point3i getSelectedUpper() {
        return mSelectedUpper;
    }

    public void setSelectedUpper(Point3i selectedUpper) {
        mSelectedUpper = selectedUpper;
    }

    public Point3i getSelectedLower() {
        return mSelectedLower;
    }

    public void setSelectedLower(Point3i selectedLower) {
        mSelectedLower = selectedLower;
    }

    public String getStatusMessage() {
        return mStatusMessage;
    }

    public void setStatusMessage(String statusMessage) {
        queuePropertyChange("statusMessage", mStatusMessage, statusMessage);
        mStatusMessage = statusMessage;
        firePropertyChange();
    }

    public IBlocksPlugin getViewFilter() {
        return mViewFilter;
    }

    public void setViewFilter(IBlocksPlugin viewFilter) {
        mViewFilter = viewFilter;
    }

    public ShipSpec getCurrentModel() {
        return mCurrentModel;
    }

    public void setCurrentModel(ShipSpec currentModel) {
        queuePropertyChange("currentModel", mCurrentModel, currentModel);
        mCurrentModel = currentModel;
        firePropertyChange();
    }

    public SparseMatrix<Block> getModel() {
        return mModel;
    }

    public void setModel(SparseMatrix<Block> model) {
        queuePropertyChange("model", mModel, model);
        mModel = model;
        firePropertyChange();
    }

    /**
     * Records the control map loaded with a blueprint, tied to the exact grid it
     * describes. On save the logic is only reused when the current model is still
     * that same grid instance (see {@link #getLogicFor}), so an imported, new, or
     * plugin-replaced grid never inherits a stale ship's wiring.
     */
    public void setLoadedLogic(Logic logic, SparseMatrix<Block> model) {
        mLoadedLogic = logic;
        mLoadedLogicModel = model;
    }

    /**
     * @return the loaded control map iff {@code model} is the very grid it was
     *         loaded with; otherwise {@code null} (write an empty, valid map).
     */
    public Logic getLogicFor(SparseMatrix<Block> model) {
        if (mLoadedLogic != null && mLoadedLogicModel == model) {
            return mLoadedLogic;
        }
        return null;
    }

    /** Records the meta loaded with a blueprint, tied to the exact grid it describes (see {@link #setLoadedLogic}). */
    public void setLoadedMeta(BlueprintMeta meta, SparseMatrix<Block> model) {
        mLoadedMeta = meta;
        mLoadedMetaModel = model;
    }

    /** @return the loaded meta iff {@code model} is the very grid it was loaded with; otherwise {@code null}. */
    public BlueprintMeta getMetaFor(SparseMatrix<Block> model) {
        return mLoadedMeta != null && mLoadedMetaModel == model ? mLoadedMeta : null;
    }

    /** Records the rail-docked children loaded with a blueprint, tied to its grid (see {@link #setLoadedLogic}). */
    public void setLoadedChildren(List<Blueprint> children, SparseMatrix<Block> model) {
        mLoadedChildren = children;
        mLoadedChildrenModel = model;
    }

    /**
     * The children loaded with {@code model}, handed over once (the scene turns them into objects),
     * or an empty list.
     */
    public List<Blueprint> takeChildrenFor(SparseMatrix<Block> model) {
        if (mLoadedChildren == null || mLoadedChildrenModel != model) {
            return List.of();
        }
        List<Blueprint> children = mLoadedChildren;
        mLoadedChildren = null;
        mLoadedChildrenModel = null;
        return children;
    }

    public List<IStarMadePluginFactory> getPluginFactories() {
        return mPluginFactories;
    }

    public void setPluginFactories(List<IStarMadePluginFactory> pluginFactories) {
        mPluginFactories = pluginFactories;
    }
}
