package org.acme.mole.swt;

import java.net.URI;
import java.util.Optional;

import io.quarkiverse.desktop.swt.SwtStartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.acme.mole.feed.ColourFeed;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * A molecam mole drawn with SWT, to compare with the AWT mole: one window that shows a single colour from the
 * controller's video feed. It does nothing else: no times, no logo, no clicks. It takes the same
 * {@code -Dmole.*} settings as the AWT mole, and ignores the ones it has no use for. Without a video feed it does
 * nothing at all: {@link SwtGameMole} plays the games.
 * <p>
 * SWT draws with the platform's own widgets: on macOS an AppKit window that AppKit fills with the background colour,
 * with no Metal pipeline of Java's own; on Linux a GTK window. The window closes, and the mole exits, when the
 * controller goes.
 */
@Singleton
public class SwtMole {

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

    /** The controller's websocket for this mole; without it, the mole stays black until it is closed. */
    @ConfigProperty(name = "mole.video-url")
    Optional<String> videoUrl;

    private Shell shell;
    private boolean painted;

    /** On the user interface thread, the process's first on macOS, once Quarkus has started. */
    void open(@Observes SwtStartupEvent event) {
        if (videoUrl.isEmpty()) {
            // Not molecam: SwtGameMole plays the games
            return;
        }
        Display display = event.display();
        // ON_TOP: float above other apps' windows. NO_FOCUS: don't take keyboard focus from whatever the user is doing.
        shell = new Shell(display, SWT.ON_TOP | SWT.NO_FOCUS | (borderless ? SWT.NO_TRIM : SWT.SHELL_TRIM));
        shell.setText("PID " + ProcessHandle.current().pid());
        shell.setBackground(colour(ColourFeed.BACKGROUND));
        shell.setBounds(x, y, width, height);
        shell.addPaintListener(e -> {
            if (!painted) {
                painted = true;
                // Once this paint is done; asyncExec runs after the current event
                display.asyncExec(ColourFeed::ready);
            }
        });
        shell.open();
        videoUrl.ifPresent(url -> ColourFeed.connect(URI.create(url),
                rgb -> display.asyncExec(() -> {
                    if (!shell.isDisposed()) {
                        shell.setBackground(colour(rgb));
                    }
                }),
                (dx, dy) -> display.asyncExec(() -> {
                    if (!shell.isDisposed()) {
                        shell.setLocation(x + dx, y + dy);
                    }
                }),
                // Closing the last shell stops the application
                () -> display.asyncExec(() -> {
                    if (!shell.isDisposed()) {
                        shell.close();
                    }
                })));
    }

    private static Color colour(int rgb) {
        return new Color(rgb >> 16 & 0xff, rgb >> 8 & 0xff, rgb & 0xff);
    }
}
