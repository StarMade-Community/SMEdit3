package smc.smedit.util.lwjgl.win;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

/** The clip planes follow the scene's size, so a large entity is not cut off. */
class ClipRangeTest {

    private static final float NEAR = 0.1f;
    private static final float FAR = 450f;

    /** A camera {@code distance} back along +Z, looking at the origin. */
    private static Matrix4f lookingAtOriginFrom(float distance) {
        return new Matrix4f().lookAt(0, 0, distance, 0, 0, 0, 0, 1, 0);
    }

    @Test
    void defaultsWithoutBounds() {
        assertArrayEquals(new float[]{NEAR, FAR}, DrawLogic.clipRange(lookingAtOriginFrom(10), null, NEAR, FAR));
    }

    @Test
    void smallSceneKeepsTheDefaultFarPlane() {
        float[] clip = DrawLogic.clipRange(lookingAtOriginFrom(40), new float[]{0, 0, 0, 30}, NEAR, FAR);
        assertEquals(FAR, clip[1]);
        assertTrue(clip[0] < 10f, "near plane stays in front of the content");
    }

    @Test
    void largeSceneIsFullyInsideTheClipRange() {
        float radius = 1500f;
        float distance = 4000f;
        float[] clip = DrawLogic.clipRange(lookingAtOriginFrom(distance), new float[]{0, 0, 0, radius}, NEAR, FAR);
        assertTrue(clip[1] >= distance + radius, "far plane is behind the content");
        assertTrue(clip[0] <= distance - radius, "near plane is in front of the content");
        assertTrue(clip[0] > NEAR, "near plane moves out to keep depth precision");
    }

    @Test
    void cameraInsideTheContentKeepsTheDefaultNearPlane() {
        float[] clip = DrawLogic.clipRange(lookingAtOriginFrom(100), new float[]{0, 0, 0, 1500}, NEAR, FAR);
        assertEquals(NEAR, clip[0]);
        assertTrue(clip[1] >= 1600f);
    }
}
