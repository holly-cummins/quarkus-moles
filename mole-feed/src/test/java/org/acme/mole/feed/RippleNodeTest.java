package org.acme.mole.feed;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A 5 x 5 grid of nodes, as 25 moles would run them, talking over UDP on this machine. */
class RippleNodeTest {

    private static final int SIZE = 5;
    private static final double TILE = 100;
    private final int basePort = ThreadLocalRandom.current().nextInt(30000, 50000);
    private final List<RippleNode> nodes = new ArrayList<>();
    /** Each node's window offset, as its mover last set it. */
    private final int[][] offsets = new int[SIZE * SIZE][2];

    private void start(int... empty) throws IOException {
        Spring.Tuning tuning = new Spring.Tuning(TILE, 300, 0.8, 4);
        for (int id = 0; id < SIZE * SIZE; id++) {
            int slot = id;
            if (Arrays.stream(empty).anyMatch(e -> e == slot)) {
                nodes.add(null);
                continue;
            }
            Spring spring = new Spring(tuning, (id % SIZE) * TILE + TILE / 2, (id / SIZE) * TILE + TILE / 2);
            RippleNode node = new RippleNode(spring, basePort, id, SIZE, SIZE, (dx, dy) -> {
                synchronized (offsets) {
                    offsets[slot] = new int[] { dx, dy };
                }
            });
            Thread.ofPlatform().daemon().start(node::runForTest);
            nodes.add(node);
        }
    }

    @AfterEach
    void stop() throws IOException {
        for (RippleNode node : nodes) {
            if (node != null) {
                node.stop();
            }
        }
    }

    private int[] offset(int id) {
        synchronized (offsets) {
            return offsets[id].clone();
        }
    }

    /** Tells the nodes within reach where the pointer is, as the controller does. */
    private void pointer(double x, double y) {
        for (int id = 0; id < nodes.size(); id++) {
            double cx = (id % SIZE) * TILE + TILE / 2;
            double cy = (id / SIZE) * TILE + TILE / 2;
            if (nodes.get(id) != null && Math.hypot(cx - x, cy - y) < 2.5 * TILE) {
                nodes.get(id).pointer(new double[] { x, y });
            }
        }
    }

    private void pointerGone() {
        nodes.stream().filter(n -> n != null).forEach(n -> n.pointer(null));
    }

    @Test
    void aWindowThatWontMoveDoesNotEndTheNode() throws Exception {
        Spring.Tuning tuning = new Spring.Tuning(TILE, 300, 0.8, 4);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        RippleNode node = new RippleNode(new Spring(tuning, TILE / 2, TILE / 2), basePort, 0, SIZE, SIZE, (dx, dy) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("no window");
        });
        nodes.add(node);
        Thread thread = Thread.ofPlatform().daemon().start(node::runForTest);
        node.pointer(new double[] { 80, 50 });
        Thread.sleep(300);
        node.pointer(new double[] { 20, 50 });
        Thread.sleep(300);
        assertTrue(thread.isAlive(), "the node's thread ended");
        assertTrue(calls.get() > 1, "the node stopped trying to move its window");
    }

    @Test
    void aSlowWindowStillEndsUpHome() throws Exception {
        Spring.Tuning tuning = new Spring.Tuning(TILE, 300, 0.8, 8);
        int[] last = { 0, 0 };
        java.util.concurrent.atomic.AtomicInteger moves = new java.util.concurrent.atomic.AtomicInteger();
        RippleNode node = new RippleNode(new Spring(tuning, TILE / 2, TILE / 2), basePort, 0, SIZE, SIZE, (dx, dy) -> {
            moves.incrementAndGet();
            synchronized (last) {
                last[0] = dx;
                last[1] = dy;
            }
            try {
                // Slower than a step, so the node backs off between moves
                Thread.sleep(120);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        nodes.add(node);
        Thread.ofPlatform().daemon().start(node::runForTest);
        node.pointer(new double[] { 80, 50 });
        Thread.sleep(500);
        node.pointer(null);
        Thread.sleep(4000);
        synchronized (last) {
            assertArrayEquals(new int[] { 0, 0 }, last, "the window ends where the ripple rests");
        }
        assertTrue(moves.get() < 500 / 50 + 5, "the node rested between moves: " + moves.get());
    }

    @Test
    void thePushTravelsFromMoleToMoleAndDiesAway() throws Exception {
        start();
        // Just right of the middle of the left column's middle tile: it runs left
        pointer(60, 250);
        double furthest = 0;
        long end = System.nanoTime() + 1_000_000_000L;
        while (System.nanoTime() < end) {
            // Three tiles to the right: well beyond the pointer's reach, so only its neighbours can have moved it
            int[] far = offset(13);
            furthest = Math.max(furthest, Math.hypot(far[0], far[1]));
            Thread.sleep(10);
        }
        int[] pushed = offset(10);
        assertTrue(pushed[0] < -10, "the mole under the pointer runs left: " + pushed[0]);
        assertTrue(furthest >= 1, "the ripple reaches three tiles away: " + furthest);

        pointerGone();
        // The ring takes a few seconds to die away; a window stays within a pixel of where it is until it rests
        long settle = System.nanoTime() + 8_000_000_000L;
        while (System.nanoTime() < settle && java.util.stream.IntStream.range(0, SIZE * SIZE)
                .anyMatch(id -> offset(id)[0] != 0 || offset(id)[1] != 0)) {
            Thread.sleep(50);
        }
        for (int id = 0; id < SIZE * SIZE; id++) {
            assertArrayEquals(new int[] { 0, 0 }, offset(id), "mole " + id + " settles home");
        }
    }

    @Test
    void aWallOfEmptySlotsStopsTheRipple() throws Exception {
        // The middle column has no moles, so nothing can carry the push across it
        start(2, 7, 12, 17, 22);
        pointer(60, 250);
        double furthest = 0;
        long end = System.nanoTime() + 1_000_000_000L;
        while (System.nanoTime() < end) {
            for (int id : new int[] { 3, 8, 13, 18, 23 }) {
                int[] beyond = offset(id);
                furthest = Math.max(furthest, Math.hypot(beyond[0], beyond[1]));
            }
            Thread.sleep(10);
        }
        assertTrue(offset(10)[0] < -10, "the mole under the pointer runs: " + offset(10)[0]);
        assertTrue(Math.hypot(offset(11)[0], offset(11)[1]) >= 1, "its neighbour follows");
        assertTrue(furthest == 0, "nothing beyond the wall moves: " + furthest);
        pointerGone();
    }
}
