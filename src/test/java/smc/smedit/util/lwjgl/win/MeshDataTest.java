package smc.smedit.util.lwjgl.win;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

/** GL_QUADS and glPolygonMode(GL_LINE) are emulated on the CPU for both backends. */
class MeshDataTest {

    @Test
    void quadsBecomeTrianglePairs() {
        assertArrayEquals(new int[]{0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7},
                MeshData.triangles(new int[]{0, 1, 2, 3, 4, 5, 6, 7}, 4));
    }

    @Test
    void wireframeQuadIsItsOutlineNotTheDiagonal() {
        assertArrayEquals(new int[]{0, 1, 1, 2, 2, 3, 3, 0}, MeshData.edges(new int[]{0, 1, 2, 3}, 4));
    }

    @Test
    void wireframeTriangleClosesTheLoop() {
        assertArrayEquals(new int[]{4, 5, 5, 6, 6, 4}, MeshData.edges(new int[]{4, 5, 6}, 3));
    }
}
