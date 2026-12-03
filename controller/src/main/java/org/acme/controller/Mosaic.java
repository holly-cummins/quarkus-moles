package org.acme.controller;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/**
 * Molecam with empty slots: the moles move to where the picture is interesting, so the detail gets more pixels than
 * the plain parts. The grid has more slots than there are moles, and the camera gives a colour for every slot. How
 * interesting a slot is is how much it differs from its neighbours (edges) and from itself a moment ago (movement),
 * averaged over about a second, so a mole doesn't chase noise. A few times a second the most interesting empty slots
 * take the nearest mole sitting somewhere duller, which jumps across to it. A glide looked better, but moving each
 * window every frame of the way made the window system too slow to keep the picture up on a Mac. While the pointer
 * is over the picture the moles stay where they are, so the ripple has the stage to itself and nothing jumps out from
 * under the pointer.
 * <p>
 * A mole keeps its first slot as its home: it's started there, and is told where its window goes as an offset from
 * it, so moving it to another slot is just a bigger offset. It shows the colour of the slot it's in.
 * The ripple, if there is one, runs on the slots, and a mole moves with the ripple of the slot it's in.
 */
final class Mosaic implements Motion {

    /** How often the moles are reconsidered. */
    private static final double REBALANCE_SECONDS = 0.2;
    /** The most moles that set off each time, as a fraction of them all. */
    private static final double MOVING_AT_ONCE = 0.02;
    /**
     * An empty slot must be this many times as interesting as a mole's slot to take that mole... Moving windows is
     * expensive for the window system, so only a clear difference is worth it.
     */
    private static final double HYSTERESIS = 4;
    /**
     * ...and this much more interesting besides, so that small differences in the picture don't move moles. The
     * differences between pixels run from 0 to 765, and movement counts double.
     */
    private static final double MARGIN = 200;
    /** How much of each new frame goes into the running average of how interesting a slot is: about a second. */
    private static final double AVERAGING = 0.1;
    /** Movement counts for more than edges: it's what the eye goes to. */
    private static final double MOVEMENT_WEIGHT = 2;

    private final Grid grid;
    private final Motion ripple;
    /** Where the pointer is, or null if the controller can't tell. */
    private final Supplier<double[]> pointer;
    private final List<Tile> tiles;
    /** For each mole, by its home slot: the slot it's in. */
    private final int[] slotOf;
    /** For each slot: the home slot of the mole in it, or -1. */
    private final int[] moleAt;
    private final double[] interest;
    private byte[] previous;
    private double sinceRebalance;
    private int moles;

    /**
     * @param occupied the slots the moles start in
     * @param ripple   how the moles run from the pointer, by slot, or null
     * @param pointer  where the pointer is (null from it if unknown), or null to never hold the moles still
     */
    Mosaic(Grid grid, List<Tile> occupied, Motion ripple, Supplier<double[]> pointer) {
        this.grid = grid;
        this.ripple = ripple;
        this.pointer = pointer;
        this.tiles = grid.tiles();
        int slots = tiles.size();
        slotOf = new int[slots];
        moleAt = new int[slots];
        interest = new double[slots];
        Arrays.fill(moleAt, -1);
        Arrays.fill(slotOf, -1);
        for (Tile tile : occupied) {
            slotOf[tile.id()] = tile.id();
            moleAt[tile.id()] = tile.id();
            moles++;
        }
    }

    /** Takes in a camera frame, a pixel per slot, three bytes each, to see where the picture is interesting. */
    @Override
    public synchronized void observe(byte[] frame) {
        int columns = grid.columns();
        int rows = grid.rows();
        if (frame.length < tiles.size() * 3) {
            return;
        }
        for (int slot = 0; slot < tiles.size(); slot++) {
            int column = slot % columns;
            int row = slot / columns;
            double edges = 0;
            int neighbours = 0;
            if (column > 0) {
                edges += difference(frame, slot, frame, slot - 1);
                neighbours++;
            }
            if (column < columns - 1) {
                edges += difference(frame, slot, frame, slot + 1);
                neighbours++;
            }
            if (row > 0) {
                edges += difference(frame, slot, frame, slot - columns);
                neighbours++;
            }
            if (row < rows - 1) {
                edges += difference(frame, slot, frame, slot + columns);
                neighbours++;
            }
            double now = edges / Math.max(1, neighbours);
            if (previous != null) {
                now += MOVEMENT_WEIGHT * difference(frame, slot, previous, slot);
            }
            interest[slot] += AVERAGING * (now - interest[slot]);
        }
        previous = frame.clone();
    }

    /** How different two pixels are: the sum of the differences of their channels, 0 to 765. */
    private static int difference(byte[] a, int i, byte[] b, int j) {
        return Math.abs((a[i * 3] & 0xFF) - (b[j * 3] & 0xFF)) + Math.abs((a[i * 3 + 1] & 0xFF) - (b[j * 3 + 1] & 0xFF))
                + Math.abs((a[i * 3 + 2] & 0xFF) - (b[j * 3 + 2] & 0xFF));
    }

    @Override
    public synchronized void step(double seconds) {
        if (ripple != null) {
            ripple.step(seconds);
        }
        sinceRebalance += seconds;
        if (sinceRebalance >= REBALANCE_SECONDS) {
            sinceRebalance = 0;
            if (!pointerOverPicture()) {
                rebalance();
            }
        }
    }

    /** Whether the pointer is anywhere over the grid, gaps and edges included. */
    boolean pointerOverPicture() {
        double[] at = pointer != null ? pointer.get() : null;
        if (at == null) {
            return false;
        }
        double right = grid.left() + grid.columns() * (grid.tileWidth() + grid.gap()) - grid.gap();
        double bottom = grid.top() + grid.rows() * (grid.tileHeight() + grid.verticalGap()) - grid.verticalGap();
        return at[0] >= grid.left() && at[0] < right && at[1] >= grid.top() && at[1] < bottom;
    }

    /** Sends the nearest duller moles to the most interesting empty slots. */
    void rebalance() {
        int budget = Math.max(1, (int) Math.round(moles * MOVING_AT_ONCE));
        List<Integer> empty = new ArrayList<>();
        for (int slot = 0; slot < moleAt.length; slot++) {
            if (moleAt[slot] < 0) {
                empty.add(slot);
            }
        }
        empty.sort(Comparator.comparingDouble((Integer slot) -> interest[slot]).reversed());
        for (int target : empty) {
            if (budget == 0) {
                break;
            }
            // The nearest mole in a slot dull enough to be worth leaving
            int best = -1;
            double nearest = Double.MAX_VALUE;
            for (int slot = 0; slot < moleAt.length; slot++) {
                int mole = moleAt[slot];
                if (mole < 0 || interest[slot] * HYSTERESIS + MARGIN >= interest[target]) {
                    continue;
                }
                double distance = Math.hypot(tiles.get(slot).x() - tiles.get(target).x(),
                        tiles.get(slot).y() - tiles.get(target).y());
                if (distance < nearest) {
                    nearest = distance;
                    best = slot;
                }
            }
            if (best < 0) {
                // Nothing is dull enough for this slot, so nothing is for the less interesting ones either
                break;
            }
            int mole = moleAt[best];
            moleAt[best] = -1;
            moleAt[target] = mole;
            slotOf[mole] = target;
            budget--;
        }
    }

    /** The slot whose colour this mole shows: the one it's in. */
    @Override
    public synchronized int colourSlot(int mole) {
        return slotOf[mole] >= 0 ? slotOf[mole] : mole;
    }

    @Override
    public synchronized int[] offset(int mole) {
        if (slotOf[mole] < 0) {
            return new int[] { 0, 0 };
        }
        Tile home = tiles.get(mole);
        Tile slot = tiles.get(slotOf[mole]);
        int[] rippled = ripple != null ? ripple.offset(slotOf[mole]) : new int[2];
        return new int[] { slot.x() - home.x() + rippled[0], slot.y() - home.y() + rippled[1] };
    }

    /** A mole has gone, so its slot is free. */
    @Override
    public synchronized void gone(int mole) {
        if (mole >= 0 && mole < slotOf.length && slotOf[mole] >= 0) {
            moleAt[slotOf[mole]] = -1;
            slotOf[mole] = -1;
            moles--;
        }
    }

    /** The slot this mole is in; for tests. */
    synchronized int slot(int mole) {
        return slotOf[mole];
    }
}
