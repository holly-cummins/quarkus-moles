package org.acme.mole.feed;

/**
 * The end of mole apocalypse: GAME OVER and the player's score, which stay up until the controller is stopped. Its
 * look, the same for every toolkit.
 * <p>
 * Making a window see-through makes its text see-through too, so a toolkit makes this two windows. A very transparent
 * overlay covers the screen, so the moles show through it, and it swallows the player's clicks. A solid card in the
 * middle, owned by the overlay so it stays on top of it, carries the text, so it stays readable. Neither can be closed
 * by clicking: players clicking frantically at the last moles would dismiss it before seeing their score.
 */
public final class GameOverLayout {

    public static final int BACKGROUND = 0x1C1008;
    public static final int HEADLINE = 0xFF3B30;
    public static final int TEXT = 0xFFF4E0;
    public static final String TITLE = "GAME OVER";

    private GameOverLayout() {
    }

    /** Where the card goes on the screen. */
    public static Area card(Area screen) {
        int width = screen.width() * 70 / 100;
        int height = screen.height() * 40 / 100;
        return new Area(screen.x() + (screen.width() - width) / 2, screen.y() + (screen.height() - height) / 2, width,
                height);
    }

    /** The widest and tallest the title can be on a card of this size. */
    public static Area titleSize(Area card) {
        return new Area(0, 0, card.width() * 90 / 100, card.height() * 55 / 100);
    }

    /** The widest and tallest the score can be on a card of this size. */
    public static Area scoreSize(Area card) {
        return new Area(0, 0, card.width() * 85 / 100, card.height() * 16 / 100);
    }

    /** The overlay's opacity as a percentage, kept to 0 to 100. */
    public static int opacity(int percent) {
        return Math.clamp(percent, 0, 100);
    }
}
