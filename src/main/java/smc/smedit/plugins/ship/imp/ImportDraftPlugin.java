package smc.smedit.plugins.ship.imp;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.Classification;
import smc.smedit.mods.EntityType;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.Subtype;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.data.Draft;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.ShipLogic;
import smc.smedit.util.draft.DraftGrid;
import smc.smedit.util.draft.MeshDrafter;

/**
 * Turns a 3D model into a draft, the shape guide of the game's drafting tools, around a new ship that is
 * only a core. Saved as a blueprint and spawned in the game, the draft is there to build along.
 */
public class ImportDraftPlugin implements IBlocksPlugin {

    public static final String NAME = "Import/3D Model as Draft";
    public static final String DESC = "Turn a 3D model (OBJ, VRML, DAE) into a draft to build along in the game";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.of(Subtype.FILE, EntityType.SHIP);
    private static final Logger log = Logger.getLogger(ImportDraftPlugin.class.getName());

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
        return new ImportDraftParameters();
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
        ImportDraftParameters params = (ImportDraftParameters) p;
        try {
            if (params.getFile() == null || params.getFile().isBlank()) {
                throw new IllegalArgumentException("Choose a model file to convert.");
            }
            int detail = Math.max(1, Math.min(100, params.getDetail()));
            MeshDrafter.Result result = MeshDrafter.draft(ModelReader.readHull(new File(params.getFile())),
                    new MeshDrafter.Settings(params.getLongestDimension(), params.getUpAxis() == 1, params.getTurn(),
                            DraftGrid.of(params.getGrid()), Draft.MAX_CORNERS * detail / 100), cb);
            if (cb.isPleaseCancel()) {
                return null;
            }
            Draft draft = result.draft();
            if (draft.isEmpty()) {
                throw new IllegalArgumentException("Nothing of the model is left at this size; try a larger longest dimension.");
            }
            log.log(Level.INFO, "Draft of {0} shapes with {1} corners; symmetric: {2}, parts under a block left out: {3}",
                    new Object[] {draft.shapes().size(), draft.cornerCount(), result.symmetric(), result.smallParts()});
            SparseMatrix<Block> grid = new SparseMatrix<>();
            ShipLogic.ensureCore(grid);
            BlueprintMeta meta = BlueprintMeta.blank();
            meta.setDraft(draft);
            sm.setLoadedMeta(meta, grid); // the scene object made for the grid takes it over
            if (result.noRoom() > 0) {
                cb.setErrorTitle("Parts left out");
                cb.setErrorDescription("The draft is full: " + result.noRoom() + " of the model's smaller parts were "
                        + "left out. More Detail makes room for them.");
            }
            return grid;
        } catch (IOException | IllegalArgumentException e) {
            cb.setError(e);
            return null;
        }
    }
}
