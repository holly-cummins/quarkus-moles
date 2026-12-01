package org.acme.mole.feed;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * A replacement mole's entrance: the background flashes and fades back to its usual colour, while rings ripple out
 * from the centre. This works out how it looks at any moment; the mole's toolkit draws it. It only animates a window
 * that has already been shown, so it never delays the first paint.
 * <p>
 * A background thread asks for a repaint every frame, and the window's paint method draws the entrance as it stands at
 * that moment, so all drawing stays on the toolkit's own thread.
 */
public final class EntranceAnimation {

    /** A ring at one moment: its radius and line width in pixels, and its opacity from 0 to 255. */
    public record Ring(int radius, double lineWidth, int alpha) {
    }

    private final EntranceConfig config;
    private final int background;
    private final int flashColour;
    private final int rippleColour;
    private final long totalMillis;
    private volatile long startNanos;
    private volatile boolean started;

    /** @param background the window's usual background, as 0xRRGGBB */
    public EntranceAnimation(EntranceConfig config, int background) {
        this.config = config;
        this.background = background;
        this.flashColour = Colours.parse(config.flash().colour());
        this.rippleColour = Colours.parse(config.ripples().colour());
        EntranceConfig.Ripples ripples = config.ripples();
        long rippleMillis = ripples.count() > 0 ? ripples.millis() + (long) (ripples.count() - 1) * ripples.intervalMillis() : 0;
        this.totalMillis = Math.max(config.flash().millis(), rippleMillis);
    }

    /**
     * Starts the animation; call once the window is showing.
     *
     * @param showing        whether the window is still there; the animation stops when it isn't
     * @param requestRepaint asks the window to paint again, from any thread
     */
    public void start(BooleanSupplier showing, Runnable requestRepaint) {
        if (totalMillis <= 0) {
            return;
        }
        startNanos = System.nanoTime();
        started = true;
        long frameNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1, config.frameMillis()));
        Thread.ofPlatform().daemon().name("mole-entrance").start(() -> {
            while (showing.getAsBoolean()) {
                requestRepaint.run();
                if (elapsedMillis() >= totalMillis) {
                    return;
                }
                LockSupport.parkNanos(frameNanos);
            }
        });
    }

    /** Whether the entrance is still animating, so the window should paint off screen first to avoid flicker. */
    public boolean running() {
        return elapsedMillis() < totalMillis;
    }

    /** The window's background colour at this point in the entrance, as 0xRRGGBB. */
    public int background() {
        if (!started || config.flash().millis() <= 0) {
            return background;
        }
        double progress = Math.min(1, elapsedMillis() / config.flash().millis());
        return Colours.blend(flashColour, background, easeOut(progress));
    }

    /** The colour of the rings, as 0xRRGGBB. */
    public int rippleColour() {
        return rippleColour;
    }

    /** The rings that are spreading at the moment, in a window of the given size; they are centred on it. */
    public List<Ring> rings(int width, int height) {
        EntranceConfig.Ripples ripples = config.ripples();
        double elapsed = elapsedMillis();
        List<Ring> rings = new ArrayList<>();
        if (elapsed >= totalMillis || ripples.count() <= 0 || ripples.millis() <= 0) {
            return rings;
        }
        double maxRadius = Math.hypot(width, height) / 2;
        double maxWidth = Math.min(width, height) * ripples.widthPercent() / 100.0;
        for (int ring = 0; ring < ripples.count(); ring++) {
            double t = (elapsed - (double) ring * ripples.intervalMillis()) / ripples.millis();
            if (t <= 0 || t >= 1) {
                continue;
            }
            rings.add(new Ring((int) (easeOut(t) * maxRadius), Math.max(1, (1 - t) * maxWidth), (int) (255 * (1 - t))));
        }
        return rings;
    }

    private double elapsedMillis() {
        return started ? Math.min(totalMillis, (System.nanoTime() - startNanos) / 1e6) : totalMillis;
    }

    private static double easeOut(double progress) {
        return 1 - Math.pow(1 - progress, 3);
    }
}
