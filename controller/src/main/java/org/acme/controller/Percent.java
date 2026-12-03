package org.acme.controller;

/** Percentages, which the options and layouts use for fractions of a screen, a tile or a board. */
final class Percent {

    /** All of it. */
    static final int MAX = 100;

    private Percent() {
    }

    /** {@code value} scaled by {@code percent}. */
    static int of(int value, int percent) {
        return value * percent / MAX;
    }
}
