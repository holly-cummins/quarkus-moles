package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class WobbleTest {

    /** 5 x 5 tiles of 40 x 40: the middle one is tile 12, and the wave is at most 10 pixels. */
    private final Wobble wobble = new Wobble(new Grid(5, 5, 40, 40, 0, 0, 0));

    @Test
    void theMiddleStaysPut() {
        wobble.step(0.3);
        assertArrayEquals(new int[] { 0, 0 }, wobble.offset(12));
    }

    @Test
    void molesMoveOutFromTheMiddleAndBack() {
        // Tile 14 is two to the right of the middle: it moves only sideways
        wobble.step(0.25);
        int[] offset = wobble.offset(14);
        assertEquals(0, offset[1]);
        assertNotEquals(0, offset[0]);
        // Half a period later, it has swung the other way
        wobble.step(Wobble.PERIOD_SECONDS / 2);
        assertEquals(-offset[0], wobble.offset(14)[0]);
    }

    @Test
    void noMoleMovesMoreThanAQuarterOfATile() {
        for (double t = 0; t < 2; t += 0.05) {
            wobble.step(0.05);
            for (int id = 0; id < 25; id++) {
                int[] offset = wobble.offset(id);
                assertTrue(Math.hypot(offset[0], offset[1]) <= 10.5, id + " at " + t);
            }
        }
    }
}
