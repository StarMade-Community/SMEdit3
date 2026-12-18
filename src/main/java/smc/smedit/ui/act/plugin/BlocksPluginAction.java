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
package smc.smedit.ui.act.plugin;

import java.awt.Component;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.beans.BeanInfo;
import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.InvocationTargetException;
import java.util.Collection;
import java.util.Properties;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.logic.RunnableLogic;
import smc.smedit.logic.SelectionModel;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.logic.utils.ConvertLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.Subtype;
import smc.smedit.mods.Classification;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.DlgError;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.act.GenericAction;
import smc.smedit.vecmath.Point3i;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
@SuppressWarnings("serial")
public class BlocksPluginAction extends GenericAction {

    private final IBlocksPlugin mPlugin;
    private final RenderPanel mPanel;

    public BlocksPluginAction(RenderPanel panel, IBlocksPlugin plugin) {
        mPanel = panel;
        mPlugin = plugin;
        String name = mPlugin.getName();
        int o = name.indexOf('/');
        if (o >= 0) {
            name = name.substring(o + 1);
        }
        setName(name);
        setToolTipText(mPlugin.getDescription());
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        if (RunnableLogic.isBusy()) {
            Toolkit.getDefaultToolkit().beep(); // one operation at a time: they all edit the model
            return;
        }
        try {
            final Object params = mPlugin.newParameterBean();
            loadProps(params);
            mPlugin.initParameterBean(StarMadeLogic.getModel(), params, StarMadeLogic.getInstance(), null);
            if (!getParams(params)) {
                return;
            }
            saveProps(params);
            IRunnableWithProgress t;
            t = new IRunnableWithProgress() {
                @Override
                public void run(IPluginCallback cb) {
                    try {
                        SparseMatrix<Block> original = StarMadeLogic.getModel();
                        mPanel.getUndoer().checkpoint(original);
                        StarMade sm = StarMadeLogic.getInstance();
                        SparseMatrix<Block> modified = mPlugin.modify(original, params, sm, cb);
                        if (!cb.isPleaseCancel()) {
                            if (modified != null) {
                                if (isFileImport()) {
                                    // A file-import plugin (e.g. 3D model / schematic) produces
                                    // a brand-new entity — ADD it to the scene as its own object
                                    // rather than replacing the current document.
                                    sm.getSceneModel().openEntity(importName(), modified, null);
                                    mPanel.getUndoer().clear(); // no cross-object undo yet
                                } else {
                                    // An edit of what's on screen: leave the camera where the user had it.
                                    mPanel.runKeepingView(() -> {
                                        PluginUtils.handOver(sm, original, modified); // keep wiring and meta
                                        StarMadeLogic.setModel(modified);
                                    });
                                }
                            } else {
                                mPanel.updateTiles();
                            }
                            selectAfter(modified != null ? modified : original);
                        }
                        if (((((PluginProgressDlg) cb).getErrorTitle() != null))
                                || (((PluginProgressDlg) cb).getErrorDescription() != null)) {
                            ((PluginProgressDlg) cb).setPleaseCancel(true); // stop display if not yet auto-displayed
                            StringBuilder description = new StringBuilder();
                            if (((PluginProgressDlg) cb).getErrorDescription() != null) {
                                description.append("<hr/>").append(((PluginProgressDlg) cb).getErrorDescription());
                            }
                            description.append(composeDescription(params));
                            String title = ((PluginProgressDlg) cb).getErrorTitle();
                            Throwable error = ((PluginProgressDlg) cb).getError();
                            SwingUtilities.invokeLater(() -> DlgError.showError(getFrame(), title,
                                    description.toString(), error));
                        } else {
                        }
                    } catch (PluginProgressDlg.Cancelled c) {
                        throw c; // a stop the user asked for, not an error
                    } catch (Throwable t) {
                        String description = composeDescription(params);
                        SwingUtilities.invokeLater(() -> DlgError.showError(getFrame(),
                                "Error executing plugin", description, t));
                    }
                }
            };
            RunnableLogic.runInBackground(getFrame(), mPlugin.getName(), t);
        } catch (Throwable t) {
            DlgError.showError(getFrame(), "Error launching plugin",
                    composeDescription(null), t);
        }
    }

    /**
     * Selects what the plugin points at after its run (e.g. the core after Move Core). Done on the EDT,
     * after the model swap's own events, and in Blocks mode so the viewport outlines the cells
     * (Whole Entity mode draws one box around everything) through the hull.
     */
    private void selectAfter(SparseMatrix<Block> result) {
        Collection<Point3i> cells = mPlugin.selectAfter(result);
        if (cells == null || cells.isEmpty()) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            SelectionModel sel = StarMadeLogic.getInstance().getSelection();
            sel.setMode(SelectionModel.Mode.BLOCKS);
            sel.select(cells);
        });
    }

    /** Whether this is a file-import/export plugin — a returned grid is a new entity, not an edit. */
    private boolean isFileImport() {
        return Classification.has(mPlugin.getClassifications(), Subtype.FILE);
    }

    /** A display name for an imported entity, derived from the plugin name. */
    private String importName() {
        String name = mPlugin.getName();
        int o = name.indexOf('/');
        return o >= 0 ? name.substring(o + 1) : name;
    }

    private String composeDescription(Object params) {
        StringBuilder html = new StringBuilder();
        html.append("Plugin: <b>").append(mPlugin.getName()).append("</b><br/>");
        if (params == null) {
            return html.toString();
        }
        html.append("Arguments:<br/>");
        html.append("<ul>");
        try {
            BeanInfo info = Introspector.getBeanInfo(params.getClass());
            for (PropertyDescriptor pd : info.getPropertyDescriptors()) {
                if ((pd.getReadMethod() == null) || (pd.getWriteMethod() == null)) {
                    continue;
                }
                try {
                    Object val = pd.getReadMethod().invoke(params);
                    if (val != null) {
                        html.append("<li>");
                        html.append(pd.getName());
                        html.append(" := <i>");
                        html.append(val.toString());
                        html.append("</i></li>");
                    } else {
                        html.append("<li>");
                        html.append(pd.getName());
                        html.append(" := null</li>");
                    }
                } catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
                    e.printStackTrace();
                }
            }
        } catch (IntrospectionException e) {
            e.printStackTrace();
        }
        html.append("</ul>");
        return html.toString();
    }

    private void saveProps(Object params) {
        if (params == null) {
            return;
        }
        Properties props = StarMadeLogic.getProps();
        String prefix = params.getClass().getName() + "$";
        try {
            BeanInfo info = Introspector.getBeanInfo(params.getClass());
            for (PropertyDescriptor pd : info.getPropertyDescriptors()) {
                if ((pd.getReadMethod() == null) || (pd.getWriteMethod() == null)) {
                    continue;
                }
                try {
                    Object val = pd.getReadMethod().invoke(params);
                    if (val != null) {
                        props.setProperty(prefix + pd.getName(), val.toString());
                    }
                } catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
                    e.printStackTrace();
                }
            }
        } catch (IntrospectionException e) {
            e.printStackTrace();
        }
        StarMadeLogic.saveProps();
    }

    private void loadProps(Object params) {
        if (params == null) {
            return;
        }
        Properties props = StarMadeLogic.getProps();
        String prefix = params.getClass().getName() + "$";
        try {
            BeanInfo info = Introspector.getBeanInfo(params.getClass());
            for (PropertyDescriptor pd : info.getPropertyDescriptors()) {
                if ((pd.getReadMethod() == null) || (pd.getWriteMethod() == null)) {
                    continue;
                }
                if (!props.containsKey(prefix + pd.getName())) {
                    continue;
                }
                String val = props.getProperty(prefix + pd.getName());
                try {
                    pd.getWriteMethod().invoke(params, ConvertLogic.toObject(val, pd.getPropertyType()));
                } catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
                    e.printStackTrace();
                }
            }
        } catch (IntrospectionException e) {
            e.printStackTrace();
        }
    }

    private boolean getParams(Object params) {
        if (params == null) {
            return true;
        }
        BeanEditDlg dlg = new BeanEditDlg(getFrame(), params);
        dlg.setVisible(true);
        params = dlg.getBean();
        return params != null;
    }

    private JFrame getFrame() {
        for (Component c = mPanel; c != null; c = c.getParent()) {
            if (c instanceof JFrame) {
                return (JFrame) c;
            }
        }
        return null;
    }
}
