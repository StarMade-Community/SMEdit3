package smc.smedit.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

class RLEBooleanArrayTest {

    @Test
    void gapBetweenRunsReadsAsUnset() {
        RLEBooleanArray a = new RLEBooleanArray();
        a.set(0, true);
        a.set(5, true);
        assertTrue(a.get(0));
        assertFalse(a.get(3), "a gap between the first and last run is not set");
        assertTrue(a.get(5));
    }

    @Test
    void matchesASetUnderRandomEdits() {
        Random r = new Random(42);
        for (int round = 0; round < 50; round++) {
            RLEBooleanArray a = new RLEBooleanArray();
            TreeSet<Integer> want = new TreeSet<>();
            for (int op = 0; op < 300; op++) {
                int i = r.nextInt(120) - 20;
                boolean v = r.nextInt(3) != 0;
                a.set(i, v);
                if (v) {
                    want.add(i);
                } else {
                    want.remove(i);
                }
                for (int k = -25; k < 105; k++) {
                    assertEquals(want.contains(k), a.get(k), "round " + round + " op " + op + " index " + k);
                }
            }
            List<Integer> got = new ArrayList<>();
            a.forEach(got::add);
            assertEquals(new ArrayList<>(want), got);
        }
    }
}
