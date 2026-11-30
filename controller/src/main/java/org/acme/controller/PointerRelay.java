package org.acme.controller;

import java.nio.ByteBuffer;
import java.util.function.Supplier;

/**
 * The distributed ripple, as the controller plays its part: it moves no windows itself, but tells the moles near the
 * mouse pointer where it is, and the moles work out the rest among themselves (see the moles' {@code RippleNode}).
 * A mole hears of the pointer while it is within reach of it, wherever the mole has run to, and once more when it has
 * gone.
 */
final class PointerRelay implements Motion {

    private static final byte[] GONE = message(Short.MIN_VALUE, Short.MIN_VALUE);

    private final Supplier<double[]> pointer;
    private final double[] centreX;
    private final double[] centreY;
    /** How near a tile's middle the pointer must be for its mole to hear of it, in pixels. */
    private final double near;
    private volatile byte[] at;
    private volatile double[] where;

    /** @param maxReach how far, in tiles, a mole can run from its tile */
    PointerRelay(Grid grid, Supplier<double[]> pointer, double maxReach) {
        this.pointer = pointer;
        double tile = Math.min(grid.tileWidth(), grid.tileHeight());
        // The push reaches from where the mole is, which can be up to maxReach from its tile
        this.near = (Ripple.REACH + maxReach) * tile;
        int slots = grid.columns() * grid.rows();
        centreX = new double[slots];
        centreY = new double[slots];
        grid.tiles().forEach(t -> {
            centreX[t.id()] = t.x() + t.width() / 2.0;
            centreY[t.id()] = t.y() + t.height() / 2.0;
        });
    }

    @Override
    public void step(double seconds) {
        double[] now = pointer.get();
        where = now;
        at = now == null ? null : message((short) Math.round(now[0]), (short) Math.round(now[1]));
    }

    @Override
    public int[] offset(int id) {
        // The moles know where they are; the controller doesn't
        return new int[] { 0, 0 };
    }

    /** Where the pointer is, for a mole near it, and that it has gone for the rest; the feed sends only changes. */
    @Override
    public byte[] message(int id) {
        double[] now = where;
        byte[] message = at;
        if (now == null || message == null || Math.hypot(centreX[id] - now[0], centreY[id] - now[1]) >= near) {
            return GONE;
        }
        return message;
    }

    /** The first message a mole gets: none, as it starts with the pointer gone. */
    @Override
    public byte[] initialMessage() {
        return GONE;
    }

    private static byte[] message(short x, short y) {
        return ByteBuffer.allocate(5).put((byte) 'P').putShort(x).putShort(y).array();
    }
}
