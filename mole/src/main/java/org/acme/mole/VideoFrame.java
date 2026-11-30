package org.acme.mole;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletionStage;

/**
 * The latest frame of the video the controller sends over a websocket. Each binary message is one frame: three bytes
 * per pixel (blue, green, red), row by row, which is how a {@link BufferedImage#TYPE_3BYTE_BGR} image holds its
 * pixels, so a frame is copied straight into the image. A message may arrive in several fragments.
 */
final class VideoFrame {

    private final byte[] incoming;
    private final BufferedImage image;
    private final byte[] pixels;
    private int filled;
    private boolean any;

    VideoFrame(int width, int height) {
        this.incoming = new byte[width * height * 3];
        this.image = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
        this.pixels = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
    }

    /**
     * Connects to the controller's video feed for this mole.
     *
     * @param onFrame called after each frame, on the websocket's thread
     * @param onEnd   called once if the connection fails or closes, as the controller has gone
     */
    void connect(URI uri, Runnable onFrame, Runnable onEnd) {
        HttpClient.newHttpClient().newWebSocketBuilder().buildAsync(uri, new WebSocket.Listener() {
            @Override
            public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
                int size = data.remaining();
                if (size > incoming.length - filled) {
                    filled = 0; // Not a frame of the size we were promised; wait for the next message
                } else {
                    data.get(incoming, filled, size);
                    filled += size;
                    if (last) {
                        if (filled == incoming.length) {
                            synchronized (VideoFrame.this) {
                                System.arraycopy(incoming, 0, pixels, 0, pixels.length);
                                any = true;
                            }
                            onFrame.run();
                        }
                        filled = 0;
                    }
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                onEnd.run();
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                onEnd.run();
            }
        }).whenComplete((webSocket, error) -> {
            if (error != null) {
                onEnd.run();
            }
        });
    }

    /** Draws the latest frame, scaled to fill the area, or nothing if no frame has arrived yet. */
    synchronized void paint(Graphics2D g, Rectangle area) {
        if (any && pixels.length == 3) {
            // A single colour needs no scaling
            g.setColor(new Color(pixels[2] & 0xff, pixels[1] & 0xff, pixels[0] & 0xff));
            g.fillRect(area.x, area.y, area.width, area.height);
        } else if (any) {
            g.drawImage(image, area.x, area.y, area.width, area.height, null);
        }
    }
}
