package smc.smedit.plugins.ship.camo;

import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import smc.smedit.data.BlockGroups;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.SelectionModel;
import smc.smedit.mods.Classification;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.Subtype;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ui.BlockShapes;
import smc.smedit.ui.BlockSlabs;
import smc.smedit.ui.tool.ToolController;
import smc.smedit.vecmath.Point3i;

/**
 * Paints hull in a camouflage pattern of two to four colors. Unlike Stripes, the colors are blocks, not
 * just hues, so armor tiers can be mixed; slabs and shapes keep their form and orientation.
 *
 * @author SMEdit3
 **/
public class CamoPlugin implements IBlocksPlugin {

    public static final String NAME = "Camo";
    public static final String DESC = "Paint your hull in a camouflage pattern (slanted bands, woodland or digital).";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.PAINT, EntityType.SHIP, EntityType.STATION, EntityType.SHOP);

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
        return new CamoParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        CamoParameters params = (CamoParameters) p;
        String problem = problem(params);
        if (problem != null) {
            cb.setErrorTitle("Camo settings");
            cb.setErrorDescription(problem);
            return null;
        }
        CamoPattern pattern = new CamoPattern(params.getStyle(),
                new double[] {params.getPercent1() / 100, params.getPercent2() / 100, params.getPercent3() / 100},
                params.getScale(), params.getBandWidth(),
                new double[] {params.getTurn(), params.getTilt(), params.getRoll()}, params.getSeed(), params.isMirror());
        short[] colors = {params.getBackground(), params.getColor1(), params.getColor2(), params.getColor3()};
        double[] percents = {100, params.getPercent1(), params.getPercent2(), params.getPercent3()};
        Set<Short> own = new HashSet<>();
        for (int i = 0; i < colors.length; i++) {
            colors[i] = fullBlock(colors[i]);
            if (percents[i] > 0) {
                own.add(colors[i]);
            }
        }
        boolean allArmor = params.getRepaint() == CamoParameters.ALL_ARMOR;
        Set<Point3i> selected = selected(sm);
        // Centered on the core, so the pattern stays put as the hull grows.
        Point3i core = ShipLogic.core();

        cb.setStatus("Painting camo");
        cb.startTask(original.size());
        SparseMatrix<Block> modified = new SparseMatrix<>(original);
        for (Iterator<Point3i> i = original.iteratorNonNull(); i.hasNext();) {
            Point3i xyz = i.next();
            cb.workTask(1);
            if (selected != null && !selected.contains(xyz)) {
                continue;
            }
            Block b = original.get(xyz);
            short full = fullBlock(b.getBlockID());
            if (!own.contains(full) && !(allArmor && BlockGroups.isArmor(full))) {
                continue;
            }
            short color = colors[pattern.at(xyz.x - core.x, xyz.y - core.y, xyz.z - core.z)];
            if (color != full) {
                b = new Block(b);
                b.setBlockID(ToolController.equivalentForm(color, b.getBlockID()));
                modified.set(xyz, b);
            }
        }
        cb.endTask();
        return modified;
    }

    /** What's wrong with the settings, or null. */
    private static String problem(CamoParameters params) {
        double[] percents = {params.getPercent1(), params.getPercent2(), params.getPercent3()};
        double sum = 0;
        for (double percent : percents) {
            if (!(percent >= 0)) {
                return "The percentages can't be negative.";
            }
            sum += percent;
        }
        if (!(sum < 100)) {
            return "The percentages add up to " + sum + "; the background needs some of the 100.";
        }
        if (!(params.getScale() >= 0.1 && params.getScale() <= 10)) {
            return "Scale must be 0.1 to 10.";
        }
        if (!(params.getBandWidth() >= 0.1 && params.getBandWidth() <= 10)) {
            return "Band Width must be 0.1 to 10.";
        }
        if (!Double.isFinite(params.getTurn() + params.getTilt() + params.getRoll())) {
            return "The rotations must be numbers of degrees.";
        }
        return null;
    }

    /** The full block a slab or shape belongs to, else the block itself. */
    private static short fullBlock(short id) {
        return BlockShapes.baseCube(BlockSlabs.baseOf(id));
    }

    /** The selected cells, or null when nothing in particular is selected and everything is painted. */
    private static Set<Point3i> selected(StarMade sm) {
        SelectionModel sel = sm.getSelection();
        return sel.getMode() == SelectionModel.Mode.ENTITY || sel.isEmpty() ? null : new HashSet<>(sel.getSelected());
    }
}
