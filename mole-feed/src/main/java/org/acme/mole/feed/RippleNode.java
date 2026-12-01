package org.acme.mole.feed;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.StandardProtocolFamily;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.util.Optional;

/**
 * The distributed ripple, as one mole plays its part: the mole runs its own {@link Spring}, and tells its four
 * neighbours where it is, by UDP on this machine, at the port for their slot (the base port plus the slot's number).
 * So the ripple travels from process to process, and stops at an empty slot, where no process is there to pass it on.
 * The controller only says where the pointer is, and only to the moles near it.
 * <p>
 * A mole at rest, with no pointer near and its neighbours still, sleeps until a datagram or the pointer wakes it; a
 * still grid costs nothing. While moving, it steps {@value #FPS} times a second and sends its position every step.
 */
public final class RippleNode {

    /** Steps a second. Each is a window move, which is what the window system struggles with when many moles move. */
    static final int FPS = 20;
    /**
     * A window moves only when it is this many pixels from where it was last put, or has come to rest: the last pixel of
     * a ring's jiggle is invisible, and costs the window system as much as any other move.
     */
    static final int MIN_MOVE = 2;
    /** A neighbour not heard from for this long is taken to be at rest: it has stopped, or gone. */
    private static final long STALE_NANOS = 500_000_000;
    /** Not a static constant: a native image can't hold an address made while it was built. */
    private final InetAddress loopback = InetAddress.getLoopbackAddress();

    private final Spring spring;
    private final int basePort;
    /** The neighbours' slots, left, right, up and down, or -1 where there's none. */
    private final int[] neighbours;
    private final double[][] positions = new double[4][2];
    private final long[] heard = new long[4];
    private final ColourFeed.OffsetConsumer mover;
    private final DatagramChannel channel;
    private final Selector selector;
    private volatile double[] pointer;
    private int shownX;
    private int shownY;
    private boolean failureSaid;
    /** Window moves wait until then, after one that took longer than a step, so a struggling window system gets a rest. */
    private long movesAllowedAt;

    /**
     * Starts the node, reading its settings from the mole's {@code mole.ripple-*} system properties, if the controller
     * gave them: it does for {@code --distributed}.
     *
     * @param mover moves the mole's window, as an offset from its tile, on the node's thread
     */
    public static Optional<RippleNode> start(ColourFeed.OffsetConsumer mover) {
        String port = System.getProperty("mole.ripple-port");
        if (port == null) {
            return Optional.empty();
        }
        try {
            int id = Integer.getInteger("mole.id");
            double centreX = Integer.getInteger("mole.x") + Integer.getInteger("mole.width") / 2.0;
            double centreY = Integer.getInteger("mole.y") + Integer.getInteger("mole.height") / 2.0;
            Spring.Tuning tuning = new Spring.Tuning(number("mole.ripple-tile"), number("mole.ripple-push"),
                    number("mole.ripple-max-reach"), number("mole.ripple-damping"));
            RippleNode node = new RippleNode(new Spring(tuning, centreX, centreY), Integer.parseInt(port), id,
                    Integer.getInteger("mole.ripple-columns"), Integer.getInteger("mole.ripple-rows"), mover);
            Thread.ofPlatform().daemon().name("mole-ripple").start(node::run);
            return Optional.of(node);
        } catch (IOException | RuntimeException e) {
            // Without the ripple the mole still shows its colour, or plays its game; say why it keeps still
            System.err.println("This mole won't ripple: " + e);
            return Optional.empty();
        }
    }

    private static double number(String property) {
        return Double.parseDouble(System.getProperty(property));
    }

    RippleNode(Spring spring, int basePort, int id, int columns, int rows, ColourFeed.OffsetConsumer mover)
            throws IOException {
        this.spring = spring;
        this.basePort = basePort;
        this.mover = mover;
        int column = id % columns;
        int row = id / columns;
        neighbours = new int[] { column > 0 ? id - 1 : -1, column < columns - 1 ? id + 1 : -1,
                row > 0 ? id - columns : -1, row < rows - 1 ? id + columns : -1 };
        channel = DatagramChannel.open(StandardProtocolFamily.INET);
        channel.bind(new InetSocketAddress(loopback, basePort + id));
        channel.configureBlocking(false);
        selector = Selector.open();
        channel.register(selector, SelectionKey.OP_READ);
    }

    /** Where the pointer is on the screen, or null once it has left this mole's neighbourhood; from any thread. */
    public void pointer(double[] at) {
        pointer = at;
        selector.wakeup();
    }

    private void run() {
        ByteBuffer in = ByteBuffer.allocate(16);
        ByteBuffer out = ByteBuffer.allocate(8);
        long frame = 1_000_000_000L / FPS;
        long last = System.nanoTime();
        boolean active = false;
        try {
            while (channel.isOpen()) {
                if (active) {
                    long wait = last + frame - System.nanoTime();
                    if (wait > 0) {
                        selector.select(Math.max(1, wait / 1_000_000));
                    } else {
                        selector.selectNow();
                    }
                } else {
                    // At rest: sleep until a neighbour moves or the pointer comes
                    selector.select();
                    last = System.nanoTime() - frame;
                }
                selector.selectedKeys().clear();
                receive(in);
                long now = System.nanoTime();
                if (now - last < frame && active) {
                    continue;
                }
                double[] at = pointer;
                boolean neighboursStill = forgetStale(now);
                spring.step(Math.min(now - last, 3 * frame) / 1e9, positions, at);
                last = now;
                int x = (int) Math.round(spring.x());
                int y = (int) Math.round(spring.y());
                boolean due = Math.abs(x - shownX) >= MIN_MOVE || Math.abs(y - shownY) >= MIN_MOVE
                        || (spring.atRest() && (x != shownX || y != shownY));
                boolean waiting = false;
                if (due) {
                    if (now < movesAllowedAt) {
                        // The last move was slow: carry on working out the ripple, but leave the window until later
                        waiting = true;
                    } else {
                        shownX = x;
                        shownY = y;
                        try {
                            mover.accept(x, y);
                        } catch (RuntimeException e) {
                            // A window that wouldn't move once must not end the ripple: a node that dies leaves its
                            // neighbours to take it for at rest, and the ripple stops there
                            failed(e);
                        }
                        long took = System.nanoTime() - now;
                        if (took > frame) {
                            // Rest for as long as the move took, so at most half the time goes on moving
                            movesAllowedAt = now + took + took;
                        }
                    }
                }
                boolean wasActive = active;
                // A move still waiting keeps the node awake, so the window gets to where the ripple has come to rest
                active = at != null || !spring.atRest() || !neighboursStill || waiting;
                if (active || wasActive) {
                    // Every step while moving, and once more on coming to rest, so the neighbours see it stop
                    tell(out);
                }
            }
        } catch (IOException e) {
            System.err.println("This mole stopped rippling: " + e);
        }
    }

    /** Says, the first time only, that moving the window failed; the node carries on. */
    private void failed(RuntimeException e) {
        if (!failureSaid) {
            failureSaid = true;
            System.err.println("This mole's window failed to move, and will keep trying: " + e);
        }
    }

    /** Takes in what the neighbours have sent: each datagram is a neighbour's x and y, from its slot's port. */
    private void receive(ByteBuffer in) throws IOException {
        for (InetSocketAddress from; (from = (InetSocketAddress) channel.receive(in.clear())) != null;) {
            in.flip();
            if (in.remaining() != 8) {
                continue;
            }
            int slot = from.getPort() - basePort;
            for (int i = 0; i < 4; i++) {
                if (neighbours[i] == slot) {
                    positions[i][0] = in.getFloat();
                    positions[i][1] = in.getFloat();
                    heard[i] = System.nanoTime();
                }
            }
        }
    }

    /** Takes neighbours not heard from lately to be at rest, and says whether they all are. */
    private boolean forgetStale(long now) {
        boolean still = true;
        for (int i = 0; i < 4; i++) {
            if (now - heard[i] > STALE_NANOS) {
                positions[i][0] = positions[i][1] = 0;
            }
            still &= positions[i][0] == 0 && positions[i][1] == 0;
        }
        return still;
    }

    private void tell(ByteBuffer out) throws IOException {
        out.clear().putFloat((float) spring.x()).putFloat((float) spring.y()).flip();
        for (int slot : neighbours) {
            if (slot >= 0) {
                // To an empty slot it goes nowhere, as nothing is listening there
                channel.send(out.rewind(), new InetSocketAddress(loopback, basePort + slot));
            }
        }
    }

    /** Runs the node on the calling thread; for tests, which start nodes without system properties. */
    void runForTest() {
        run();
    }

    /** Stops the node; for tests. */
    void stop() throws IOException {
        channel.close();
        selector.wakeup();
    }
}
