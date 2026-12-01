package org.acme.mole.swing;

import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.net.URI;
import java.util.Optional;

import javax.swing.JFrame;
import javax.swing.JPanel;

import io.quarkiverse.desktop.awt.DesktopStartupEvent;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Singleton;
import org.acme.mole.feed.ColourFeed;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * A molecam mole drawn with Swing, to compare with the AWT mole: one {@link JFrame} that shows a single colour from
 * the controller's video feed. It does nothing else: no times, no logo, no clicks. It takes the same
 * {@code -Dmole.*} settings as the AWT mole, and ignores the ones it has no use for.
 * <p>
 * Swing sits on AWT, so on macOS each window still gets AWT's own Metal pipeline; this is here to show whether the
 * lightweight components on top make any difference to that. The window closes, and the mole exits, when the
 * controller goes.
 */
@Singleton
public class SwingMole {

    private static final Color BACKGROUND = new Color(ColourFeed.BACKGROUND);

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

    private JFrame frame;
    private JPanel panel;
    private boolean painted;

    /** Fired on the AWT event thread once Quarkus has started. */
    void open(@Observes DesktopStartupEvent event) {
        // Always on top, and not focusable: float above other apps' windows without stealing the keyboard
        frame = new JFrame("PID " + ProcessHandle.current().pid());
        frame.setUndecorated(borderless);
        frame.setAlwaysOnTop(true);
        frame.setFocusableWindowState(false);
        frame.setAutoRequestFocus(false);
        frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        panel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                // The panel is opaque, so Swing fills it with its background colour
                super.paintComponent(g);
                if (!painted) {
                    painted = true;
                    // Once this paint is done and sent to the window system; invokeLater runs after the current event
                    EventQueue.invokeLater(ColourFeed::ready);
                }
            }
        };
        panel.setOpaque(true);
        panel.setBackground(BACKGROUND);
        frame.setContentPane(panel);
        frame.setBounds(x, y, width, height);
        frame.setVisible(true);
        videoUrl.ifPresent(url -> ColourFeed.connect(URI.create(url),
                rgb -> EventQueue.invokeLater(() -> panel.setBackground(new Color(rgb))),
                (dx, dy) -> EventQueue.invokeLater(() -> frame.setLocation(x + dx, y + dy)),
                () -> EventQueue.invokeLater(frame::dispose)));
    }
}
