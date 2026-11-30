package org.acme.mole.feed;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;

/**
 * Molecam's colour mode, for moles that show nothing but a colour: the controller sends each mole one pixel per
 * message over a websocket, three bytes (blue, green, red). A message may arrive in several fragments.
 */
public final class ColourFeed {

    /** What a mole prints on its own line once its window is up, so the controller knows. */
    public static final String READY = "mole-ready";

    /** The colour a mole shows until the first frame arrives, as 0xRRGGBB. */
    public static final int MOLE_BROWN = 0x8B5A2B;

    private ColourFeed() {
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
        AtomicBoolean ended = new AtomicBoolean();
        Runnable end = () -> {
            if (ended.compareAndSet(false, true)) {
                onEnd.run();
            }
        };
        byte[] pixel = new byte[3];
        HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(uri, new WebSocket.Listener() {
            private int filled;

            @Override
            public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
                int size = data.remaining();
                if (size > pixel.length - filled) {
                    filled = 0; // Not a single pixel; wait for the next message
                } else {
                    data.get(pixel, filled, size);
                    filled += size;
                    if (last) {
                        if (filled == pixel.length) {
                            onColour.accept((pixel[2] & 0xff) << 16 | (pixel[1] & 0xff) << 8 | pixel[0] & 0xff);
                        }
                        filled = 0;
                    }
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
