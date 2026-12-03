package org.acme.mole.swt;

import org.acme.mole.feed.Colours;
import org.eclipse.swt.graphics.Color;

/** Converts 0xRRGGBB colours to SWT's. */
final class SwtColours {

    private SwtColours() {
    }

    static Color of(int rgb) {
        return new Color(Colours.red(rgb), Colours.green(rgb), Colours.blue(rgb));
    }
}
