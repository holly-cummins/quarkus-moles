package org.acme.mole.feed;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;

/**
 * Molecam's feed: the controller sends each mole its pixel of the picture over a websocket, three bytes (blue,
 * green, red) per message. It may also send where to put the mole's window, as an offset from its tile: four bytes,
 * two signed 16-bit numbers (x then y, in pixels, big-endian). A message may arrive in several fragments.
 */
public final class ColourFeed {

    /** What a mole prints on its own line once its window is up, so the controller knows. */
    public static final String READY = "mole-ready";

    /** A mole's background, and the colour it shows until the first frame arrives, as 0xRRGGBB: black. */
    public static final int BACKGROUND = 0x000000;

    private ColourFeed() {
    }

    /** Takes a window offset from the feed. */
    @FunctionalInterface
    public interface OffsetConsumer {
        void accept(int dx, int dy);
    }

    /** Tells the controller the mole is up. */
    public static void ready() {
        System.out.println(READY);
        System.out.flush();
    }

    /**
     * Connects to the controller's feed for this mole.
     *
     * @param onColour called with each colour, as 0xRRGGBB, on the websocket's thread
     * @param onEnd    called once if the connection fails or closes, as the controller has gone
     */
    public static void connect(URI uri, IntConsumer onColour, Runnable onEnd) {
        connect(uri, onColour, (dx, dy) -> {
        }, onEnd);
    }

    /**
     * Connects to the controller's feed for this mole, taking window offsets too.
     *
     * @param onOffset called with each offset of the window from its tile, in pixels, on the websocket's thread
     */
    public static void connect(URI uri, IntConsumer onColour, OffsetConsumer onOffset, Runnable onEnd) {
        AtomicBoolean ended = new AtomicBoolean();
        Runnable end = () -> {
            if (ended.compareAndSet(false, true)) {
                onEnd.run();
            }
        };
        byte[] message = new byte[4];
        HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(uri, new WebSocket.Listener() {
            private int filled;

            @Override
            public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
                int size = data.remaining();
                if (size > message.length - filled) {
                    filled = -message.length; // Not one of ours; skip to the end of the message
                } else if (filled >= 0) {
                    data.get(message, filled, size);
                    filled += size;
                }
                if (last) {
                    if (filled == 3) {
                        onColour.accept((message[2] & 0xff) << 16 | (message[1] & 0xff) << 8 | message[0] & 0xff);
                    } else if (filled == 4) {
                        onOffset.accept((short) (message[0] << 8 | message[1] & 0xff),
                                (short) (message[2] << 8 | message[3] & 0xff));
                    }
                    filled = 0;
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                end.run();
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                end.run();
            }
        }).whenComplete((webSocket, error) -> {
            if (error != null) {
                end.run();
            }
        });
    }
}
