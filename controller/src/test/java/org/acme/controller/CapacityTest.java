package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CapacityTest {

    private static final long GB = 1L << 30;

    @Test
    void memoryLimitsTheCount() {
        // 40% of 16 GB, at 150 MB each
        assertEquals((long) (16 * GB * Capacity.MEMORY_SHARE / Capacity.JVM_MOLE_BYTES), Capacity.manyMoles(16 * GB, Capacity.JVM_MOLE_BYTES, 1920, 1080, 16 / 9.0));
    }

    @Test
    void nativeMolesAreLighter() {
        assertTrue(Capacity.manyMoles(16 * GB, Capacity.NATIVE_MOLE_BYTES, 1920, 1080, 16 / 9.0)
                > Capacity.manyMoles(16 * GB, Capacity.JVM_MOLE_BYTES, 1920, 1080, 16 / 9.0));
    }

    @Test
    void windowsDontGetTooSmall() {
        // Plenty of memory, but 48 pixel wide tiles on a 1280x720 screen is 26 x 26
        assertEquals(676, Capacity.manyMoles(1024 * GB, Capacity.NATIVE_MOLE_BYTES, 1280, 720, 16 / 9.0));
        assertEquals(16, Capacity.manyMoles(1024 * GB, Capacity.NATIVE_MOLE_BYTES, 192, 108, 16 / 9.0));
    }

    @Test
    void neverMoreThanTheCeiling() {
        // A Mac's 10 MB FFM mole, on 52 GB: memory allows over 2000, and 1600 fit, but the ceiling is 800
        assertEquals(Capacity.MAX_DEFAULT_COUNT, Capacity.manyMoles(52 * GB, 10L << 20, 1920, 1080, 16 / 9.0));
    }

    @Test
    void lightMolesAreLimitedByMemory() {
        // A 50 MB mole on 52 GB: 40% of it is about 426 moles, under the ceiling
        assertEquals(425, Capacity.manyMoles(52 * GB, 50L << 20, 1920, 1080, 16 / 9.0));
        // Its 206 MB AWT mole: about 100
        assertEquals(103, Capacity.manyMoles(52 * GB, 206L << 20, 1920, 1080, 16 / 9.0));
    }

    @Test
    void unknownMemoryGetsAModestCount() {
        assertEquals(Capacity.UNKNOWN_MEMORY_COUNT, Capacity.manyMoles(0, Capacity.JVM_MOLE_BYTES, 1920, 1080, 16 / 9.0));
    }

    @Test
    void neverFewerThanAHandful() {
        assertEquals(Capacity.MIN_COUNT, Capacity.manyMoles(GB / 4, Capacity.JVM_MOLE_BYTES, 1920, 1080, 16 / 9.0));
    }

    @Test
    void unmeasuredMolesGetTheEstimateForTheirMode() {
        assertEquals(Capacity.NATIVE_MOLE_BYTES, Capacity.estimatedMoleBytes(MoleLauncher.Mode.NATIVE));
        assertEquals(Capacity.JVM_MOLE_BYTES, Capacity.estimatedMoleBytes(MoleLauncher.Mode.JVM));
        assertEquals(Capacity.JVM_MOLE_BYTES, Capacity.estimatedMoleBytes(MoleLauncher.Mode.LEYDEN));
    }

    @Test
    void aHeavierMoleMeansFewerMoles() {
        // A Mac's measured 300 MB per native mole, on 36 GB: 40% of it is about 49 moles
        assertEquals(49, Capacity.manyMoles(36 * GB, 300L << 20, 3840, 2160, 16 / 9.0));
    }
}
