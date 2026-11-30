package org.acme.controller;

/** How the moles' windows move about their tiles: where each window is, frame by frame. */
interface Motion {

    /** Moves time on. */
    void step(double seconds);

    /** Where tile {@code id}'s window is now, as an offset from its tile in pixels, right and down. */
    int[] offset(int id);
}
