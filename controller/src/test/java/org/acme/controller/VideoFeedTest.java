package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import io.vertx.core.Vertx;
import org.junit.jupiter.api.Test;

class VideoFeedTest {

    @Test
    void aMoleGetsItsOwnPixel() {
        assertArrayEquals(new byte[] { 4, 5, 6 }, VideoFeed.pixel(new byte[] { 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 5, 6 }, 3));
    }

    @Test
    void videoCoversTilesAndGaps() {
        Grid grid = Grid.fit(4, 420, 220, 1.0, 20);
        int[] size = VideoFeed.videoSize(grid);
        assertEquals(grid.tileWidth() * 2 + 20, size[0]);
        assertEquals(grid.tileHeight() * 2 + 20, size[1]);
    }

    @Test
    void unknownTilesAreRejected() throws Exception {
        Vertx vertx = Vertx.vertx();
        VideoFeed feed = new VideoFeed(new Grid(1, 1, 2, 2, 0, 0, 0));
        try {
            int port = feed.listen(vertx, 0);
            var attempt = HttpClient.newHttpClient().newWebSocketBuilder()
                    .buildAsync(URI.create(VideoFeed.url(port, 9)), new WebSocket.Listener() {
                    });
            try {
                attempt.get(5, TimeUnit.SECONDS);
                throw new AssertionError("Connected to a tile that doesn't exist");
            } catch (java.util.concurrent.ExecutionException expected) {
                // Rejected
            }
        } finally {
            feed.stop();
            vertx.close();
        }
    }

    @Test
    void eachMoleGetsItsPixelOverItsWebsocket() throws Exception {
        Vertx vertx = Vertx.vertx();
        VideoFeed feed = new VideoFeed(new Grid(2, 2, 10, 10, 0, 0, 0));
        try {
            int port = feed.listen(vertx, 0);
            CompletableFuture<byte[]> received = new CompletableFuture<>();
            HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(VideoFeed.url(port, 3)),
                    new WebSocket.Listener() {
                        @Override
                        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                            byte[] bytes = new byte[data.remaining()];
                            data.get(bytes);
                            received.complete(bytes);
                            ws.request(1);
                            return null;
                        }
                    }).get(5, TimeUnit.SECONDS);
            Thread.sleep(300);
            // A 2x2 picture, one pixel per mole; mole 3 is the bottom right
            feed.frame(new byte[] { 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 5, 6 });
            assertArrayEquals(new byte[] { 4, 5, 6 }, received.get(5, TimeUnit.SECONDS));
        } finally {
            feed.stop();
            vertx.close();
        }
    }

    @Test
    void aHeldFeedSendsNothingUntilReleased() throws Exception {
        Vertx vertx = Vertx.vertx();
        VideoFeed feed = new VideoFeed(new Grid(2, 2, 10, 10, 0, 0, 0));
        try {
            int port = feed.listen(vertx, 0);
            feed.hold();
            CompletableFuture<byte[]> received = new CompletableFuture<>();
            HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(VideoFeed.url(port, 3)),
                    new WebSocket.Listener() {
                        @Override
                        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                            byte[] bytes = new byte[data.remaining()];
                            data.get(bytes);
                            received.complete(bytes);
                            ws.request(1);
                            return null;
                        }
                    }).get(5, TimeUnit.SECONDS);
            Thread.sleep(300);
            feed.frame(new byte[] { 1, 1, 1, 2, 2, 2, 3, 3, 3, 4, 5, 6 });
            Thread.sleep(300);
            assertFalse(received.isDone());
            feed.release();
            assertArrayEquals(new byte[] { 4, 5, 6 }, received.get(5, TimeUnit.SECONDS));
        } finally {
            feed.stop();
            vertx.close();
        }
    }

    @Test
    void aWobblingFeedSendsEachMoleItsOffsetToo() throws Exception {
        Vertx vertx = Vertx.vertx();
        Grid grid = new Grid(3, 1, 40, 40, 0, 0, 0);
        VideoFeed feed = new VideoFeed(grid, 1000, new Wobble(grid));
        try {
            int port = feed.listen(vertx, 0);
            CompletableFuture<byte[]> offset = new CompletableFuture<>();
            HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(URI.create(VideoFeed.url(port, 2)),
                    new WebSocket.Listener() {
                        @Override
                        public CompletionStage<?> onBinary(WebSocket ws, ByteBuffer data, boolean last) {
                            if (data.remaining() == 4) {
                                byte[] bytes = new byte[4];
                                data.get(bytes);
                                offset.complete(bytes);
                            }
                            ws.request(1);
                            return null;
                        }
                    }).get(5, TimeUnit.SECONDS);
            Thread.sleep(300);
            feed.frame(new byte[9]);
            ByteBuffer received = ByteBuffer.wrap(offset.get(5, TimeUnit.SECONDS));
            // Tile 2 is right of the middle, so it only moves sideways, by at most a quarter of a tile
            short dx = received.getShort();
            assertEquals(0, received.getShort());
            assertTrue(Math.abs(dx) <= 10, "dx " + dx);
        } finally {
            feed.stop();
            vertx.close();
        }
    }
}
