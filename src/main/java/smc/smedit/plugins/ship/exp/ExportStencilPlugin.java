package smc.smedit.plugins.ship.exp;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import smc.smedit.data.SparseMatrix;
import smc.smedit.data.StarMade;
import smc.smedit.mods.Classification;
import smc.smedit.mods.IBlocksPlugin;
import smc.smedit.mods.IPluginCallback;
import smc.smedit.mods.Subtype;
import smc.smedit.ship.data.Block;
import smc.smedit.ship.logic.ImageStencilLogic;
import smc.smedit.ship.logic.StencilFile;

/** Turns a picture into stencils for the game's Paint tool, saved where its Load list finds them. */
public class ExportStencilPlugin implements IBlocksPlugin {

    public static final String NAME = "Export/Image to Stencil";
    public static final String DESC = "Turn a picture into a stencil you can load in the game's Paint tool";
    public static final String AUTH = "SMEdit3";
    public static final List<Classification> CLASSIFICATIONS = Classification.everywhere(Subtype.FILE);
    private static final long MAX_PIXELS = 40_000_000;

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
        return new ExportStencilParameters();
    }

    @Override
    public void initParameterBean(SparseMatrix<Block> original, Object params, StarMade sm, IPluginCallback cb) {
        ((ExportStencilParameters) params).setReplace(false); //ask for it each time
    }

    @Override
    public List<Classification> getClassifications() {
        return CLASSIFICATIONS;
    }

    @Override
    public SparseMatrix<Block> modify(SparseMatrix<Block> original, Object p, StarMade sm, IPluginCallback cb) {
        ExportStencilParameters params = (ExportStencilParameters) p;
        try {
            if (sm.getBaseDir() == null) {
                throw new IOException("Set your StarMade folder in Preferences first.");
            }
            File dir = new File(sm.getBaseDir(), "stencils");
            BufferedImage image = read(params.getFile());
            String name = name(params);
            boolean set = params.getDetail() == ExportStencilParameters.SET;
            cb.setStatus("Turning the picture into shapes");
            int size = Math.clamp(params.getSize(), 1, ImageStencilLogic.MAX_BLOCKS) * ImageStencilLogic.UNITS;
            int gloss = Math.clamp(params.getGloss(), 0, 255);
            ImageStencilLogic.Result r = set
                    ? ImageStencilLogic.set(image, size, params.getColors(), params.isDropBackground(), gloss)
                    : ImageStencilLogic.single(image, size, params.getColors(), params.isDropBackground(), gloss);
            if (cb.isPleaseCancel()) {
                return null;
            }
            save(r, dir, name, set, params.isReplace());
            show(r, name, set);
        } catch (IOException | IllegalArgumentException e) {
            cb.setErrorTitle("Could not make the stencil");
            cb.setErrorDescription(e.getMessage());
            cb.setError(e);
        }
        return null;
    }

    private static BufferedImage read(String file) throws IOException {
        if (file == null || file.isBlank() || !new File(file).isFile()) {
            throw new IOException("Choose a picture first.");
        }
        BufferedImage image = ImageIO.read(new File(file));
        if (image == null) {
            throw new IOException("That file is not a PNG, JPG, GIF or BMP picture.");
        }
        if ((long) image.getWidth() * image.getHeight() > MAX_PIXELS) {
            throw new IOException("That picture is too large; use one of at most " + MAX_PIXELS / 1_000_000 + " megapixels.");
        }
        return image;
    }

    /** The name asked for, or one made from the picture's; room is left for a number. */
    static String name(ExportStencilParameters params) throws IOException {
        String name = params.getName() == null ? "" : params.getName().trim();
        if (name.isEmpty()) {
            name = new File(params.getFile()).getName().replaceFirst("\\.[^.]*$", "").replaceAll("[^A-Za-z0-9 _-]", "_").trim();
            name = name.substring(0, Math.min(name.length(), 44)).trim();
        }
        if (!name.matches(StencilFile.NAME) || name.length() > 44) {
            throw new IOException("A stencil name can have up to 44 letters, digits, spaces, _ and -.");
        }
        return name;
    }

    /** One design under the plain name, several as "name 01" and on; nothing is written if any is there already. */
    static List<File> save(ImageStencilLogic.Result r, File dir, String name, boolean set, boolean replace) throws IOException {
        List<File> files = new ArrayList<>();
        for (int i = 1; i <= r.designs().size(); i++) {
            files.add(new File(dir, (set ? numbered(name, i) : name) + "." + StencilFile.EXTENSION));
        }
        for (File f : files) {
            if (f.exists() && !replace) {
                throw new IOException("There is a stencil named \"" + f.getName() + "\" already. Choose another name, or tick \"Replace existing\".");
            }
        }
        Files.createDirectories(dir.toPath());
        for (int i = 0; i < files.size(); i++) {
            r.designs().get(i).write(files.get(i));
        }
        if (set && replace) { //what is left of a longer set would be pasted over this one
            for (int i = files.size() + 1; Files.deleteIfExists(new File(dir, numbered(name, i) + "." + StencilFile.EXTENSION).toPath()); i++) {
            }
        }
        return files;
    }

    private static String numbered(String name, int i) {
        return String.format("%s %02d", name, i);
    }

    private static void show(ImageStencilLogic.Result r, String name, boolean set) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        int n = r.designs().size();
        String text = "<html><body style='width:260px'>" + (set
                ? "Saved as " + n + " stencils, \"" + numbered(name, 1) + "\" to \"" + numbered(name, n)
                    + "\". In the game's Paint tool, load and paste each on the same block, in order. A server draws at most 63 in one 32 block area, and 32 unless its owner raised it."
                : "Saved as \"" + name + "\". In the game's Paint tool, choose it under Load, then paste it.<br><br>"
                    + Math.round(r.accuracy() * 1000) / 10.0 + "% of it matches the picture. For more, use fewer colors or full detail.")
                + "</body></html>";
        ImageIcon icon = new ImageIcon(ImageStencilLogic.preview(r, 320));
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, text, "Image to Stencil",
                JOptionPane.PLAIN_MESSAGE, icon));
    }
}
