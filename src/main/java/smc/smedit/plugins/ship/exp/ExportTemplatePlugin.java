package smc.smedit.plugins.ship.exp;

import java.io.File;
import java.io.IOException;
import java.util.Map;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.logic.PluginUtils;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.BlueprintMeta;
import smc.smedit.ship.logic.TemplateLogic;
import smc.smedit.vecmath.Point3i;

/** Saves the selection (or the whole entity) its logic connections and text as a StarMade build-mode template ({@code .smtpl}). */
public class ExportTemplatePlugin implements IBlocksPlugin {

    public static final String NAME = "Export/Template";
    public static final String DESC = "Save the selection as a StarMade template (.smtpl)";
    public static final String AUTH = "SMEdit3";
    public static final int[][] CLASSIFICATIONS = {
        {TYPE_SHIP, SUBTYPE_FILE, 28},
        {TYPE_STATION, SUBTYPE_FILE, 28},
        {TYPE_SHOP, SUBTYPE_FILE, 28},
        {TYPE_FLOATINGROCK, SUBTYPE_FILE, 28},
        {TYPE_PLANET, SUBTYPE_FILE, 28},};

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
        return new ExportTemplateParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
        if (sm.getBaseDir() != null) {
            ((ExportTemplateParameters) params).setFile(
                    new File(new File(sm.getBaseDir(), "templates"), "untitled." + TemplateLogic.EXTENSION).getPath());
        }
    }

    @Override
    public int[][] getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        ExportTemplateParameters params = (ExportTemplateParameters) p;
        if (params.getFile() == null) {
            cb.setError(new IllegalArgumentException("Choose where to save the .smtpl file."));
            return null;
        }
        String path = params.getFile();
        if (!path.endsWith("." + TemplateLogic.EXTENSION)) {
            path += "." + TemplateLogic.EXTENSION;
        }
        Point3i lower = new Point3i();
        Point3i upper = new Point3i();
        PluginUtils.getEffectiveSelection(sm, original, lower, upper);
        try {
            File file = new File(path);
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            BlueprintMeta meta = PluginUtils.getMeta(sm, original);
            TemplateLogic.write(original, PluginUtils.getLogic(sm, original, false),
                    meta == null ? Map.of() : meta.getText(original), lower, upper, file);
        } catch (IOException e) {
            cb.setError(e);
        }
        return null;
    }
}
