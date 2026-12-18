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

import java.awt.event.ActionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import static javax.swing.JOptionPane.showConfirmDialog;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Data;
import smc.smedit.ship.logic.DataLogic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.act.GenericAction;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.vecmath.Point3i;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
@SuppressWarnings("serial")
public class SaveAsFileAction extends GenericAction {

    private final RenderFrame mFrame;

    public SaveAsFileAction(RenderFrame frame) {
        mFrame = frame;
        setName("Ship File…");
        setToolTipText("Save the active object as an .smd2 ship file");
    }
    
    
    
    
    
    

    @Override
    public void actionPerformed(ActionEvent ev) {
        if (StarMadeLogic.getInstance().getCurrentModel() == null) {
            return;
        }
        SparseMatrix<Block> grid = StarMadeLogic.getModel();
        if (grid == null) {
            return;
        }
        // An .smd2 ship file holds exactly one super-chunk, the one around the core. Anything
        // outside it cannot be stored, so refuse rather than silently write a truncated ship.
        Map<Point3i, Data> data = ShipLogic.getData(grid);
        final Point3i p = new Point3i();
        final Data d = data.get(p);
        if (d == null || data.size() > 1) {
            JOptionPane.showMessageDialog(mFrame,
                    d == null
                            ? "This object has no blocks in the central region around the core, so it\n"
                            + "cannot be saved as a single .smd2 ship file."
                            : "This object extends beyond the single region an .smd2 ship file can hold\n"
                            + "(" + data.size() + " regions). Saving it as a ship file would lose blocks.",
                    "Cannot Save as Ship File", JOptionPane.WARNING_MESSAGE);
            return;
        }
        File dir = StarMadeLogic.getInstance().getBaseDir();
        String lastDir = StarMadeLogic.getProps().getProperty("open.file.dir");
        if (lastDir != null && new File(lastDir).isDirectory()) {
            dir = new File(lastDir);
        }
        JFileChooser chooser = new JFileChooser(dir);
        chooser.addChoosableFileFilter(new FileNameExtensionFilter("Ship File", "smd2"));
        if (chooser.showSaveDialog(mFrame) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return;
        }
        File chosen = chooser.getSelectedFile();
        if (!chosen.getName().toLowerCase().endsWith(".smd2")) {
            chosen = new File(chosen.getPath() + ".smd2");
        }
        // The file checked for overwrite is the file written.
        final File smb2 = chosen;
        if (smb2.exists()) {
            int n = showConfirmDialog(mFrame,
                    "File " + smb2.getPath() + " already exists. Overwrite?",
                    "Question",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);
            if (n != JOptionPane.YES_OPTION) { // No, Esc and the window X all keep the file
                actionPerformed(ev);
                return;
            }
        }
        StarMadeLogic.getProps().setProperty("open.file.dir", smb2.getParent());
        StarMadeLogic.saveProps();
        String name = smb2.getName();
        final ShipSpec spec = new ShipSpec();
        spec.setType(ShipSpec.FILE);
        spec.setName(name);
        spec.setFile(smb2);
        IRunnableWithProgress t = new IRunnableWithProgress() {
            @Override
            public void run(IPluginCallback cb) {
                // Write beside the target, then move it into place, so a failure never leaves
                // a half-written file where the old one was.
                File tmp = new File(smb2.getParentFile(), smb2.getName() + ".tmp");
                try {
                    DataLogic.writeFile(p, d, new FileOutputStream(tmp), true, cb);
                    Files.move(tmp.toPath(), smb2.toPath(), StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException e) {
                    tmp.delete();
                    throw new IllegalStateException("Cannot save to '" + spec.getFile() + "'", e);
                }
                SceneObject obj = PluginUtils.owner(
                        StarMadeLogic.getInstance(), grid);
                SwingUtilities.invokeLater(() -> {
                    if (obj != null) {
                        StarMadeLogic.getInstance().getSceneModel().setSaveTarget(obj, spec);
                    } else {
                        StarMadeLogic.getInstance().setCurrentModel(spec);
                    }
                });
            }
        };
        RunnableLogic.run(mFrame, name, t);
    }
}
