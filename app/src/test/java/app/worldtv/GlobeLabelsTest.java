package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Where a time on the globe goes when another is in its way (GlobeView.fitBeside; owner, 2026-12-25: a wide time such
 * as "11:57 AM" left the time zone beside it without its own). Two labels are far enough apart when the one's middle
 * is outside an oval around the other's: as wide as both their rooms to the side, as high as both their rooms above.
 * One that is moved also keeps its box a gap from the other's, to the side or above. The numbers here are worked out
 * by hand from that, not with the code's own sums.
 */
public class GlobeLabelsTest {
    /** One label placed at 100, 100: 10 of room to each side, 5 above and below; its box is 8 to each side, 4 above and below. */
    private static float[] one() {
        return new float[]{100, 100, 10, 5, 8, 4};
    }

    private final float[] at = new float[2];

    /** A label like the one placed (room 10 by 5, box 8 by 4) wanted at x, y: it may move reach, with 1 between boxes. */
    private boolean fit(float[] placed, int used, float x, float y, float reach) {
        return GlobeView.fitBeside(placed, used, x, y, 10, 5, 8, 4, reach, 1, at);
    }

    @Test
    public void aLabelWithNothingInItsWayStaysWhereItIs() {
        assertEquals(6, GlobeView.LABEL);
        assertTrue(fit(one(), 6, 121, 100, 4)); // 21 to the side: the two rooms make 20
        assertArrayEquals(new float[]{121, 100}, at, 0);
        assertTrue(fit(one(), 6, 100, 89, 4)); // 11 above: the two rooms make 10
        assertArrayEquals(new float[]{100, 89}, at, 0);
        // Outside the oval it stays, whatever their boxes: 14 and 8 away (0.49 + 0.64 is over 1), boxes 2 and 0 apart.
        assertTrue(fit(one(), 6, 114, 108, 4));
        assertArrayEquals(new float[]{114, 108}, at, 0);
        assertTrue("none placed yet", fit(one(), 0, 100, 100, 0));
        assertArrayEquals(new float[]{100, 100}, at, 0);
    }

    @Test
    public void aLabelALittleTooCloseMovesStraightAwayJustFarEnough() {
        // 18 to the right where 20 are needed: 2 more. Their boxes are 4 apart there.
        assertTrue(fit(one(), 6, 118, 100, 4));
        assertEquals(120, at[0], 0.05);
        assertEquals(100, at[1], 0);
        // 9 below where 10 are needed: 1 more, and not sideways. Their boxes are 2 apart there.
        assertTrue(fit(one(), 6, 100, 109, 4));
        assertEquals(100, at[0], 0);
        assertEquals(110, at[1], 0.05);
    }

    @Test
    public void movedItKeepsItsBoxClearOfTheOthers() {
        // Up and to the left, 12 and 6: six tenths of the way each, 0.849 of far enough together (the root of 0.72).
        // Out of the oval is 1 / 0.849 times as far along the same line, 14.14 and 7.07: but there the boxes, 16 wide
        // and 8 high together, would lie over each other. 1 apart to the side takes 17: 17 / 12 times as far, 17 and
        // 8.5, which is 5.59 further along the line.
        assertFalse("5 allowed, 5.59 needed", fit(one(), 6, 88, 94, 5));
        assertTrue("6 allowed, 5.59 needed", fit(one(), 6, 88, 94, 6));
        assertEquals(100 - 17, at[0], 0.05);
        assertEquals(100 - 8.5, at[1], 0.05);
        // Nearly above it, 3 and 8.5 (0.0225 + 0.7225 is under 1): out of the oval at 3.48 and 9.85, boxes 1.85 apart.
        assertTrue(fit(one(), 6, 103, 108.5f, 6));
        assertEquals(103.48, at[0], 0.05);
        assertEquals(109.85, at[1], 0.05);
    }

    @Test
    public void aWiderLabelNeedsMoreRoomAndStillGetsIt() {
        // A wide time: 14 of room to its side and a box 12 to each side, not 10 and 8. 22 away was enough for the
        // narrow one (20); now 24 are needed, where the boxes are 4 apart.
        assertTrue(fit(one(), 6, 122, 100, 4));
        assertEquals("the narrow one fits where it is", 122, at[0], 0);
        assertTrue("the wide one was left out", GlobeView.fitBeside(one(), 6, 122, 100, 14, 5, 12, 4, 4, 1, at));
        assertEquals(124, at[0], 0.05);
        assertEquals(100, at[1], 0);
    }

    @Test
    public void itNeverMovesFurtherThanItMay() {
        assertFalse("2 are needed, 1.5 allowed", fit(one(), 6, 118, 100, 1.5f));
        assertTrue("2 are needed, 2.5 allowed", fit(one(), 6, 118, 100, 2.5f));
        assertFalse("a rank on Stats' globe never moves", fit(one(), 6, 118, 100, 0));
        assertFalse("right on the other: no way to go", fit(one(), 6, 100, 100, 50));
    }

    @Test
    public void itDoesNotMoveIntoAnotherLabel() {
        // A second label 38 to the right of the first: moved to 120, the new one would be 18 from it, too close again.
        float[] two = {100, 100, 10, 5, 8, 4, 138, 100, 10, 5, 8, 4};
        assertFalse(fit(two, 12, 118, 100, 4));
        // The second one further off (45 to the right): at 120 it is 25 from it, and fits.
        two[6] = 145;
        assertTrue(fit(two, 12, 118, 100, 4));
        assertEquals(120, at[0], 0.05);
        // Only the labels placed count: the second isn't there yet.
        two[6] = 138;
        assertTrue(fit(two, 6, 118, 100, 4));
        // Nor with its box over another's: a second label up to the right of where it moves to, 14 and 8 from there.
        // Outside that one's oval (0.49 + 0.64), but their boxes would be 2 below zero and 0 apart.
        float[] corner = {100, 100, 10, 5, 8, 4, 134, 92, 10, 5, 8, 4};
        assertFalse(fit(corner, 12, 118, 100, 4));
        corner[7] = 90; // 10 above: boxes 2 apart
        assertTrue(fit(corner, 12, 118, 100, 4));
        assertEquals(120, at[0], 0.05);
    }
}
