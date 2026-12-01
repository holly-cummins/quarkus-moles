package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class EscapeWatcherTest {

    private static AtomicInteger watch(List<Boolean> states) {
        Iterator<Boolean> keys = states.iterator();
        AtomicInteger calls = new AtomicInteger();
        EscapeWatcher.watch(keys::next, calls::incrementAndGet, 0);
        return calls;
    }

    @Test
    void escapePressedAfterBeingUpStopsIt() {
        assertEquals(1, watch(List.of(false, false, true)).get());
    }

    @Test
    void escapeAlreadyDownAtTheStartMustBeLetGoFirst() {
        assertEquals(1, watch(List.of(true, true, false, true)).get());
    }

    @Test
    void aFailedKeyCheckStopsWatchingQuietly() {
        EscapeWatcher.watch(() -> {
            throw new IllegalStateException("no display");
        }, () -> {
            throw new AssertionError("not pressed");
        }, 0);
    }
}
