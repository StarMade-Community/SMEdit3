package smc.smedit.plugins.ship.imp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import smc.smedit.vecmath.ext.Hull3f;

class OBJLogicTest {

    private static Hull3f read(File tmp, String obj) throws Exception {
        File f = new File(tmp, "m.obj");
        Files.writeString(f.toPath(), obj);
        return OBJLogic.readFile(f.getAbsolutePath());
    }

    @Test
    void facesUsingAMalformedVertexAreDropped(@TempDir File tmp) throws Exception {
        Hull3f hull = read(tmp, "v 0 0 0\nv 1 0 0\nv 0 1 0\nv 1 2\nv 0 0 1\n"
                + "f 1 2 3\n"      // fine
                + "f 1 2 4\n"      // vertex 4 is malformed
                + "f 1 2 5\n");    // indices after the bad line still line up
        assertEquals(2, hull.getTriangles().size());
    }

    @Test
    void aFaceWithAnOutOfRangeVertexIsSkippedWhole(@TempDir File tmp) throws Exception {
        Hull3f hull = read(tmp, "v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\n"
                + "f 1 2 999 4\n"  // would otherwise fan into triangle 1-2-4
                + "f 1 2 3 4\n");
        assertEquals(2, hull.getTriangles().size());
    }
}
