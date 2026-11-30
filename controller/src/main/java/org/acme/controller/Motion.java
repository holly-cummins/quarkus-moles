package org.acme.controller;

/** How the moles' windows move about their tiles: where each window is, frame by frame. */
interface Motion {

    /** Moves time on. */
    void step(double seconds);

    /** Where tile {@code id}'s window is now, as an offset from its tile in pixels, right and down. */
    int[] offset(int id);

    /**
     * What to send tile {@code id}'s mole now; the feed sends it only if it differs from the last. By default, the
     * window's offset: four bytes, x then y, as signed 16-bit numbers.
     */
    default byte[] message(int id) {
        int[] offset = offset(id);
        return new byte[] { (byte) (offset[0] >> 8), (byte) offset[0], (byte) (offset[1] >> 8), (byte) offset[1] };
    }

    /** What a mole is taken to have been sent before anything is: by default, that its window is at its tile. */
    default byte[] initialMessage() {
        return new byte[4];
    }

    /** Takes in a camera frame, a pixel per slot, for motion that follows the picture; by default, ignores it. */
    default void observe(byte[] frame) {
    }

    /** Which slot's colour tile {@code id}'s mole shows: by default, its own. */
    default int colourSlot(int id) {
        return id;
    }

    /** Tile {@code id}'s mole has gone. */
    default void gone(int id) {
    }
}
