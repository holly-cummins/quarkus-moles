package org.acme.mole;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.MediaTracker;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.quarkiverse.desktop.awt.DesktopStartupEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.acme.mole.feed.ColourFeed;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * A single mole: one AWT window, placed where the controller tells it to be.
 * Geometry arrives as system properties (e.g. {@code -Dmole.x=100}) so the
 * window can paint immediately, without waiting for any network round trip.
 * <p>
 * The window shows its PID in the title bar. Its contents show two startup times: how long Quarkus took to
 * start, as in its "started in" log line, and how long it took from being launched to the window's first paint.
 * <p>
 * One mole at a time is the target: it shows a mole, and closes when clicked. The other moles show the Quarkus logo,
 * and clicks on them do nothing; molecam's moles show only their colour. A mole that appears during a game, rather than at the start, makes an {@link Entrance}.
 * <p>
 * Once its window has painted, the mole prints {@value #READY} on its own line, so the controller knows it is up.
 * When its window closes, the mole exits.
 * <p>
 * With {@code -Dmole.role=GAME_OVER}, the process shows the {@link GameOverWindow} instead of a mole.
 */
@Singleton
public class MoleWindow {

    private static final Color BACKGROUND = new Color(ColourFeed.BACKGROUND);
    private static final Color TEXT = new Color(0xFF, 0xF4, 0xE0);
    private static final String QUARKUS_CAPTION = "Quarkus started in";
    private static final String PAINT_CAPTION = "window painted in";
    static final String READY = "mole-ready";

    public enum Role {
        MOLE,
        GAME_OVER
    }

    @ConfigProperty(name = "mole.role", defaultValue = "MOLE")
    Role role;

    /**
     * On macOS, keep JVM moles out of the Dock too. Off by default: a Dock full of JVM moles shows that each is its
     * own process. Native moles never get an icon either way, thanks to the Info.plist built into them.
     */
    @ConfigProperty(name = "mole.macos.hide-dock-icon", defaultValue = "false")
    boolean hideDockIcon;

    /**
     * Clicks the mole, as a player would, this long after it opens. The Leyden training run uses it (see the
     * {@code training} profile in application.properties): the mole starts, paints, makes its entrance and is hit,
     * then exits, so the AOT cache learns all of that.
     */
    @ConfigProperty(name = "mole.auto-click-after-millis")
    Optional<Integer> autoClickAfterMillis;

    /** The score, for the game-over screen. */
    @ConfigProperty(name = "mole.message", defaultValue = " ")
    String message;

    /** How opaque the game-over screen's background is, as a percentage; low, so the moles show through. */
    @ConfigProperty(name = "mole.game-over.background-opacity", defaultValue = "20")
    int gameOverOpacity;

    @ConfigProperty(name = "mole.id", defaultValue = "0")
    int id;

    @ConfigProperty(name = "mole.x", defaultValue = "100")
    int x;

    @ConfigProperty(name = "mole.y", defaultValue = "100")
    int y;

    @ConfigProperty(name = "mole.width", defaultValue = "200")
    int width;

    @ConfigProperty(name = "mole.height", defaultValue = "200")
    int height;

    /** Borderless windows tile seamlessly (molecam); bordered ones have a close button (apocalypse). */
    @ConfigProperty(name = "mole.borderless", defaultValue = "false")
    boolean borderless;

    /** A target is a mole the player has to hit. */
    @ConfigProperty(name = "mole.target", defaultValue = "false")
    boolean target;

    /** A mole that appears during a game, rather than one of the first fleet; it makes an entrance. */
    @ConfigProperty(name = "mole.replacement", defaultValue = "false")
    boolean replacement;

    /**
     * Show molecam's colours instead of the usual contents: the mole connects to this websocket URL, where the
     * controller sends it its pixel of the video, and the whole mole is that colour. When the connection closes (the
     * controller has gone), the mole closes.
     */
    @ConfigProperty(name = "mole.video-url")
    Optional<String> videoUrl;

    /**
     * In the games: the controller's websocket for this mole, where it sends where to put the window, as an offset
     * from its tile, so moles can run away from the mouse pointer. The mole closes when the connection does.
     */
    @ConfigProperty(name = "mole.motion-url")
    Optional<String> motionUrl;

    @Inject
    EntranceConfig entranceConfig;

    /**
     * When the controller launched this mole, in microseconds since the epoch. Without it (a mole started by hand),
     * the OS's record of the process start time is used, which on Linux is only accurate to 10 ms.
     */
    @ConfigProperty(name = "mole.spawned-at")
    Optional<Long> spawnedAtMicros;

    private Frame frame;
    private Canvas canvas;
    private OptionalDouble quarkusMillis = OptionalDouble.empty();
    private List<String[]> lines;
    private Font timeFont;
    private Font captionFont;
    /** The picture at the top of the window: a mole for a target, the Quarkus logo for the rest. */
    private Image picture;
    private Entrance entrance;
    /** Molecam's latest colour for this mole, or null until the first arrives. */
    private volatile Color colour;

    void started(@Observes StartupEvent event) {
        quarkusMillis = QuarkusStartup.millisSinceBoot();
        if (hideDockIcon) {
            // Read when AWT starts, which is after this, before the user interface opens
            System.setProperty("apple.awt.UIElement", "true");
        }
    }

    /** Fired on the AWT event thread once Quarkus has started. */
    void open(@Observes DesktopStartupEvent event) {
        if (role == Role.GAME_OVER) {
            GameOverWindow.open(new Rectangle(x, y, width, height), message.strip(), gameOverOpacity);
        } else {
            openMole();
        }
    }

    private void openMole() {
        // Always on top: float above other apps' windows, and take a click even when this mole isn't the active app.
        // Not focusable: a new mole doesn't steal keyboard focus from whatever the user is doing.
        //
        // AWT sets the window's outer bounds, title bar included, so bordered moles should fit their tiles; on Linux
        // that depends on the window manager reporting its frame size in time.
        frame = new Frame("PID " + ProcessHandle.current().pid());
        frame.setUndecorated(borderless);
        frame.setAlwaysOnTop(true);
        frame.setFocusableWindowState(false);
        frame.setAutoRequestFocus(false);
        frame.setBackground(BACKGROUND);
        frame.setBounds(x, y, width, height);
        canvas = new Canvas() {
            @Override
            public void update(Graphics g) {
                // Every pixel gets painted, so skip AWT's clearing to the background first, which flickers
                paint(g);
            }

            @Override
            public void paint(Graphics g) {
                MoleWindow.this.paint((Graphics2D) g);
            }
        };
        canvas.setBackground(BACKGROUND);
        frame.add(canvas);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close();
            }
        });
        if (videoUrl.isEmpty()) {
            picture = loadPicture(target ? "/mole.png" : "/quarkus-hand-drawn.png");
        }
        if (target) {
            canvas.setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            canvas.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    close();
                }
            });
        }
        frame.setVisible(true);
        videoUrl.or(() -> motionUrl).ifPresent(url -> ColourFeed.connect(URI.create(url), rgb -> {
            colour = new Color(rgb);
            canvas.repaint();
        }, (dx, dy) -> EventQueue.invokeLater(() -> frame.setLocation(x + dx, y + dy)),
                () -> EventQueue.invokeLater(this::close)));
        if (replacement) {
            entrance = new Entrance(entranceConfig, canvas, BACKGROUND);
            entrance.start();
        }
        autoClickAfterMillis.ifPresent(delay -> Thread.ofPlatform().daemon().name("mole-auto-click").start(() -> {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(delay));
            // The same listeners a real click runs; a target closes
            EventQueue.invokeLater(() -> canvas.dispatchEvent(new MouseEvent(canvas, MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(), 0, canvas.getWidth() / 2, canvas.getHeight() / 2, 1, false,
                    MouseEvent.BUTTON1)));
        }));
    }

    /** Closes the window; the mole exits once its last window has closed. */
    private void close() {
        frame.dispose();
    }

    /** Loads a picture before the window opens, so it is in the first paint. */
    private Image loadPicture(String resource) {
        Image image;
        try (InputStream in = MoleWindow.class.getResourceAsStream(resource)) {
            image = Toolkit.getDefaultToolkit().createImage(in.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        MediaTracker tracker = new MediaTracker(canvas);
        tracker.addImage(image, 0);
        try {
            tracker.waitForAll();
        } catch (InterruptedException e) {
            // Paint without waiting; the picture appears once it has loaded
            Thread.currentThread().interrupt();
        }
        return image;
    }

    private void paint(Graphics2D g) {
        if (lines == null) {
            // Measure first, so the time doesn't include the font sizing below
            String paintTime = formatMillis(millisSinceLaunch());
            lines = new ArrayList<>();
            quarkusMillis.ifPresent(millis -> lines.add(new String[] { QUARKUS_CAPTION, formatMillis(millis) }));
            lines.add(new String[] { PAINT_CAPTION, paintTime });
            // Once this paint is done and sent to the window system; invokeLater runs after the current event
            EventQueue.invokeLater(() -> {
                Toolkit.getDefaultToolkit().sync();
                System.out.println(READY);
                System.out.flush();
            });
        }
        Rectangle area = new Rectangle(0, 0, canvas.getWidth(), canvas.getHeight());
        if (entrance != null && entrance.running()) {
            // Draw off screen, then copy, so the animation doesn't flicker
            Image buffer = canvas.createImage(area.width, area.height);
            Graphics2D offScreen = (Graphics2D) buffer.getGraphics();
            draw(offScreen, area);
            offScreen.dispose();
            g.drawImage(buffer, 0, 0, null);
            buffer.flush();
        } else {
            draw(g, area);
        }
    }

    private void draw(Graphics2D g, Rectangle area) {
        if (videoUrl.isPresent()) {
            // Nothing else, so the colour is all there is to see; black until the first arrives
            Color shown = colour;
            g.setColor(shown != null ? shown : BACKGROUND);
            g.fillRect(area.x, area.y, area.width, area.height);
            return;
        }
        g.setColor(entrance != null ? entrance.background() : BACKGROUND);
        g.fillRect(area.x, area.y, area.width, area.height);
        if (entrance != null) {
            entrance.paint(g, area);
        }
        if (picture != null) {
            area = drawPicture(g, area);
        }
        if (timeFont == null) {
            // Each line is a caption above a time; give the times most of the height
            int lineHeight = area.height / lines.size();
            String widestTime = lines.stream().map(line -> line[1]).reduce((a, b) -> a.length() >= b.length() ? a : b).get();
            timeFont = Text.fit(g, widestTime, area.width * 8 / 10, lineHeight * 6 / 10, Font.PLAIN);
            captionFont = Text.fit(g, QUARKUS_CAPTION, area.width * 8 / 10, lineHeight * 3 / 10, Font.PLAIN);
        }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(TEXT);
        int captionHeight = g.getFontMetrics(captionFont).getHeight();
        int timeHeight = g.getFontMetrics(timeFont).getHeight();

        int y = area.y + (area.height - lines.size() * (captionHeight + timeHeight)) / 2;
        for (String[] line : lines) {
            y = Text.drawCentred(g, line[0], captionFont, area, y);
            y = Text.drawCentred(g, line[1], timeFont, area, y);
        }
    }

    /**
     * Draws the picture, scaled to fit the top of the window without changing its shape, and returns the area left
     * below it for the text.
     */
    private Rectangle drawPicture(Graphics2D g, Rectangle area) {
        double maxWidth = area.width * 8 / 10.0;
        double maxHeight = area.height * 55 / 100.0;
        int imageWidth = Math.max(1, picture.getWidth(canvas));
        int imageHeight = Math.max(1, picture.getHeight(canvas));
        double scale = Math.min(maxWidth / imageWidth, maxHeight / imageHeight);
        int width = (int) Math.round(imageWidth * scale);
        int height = (int) Math.round(imageHeight * scale);
        int margin = area.height / 20;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(picture, area.x + (area.width - width) / 2, area.y + margin, width, height, canvas);
        int used = margin + height;
        return new Rectangle(area.x, area.y + used, area.width, area.height - used);
    }

    private static String formatMillis(double millis) {
        return String.format("%.1f ms", millis);
    }

    private double millisSinceLaunch() {
        long now = micros(Instant.now());
        long launched = spawnedAtMicros.orElseGet(
                () -> ProcessHandle.current().info().startInstant().map(MoleWindow::micros).orElse(now));
        return (now - launched) / 1000.0;
    }

    private static long micros(Instant instant) {
        return ChronoUnit.MICROS.between(Instant.EPOCH, instant);
    }
}
