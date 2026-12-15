package smc.smedit.ui.lwjgl.sky;

import java.awt.image.BufferedImage;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.joml.Vector3f;

import smc.smedit.util.jgl.obj.JGLGroup;
import smc.smedit.util.jgl.obj.JGLScene;
import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.util.lwjgl.win.JGLTextureCache;

/**
 * The viewport's swappable background. A {@link SkyPreset} is baked into six
 * cube faces off the UI and render threads ({@link SkyGenerator}), then shown as
 * the scene's {@link JGLScene#setSky sky}: a box of six textured quads drawn
 * behind everything with only the camera's rotation applied.
 */
public final class Skybox {

    private static final Logger log = Logger.getLogger(Skybox.class.getName());

    /**
     * Two banks of six texture ids, used in turn: the next sky is uploaded into the
     * bank not on screen, so a frame never shows half of each. Re-registering an id
     * replaces its texture on the GPU (see {@link JGLTextureCache#revision}).
     */
    private static final int TEXTURE_ID_BASE = 900_000;

    private static final ExecutorService BAKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SMEdit sky baker");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    private final JGLScene mScene;
    private final Random mRandom = new Random();
    /** Bumped per request, so a slow bake that has been superseded is dropped. */
    private final AtomicInteger mRequest = new AtomicInteger();
    private volatile SkyPreset mPreset = SkyPreset.DARK;
    private int mBank;

    public Skybox(JGLScene scene) {
        mScene = scene;
    }

    /** The preset showing (or being baked). */
    public SkyPreset getPreset() {
        return mPreset;
    }

    /** Shows the configured default background: a random nebula unless one is chosen in Preferences. */
    public void applyDefault() {
        SkyPreset p = SkyPreset.configuredDefault();
        show(p != null ? p : SkyPreset.random(mRandom));
    }

    /** A random nebula colour, with a new seed. */
    public void randomize() {
        show(SkyPreset.random(mRandom));
    }

    /**
     * Shows {@code preset}. A nebula gets a new seed each time, so picking one
     * again rolls a new sky in the same colour.
     */
    public void show(SkyPreset preset) {
        if (preset == null) {
            preset = SkyPreset.DARK;
        }
        mPreset = preset;
        int request = mRequest.incrementAndGet();
        if (!preset.isNebula()) {
            mScene.setSky(null);
            mScene.setBackground(preset.clearColor());
            return;
        }
        long seed = mRandom.nextLong();
        SkyPreset p = preset;
        BAKER.execute(() -> {
            if (request != mRequest.get()) {
                return;
            }
            try {
                long t0 = System.currentTimeMillis();
                BufferedImage[] faces = SkyGenerator.nebula(seed, p.primary(), p.secondary());
                SkyGenerator.addStars(faces, seed);
                log.fine("Baked " + p + " background in " + (System.currentTimeMillis() - t0) + " ms");
                install(request, p, faces);
            } catch (Exception | OutOfMemoryError e) {
                log.log(Level.WARNING, "Could not build the " + p + " background", e);
            }
        });
    }

    private synchronized void install(int request, SkyPreset preset, BufferedImage[] faces) {
        if (request != mRequest.get()) {
            return;
        }
        mBank ^= 1;
        int base = TEXTURE_ID_BASE + mBank * 10;
        JGLGroup box = new JGLGroup();
        for (int f = 0; f < 6; f++) {
            JGLTextureCache.register(base + f, faces[f]);
            box.getChildren().add(face(f, base + f));
        }
        mScene.setBackground(preset.clearColor());
        mScene.setSky(box);
    }

    /** One face of the unit box around the eye, with the face's image the right way round. */
    private static JGLObj face(int f, int textureId) {
        float[][] st = {{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        float[] verts = new float[12];
        float[] uvs = new float[8];
        Vector3f d = new Vector3f();
        for (int i = 0; i < 4; i++) {
            SkyGenerator.faceDirection(f, st[i][0], st[i][1], d);
            verts[i * 3] = d.x;
            verts[i * 3 + 1] = d.y;
            verts[i * 3 + 2] = d.z;
            // Textures are uploaded bottom row first, so the image's top (t = 0) is v = 1.
            uvs[i * 2] = st[i][0];
            uvs[i * 2 + 1] = 1f - st[i][1];
        }
        JGLObj obj = new JGLObj();
        obj.setMode(JGLObj.QUADS);
        obj.setVertices(verts);
        obj.setTextures(uvs);
        obj.setIndices(new int[]{0, 1, 2, 3});
        obj.setTextureID(textureId);
        // No depth test, so no depth write: everything in the scene draws over it.
        obj.setOnTop(true);
        return obj;
    }
}
