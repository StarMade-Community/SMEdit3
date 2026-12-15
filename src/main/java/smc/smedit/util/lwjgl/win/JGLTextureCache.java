package smc.smedit.util.lwjgl.win;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

/**
 * Backend-neutral registry of viewport textures: maps a texture id (as set on a
 * {@code JGLObj}) to the image it shows. Each {@link RenderDevice} uploads a
 * texture the first time it draws with that id and keeps its own GPU handle, so
 * a device that is rebuilt (canvas reparented, backend fallback) simply uploads
 * again from here.
 */
public class JGLTextureCache {

    private static final Map<Integer, JGLTextureSpec> mSpecCache = new ConcurrentHashMap<>();
    /** Bumped on every register, so a device can tell an id now shows a different image. */
    private static final Map<Integer, Integer> mRevisions = new ConcurrentHashMap<>();
    private static final AtomicInteger mNextRevision = new AtomicInteger(1);

    public static void register(int id, JGLTextureSpec spec) {
        mSpecCache.put(id, spec);
        mRevisions.put(id, mNextRevision.getAndIncrement());
    }

    /**
     * Changes each time {@code id} is (re-)registered; 0 if it never was. Devices
     * keep the revision they uploaded and upload again when it differs, so an id
     * can be reused for a new image (the viewport background) without leaking.
     */
    public static int revision(int id) {
        return mRevisions.getOrDefault(id, 0);
    }

    public static void register(int id, String fileName) {
        JGLTextureSpec spec = new JGLTextureSpec();
        spec.setFileName(fileName);
        register(id, spec);
    }

    public static void register(int id, BufferedImage img) {
        JGLTextureSpec spec = new JGLTextureSpec();
        spec.setImage(img);
        register(id, spec);
    }

    public static void register(int id, String fileName, int left, int top, int width, int height) {
        JGLTextureSpec spec = new JGLTextureSpec();
        spec.setFileName(fileName);
        spec.setLeft(left);
        spec.setTop(top);
        spec.setWidth(width);
        spec.setHeight(height);
        register(id, spec);
    }

    public static boolean isRegistered(int id) {
        return mSpecCache.containsKey(id);
    }

    /** Decoded texture: tightly packed RGBA8 rows, bottom row first (GL's v-origin). */
    public record Pixels(ByteBuffer rgba, int width, int height) {
    }

    /** The texture's pixels, or {@code null} for an unregistered id (drawn untextured). */
    public static Pixels pixels(int textureID) {
        JGLTextureSpec spec = mSpecCache.get(textureID);
        if (spec == null) {
            return null;
        }
        BufferedImage img = readImage(textureID, spec);
        int w = img.getWidth();
        int h = img.getHeight();
        ByteBuffer buf = ByteBuffer.allocateDirect(w * h * 4);
        // Bulk-fetch a row at a time (per-pixel getRGB is far too slow at
        // 4096x4096), emitting rows bottom-up so v=0 is the image's bottom edge.
        int[] row = new int[w];
        for (int i = h - 1; i >= 0; i--) {
            img.getRGB(0, i, w, 1, row, 0, w);
            for (int pix : row) {
                buf.put((byte) (pix >> 16)).put((byte) (pix >> 8)).put((byte) pix).put((byte) (pix >> 24));
            }
        }
        return new Pixels(buf.flip(), w, h);
    }

    private static BufferedImage readImage(int textureID, JGLTextureSpec spec) {
        if (spec.getImage() != null) {
            return spec.getImage();
        }
        try {
            BufferedImage img = ImageIO.read(new File(spec.getFileName()));
            if (spec.getLeft() >= 0) {
                img = img.getSubimage(spec.getLeft(), spec.getTop(), spec.getWidth(), spec.getHeight());
            }
            spec.setImage(img);
            return img;
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not read image id=" + textureID, e);
        }
    }
}
