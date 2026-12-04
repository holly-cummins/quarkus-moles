package org.acme.mole.swt;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import io.quarkiverse.desktop.swt.SwtStartupEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.acme.mole.feed.Area;
import org.acme.mole.feed.ColourFeed;
import org.acme.mole.feed.EntranceConfig;
import org.acme.mole.feed.GameLayout;
import org.acme.mole.feed.QuarkusStartup;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.MouseAdapter;
import org.eclipse.swt.events.MouseEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * An SWT mole that plays the games, as the AWT mole does: it shows its start-up times under a picture, a mole for the
 * target or the Quarkus logo for the rest, and a target closes when it is clicked. A mole that appears during a game
 * makes an {@link Entrance}, and the game-over role is the {@link GameOverShell}. It takes the same {@code -Dmole.*}
 * settings as the AWT mole.
 * <p>
 * It does nothing when there is a video feed: {@link SwtMole} shows molecam's colours.
 */
@Singleton
public class SwtGameMole {

    private static final int BACKGROUND = ColourFeed.BACKGROUND;
    private static final int TEXT = GameLayout.TEXT;

    public enum Role {
        MOLE,
        GAME_OVER
    }

    @ConfigProperty(name = "mole.role", defaultValue = "MOLE")
    Role role;

    /** The score, for the game-over screen. */
    @ConfigProperty(name = "mole.message", defaultValue = " ")
    String message;

    /** How opaque the game-over screen's background is, as a percentage; low, so the moles show through. */
    @ConfigProperty(name = "mole.game-over.background-opacity", defaultValue = "20")
    int gameOverOpacity;

    @ConfigProperty(name = "mole.x", defaultValue = "100")
    int x;

    @ConfigProperty(name = "mole.y", defaultValue = "100")
    int y;

    @ConfigProperty(name = "mole.width", defaultValue = "200")
    int width;

    @ConfigProperty(name = "mole.height", defaultValue = "200")
    int height;

    /** Bordered windows have a close button, as in apocalypse. */
    @ConfigProperty(name = "mole.borderless", defaultValue = "false")
    boolean borderless;

    /** A target is a mole the player has to hit. */
    @ConfigProperty(name = "mole.target", defaultValue = "false")
    boolean target;

    /** A mole that appears during a game, rather than one of the first fleet; it makes an entrance. */
    @ConfigProperty(name = "mole.replacement", defaultValue = "false")
    boolean replacement;

    /** Molecam's feed; when there is one, {@link SwtMole} takes over. */
    @ConfigProperty(name = "mole.video-url")
    Optional<String> videoUrl;

    /** The controller's websocket for this mole, where it sends where to put the window, so it can run from the mouse. */
    @ConfigProperty(name = "mole.motion-url")
    Optional<String> motionUrl;

    /** When the controller launched this mole, in microseconds since the epoch. */
    @ConfigProperty(name = "mole.spawned-at")
    Optional<Long> spawnedAtMicros;

    /** Where to fetch this mole's QR code, in multiplayer: a player who scans it closes the mole. */
    @ConfigProperty(name = "mole.qr-url")
    Optional<String> qrUrl;

    @Inject
    EntranceConfig entranceConfig;

    private Image qr;

    private OptionalDouble quarkusMillis = OptionalDouble.empty();
    private Shell shell;
    private Entrance entrance;
    private Image picture;
    private List<GameLayout.Line> lines;
    private Font timeFont;
    private Font captionFont;

    void started(@Observes StartupEvent event) {
        quarkusMillis = QuarkusStartup.millisSinceBoot();
    }

    /** On the user interface thread, the process's first on macOS, once Quarkus has started. */
    void open(@Observes SwtStartupEvent event) {
        if (videoUrl.isPresent()) {
            return;
        }
        Display display = event.display();
        if (role == Role.GAME_OVER) {
            GameOverShell.open(display, new Rectangle(x, y, width, height), message.strip(), gameOverOpacity);
            return;
        }
        // ON_TOP: float above other apps' windows. NO_FOCUS: don't take keyboard focus from whatever the user is
        // doing. DOUBLE_BUFFERED: the entrance redraws the window every frame, and mustn't flicker.
        shell = new Shell(display, SWT.ON_TOP | SWT.NO_FOCUS | SWT.DOUBLE_BUFFERED
                | (borderless ? SWT.NO_TRIM : SWT.SHELL_TRIM));
        shell.setText("PID " + ProcessHandle.current().pid());
        shell.setBackground(SwtColours.of(BACKGROUND));
        shell.setBounds(x, y, width, height);
        picture = loadPicture(display, target ? "/mole.png" : "/quarkus-hand-drawn.png");
        shell.addPaintListener(e -> paint(display, e.gc));
        if (target) {
            shell.setCursor(display.getSystemCursor(SWT.CURSOR_CROSS));
            shell.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseDown(MouseEvent e) {
                    shell.close();
                }
            });
        }
        shell.open();
        motionUrl.ifPresent(url -> ColourFeed.connect(URI.create(url), rgb -> {
        }, (dx, dy) -> display.asyncExec(() -> {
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
        if (replacement) {
            entrance = new Entrance(entranceConfig, shell, BACKGROUND);
            entrance.start();
        }
    }

    /** Loads a picture before the window opens, so it is in the first paint. */
    private static Image loadPicture(Display display, String resource) {
        try (InputStream in = SwtGameMole.class.getResourceAsStream(resource)) {
            return new Image(display, in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Fetches the QR code once the mole has painted, so it doesn't hold up the mole's start-up, and draws it when it
     * arrives. Without one (the server isn't there) the mole is as usual, with a gap where the code would be.
     */
    private void fetchQr(Display display, String url) {
        Thread.ofVirtual().start(() -> {
            byte[] png;
            try {
                HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
                // The server waits for ngrok's tunnel, so the first moles may wait for it
                connection.setConnectTimeout(2000);
                connection.setReadTimeout(65_000);
                try (InputStream in = connection.getInputStream()) {
                    png = in.readAllBytes();
                }
            } catch (IOException | RuntimeException e) {
                System.err.println("No QR code for this mole: " + e.getMessage());
                return;
            }
            display.asyncExec(() -> {
                if (!shell.isDisposed()) {
                    qr = new Image(display, new ByteArrayInputStream(png));
                    shell.redraw();
                }
            });
        });
    }

    private void paint(Display display, GC gc) {
        if (lines == null) {
            // Measure first, so the time doesn't include the font sizing below
            lines = GameLayout.lines(quarkusMillis, GameLayout.millisSinceLaunch(spawnedAtMicros));
            // Once this paint is done; asyncExec runs after the current event
            display.asyncExec(ColourFeed::ready);
            qrUrl.ifPresent(url -> display.asyncExec(() -> fetchQr(display, url)));
        }
        Rectangle area = shell.getClientArea();
        Color background = SwtColours.of(entrance != null ? entrance.background() : BACKGROUND);
        gc.setBackground(background);
        gc.fillRectangle(area);
        background.dispose();
        if (entrance != null) {
            entrance.paint(gc, area);
        }
        area = drawPicture(gc, area);
        if (qrUrl.isPresent()) {
            // Room is kept for the code from the start, so the text doesn't change size when it arrives
            area = drawQr(gc, area);
        }
        if (timeFont == null) {
            // Each line is a caption above a time; give the times most of the height
            Area text = new Area(area.x, area.y, area.width, area.height);
            Area timeSize = GameLayout.timeSize(text, lines.size());
            Area captionSize = GameLayout.captionSize(text, lines.size());
            timeFont = Texts.fit(display, gc, GameLayout.widest(lines), timeSize.width(), timeSize.height(),
                    SWT.NORMAL);
            captionFont = Texts.fit(display, gc, GameLayout.QUARKUS_CAPTION, captionSize.width(),
                    captionSize.height(), SWT.NORMAL);
        }
        gc.setTextAntialias(SWT.ON);
        Color text = SwtColours.of(TEXT);
        gc.setForeground(text);
        gc.setFont(captionFont);
        int captionHeight = gc.getFontMetrics().getHeight();
        gc.setFont(timeFont);
        int timeHeight = gc.getFontMetrics().getHeight();
        int top = GameLayout.firstLineTop(new Area(area.x, area.y, area.width, area.height), lines.size(),
                captionHeight, timeHeight);
        for (GameLayout.Line line : lines) {
            top = Texts.drawCentred(gc, line.caption(), captionFont, area, top);
            top = Texts.drawCentred(gc, line.time(), timeFont, area, top);
        }
        text.dispose();
    }

    /**
     * Draws the picture, scaled to fit the top of the window without changing its shape, and returns the area left
     * below it for the text.
     */
    private Rectangle drawPicture(GC gc, Rectangle area) {
        Rectangle source = picture.getBounds();
        Area window = new Area(area.x, area.y, area.width, area.height);
        Area spot = GameLayout.picture(window, source.width, source.height);
        gc.setInterpolation(SWT.HIGH);
        gc.drawImage(picture, 0, 0, source.width, source.height, spot.x(), spot.y(), spot.width(), spot.height());
        Area below = GameLayout.belowPicture(window, spot);
        return new Rectangle(below.x(), below.y(), below.width(), below.height());
    }

    /**
     * Draws the QR code, if it has arrived, as large as fits in the bottom of the area, and returns the area above it.
     */
    private Rectangle drawQr(GC gc, Rectangle area) {
        int side = Math.min(area.width, area.height * 3 / 5);
        int x = area.x + (area.width - side) / 2;
        int y = area.y + area.height - side;
        if (qr != null) {
            Rectangle source = qr.getBounds();
            // Sharp edges, so the code scans
            gc.setInterpolation(SWT.NONE);
            gc.drawImage(qr, 0, 0, source.width, source.height, x, y, side, side);
        }
        return new Rectangle(area.x, area.y, area.width, area.height - side);
    }

}
