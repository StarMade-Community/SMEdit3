package smc.smedit.plugins.ship.imp;

import java.io.File;
import java.io.IOException;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.TemplateLogic;
import smc.smedit.vecmath.Point3i;

/**
 * Pastes a StarMade build-mode template ({@code .smtpl}) into the current entity, min corner at the
 * selection's lower corner, with its logic connections and text. An edit, not a file import: file-import
 * plugins have their result opened as a separate scene object.
 */
public class ImportTemplatePlugin implements IBlocksPlugin {

    public static final String NAME = "Paste template";
    public static final String DESC = "Paste a StarMade template (.smtpl) at the selection";
    public static final String AUTH = "SMEdit3";
    public static final int[][] CLASSIFICATIONS = {
        {TYPE_SHIP, SUBTYPE_EDIT, 15},
        {TYPE_STATION, SUBTYPE_EDIT, 15},
        {TYPE_SHOP, SUBTYPE_EDIT, 15},
        {TYPE_FLOATINGROCK, SUBTYPE_EDIT, 15},
        {TYPE_PLANET, SUBTYPE_EDIT, 15},};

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
        return new ImportTemplateParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
    }

    @Override
    public int[][] getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        ImportTemplateParameters params = (ImportTemplateParameters) p;
        Point3i at = sm.getSelectedLower();
        if (at == null) {
            cb.setError(new IllegalStateException("Select a block to paste the template at."));
            return null;
        }
        if (params.getFile() == null) {
            cb.setError(new IllegalArgumentException("Choose a .smtpl file to paste."));
            return null;
        }
        TemplateLogic.Template t;
        try {
            t = TemplateLogic.read(new File(params.getFile()));
        } catch (IOException e) {
            cb.setError(e);
            return null;
        }
        try {
            // ponytail: undo restores the blocks but not the added wiring or text; snapshot them in the undoer if that bites.
            TemplateLogic.paste(t, at, original,
                    PluginUtils.getLogic(sm, original, !t.connections().isEmpty()),
                    PluginUtils.getMeta(sm, original));
        } catch (IOException e) {
            cb.setError(e); // blocks and wiring are in; only the text was refused
        }
        return original;
    }
}
