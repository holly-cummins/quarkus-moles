package org.acme.controller;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Builds the command line for a mole, as a native executable, on the JVM, or on the JVM with a Leyden AOT cache, and
 * starts it.
 */
public class MoleLauncher {

    public enum Mode {
        AUTO,
        NATIVE,
        JVM,
        /**
         * On the JVM, with the AOT cache from a Leyden build of the mole ({@code ./mvnw verify -pl mole-awt -am -Dleyden}). The
         * cache only works with the exact JDK that built it, so run the controller on that JDK.
         */
        LEYDEN
    }

    /** The AWT mole, which is the one every game uses unless told otherwise. */
    static final Path NATIVE_EXECUTABLE = Toolkit.AWT.nativeExecutable();
    static final Path JAR = Toolkit.AWT.jar();
    static final Path AOT_CACHE = Path.of("mole-awt/target/quarkus-app/app.aot");

    /**
     * Settings for a short-lived JVM that should paint as soon as it can. A mole lives for seconds and does little
     * work, so the optimising compiler (C2) never pays off, the simplest garbage collector is enough, and the
     * performance counters file is never read. Together they take about 10% off a JVM mole's time to first paint,
     * with or without the Leyden AOT cache. The mole's pom passes the same options to the Leyden training run, so
     * the AOT cache is recorded with them; keep the two in step.
     */
    static final List<String> FAST_START_JVM_OPTIONS = List.of("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC",
            "-XX:-UsePerfData");

    /** What a mole prints on its own line once it has painted its window. */
    /** Enough to read a mole's output; a hundred moles' readers shouldn't each reserve a megabyte. */
    private static final long OUTPUT_READER_STACK_BYTES = 256 << 10;
    static final String READY = "mole-ready";

    /**
     * A mole that has been started.
     *
     * @param ready completes once the mole has painted its window, or has exited
     * @param painted completes once the mole has painted its window, and never if it exits first
     */
    public record Launched(Process process, CompletableFuture<Void> ready, CompletableFuture<Void> painted) {
    }

    /** Quarkus's own profiles, which describe how the controller is running rather than which game it plays. */
    private static final Set<String> BUILT_IN_PROFILES = Set.of("prod", "dev", "test");

    private final Toolkit toolkit;
    private final boolean quiet;
    private final Mode mode;
    private final boolean borderless;
    private final int windowSize;
    private Map<String, Object> distributedRipple = Map.of();
    private int joinPort = -1;
    private final int videoPort;
    private final boolean video;
    private final List<String> profiles;

    /**
     * @param toolkit what the moles draw with; FFM can only show molecam's colours
     * @param windowSize how much of its tile a mole's window fills, as a percentage of each side, centred on the tile
     * @param videoPort the port of the controller's feed, if the moles connect to it, or -1
     * @param video     whether the moles show molecam's colours from the feed, rather than playing a game and taking
     *                  only where to put their windows
     * @param profiles the controller's active config profiles. Any besides Quarkus's own are passed to each mole, so
     *                 the moles can have settings for the game too, such as {@code %apocalypse.mole...}.
     */
    public MoleLauncher(Toolkit toolkit, Mode mode, boolean borderless, int windowSize, int videoPort, boolean video,
            List<String> profiles) {
        this(toolkit, mode, borderless, windowSize, videoPort, video, profiles, false);
        if (windowSize < 1 || windowSize > Percent.MAX) {
            throw new IllegalArgumentException("The window size is a percentage of the tile, from 1 to 100, not "
                    + windowSize);
        }
        if (toolkit.onlyColours() && (videoPort < 0 || !video)) {
            throw new IllegalArgumentException(toolkit + " moles can only show molecam's colours: use the molecam "
                    + "profile");
        }
    }

    private MoleLauncher(Toolkit toolkit, Mode mode, boolean borderless, int windowSize, int videoPort,
            boolean video, List<String> profiles, boolean quiet) {
        this.quiet = quiet;
        this.toolkit = toolkit;
        this.mode = resolve(toolkit, mode);
        this.borderless = borderless;
        this.windowSize = windowSize;
        this.videoPort = videoPort;
        this.video = video;
        this.profiles = profiles.stream().filter(profile -> !BUILT_IN_PROFILES.contains(profile)).toList();
    }

    /**
     * For measuring what a mole costs: borderless moles showing molecam's colours from the video server on this port,
     * whose output is thrown away.
     */
    static MoleLauncher forMeasuring(Toolkit toolkit, Mode mode, int videoPort) {
        return new MoleLauncher(toolkit, mode, true, Percent.MAX, videoPort, true, List.of(), true);
    }

    public Mode mode() {
        return mode;
    }

    public Toolkit toolkit() {
        return toolkit;
    }

    /** How the moles run, such as NATIVE, or NATIVE FFM for moles that aren't AWT ones. */
    public String label() {
        return toolkit == Toolkit.AWT ? mode.toString() : mode + " " + toolkit;
    }

    /**
     * @param target          whether this mole is one the player has to hit
     * @param replacement     whether this mole appears during the game, rather than at the start, so it should make
     *                        an entrance
     * @param spawnedAtMicros when the mole is being launched, in microseconds since the epoch, so it can show how
     *                        long it took to appear
     */
    /**
     * Has the moles work out the ripple among themselves (see the moles' {@code RippleNode}): each needs the grid's
     * shape, to find its neighbours, and how to move.
     */
    public void distributeRipple(Grid grid, int port, Ripple.Tuning tuning) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("mole.ripple-port", port);
        properties.put("mole.ripple-columns", grid.columns());
        properties.put("mole.ripple-rows", grid.rows());
        properties.put("mole.ripple-tile", Math.min(grid.tileWidth(), grid.tileHeight()));
        properties.put("mole.ripple-push", tuning.push());
        properties.put("mole.ripple-max-reach", tuning.maxReach());
        properties.put("mole.ripple-damping", tuning.damping());
        distributedRipple = properties;
    }

    /** Has each mole fetch its QR code from the multiplayer server on this machine's port; only SWT moles show it. */
    public void multiplayer(int httpPort) {
        if (toolkit != Toolkit.SWT) {
            throw new IllegalArgumentException("Only SWT moles show a QR code: use --swt");
        }
        joinPort = httpPort;
    }

    public List<String> command(Tile tile, boolean target, boolean replacement, long spawnedAtMicros) {
        Map<String, Object> properties = geometry(tile.shrunk(windowSize));
        properties.putAll(distributedRipple);
        if (joinPort >= 0) {
            properties.put("mole.qr-url", "http://127.0.0.1:" + joinPort + "/qr/" + tile.id());
        }
        properties.put("mole.borderless", borderless);
        properties.put("mole.target", target);
        properties.put("mole.replacement", replacement);
        properties.put("mole.spawned-at", spawnedAtMicros);
        if (videoPort >= 0) {
            properties.put(video ? "mole.video-url" : "mole.motion-url", VideoFeed.url(videoPort, tile.id()));
        }
        return command(properties);
    }

    /** The game-over screen, covering the given area, with the player's score. */
    public List<String> gameOverCommand(Tile screen, String score) {
        Map<String, Object> properties = geometry(screen);
        properties.put("mole.role", "GAME_OVER");
        properties.put("mole.message", score);
        return command(properties);
    }

    public Launched launch(Tile tile, boolean target, boolean replacement) throws IOException {
        // Take the timestamp as late as possible, so the mole's startup time covers only the launch itself
        Process mole = new ProcessBuilder(command(tile, target, replacement, nowMicros()))
                .redirectInput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        CompletableFuture<Void> painted = new CompletableFuture<>();
        return new Launched(mole, watchForReady(mole, painted, quiet), painted);
    }

    public Process launchGameOver(Tile screen, String score) throws IOException {
        return new ProcessBuilder(gameOverCommand(screen, score)).inheritIO().start();
    }

    /**
     * Reads the mole's output on a thread of its own, completing the future when the mole says it's ready, and passing
     * everything else through to the controller's own output, unless it's quiet.
     * <p>
     * A platform thread, not a virtual one: reading a pipe pins a virtual thread to its carrier, and there are at most
     * 256 carriers, so with a few hundred moles every carrier would be stuck waiting on a mole, and nothing else that
     * runs on virtual threads, such as the next mole's reader or the camera, would get to run.
     */
    private static CompletableFuture<Void> watchForReady(Process mole, CompletableFuture<Void> painted, boolean quiet) {
        CompletableFuture<Void> ready = new CompletableFuture<>();
        Thread.ofPlatform().daemon().stackSize(OUTPUT_READER_STACK_BYTES).name("mole-output-" + mole.pid()).start(() -> {
            try (BufferedReader output = mole.inputReader()) {
                for (String line = output.readLine(); line != null; line = output.readLine()) {
                    if (line.equals(READY)) {
                        painted.complete(null);
                        ready.complete(null);
                    } else if (!quiet) {
                        System.out.println(line);
                    }
                }
            } catch (IOException e) {
                // The mole has gone; it can't get any readier
            } finally {
                ready.complete(null);
            }
        });
        return ready;
    }

    private static Map<String, Object> geometry(Tile tile) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("mole.id", tile.id());
        properties.put("mole.x", tile.x());
        properties.put("mole.y", tile.y());
        properties.put("mole.width", tile.width());
        properties.put("mole.height", tile.height());
        return properties;
    }

    private List<String> command(Map<String, Object> properties) {
        List<String> command = new ArrayList<>();
        if (mode == Mode.NATIVE) {
            command.add(toolkit.nativeExecutable().toString());
        } else {
            command.add(javaExecutable());
            if (mode == Mode.LEYDEN) {
                command.add("-XX:AOTCache=" + AOT_CACHE);
            }
            command.addAll(FAST_START_JVM_OPTIONS);
            if (toolkit != Toolkit.AWT) {
                // SWT loads its native libraries, and the FFM mole calls the OS; without this the JVM warns
                command.add("--enable-native-access=ALL-UNNAMED");
                if (toolkit.needsFirstThreadOnMac() && isMac()) {
                    command.add("-XstartOnFirstThread");
                }
            }
        }
        properties.forEach((name, value) -> command.add("-D" + name + "=" + value));
        if (!profiles.isEmpty()) {
            command.add("-Dquarkus.profile=" + String.join(",", profiles));
        }
        if (mode == Mode.JVM || mode == Mode.LEYDEN) {
            command.add("-jar");
            command.add(toolkit.jar().toString());
        }
        return command;
    }

    /** Checks the mole has been built for this mode, and explains how to build it if not. */
    public void checkBuilt() {
        if (mode == Mode.LEYDEN && toolkit != Toolkit.AWT) {
            throw new IllegalStateException("Only AWT moles have a Leyden build");
        }
        Path needed = switch (mode) {
            case NATIVE -> toolkit.nativeExecutable();
            case LEYDEN -> AOT_CACHE;
            default -> toolkit.jar();
        };
        if (!Files.exists(needed)) {
            // A toolkit comparison mole needs the module it shares with the others built too, hence -am
            String modules = toolkit == Toolkit.AWT ? "-pl mole-awt" : "-pl " + toolkit.module() + " -am";
            throw new IllegalStateException("No " + needed + " for " + mode + " " + toolkit + " moles; build it with "
                    + "./mvnw " + switch (mode) {
                        case NATIVE -> "package " + modules + " -Dnative";
                        case LEYDEN -> "verify -pl mole-awt -am -Dleyden (the training run needs a display)";
                        default -> "package " + modules;
                    });
        }
    }

    static long nowMicros() {
        return ChronoUnit.MICROS.between(Instant.EPOCH, Instant.now());
    }

    private static Mode resolve(Toolkit toolkit, Mode requested) {
        if (requested != Mode.AUTO) {
            return requested;
        }
        return Files.isExecutable(toolkit.nativeExecutable()) ? Mode.NATIVE : Mode.JVM;
    }

    static boolean isMac() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
    }

    /** Use the controller's own JVM if it has one; a native controller has no java.home, so fall back to the PATH. */
    private static String javaExecutable() {
        String javaHome = System.getProperty("java.home");
        return javaHome == null ? "java" : Path.of(javaHome, "bin", "java").toString();
    }
}
