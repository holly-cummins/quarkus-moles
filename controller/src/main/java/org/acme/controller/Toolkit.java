package org.acme.controller;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * What a mole draws its window with. AWT is the full mole, for every game. The others are cut-down moles for
 * comparing how heavy each way of making a window is: they only show molecam's colours, and are built by their own
 * modules ({@code ./mvnw package -pl mole-swt -am}, and likewise for mole-swing, mole-javafx and mole-ffm, with {@code -Dnative} for native ones).
 */
public enum Toolkit {

    /** Java's own AWT, through quarkus-desktop-awt: on macOS every mole has its own Metal pipeline. */
    AWT("mole"),

    /** SWT, through quarkus-desktop-swt: the platform's own widgets, with AppKit or GTK drawing the window. */
    SWT("mole-swt"),

    /** Swing, through quarkus-desktop-swing: a {@code JFrame}, which is AWT underneath, so on macOS it has AWT's Metal pipeline. */
    SWING("mole-swing"),

    /** JavaFX, through quarkus-fx: its own scene graph and renderer (Prism), and its own native libraries. */
    JAVAFX("mole-javafx"),

    /**
     * No toolkit: the mole calls AppKit (macOS) or Xlib (Linux) itself, through Java's Foreign Function and Memory
     * API, and only sets its window's background colour.
     */
    FFM("mole-ffm");

    private final String module;

    Toolkit(String module) {
        this.module = module;
    }

    Path nativeExecutable() {
        return Path.of(module, "target", module + "-1.0.0-SNAPSHOT-runner");
    }

    Path jar() {
        return Path.of(module, "target", "quarkus-app", "quarkus-run.jar");
    }

    String module() {
        return module;
    }

    /**
     * The toolkit to use when none is chosen: AWT for the games, which only AWT moles can play, and FFM for molecam,
     * whose moles cost a fraction of an AWT one (an AWT mole on macOS sets up its own Metal pipeline), so many more
     * fit. Molecam falls back to AWT where there is no FFM mole to run: on systems other than macOS and Linux, if it
     * hasn't been built, and for Leyden, which only AWT moles have.
     *
     * @return the toolkit, and why molecam isn't using FFM, or null if it is or the game needs AWT anyway
     */
    static Choice defaultFor(boolean video, MoleLauncher.Mode mode) {
        if (!video) {
            return new Choice(AWT, null);
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("mac") && !os.contains("linux")) {
            return new Choice(AWT, "FFM moles only run on macOS and Linux");
        }
        boolean built = switch (mode) {
            case AUTO -> Files.isExecutable(FFM.nativeExecutable()) || Files.exists(FFM.jar());
            case NATIVE -> Files.isExecutable(FFM.nativeExecutable());
            case JVM -> Files.exists(FFM.jar());
            case LEYDEN -> false;
        };
        if (!built) {
            return new Choice(AWT, mode == MoleLauncher.Mode.LEYDEN ? "only AWT moles have a Leyden build"
                    : "no FFM mole has been built (./mvnw package -pl mole-ffm -am"
                            + (mode == MoleLauncher.Mode.JVM ? "" : " -Dnative") + ")");
        }
        return new Choice(FFM, null);
    }

    /** A default toolkit, and why it isn't the lighter one, if there's anything to say. */
    record Choice(Toolkit toolkit, String why) {
    }

    /** Whether the mole can only show molecam's colours. */
    boolean onlyColours() {
        return this != AWT;
    }

    /**
     * Whether the mole has to run on the process's first thread on macOS, which a JVM only gives {@code main} with
     * {@code -XstartOnFirstThread}. AWT, Swing and JavaFX start their own AppKit thread instead (and JavaFX breaks
     * if the first thread is taken).
     */
    boolean needsFirstThreadOnMac() {
        return this == SWT || this == FFM;
    }

    /**
     * Whether each mole brings its own GPU pipeline (Metal, on a Mac), so hundreds of them repainting can fill the
     * GPU: AWT, Swing, which is AWT underneath, and JavaFX, which has its own renderer. SWT and FFM windows are
     * AppKit's or the X server's, and hardly touch the GPU.
     */
    boolean hasOwnGpuPipeline() {
        return this == AWT || this == SWING || this == JAVAFX;
    }

    /**
     * How fast the camera runs by default. Moles with their own GPU pipeline get 15 frames a second: hundreds of them
     * repainting fill a Mac's GPU. The others hardly touch the GPU, so they get 30, which is what most cameras do.
     */
    int defaultCameraFps() {
        return hasOwnGpuPipeline() ? 15 : 30;
    }

    /** How many times a second, at most, molecam's colours go out by default; as fast as the camera for all but AWT. */
    int defaultColourFps() {
        return hasOwnGpuPipeline() ? VideoFeed.DEFAULT_COLOUR_FPS : defaultCameraFps();
    }

    /**
     * Whether molecam holds the video back until every mole is up. Hundreds of moles with their own GPU pipeline painting while the rest are
     * still opening load a Mac's GPU, so they wait; SWT and FFM ones hardly touch the GPU, so their picture fills in as they
     * come up rather than staying black for the minute it can take to open hundreds of windows.
     */
    boolean holdsVideoUntilAllUp() {
        return hasOwnGpuPipeline();
    }
}
