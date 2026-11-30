package org.acme.controller;

import java.io.IOException;
import java.io.Reader;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.OptionalLong;
import java.util.Properties;

/**
 * How many moles this machine can take. Every mole is a process with a window, so memory is what runs out first.
 */
public final class Capacity {

    /**
     * Roughly what a mole costs, measured on a JVM mole on Linux (about 140 MB) and guessed for a native one. A native
     * build measures the real cost of a native mole on the machine it's built on (see {@link #FOOTPRINT}), and that
     * wins; macOS costs much more per mole than Linux.
     */
    static final long JVM_MOLE_BYTES = 150L << 20;
    static final long NATIVE_MOLE_BYTES = 50L << 20;
    /** The share of the machine's memory the moles may use, leaving the rest for the desktop and everything else. */
    static final double MEMORY_SHARE = 0.4;
    /** Written by the native build: how much less memory the system has for each native mole that is up. */
    static final Path FOOTPRINT = Path.of("mole/target/mole-footprint.properties");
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
     * What a native mole costs, as measured by the native build, if that measurement is for the native mole that's
     * there now: a measurement older than the executable is for some other build.
     */
    static OptionalLong measuredNativeMoleBytes(Path footprint, Path executable) {
        try {
            if (!Files.exists(footprint) || !Files.exists(executable)
                    || Files.getLastModifiedTime(footprint).compareTo(Files.getLastModifiedTime(executable)) < 0) {
                return OptionalLong.empty();
            }
            Properties properties = new Properties();
            try (Reader in = Files.newBufferedReader(footprint)) {
                properties.load(in);
            }
            long bytes = Long.parseLong(properties.getProperty("bytes-per-mole", "0").strip());
            return bytes > 0 ? OptionalLong.of(bytes) : OptionalLong.empty();
        } catch (IOException | NumberFormatException e) {
            return OptionalLong.empty();
        }
    }

    /** What a mole costs this machine: measured for a native mole if the build did, otherwise the built-in estimate. */
    public static long moleBytes(boolean nativeMoles) {
        return nativeMoles ? measuredNativeMoleBytes(FOOTPRINT, MoleLauncher.NATIVE_EXECUTABLE).orElse(NATIVE_MOLE_BYTES)
                : JVM_MOLE_BYTES;
    }

    /**
     * @param memory the machine's memory in bytes, or 0 if unknown (which gets a modest count)
     * @param moleBytes what each mole costs, from {@link #moleBytes}
     */
    public static int manyMoles(long memory, long moleBytes, int screenWidth, int screenHeight, double aspectRatio) {
        int byMemory = memory <= 0 ? 100 : (int) Math.min(Integer.MAX_VALUE, (long) (memory * MEMORY_SHARE / moleBytes));
        int columns = Math.max(1, screenWidth / MIN_TILE_WIDTH);
        int rows = Math.max(1, (int) (screenHeight / (MIN_TILE_WIDTH / aspectRatio)));
        return Math.max(MIN_COUNT, Math.min(MAX_DEFAULT_COUNT, Math.min(byMemory, columns * rows)));
    }
}
