package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** How long a stream has played (found by the review of 2026-12-29): only while it really goes on. */
public class PlayClockTest {
    private final PlayClock clock = new PlayClock();

    /** It plays 5 seconds, then buffers and is loaded again for more than a minute: that isn't a stream that works. */
    @Test
    public void bufferingIsNoTimePlayed() {
        clock.begin();
        clock.playing(true, 10_000);
        assertEquals("while it plays", 3_000, clock.playedMs(13_000));
        clock.playing(false, 15_000);
        assertEquals(5_000, clock.playedMs(85_000));
        clock.begin(); // ready again
        clock.playing(true, 85_000);
        clock.playing(true, 86_000); // told twice
        assertEquals("both times it played", 7_000, clock.playedMs(87_000));
        clock.playing(false, 88_000);
        assertEquals("and both still count once it stands still", 8_000, clock.playedMs(200_000));
    }

    /** An assistant took the sound at 1 s, the stream was ready at 11 s and went on at 21 s: until then nothing had played. */
    @Test
    public void theSoundTakenBeforeItIsReadyLeavesNoNegativeTime() {
        clock.playing(false, 1_000);
        clock.begin();
        assertTrue(clock.began());
        assertEquals(0, clock.playedMs(20_000));
        clock.playing(true, 21_000);
        assertEquals(0, clock.playedMs(21_000));
        assertEquals("65 seconds later", 65_000, clock.playedMs(86_000));
    }

    @Test
    public void anotherStreamStartsAtNothing() {
        clock.begin();
        clock.playing(true, 1_000);
        clock.reset();
        assertFalse(clock.began());
        assertEquals(0, clock.playedMs(100_000));
        clock.playing(false, 100_000); // the player's news of the one before
        assertEquals(0, clock.playedMs(100_000));
    }
}
