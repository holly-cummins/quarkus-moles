package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class FleetTest {

    @Test
    void aMoleThatDiesBeforePaintingHasFailed() {
        // macOS's IOSurface refusing a mole aborts it, several seconds in
        assertTrue(Fleet.failed(Fleet.ABORTED, false, Duration.ofSeconds(6)));
    }

    @Test
    void aMoleThatDiesStraightAwayHasFailed() {
        assertTrue(Fleet.failed(1, true, Duration.ofMillis(200)));
    }

    @Test
    void aMoleThatPaintedAndLaterClosedHasNot() {
        assertFalse(Fleet.failed(1, true, Duration.ofSeconds(6)));
        assertFalse(Fleet.failed(0, false, Duration.ofMillis(200)));
    }
}
