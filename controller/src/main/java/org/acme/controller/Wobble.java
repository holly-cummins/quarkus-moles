package org.acme.controller;

/**
 * An experiment, to measure what moving hundreds of windows costs: a wave that spreads out from the middle of the grid,
 * pushing each mole's window out from its tile and back, so that every window moves on every frame. It's a stand-in
 * for moles running away from the mouse pointer, which would move only the moles near it, so this is the worst case.
 */
final class Wobble {

    /** How far apart the crests are, in tiles. */
    static final double WAVELENGTH_TILES = 4;
    /** How long a crest takes to travel one wavelength. */
    static final double PERIOD_SECONDS = 2;

    private final int columns;
    private final double centreColumn;
    private final double centreRow;
    private final double amplitude;

    Wobble(Grid grid) {
        this.columns = grid.columns();
        this.centreColumn = (grid.columns() - 1) / 2.0;
        this.centreRow = (grid.rows() - 1) / 2.0;
        // A quarter of a tile: plain to see, and the windows never swap places
        this.amplitude = Math.max(2, Math.min(grid.tileWidth(), grid.tileHeight()) / 4.0);
    }

    /**
     * Where tile {@code id}'s window should be at this moment, as an offset from its tile in pixels, right and down.
     *
     * @param seconds the time since the wave started
     */
    int[] offset(int id, double seconds) {
        double across = id % columns - centreColumn;
        double down = id / columns - centreRow;
        double distance = Math.hypot(across, down);
        if (distance == 0) {
            return new int[] { 0, 0 };
        }
        double push = amplitude * Math.sin(2 * Math.PI * (distance / WAVELENGTH_TILES - seconds / PERIOD_SECONDS));
        return new int[] { (int) Math.round(push * across / distance), (int) Math.round(push * down / distance) };
    }
}
