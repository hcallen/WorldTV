package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * A stream that comes to its end (a station's server closing the connection, a live playlist marked as over, a
 * recording played through) isn't one that doesn't work: it used to be counted as failed, and hidden with the
 * failed ones, after playing for hours (found in the code audit of 2026-12-17).
 */
public class EndedStreamTest {
    private static final long HOUR = 3_600_000;

    @Test
    public void oneThatPlayedForAWhileIsLoadedAgainWithGrowingPauses() {
        StallWatch w = new StallWatch();
        w.start(0);
        w.ready(); // it plays
        long[] pauses = {2_000, 4_000, 6_000};
        for (int i = 0; i < pauses.length; i++) {
            long now = HOUR + i * 20_000;
            StallWatch.End end = w.ended(now, now);
            assertEquals("end " + (i + 1), pauses[i], end.reloadIn);
            assertFalse(end.blame);
        }
    }

    @Test
    public void oneThatGoesOnEndingIsLeftButNotBlamed() {
        StallWatch w = new StallWatch();
        w.start(0);
        w.ready();
        for (int i = 0; i < 3; i++) assertTrue(w.ended(HOUR + i * 20_000, HOUR + i * 20_000).reloadIn >= 0);
        StallWatch.End fourth = w.ended(HOUR + 60_000, HOUR + 60_000); // the fourth end within three minutes
        assertEquals(-1, fourth.reloadIn);
        assertFalse("it did play: not noted as failing", fourth.blame);
    }

    @Test
    public void oneThatEndsBeforeItEverPlayedDoesntWork() {
        StallWatch w = new StallWatch();
        w.start(0);
        StallWatch.End end = w.ended(500, 0);
        assertEquals(-1, end.reloadIn);
        assertTrue(end.blame);
    }

    /**
     * A clip of a few seconds in place of a channel that is off the air plays, then ends: that channel doesn't work,
     * and it is noted as failing at once rather than played again and again (found in the review of the fix above).
     */
    @Test
    public void aShortClipThatEndsDoesntWork() {
        StallWatch w = new StallWatch();
        w.start(0);
        w.ready();
        StallWatch.End clip = w.ended(8_500, 8_000);
        assertEquals("not loaded again", -1, clip.reloadIn);
        assertTrue("noted as failing", clip.blame);
        assertTrue("just under a minute of it", w.ended(60_499, 59_999).blame);
        // A minute of it and more: it did work.
        StallWatch.End minute = w.ended(60_500, 60_000);
        assertFalse(minute.blame);
        assertEquals(2_000, minute.reloadIn);
    }

    /** A long recording is loaded again each time it ends, however often. */
    @Test
    public void aLongRecordingIsLoadedAgainEachTimeItEnds() {
        StallWatch w = new StallWatch();
        w.start(0);
        w.ready();
        for (int i = 1; i <= 12; i++) assertEquals("after " + i * 5 + " minutes", 2_000, w.ended(i * 300_000L, i * 300_000L).reloadIn);
    }
}
