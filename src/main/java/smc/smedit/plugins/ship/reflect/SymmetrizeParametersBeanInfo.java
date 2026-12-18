package smc.smedit.plugins.ship.reflect;

import java.awt.Image;
import java.beans.BeanDescriptor;
import java.beans.BeanInfo;
import java.beans.EventSetDescriptor;
import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.MethodDescriptor;
import java.beans.PropertyDescriptor;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;

/**
 * Shows {@link SymmetrizeParameters}' per-axis sides as dropdowns labelled for their axis.
 *
 * @author SMEdit3
 **/
public class SymmetrizeParametersBeanInfo implements BeanInfo {

    private static final Logger log = Logger.getLogger(SymmetrizeParametersBeanInfo.class.getName());

    private static final Map<String, Map<String, Object>> PLACEMENTS = new HashMap<>();

    static {
        PLACEMENTS.put("XKeep", sides("Keep right (+X)", "Keep left (\u2212X)"));
        PLACEMENTS.put("YKeep", sides("Keep top (+Y)", "Keep bottom (\u2212Y)"));
        PLACEMENTS.put("ZKeep", sides("Keep front (+Z)", "Keep back (\u2212Z)"));
    }

    private static Map<String, Object> sides(String positive, String negative) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("Off", 0);
        m.put(positive, 1);
        m.put(negative, -1);
        return m;
    }

    private final BeanInfo mRootBeanInfo;

    public SymmetrizeParametersBeanInfo() throws IntrospectionException {
        mRootBeanInfo = Introspector.getBeanInfo(SymmetrizeParameters.class, Introspector.IGNORE_IMMEDIATE_BEANINFO);
    }

    @Override
    public PropertyDescriptor[] getPropertyDescriptors() {
        PropertyDescriptor[] props = mRootBeanInfo.getPropertyDescriptors();
        for (int i = 0; i < props.length; i++) {
            Map<String, Object> combo = PLACEMENTS.get(props[i].getName());
            if (combo != null) {
                try {
                    props[i] = new ComboPropertyDescriptor(props[i].getName(),
                            props[i].getReadMethod(), props[i].getWriteMethod(), combo);
                } catch (IntrospectionException e) {
                    log.log(Level.WARNING, "Combo property descriptor failed for " + props[i].getName(), e);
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
