package org.acme.mole.feed;

/**
 * One slot of the ripple, worked out by the mole in it: a weight on springs, one pulling it back to its tile and one
 * to each of its four neighbours, which it knows only from the positions they send it. The pointer pushes it away
 * when near. The same physics as the controller's central {@code Ripple}, for one slot. Positions are in pixels, as
 * offsets from the tile; the strengths are per second squared.
 */
public final class Spring {

    /** The spring back to the tile. */
    static final double HOME = 30;
    /** The springs to the neighbours, which carry the ripple: stronger is a faster, wider ripple. */
    static final double NEIGHBOURS = 80;
    /** How far the pointer's push reaches, in tiles, from the middle of the window. */
    static final double REACH = 1.5;
    /** Steps of the simulation for each frame, to keep it steady. */
    private static final int STEPS = 4;
    /** Slower or nearer than this, the slot is at rest. */
    private static final double REST = 0.3;

    /**
     * @param tile     the tile's size, the smaller of its width and height, in pixels
     * @param push     how hard the pointer pushes, in tiles per second squared, right under it
     * @param maxReach the furthest the window goes from its tile, in tiles
     * @param damping  friction, per second, which settles the ripple
     */
    public record Tuning(double tile, double push, double maxReach, double damping) {
    }

    private final Tuning tuning;
    private final double centreX;
    private final double centreY;
    private double x;
    private double y;
    private double vx;
    private double vy;

    /** @param centreX the middle of the tile on the screen, where the pointer is measured from */
    public Spring(Tuning tuning, double centreX, double centreY) {
        this.tuning = tuning;
        this.centreX = centreX;
        this.centreY = centreY;
    }

    /**
     * Moves time on.
     *
     * @param neighbours the four neighbours' offsets, as x and y pairs; a missing one, at the edge of the grid or in an
     *                   empty slot, is one that stays put at 0, 0
     * @param pointer    where the pointer is on the screen, or null if it isn't near
     */
    public void step(double seconds, double[][] neighbours, double[] pointer) {
        double dt = seconds / STEPS;
        double friction = 1 - Math.min(1, tuning.damping() * dt);
        double limit = tuning.maxReach() * tuning.tile();
        for (int step = 0; step < STEPS; step++) {
            double fx = -HOME * x;
            double fy = -HOME * y;
            for (double[] n : neighbours) {
                fx += NEIGHBOURS * (n[0] - x);
                fy += NEIGHBOURS * (n[1] - y);
            }
            boolean pushed = false;
            if (pointer != null) {
                double reach = REACH * tuning.tile();
                double awayX = centreX + x - pointer[0];
                double awayY = centreY + y - pointer[1];
                double distance = Math.hypot(awayX, awayY);
                if (distance < reach) {
                    double push = tuning.push() * tuning.tile() * (1 - distance / reach);
                    if (distance < 1) {
                        // Right on the middle: away from where it came from, or any way at all
                        awayX = x == 0 && y == 0 ? 1 : x;
                        awayY = x == 0 && y == 0 ? 0 : y;
                        distance = Math.hypot(awayX, awayY);
                    }
                    pushed = true;
                    fx += push * awayX / distance;
                    fy += push * awayY / distance;
                }
            }
            vx = (vx + fx * dt) * friction;
            vy = (vy + fy * dt) * friction;
            x += vx * dt;
            y += vy * dt;
            double distance = Math.hypot(x, y);
            if (distance > limit) {
                x *= limit / distance;
                y *= limit / distance;
            }
            if (!pushed && Math.abs(x) < REST && Math.abs(y) < REST && Math.abs(vx) < REST && Math.abs(vy) < REST) {
                x = y = vx = vy = 0;
            }
        }
    }

    /** Whether the slot is home and still. */
    public boolean atRest() {
        return x == 0 && y == 0 && vx == 0 && vy == 0;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }
}
