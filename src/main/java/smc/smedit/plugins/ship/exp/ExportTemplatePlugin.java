package smc.smedit.plugins.ship.exp;

import java.util.Iterator;

import smc.smedit.mods.Subtype;
import smc.smedit.mods.Classification;
import java.util.List;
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
import smc.smedit.ship.logic.SaveFormat;
import smc.smedit.ship.logic.Smd3Logic;
import smc.smedit.ship.logic.TemplateLogic;
import smc.smedit.vecmath.Point3i;

/** Saves the selection (or the whole entity) its logic connections and text as a StarMade build-mode template ({@code .smtpl}). */
public class ExportTemplatePlugin implements IBlocksPlugin {

    public static final String NAME = "Export/Template";
    public static final String DESC = "Save the selection as a StarMade template (.smtpl)";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS
            = Classification.everywhere(Subtype.FILE);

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
        ((ExportTemplateParameters) params).setVersion(
                SaveFormat.templateVersion(SaveFormat.installedVersion(sm.getBaseDir())));
        if (sm.getBaseDir() != null) {
            ((ExportTemplateParameters) params).setFile(
                    new File(new File(sm.getBaseDir(), "templates"), "untitled." + TemplateLogic.EXTENSION).getPath());
        }
    }

    @Override
    public List<Classification> getClassifications() {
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
        int version = params.getVersion() == 0 ? TemplateLogic.VERSION : params.getVersion();
        int smd3Version = version == TemplateLogic.VERSION ? Smd3Logic.VERSION : Smd3Logic.VERSION_6;
        Map<Short, Integer> bad = SaveFormat.unsupported(selection(original, lower, upper), smd3Version,
                SaveFormat.installedBlocks());
        if (!bad.isEmpty() && !params.isStripUnsupported()) {
            cb.setErrorTitle("Unsupported blocks in the selection");
            cb.setErrorDescription(("Template v" + version + " or your StarMade install doesn't support:\n"
                    + SaveFormat.describe(bad, 15) + "\nTick \"Strip unsupported blocks\" to leave them out, "
                    + "or choose another format.").replace("\n", "<br/>"));
            cb.setError(new IOException(bad.size() + " unsupported block type(s)"));
            return null;
        }
        try {
            File file = new File(path);
            if (file.getParentFile() != null) {
                file.getParentFile().mkdirs();
            }
            BlueprintMeta meta = PluginUtils.getMeta(sm, original);
            TemplateLogic.write(SaveFormat.without(original, bad.keySet()), PluginUtils.getLogic(sm, original, false),
                    meta == null ? Map.of() : meta.getText(original), lower, upper, file, version);
        } catch (IOException e) {
            cb.setErrorTitle("Could not export template");
            cb.setError(e);
        }
        return null;
    }

    /** The blocks of {@code grid} inside [lower, upper]. */
    private static SparseMatrix<Block> selection(SparseMatrix<Block> grid, Point3i lower, Point3i upper) {
        SparseMatrix<Block> out = new SparseMatrix<>();
        for (Iterator<Point3i> it = grid.iteratorNonNull(); it.hasNext();) {
            Point3i p = it.next();
            if (p.x >= lower.x && p.y >= lower.y && p.z >= lower.z && p.x <= upper.x && p.y <= upper.y && p.z <= upper.z) {
                out.set(p, grid.get(p));
            }
        }
        return out;
    }
}
