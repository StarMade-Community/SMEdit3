package smc.smedit.plugins.all.kind;

import java.util.List;
import smc.smedit.data.BlockGroups;
import smc.smedit.data.Blocks;
import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.Classification;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.Subtype;
import smc.smedit.scene.SceneObject;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Logic;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.ship.logic.Smbp5Logic.EntityKind;
import smc.smedit.vecmath.Point3i;

/**
 * Changes what an entity is (ship, station, shop, asteroid, planet). Only ships have a core: converting
 * to a ship puts one at {@link ShipLogic#core()}, converting away removes it and the wiring it heads.
 */
public class ChangeTypePlugin implements IBlocksPlugin {

    public static final String NAME = "Change Entity Type...";
    public static final String DESC = "Turn this entity into another type, adding or removing the ship core";
    public static final String AUTH = "SMEdit";
    public static final List<Classification> CLASSIFICATIONS = Classification.of(Subtype.MODIFY, EntityType.ALL);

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
        return new ChangeTypeParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
        ((ChangeTypeParameters) params).setType(PluginUtils.getKind(sm, original).pluginType());
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        EntityType type = ((ChangeTypeParameters) p).getType();
        EntityKind from = PluginUtils.getKind(sm, original);
        if (type == null || type == EntityType.ALL || type == from.pluginType()) {
            return null;
        }
        EntityKind to = EntityKind.forPluginType(type);
        SceneObject obj = PluginUtils.owner(sm, original);
        if (!ShipLogic.hasCore(to) && obj != null && obj.getAttachedName() != null && obj.getDockParentId() != null) {
            cb.setErrorTitle("Can't change type");
            cb.setErrorDescription("\"" + obj.getName() + "\" is docked on a rail, and only ships can dock. Undock it first.");
            return null;
        }
        SparseMatrix<Block> modified = new SparseMatrix<>(original);
        String replaced = convert(modified, PluginUtils.getLogic(sm, original, false), to);
        PluginUtils.setKind(sm, original, to);
        if (replaced != null) {
            // Not an error: shown so the user knows a block was overwritten.
            cb.setErrorTitle("Ship core placed");
            cb.setErrorDescription("The core must sit at 16,16,16, so it replaced the " + replaced
                    + " block there. Use Move to relocate the core within the hull.");
        }
        return modified;
    }

    /**
     * Gives {@code grid} the core layout of {@code to}: a ship gets exactly one core at
     * {@link ShipLogic#core()}; anything else loses its cores, and {@code logic} (may be null) the
     * controller entries they headed. Returns the name of a non-core block the new core replaced, or null.
     */
    public static String convert(SparseMatrix<Block> grid, Logic logic, EntityKind to) {
        Point3i at = ShipLogic.core();
        if (ShipLogic.hasCore(to)) {
            Block there = grid.get(at);
            String replaced = there == null || there.getBlockID() == Blocks.SHIP_CORE.getId() ? null
                    : BlockGroups.BLOCK_NAMES.getOrDefault(there.getBlockID(), "id " + there.getBlockID());
            ShipLogic.ensureCore(grid);
            return replaced;
        }
        for (Point3i core : ShipLogic.findBlocks(grid, Blocks.SHIP_CORE.getId())) {
            if (logic != null) {
                logic.getControllers().removeIf(c -> c.getPosition() != null
                        && c.getPosition().x == core.x && c.getPosition().y == core.y && c.getPosition().z == core.z);
            }
        }
        ShipLogic.removeCores(grid);
        return null;
    }
}
