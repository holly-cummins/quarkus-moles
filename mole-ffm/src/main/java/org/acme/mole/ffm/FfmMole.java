package org.acme.mole.ffm;

import java.net.URI;
import java.util.Optional;

import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import org.acme.mole.feed.ColourFeed;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * A molecam mole that calls the operating system's own window API through Java's Foreign Function and Memory API
 * (FFM), with no Java GUI toolkit, to compare with the AWT and SWT moles. It shows a single colour from the
 * controller's video feed, and does nothing else: no times, no logo, no clicks.
 * <p>
 * The mole never draws anything itself. It asks for a window with a background colour, and changes that colour: on
 * macOS an AppKit {@code NSWindow} ({@link AppKitWindow}), on Linux an X11 window ({@link X11Window}), whose
 * background the X server fills. It takes the same {@code -Dmole.*} settings as the AWT mole, and ignores the ones it
 * has no use for. It exits when the controller goes.
 * <p>
 * On macOS the window has to be run from the process's first thread. A native executable's main thread is the first;
 * on the JVM, start the mole with {@code -XstartOnFirstThread}, as the controller does.
 */
@QuarkusMain
public class FfmMole implements QuarkusApplication {

    @ConfigProperty(name = "mole.x", defaultValue = "100")
    int x;

    @ConfigProperty(name = "mole.y", defaultValue = "100")
    int y;

    @ConfigProperty(name = "mole.width", defaultValue = "200")
    int width;

    @ConfigProperty(name = "mole.height", defaultValue = "200")
    int height;

    @ConfigProperty(name = "mole.borderless", defaultValue = "false")
    boolean borderless;

    /**
     * Whether the window has a shadow, for measuring what shadows cost: by default only bordered windows do, as AWT's
     * do. macOS only; Xlib windows have none. Moles inherit the controller's environment, so {@code MOLE_SHADOW=true}
     * on the controller gives every FFM mole a shadow.
     */
    @ConfigProperty(name = "mole.shadow")
    Optional<Boolean> shadow;

    /**
     * Whether the window has a thin dark line just inside its edge: a cheaper way than a shadow to make tiles that
     * touch look like separate windows. {@code MOLE_OUTLINE=true} on the controller gives every FFM mole one.
     */
    @ConfigProperty(name = "mole.outline", defaultValue = "false")
    boolean outline;

    /** The controller's websocket for this mole; without it, the mole stays brown until it is stopped. */
    @ConfigProperty(name = "mole.video-url")
    Optional<String> videoUrl;

    @Override
    public int run(String... args) {
        NativeWindow window = NativeWindow.forThisOs();
        window.open(x, y, width, height, new NativeWindow.Style(borderless, shadow.orElse(!borderless), outline),
                "PID " + ProcessHandle.current().pid(), ColourFeed.MOLE_BROWN);
        ColourFeed.ready();
        videoUrl.ifPresent(url -> ColourFeed.connect(URI.create(url), window::setColour, window::offset, window::close));
        window.run();
        return 0;
    }
}
