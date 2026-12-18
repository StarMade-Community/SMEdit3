package smc.smedit.ui.lwjgl;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;

import smc.smedit.util.jgl.obj.tri.JGLObj;

/** A blank object's grid meshes to nothing; building that mesh must not throw. */
class EmptyGridMeshTest {

    @Test
    void emptyMeshBuffersAreAccepted() {
        JGLObj obj = new JGLObj();
        assertDoesNotThrow(() -> {
            obj.setVertices(new ArrayList<>());
            obj.setTextures(new ArrayList<>());
            obj.setColors(new ArrayList<>());
            obj.setNormals(new ArrayList<>());
        });
    }
}
