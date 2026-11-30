package org.acme.controller;

import java.lang.management.ManagementFactory;

/**
 * How many moles this machine can take. Every mole is a process with a window, so memory is what runs out first.
 */
public final class Capacity {

    /** Roughly what a mole costs, measured on a JVM mole (about 140 MB) and guessed for a native one. */
    static final long JVM_MOLE_BYTES = 150L << 20;
    static final long NATIVE_MOLE_BYTES = 50L << 20;
    /** The share of the machine's memory the moles may use, leaving the rest for the desktop and everything else. */
    static final double MEMORY_SHARE = 0.5;
    /** Narrower than this, a window may not be allowed, and the picture is no better for it. */
    static final int MIN_TILE_WIDTH = 48;
    static final int MIN_COUNT = 4;
    /**
     * The most moles the default will ever pick, whatever the memory. 506 native moles repainting at once is enough to
     * crash an Apple GPU driver; ask for more with {@code -n}.
     */
    static final int MAX_DEFAULT_COUNT = 100;

    private Capacity() {
    }

    /** The physical memory of the machine, or 0 if we can't tell. */
    static long physicalMemory() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
                return os.getTotalMemorySize();
            }
        } catch (RuntimeException | LinkageError e) {
            // Not a JVM that tells us
        }
        return 0;
    }

    /**
     * @param memory the machine's memory in bytes, or 0 if unknown (which gets a modest count)
     * @param native whether the moles are native executables, which are lighter
     */
    public static int manyMoles(long memory, boolean nativeMoles, int screenWidth, int screenHeight, double aspectRatio) {
        int byMemory = memory <= 0 ? 100
                : (int) (memory * MEMORY_SHARE / (nativeMoles ? NATIVE_MOLE_BYTES : JVM_MOLE_BYTES));
        int columns = Math.max(1, screenWidth / MIN_TILE_WIDTH);
        int rows = Math.max(1, (int) (screenHeight / (MIN_TILE_WIDTH / aspectRatio)));
        return Math.max(MIN_COUNT, Math.min(MAX_DEFAULT_COUNT, Math.min(byMemory, columns * rows)));
    }
}
