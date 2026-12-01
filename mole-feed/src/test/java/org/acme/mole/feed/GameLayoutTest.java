package org.acme.mole.feed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalDouble;

import org.junit.jupiter.api.Test;

class GameLayoutTest {

    @Test
    void largestFitFindsTheBiggestSizeThatFits() {
        assertEquals(37, GameLayout.largestFit(100, size -> size <= 37));
        assertEquals(6, GameLayout.largestFit(100, size -> false));
        assertEquals(10, GameLayout.largestFit(10, size -> true));
    }

    @Test
    void thePictureKeepsItsShapeAndTheTextGetsTheRest() {
        Area window = new Area(0, 0, 400, 200);
        Area picture = GameLayout.picture(window, 100, 50);
        assertEquals(2.0, picture.width() / (double) picture.height(), 0.05);
        assertTrue(picture.width() <= 320 && picture.height() <= 110);
        Area below = GameLayout.belowPicture(window, picture);
        assertEquals(picture.y() + picture.height(), below.y());
        assertEquals(200, below.y() + below.height());
    }

    @Test
    void theQuarkusTimeComesFirstWhenItIsKnown() {
        assertEquals(2, GameLayout.lines(OptionalDouble.of(12.34), 56.7).size());
        assertEquals("12.3 ms", GameLayout.lines(OptionalDouble.of(12.34), 56.7).getFirst().time());
        List<GameLayout.Line> unknown = GameLayout.lines(OptionalDouble.empty(), 56.7);
        assertEquals(1, unknown.size());
        assertEquals(GameLayout.PAINT_CAPTION, unknown.getFirst().caption());
    }

    @Test
    void coloursParseAndBlend() {
        assertEquals(0x4695EB, Colours.parse("#4695EB"));
        assertEquals(0x4695EB, Colours.parse("4695eb"));
        assertEquals(0xFFFFFF, Colours.blend(0xFFFFFF, 0x000000, 0));
        assertEquals(0x000000, Colours.blend(0xFFFFFF, 0x000000, 1));
    }
}
