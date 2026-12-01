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
package smc.smedit.plugins.ship.exp;

import java.awt.Image;
import java.beans.BeanDescriptor;
import java.beans.BeanInfo;
import java.beans.EventSetDescriptor;
import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.MethodDescriptor;
import java.beans.PropertyDescriptor;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JFileChooser;

import smc.smedit.ship.logic.TemplateLogic;
import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyInfo;


public class ExportTemplateParametersBeanInfo implements BeanInfo {
    private static final Logger log = Logger.getLogger(ExportTemplateParametersBeanInfo.class.getName());

    private static final Map<String, Object> VERSIONS = new LinkedHashMap<>();

    static {
        VERSIONS.put("v" + TemplateLogic.VERSION + " (4-byte blocks, current game)", TemplateLogic.VERSION);
        VERSIONS.put("v" + TemplateLogic.VERSION_3BYTE + " (3-byte blocks, older game builds)", TemplateLogic.VERSION_3BYTE);
    }

    private final BeanInfo mRootBeanInfo;
    private final FilePropertyInfo mInfo;

    public ExportTemplateParametersBeanInfo() throws IntrospectionException {
        super();
        mInfo = new FilePropertyInfo();
        mInfo.setDialogTitle("Save StarMade template");
        mInfo.setFilters(new String[][]{
            {"StarMade template", "smtpl"},});
        mInfo.setDialogType(JFileChooser.SAVE_DIALOG);
        mInfo.setApproveButtonText("Save");
        mInfo.setApproveButtonTooltipText("Select file to export to");
        mRootBeanInfo = Introspector.getBeanInfo(ExportTemplateParameters.class, Introspector.IGNORE_IMMEDIATE_BEANINFO);
    }

    @Override
    public PropertyDescriptor[] getPropertyDescriptors() {
        PropertyDescriptor[] props = mRootBeanInfo.getPropertyDescriptors();
        for (int i = 0; i < props.length; i++) {
            if (props[i].getName().endsWith("ile")) {
                try {
                    props[i] = new FilePropertyDescriptor(props[i].getName(),
                            props[i].getReadMethod(), props[i].getWriteMethod(), mInfo);
                } catch (IntrospectionException e) {
                    log.log(Level.WARNING, "FilePropertyDescriptor failed!", e);
                }
            } else if (props[i].getName().equals("version")) {
                try {
                    props[i] = new ComboPropertyDescriptor(props[i].getName(),
                            props[i].getReadMethod(), props[i].getWriteMethod(), VERSIONS);
                } catch (IntrospectionException e) {
                    log.log(Level.WARNING, "ComboPropertyDescriptor failed!", e);
                }
            }
        }
        return props;
    }

    @Override
    public BeanInfo[] getAdditionalBeanInfo() {
        return mRootBeanInfo.getAdditionalBeanInfo();
    }

    @Override
    public BeanDescriptor getBeanDescriptor() {
        return mRootBeanInfo.getBeanDescriptor();
    }

    @Override
    public int getDefaultEventIndex() {
        return mRootBeanInfo.getDefaultEventIndex();
    }

    @Override
    public int getDefaultPropertyIndex() {
        return mRootBeanInfo.getDefaultPropertyIndex();
    }

    @Override
    public EventSetDescriptor[] getEventSetDescriptors() {
        return mRootBeanInfo.getEventSetDescriptors();
    }

    @Override
    public Image getIcon(int flags) {
        return mRootBeanInfo.getIcon(flags);
    }

    @Override
    public MethodDescriptor[] getMethodDescriptors() {
        return mRootBeanInfo.getMethodDescriptors();
    }
}
