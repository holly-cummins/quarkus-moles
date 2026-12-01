package org.acme.mole;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * A replacement mole's entrance: the background flashes and fades back to its usual colour, while rings ripple out
 * from the centre. It only animates a window that has already been shown, so it never delays the first paint.
 * <p>
 * A background thread asks for a repaint every frame; the window's paint method draws the entrance as it stands at
 * that moment, so all drawing stays on the AWT event thread.
 */
final class Entrance {

    private final EntranceConfig config;
    private final Component component;
    private final Color background;
    private final Color flashColour;
    private final Color rippleColour;
    private final long totalMillis;
    private volatile long startNanos;
    private volatile boolean started;

    Entrance(EntranceConfig config, Component component, Color background) {
        this.config = config;
        this.component = component;
        this.background = background;
        this.flashColour = parseColour(config.flash().colour());
        this.rippleColour = parseColour(config.ripples().colour());
        EntranceConfig.Ripples ripples = config.ripples();
        long rippleMillis = ripples.count() > 0 ? ripples.millis() + (long) (ripples.count() - 1) * ripples.intervalMillis() : 0;
        this.totalMillis = Math.max(config.flash().millis(), rippleMillis);
    }

    /** Starts the animation; call once the window is showing. */
    void start() {
        if (totalMillis <= 0) {
            return;
        }
        startNanos = System.nanoTime();
        started = true;
        long frameNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(1, config.frameMillis()));
        Thread.ofPlatform().daemon().name("mole-entrance").start(() -> {
            while (component.isDisplayable()) {
                component.repaint();
                if (elapsedMillis() >= totalMillis) {
                    return;
                }
                LockSupport.parkNanos(frameNanos);
            }
        });
    }

    /** Whether the entrance is still animating, so the window should paint off screen first to avoid flicker. */
    boolean running() {
        return elapsedMillis() < totalMillis;
    }

    /** The window's background colour at this point in the entrance. */
    Color background() {
        if (!started || config.flash().millis() <= 0) {
            return background;
        }
        double progress = Math.min(1, elapsedMillis() / config.flash().millis());
        return blend(flashColour, background, easeOut(progress));
    }

    /** Draws the rings that are spreading at the moment; call from the window's paint method, before the contents. */
    void paint(Graphics2D g, Rectangle area) {
        EntranceConfig.Ripples ripples = config.ripples();
        double elapsed = elapsedMillis();
        if (elapsed >= totalMillis || ripples.count() <= 0 || ripples.millis() <= 0) {
            return;
        }
        int centreX = area.x + area.width / 2;
        int centreY = area.y + area.height / 2;
        double maxRadius = Math.hypot(area.width, area.height) / 2;
        double maxWidth = Math.min(area.width, area.height) * ripples.widthPercent() / 100.0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int ring = 0; ring < ripples.count(); ring++) {
            double t = (elapsed - (double) ring * ripples.intervalMillis()) / ripples.millis();
            if (t <= 0 || t >= 1) {
                continue;
            }
            int radius = (int) (easeOut(t) * maxRadius);
            g.setColor(new Color(rippleColour.getRed(), rippleColour.getGreen(), rippleColour.getBlue(),
                    (int) (255 * (1 - t))));
            g.setStroke(new BasicStroke(Math.max(1, (float) ((1 - t) * maxWidth))));
            g.drawOval(centreX - radius, centreY - radius, radius * 2, radius * 2);
        }
        g.setStroke(new BasicStroke(1));
    }

    private double elapsedMillis() {
        return started ? Math.min(totalMillis, (System.nanoTime() - startNanos) / 1e6) : totalMillis;
    }

    private static double easeOut(double progress) {
        return 1 - Math.pow(1 - progress, 3);
    }

    private static Color blend(Color from, Color to, double amount) {
        return new Color(
                (int) Math.round(from.getRed() + (to.getRed() - from.getRed()) * amount),
                (int) Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * amount),
                (int) Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * amount));
    }

    /** Parses a hex colour such as {@code #4695EB}; the {@code #} is optional. */
    static Color parseColour(String hex) {
        String digits = hex.startsWith("#") ? hex.substring(1) : hex;
        if (!digits.matches("[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("Colours are six hex digits, as in #4695EB, not " + hex);
        }
        return new Color(Integer.parseInt(digits, 16));
    }
}
