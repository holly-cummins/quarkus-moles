package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CapacityTest {

    private static final long GB = 1L << 30;

    @Test
    void memoryLimitsTheCount() {
        // Half of 16 GB, at 150 MB each
        assertEquals(8 * GB / Capacity.JVM_MOLE_BYTES, Capacity.manyMoles(16 * GB, false, 1920, 1080, 16 / 9.0));
    }

    @Test
    void nativeMolesAreLighter() {
        assertTrue(Capacity.manyMoles(16 * GB, true, 1920, 1080, 16 / 9.0)
                > Capacity.manyMoles(16 * GB, false, 1920, 1080, 16 / 9.0));
    }

    @Test
    void windowsDontGetTooSmall() {
        // Plenty of memory, but 48 pixel wide tiles on a 1920x1080 screen is 40 x 40
        assertEquals(1600, Capacity.manyMoles(1024 * GB, true, 1920, 1080, 16 / 9.0));
    }

    @Test
    void unknownMemoryGetsAModestCount() {
        assertEquals(100, Capacity.manyMoles(0, false, 1920, 1080, 16 / 9.0));
    }

    @Test
    void neverFewerThanAHandful() {
        assertEquals(Capacity.MIN_COUNT, Capacity.manyMoles(GB / 4, false, 1920, 1080, 16 / 9.0));
    }
}
