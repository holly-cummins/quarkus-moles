package org.acme.controller;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.ServerWebSocket;
import io.vertx.core.http.ServerWebSocketHandshake;

/**
 * A websocket server that hands each mole the part of the video behind its tile. The moles tile the camera's picture:
 * the mole at the top left of the grid shows the top left of the frame, and so on.
 * <p>
 * A mole connects to {@code /video/<tile id>} and receives one binary message per frame, holding just its tile's
 * pixels. A mole whose connection is backed up (a JVM mole still starting, say) skips frames rather than holding up the
 * other moles or the camera.
 */
public class VideoFeed {

    static final String PATH = "/video/";

    private final int left;
    private final int top;
    private final int frameWidth;
    private final Map<Integer, Tile> tiles = new ConcurrentHashMap<>();
    private final Map<ServerWebSocket, Tile> moles = new ConcurrentHashMap<>();
    private final int columns;
    private final boolean colours;
    private final Map<ServerWebSocket, byte[]> lastSent = new ConcurrentHashMap<>();
    private volatile byte[] latest;
    private HttpServer server;

    /**
     * @param grid       the layout of the moles
     * @param frameWidth the width of the frames the camera produces, which is the width of the grid
     */
    public VideoFeed(Grid grid, int frameWidth) {
        this.left = grid.left();
        this.top = grid.top();
        this.frameWidth = frameWidth;
        this.columns = grid.columns();
        this.colours = false;
        grid.tiles().forEach(tile -> tiles.put(tile.id(), tile));
    }

    private VideoFeed(Grid grid) {
        this.left = grid.left();
        this.top = grid.top();
        this.frameWidth = grid.columns();
        this.columns = grid.columns();
        this.colours = true;
        grid.tiles().forEach(tile -> tiles.put(tile.id(), tile));
    }

    /**
     * A feed of colours rather than pictures: the frames are one pixel for each mole, row by row, and each mole gets
     * its own pixel, three bytes.
     */
    public static VideoFeed colours(Grid grid) {
        return new VideoFeed(grid);
    }

    /** The width and height of the video that covers the grid: the tiles and the gaps between them. */
    public static int[] videoSize(Grid grid) {
        return new int[] { grid.columns() * grid.tileWidth() + (grid.columns() - 1) * grid.gap(),
                grid.rows() * grid.tileHeight() + (grid.rows() - 1) * grid.gap() };
    }

    /** The URL a mole shows tile {@code id}'s video from. */
    public static String url(int port, int id) {
        return "ws://127.0.0.1:" + port + PATH + id;
    }

    /** Starts listening, on this machine only, and returns the port. Port 0 picks a free one. */
    public int listen(Vertx vertx, int port) throws InterruptedException, ExecutionException {
        server = vertx.createHttpServer().webSocketHandshakeHandler(this::handshake)
                .listen(port, "127.0.0.1").toCompletionStage().toCompletableFuture().get();
        return server.actualPort();
    }

    /** Accepts a mole that asks for a tile that exists, and turns the rest away. */
    private void handshake(ServerWebSocketHandshake handshake) {
        Tile tile = null;
        String path = handshake.path();
        if (path.startsWith(PATH)) {
            try {
                tile = tiles.get(Integer.parseInt(path.substring(PATH.length())));
            } catch (NumberFormatException e) {
                // Not one of ours
            }
        }
        if (tile == null) {
            handshake.reject(404);
            return;
        }
        Tile moleTile = tile;
        handshake.accept().onSuccess(socket -> {
            moles.put(socket, moleTile);
            socket.closeHandler(v -> forget(socket));
            socket.exceptionHandler(e -> forget(socket));
            // A late mole needn't wait for the next frame from the camera
            byte[] frame = latest;
            if (frame != null) {
                send(socket, moleTile, frame);
            }
        });
    }

    /** A new frame has arrived from the camera. */
    public void frame(byte[] frame) {
        latest = frame;
        try {
            moles.forEach((socket, tile) -> send(socket, tile, frame));
        } catch (RejectedExecutionException e) {
            // The server is shutting down
        }
    }

    private void forget(ServerWebSocket socket) {
        moles.remove(socket);
        lastSent.remove(socket);
    }

    private void send(ServerWebSocket socket, Tile tile, byte[] frame) {
        if (socket.isClosed() || socket.writeQueueFull()) {
            return;
        }
        if (colours) {
            byte[] colour = crop(frame, frameWidth, tile.id() % columns, tile.id() / columns, 1, 1);
            // A mole whose colour hasn't changed has nothing new to paint
            if (!Arrays.equals(colour, lastSent.put(socket, colour))) {
                socket.writeBinaryMessage(Buffer.buffer(colour));
            }
        } else {
            socket.writeBinaryMessage(Buffer.buffer(
                    crop(frame, frameWidth, tile.x() - left, tile.y() - top, tile.width(), tile.height())));
        }
    }

    /** Stops listening and disconnects the moles, which close when they see their video end. */
    public void stop() {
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
    }

    /**
     * Copies a rectangle out of a frame of 3-byte pixels.
     *
     * @param frameWidth the frame's width in pixels
     */
    static byte[] crop(byte[] frame, int frameWidth, int x, int y, int width, int height) {
        byte[] part = new byte[width * height * 3];
        for (int row = 0; row < height; row++) {
            System.arraycopy(frame, ((y + row) * frameWidth + x) * 3, part, row * width * 3, width * 3);
        }
        return part;
    }
}
