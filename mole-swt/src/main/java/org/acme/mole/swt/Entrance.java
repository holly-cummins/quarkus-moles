package org.acme.mole.swt;

import org.acme.mole.feed.EntranceAnimation;
import org.acme.mole.feed.EntranceConfig;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Shell;

/**
 * Draws a replacement mole's entrance, which {@link EntranceAnimation} works out. A background thread asks for a
 * redraw every frame; the window's paint listener draws the entrance as it stands at that moment, so all drawing
 * stays on the user interface thread.
 */
final class Entrance {

    private final EntranceAnimation animation;
    private final Shell shell;

    /** @param background the window's usual background, as 0xRRGGBB */
    Entrance(EntranceConfig config, Shell shell, int background) {
        this.animation = new EntranceAnimation(config, background);
        this.shell = shell;
    }

    /** Starts the animation; call once the window is showing. */
    void start() {
        animation.start(() -> !shell.isDisposed(), () -> shell.getDisplay().asyncExec(() -> {
            if (!shell.isDisposed()) {
                shell.redraw();
            }
        }));
    }

    /** The window's background colour at this point in the entrance, as 0xRRGGBB. */
    int background() {
        return animation.background();
    }

    /** Draws the rings that are spreading at the moment; call from the paint listener, before the contents. */
    void paint(GC gc, Rectangle area) {
        int centreX = area.x + area.width / 2;
        int centreY = area.y + area.height / 2;
        int rgb = animation.rippleColour();
        Color colour = new Color(rgb >> 16 & 0xff, rgb >> 8 & 0xff, rgb & 0xff);
        gc.setAntialias(SWT.ON);
        gc.setForeground(colour);
        for (EntranceAnimation.Ring ring : animation.rings(area.width, area.height)) {
            gc.setAlpha(ring.alpha());
            gc.setLineWidth((int) Math.round(ring.lineWidth()));
            gc.drawOval(centreX - ring.radius(), centreY - ring.radius(), ring.radius() * 2, ring.radius() * 2);
        }
        gc.setAlpha(255);
        gc.setLineWidth(1);
        colour.dispose();
    }
}
