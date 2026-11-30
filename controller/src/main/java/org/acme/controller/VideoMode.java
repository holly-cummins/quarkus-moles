package org.acme.controller;

/** What the moles show of the webcam. */
public enum VideoMode {

    /**
     * Each mole shows one colour: the average of the part of the picture behind it. ffmpeg shrinks every frame to one
     * pixel per mole, so each mole is sent just three bytes per frame, and there can be a lot of moles.
     */
    COLOUR,

    /** Each mole shows its part of the picture at full size, so a few moles together show a sharp picture. */
    VIDEO
}
