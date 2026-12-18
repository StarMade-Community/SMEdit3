package smc.smedit.plugins.ship.move;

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

import smc.smedit.plugins.ship.imp.CorePlacement;
import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;

/**
 * Shows {@link MoveParameters}' per-axis placements as dropdowns labelled for their axis.
 *
 * @author SMEdit3
 **/
public class MoveParametersBeanInfo implements BeanInfo {

    private static final Logger log = Logger.getLogger(MoveParametersBeanInfo.class.getName());

    private static final Map<String, Map<String, Object>> PLACEMENTS = new HashMap<>();

    static {
        PLACEMENTS.put("XPlace", placements("Left side", "Right side"));
        PLACEMENTS.put("YPlace", placements("Bottom", "Top"));
        PLACEMENTS.put("ZPlace", placements("Back", "Front"));
    }

    private static Map<String, Object> placements(String low, String high) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("Offset", MoveParameters.OFFSET);
        m.put("Center", 1 + CorePlacement.CENTER.ordinal());
        m.put("Center of mass", 1 + CorePlacement.MASS.ordinal());
        m.put(low, 1 + CorePlacement.LOW.ordinal());
        m.put(high, 1 + CorePlacement.HIGH.ordinal());
        return m;
    }

    private final BeanInfo mRootBeanInfo;

    public MoveParametersBeanInfo() throws IntrospectionException {
        mRootBeanInfo = Introspector.getBeanInfo(MoveParameters.class, Introspector.IGNORE_IMMEDIATE_BEANINFO);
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
