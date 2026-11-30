package org.acme.controller;

import java.util.function.Supplier;

/**
 * Moles that run away from the mouse pointer, and pass the push on to their neighbours, like leaves on a pond when a
 * hand runs through the water.
 * <p>
 * Every slot of the grid, with a mole in it or not, is a weight on springs: one pulling it back to its tile, and one to
 * each of its four neighbours, so a push spreads out across the grid as a wave and dies away. The pointer pushes away
 * the slots near it. A slot can't go further than {@link Tuning#maxReach} of a tile from home, so a mole that is chased
 * far enough stops running, and can be caught. Positions are in pixels; the strengths are per second squared.
 */
final class Ripple implements Motion {

    /** The spring back to the tile. */
    static final double HOME = 30;
    /** The springs to the neighbours, which carry the ripple: stronger is a faster, wider ripple. */
    static final double NEIGHBOURS = 80;
    /** How far the pointer's push reaches, in tiles, from the middle of the window; the moles' {@code Spring} too. */
    static final double REACH = 1.5;
    /** Steps of the simulation for each frame, to keep it steady. */
    private static final int STEPS = 4;
    /** Slower or nearer than this, a slot is at rest. */
    private static final double REST = 0.3;

    /**
     * What each game can set (see {@link GameConfig}).
     *
     * @param push     how hard the pointer pushes, in tiles per second squared, right under it: harder moves the moles
     *                 further
     * @param maxReach the furthest a window goes from its tile, in tiles
     * @param damping  friction, per second, which settles the ripple: higher settles it sooner, with less bounce
     */
    record Tuning(double push, double maxReach, double damping) {
        /** A mole under the pointer moves about half a tile, and the ripple bounces for about a second. */
        static final Tuning DEFAULT = new Tuning(300, 0.8, 4);
    }

    private final Grid grid;
    private final Supplier<double[]> pointer;
    private final Tuning tuning;
    private final double tile;
    private final double[] x;
    private final double[] y;
    private final double[] vx;
    private final double[] vy;
    private final double[] ax;
    private final double[] ay;
    private final double[] centreX;
    private final double[] centreY;
    private final boolean[] pushed;

    /** @param pointer where the mouse pointer is, in screen pixels, or null if it can't be found */
    Ripple(Grid grid, Supplier<double[]> pointer, Tuning tuning) {
        this.grid = grid;
        this.pointer = pointer;
        this.tuning = tuning;
        this.tile = Math.min(grid.tileWidth(), grid.tileHeight());
        int slots = grid.columns() * grid.rows();
        x = new double[slots];
        y = new double[slots];
        vx = new double[slots];
        vy = new double[slots];
        ax = new double[slots];
        ay = new double[slots];
        centreX = new double[slots];
        centreY = new double[slots];
        pushed = new boolean[slots];
        grid.tiles().forEach(t -> {
            centreX[t.id()] = t.x() + t.width() / 2.0;
            centreY[t.id()] = t.y() + t.height() / 2.0;
        });
    }

    @Override
    public synchronized void step(double seconds) {
        double[] at = pointer.get();
        double dt = seconds / STEPS;
        double friction = 1 - Math.min(1, tuning.damping() * dt);
        double limit = tuning.maxReach() * tile;
        for (int step = 0; step < STEPS; step++) {
            accelerate(at);
            for (int i = 0; i < x.length; i++) {
                vx[i] = (vx[i] + ax[i] * dt) * friction;
                vy[i] = (vy[i] + ay[i] * dt) * friction;
                x[i] += vx[i] * dt;
                y[i] += vy[i] * dt;
                double distance = Math.hypot(x[i], y[i]);
                if (distance > limit) {
                    x[i] *= limit / distance;
                    y[i] *= limit / distance;
                }
                if (Math.abs(x[i]) < REST && Math.abs(y[i]) < REST && Math.abs(vx[i]) < REST
                        && Math.abs(vy[i]) < REST && !pushed[i]) {
                    x[i] = y[i] = vx[i] = vy[i] = 0;
                }
            }
        }
    }

    private void accelerate(double[] at) {
        int columns = grid.columns();
        int rows = grid.rows();
        double reach = REACH * tile;
        for (int i = 0; i < x.length; i++) {
            int column = i % columns;
            int row = i / columns;
            double fx = -HOME * x[i];
            double fy = -HOME * y[i];
            // Pulled towards where the neighbours are; a missing neighbour at the edge is like one that stays put
            for (int[] n : new int[][] { { -1, 0 }, { 1, 0 }, { 0, -1 }, { 0, 1 } }) {
                int c = column + n[0];
                int r = row + n[1];
                double nx = 0;
                double ny = 0;
                if (c >= 0 && c < columns && r >= 0 && r < rows) {
                    nx = x[r * columns + c];
                    ny = y[r * columns + c];
                }
                fx += NEIGHBOURS * (nx - x[i]);
                fy += NEIGHBOURS * (ny - y[i]);
            }
            pushed[i] = false;
            if (at != null) {
                double awayX = centreX[i] + x[i] - at[0];
                double awayY = centreY[i] + y[i] - at[1];
                double distance = Math.hypot(awayX, awayY);
                if (distance < reach) {
                    double push = tuning.push() * tile * (1 - distance / reach);
                    if (distance < 1) {
                        // Right on the middle: away from where it came from, or any way at all
                        awayX = x[i] == 0 && y[i] == 0 ? 1 : x[i];
                        awayY = x[i] == 0 && y[i] == 0 ? 0 : y[i];
                        distance = Math.hypot(awayX, awayY);
                    }
                    pushed[i] = true;
                    fx += push * awayX / distance;
                    fy += push * awayY / distance;
                }
            }
            ax[i] = fx;
            ay[i] = fy;
        }
    }

    @Override
    public synchronized int[] offset(int id) {
        return new int[] { (int) Math.round(x[id]), (int) Math.round(y[id]) };
    }
}
