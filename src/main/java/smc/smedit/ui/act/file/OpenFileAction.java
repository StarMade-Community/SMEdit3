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
package smc.smedit.ui.act.file;

import java.util.logging.Level;
import java.util.logging.Logger;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;

import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.logic.utils.DebugLogic;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.ship.logic.Smbp5Logic;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Data;
import smc.smedit.ship.data.Header;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.data.Meta;
import smc.smedit.ship.logic.DataLogic;
import smc.smedit.ship.logic.HeaderLogic;
import smc.smedit.ship.logic.LogicLogic;
import smc.smedit.ship.logic.MetaLogic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.act.GenericAction;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.vecmath.Point3i;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
@SuppressWarnings("serial")
public class OpenFileAction extends GenericAction {

    private static final Logger log = Logger.getLogger(OpenFileAction.class.getName());

    private final RenderFrame mFrame;

    public OpenFileAction(RenderFrame frame) {
        mFrame = frame;
        setName("Open File...");
        setToolTipText("Open a file on disk");
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        File dir;
        if (StarMadeLogic.getProps().contains("open.file.dir")) {
            dir = new File(StarMadeLogic.getProps().getProperty("open.file.dir"));
        } else {
            dir = StarMadeLogic.getInstance().getBaseDir();
        }
        JFileChooser chooser = new JFileChooser(StarMadeLogic.getInstance().getBaseDir());
        chooser.setSelectedFile(dir);
        FileNameExtensionFilter filter1 = new FileNameExtensionFilter(
                "Starmade Ship File", "smd2");
        FileNameExtensionFilter filter2 = new FileNameExtensionFilter(
                "Starmade Exported Ship File", "sment");
        chooser.addChoosableFileFilter(filter1);
        chooser.addChoosableFileFilter(filter2);
        int returnVal = chooser.showOpenDialog(mFrame);
        if (returnVal != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File smb2 = chooser.getSelectedFile();
        StarMadeLogic.getProps().setProperty("open.file.dir", smb2.getParent());
        StarMadeLogic.saveProps();
        // Read + install the model on the background loader so the UI stays responsive.
        mFrame.loadInBackground("Opening " + smb2.getName() + "…", cb -> loadFile(smb2));
    }

    /** Reads a StarMade {@code .smd2} / {@code .sment} file and installs it as the current model. */
    private void loadFile(File smb2) {
        String name = smb2.getName();
        try {
            Header header = null;
            Meta meta = null;
            Logic logic = null;
            Map<Point3i, Data> data = new HashMap<>();
            InputStream is = new FileInputStream(smb2);;
            if (smb2.getName().endsWith(".smd2")) {
                Point3i p = new Point3i();
                Data datum = DataLogic.readFile(is, true);
                data.put(p, datum);
                name = name.substring(0, name.length() - 5);
            } else if (smb2.getName().endsWith(".sment")) {
                name = null;
                ZipInputStream zis = new ZipInputStream(new FileInputStream(smb2));
                for (;;) {
                    ZipEntry entry = zis.getNextEntry();
                    if (entry == null) {
                        break;
                    }
                    String ename = entry.getName();
                    if (name == null) {
                        int o = ename.indexOf('/');
                        if (o > 0) {
                            name = ename.substring(0, o);
                        }
                    }
                    if (name != null) {
                        if (ename.startsWith(name + "/DATA/") && ename.endsWith(".smd2")) {
                            String[] parts = entry.getName().split("\\.");
                            Point3i position = new Point3i(Integer.parseInt(parts[1]),
                                    Integer.parseInt(parts[2]),
                                    Integer.parseInt(parts[3]));
                            Data datum = DataLogic.readFile(zis, false);
                            data.put(position, datum);
                        } else if (ename.equals(name + "/header.smbph")) {
                            header = HeaderLogic.readFile(zis, false);
                        } else if (ename.equals(name + "/logic.smbpl")) {
                            logic = LogicLogic.readFile(zis, false);
                        } else if (ename.equals(name + "/meta.smbpm")) {
                            meta = MetaLogic.readFile(zis, false);
                        }
                    }
                }
                zis.close();
            } else {
                is.close();
                throw new IllegalArgumentException("Unsupported file type '" + smb2 + "'");
            }
            SparseMatrix<Block> grid = ShipLogic.getBlocks(data);
            ShipSpec spec = new ShipSpec();
            spec.setName(name);
            spec.setType(ShipSpec.FILE);
            spec.setClassification(IBlocksPlugin.TYPE_SHIP);
            if (header != null) {
                // Legacy HeaderLogic: unknown1 = header version, unknown2 = entity type.
                spec.setKind(Smbp5Logic.EntityKind.ofType(header.getUnknown2()));
            }
            spec.setFile(smb2);
            // Opening a file ADDS it to the scene as a new object (see SceneModel).
            StarMadeLogic.getInstance().getSceneModel().openEntity(name, grid, spec);
            mFrame.getClient().getUndoer().clear();
            if (DebugLogic.DEBUG) {
                if (header != null) {
                    HeaderLogic.dump(header);
                }
                if (meta != null) {
                    MetaLogic.dump(meta);
                }
                if (logic != null) {
                    LogicLogic.dump(logic, grid);
                }
            }
        } catch (IOException e) {
            log.log(Level.WARNING, e.toString(), e);
        }
    }

}
