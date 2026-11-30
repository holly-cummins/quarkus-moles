package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class RippleTest {

    /** 7 x 7 tiles of 100 x 100, touching, from the top left of the screen: the middle one, 24, is at 300-400. */
    private final Grid grid = new Grid(7, 7, 100, 100, 0, 0, 0);
    private final AtomicReference<double[]> pointer = new AtomicReference<>();
    private final Ripple ripple = new Ripple(grid, pointer::get, Ripple.Tuning.DEFAULT);

    private void run(double seconds) {
        for (double t = 0; t < seconds; t += 1 / 30.0) {
            ripple.step(1 / 30.0);
        }
    }

    @Test
    void withNoPointerNothingMoves() {
        run(1);
        for (int id = 0; id < 49; id++) {
            assertArrayEquals(new int[] { 0, 0 }, ripple.offset(id));
        }
    }

    @Test
    void aMoleRunsAwayFromThePointer() {
        // Just left of the middle of tile 24
        pointer.set(new double[] { 330, 350 });
        run(1);
        int[] offset = ripple.offset(24);
        assertTrue(offset[0] > 20, "moved right, away from the pointer: " + offset[0]);
    }

    @Test
    void theNeighboursAreDraggedAlong() {
        pointer.set(new double[] { 330, 350 });
        run(0.3);
        // Tile 25, right of 24 and beyond the pointer's reach, gets pushed by 24
        assertTrue(ripple.offset(25)[0] > 0, "neighbour moved: " + ripple.offset(25)[0]);
    }

    @Test
    void nothingGoesFurtherThanTheMaximum() {
        pointer.set(new double[] { 349, 350 });
        run(3);
        for (int id = 0; id < 49; id++) {
            int[] offset = ripple.offset(id);
            assertTrue(Math.hypot(offset[0], offset[1]) <= Ripple.Tuning.DEFAULT.maxReach() * 100 + 1, id + ": " + offset[0]);
        }
    }

    @Test
    void whenThePointerGoesTheRippleSettles() {
        pointer.set(new double[] { 330, 350 });
        run(1);
        pointer.set(null);
        run(5);
        for (int id = 0; id < 49; id++) {
            assertArrayEquals(new int[] { 0, 0 }, ripple.offset(id), "tile " + id);
        }
    }
}
