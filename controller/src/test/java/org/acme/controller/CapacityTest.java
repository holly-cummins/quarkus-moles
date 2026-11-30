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
        // Plenty of memory, but 48 pixel wide tiles on a 1920x1080 screen is 40 x 40
        assertEquals(Capacity.MAX_DEFAULT_COUNT, Capacity.manyMoles(1024 * GB, Capacity.NATIVE_MOLE_BYTES, 1920, 1080, 16 / 9.0));
        assertEquals(16, Capacity.manyMoles(1024 * GB, Capacity.NATIVE_MOLE_BYTES, 192, 108, 16 / 9.0));
    }

    @Test
    void theDefaultIsCapped() {
        assertEquals(Capacity.MAX_DEFAULT_COUNT, Capacity.manyMoles(64 * GB, Capacity.NATIVE_MOLE_BYTES, 3840, 2160, 16 / 9.0));
    }

    @Test
    void unknownMemoryGetsAModestCount() {
        assertEquals(100, Capacity.manyMoles(0, Capacity.JVM_MOLE_BYTES, 1920, 1080, 16 / 9.0));
    }

    @Test
    void neverFewerThanAHandful() {
        assertEquals(Capacity.MIN_COUNT, Capacity.manyMoles(GB / 4, Capacity.JVM_MOLE_BYTES, 1920, 1080, 16 / 9.0));
    }

    @Test
    void aMeasuredFootprintIsUsed(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path executable = java.nio.file.Files.writeString(dir.resolve("mole-runner"), "");
        java.nio.file.Path footprint = java.nio.file.Files.writeString(dir.resolve("mole-footprint.properties"),
                "bytes-per-mole=314572800\n");
        java.nio.file.Files.setLastModifiedTime(executable, java.nio.file.attribute.FileTime.fromMillis(1000));
        assertEquals(300L << 20, Capacity.measuredNativeMoleBytes(footprint, executable).getAsLong());
    }

    @Test
    void aFootprintOlderThanTheMoleIsIgnored(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path footprint = java.nio.file.Files.writeString(dir.resolve("mole-footprint.properties"),
                "bytes-per-mole=314572800\n");
        java.nio.file.Path executable = java.nio.file.Files.writeString(dir.resolve("mole-runner"), "");
        java.nio.file.Files.setLastModifiedTime(footprint, java.nio.file.attribute.FileTime.fromMillis(1000));
        assertTrue(Capacity.measuredNativeMoleBytes(footprint, executable).isEmpty());
        assertTrue(Capacity.measuredNativeMoleBytes(dir.resolve("missing"), executable).isEmpty());
    }

    @Test
    void aHeavierMoleMeansFewerMoles() {
        // A Mac's measured 300 MB per native mole, on 36 GB: 40% of it is about 49 moles
        assertEquals(49, Capacity.manyMoles(36 * GB, 300L << 20, 3840, 2160, 16 / 9.0));
    }
}
