package org.acme.controller;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.stream.Collectors;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.ServerWebSocket;
import io.vertx.core.http.ServerWebSocketHandshake;

/**
 * A websocket server that hands each mole its pixel of the video. Each camera frame is one pixel per mole, row by row,
 * three bytes (blue, green, red), so the mole at the top left of the grid shows the top left of the picture, and so on.
 * <p>
 * A mole connects to {@code /video/<tile id>} and receives one binary message, its three bytes, whenever its colour
 * changes; in the games, which have no video, it gets no colours. With a {@link Motion}, a mole also gets where to put
 * its window, four bytes (see the moles' {@code ColourFeed}), whenever that changes. A mole whose connection is backed up (a JVM mole still starting, say) skips frames rather than holding up the
 * other moles or the camera.
 */
public class VideoFeed {

    static final String PATH = "/video/";
    /** By default, colours go out at most ten times a second. */
    static final int DEFAULT_COLOUR_FPS = 10;
    /** A change of this many levels or fewer in every channel is not repainted. */
    static final int COLOUR_TOLERANCE = 6;

    private final long minIntervalNanos;
    private final Set<Integer> tiles;
    private final Motion motion;
    private final double motionFps;
    private volatile boolean moving = true;
    private Thread mover;
    private boolean motionFailed;
    private final Map<ServerWebSocket, Integer> moles = new ConcurrentHashMap<>();
    private final Map<ServerWebSocket, byte[]> lastSent = new ConcurrentHashMap<>();
    private final Map<ServerWebSocket, byte[]> lastOffset = new ConcurrentHashMap<>();
    private volatile byte[] latest;
    private long lastBroadcast;
    private volatile boolean held;
    private HttpServer server;

    /** Colours go out at most {@value #DEFAULT_COLOUR_FPS} times a second. */
    public VideoFeed(Grid grid) {
        this(grid, DEFAULT_COLOUR_FPS);
    }

    /**
     * @param maxFps how many times a second, at most, the moles get new colours. Each one means a repaint in every mole
     *               whose colour has changed, which for hundreds of AWT moles is a lot of work for the window system
     *               and the GPU.
     */
    public VideoFeed(Grid grid, double maxFps) {
        this(grid, maxFps, null);
    }

    /**
     * @param motion moves the moles' windows too, as many times a second as the colours go out, or null to leave them
     *               where they are
     */
    public VideoFeed(Grid grid, double maxFps, Motion motion) {
        if (maxFps <= 0) {
            throw new IllegalArgumentException("The colour frame rate must be more than 0, not " + maxFps);
        }
        this.minIntervalNanos = (long) (1e9 / maxFps);
        this.tiles = grid.tiles().stream().map(Tile::id).collect(Collectors.toUnmodifiableSet());
        this.motion = motion;
        this.motionFps = maxFps;
    }

    /** The width and height of the area the grid covers: the tiles and the gaps between them. */
    public static int[] videoSize(Grid grid) {
        return new int[] { grid.columns() * grid.tileWidth() + (grid.columns() - 1) * grid.gap(),
                grid.rows() * grid.tileHeight() + (grid.rows() - 1) * grid.verticalGap() };
    }

    /** The URL a mole shows tile {@code id}'s video from. */
    public static String url(int port, int id) {
        return "ws://127.0.0.1:" + port + PATH + id;
    }

    /** Starts listening, on this machine only, and returns the port. Port 0 picks a free one. */
    public int listen(Vertx vertx, int port) throws InterruptedException, ExecutionException {
        server = vertx.createHttpServer().webSocketHandshakeHandler(this::handshake)
                .listen(port, "127.0.0.1").toCompletionStage().toCompletableFuture().get();
        if (motion != null) {
            mover = Thread.ofPlatform().daemon().name("mole-motion").start(this::move);
        }
        return server.actualPort();
    }

    /**
     * Holds the video back: moles may connect, but get no frames until {@link #release()}. Painting video into windows
     * that are still opening slows them down.
     */
    public void hold() {
        held = true;
    }

    /** Lets the video flow, starting with the latest frame for every mole that has connected. */
    public void release() {
        held = false;
        byte[] frame = latest;
        if (frame != null) {
            sendAll(frame);
        }
    }

    /** Keeps the windows still, as they start: moving hundreds of windows slows the window system's opening of more. */
    public void holdMotion() {
        moving = false;
    }

    public void releaseMotion() {
        moving = true;
    }

    /** Steps the motion on and sends the moles whose windows have moved where they are, until stopped. */
    private void move() {
        long interval = (long) (1e9 / motionFps);
        long last = System.nanoTime();
        try {
            while (!Thread.currentThread().isInterrupted()) {
                long next = last + interval;
                long wait = next - System.nanoTime();
                if (wait > 0) {
                    Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
                }
                long now = System.nanoTime();
                if (moving) {
                    try {
                        motion.step((now - last) / 1e9);
                        moles.forEach(this::sendOffset);
                    } catch (RejectedExecutionException e) {
                        throw e;
                    } catch (RuntimeException e) {
                        // Keep going, but say so once, rather than the moles silently never moving
                        if (!motionFailed) {
                            motionFailed = true;
                            System.err.println("Moving the moles failed: " + e);
                        }
                    }
                }
                last = now;
            }
        } catch (InterruptedException e) {
            // Stopped
        } catch (RejectedExecutionException e) {
            // The server is shutting down
        }
    }

    private void sendOffset(ServerWebSocket socket, int id) {
        if (socket.isClosed() || socket.writeQueueFull()) {
            return;
        }
        byte[] message = motion.message(id);
        byte[] previous = lastOffset.get(socket);
        if (previous == null) {
            previous = motion.initialMessage();
        }
        if (!Arrays.equals(message, previous)) {
            lastOffset.put(socket, message);
            socket.writeBinaryMessage(Buffer.buffer(message));
        }
    }

    /** Accepts a mole that asks for a tile that exists, and turns the rest away. */
    private void handshake(ServerWebSocketHandshake handshake) {
        Integer tile = null;
        String path = handshake.path();
        if (path.startsWith(PATH)) {
            try {
                tile = Integer.valueOf(path.substring(PATH.length()));
            } catch (NumberFormatException e) {
                // Not one of ours
            }
        }
        if (tile == null || !tiles.contains(tile)) {
            handshake.reject(404);
            return;
        }
        int id = tile;
        handshake.accept().onSuccess(socket -> {
            moles.put(socket, id);
            socket.closeHandler(v -> forget(socket));
            socket.exceptionHandler(e -> forget(socket));
            // A late mole needn't wait for the next frame from the camera
            byte[] frame = latest;
            if (frame != null && !held) {
                send(socket, id, frame);
            }
        });
    }

    /** A new frame has arrived from the camera. */
    public void frame(byte[] frame) {
        latest = frame;
        if (motion != null) {
            motion.observe(frame);
        }
        if (held) {
            return;
        }
        // Hundreds of windows repainting at the camera's frame rate is a lot for the window system and the GPU
        long now = System.nanoTime();
        if (lastBroadcast != 0 && now - lastBroadcast < minIntervalNanos) {
            return;
        }
        lastBroadcast = now;
        sendAll(frame);
    }

    private void sendAll(byte[] frame) {
        try {
            moles.forEach((socket, id) -> send(socket, id, frame));
        } catch (RejectedExecutionException e) {
            // The server is shutting down
        }
    }

    private void forget(ServerWebSocket socket) {
        Integer id = moles.remove(socket);
        if (id != null && motion != null) {
            motion.gone(id);
        }
        lastSent.remove(socket);
        lastOffset.remove(socket);
    }

    private void send(ServerWebSocket socket, int id, byte[] frame) {
        if (socket.isClosed() || socket.writeQueueFull()) {
            return;
        }
        // A mole that has moved to another slot shows that slot's colour
        byte[] colour = pixel(frame, motion != null ? motion.colourSlot(id) : id);
        // A mole whose colour has barely changed (camera noise) has nothing worth repainting
        byte[] previous = lastSent.get(socket);
        if (previous == null || differs(previous, colour)) {
            lastSent.put(socket, colour);
            socket.writeBinaryMessage(Buffer.buffer(colour));
        }
    }

    /** The three bytes of a frame's {@code index}th pixel. */
    static byte[] pixel(byte[] frame, int index) {
        return Arrays.copyOfRange(frame, index * 3, index * 3 + 3);
    }

    private static boolean differs(byte[] a, byte[] b) {
        for (int i = 0; i < a.length; i++) {
            if (Math.abs((a[i] & 0xFF) - (b[i] & 0xFF)) > COLOUR_TOLERANCE) {
                return true;
            }
        }
        return false;
    }

    /** Stops listening and disconnects the moles, which close when they see their video end. */
    public void stop() {
        if (mover != null) {
            mover.interrupt();
        }
        try {
            if (server != null) {
                server.close();
            }
            moles.keySet().forEach(ServerWebSocket::close);
        } catch (RejectedExecutionException e) {
            // Already shut down
        }
        moles.clear();
        lastSent.clear();
        lastOffset.clear();
    }
}
