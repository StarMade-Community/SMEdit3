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

import java.beans.PropertyDescriptor;
import java.beans.PropertyEditor;
import java.io.File;
import java.io.IOException;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.macro.MacroFunctionOpLogic;
import smc.smedit.logic.utils.FileUtils;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.act.plugin.BlocksPluginAction;
import smc.smedit.ui.act.plugin.DescribedBeanInfo;
import smc.smedit.ui.act.plugin.IPluginInvocationListener;
import smc.smedit.util.Paths;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
public class MacroRecordPlugin implements IBlocksPlugin, IPluginInvocationListener {

    public static final String NAME_START = "Macro/Record...";
    public static final String NAME_STOP = "Macro/Stop Recording";
    public static final String DESC = "Record a macro to a file";
    public static final String AUTH = "Jo Jaquinta";
    public static final int[][] CLASSIFICATIONS
            = {
                {TYPE_ALL, SUBTYPE_EDIT, 91},};

    private boolean mRecording;
    private MacroRecordParameters mParams;
    private StringBuffer mMacro;
    private int mCommands;

    @Override
    public String getName() {
        if (mRecording) {
            return NAME_STOP;
        } else {
            return NAME_START;
        }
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
        if (mRecording) {
            return null;
        } else {
            return new MacroRecordParameters();
        }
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
        try {
            if (mRecording) {
                stopRecording(sm);
            } else {
                startRecording(sm, (MacroRecordParameters) p);
            }
            return null;
        } catch (Exception e) {
            cb.setError(e);
            return null;
        }
    }

    private void stopRecording(StarMade sm) throws IOException {
        mRecording = false;
        BlocksPluginAction.removePluginInvocationListener(this);
        if (mCommands == 0) {
            sm.setStatusMessage("No commands issued to record.");
            return;
        }
        File plugins = new File(Paths.getPluginsDirectory());
        File macroDir = new File(plugins, "macros");
        StringBuilder macroName = new StringBuilder();
        for (char c : mParams.getName().toCharArray()) {
            if (Character.isJavaIdentifierPart(c)) {
                macroName.append(c);
            }
        }
        macroName.append(".py");
        File macroFile = new File(macroDir, macroName.toString());
        if (!macroDir.exists()) {
            macroDir.mkdirs();
        }
        FileUtils.writeFile(mMacro.toString(), macroFile);
        sm.setStatusMessage("Finished recording macro " + mParams.getName());
    }

    private void startRecording(StarMade sm, MacroRecordParameters p) {
        mParams = p;
        mRecording = true;
        mCommands = 0;
        BlocksPluginAction.addPluginInvocationListener(this);
        sm.setStatusMessage("Recording macro");
        mMacro = new StringBuffer(header(mParams.getName(), mParams.getAuthor(),
                mParams.getEnablement() + " " + mParams.getPlacement() + " " + mParams.getPriority(),
                mParams.getDescription()));
        sm.setStatusMessage("Recording macro " + mParams.getName());
    }

    /** A Python macro's header; MacroFactory reads these fields to list it in the menus. */
    public static String header(String name, String author, String classification, String description) {
        String desc = String.valueOf(description).replace("\"\"\"", "'''");
        return "# Name: " + name + "\n"
                + "# Author: " + author + "\n"
                + "# Classification: " + classification + "\n"
                + "\"\"\"DescriptionStart\n" + desc + "\nDescriptionEnd\"\"\"\n\n";
    }

    @Override
    public void pluginInvoked(IBlocksPlugin plugin,
            SparseMatrix<Block> original, Object params, StarMade sm,
            IPluginCallback cb) {
        if (plugin == this) {
            return;
        }
        mCommands++;
        mMacro.append("grid = smedit.run(").append(pythonString(MacroFunctionOpLogic.getID(plugin))).append(", grid");
        if (params != null) {
            DescribedBeanInfo info = new DescribedBeanInfo(params);
            for (PropertyDescriptor prop : info.getOrderedProps()) {
                PropertyEditor edit = info.getEditors().get(prop.getName());
                mMacro.append(", ").append(pythonLiteral(edit.getValue(), edit.getAsText()));
            }
        }
        mMacro.append(")\n");
    }

    /** A recorded tool setting as Python source. Other types go as text, which the tool parses back. */
    public static String pythonLiteral(Object val, String asText) {
        if (val == null) {
            return "None";
        }
        if (val instanceof Boolean b) {
            return b ? "True" : "False";
        }
        if ((val instanceof Integer) || (val instanceof Long) || (val instanceof Short) || (val instanceof Byte)) {
            return val.toString();
        }
        if (val instanceof String s) {
            return pythonString(s);
        }
        // No text form: record None so the tool keeps its default (never fail the tool being recorded).
        return asText == null ? "None" : pythonString(asText);
    }

    public static String pythonString(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }
}
