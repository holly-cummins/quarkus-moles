package org.acme.mole;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;

import org.acme.mole.feed.EntranceAnimation;
import org.acme.mole.feed.EntranceConfig;

/**
 * Draws a replacement mole's entrance, which {@link EntranceAnimation} works out. A background thread asks for a
 * repaint every frame; the window's paint method draws the entrance as it stands at that moment, so all drawing stays
 * on the AWT event thread.
 */
final class Entrance {

    private final EntranceAnimation animation;
    private final Component component;

    Entrance(EntranceConfig config, Component component, Color background) {
        this.animation = new EntranceAnimation(config, background.getRGB() & 0xFFFFFF);
        this.component = component;
    }

    /** Starts the animation; call once the window is showing. */
    void start() {
        animation.start(component::isDisplayable, component::repaint);
    }

    /** Whether the entrance is still animating, so the window should paint off screen first to avoid flicker. */
    boolean running() {
        return animation.running();
    }

    /** The window's background colour at this point in the entrance. */
    Color background() {
        return new Color(animation.background());
    }

    /** Draws the rings that are spreading at the moment; call from the window's paint method, before the contents. */
    void paint(Graphics2D g, Rectangle area) {
        int centreX = area.x + area.width / 2;
        int centreY = area.y + area.height / 2;
        Color colour = new Color(animation.rippleColour());
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (EntranceAnimation.Ring ring : animation.rings(area.width, area.height)) {
            g.setColor(new Color(colour.getRed(), colour.getGreen(), colour.getBlue(), ring.alpha()));
            g.setStroke(new BasicStroke((float) ring.lineWidth()));
            g.drawOval(centreX - ring.radius(), centreY - ring.radius(), ring.radius() * 2, ring.radius() * 2);
        }
        g.setStroke(new BasicStroke(1));
    }
}
