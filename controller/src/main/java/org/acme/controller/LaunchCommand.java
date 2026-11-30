package org.acme.controller;

import java.io.IOException;
import java.util.OptionalLong;
import java.util.concurrent.ExecutionException;

import io.smallrye.config.SmallRyeConfig;
import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

@Command(name = "launch", mixinStandardHelpOptions = true,
        description = { "Tile the screen with moles and play a game: whack-a-mole by default, or mole apocalypse with "
                + "the apocalypse profile (-Dquarkus.profile=apocalypse or QUARKUS_PROFILE=apocalypse).",
                "Stop with Ctrl-C, which closes every mole." })
public class LaunchCommand implements Runnable {

    @Spec
    CommandSpec spec;

    @Inject
    GameConfig config;

    @Inject
    Vertx vertx;

    @Inject
    SmallRyeConfig smallRyeConfig;

    @Option(names = { "-n", "--count" },
            description = "Roughly how many slots the grid should have. The rows and columns are worked out to fit, "
                    + "and the count is rounded up to fill the last row (default: moles.count, 12 for whack-a-mole)")
    Integer count;

    @Option(names = "--sparseness", paramLabel = "PERCENT",
            description = "Percentage of slots to leave empty at the start, as gaps for moles to move into "
                    + "(default: moles.sparseness, 0 for whack-a-mole)")
    Integer sparseness;

    @Option(names = "--square", description = "Make the tiles square. "
            + "By default tiles take the screen's aspect ratio.")
    boolean square;

    @Option(names = "--gap", description = "Pixels between tiles (default: moles.gap, 20, or 0 for molecam)")
    Integer gap;

    @Option(names = "--screen-width", defaultValue = "1920", description = "Screen width in pixels (default: ${DEFAULT-VALUE})")
    int screenWidth;

    @Option(names = "--screen-height", defaultValue = "1080", description = "Screen height in pixels (default: ${DEFAULT-VALUE})")
    int screenHeight;

    @Option(names = "--mode", defaultValue = "AUTO",
            description = "How to run moles: ${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE}, which picks native if it has been built)")
    MoleLauncher.Mode mode;

    @Option(names = "--toolkit",
            description = "What the moles draw their windows with: ${COMPLETION-CANDIDATES}. Only AWT moles play the "
                    + "games; the others show molecam's colours and nothing else, for comparing how heavy each is "
                    + "(default: moles.toolkit, AWT)")
    Toolkit toolkit;

    @Option(names = "--borderless", description = "Remove window decorations, so tiles sit flush "
            + "(default: moles.borderless, which molecam sets)")
    boolean borderless;

    @Option(names = "--camera", paramLabel = "DEVICE",
            description = "For molecam: which webcam to use, as ffmpeg names it, such as /dev/video2 on Linux or 1 on "
                    + "macOS (default: moles.camera.device)")
    String camera;

    @Option(names = "--video-mode", paramLabel = "MODE",
            description = "For molecam, what each mole shows: ${COMPLETION-CANDIDATES}. colour is the average colour "
                    + "of the part of the picture behind the mole, so there can be a lot of moles; video is that part "
                    + "of the picture itself (default: moles.video-mode, colour)")
    VideoMode videoMode;

    @Option(names = "--fps",
            description = "For molecam: the camera's frame rate, and in colour mode how many times a second the moles "
                    + "get new colours (default: moles.camera.fps and moles.colour-fps, which depend on the toolkit: "
                    + "15 and 10 for AWT, 30 for the others)")
    Integer fps;

    /** When the first moles were up, for timing the game. */
    private volatile long startedNanos;

    @Option(names = "--dry-run", description = "Print the commands for the first moles instead of running them")
    boolean dryRun;

    @Override
    public void run() {
        Game game = config.game();
        double aspectRatio = square || config.square() ? 1.0 : (double) screenWidth / screenHeight;
        boolean borderless = this.borderless || config.borderless();
        Grid grid;
        Board board;
        Camera camera = null;
        boolean colours = game.showsVideo() && (videoMode != null ? videoMode : config.videoMode()) == VideoMode.COLOUR;
        MoleLauncher launcher;
        try {
            launcher = new MoleLauncher(toolkit != null ? toolkit : config.toolkit(), mode, borderless,
                    game.showsVideo() ? config.videoPort() : -1, colours, smallRyeConfig.getProfiles());
        } catch (IllegalArgumentException e) {
            throw new ParameterException(spec.commandLine(), e.getMessage());
        }
        int cameraFps = fps != null ? fps : config.camera().fps().orElse(launcher.toolkit().defaultCameraFps());
        // Never faster than the camera: there would be nothing new to send
        int colourFps = Math.min(cameraFps,
                fps != null ? fps : config.colourFps().orElse(launcher.toolkit().defaultColourFps()));
        if (cameraFps <= 0 || colourFps <= 0) {
            throw new ParameterException(spec.commandLine(), "Frame rates must be more than 0");
        }
        try {
            int slots = count != null ? count : config.count().orElseGet(() -> colours
                    ? manyMoles(launcher, aspectRatio)
                    : game.showsVideo() ? 16 : 12);
            grid = Grid.fit(slots, screenWidth, screenHeight, aspectRatio, gap != null ? gap : config.gap());
            board = new Board(grid.tiles(), sparseness != null ? sparseness : config.sparseness(), game.placement());
            if (game.showsVideo()) {
                int[] size = VideoFeed.videoSize(grid);
                Camera.Settings settings = Camera.Settings.resolve(config.camera(), this.camera, cameraFps);
                camera = colours ? Camera.shrunk(settings, grid.columns(), grid.rows(), size[0], size[1])
                        : new Camera(settings, size[0], size[1]);
            }
        } catch (IllegalArgumentException e) {
            throw new ParameterException(spec.commandLine(), e.getMessage());
        }
        if (!dryRun) {
            try {
                launcher.checkBuilt();
            } catch (IllegalStateException e) {
                throw new ParameterException(spec.commandLine(), e.getMessage());
            }
        }

        if (dryRun) {
            // A real launch picks a random target; a dry run makes the first mole the target, so the output is stable
            Tile target = board.initial().getFirst();
            board.initial().forEach(tile -> System.out.println(String.join(" ", launcher.command(tile,
                    game.everyMoleIsATarget() || game.hasTargets() && tile.equals(target), false, MoleLauncher.nowMicros()))));
            if (camera != null) {
                System.out.println(String.join(" ", camera.command()));
            }
            return;
        }

        VideoFeed feed = camera == null ? null
                : colours ? VideoFeed.colours(grid, colourFps) : new VideoFeed(grid, camera.width());
        if (camera != null) {
            System.out.printf("Camera at %d fps%s%n", cameraFps,
                    colours ? ", colours to the moles at up to " + colourFps + " fps" : "");
        }
        Fleet fleet = new Fleet(board, launcher, game,
                config.startingAtOnce().orElseGet(Runtime.getRuntime()::availableProcessors));
        Spawner spawner = new Spawner(fleet, () -> gameOver(fleet));
        Camera webcam = camera;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            spawner.stop();
            if (webcam != null) {
                webcam.stop();
                feed.stop();
            }
            fleet.stop();
        }));
        if (camera != null) {
            // The video server is up before the moles start, so they can connect as soon as they can
            try {
                feed.listen(vertx, config.videoPort());
                camera.start(feed::frame, reason -> {
                    if (reason != null) {
                        System.err.println(reason);
                    }
                    fleet.stop();
                });
            } catch (IOException | ExecutionException e) {
                throw new ParameterException(spec.commandLine(), e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }

        if (game.spawns()) {
            // The spawner launches the first moles too, one at a time
            startedNanos = System.nanoTime();
            System.out.printf("%s: %s moles, on a %dx%d grid of %dx%d tiles, starting with %d%n", game,
                    launcher.mode(), grid.columns(), grid.rows(), grid.tileWidth(), grid.tileHeight(),
                    board.initial().size());
            spawner.start();
        } else {
            long start = System.nanoTime();
            if (feed != null && launcher.toolkit().holdsVideoUntilAllUp()) {
                // AWT moles open faster with nothing to paint; the video starts once they're all up
                feed.hold();
            }
            System.out.printf("%s: starting %d %s moles, on a %dx%d grid of %dx%d tiles with %d empty%n", game,
                    board.initial().size(), launcher.label(), grid.columns(), grid.rows(), grid.tileWidth(),
                    grid.tileHeight(), board.empty().size());
            fleet.start();
            fleet.allReady().whenComplete((v, e) -> {
                startedNanos = System.nanoTime();
                System.out.printf("%s: %d %s moles up in %.1f ms%n", game, fleet.running(), launcher.label(),
                        (startedNanos - start) / 1e6);
                if (feed != null) {
                    feed.release();
                }
            });
        }
        try {
            fleet.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * As many moles as the machine can take, saying what that's based on: what a mole of this toolkit and mode costs
     * this machine, measured now if it hasn't been since it was built.
     */
    private int manyMoles(MoleLauncher launcher, double aspectRatio) {
        Toolkit toolkit = launcher.toolkit();
        MoleLauncher.Mode mode = launcher.mode();
        OptionalLong measured = Footprint.measured(toolkit, mode);
        if (measured.isEmpty() && !dryRun && Footprint.built(toolkit, mode) && Footprint.whyNot() == null) {
            System.out.printf("There's no measurement of what a %s mole costs this machine since it was built, so "
                    + "measuring it now (the measure command does this ahead of time).%n", launcher.label());
            try {
                measured = Footprint.measureAndReport(vertx, toolkit, mode);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        long moleBytes = measured.orElseGet(() -> Capacity.estimatedMoleBytes(mode));
        int moles = Capacity.manyMoles(Capacity.physicalMemory(), moleBytes, screenWidth, screenHeight, aspectRatio);
        System.out.printf("Choosing %d moles: about %d MB each for %s moles (%s), and tiles at least %d pixels wide. "
                + "Use -n to choose.%n", moles, moleBytes >> 20, launcher.label(),
                measured.isPresent() ? "measured, in " + Footprint.file(toolkit, mode) : "an estimate",
                Capacity.MIN_TILE_WIDTH);
        return moles;
    }

    private void gameOver(Fleet fleet) {
        String score = String.format("You whacked %d moles in %.1f seconds", fleet.whacked(),
                (System.nanoTime() - startedNanos) / 1e9);
        System.out.println("Game over! " + score + ". Press Ctrl-C to finish.");
        fleet.gameOver(new Tile(-1, 0, 0, screenWidth, screenHeight), score);
    }
}
