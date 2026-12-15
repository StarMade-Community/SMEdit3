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

import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

import javax.swing.KeyStroke;

import smc.smedit.data.StarMade;
import smc.smedit.logic.BlueprintLogic;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.scene.SceneLogic;
import smc.smedit.scene.SceneModel;
import smc.smedit.scene.SceneObject;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.act.GenericAction;
import smc.smedit.ui.logic.ShipSpec;

/**
 * File &gt; Save. With an entity selected it saves that entity (and what's rail-docked on it)
 * back to its own blueprint: the one it was opened from or last saved as. An entity with no
 * blueprint yet goes through Save As › Blueprint. With nothing selected it saves the scene,
 * SMEdit's native document.
 */
@SuppressWarnings("serial")
public class SaveSceneAction extends GenericAction {

    private final RenderFrame mFrame;

    public SaveSceneAction(RenderFrame frame) {
        mFrame = frame;
        setName("Save");
        setToolTipText("Save the selected entity to its blueprint, or the scene when nothing is selected");
        putValue(ACCELERATOR_KEY, KeyStroke.getKeyStroke(KeyEvent.VK_S,
                Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        StarMade sm = StarMadeLogic.getInstance();
        SceneModel scene = sm.getSceneModel();
        SceneObject obj = scene == null ? null : scene.getActiveObject();
        if (obj == null || sm.getSelection().isEmpty()) {
            SceneIO.save(mFrame);
            return;
        }
        ShipSpec spec = obj.getSaveTarget();
        if (!SceneModel.isSavableTarget(spec)) {
            new SaveAsBlueprintAction(mFrame, false).actionPerformed(ev);
            return;
        }
        boolean def = spec.getType() == ShipSpec.DEFAULT_BLUEPRINT;
        SaveFormatDialog.Choice format = SaveFormatDialog.quiet(mFrame, "\"" + spec.getName() + "\"",
                SceneLogic.treeGrids(scene.getScene(), obj), spec.getFormatVersion());
        if (format == null) {
            return;
        }
        RunnableLogic.run(mFrame, spec.getName(), cb -> {
            BlueprintLogic.saveBlueprint(obj.getGrid(), spec, def, format.version(), format.strip(), cb);
            spec.setFormatVersion(format.version());
        });
    }
}
