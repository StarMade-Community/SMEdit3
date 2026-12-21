package smc.smedit.plugins.ship.camo;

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

import smc.smedit.ui.act.plugin.BlockPropertyDescriptor;
import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;

/**
 * Shows {@link CamoParameters}' colors as block pickers, and its pattern and repaint choice as dropdowns.
 *
 * @author SMEdit3
 **/
public class CamoParametersBeanInfo implements BeanInfo {

    private static final Logger log = Logger.getLogger(CamoParametersBeanInfo.class.getName());

    private static final Map<String, Object> STYLES = new LinkedHashMap<>();
    private static final Map<String, Object> REPAINT = new LinkedHashMap<>();

    static {
        STYLES.put("Slanted Bands", CamoPattern.BANDS);
        STYLES.put("Woodland", CamoPattern.WOODLAND);
        STYLES.put("Digital", CamoPattern.DIGITAL);
        REPAINT.put("Only the colors above", CamoParameters.OWN_COLORS);
        REPAINT.put("All armor", CamoParameters.ALL_ARMOR);
    }

    private final BeanInfo mRootBeanInfo;

    public CamoParametersBeanInfo() throws IntrospectionException {
        mRootBeanInfo = Introspector.getBeanInfo(CamoParameters.class, Introspector.IGNORE_IMMEDIATE_BEANINFO);
    }

    @Override
    public PropertyDescriptor[] getPropertyDescriptors() {
        PropertyDescriptor[] props = mRootBeanInfo.getPropertyDescriptors();
        for (int i = 0; i < props.length; i++) {
            PropertyDescriptor p = props[i];
            try {
                if (p.getPropertyType() == short.class) {
                    props[i] = new BlockPropertyDescriptor(p.getName(), p.getReadMethod(), p.getWriteMethod());
                } else if (p.getName().equals("style")) {
                    props[i] = new ComboPropertyDescriptor(p.getName(), p.getReadMethod(), p.getWriteMethod(), STYLES);
                } else if (p.getName().equals("repaint")) {
                    props[i] = new ComboPropertyDescriptor(p.getName(), p.getReadMethod(), p.getWriteMethod(), REPAINT);
                }
            } catch (IntrospectionException e) {
                log.log(Level.WARNING, "Property descriptor failed for " + p.getName(), e);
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
