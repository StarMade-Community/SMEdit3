package smc.smedit.ui.act.file;

import java.awt.Cursor;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.logic.ShipSpec;
import smc.smedit.util.Paths;

/**
 * File &gt; Render Image…: renders the viewport's current view to a PNG or JPEG
 * at a chosen size (independent of the viewport's), optionally supersampled and
 * without the editor's overlays.
 */
@SuppressWarnings("serial")
public class RenderImageAction extends AbstractAction {

    private static final Logger log = Logger.getLogger(RenderImageAction.class.getName());
    private static final String PROP_DIR = "renderImage.dir";
    private static final String PROP_W = "renderImage.width";
    private static final String PROP_H = "renderImage.height";
    private static final String PROP_AA = "renderImage.supersample";
    private static final String PROP_HIDE = "renderImage.hideOverlays";
    /** Largest side offered; the GPU's own limit is checked when rendering. */
    private static final int MAX_SIDE = 8192;
    private static final long TIMEOUT_SECONDS = 30;

    private static final int[][] PRESETS = {
        {1280, 720}, {1920, 1080}, {2560, 1440}, {3840, 2160}, {1024, 1024}, {2048, 2048}, {4096, 4096},
    };

    private final RenderFrame mFrame;

    public RenderImageAction(RenderFrame frame) {
        super("Render Image…");
        mFrame = frame;
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        RenderPanel client = mFrame.getClient();
        if (client == null) {
            return;
        }
        Options opt = askOptions(client);
        if (opt == null) {
            return;
        }
        File file = askFile();
        if (file == null) {
            return;
        }
        int factor = opt.supersample ? 2 : 1;
        Cursor old = mFrame.getCursor();
        mFrame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        client.renderImage(opt.width * factor, opt.height * factor, opt.hideOverlays)
                .orTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .thenApply(img -> {
                    // Off the EDT: downsample and encode.
                    BufferedImage out = factor > 1 ? downsample(img, factor) : img;
                    write(out, file);
                    return out;
                })
                .whenComplete((img, err) -> SwingUtilities.invokeLater(() -> {
                    mFrame.setCursor(old);
                    if (err == null) {
                        log.info("Rendered " + img.getWidth() + " × " + img.getHeight() + " image to " + file);
                    } else {
                        report(unwrap(err));
                    }
                }));
    }

    // ------------------------------------------------------------------
    // Options
    // ------------------------------------------------------------------

    private record Options(int width, int height, boolean supersample, boolean hideOverlays) {
    }

    private Options askOptions(RenderPanel client) {
        Properties props = StarMadeLogic.getProps();
        boolean anySize = client.canRenderAnySize();
        int[] view = viewportPixels(client);

        String[] names = new String[PRESETS.length + 2];
        names[0] = "Viewport (" + view[0] + " × " + view[1] + ")";
        for (int i = 0; i < PRESETS.length; i++) {
            names[i + 1] = PRESETS[i][0] + " × " + PRESETS[i][1];
        }
        names[names.length - 1] = "Custom";
        JComboBox<String> preset = new JComboBox<>(names);
        int w0 = clampSide(parse(props.getProperty(PROP_W), view[0]));
        int h0 = clampSide(parse(props.getProperty(PROP_H), view[1]));
        JSpinner width = new JSpinner(new SpinnerNumberModel(w0, 1, MAX_SIDE, 1));
        JSpinner height = new JSpinner(new SpinnerNumberModel(h0, 1, MAX_SIDE, 1));
        JCheckBox aa = new JCheckBox("Anti-alias (render at 2× and scale down)",
                Boolean.parseBoolean(props.getProperty(PROP_AA, "true")));
        JCheckBox hide = new JCheckBox("Hide selection, axis, grid and gizmo",
                Boolean.parseBoolean(props.getProperty(PROP_HIDE, "true")));

        int selected = names.length - 1;
        if (w0 == view[0] && h0 == view[1]) {
            selected = 0;
        }
        for (int i = 0; i < PRESETS.length; i++) {
            if (PRESETS[i][0] == w0 && PRESETS[i][1] == h0) {
                selected = i + 1;
            }
        }
        preset.setSelectedIndex(selected);
        Runnable sync = () -> {
            int i = preset.getSelectedIndex();
            if (i == 0) {
                width.setValue(view[0]);
                height.setValue(view[1]);
            } else if (i <= PRESETS.length) {
                width.setValue(PRESETS[i - 1][0]);
                height.setValue(PRESETS[i - 1][1]);
            }
            boolean custom = i == names.length - 1;
            width.setEnabled(anySize && custom);
            height.setEnabled(anySize && custom);
        };
        preset.addActionListener(ev -> sync.run());
        sync.run();

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        c.gridy = 0;
        p.add(new JLabel("Size:"), c);
        c.gridx = 1;
        c.gridwidth = 3;
        c.fill = GridBagConstraints.HORIZONTAL;
        p.add(preset, c);
        c.gridwidth = 1;
        c.fill = GridBagConstraints.NONE;
        c.gridy++;
        c.gridx = 0;
        p.add(new JLabel("Width:"), c);
        c.gridx = 1;
        p.add(width, c);
        c.gridx = 2;
        p.add(new JLabel("Height:"), c);
        c.gridx = 3;
        p.add(height, c);
        c.gridx = 0;
        c.gridwidth = 4;
        c.gridy++;
        p.add(aa, c);
        c.gridy++;
        p.add(hide, c);
        if (!anySize) {
            preset.setSelectedIndex(0);
            preset.setEnabled(false);
            aa.setSelected(false);
            aa.setEnabled(false);
            hide.setEnabled(false);
            c.gridy++;
            p.add(new JLabel("The software view renders at the viewport's size only."), c);
        }

        int r = JOptionPane.showConfirmDialog(mFrame, p, "Render Image", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) {
            return null;
        }
        Options o = new Options((Integer) width.getValue(), (Integer) height.getValue(),
                aa.isSelected(), hide.isSelected());
        if (anySize) {
            props.setProperty(PROP_W, Integer.toString(o.width));
            props.setProperty(PROP_H, Integer.toString(o.height));
            props.setProperty(PROP_AA, Boolean.toString(o.supersample));
            props.setProperty(PROP_HIDE, Boolean.toString(o.hideOverlays));
            StarMadeLogic.saveProps();
        }
        return o;
    }

    /** The viewport's size in device pixels (what an on-screen frame has). */
    private static int[] viewportPixels(RenderPanel client) {
        AffineTransform t = client.getGraphicsConfiguration() == null ? null
                : client.getGraphicsConfiguration().getDefaultTransform();
        double s = t == null ? 1 : t.getScaleX();
        return new int[]{
            clampSide((int) Math.round(Math.max(1, client.getWidth()) * s)),
            clampSide((int) Math.round(Math.max(1, client.getHeight()) * s)),
        };
    }

    private static int clampSide(int v) {
        return Math.max(1, Math.min(MAX_SIDE, v));
    }

    private static int parse(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private File askFile() {
        Properties props = StarMadeLogic.getProps();
        File dir = new File(props.getProperty(PROP_DIR, Paths.getScreenshotsDirectory()));
        if (!dir.isDirectory()) {
            dir.mkdirs();
        }
        JFileChooser fc = new JFileChooser(dir);
        fc.setDialogTitle("Save Rendered Image");
        FileNameExtensionFilter png = new FileNameExtensionFilter("PNG image (*.png)", "png");
        FileNameExtensionFilter jpg = new FileNameExtensionFilter("JPEG image (*.jpg)", "jpg", "jpeg");
        fc.addChoosableFileFilter(png);
        fc.addChoosableFileFilter(jpg);
        fc.setAcceptAllFileFilterUsed(false);
        fc.setFileFilter(png);
        fc.setSelectedFile(new File(dir, defaultName() + ".png"));
        while (true) {
            if (fc.showSaveDialog(mFrame) != JFileChooser.APPROVE_OPTION) {
                return null;
            }
            File f = fc.getSelectedFile();
            String ext = extension(f);
            if (!ext.equals("png") && !ext.equals("jpg") && !ext.equals("jpeg")) {
                f = new File(f.getParentFile(), f.getName() + (fc.getFileFilter() == jpg ? ".jpg" : ".png"));
            }
            if (f.exists() && JOptionPane.showConfirmDialog(mFrame, f.getName() + " already exists. Replace it?",
                    "Render Image", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) {
                continue;
            }
            if (f.getParentFile() != null) {
                props.setProperty(PROP_DIR, f.getParentFile().getAbsolutePath());
                StarMadeLogic.saveProps();
            }
            return f;
        }
    }

    private static String defaultName() {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        ShipSpec spec = StarMadeLogic.getInstance().getCurrentModel();
        String name = spec == null ? null : spec.getName();
        if (name == null || name.isBlank()) {
            return "render-" + stamp;
        }
        return name.replaceAll("[\\\\/:*?\"<>|]", "_") + "-" + stamp;
    }

    private static String extension(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // Output
    // ------------------------------------------------------------------

    /** Box-filters an image down by an integer factor (the supersample resolve). */
    static BufferedImage downsample(BufferedImage src, int factor) {
        int w = src.getWidth() / factor;
        int h = src.getHeight() / factor;
        int sw = src.getWidth();
        int[] in = src.getRGB(0, 0, sw, src.getHeight(), null, 0, sw);
        int[] out = new int[w * h];
        int n = factor * factor;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = 0, g = 0, b = 0;
                for (int dy = 0; dy < factor; dy++) {
                    int row = (y * factor + dy) * sw + x * factor;
                    for (int dx = 0; dx < factor; dx++) {
                        int p = in[row + dx];
                        r += (p >> 16) & 0xFF;
                        g += (p >> 8) & 0xFF;
                        b += p & 0xFF;
                    }
                }
                out[y * w + x] = (r / n) << 16 | (g / n) << 8 | (b / n);
            }
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, out, 0, w);
        return img;
    }

    private static void write(BufferedImage img, File file) {
        String ext = extension(file);
        String format = ext.equals("jpg") || ext.equals("jpeg") ? "jpg" : "png";
        try {
            if (!ImageIO.write(img, format, file)) {
                throw new IllegalStateException("No " + format.toUpperCase(Locale.ROOT) + " writer is available");
            }
        } catch (IOException e) {
            throw new IllegalStateException("Couldn't write " + file + ": " + e.getMessage(), e);
        }
    }

    private static Throwable unwrap(Throwable t) {
        while (t instanceof CompletionException && t.getCause() != null) {
            t = t.getCause();
        }
        return t;
    }

    private void report(Throwable t) {
        String msg;
        if (t instanceof TimeoutException) {
            msg = "The viewport didn't render the image. Make sure the 3D viewport is visible and try again.";
        } else if (t instanceof CancellationException) {
            msg = "The render was replaced by a newer one.";
        } else {
            msg = t.getMessage() != null ? t.getMessage() : t.toString();
        }
        log.log(Level.WARNING, "Render Image failed", t);
        JOptionPane.showMessageDialog(mFrame, msg, "Render Image", JOptionPane.ERROR_MESSAGE);
    }
}
