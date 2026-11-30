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
        assertArrayEquals(new int[] { 0, 0 }, wobble.offset(12, 0.3));
    }

    @Test
    void molesMoveOutFromTheMiddleAndBack() {
        // Tile 14 is two to the right of the middle: it moves only sideways
        int[] offset = wobble.offset(14, 0.25);
        assertEquals(0, offset[1]);
        assertNotEquals(0, offset[0]);
        // Half a period later, it has swung the other way
        assertEquals(-offset[0], wobble.offset(14, 0.25 + Wobble.PERIOD_SECONDS / 2)[0]);
    }

    @Test
    void noMoleMovesMoreThanAQuarterOfATile() {
        for (int id = 0; id < 25; id++) {
            for (double t = 0; t < 2; t += 0.05) {
                int[] offset = wobble.offset(id, t);
                assertTrue(Math.hypot(offset[0], offset[1]) <= 10.5, id + " at " + t);
            }
        }
    }
}
