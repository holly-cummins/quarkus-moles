package org.acme.controller;

import com.sun.management.OperatingSystemMXBean;
import java.lang.management.ManagementFactory;

/**
 * How many moles this machine can take. Every mole is a process with a window, so memory is what runs out first.
 */
public final class Capacity {

    /**
     * Roughly what a mole costs when it hasn't been measured on this machine (see {@link Footprint}): about 140 MB
     * for a JVM mole on Linux, and a guess for a native one. A measurement wins; an AWT mole costs a Mac much more
     * than these, mostly in GPU memory.
     */
    static final long JVM_MOLE_BYTES = 150L << 20;
    static final long NATIVE_MOLE_BYTES = 50L << 20;
    /** The share of the machine's memory the moles may use, leaving the rest for the desktop and everything else. */
    static final double MEMORY_SHARE = 0.4;
    /** Narrower than this, a window may not be allowed, and the picture is no better for it. */
    static final int MIN_TILE_WIDTH = 48;
    static final int MIN_COUNT = 4;
    /**
     * The most moles the default will ever pick, whatever the memory. 1024 FFM moles on a Mac lost 68 of them, with
     * no error and plenty of memory left, while 529 ran cleanly; ask for more with {@code -n}.
     */
    static final int MAX_DEFAULT_COUNT = 800;
    /** How many moles to start when the machine's memory is unknown. */
    static final int UNKNOWN_MEMORY_COUNT = 100;

    private Capacity() {
    }

    /** The physical memory of the machine, or 0 if we can't tell. */
    static long physicalMemory() {
        try {
            if (ManagementFactory.getOperatingSystemMXBean() instanceof OperatingSystemMXBean os) {
                return os.getTotalMemorySize();
            }
        } catch (RuntimeException | LinkageError e) {
            // Not a JVM that tells us
        }
        return 0;
    }

    /** What a mole costs when it hasn't been measured: a JVM one (Leyden too) or a native one. */
    static long estimatedMoleBytes(MoleLauncher.Mode mode) {
        return mode == MoleLauncher.Mode.NATIVE ? NATIVE_MOLE_BYTES : JVM_MOLE_BYTES;
    }

    /**
     * @param memory the machine's memory in bytes, or 0 if unknown (which gets a modest count)
     * @param moleBytes what each mole costs, measured or estimated
     */
    public static int manyMoles(long memory, long moleBytes, int screenWidth, int screenHeight, double aspectRatio) {
        int byMemory = memory <= 0 ? UNKNOWN_MEMORY_COUNT
                : (int) Math.min(Integer.MAX_VALUE, (long) (memory * MEMORY_SHARE / moleBytes));
        int columns = Math.max(1, screenWidth / MIN_TILE_WIDTH);
        int rows = Math.max(1, (int) (screenHeight / (MIN_TILE_WIDTH / aspectRatio)));
        return Math.max(MIN_COUNT, Math.min(MAX_DEFAULT_COUNT, Math.min(byMemory, columns * rows)));
    }
}
