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
import java.util.List;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import smc.smedit.data.StarMade;
import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.logic.utils.StringUtils;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.scene.SceneLogic;
import smc.smedit.scene.SceneObject;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.act.GenericAction;
import smc.smedit.ui.act.plugin.PluginProgressDlg;
import smc.smedit.ui.logic.ShipSpec;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
@SuppressWarnings("serial")
public class SaveAsBlueprintAction extends GenericAction {

    private final boolean mDef;
    private final RenderFrame mFrame;

    public SaveAsBlueprintAction(RenderFrame frame, boolean def) {
        mFrame = frame;
        mDef = def;
        if (mDef) {
            setName("Default Blueprint...");
            setToolTipText("Save object as a new default blueprint");
        } else {
            setName("Blueprint...");
            setToolTipText("Save object as a new blueprint");
        }
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        ShipSpec oriSpec = StarMadeLogic.getInstance().getCurrentModel();
        if (oriSpec == null) {
            return;
        }
        String name = JOptionPane.showInputDialog(mFrame, "What do you want to name it?", oriSpec.getName());
        if (StringUtils.isTrivial(name)) {
            return;
        }
        name = name.trim();
        // The name becomes a folder under blueprints/: a path in it would save somewhere else.
        if (name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\")
                || name.contains(File.separator)) {
            JOptionPane.showMessageDialog(mFrame, "A blueprint name cannot contain \"/\" or \"\\\" or be \".\" or \"..\".",
                    "Invalid Name", JOptionPane.WARNING_MESSAGE);
            actionPerformed(ev);
            return;
        }
        File prints;
        if (mDef) {
            prints = new File(StarMadeLogic.getInstance().getBaseDir(), "blueprints-default");
        } else {
            prints = new File(StarMadeLogic.getInstance().getBaseDir(), "blueprints");
        }
        File target = new File(prints, name);
        boolean ownFolder = oriSpec.getFile() != null
                && oriSpec.getFile().getAbsoluteFile().equals(target.getAbsoluteFile());
        if (target.exists() && !ownFolder) {
            int n = JOptionPane.showConfirmDialog(mFrame,
                    "A blueprint named \"" + name + "\" already exists. Replace it?",
                    "Replace Blueprint", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (n != JOptionPane.YES_OPTION) { // No, Esc and the window X all keep it
                actionPerformed(ev);
                return;
            }
        }
        StarMade sm = StarMadeLogic.getInstance();
        SceneObject obj = PluginUtils.owner(sm, StarMadeLogic.getModel());
        final SaveFormatDialog.Choice format = SaveFormatDialog.ask(mFrame, "\"" + name + "\"",
                obj != null ? SceneLogic.treeGrids(sm.getSceneModel().getScene(), obj) : List.of(StarMadeLogic.getModel()),
                oriSpec.getFormatVersion());
        if (format == null) {
            return;
        }
        File dir = target;
        final ShipSpec spec = new ShipSpec();
        spec.setType(mDef ? ShipSpec.DEFAULT_BLUEPRINT : ShipSpec.BLUEPRINT);
        spec.setKind(PluginUtils.getKind(StarMadeLogic.getInstance(), StarMadeLogic.getModel()));
        spec.setName(name);
        spec.setFile(dir);
        spec.setFormatVersion(format.version());
        IRunnableWithProgress t = new IRunnableWithProgress() {
            @Override
            public void run(IPluginCallback cb) {
                BlueprintLogic.saveBlueprint(StarMadeLogic.getModel(), spec, mDef, format.version(), format.strip(), cb);
                if (cb instanceof PluginProgressDlg dlg && dlg.getError() != null) {
                    return; // failed: Save keeps writing where it did, not to a broken folder
                }
                // From now on Save writes this object here.
                SwingUtilities.invokeLater(() -> {
                    if (obj != null) {
                        sm.getSceneModel().setSaveTarget(obj, spec);
                    } else {
                        sm.setCurrentModel(spec);
                    }
                });
            }
        };
        RunnableLogic.run(mFrame, name, t);
    }
}
