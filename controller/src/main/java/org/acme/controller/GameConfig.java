package org.acme.controller;

import io.smallrye.config.ConfigMapping;
import java.util.Optional;

import io.smallrye.config.WithDefault;

/**
 * Which game to play, and how. The defaults are for whack-a-mole; the {@code apocalypse} profile in
 * {@code application.properties} switches to mole apocalypse. Start the controller with
 * {@code -Dquarkus.profile=apocalypse}, or set {@code QUARKUS_PROFILE=apocalypse}, to use it.
 */
@ConfigMapping(prefix = "moles")
public interface GameConfig {

    @WithDefault("whack-a-mole")
    Game game();

    /**
     * Roughly how many slots the grid should have; {@code --count} overrides it. Without it, the game's default
     * applies: 12 for whack-a-mole, and for molecam as many as the machine can take.
     */
    Optional<Integer> count();

    /**
     * Percentage of slots to leave empty at the start, so moles have somewhere to move to; {@code --sparseness}
     * overrides it. In molecam the empty slots are extra, finer slots for the moles to move into, where the picture is
     * interesting, and its count is of moles rather than slots.
     */
    @WithDefault("15")
    int sparseness();

    /** Whether moles have no window decorations; {@code --borderless} turns it on too. */
    @WithDefault("false")
    boolean borderless();

    /** Whether tiles are square; {@code --square} turns it on too. */
    @WithDefault("false")
    boolean square();

    /**
     * How many of the first moles may be starting at the same time; each that paints its window lets another start.
     * The default is the number of CPU cores.
     */
    Optional<Integer> startingAtOnce();

    /** Pixels between tiles; {@code --gap} overrides it. */
    @WithDefault("20")
    int gap();

    /** Pixels between rows, if that should differ from the gap between columns. {@code --gap} overrides it. */
    Optional<Integer> verticalGap();

    /**
     * How much of its tile each mole's window fills, as a percentage of each side, centred on the tile;
     * {@code --window-size} overrides it. Smaller windows stand apart like pixels.
     */
    @WithDefault("100")
    int windowSize();

    /**
     * How much of the screen the grid covers, as a percentage of each side, centred; {@code --fill} overrides it. The
     * number of moles doesn't change, so less of the screen means smaller tiles, and a sharper picture in molecam.
     */
    @WithDefault("100")
    int fill();

    /**
     * Whether each mole shows a QR code that closes it when scanned; set by the {@code multiplayer} profile. It needs
     * the controller built with {@code -Pmultiplayer}, and running in dev mode.
     */
    @WithDefault("false")
    boolean multiplayer();

    /** The port the controller serves molecam's video on, for the moles to connect to. Only this machine can connect. */
    @WithDefault("8765")
    int videoPort();

    /**
     * Whether moles run away from the mouse pointer, passing the push on to their neighbours like leaves on a pond;
     * {@code --no-ripple} turns it off. Only where the controller can find the pointer: macOS, and Linux with X11.
     */
    @WithDefault("true")
    boolean ripple();

    /**
     * How hard the pointer pushes the moles, in tiles per second squared, right under it: harder moves them further.
     * At 300 a mole under the pointer moves about half a tile.
     */
    @WithDefault("300")
    double ripplePush();

    /** The furthest a mole runs from its tile, in tiles, so that one chased far enough can be caught. */
    @WithDefault("0.8")
    double rippleMaxReach();

    /**
     * Friction, per second, which settles the ripple: higher settles it sooner, with less bounce. The games settle
     * quickly, so the moles stay easy to click; molecam keeps more bounce, as it looks like water.
     */
    @WithDefault("12")
    double rippleDamping();

    /**
     * Whether the moles work out the ripple among themselves, each running its own spring and telling its neighbours
     * where it is, by UDP, rather than the controller working it out for all of them, which is less smooth;
     * {@code --no-distributed} turns it off. The ripple then stops at empty slots, where there's no mole to pass it on.
     */
    @WithDefault("true")
    boolean rippleDistributed();

    /**
     * The distributed ripple's first UDP port, on this machine only: the mole in slot N listens on this plus N.
     */
    @WithDefault("20000")
    int ripplePort();

    /**
     * What the moles draw with; AWT and SWT moles play the games. If unset, the games use SWT and molecam uses FFM, the
     * lightest moles, where it has been built and runs (see {@link Toolkit#defaultFor}).
     */
    Optional<Toolkit> toolkit();

    /**
     * In molecam, how many times a second, at most, the moles get new colours; never more than the
     * camera's frame rate. {@code --fps} overrides it. The default depends on the toolkit: 10 for AWT, whose moles
     * load the GPU, and the camera's rate for the others.
     */
    Optional<Integer> colourFps();

    /** The webcam, for the {@code molecam} profile. */
    CameraConfig camera();

    interface CameraConfig {

        /** ffmpeg's input format. The default depends on the OS: v4l2 on Linux, avfoundation on macOS, dshow on Windows. */
        Optional<String> format();

        /** The camera, as ffmpeg's input names it; {@code --camera} overrides it. The default is /dev/video0 on Linux, 0 on macOS. */
        Optional<String> device();

        /** Extra ffmpeg input options, such as {@code -framerate 30 -pixel_format uyvy422} for some Mac cameras. */
        Optional<String> inputOptions();

        /**
         * The camera's frame rate; {@code --fps} overrides it. The default depends on the toolkit: 15 for AWT, 30 for
         * the others. If the camera can't do it, the controller picks a rate it can.
         */
        Optional<Integer> fps();

        /** Flip the picture, like a mirror, so people see themselves as they expect to. */
        @WithDefault("true")
        boolean mirror();
    }
}
