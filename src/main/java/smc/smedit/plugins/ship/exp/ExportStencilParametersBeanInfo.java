package smc.smedit.plugins.ship.exp;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.beans.SimpleBeanInfo;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JFileChooser;

import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyInfo;

public class ExportStencilParametersBeanInfo extends SimpleBeanInfo {

    private static final Logger log = Logger.getLogger(ExportStencilParametersBeanInfo.class.getName());
    private static final Map<String, Object> DETAIL = new LinkedHashMap<>();

    static {
        DETAIL.put("One stencil (simplified)", ExportStencilParameters.SINGLE);
        DETAIL.put("Full detail (set of stencils)", ExportStencilParameters.SET);
    }

    @Override
    public PropertyDescriptor[] getPropertyDescriptors() {
        try {
            PropertyDescriptor[] props = Introspector.getBeanInfo(ExportStencilParameters.class,
                    Introspector.IGNORE_IMMEDIATE_BEANINFO).getPropertyDescriptors();
            for (int i = 0; i < props.length; i++) {
                PropertyDescriptor p = props[i];
                if (p.getName().equals("file")) {
                    FilePropertyInfo info = new FilePropertyInfo();
                    info.setDialogTitle("Picture to turn into a stencil");
                    info.setFilters(new String[][] {{"PNG picture", "png"}, {"JPEG picture", "jpg"}, {"JPEG picture", "jpeg"},
                        {"GIF picture", "gif"}, {"BMP picture", "bmp"}});
                    info.setDialogType(JFileChooser.OPEN_DIALOG);
                    info.setApproveButtonText("Open");
                    info.setApproveButtonTooltipText("Use this picture");
                    props[i] = new FilePropertyDescriptor(p.getName(), p.getReadMethod(), p.getWriteMethod(), info);
                } else if (p.getName().equals("detail")) {
                    props[i] = new ComboPropertyDescriptor(p.getName(), p.getReadMethod(), p.getWriteMethod(), DETAIL);
                }
            }
            return props;
        } catch (IntrospectionException e) {
            log.log(Level.WARNING, "Could not describe the stencil settings", e);
            return null;
        }
    }
}
