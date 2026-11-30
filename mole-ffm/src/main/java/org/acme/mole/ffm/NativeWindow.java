package org.acme.mole.ffm;

import java.util.Locale;

/** A window of a single colour, made with the operating system's own API. */
interface NativeWindow {

    static NativeWindow forThisOs() {
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        if (os.contains("mac")) {
            return new AppKitWindow();
        }
        if (os.contains("linux")) {
            return new X11Window();
        }
        throw new UnsupportedOperationException("The FFM mole runs on macOS and Linux, not " + os);
    }

    /**
     * Opens the window, on the thread that will {@link #run} it, and returns once the window system has it on the
     * screen.
     *
     * @param x      from the left of the main screen, as AWT measures it
     * @param y      from the top of the main screen, as AWT measures it
     * @param colour as 0xRRGGBB
     */
    void open(int x, int y, int width, int height, Style style, String title, int colour);

    /**
     * How the window looks round its edge.
     *
     * @param borderless no title bar or frame
     * @param shadow     the window system draws a shadow round it, where it can
     * @param outline    a thin dark line just inside its edge, so tiles that touch still look like separate windows
     */
    record Style(boolean borderless, boolean shadow, boolean outline) {
    }

    /** Changes the window's colour, from any thread. */
    void setColour(int rgb);

    /** Moves the window this far from where it opened, in pixels, right and down, from any thread. */
    void offset(int dx, int dy);

    /** Closes the window, from any thread, and stops the mole. */
    void close();

    /** Runs the window, on the thread that opened it, until it is closed. */
    void run();
}
