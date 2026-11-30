package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class PointerRelayTest {

    /** 7 x 7 tiles of 100 x 100: the middle one, 24, is at 300-400. */
    private final Grid grid = new Grid(7, 7, 100, 100, 0, 0, 0);
    private final AtomicReference<double[]> pointer = new AtomicReference<>();
    private final PointerRelay relay = new PointerRelay(grid, pointer::get, 0.8);

    private static final byte[] GONE = { 'P', (byte) 0x80, 0, (byte) 0x80, 0 };

    @Test
    void onlyTheMolesNearThePointerHearOfIt() {
        pointer.set(new double[] { 350, 350 });
        relay.step(1 / 30.0);
        byte[] here = { 'P', 0x01, 0x5E, 0x01, 0x5E };
        assertArrayEquals(here, relay.message(24));
        // Two tiles away is within the push's reach, 1.5 tiles, plus how far a mole can run, 0.8
        assertArrayEquals(here, relay.message(22));
        // Three tiles away is not
        assertArrayEquals(GONE, relay.message(21));
    }

    @Test
    void theyHearWhenItHasGone() {
        pointer.set(new double[] { 350, 350 });
        relay.step(1 / 30.0);
        pointer.set(null);
        relay.step(1 / 30.0);
        assertArrayEquals(GONE, relay.message(24));
        assertArrayEquals(GONE, relay.initialMessage());
    }
}
