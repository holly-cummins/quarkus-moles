package org.acme.mole.swt;

import org.acme.mole.feed.Area;
import org.acme.mole.feed.GameOverLayout;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Font;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;

/**
 * The end of mole apocalypse: GAME OVER and the player's score, which stay up until the player presses Escape, or
 * {@link GameOverLayout#DISMISS_SECONDS} pass.
 * <p>
 * Making a window see-through makes its text see-through too, so this is two windows. A very transparent overlay
 * covers the screen, so the moles show through it, and it swallows the player's clicks. A solid card in the middle,
 * owned by the overlay so it stays on top of it, carries the text, so it stays readable. Neither has a close button,
 * and clicks do nothing, so players clicking frantically at the last moles can't dismiss it before seeing their score.
 * The overlay floats above every app, so Escape (the card takes the keyboard focus) or a timeout closes both, and the
 * process exits with its last window; otherwise a player who switched apps could never get out.
 */
final class GameOverShell {

    private static final int BACKGROUND = GameOverLayout.BACKGROUND;
    private static final int HEADLINE = GameOverLayout.HEADLINE;
    private static final int TEXT = GameOverLayout.TEXT;
    private static final String TITLE = GameOverLayout.TITLE;

    private final String score;
    private Font titleFont;
    private Font scoreFont;

    private GameOverShell(String score) {
        this.score = score;
    }

    /** @param overlayOpacity how opaque the overlay is, as a percentage */
    static void open(Display display, Rectangle screen, String score, int overlayOpacity) {
        GameOverShell game = new GameOverShell(score);
        Shell overlay = new Shell(display, SWT.ON_TOP | SWT.NO_FOCUS | SWT.NO_TRIM);
        overlay.setBackground(colour(BACKGROUND));
        overlay.setBounds(screen);
        overlay.setAlpha(GameOverLayout.opacity(overlayOpacity) * 255 / 100);

        Shell card = new Shell(overlay, SWT.ON_TOP | SWT.NO_TRIM | SWT.DOUBLE_BUFFERED);
        card.setBackground(colour(BACKGROUND));
        Area cardArea = GameOverLayout.card(new Area(screen.x, screen.y, screen.width, screen.height));
        card.setBounds(cardArea.x(), cardArea.y(), cardArea.width(), cardArea.height());
        card.addPaintListener(e -> game.paint(display, e.gc, card.getClientArea()));

        card.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.keyCode == SWT.ESC) {
                    close(overlay);
                }
            }
        });
        display.timerExec(GameOverLayout.DISMISS_SECONDS * 1000, () -> close(overlay));

        // The overlay first, so the card opens on top of it
        overlay.open();
        card.open();
        card.forceActive();
    }

    /** Closes the overlay, and the card it owns, which ends the process. */
    private static void close(Shell overlay) {
        if (!overlay.isDisposed()) {
            overlay.close();
        }
    }

    private void paint(Display display, GC gc, Rectangle area) {
        if (titleFont == null) {
            Area card = new Area(area.x, area.y, area.width, area.height);
            Area titleSize = GameOverLayout.titleSize(card);
            Area scoreSize = GameOverLayout.scoreSize(card);
            titleFont = Texts.fit(display, gc, TITLE, titleSize.width(), titleSize.height(), SWT.BOLD);
            scoreFont = Texts.fit(display, gc, score, scoreSize.width(), scoreSize.height(), SWT.NORMAL);
        }
        gc.setTextAntialias(SWT.ON);
        gc.setFont(titleFont);
        Point title = gc.textExtent(TITLE);
        gc.setFont(scoreFont);
        Point scoreSize = gc.textExtent(score);
        int y = area.y + (area.height - title.y - scoreSize.y) / 2;
        gc.setForeground(colour(HEADLINE));
        y = Texts.drawCentred(gc, TITLE, titleFont, area, y);
        gc.setForeground(colour(TEXT));
        Texts.drawCentred(gc, score, scoreFont, area, y);
    }

    private static Color colour(int rgb) {
        return new Color(rgb >> 16 & 0xff, rgb >> 8 & 0xff, rgb & 0xff);
    }
}
