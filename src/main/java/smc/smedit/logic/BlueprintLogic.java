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
package smc.smedit.logic;

import smc.smedit.scene.SceneObject;
import smc.smedit.scene.SceneLogic;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Blueprint;
import smc.smedit.ship.data.Data;
import smc.smedit.ship.data.Header;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.DataLogic;
import smc.smedit.ship.logic.HeaderLogic;
import smc.smedit.ship.logic.LogicLogic;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ship.logic.Smd3Logic;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.vecmath.Point3i;


public class BlueprintLogic {
    private static final Logger log = Logger.getLogger(BlueprintLogic.class.getName());

    public static List<String> getBlueprintNames() {
        StarMade sm = StarMadeLogic.getInstance();
        if (sm.getBlueprints() == null) {
            sm.setBlueprints(new ArrayList<String>());
            File blueprintsDir = new File(sm.getBaseDir(), "blueprints");
            scanBlueprintsDir(blueprintsDir, sm.getBlueprints());
        }
        return sm.getBlueprints();
    }

    private static void scanBlueprintsDir(File blueprintsDir, List<String> blueprints) {
        for (File f : blueprintsDir.listFiles()) {
            if (isValidBlueprintDir(f)) {
                blueprints.add(f.getName());
            }
        }
    }

    public static List<String> getDefaultBlueprintNames() {
        StarMade sm = StarMadeLogic.getInstance();
        if (sm.getDefaultBlueprints() == null) {
            sm.setDefaultBlueprints(new ArrayList<String>());
            File blueprintsDir = new File(sm.getBaseDir(), "blueprints-default");
            scanBlueprintsDir(blueprintsDir, sm.getDefaultBlueprints());
        }
        return sm.getDefaultBlueprints();
    }

    private static boolean isValidBlueprintDir(File dir) {
        File header = new File(dir, "header.smbph");
        return header.exists();
    }

    public static Blueprint readBlueprint(String name, IPluginCallback cb) throws IOException {
        File blueprintsDir = new File(StarMadeLogic.getInstance().getBaseDir(), "blueprints");
        File blueprintDir = new File(blueprintsDir, name);
        return readBlueprint(blueprintDir, cb);
    }

    public static Blueprint readDefaultBlueprint(String name, IPluginCallback cb) throws IOException {
        File blueprintsDir = new File(StarMadeLogic.getInstance().getBaseDir(), "blueprints-default");
        File blueprintDir = new File(blueprintsDir, name);
        return readBlueprint(blueprintDir, cb);
    }

    public static Blueprint readBlueprint(File dir, IPluginCallback cb) throws IOException {
        Blueprint bp = new Blueprint();
        bp.setName(dir.getName());
        readOptionalMetadata(bp, dir);
        File dataDir = new File(dir, "DATA");
        bp.setData(DataLogic.readFiles(dataDir, bp.getName(), cb));
        bp.setFormatVersion(Smd3Logic.fileVersion(dataDir));
        readChildren(bp, dir, cb);
        return bp;
    }

    /** Reads the rail-docked children the meta names (ATTACHED_n subfolders), recursively. */
    private static void readChildren(Blueprint bp, File dir, IPluginCallback cb) {
        if (bp.getMeta() == null) {
            return;
        }
        for (String folder : bp.getMeta().getChildFolders()) {
            File childDir = new File(dir, folder);
            if (!isValidBlueprintDir(childDir)) {
                continue; // e.g. a scene object's folder: its children are stored as separate objects
            }
            try {
                bp.getChildren().add(readBlueprint(childDir, cb));
            } catch (Exception e) {
                log.log(Level.WARNING, "Could not read docked child " + childDir + "; it won't be kept on save.", e);
            }
        }
    }

    /**
     * Reads header.smbph / logic.smbpl / meta.smbpm best-effort. These advanced
     * to newer on-disk versions in modern StarMade and are not consumed by the
     * editor's load path (only the block DATA is), so a metadata format the old
     * parsers can't read must not block opening a blueprint's blocks.
     */
    private static void readOptionalMetadata(Blueprint bp, File dir) {
        File header = new File(dir, "header.smbph");
        if (header.isFile()) {
            bp.setKind(Smbp5Logic.readKind(header));
            try (InputStream is = new FileInputStream(header)) {
                bp.setHeader(HeaderLogic.readFile(is, true));
            } catch (Exception e) {
                log.log(Level.WARNING, "Could not parse header.smbph (newer format?); continuing. {0}", e.toString());
            }
        }
        File logic = new File(dir, "logic.smbpl");
        if (logic.isFile()) {
            try (InputStream is = new FileInputStream(logic)) {
                bp.setLogic(LogicLogic.readFile(is, true));
            } catch (Exception e) {
                log.log(Level.WARNING, "Could not parse logic.smbpl (newer format?); continuing. {0}", e.toString());
            }
        }
        File meta = new File(dir, "meta.smbpm");
        if (meta.isFile()) {
            try {
                bp.setMeta(BlueprintMeta.read(meta));
                BlockGroups.MOD_NAMES.putAll(bp.getMeta().getModBlocks());
            } catch (Exception e) {
                log.log(Level.WARNING, "Could not parse meta.smbpm (pre-32³ format?); it won't be kept on save. {0}", e.toString());
            }
        }
    }

    /**
     * Saves {@code grid} as a blueprint with {@code .smd3} data at {@code version} (6 or 7), leaving out
     * blocks whose id is in {@code strip}. Failures are reported to {@code cb}.
     */
    public static void saveBlueprint(SparseMatrix<Block> grid, ShipSpec spec, boolean def, int version,
            Set<Short> strip, IPluginCallback cb) {
        try {
            File baseDir = spec.getFile();
            if (!baseDir.exists()) {
                baseDir.mkdir();
                if (def) {
                    StarMadeLogic.getInstance().setDefaultBlueprints(null);
                } else {
                    StarMadeLogic.getInstance().setBlueprints(null);
                }
            }
            // A scene object saves with its rail-docked children (ATTACHED_n folders).
            StarMade sm = StarMadeLogic.getInstance();
            SceneObject obj = PluginUtils.owner(sm, grid);
            if (obj != null) {
                SceneLogic.writeBlueprintTree(sm.getSceneModel().getScene(), obj, baseDir, version, strip);
                return;
            }
            // Logic and meta are looked up by the loaded grid, so fetch them before filtering it.
            Logic preservedLogic = PluginUtils.getLogic(StarMadeLogic.getInstance(), grid, false);
            BlueprintMeta preservedMeta = PluginUtils.getMeta(StarMadeLogic.getInstance(), grid);
            grid = SaveFormat.without(grid, strip);
            // header.smbph, logic.smbpl, meta.smbpm all in the modern format so
            // StarMade can load the blueprint.
            try (OutputStream headerOut = new FileOutputStream(new File(baseDir, "header.smbph"))) {
                Smbp5Logic.writeHeader(grid, spec.getKind(), headerOut);
            }
            // Preserve the ship's control map when we're saving the same grid we
            // loaded it with; otherwise (edited/imported/new grid) fall back to a
            // valid but empty map rather than risk writing a stale one.
            try (OutputStream logicOut = new FileOutputStream(new File(baseDir, "logic.smbpl"))) {
                if (preservedLogic != null && !preservedLogic.getControllers().isEmpty()) {
                    LogicLogic.writeFile(preservedLogic, logicOut, false);
                } else {
                    Smbp5Logic.writeLogic(logicOut);
                }
            }
            // Keep rails, docks, AI, cargo and manager state (text, inventories, ...) from the loaded
            // blueprint; a grid that didn't come from one gets a valid empty meta.
            if (preservedMeta != null) {
                preservedMeta.write(baseDir);
            } else {
                try (OutputStream metaOut = new FileOutputStream(new File(baseDir, "meta.smbpm"))) {
                    Smbp5Logic.writeMeta(metaOut);
                }
            }
            // data files: .smd3 (32³) at the chosen version. With the v5
            // header/meta and v0 logic written above, this is a full
            // StarMade-loadable blueprint.
            File dataDir = new File(baseDir, "DATA");
            if (!dataDir.exists()) {
                dataDir.mkdir();
            }
            Smd3Logic.writeFiles(grid, dataDir, spec.getName(), version);
        } catch (IOException e1) {
            log.log(Level.WARNING, "saveBlueprint failed!", e1);
            cb.setErrorTitle("Could not save blueprint");
            cb.setError(e1);
        }
    }

}
