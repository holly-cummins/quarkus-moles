package org.acme.mole;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;

import org.acme.mole.feed.Area;
import org.acme.mole.feed.GameOverLayout;

/**
 * The end of mole apocalypse: GAME OVER and the player's score, which stay up until the controller is stopped.
 * <p>
 * Making a window see-through makes its text see-through too, so this is two windows. A very transparent overlay
 * covers the screen, so the moles show through it, and it swallows the player's clicks. A solid card in the middle,
 * owned by the overlay so it stays on top of it, carries the text, so it stays readable. Neither can be closed by
 * clicking or by the window system (an AWT window ignores close requests unless told otherwise): players clicking
 * frantically at the last moles would dismiss it before seeing their score.
 */
final class GameOverWindow {

    private static final Color BACKGROUND = new Color(GameOverLayout.BACKGROUND);
    private static final Color HEADLINE = new Color(GameOverLayout.HEADLINE);
    private static final Color TEXT = new Color(GameOverLayout.TEXT);
    private static final String TITLE = GameOverLayout.TITLE;

    private final Frame overlay;
    private final Window card;
    private final String score;
    private Font titleFont;
    private Font scoreFont;

    /**
     * @param overlayOpacity how opaque the overlay is, as a percentage. It only takes effect where the window system
     *                       supports see-through windows: always on macOS, and on Linux with a compositing window
     *                       manager.
     */
    private GameOverWindow(Rectangle screen, String score, int overlayOpacity) {
        this.score = score;
        overlay = new Frame(TITLE);
        overlay.setUndecorated(true);
        overlay.setAlwaysOnTop(true);
        overlay.setFocusableWindowState(false);
        overlay.setBackground(BACKGROUND);
        overlay.setBounds(screen);
        GraphicsDevice device = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        if (device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) {
            overlay.setOpacity(GameOverLayout.opacity(overlayOpacity) / 100f);
        }

        card = new Window(overlay);
        card.setAlwaysOnTop(true);
        card.setFocusableWindowState(false);
        card.setBackground(BACKGROUND);
        Area cardArea = GameOverLayout.card(new Area(screen.x, screen.y, screen.width, screen.height));
        card.setBounds(cardArea.x(), cardArea.y(), cardArea.width(), cardArea.height());
        card.add(new Canvas() {
            @Override
            public void paint(Graphics g) {
                GameOverWindow.this.paint((Graphics2D) g, new Rectangle(0, 0, getWidth(), getHeight()));
            }
        });
    }

    static void open(Rectangle screen, String score, int overlayOpacity) {
        GameOverWindow window = new GameOverWindow(screen, score, overlayOpacity);
        // The overlay first, so the card opens on top of it
        window.overlay.setVisible(true);
        window.card.setVisible(true);
    }

    private void paint(Graphics2D g, Rectangle area) {
        if (titleFont == null) {
            Area card = new Area(area.x, area.y, area.width, area.height);
            Area titleSize = GameOverLayout.titleSize(card);
            Area scoreSize = GameOverLayout.scoreSize(card);
            titleFont = Text.fit(g, TITLE, titleSize.width(), titleSize.height(), Font.BOLD);
            scoreFont = Text.fit(g, score, scoreSize.width(), scoreSize.height(), Font.PLAIN);
        }
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int titleHeight = g.getFontMetrics(titleFont).getHeight();
        int scoreHeight = g.getFontMetrics(scoreFont).getHeight();
        int y = area.y + (area.height - titleHeight - scoreHeight) / 2;
        g.setColor(HEADLINE);
        y = Text.drawCentred(g, TITLE, titleFont, area, y);
        g.setColor(TEXT);
        Text.drawCentred(g, score, scoreFont, area, y);
    }
}
