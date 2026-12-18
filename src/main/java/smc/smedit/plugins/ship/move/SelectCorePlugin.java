package smc.smedit.plugins.ship.move;

import java.util.Collection;
import java.util.List;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.Classification;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.Subtype;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.vecmath.Point3i;

/**
 * Selects the ship core (in Blocks mode, outlined through the hull), ready to drag with the Move
 * gizmo. The core is usually buried in the hull, where it can't be clicked.
 *
 * @author SMEdit3
 **/
public class SelectCorePlugin implements IBlocksPlugin {

    public static final String NAME = "Select Core";
    public static final String DESC = "Select the ship core, even inside the hull, to move it with the Move gizmo.";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS = Classification.of(Subtype.EDIT, EntityType.SHIP);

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
        return null;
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
        if (ShipLogic.findCore(original) == null) {
            cb.setErrorTitle("No ship core");
            cb.setErrorDescription("This entity has no core at (16, 16, 16).");
        }
        return null;
    }

    @Override
    public Collection<Point3i> selectAfter(SparseMatrix<Block> result) {
        Point3i core = ShipLogic.findCore(result);
        return core == null ? null : List.of(core);
    }
}
