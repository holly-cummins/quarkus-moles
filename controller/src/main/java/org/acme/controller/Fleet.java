package org.acme.controller;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The running moles, playing a {@link Game}.
 * <p>
 * In whack-a-mole, one mole is the target, the only one the player can hit. Whenever a mole closes, a replacement
 * opens in a random empty slot; when the target closes, its replacement is the new target, so the target jumps to a
 * random empty slot, and is always a freshly started mole.
 * <p>
 * In mole apocalypse, every mole is a target and closed moles leave gaps. A {@link Spawner} calls {@link #spawn()} to
 * add new moles, until the board is full.
 * <p>
 * Thread-safe: moles close on JDK process-reaper threads, the spawner has its own thread, and {@link #stop()} runs on a
 * shutdown hook. Launching and stopping share the fleet's lock, so no mole can be launched after the fleet has stopped
 * and be left running.
 */
public class Fleet {

    /**
     * What a mole that aborts (SIGABRT, 128 + 6) before painting usually means on macOS: IOSurface, which holds windows'
     * pixels, takes about 1020 clients across the whole system, and a mole beyond that fails an assertion.
     */
    static final int ABORTED = 134;
    /** A mole that fails this quickly, or before painting its window, is broken rather than closed. */
    private static final Duration CRASH_WINDOW = Duration.ofSeconds(1);
    /** A starting mole that hasn't painted by now no longer holds up the next one. */
    static final long READY_TIMEOUT_SECONDS = 5;

    private final Board board;
    private final MoleLauncher launcher;
    private final Game game;
    private final int startingAtOnce;
    private final Set<Process> processes = new HashSet<>();
    private int moles;
    private int whacked;
    private boolean stopped;
    private boolean explainedAborts;
    private CompletableFuture<Void> allReady = CompletableFuture.completedFuture(null);

    /**
     * @param startingAtOnce how many moles {@link #start()} lets start at the same time; the rest wait their turn
     */
    public Fleet(Board board, MoleLauncher launcher, Game game, int startingAtOnce) {
        this.board = board;
        this.launcher = launcher;
        this.game = game;
        this.startingAtOnce = Math.max(1, startingAtOnce);
    }

    /**
     * Launches a mole in every slot the board starts with, and returns without waiting; {@link #allReady()} says when
     * they're up.
     * <p>
     * Only a few moles start at a time, and each one that paints its window lets the next one start. Starting hundreds
     * at once has them all compete for the CPU and the window system, so no window appears until nearly all of them
     * do; a few at a time, windows appear steadily from the first moment.
     */
    public synchronized void start() {
        List<Tile> initial = board.initial();
        Tile target = initial.get(ThreadLocalRandom.current().nextInt(initial.size()));
        Deque<Tile> waiting = new ArrayDeque<>(initial);
        CompletableFuture<Void> done = new CompletableFuture<>();
        allReady = done;
        int[] unfinished = { initial.size() };
        Runnable next = new Runnable() {
            @Override
            public void run() {
                Tile tile;
                synchronized (Fleet.this) {
                    tile = waiting.poll();
                }
                if (tile == null) {
                    return;
                }
                launch(tile, game.everyMoleIsATarget() || game.hasTargets() && tile.equals(target), false)
                        .orTimeout(READY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .whenComplete((v, e) -> {
                            if (e instanceof TimeoutException) {
                                System.err.printf("Mole %d didn't say it was ready within %d s; starting the next anyway%n",
                                        tile.id(), READY_TIMEOUT_SECONDS);
                            }
                            synchronized (Fleet.this) {
                                if (--unfinished[0] == 0) {
                                    done.complete(null);
                                }
                            }
                            run();
                        });
            }
        };
        for (int i = 0; i < Math.min(startingAtOnce, initial.size()); i++) {
            next.run();
        }
    }

    /** How many moles are running. */
    public synchronized int running() {
        return moles;
    }

    /** Completes once every mole that {@link #start()} launched has painted its window, or failed, exited or timed out. */
    public synchronized CompletableFuture<Void> allReady() {
        return allReady;
    }

    /**
     * Launches one of the moles the board starts with. Returns a future that completes once the mole has painted its
     * window.
     */
    public synchronized CompletableFuture<Void> startOne(Tile tile) {
        return launch(tile, game.everyMoleIsATarget(), false);
    }

    /** The slots the board starts with a mole in, in the order they should appear. */
    public List<Tile> firstSlots() {
        return board.initial();
    }

    /**
     * Adds a mole in an empty slot. Returns a future that completes once the mole has painted its window, or null if
     * the board is full.
     */
    public synchronized CompletableFuture<Void> spawn() {
        if (stopped) {
            return CompletableFuture.failedFuture(new IllegalStateException("the game has stopped"));
        }
        Tile tile = board.claim();
        return tile == null ? null : launch(tile, game.everyMoleIsATarget(), true);
    }

    /** How many moles the player has closed. */
    public synchronized int whacked() {
        return whacked;
    }

    /**
     * Shows the game-over screen. The player can't close it, so it stays up until the fleet is stopped; if it goes
     * anyway, the fleet stops too.
     */
    public synchronized void gameOver(Tile screen, String score) {
        if (stopped) {
            return;
        }
        try {
            Process banner = launcher.launchGameOver(screen, score);
            processes.add(banner);
            banner.onExit().thenRun(this::stop);
        } catch (Exception e) {
            System.err.println("Could not show the game-over screen: " + e.getMessage());
            stop();
        }
    }

    /** Closes every mole, and stops replacing them. */
    public synchronized void stop() {
        stopped = true;
        processes.forEach(Process::destroy);
        notifyAll();
    }

    /** Waits until the fleet is stopped, or until no moles are left because none could be relaunched. */
    public synchronized void await() throws InterruptedException {
        while (!stopped && !(moles == 0 && !game.spawns())) {
            wait();
        }
    }

    /** Returns a future that completes once the mole has painted its window. */
    private synchronized CompletableFuture<Void> launch(Tile tile, boolean target, boolean replacement) {
        if (stopped) {
            return CompletableFuture.failedFuture(new IllegalStateException("the game has stopped"));
        }
        long launchedAt = System.nanoTime();
        MoleLauncher.Launched launched;
        try {
            launched = launcher.launch(tile, target, replacement);
        } catch (Exception e) {
            System.err.println("Could not launch mole " + tile.id() + ": " + e.getMessage());
            board.vacate(tile);
            return CompletableFuture.failedFuture(e);
        }
        Process mole = launched.process();
        processes.add(mole);
        moles++;
        mole.onExit().thenAccept(exited -> closed(tile, target, exited, launched.painted().isDone(),
                Duration.ofNanos(System.nanoTime() - launchedAt)));
        return launched.ready();
    }

    /** Whether a mole that exited broke, rather than closing as a mole does: an error, quickly or before it painted. */
    static boolean failed(int exitCode, boolean painted, Duration lifetime) {
        return exitCode != 0 && (!painted || lifetime.compareTo(CRASH_WINDOW) < 0);
    }

    private void closed(Tile tile, boolean target, Process mole, boolean painted, Duration lifetime) {
        synchronized (this) {
            processes.remove(mole);
            moles--;
            if (stopped) {
                return;
            }
            if (failed(mole.exitValue(), painted, lifetime)) {
                System.err.printf("Mole %d exited with code %d after %d ms%s, so its slot stays empty%n", tile.id(),
                        mole.exitValue(), lifetime.toMillis(), painted ? "" : ", before painting its window");
                if (!explainedAborts && !painted && mole.exitValue() == ABORTED && MoleLauncher.isMac()) {
                    explainedAborts = true;
                    System.err.printf("An aborted mole on macOS is usually IOSurface refusing it (look for \"unable to "
                            + "open IOSurface kernel service\" above): it takes about 1020 apps with windows at once, "
                            + "moles and everything else together, and %d moles are running. Ask for fewer with -n.%n",
                            moles);
                }
                if (target && !game.everyMoleIsATarget()) {
                    System.err.println("That was the target, so there is no target now");
                }
                board.vacate(tile);
                notifyAll();
                return;
            }
            whacked++;
            if (!game.replacesClosedMoles()) {
                board.vacate(tile);
                return;
            }
        }
        launch(board.move(tile), target, true);
    }
}
