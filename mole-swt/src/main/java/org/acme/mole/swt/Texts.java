package org.acme.mole.swt;

import org.acme.mole.feed.GameLayout;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.FontData;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;

/** Sizing and placing text in a window. */
final class Texts {

    private Texts() {
    }

    /**
     * The largest font, in whole points, at which the text fits within the given size, or the smallest size tried if
     * nothing fits. The caller owns the font.
     *
     * @param style {@link SWT#NORMAL} or {@link SWT#BOLD}
     */
    static Font fit(Display display, GC gc, String text, int maxWidth, int maxHeight, int style) {
        String name = display.getSystemFont().getFontData()[0].getName();
        int size = GameLayout.largestFit(maxHeight, trialSize -> {
            Font trial = new Font(display, new FontData(name, trialSize, style));
            gc.setFont(trial);
            Point extent = gc.textExtent(text);
            trial.dispose();
            return extent.x <= maxWidth && extent.y <= maxHeight;
        });
        return new Font(display, new FontData(name, size, style));
    }

    /** Draws the text horizontally centred at the given height, and returns the height below it. */
    static int drawCentred(GC gc, String text, Font font, Rectangle area, int y) {
        gc.setFont(font);
        Point extent = gc.textExtent(text);
        gc.drawText(text, area.x + (area.width - extent.x) / 2, y, SWT.DRAW_TRANSPARENT);
        return y + extent.y;
    }
}
