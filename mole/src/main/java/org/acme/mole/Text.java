package org.acme.mole;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Rectangle;

/** Sizing and placing text in a window. */
final class Text {

    private static final int MIN_SIZE = 6;

    private Text() {
    }

    /**
     * The largest sans-serif font, in whole points, at which the text fits within the given size, or the smallest
     * size tried if nothing fits.
     *
     * @param style {@link Font#PLAIN} or {@link Font#BOLD}
     */
    static Font fit(Graphics g, String text, int maxWidth, int maxHeight, int style) {
        // Text grows with its point size, so binary search for the largest size that fits
        int low = MIN_SIZE;
        int high = Math.max(maxHeight, MIN_SIZE);
        while (low < high) {
            int size = (low + high + 1) / 2;
            FontMetrics metrics = g.getFontMetrics(new Font(Font.SANS_SERIF, style, size));
            if (metrics.stringWidth(text) <= maxWidth && metrics.getHeight() <= maxHeight) {
                low = size;
            } else {
                high = size - 1;
            }
        }
        return new Font(Font.SANS_SERIF, style, low);
    }

    /** Draws the text horizontally centred at the given height, and returns the height below it. */
    static int drawCentred(Graphics g, String text, Font font, Rectangle area, int y) {
        g.setFont(font);
        FontMetrics metrics = g.getFontMetrics();
        g.drawString(text, area.x + (area.width - metrics.stringWidth(text)) / 2, y + metrics.getAscent());
        return y + metrics.getHeight();
    }
}
