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
package smc.smedit.ui.logic;

import smc.smedit.mods.EntityType;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.io.File;
import java.io.IOException;

import javax.swing.tree.DefaultMutableTreeNode;

import smc.smedit.data.Entity;
import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.EntityLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Blueprint;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.util.Paths;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class ShipTreeLogic {

    private static final Logger log = Logger.getLogger(ShipTreeLogic.class.getName());

    public static DefaultMutableTreeNode getShipTree() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        addBlueprint(root, "Blueprints", false);
        addBlueprint(root, "Default Blueprints", true);
        addEntity(root, "Your Ships", "SHIP", "Player");
        addEntity(root, "Other Ships", "SHIP", "MOB_");
        addEntity(root, "Turrets", "SHIP", "AITURRET");
        addEntity(root, "Stations", "SPACESTATION", null);
        addEntity(root, "Shops", "SHOP", null);
        addEntity(root, "Planets", "PLANET", null);
        addEntity(root, "Rocks", "FLOATINGROCK", null);
        return root;
    }

    private static void addBlueprint(DefaultMutableTreeNode root,
            String title, boolean def) {
        DefaultMutableTreeNode group = new DefaultMutableTreeNode(title);
        String[] options;
        if (def) {
            options = BlueprintLogic.getDefaultBlueprintNames().toArray(new String[0]);
        } else {
            options = BlueprintLogic.getBlueprintNames().toArray(new String[0]);
        }
        if (options.length == 0) {
            return;
        }
        for (String name : options) {
            ShipSpec spec = getBlueprintSpec(name, def);
            DefaultMutableTreeNode option = new DefaultMutableTreeNode(spec);
            group.add(option);
        }
        root.add(group);
    }

    public static ShipSpec getBlueprintSpec(String name, boolean def) {
        ShipSpec spec = new ShipSpec();
        spec.setType(def ? ShipSpec.DEFAULT_BLUEPRINT : ShipSpec.BLUEPRINT);
        spec.setName(name);
        File bpDir = new File(StarMadeLogic.getInstance().getBaseDir(), def ? "blueprints-default" : "blueprints");
        File baseDir = new File(bpDir, name);
        spec.setKind(Smbp5Logic.readKind(new File(baseDir, "header.smbph")));
        spec.setFile(baseDir);
        return spec;
    }
    

    private static void addEntity(DefaultMutableTreeNode root,
            String title, String typeFilter, String nameFilter) {
        DefaultMutableTreeNode group = new DefaultMutableTreeNode(title);
        boolean addedAny = false;
        try {
            for (Entity e : EntityLogic.getEntities()) {
                if ((typeFilter != null) && !e.getType().equals(typeFilter)) {
                    continue;
                }
                if (nameFilter != null) {
                    if ("Player".equals(nameFilter)) {
                        if (!e.toString().startsWith("Ship ")) {
                            continue;
                        }
                    } else if (!e.getName().startsWith(nameFilter)) {
                        continue;
                    }
                }
                ShipSpec spec = new ShipSpec();
                spec.setType(ShipSpec.ENTITY);
                determineClassification(spec, e);
                spec.setName(e.toString());
                spec.setEntity(e);
                DefaultMutableTreeNode option = new DefaultMutableTreeNode(spec);
                group.add(option);
                addedAny = true;
            }
        } catch (IOException e) {
            log.log(Level.WARNING, e.toString(), e);
        }
        if (!addedAny) {
            return;
        }
        root.add(group);
    }

    private static void determineClassification(ShipSpec spec, Entity e) {
        String fname = e.getFile().getName();
        if (fname.contains("_SHIP_")) {
            spec.setClassification(EntityType.SHIP);
        } else if (fname.contains("_FLOATINGROCK_")) {
            spec.setClassification(EntityType.FLOATINGROCK);
        } else if (fname.contains("_SHOP_")) {
            spec.setClassification(EntityType.SHOP);
        } else if (fname.contains("_SPACESTATION_")) {
            spec.setClassification(EntityType.STATION);
        } else if (fname.contains("_PLANET_")) {
            spec.setClassification(EntityType.PLANET);
        }
    }

    public static SparseMatrix<Block> loadShip(ShipSpec spec, IPluginCallback cb) {
        try {
            if (spec.getType() == ShipSpec.BLUEPRINT) {
                Blueprint blueprint = BlueprintLogic.readBlueprint(spec.getName(), cb);
                SparseMatrix<Block> grid = ShipLogic.getBlocks(blueprint.getData());
                // Keep the loaded control map so save can preserve the ship's
                // wiring (tied to this exact grid — see StarMade#getLogicFor).
                StarMadeLogic.getInstance().setLoadedLogic(blueprint.getLogic(), grid);
                StarMadeLogic.getInstance().setLoadedMeta(blueprint.getMeta(), grid);
                StarMadeLogic.getInstance().setLoadedChildren(blueprint.getChildren(), grid);
                spec.setFormatVersion(blueprint.getFormatVersion());
                return grid;
            } else if (spec.getType() == ShipSpec.DEFAULT_BLUEPRINT) {
                Blueprint blueprint = BlueprintLogic.readDefaultBlueprint(spec.getName(), cb);
                SparseMatrix<Block> grid = ShipLogic.getBlocks(blueprint.getData());
                StarMadeLogic.getInstance().setLoadedLogic(blueprint.getLogic(), grid);
                StarMadeLogic.getInstance().setLoadedMeta(blueprint.getMeta(), grid);
                StarMadeLogic.getInstance().setLoadedChildren(blueprint.getChildren(), grid);
                spec.setFormatVersion(blueprint.getFormatVersion());
                return grid;
            } else if (spec.getType() == ShipSpec.ENTITY) {
                Entity e = spec.getEntity();
                EntityLogic.readEntityData(e, cb);
                //ShipLogic.dumpChunks(e.getData());
                SparseMatrix<Block> grid = ShipLogic.getBlocks(e.getData());
                e.setData(null); // conserve memory
                return grid;
            } else {
                throw new IllegalArgumentException("Unknown ship type " + spec.getType());
            }
        } catch (IOException | IllegalArgumentException e) {
            log.log(Level.WARNING, e.toString(), e);
        }
        return null;
    }
}
