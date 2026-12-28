package app.worldtv;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * A text too long for its window: it waits 3 s at its start, moves up a line every 2.5 s, waits 6 s at its end
 * (owner, 2026-12-28: "wait a bit longer at the end before restarting so it gives people enough time to read it";
 * 2.5 s until then) and does so three times (owner, 2026-12-23). Here: two lines of 40 px too many, so 5 s of moving
 * and 14 s a pass.
 */
public class LineScrollTest {
    private static final int OVER = 80, LINE = 40;

    @Test
    public void itWaitsThenMovesUpALineAtATimeAndWaitsAtItsEnd() {
        assertEquals(0, LineScroll.offset(0, OVER, LINE));
        assertEquals("still waiting at its start", 0, LineScroll.offset(3000, OVER, LINE));
        assertEquals("one line up after 2.5 s of moving", 40, LineScroll.offset(5500, OVER, LINE));
        assertEquals("half a line further", 60, LineScroll.offset(6750, OVER, LINE));
        assertEquals("at its end", 80, LineScroll.offset(8000, OVER, LINE));
        assertEquals("still there to be read when it used to start over, 2.5 s later", 80, LineScroll.offset(10_500, OVER, LINE));
        assertEquals("it stays there for 6 s, never past its last line", 80, LineScroll.offset(13_999, OVER, LINE));
        assertEquals(14_000, LineScroll.passMs(OVER, LINE));
    }

    @Test
    public void itGoesByThreeTimesAndThenRests() {
        assertEquals(3, LineScroll.PASSES);
        assertEquals("the second time starts at the top", 0, LineScroll.offset(14_000, OVER, LINE));
        assertEquals(40, LineScroll.offset(14_000 + 5500, OVER, LINE));
        assertEquals("the third time", 40, LineScroll.offset(28_000 + 5500, OVER, LINE));
        assertEquals("the end of the third", 80, LineScroll.offset(41_999, OVER, LINE));
        assertEquals("no fourth time", -1, LineScroll.offset(42_000, OVER, LINE));
        assertEquals(-1, LineScroll.offset(42_000 + 5500, OVER, LINE));
        assertEquals(-1, LineScroll.offset(600_000, OVER, LINE));
    }

    @Test
    public void aTextThatFitsNeverMoves() {
        assertEquals(-1, LineScroll.offset(0, 0, LINE));
        assertEquals(-1, LineScroll.offset(5500, 0, LINE));
        assertEquals("room to spare", -1, LineScroll.offset(5500, -12, LINE));
    }

    /** Nothing is drawn while it waits: the next look is when the wait ends; moving, one pixel later. */
    @Test
    public void itSleepsUntilThereIsSomethingToMove() {
        assertEquals(3000, LineScroll.untilNextMs(0, OVER, LINE));
        assertEquals(2000, LineScroll.untilNextMs(1000, OVER, LINE));
        assertEquals("a pixel of a 40 px line takes 62 ms", 62, LineScroll.untilNextMs(4000, OVER, LINE));
        assertEquals("waiting at its end, until the next time through", 5000, LineScroll.untilNextMs(9000, OVER, LINE));
        assertEquals("the same in the second time through", 2000, LineScroll.untilNextMs(14_000 + 1000, OVER, LINE));
        assertEquals("never faster than the screen draws", 16, LineScroll.untilNextMs(4000, 4000, 400));
    }
}
