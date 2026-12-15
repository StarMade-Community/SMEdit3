package smc.smedit.ui.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.event.InputEvent;
import java.util.Properties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SnappingTest {

    @AfterEach
    void restoreDefaults() {
        Snapping.set(Snapping.DEFAULT_ROTATE, Snapping.DEFAULT_ROTATE_FINE, Snapping.DEFAULT_MOVE_FINE);
    }

    @Test
    void modifiersPickTheMode() {
        assertEquals(Snapping.Mode.NORMAL, Snapping.mode(InputEvent.BUTTON1_MASK));
        assertEquals(Snapping.Mode.FINE, Snapping.mode(InputEvent.SHIFT_MASK | InputEvent.BUTTON1_MASK));
        assertEquals(Snapping.Mode.FREE, Snapping.mode(InputEvent.CTRL_MASK));
        assertEquals(Snapping.Mode.FREE, Snapping.mode(InputEvent.CTRL_MASK | InputEvent.SHIFT_MASK));
        assertEquals(Snapping.Mode.FINE, Snapping.mode(InputEvent.SHIFT_DOWN_MASK));
    }

    @Test
    void stepsPerMode() {
        assertEquals(15, Snapping.rotateStep(Snapping.Mode.NORMAL));
        assertEquals(1, Snapping.rotateStep(Snapping.Mode.FINE));
        assertEquals(0, Snapping.rotateStep(Snapping.Mode.FREE));
        assertEquals(1, Snapping.moveStep(Snapping.Mode.NORMAL));
        assertEquals(0.25, Snapping.moveStep(Snapping.Mode.FINE));
        assertEquals(0, Snapping.moveStep(Snapping.Mode.FREE));
    }

    @Test
    void snapRounds() {
        assertEquals(30, Snapping.snap(37, 15));
        assertEquals(45, Snapping.snap(38, 15));
        assertEquals(1.25, Snapping.snap(1.3, 0.25), 1e-9);
        assertEquals(1.3, Snapping.snap(1.3, 0), 1e-9);
    }

    @Test
    void persistsAndClamps() {
        Snapping.set(22.5, 0.5, 0.5);
        Properties p = new Properties();
        Snapping.store(p);
        Snapping.set(15, 1, 0.25);
        Snapping.load(p);
        assertEquals(22.5, Snapping.getRotate());
        assertEquals(0.5, Snapping.getRotateFine());
        assertEquals(0.5, Snapping.getMoveFine());

        p.setProperty(Snapping.PROP_ROTATE, "garbage");
        p.setProperty(Snapping.PROP_MOVE_FINE, "-3");
        Snapping.load(p);
        assertEquals(Snapping.DEFAULT_ROTATE, Snapping.getRotate());
        assertEquals(0.05, Snapping.getMoveFine());
    }
}
