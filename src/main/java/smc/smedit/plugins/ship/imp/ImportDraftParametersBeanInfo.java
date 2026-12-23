package smc.smedit.plugins.ship.imp;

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

import javax.swing.JFileChooser;

import smc.smedit.ui.act.plugin.ComboPropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyDescriptor;
import smc.smedit.ui.act.plugin.FilePropertyInfo;

/** Gives {@link ImportDraftParameters} a file chooser and lists to choose from. */
public class ImportDraftParametersBeanInfo implements BeanInfo {

    private static final Logger log = Logger.getLogger(ImportDraftParametersBeanInfo.class.getName());

    /** What there is to choose from, by property name. */
    private static final Map<String, Map<String, Object>> CHOICES = new HashMap<>();

    static {
        CHOICES.put("grid", choices("Block corners", "Block centers", "Half blocks"));
        CHOICES.put("upAxis", choices("Y (most files)", "Z (CAD programs)"));
        CHOICES.put("turn", choices("As in the file", "Quarter (+Z to +X)", "Half", "Quarter (+Z to −X)"));
    }

    /** The labels for 0, 1, 2, ... */
    private static Map<String, Object> choices(String... labels) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (String label : labels) {
            m.put(label, m.size());
        }
        return m;
    }

    private final BeanInfo mRootBeanInfo;
    private final FilePropertyInfo mInfo;

    public ImportDraftParametersBeanInfo() throws IntrospectionException {
        super();
        mInfo = new FilePropertyInfo();
        mInfo.setDialogTitle("Import 3D model as draft");
        mInfo.setFilters(new String[][] {
            {"3D models (obj, wrl, vrml, dae)", "obj", "wrl", "vrml", "dae"},
            {"Wavefront OBJ", "obj"},
            {"VRML", "wrl", "vrml"},
            {"COLLADA", "dae"},
        });
        mInfo.setDialogType(JFileChooser.OPEN_DIALOG);
        mInfo.setApproveButtonText("Open");
        mInfo.setApproveButtonTooltipText("Select model to convert");
        mRootBeanInfo = Introspector.getBeanInfo(ImportDraftParameters.class, Introspector.IGNORE_IMMEDIATE_BEANINFO);
    }

    @Override
    public PropertyDescriptor[] getPropertyDescriptors() {
        PropertyDescriptor[] props = mRootBeanInfo.getPropertyDescriptors();
        for (int i = 0; i < props.length; i++) {
            try {
                if (props[i].getName().equals("file")) {
                    props[i] = new FilePropertyDescriptor(props[i].getName(),
                            props[i].getReadMethod(), props[i].getWriteMethod(), mInfo);
                } else if (CHOICES.containsKey(props[i].getName())) {
                    props[i] = new ComboPropertyDescriptor(props[i].getName(),
                            props[i].getReadMethod(), props[i].getWriteMethod(),
                            CHOICES.get(props[i].getName()));
                }
            } catch (IntrospectionException e) {
                log.log(Level.WARNING, "Custom property descriptor failed for " + props[i].getName(), e);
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
