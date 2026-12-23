package smc.smedit.plugins.ship.imp;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.util.Locale;

import smc.smedit.util.jgl.logic.imp.DAELogic;
import smc.smedit.util.jgl.obj.JGLGroup;
import smc.smedit.util.jgl.obj.JGLNode;
import smc.smedit.util.jgl.obj.tri.JGLObj;
import smc.smedit.vecmath.Color3f;
import smc.smedit.vecmath.Point3f;
import smc.smedit.vecmath.ext.Hull3f;
import smc.smedit.vecmath.ext.Triangle3f;

/** Reads the 3D model files the importers take. */
final class ModelReader {

    private ModelReader() {
    }

    /** Parses a mesh file (by extension) into a triangle hull. */
    static Hull3f readHull(File file) throws IOException {
        String lowerName = file.getName().toLowerCase(Locale.ROOT);
        if (lowerName.endsWith(".obj")) {
            return OBJLogic.readFile(file.getPath());
        }
        if (lowerName.endsWith(".wrl") || lowerName.endsWith(".vrml")) {
            return VRMLLogic.readHull(file);
        }
        if (lowerName.endsWith(".dae")) {
            try (FileInputStream fis = new FileInputStream(file)) {
                return daeToHull(DAELogic.readDAE(fis));
            }
        }
        throw new IllegalArgumentException("Unsupported model format: " + file.getName()
                + " (expected .obj, .wrl, .vrml or .dae)");
    }

    // ---- COLLADA (.dae) mesh -> Hull3f -------------------------------------

    private static Hull3f daeToHull(JGLNode node) {
        Hull3f hull = new Hull3f();
        collectTriangles(node, hull);
        return hull;
    }

    private static void collectTriangles(JGLNode node, Hull3f hull) {
        if (node instanceof JGLGroup) {
            for (JGLNode child : ((JGLGroup) node).getChildren()) {
                collectTriangles(child, hull);
            }
        } else if (node instanceof JGLObj) {
            addObjTriangles((JGLObj) node, hull);
        }
    }

    private static void addObjTriangles(JGLObj obj, Hull3f hull) {
        FloatBuffer vb = obj.getVertexBuffer();
        if (vb == null || obj.getMode() != JGLObj.TRIANGLES) {
            return;
        }
        FloatBuffer cb = obj.getColorBuffer();
        int vertLimit = vb.limit();
        int faceCount = obj.getIndices();
        ShortBuffer sib = obj.getIndexShortBuffer();
        IntBuffer iib = obj.getIndexIntBuffer();
        for (int f = 0; f < faceCount; f++) {
            int i0, i1, i2;
            if (sib != null) {
                i0 = Short.toUnsignedInt(sib.get(f * 3));
                i1 = Short.toUnsignedInt(sib.get(f * 3 + 1));
                i2 = Short.toUnsignedInt(sib.get(f * 3 + 2));
            } else if (iib != null) {
                i0 = iib.get(f * 3);
                i1 = iib.get(f * 3 + 1);
                i2 = iib.get(f * 3 + 2);
            } else {
                return;
            }
            if (i0 * 3 + 2 >= vertLimit || i1 * 3 + 2 >= vertLimit || i2 * 3 + 2 >= vertLimit) {
                continue;
            }
            Triangle3f tri = new Triangle3f(vertex(vb, i0), vertex(vb, i1), vertex(vb, i2));
            Color3f color = averageColor(cb, i0, i1, i2);
            if (color != null) {
                tri.setColor(color);
            }
            hull.getTriangles().add(tri);
        }
    }

    private static Point3f vertex(FloatBuffer vb, int i) {
        return new Point3f(vb.get(i * 3), vb.get(i * 3 + 1), vb.get(i * 3 + 2));
    }

    private static Color3f averageColor(FloatBuffer cb, int i0, int i1, int i2) {
        if (cb == null) {
            return null;
        }
        int limit = cb.limit();
        if (i0 * 4 + 2 >= limit || i1 * 4 + 2 >= limit || i2 * 4 + 2 >= limit) {
            return null;
        }
        float r = (cb.get(i0 * 4) + cb.get(i1 * 4) + cb.get(i2 * 4)) / 3f;
        float g = (cb.get(i0 * 4 + 1) + cb.get(i1 * 4 + 1) + cb.get(i2 * 4 + 1)) / 3f;
        float b = (cb.get(i0 * 4 + 2) + cb.get(i1 * 4 + 2) + cb.get(i2 * 4 + 2)) / 3f;
        return new Color3f(r, g, b);
    }
}
