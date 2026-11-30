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
package smc.smedit.plugins.all.macro;

import java.awt.Component;
import java.io.File;
import java.util.HashMap;
import java.util.Map;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.macro.MacroLogic;
import smc.smedit.logic.macro.PythonRuntime;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class MacroRunPlugin implements IBlocksPlugin {

    public static final String NAME = "Macro/Run...";
    public static final String DESC = "Run a macro from file";
    public static final String AUTH = "Jo Jaquinta";
    public static final int[][] CLASSIFICATIONS
            = {
                {TYPE_ALL, SUBTYPE_EDIT, 90},};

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
        return new MacroRunParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params,
            StarMade sm, IPluginCallback cb) {
    }

    @Override
    public int[][] getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original,
            Object p, StarMade sm, IPluginCallback cb) {
        MacroRunParameters params = (MacroRunParameters) p;
        return run(original, params, sm, cb);
    }

    @SuppressWarnings("unchecked")
    public static SparseMatrix<Block> run(SparseMatrix<Block> original,
            MacroRunParameters params, StarMade sm, IPluginCallback cb) {
        try {
            if (!ensurePython(cb)) {
                return null;
            }
            Map<String, Object> props = new HashMap<>();
            props.put("grid", original);
            props.put("sm", sm);
            props.put("cb", cb);
            Object ret = MacroLogic.eval(new File(params.getFile()), props);
            if (ret instanceof SparseMatrix) {
                return (SparseMatrix<Block>) ret;
            }
            return null;
        } catch (Exception e) {
            cb.setError(e);
            return null;
        }
    }

    /**
     * Macros run on GraalPy, which SMEdit downloads on first use. Asks first;
     * returns false if the user declines or cancels the download.
     */
    private static boolean ensurePython(IPluginCallback cb) throws Exception {
        if (PythonRuntime.isInstalled()) {
            return true;
        }
        final long mb = Math.round(PythonRuntime.downloadSize() / 1048576.0);
        final Component parent = cb instanceof Component c ? c : null;
        final int[] choice = {JOptionPane.NO_OPTION};
        final Runnable ask = () -> choice[0] = JOptionPane.showConfirmDialog(parent,
                "Macros are written in Python. SMEdit needs to download Python support\n"
                        + "(GraalPy, about " + mb + " MB) the first time you run one.\n\n"
                        + "Download it now?",
                "Download Python for macros", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (SwingUtilities.isEventDispatchThread()) {
            ask.run();
        } else {
            SwingUtilities.invokeAndWait(ask);
        }
        return choice[0] == JOptionPane.YES_OPTION && PythonRuntime.install(cb);
    }
}
