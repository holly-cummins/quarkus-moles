package org.acme.controller;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class MosaicTest {

    /** 4 x 4 tiles of 100 x 100, touching. */
    private final Grid grid = new Grid(4, 4, 100, 100, 0, 0, 0);
    /** Every slot but 15, the bottom right, has a mole. */
    private final List<Tile> occupied = grid.tiles().subList(0, 15);
    private final Mosaic mosaic = new Mosaic(grid, occupied, null, null);

    /** A grey frame, with these slots flickering between black and white from frame to frame. */
    private static byte[] frame(int number, int... busy) {
        byte[] frame = new byte[16 * 3];
        Arrays.fill(frame, (byte) 128);
        for (int slot : busy) {
            byte value = (byte) (number % 2 == 0 ? 0 : 255);
            Arrays.fill(frame, slot * 3, slot * 3 + 3, value);
        }
        return frame;
    }

    private void play(double seconds, int... busy) {
        for (int i = 0; i < seconds * 30; i++) {
            mosaic.observe(frame(i, busy));
            mosaic.step(1 / 30.0);
        }
    }

    @Test
    void aPlainPictureMovesNoOne() {
        play(3);
        for (int mole = 0; mole < 15; mole++) {
            assertEquals(mole, mosaic.slot(mole));
            assertArrayEquals(new int[] { 0, 0 }, mosaic.offset(mole));
        }
    }

    @Test
    void theNearestDullMoleMovesToAnInterestingEmptySlot() {
        // The empty slot 15 is busy, and so is slot 11 above it, so 11's mole stays; 14, to the left, is the nearest
        // dull one
        play(3, 15, 11);
        assertEquals(15, mosaic.slot(14));
        assertEquals(15, mosaic.colourSlot(14));
        // Its window is now over slot 15, a tile to the right of its home
        assertArrayEquals(new int[] { 100, 0 }, mosaic.offset(14));
        assertEquals(11, mosaic.slot(11));
    }

    @Test
    void aMoleJumpsStraightToItsNewSlot() {
        // Frame by frame, until the mole changes slot: by then its window is all the way there, in one move
        for (int i = 0; i < 90 && mosaic.slot(14) == 14; i++) {
            mosaic.observe(frame(i, 15, 11));
            mosaic.step(1 / 30.0);
            assertArrayEquals(mosaic.slot(14) == 14 ? new int[] { 0, 0 } : new int[] { 100, 0 }, mosaic.offset(14));
        }
        assertEquals(15, mosaic.slot(14));
    }

    @Test
    void aMoleThatHasGoneLeavesItsSlotFree() {
        mosaic.gone(11);
        assertEquals(-1, mosaic.slot(11));
        // Slot 11 is empty now, and busy, so a mole moves in
        play(3, 11);
        long in11 = IntStream.range(0, 16).filter(m -> mosaic.slot(m) == 11).count();
        assertEquals(1, in11);
    }

    @Test
    void noMoleMovesWhileThePointerIsOverThePicture() {
        double[][] at = { { 250, 150 } };
        Mosaic held = new Mosaic(grid, occupied, null, () -> at[0]);
        for (int i = 0; i < 90; i++) {
            held.observe(frame(i, 15, 11));
            held.step(1 / 30.0);
        }
        assertEquals(14, held.slot(14));
        // The pointer goes to another screen, so the mole moves
        at[0] = new double[] { 1000, 150 };
        for (int i = 0; i < 30; i++) {
            held.observe(frame(i, 15, 11));
            held.step(1 / 30.0);
        }
        assertEquals(15, held.slot(14));
    }

    @Test
    void thePictureEndsAtTheGrid() {
        double[][] at = { null };
        Mosaic held = new Mosaic(grid, occupied, null, () -> at[0]);
        at[0] = new double[] { 0, 0 };
        assertEquals(true, held.pointerOverPicture());
        at[0] = new double[] { 399, 399 };
        assertEquals(true, held.pointerOverPicture());
        at[0] = new double[] { 400, 200 };
        assertEquals(false, held.pointerOverPicture());
        // A pointer the controller can't find holds nothing
        at[0] = null;
        assertEquals(false, held.pointerOverPicture());
    }
}
