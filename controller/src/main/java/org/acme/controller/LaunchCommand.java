package org.acme.controller;

import java.io.IOException;
import java.util.OptionalLong;
import java.util.concurrent.ExecutionException;

import io.smallrye.config.SmallRyeConfig;
import io.vertx.core.Vertx;
import jakarta.inject.Inject;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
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
                    + "(default: moles.sparseness: 15, 80 for mole apocalypse, 0 for molecam; with --no-distributed, molecam's "
                    + "moles move into the empty slots where the picture is interesting)")
    Integer sparseness;

    @Option(names = "--square", description = "Make the tiles square. "
            + "By default tiles take the screen's aspect ratio, except in molecam, whose tiles are square (moles.square).")
    boolean square;

    @Option(names = "--gap", description = "Pixels between tiles (default: moles.gap, 20, or 0 for molecam)")
    Integer gap;

    @Option(names = "--window-size", description = "How much of its tile each mole's window fills, as a percentage "
            + "of each side, so smaller windows stand apart like pixels (default: moles.window-size, 100)")
    Integer windowSize;

    @Option(names = "--fill", paramLabel = "PERCENT", description = "How much of the screen the grid covers, as a "
            + "percentage of each side, centred; the number of moles stays the same, so less of the screen means "
            + "smaller tiles (default: moles.fill, 100, or 70 for molecam)")
    Integer fill;

    @Option(names = "--screen-width", description = "Screen width, in the units windows are placed in: points on macOS "
            + "(default: the main screen's, found from the OS, or 1920 if it can't be)")
    Integer screenWidthOption;

    @Option(names = "--screen-height", description = "Screen height, in the units windows are placed in: points on "
            + "macOS (default: the main screen's, found from the OS, or 1080 if it can't be)")
    Integer screenHeightOption;

    /** The screen's size: as given, or found from the OS. */
    private int screenWidth;
    private int screenHeight;

    /** --native, --jvm and --leyden, and --awt, --swt and --ffm. Without them: native if built, and moles.toolkit, or SWT for the games and FFM for molecam. */
    @Mixin
    MoleChoice choice;

    private MoleLauncher.Mode mode;
    private Toolkit toolkit;

    @Option(names = "--borderless", description = "Remove window decorations, so tiles sit flush "
            + "(default: moles.borderless, which molecam sets)")
    boolean borderless;

    @Option(names = "--camera", paramLabel = "DEVICE",
            description = "For molecam: which webcam to use, as ffmpeg names it, such as /dev/video2 on Linux or 1 on "
                    + "macOS (default: moles.camera.device)")
    String camera;

    @Option(names = "--fps",
            description = "For molecam: the camera's frame rate, and how many times a second the moles "
                    + "get new colours (default: moles.camera.fps and moles.colour-fps, which depend on the toolkit: "
                    + "15 and 10 for AWT, 30 for the others)")
    Integer fps;

    @Option(names = "--wobble", description = "An experiment: every mole's window moves, in a wave across the screen, "
            + "instead of running away from the mouse, to measure what moving hundreds of windows costs")
    boolean wobble;

    @Option(names = "--no-ripple", description = "Moles stay put, rather than running away from the mouse pointer and "
            + "passing the push on to their neighbours (default: moles.ripple, true)")
    boolean noRipple;

    @Option(names = "--distributed", negatable = true, description = "The moles work out the ripple among themselves, "
            + "each telling its neighbours where it is; --no-distributed has the controller work it out for them all, "
            + "which molecam's moving moles need (default: moles.ripple-distributed, true)")
    Boolean distributed;

    /** When the first moles were up, for timing the game. */
    private volatile long startedNanos;

    @Option(names = "--dry-run", description = "Print the commands for the first moles instead of running them")
    boolean dryRun;

    @Override
    public void run() {
        mode = choice.mode();
        toolkit = choice.toolkit();
        int[] screen = screenWidthOption != null && screenHeightOption != null ? null : Screen.size();
        screenWidth = screenWidthOption != null ? screenWidthOption : screen[0];
        screenHeight = screenHeightOption != null ? screenHeightOption : screen[1];
        if (screenWidth <= 0 || screenHeight <= 0) {
            throw new ParameterException(spec.commandLine(), "The screen's width and height must be more than 0");
        }
        if (screen != null) {
            System.out.printf("Screen: %dx%d%n", screenWidth, screenHeight);
        }
        Game game = config.game();
        double aspectRatio = square || config.square() ? 1.0 : (double) screenWidth / screenHeight;
        boolean borderless = this.borderless || config.borderless();
        Grid grid;
        Board board;
        Camera camera = null;
        // Moles run from the pointer if the controller can find it, so they connect to its feed whatever the game
        Pointer pointer = !wobble && !noRipple && config.ripple() ? Pointer.forThisOs() : null;
        boolean feeds = game.showsVideo() || wobble || pointer != null;
        MoleLauncher launcher;
        try {
            Toolkit chosen = toolkit != null ? toolkit : config.toolkit().orElse(null);
            if (chosen == null) {
                Toolkit.Choice choice = Toolkit.defaultFor(game.showsVideo(), mode);
                chosen = choice.toolkit();
                if (choice.why() != null) {
                    System.out.println("Using AWT moles, the heaviest, because " + choice.why());
                }
            }
            launcher = new MoleLauncher(chosen, mode, borderless,
                    windowSize != null ? windowSize : config.windowSize(),
                    feeds ? config.videoPort() : -1, game.showsVideo(), smallRyeConfig.getProfiles());
        } catch (IllegalArgumentException e) {
            throw new ParameterException(spec.commandLine(), e.getMessage());
        }
        if (config.multiplayer()) {
            try {
                Class.forName("org.acme.multiplayer.JoinResource");
            } catch (ClassNotFoundException e) {
                throw new ParameterException(spec.commandLine(), "Multiplayer needs the multiplayer module, and ngrok, "
                        + "which only runs in dev mode: ./mvnw quarkus:dev -pl controller -Pmultiplayer "
                        + "-Dquarkus.profile=apocalypse,multiplayer -Dquarkus.args=launch");
            }
            try {
                launcher.multiplayer(smallRyeConfig.getOptionalValue("quarkus.http.port", Integer.class).orElse(8080));
            } catch (IllegalArgumentException e) {
                throw new ParameterException(spec.commandLine(), e.getMessage());
            }
        }
        int cameraFps = fps != null ? fps : config.camera().fps().orElse(launcher.toolkit().defaultCameraFps());
        // Never faster than the camera: there would be nothing new to send
        int colourFps = Math.min(cameraFps,
                fps != null ? fps : config.colourFps().orElse(launcher.toolkit().defaultColourFps()));
        if (cameraFps <= 0 || colourFps <= 0) {
            throw new ParameterException(spec.commandLine(), "Frame rates must be more than 0");
        }
        try {
            int emptyPercent = sparseness != null ? sparseness : config.sparseness();
            int slots = count != null ? count : config.count().orElseGet(() -> game.showsVideo()
                    ? manyMoles(launcher, aspectRatio)
                    : 12);
            if (game.showsVideo() && emptyPercent > 0 && emptyPercent < Percent.MAX) {
                // Molecam's count is of moles, which is what the machine can take; the empty slots come on top, as
                // finer slots for the moles to move into where the picture is interesting
                slots = (int) Math.ceil(slots * (double) Percent.MAX / (Percent.MAX - emptyPercent));
            }
            int fillPercent = fill != null ? fill : config.fill();
            if (fillPercent < 1 || fillPercent > Percent.MAX) {
                throw new IllegalArgumentException("--fill is a percentage of the screen, from 1 to " + Percent.MAX + ", not " + fillPercent);
            }
            grid = Grid.fit(slots, screenWidth, screenHeight, aspectRatio, gap != null ? gap : config.gap(),
                    gap != null ? gap : config.verticalGap().orElse(config.gap()), fillPercent);
            board = new Board(grid.tiles(), emptyPercent, game.placement());
            if (game.showsVideo()) {
                int[] size = VideoFeed.videoSize(grid);
                Camera.Settings settings = Camera.Settings.resolve(config.camera(), this.camera, cameraFps);
                camera = new Camera(settings, grid.columns(), grid.rows(), size[0], size[1]);
            }
        } catch (IllegalArgumentException e) {
            throw new ParameterException(spec.commandLine(), e.getMessage());
        }
        Ripple.Tuning tuning = new Ripple.Tuning(config.ripplePush(), config.rippleMaxReach(), config.rippleDamping());
        boolean distribute = pointer != null && (distributed != null ? distributed : config.rippleDistributed());
        if (distribute) {
            launcher.distributeRipple(grid, config.ripplePort(), tuning);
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

        Motion motion = wobble ? new Wobble(grid)
                : distribute ? new PointerRelay(grid, pointer::where, tuning.maxReach())
                : pointer != null ? new Ripple(grid, pointer::where, tuning) : null;
        if (motion instanceof Ripple) {
            System.out.println("The moles run away from the mouse pointer (--no-ripple to keep them still)");
        } else if (motion instanceof PointerRelay) {
            System.out.printf("The moles run away from the mouse pointer, and work out the ripple among themselves, "
                    + "by UDP from port %d (--no-ripple to keep them still)%n", config.ripplePort());
        }
        if (game.showsVideo() && !board.empty().isEmpty() && !wobble) {
            if (distribute) {
                // Each mole's ripple is worked out from its own slot, so it can't move to another
                System.out.println("The moles stay in their slots with the distributed ripple; --no-distributed lets them move");
            } else {
                motion = new Mosaic(grid, board.initial(), motion, pointer != null ? pointer::where : null);
                System.out.printf("The moles move to where the picture is interesting: %d slots for %d moles%n",
                        grid.slots(), board.initial().size());
            }
        }
        // In the games, with no camera, the windows move at the rate molecam's colours would go out
        VideoFeed feed = feeds ? new VideoFeed(grid, camera != null ? colourFps : launcher.toolkit().defaultColourFps(),
                motion) : null;
        if (camera != null) {
            System.out.printf("Camera at %d fps, colours to the moles at up to %d fps%n", cameraFps, colourFps);
        }
        Fleet fleet = new Fleet(board, launcher, game,
                config.startingAtOnce().orElseGet(Runtime.getRuntime()::availableProcessors));
        Spawner spawner = new Spawner(fleet, () -> gameOver(fleet));
        Camera webcam = camera;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            spawner.stop();
            if (webcam != null) {
                webcam.stop();
            }
            if (feed != null) {
                feed.stop();
            }
            fleet.stop();
        }));
        // Escape stops everything, wherever the keyboard focus is: the moles may cover the terminal, and never take focus
        if (EscapeWatcher.start(() -> {
            System.out.println("Escape pressed: stopping");
            spawner.stop();
            fleet.stop();
        })) {
            System.out.println("Press Escape, or Ctrl-C, to stop");
        }
        if (feed != null) {
            // The feed is up before the moles start, so they can connect as soon as they can
            try {
                feed.listen(vertx, config.videoPort());
                if (camera != null) {
                    camera.start(feed::frame, reason -> {
                        if (reason != null) {
                            System.err.println(reason);
                        }
                        fleet.stop();
                    });
                }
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
            if (feed != null) {
                // Moving hundreds of windows slows the opening of the rest, so they keep still until they're all up
                feed.holdMotion();
                if (launcher.toolkit().holdsVideoUntilAllUp()) {
                    // AWT moles open faster with nothing to paint; the video starts once they're all up
                    feed.hold();
                }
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
                    feed.releaseMotion();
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
