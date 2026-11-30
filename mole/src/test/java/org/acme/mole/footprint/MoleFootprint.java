package org.acme.mole.footprint;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Measures how much memory a native mole really costs this machine, and writes it to
 * {@code target/mole-footprint.properties}, where the controller reads it to decide how many moles the machine can take.
 * <p>
 * A mole's own memory is the wrong measure. On Linux most of it is the executable and libraries, shared by every mole;
 * on macOS much of a window's cost is in the window server and the GPU, which the mole's own figures leave out. So this
 * measures what the controller cares about: how much less memory the system has available once a few more moles are up.
 * It starts {@value #MOLES} moles, waits for them all to paint, and compares the system's available memory with what it
 * was before, over {@value #ROUNDS} rounds, keeping the median.
 * <p>
 * The native build runs it (see the {@code native-footprint} profile in pom.xml). It never fails the build: with no
 * display, no native mole, or an OS it can't read memory on, it says so and writes nothing, and the controller keeps
 * its built-in estimate. Other programs using memory during the build can skew it.
 */
public final class MoleFootprint {

    static final String FILE = "mole-footprint.properties";
    static final String READY = "mole-ready";
    private static final int MOLES = 8;
    private static final int ROUNDS = 3;
    private static final long READY_TIMEOUT_SECONDS = 20;
    private static final long SETTLE_MILLIS = 2000;

    private MoleFootprint() {
    }

    /** Arguments: the native mole executable, and the directory to write the results to. */
    public static void main(String[] args) throws Exception {
        Path executable = Path.of(args[0]);
        Path out = Path.of(args[1]).resolve(FILE);
        String skip = whyNot(executable);
        if (skip != null) {
            System.out.println("[mole-footprint] Not measuring how much memory a native mole uses: " + skip
                    + ". The controller will use its built-in estimate.");
            return;
        }
        long[] perMole = new long[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            perMole[round] = measure(executable);
            System.out.printf("[mole-footprint] Round %d: %.1f MB per mole%n", round + 1, perMole[round] / 1048576.0);
        }
        Arrays.sort(perMole);
        long median = perMole[ROUNDS / 2];
        if (median <= 0) {
            System.out.println("[mole-footprint] The measurements were drowned out by other memory use; not writing "
                    + out + ". Try again with less running.");
            return;
        }
        Properties properties = new Properties();
        properties.setProperty("bytes-per-mole", Long.toString(median));
        properties.setProperty("rounds", Arrays.toString(perMole));
        properties.setProperty("moles-per-round", Integer.toString(MOLES));
        properties.setProperty("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        properties.setProperty("measured-at", Instant.now().toString());
        try (OutputStream file = Files.newOutputStream(out)) {
            properties.store(file, "How much less memory the system has for each native mole that is up; "
                    + "written by MoleFootprint during the native build");
        }
        System.out.printf("[mole-footprint] A native mole costs this machine about %.0f MB; written to %s%n",
                median / 1048576.0, out);
    }

    /** Why the measurement can't run here, or null if it can. */
    static String whyNot(Path executable) {
        if (Boolean.getBoolean("mole.footprint.skip")) {
            return "mole.footprint.skip is set";
        }
        if (!Files.isExecutable(executable)) {
            return "there is no native mole at " + executable;
        }
        if (os() == Os.OTHER) {
            return "reading the system's available memory isn't supported on " + System.getProperty("os.name");
        }
        if (os() == Os.LINUX && System.getenv("DISPLAY") == null && System.getenv("WAYLAND_DISPLAY") == null) {
            return "there is no display (on a headless machine, build under xvfb-run)";
        }
        return null;
    }

    /** Starts the moles, and returns how much less memory is available per mole once they are all up. */
    private static long measure(Path executable) throws Exception {
        long before = availableMemory();
        List<Process> moles = new ArrayList<>();
        List<CompletableFuture<Void>> ready = new ArrayList<>();
        try {
            for (int i = 0; i < MOLES; i++) {
                // Small borderless windows in a row along the top, like molecam's
                Process mole = new ProcessBuilder(executable.toString(), "-Dmole.id=" + i, "-Dmole.x=" + (i * 90),
                        "-Dmole.y=0", "-Dmole.width=80", "-Dmole.height=45", "-Dmole.borderless=true")
                        .redirectErrorStream(true).start();
                moles.add(mole);
                ready.add(watchForReady(mole));
            }
            CompletableFuture.allOf(ready.toArray(CompletableFuture[]::new)).get(READY_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS);
            Thread.sleep(SETTLE_MILLIS);
            long after = availableMemory();
            return (before - after) / MOLES;
        } finally {
            moles.forEach(Process::destroy);
            for (Process mole : moles) {
                mole.waitFor(5, TimeUnit.SECONDS);
            }
            // Let the system take the memory back before the next round
            Thread.sleep(SETTLE_MILLIS);
        }
    }

    private static CompletableFuture<Void> watchForReady(Process mole) {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        Thread.ofPlatform().daemon().start(() -> {
            try (BufferedReader output = mole.inputReader()) {
                for (String line; (line = output.readLine()) != null;) {
                    if (line.equals(READY)) {
                        ready.complete(null);
                    }
                }
            } catch (IOException e) {
                // Gone
            }
            ready.completeExceptionally(new IllegalStateException("a mole exited before painting its window"));
        });
        return ready;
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
        long[] readings = new long[3];
        for (int i = 0; i < readings.length; i++) {
            readings[i] = os() == Os.LINUX ? linuxAvailable(Files.readString(Path.of("/proc/meminfo")))
                    : macAvailable(run("vm_stat"));
            Thread.sleep(200);
        }
        Arrays.sort(readings);
        return readings[1];
    }

    /** MemAvailable, the kernel's own estimate. */
    static long linuxAvailable(String meminfo) {
        Matcher m = Pattern.compile("(?m)^MemAvailable:\\s+(\\d+) kB").matcher(meminfo);
        if (!m.find()) {
            throw new IllegalStateException("No MemAvailable in /proc/meminfo");
        }
        return Long.parseLong(m.group(1)) * 1024;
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
