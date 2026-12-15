package smc.smedit.util.lwjgl.win;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Color3f;
import smc.smedit.vecmath.Color4f;

/**
 * A {@link JGLObj} flattened into what both backends draw: one interleaved
 * vertex layout ({@code pos3 uv2 rgba4}), 32-bit indices, and the draw state the
 * old fixed-function handler derived from the object's flags. GL_QUADS become
 * triangle pairs and wireframe ({@code glPolygonMode(GL_LINE)}) becomes a line
 * list of the polygon edges, so neither backend needs those legacy features.
 */
public final class MeshData {

    /** Floats per vertex: position(3) + uv(2) + colour(4). */
    public static final int STRIDE = 9;

    public final FloatBuffer vertices;
    public final IntBuffer indices;
    public final int indexCount;
    public final boolean lines;

    private MeshData(FloatBuffer vertices, IntBuffer indices, boolean lines) {
        this.vertices = vertices;
        this.indices = indices;
        this.indexCount = indices.limit();
        this.lines = lines;
    }

    // ---- per-draw state (cheap, read every frame) ----

    /** Texture id to bind; 0 means a plain white texel. */
    public static int textureId(JGLObj o) {
        return o.isTextured() ? o.getTextureID() : 0;
    }

    /** Alpha-blend this draw (glass pass, or a vertex-coloured mesh with alpha). */
    public static boolean blend(JGLObj o) {
        return o.isTextured() ? o.isTransparent() : (o.getColorBuffer() != null && o.isAnyAlpha());
    }

    /** On-top meshes (the move gizmo) skip the depth test. */
    public static boolean depthTest(JGLObj o) {
        return !o.isOnTop();
    }

    /** The constant colour multiplied in (what glColor was for the draw). */
    public static float[] tint(JGLObj o) {
        if (o.isTextured()) {
            Color4f c = o.getTextureColor();
            return c == null ? new float[]{1, 1, 1, 1} : new float[]{c.x, c.y, c.z, c.w};
        }
        Color3f w = o.getWireColor();
        if (o.getColorBuffer() == null && o.isWireframe() && w != null) {
            return new float[]{w.x, w.y, w.z, 1};
        }
        return new float[]{1, 1, 1, 1};
    }

    // ---- geometry ----

    /** Flattens the object's buffers, or returns null if it has nothing to draw. */
    public static MeshData of(JGLObj o) {
        FloatBuffer vb = o.getVertexBuffer();
        ShortBuffer sb = o.getIndexShortBuffer();
        IntBuffer ib = o.getIndexIntBuffer();
        if (vb == null || (sb == null && ib == null)) {
            return null;
        }
        int n = ib != null ? ib.limit() : sb.limit();
        int[] src = new int[n];
        for (int i = 0; i < n; i++) {
            src[i] = ib != null ? ib.get(i) : (sb.get(i) & 0xFFFF);
        }
        int per = o.getMode() == JGLObj.TRIANGLES ? 3 : o.getMode() == JGLObj.QUADS ? 4 : 2;
        boolean lines = o.isWireframe() || o.getMode() == JGLObj.LINES;
        int[] idx = lines ? edges(src, per) : triangles(src, per);
        if (idx.length == 0) {
            return null;
        }

        int verts = vb.limit() / 3;
        boolean textured = o.isTextured();
        FloatBuffer tb = textured ? o.getTexturesBuffer() : null;
        // A textured mesh may carry colours too: block meshes bake ambient occlusion into them.
        FloatBuffer cb = o.getColorBuffer();
        FloatBuffer out = ByteBuffer.allocateDirect(verts * STRIDE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int v = 0; v < verts; v++) {
            out.put(vb.get(v * 3)).put(vb.get(v * 3 + 1)).put(vb.get(v * 3 + 2));
            if (tb != null && v * 2 + 1 < tb.limit()) {
                out.put(tb.get(v * 2)).put(tb.get(v * 2 + 1));
            } else {
                out.put(0).put(0);
            }
            if (cb != null && v * 4 + 3 < cb.limit()) {
                out.put(cb.get(v * 4)).put(cb.get(v * 4 + 1)).put(cb.get(v * 4 + 2)).put(cb.get(v * 4 + 3));
            } else {
                out.put(1).put(1).put(1).put(1);
            }
        }
        IntBuffer outIdx = ByteBuffer.allocateDirect(idx.length * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
        for (int i : idx) {
            // Drop out-of-range indices rather than letting the GPU read past the buffer.
            outIdx.put(i < verts ? i : 0);
        }
        return new MeshData(out.flip(), outIdx.flip(), lines);
    }

    static int[] triangles(int[] src, int per) {
        if (per != 4) {
            return src;
        }
        int quads = src.length / 4;
        int[] out = new int[quads * 6];
        for (int q = 0; q < quads; q++) {
            int a = src[q * 4], b = src[q * 4 + 1], c = src[q * 4 + 2], d = src[q * 4 + 3];
            System.arraycopy(new int[]{a, b, c, a, c, d}, 0, out, q * 6, 6);
        }
        return out;
    }

    /** Polygon outlines as a line list (per == 2 is already a line list). */
    static int[] edges(int[] src, int per) {
        if (per == 2) {
            return src;
        }
        int polys = src.length / per;
        int[] out = new int[polys * per * 2];
        int k = 0;
        for (int p = 0; p < polys; p++) {
            for (int e = 0; e < per; e++) {
                out[k++] = src[p * per + e];
                out[k++] = src[p * per + (e + 1) % per];
            }
        }
        return out;
    }

    /**
     * Per-device cache of uploaded meshes, keyed by object identity and re-uploaded
     * when the object's buffers are swapped, edited in place ({@link JGLObj#touch}),
     * or its draw mode changes. Entries not drawn for a while are released, so
     * meshes of removed objects don't leak GPU memory.
     */
    public static final class Cache<H> {

        private static final int EVICT_AFTER_FRAMES = 120;

        private static final class Entry<H> {
            Object[] refs;
            H handle;
            long lastUsed;
        }

        private final Map<JGLObj, Entry<H>> mEntries = new IdentityHashMap<>();
        private final Function<MeshData, H> mUpload;
        private final Consumer<H> mFree;
        private long mFrame;

        public Cache(Function<MeshData, H> upload, Consumer<H> free) {
            mUpload = upload;
            mFree = free;
        }

        /** The uploaded mesh for {@code o} (uploading it if stale), or null if empty. */
        public H get(JGLObj o) {
            Object[] refs = {o.getVertexBuffer(), o.getTexturesBuffer(), o.getColorBuffer(),
                o.getIndexShortBuffer(), o.getIndexIntBuffer(), o.getRevision(),
                o.isWireframe(), o.getMode(), o.isTextured()};
            Entry<H> e = mEntries.get(o);
            if (e == null || !same(e.refs, refs)) {
                if (e != null && e.handle != null) {
                    mFree.accept(e.handle);
                }
                e = new Entry<>();
                e.refs = refs;
                MeshData data = MeshData.of(o);
                e.handle = data == null ? null : mUpload.apply(data);
                mEntries.put(o, e);
            }
            e.lastUsed = mFrame;
            return e.handle;
        }

        /** Call once per frame: releases meshes that haven't been drawn recently. */
        public void endFrame() {
            mFrame++;
            for (Iterator<Entry<H>> it = mEntries.values().iterator(); it.hasNext();) {
                Entry<H> e = it.next();
                if (mFrame - e.lastUsed > EVICT_AFTER_FRAMES) {
                    if (e.handle != null) {
                        mFree.accept(e.handle);
                    }
                    it.remove();
                }
            }
        }

        public void clear() {
            for (Entry<H> e : mEntries.values()) {
                if (e.handle != null) {
                    mFree.accept(e.handle);
                }
            }
            mEntries.clear();
        }

        private static boolean same(Object[] a, Object[] b) {
            for (int i = 0; i < a.length; i++) {
                // Buffers by identity (FloatBuffer.equals compares contents);
                // the boxed revision/flags by value.
                if (a[i] != b[i] && (a[i] == null || a[i] instanceof Buffer || !a[i].equals(b[i]))) {
                    return false;
                }
            }
            return true;
        }
    }
}
