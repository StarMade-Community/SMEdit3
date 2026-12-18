package smc.smedit.logic.script;

import java.beans.PropertyDescriptor;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import smc.smedit.data.SparseMatrix;
import smc.smedit.logic.StarMadeLogic;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.Subtype;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.Classification;
import smc.smedit.ship.data.Block;
import smc.smedit.ui.act.plugin.DescribedBeanInfo;

/**
 * SMEdit's menu tools by script name ({@code smedit.ops.mod_move_core}): the menu
 * ({@code edit}, {@code file}, {@code gen}, {@code mod}, {@code paint},
 * {@code view}) and the tool's name in snake_case. Settings are the tool
 * dialog's fields, positionally in dialog order or by property name.
 */
public final class Tools {

    private static Map<String, IBlocksPlugin> sTools;

    /** {old script name, current script name}. */
    private static final String[][] ALIASES = {{"mod_move", "mod_move_core"}};

    private Tools() {
    }

    private static synchronized Map<String, IBlocksPlugin> tools() {
        if (sTools == null) {
            sTools = new TreeMap<>();
            for (Subtype subtype : new Subtype[]{Subtype.FILE, Subtype.EDIT,
                    Subtype.GENERATE, Subtype.MODIFY, Subtype.PAINT, Subtype.VIEW}) {
                for (IBlocksPlugin p : StarMadeLogic.getBlocksPlugins(EntityType.ALL, subtype)) {
                    sTools.putIfAbsent(prefix(subtype) + "_" + snake(p.getName()), p);
                }
            }
            // Script names of renamed tools, so older scripts keep working.
            for (String[] alias : ALIASES) {
                IBlocksPlugin p = sTools.get(alias[1]);
                if (p != null) {
                    sTools.putIfAbsent(alias[0], p);
                }
            }
        }
        return sTools;
    }

    private static String prefix(Subtype subtype) {
        return switch (subtype) {
            case FILE -> "file";
            case EDIT -> "edit";
            case GENERATE -> "gen";
            case MODIFY -> "mod";
            case PAINT -> "paint";
            case VIEW -> "view";
        };
    }

    /** "Select/Copy To..." becomes "select_copy_to"; "3D Model" becomes "3d_model". */
    static String snake(String name) {
        return name.replace("'", "").replaceAll("([a-z])([A-Z])", "$1_$2")
                .replaceAll("[^A-Za-z0-9]+", "_")
                .replaceAll("^_|_$", "")
                .toLowerCase();
    }

    public static List<String> names() {
        return List.copyOf(tools().keySet());
    }

    public static boolean has(String name) {
        return tools().containsKey(name);
    }

    static IBlocksPlugin get(String name) {
        final IBlocksPlugin p = tools().get(name);
        if (p == null) {
            throw new IllegalArgumentException("No tool '" + name + "'. dir(smedit.ops) lists them.");
        }
        return p;
    }

    /** A returned grid from a File-menu tool is a new object, not an edit of the one it ran on. */
    static boolean makesNewObject(String name) {
        return Classification.has(get(name).getClassifications(), Subtype.FILE);
    }

    /** The tool's description and settings, for {@code help(smedit.ops.<tool>)}. */
    public static String describe(String name) {
        final IBlocksPlugin p = get(name);
        final StringBuilder sb = new StringBuilder(p.getName()).append(": ").append(p.getDescription());
        final Object params = p.newParameterBean();
        if (params == null) {
            return sb.append("\n\nNo settings.").toString();
        }
        final DescribedBeanInfo info = new DescribedBeanInfo(params);
        sb.append("\n\nSettings, in order:");
        for (PropertyDescriptor d : info.getOrderedProps()) {
            sb.append("\n  ").append(d.getName()).append(": ").append(d.getPropertyType().getSimpleName())
                    .append(" = ").append(info.getAsText(d.getName()));
            if (d.getShortDescription() != null && !d.getShortDescription().equals(d.getName())) {
                sb.append("  (").append(d.getShortDescription()).append(')');
            }
        }
        return sb.toString();
    }

    /**
     * Runs a tool on {@code grid}. Returns the tool's result grid, or null when
     * it edited {@code grid} in place or produced nothing. Throws the tool's
     * error rather than only logging it.
     */
    static SparseMatrix<Block> run(String name, SparseMatrix<Block> grid, List<Object> args,
            Map<String, Object> kwargs) {
        final IBlocksPlugin p = get(name);
        final NullPluginCallback cb = new NullPluginCallback();
        final Object params = p.newParameterBean();
        if (params != null) {
            p.initParameterBean(grid, params, StarMadeLogic.getInstance(), cb);
            final DescribedBeanInfo info = new DescribedBeanInfo(params);
            final List<PropertyDescriptor> props = info.getOrderedProps();
            if (args.size() > props.size()) {
                throw new IllegalArgumentException(name + " takes " + props.size() + " settings, got " + args.size());
            }
            for (int i = 0; i < args.size(); i++) {
                set(info, props.get(i), args.get(i));
            }
            for (Map.Entry<String, Object> e : kwargs.entrySet()) {
                final PropertyDescriptor d = info.getProps().get(e.getKey());
                if (d == null) {
                    throw new IllegalArgumentException(name + " has no setting '" + e.getKey()
                            + "'. help(smedit.ops." + name + ") lists them.");
                }
                set(info, d, e.getValue());
            }
        }
        final SparseMatrix<Block> result = p.modify(grid, params, StarMadeLogic.getInstance(), cb);
        cb.rethrow(name);
        return result;
    }

    /** None keeps the default; strings go through the dialog's own parser; numbers are converted. */
    private static void set(DescribedBeanInfo info, PropertyDescriptor d, Object value) {
        if (value == null) {
            return;
        }
        if (value instanceof String s) {
            info.setAsText(d.getName(), s);
            return;
        }
        Class<?> t = d.getPropertyType();
        if (value instanceof Number n && t != Object.class) {
            if (t == int.class || t == Integer.class) {
                value = n.intValue();
            } else if (t == double.class || t == Double.class) {
                value = n.doubleValue();
            } else if (t == float.class || t == Float.class) {
                value = n.floatValue();
            } else if (t == long.class || t == Long.class) {
                value = n.longValue();
            } else if (t == short.class || t == Short.class) {
                value = n.shortValue();
            } else if (t == byte.class || t == Byte.class) {
                value = n.byteValue();
            }
        }
        info.setAsValue(d.getName(), value);
    }
}
