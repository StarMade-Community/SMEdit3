package smc.smedit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class HeapSettingTest {

    @Test
    void readsTheLastMaxHeap() {
        assertEquals(8L << 30, HeapSetting.maxHeap(List.of("-Xmx512m", "-Xms1g", "-Xmx8g")));
        assertEquals(8L << 30, HeapSetting.maxHeap(List.of("-Xmx8192M")));
        assertEquals(1024, HeapSetting.maxHeap(List.of("-Xmx1024")));
        assertEquals(-1, HeapSetting.maxHeap(List.of("-Xms1g")));
    }

    @Test
    void replacesOnlyTheHeap() {
        assertEquals(List.of("-Dx=y", "--enable-native-access=ALL-UNNAMED", "-Xmx12g", "-Dsmedit.heap.applied=true"),
                HeapSetting.restartArgs(List.of("-Xmx8g", "-Dx=y", "--enable-native-access=ALL-UNNAMED"), 12));
    }

    @Test
    void keepsSavedValuesWithinTheLimits() {
        assertEquals(12, HeapSetting.parse(" 12 ", 8));
        assertEquals(HeapSetting.MIN, HeapSetting.parse("0", 8));
        assertEquals(HeapSetting.max(), HeapSetting.parse("99999", 8));
        assertEquals(8, HeapSetting.parse(null, 8));
        assertEquals(8, HeapSetting.parse("lots", 8));
    }
}
