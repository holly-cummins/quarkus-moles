package org.acme.controller;

import java.io.IOException;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.vertx.core.Vertx;

/**
 * How much memory a mole really costs this machine, for each toolkit and way of running it, measured and written to
 * {@code <module>/target/mole-footprint-<mode>.properties}, where {@link Capacity} reads it to decide how many moles the
 * machine can take.
 * <p>
 * A mole's own memory is the wrong measure. On Linux much of it is the executable and libraries, shared by every
 * mole; on macOS much of a window's cost is in the window server and the GPU, which the mole's own figures leave out
 * (an AWT mole costs a Mac ten times what an FFM one does, nearly all of it GPU memory). So this measures what the
 * controller cares about: how much less memory the system has available once a few more moles are up. It starts
 * {@value #MOLES} moles, waits for them all to paint, plays them molecam's colours for a few seconds, as a camera
 * would, and compares the system's available memory with what it was before, over {@value #ROUNDS} rounds, keeping the
 * median. Other programs using memory at the same time can skew it.
 */
final class Footprint {

    static final int MOLES = 8;
    static final int ROUNDS = 3;
    private static final int ATTEMPTS = 3;
    private static final long READY_TIMEOUT_SECONDS = 30;
    private static final long SETTLE_MILLIS = 2000;
    /** How long the moles paint before their memory is measured. */
    private static final long PAINTING_MILLIS = 3000;
    /** The colours change at most ten times a second, as {@link VideoFeed} sends them. */
    private static final long FRAME_MILLIS = 100;
    /** Time allowed for the moles to shut down at the end of a round. */
    private static final long SHUTDOWN_MILLIS = 2000;
    private static final long MILLIS_PER_SECOND = 1000;
    private static final double BYTES_PER_MB = 1024 * 1024.0;
    private static final long BYTES_PER_KB = 1024;
    /** Small borderless windows in a row along the top, like molecam's. */
    private static final int WINDOW_WIDTH = 80;
    private static final int WINDOW_HEIGHT = 45;
    private static final int WINDOW_GAP = 10;
    /** Available memory is read this many times, and the median taken. */
    private static final int MEMORY_READINGS = 3;
    private static final long MEMORY_READING_INTERVAL_MILLIS = 200;
    /** Colours go round the wheel in steps of 60 degrees, each a clearly different colour. */
    private static final int COLOUR_SECTORS = 6;
    private static final int FULL_CHANNEL = 255;

    private Footprint() {
    }

    /** Where the measurement for this toolkit and mode is kept. */
    static Path file(Toolkit toolkit, MoleLauncher.Mode mode) {
        return Path.of(toolkit.module(), "target", "mole-footprint-" + mode.name().toLowerCase(Locale.ROOT)
                + ".properties");
    }

    /** What the measurement is of: the build that makes a mole of this toolkit and mode. */
    static Path build(Toolkit toolkit, MoleLauncher.Mode mode) {
        return switch (mode) {
            case NATIVE -> toolkit.nativeExecutable();
            case LEYDEN -> MoleLauncher.AOT_CACHE;
            default -> toolkit.jar();
        };
    }

    /** Whether there is a build of this toolkit and mode to measure. */
    static boolean built(Toolkit toolkit, MoleLauncher.Mode mode) {
        return (mode != MoleLauncher.Mode.LEYDEN || toolkit == Toolkit.AWT) && Files.exists(build(toolkit, mode));
    }

    /** The measured cost of a mole of this toolkit and mode, if it has been measured since it was last built. */
    static OptionalLong measured(Toolkit toolkit, MoleLauncher.Mode mode) {
        return read(file(toolkit, mode), build(toolkit, mode));
    }

    /** The bytes per mole in the file, if it is newer than the build: a measurement older than it is of another build. */
    static OptionalLong read(Path footprint, Path build) {
        try {
            if (!Files.exists(footprint) || !Files.exists(build)
                    || Files.getLastModifiedTime(footprint).compareTo(Files.getLastModifiedTime(build)) < 0) {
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

    /** Why moles can't be measured here, or null if they can. */
    static String whyNot() {
        if (os() == Os.OTHER) {
            return "reading the system's available memory isn't supported on " + System.getProperty("os.name");
        }
        if (os() == Os.LINUX && System.getenv("DISPLAY") == null && System.getenv("WAYLAND_DISPLAY") == null) {
            return "there is no display (on a headless machine, use xvfb-run)";
        }
        return null;
    }

    /**
     * Measures a mole of this toolkit and mode, says how that went, and returns the result, or empty if it couldn't be
     * measured.
     */
    static OptionalLong measureAndReport(Vertx vertx, Toolkit toolkit, MoleLauncher.Mode mode)
            throws InterruptedException {
        String what = mode + " " + toolkit;
        System.out.printf("[mole-footprint] Measuring %s moles: %d rounds of %d, about %d s...%n", what, ROUNDS, MOLES,
                ROUNDS * (SETTLE_MILLIS + PAINTING_MILLIS + SHUTDOWN_MILLIS) / MILLIS_PER_SECOND);
        try {
            OptionalLong bytes = measure(vertx, toolkit, mode);
            if (bytes.isPresent()) {
                System.out.printf("[mole-footprint] A %s mole costs this machine about %.0f MB; written to %s%n", what,
                        bytes.getAsLong() / BYTES_PER_MB, file(toolkit, mode));
            } else {
                System.out.println("[mole-footprint] Other memory use drowned out the " + what
                        + " measurement; try again with less running.");
            }
            return bytes;
        } catch (IOException e) {
            System.out.println("[mole-footprint] Couldn't measure " + what + " moles: " + e.getMessage());
            return OptionalLong.empty();
        }
    }

    /**
     * Measures a mole of this toolkit and mode, writes the result, and returns it, or empty if other memory use drowned
     * it out.
     */
    static OptionalLong measure(Vertx vertx, Toolkit toolkit, MoleLauncher.Mode mode)
            throws IOException, InterruptedException {
        long[] perMole = new long[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            perMole[round] = measureRound(vertx, toolkit, mode);
        }
        Arrays.sort(perMole);
        long median = perMole[ROUNDS / 2];
        if (median <= 0) {
            return OptionalLong.empty();
        }
        Properties properties = new Properties();
        properties.setProperty("bytes-per-mole", Long.toString(median));
        properties.setProperty("rounds", Arrays.toString(perMole));
        properties.setProperty("moles-per-round", Integer.toString(MOLES));
        properties.setProperty("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        properties.setProperty("measured-at", Instant.now().toString());
        try (OutputStream out = Files.newOutputStream(file(toolkit, mode))) {
            properties.store(out, "How much less memory the system has for each " + mode + " " + toolkit
                    + " mole that is up; written by the controller's measure command");
        }
        return OptionalLong.of(median);
    }

    /**
     * One round, tried again if it fails: now and then a mole never says it has painted (the cause isn't known yet), and
     * one stuck mole shouldn't lose the whole measurement.
     */
    private static long measureRound(Vertx vertx, Toolkit toolkit, MoleLauncher.Mode mode)
            throws IOException, InterruptedException {
        for (int attempt = 1;; attempt++) {
            try {
                return measureOnce(vertx, toolkit, mode);
            } catch (IOException e) {
                if (attempt == ATTEMPTS) {
                    throw e;
                }
                System.out.println("[mole-footprint] " + e.getMessage() + "; trying that round again");
            }
        }
    }

    /**
     * Starts the moles, shows them molecam's colours as they would get from a camera, and returns how much less memory
     * is available per mole while they paint. Painting matters: on a Mac an AWT mole costs nearly twice as much once
     * it repaints as when it sits idle.
     */
    private static long measureOnce(Vertx vertx, Toolkit toolkit, MoleLauncher.Mode mode)
            throws IOException, InterruptedException {
        long before = availableMemory();
        Grid grid = new Grid(MOLES, 1, WINDOW_WIDTH, WINDOW_HEIGHT, 0, 0, WINDOW_GAP);
        VideoFeed feed = new VideoFeed(grid);
        int port;
        try {
            port = feed.listen(vertx, 0);
        } catch (ExecutionException e) {
            throw new IOException("couldn't serve the moles their colours: " + e.getCause().getMessage(), e);
        }
        List<MoleLauncher.Launched> moles = new ArrayList<>();
        Thread colours = null;
        try {
            MoleLauncher launcher = MoleLauncher.forMeasuring(toolkit, mode, port);
            feed.hold();
            for (Tile tile : grid.tiles()) {
                moles.add(launcher.launch(tile, false, false));
            }
            CompletableFuture.allOf(moles.stream().map(MoleLauncher.Launched::ready)
                    .toArray(CompletableFuture[]::new)).get(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (moles.stream().anyMatch(mole -> !mole.process().isAlive())) {
                throw new IOException("a mole exited before painting its window");
            }
            feed.release();
            colours = Thread.ofPlatform().daemon().name("mole-footprint-colours").start(() -> playColours(feed));
            Thread.sleep(PAINTING_MILLIS);
            return (before - availableMemory()) / MOLES;
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("the moles didn't all paint within " + READY_TIMEOUT_SECONDS + " s", e);
        } finally {
            if (colours != null) {
                colours.interrupt();
            }
            feed.stop();
            moles.forEach(mole -> mole.process().destroy());
            for (MoleLauncher.Launched mole : moles) {
                if (!mole.process().waitFor(5, TimeUnit.SECONDS)) {
                    mole.process().destroyForcibly();
                }
            }
            // Let the system take the memory back before the next round
            Thread.sleep(SETTLE_MILLIS);
        }
    }

    /**
     * Sends the moles a new frame at the camera's rate until interrupted: each mole a colour going round the colour
     * wheel, a little behind its neighbour, so every one changes by more than the feed's noise filter lets through.
     */
    private static void playColours(VideoFeed feed) {
        for (int frame = 0; !Thread.currentThread().isInterrupted(); frame++) {
            feed.frame(colourFrame(frame));
            try {
                Thread.sleep(FRAME_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** One frame of {@link #playColours}: a pixel per mole, blue, green, red. */
    static byte[] colourFrame(int frame) {
        byte[] pixels = new byte[MOLES * 3];
        for (int mole = 0; mole < MOLES; mole++) {
            // Six steps of 60 degrees round the wheel, each a clearly different colour
            int sector = (frame + mole) % COLOUR_SECTORS;
            int red = sector == 0 || sector == 1 || sector == 5 ? FULL_CHANNEL : 0;
            int green = sector >= 1 && sector <= 3 ? FULL_CHANNEL : 0;
            int blue = sector >= 3 && sector <= 5 ? FULL_CHANNEL : 0;
            pixels[mole * 3] = (byte) blue;
            pixels[mole * 3 + 1] = (byte) green;
            pixels[mole * 3 + 2] = (byte) red;
        }
        return pixels;
    }

    enum Os {
        LINUX,
        MACOS,
        OTHER
    }

    static Os os() {
        String name = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        return name.contains("linux") ? Os.LINUX : name.contains("mac") ? Os.MACOS : Os.OTHER;
    }

    /** The memory the system could give a new process without swapping, in bytes; the median of a few readings. */
    static long availableMemory() throws IOException, InterruptedException {
        long[] readings = new long[MEMORY_READINGS];
        for (int i = 0; i < readings.length; i++) {
            readings[i] = os() == Os.LINUX ? linuxAvailable(Files.readString(Path.of("/proc/meminfo")))
                    : macAvailable(run("vm_stat"));
            Thread.sleep(MEMORY_READING_INTERVAL_MILLIS);
        }
        Arrays.sort(readings);
        return readings[MEMORY_READINGS / 2];
    }

    /** MemAvailable, the kernel's own estimate. */
    static long linuxAvailable(String meminfo) {
        Matcher m = Pattern.compile("(?m)^MemAvailable:\\s+(\\d+) kB").matcher(meminfo);
        if (!m.find()) {
            throw new IllegalStateException("No MemAvailable in /proc/meminfo");
        }
        return Long.parseLong(m.group(1)) * BYTES_PER_KB;
    }

    /**
     * Free, inactive and speculative pages: roughly the memory macOS can hand out without compressing or swapping.
     * Only the change matters here, so it needn't match Activity Monitor exactly.
     */
    static long macAvailable(String vmStat) {
        Matcher size = Pattern.compile("page size of (\\d+) bytes").matcher(vmStat);
        if (!size.find()) {
            throw new IllegalStateException("No page size in vm_stat's output");
        }
        long pages = 0;
        for (String kind : List.of("free", "inactive", "speculative")) {
            Matcher m = Pattern.compile("(?m)^Pages " + kind + ":\\s+(\\d+)\\.").matcher(vmStat);
            if (m.find()) {
                pages += Long.parseLong(m.group(1));
            }
        }
        return pages * Long.parseLong(size.group(1));
    }

    private static String run(String... command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        process.waitFor();
        return output;
    }
}
