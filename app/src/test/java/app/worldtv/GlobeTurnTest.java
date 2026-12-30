package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The globe's way from one country to the next (owner, 2026-12-30: "not so jerky and constantly zooming in and out quickly"). */
public class GlobeTurnTest {
    private static final int STEPS = 100;

    /** From rest it sets off slowly, is halfway at half the time and comes to rest: no step of it is a jump. */
    @Test
    public void aTurnSetsOffAndEndsGently() {
        assertEquals(0, GlobeView.glide(40, 0, 0), 0);
        assertEquals("halfway", 20, GlobeView.glide(40, 0, 0.5), 1e-9);
        assertEquals(40, GlobeView.glide(40, 0, 1), 1e-9);
        double most = 0;
        for (int i = 1; i <= STEPS; i++) {
            double step = GlobeView.glide(40, 0, i / (double) STEPS) - GlobeView.glide(40, 0, (i - 1) / (double) STEPS);
            assertTrue("back at " + i, step >= 0);
            most = Math.max(most, step);
        }
        assertTrue("in one of a hundred steps " + most + " of 40", most <= 40 * 0.0151); // even steps are 0.4; the turn before had 1.6
        assertTrue("no gentle start", GlobeView.glide(40, 0, 0.1) < 40 * 0.03);
        assertTrue("no gentle end", GlobeView.glide(40, 0, 0.9) > 40 * 0.97);
    }

    /** Another hop on the way goes on at the speed there is, to where it leads, and rests there. */
    @Test
    public void anotherHopGoesOnAtTheSameSpeed() {
        double speed = GlobeView.glideSpeed(40, 0, 0.6), small = 1e-6;
        assertEquals("the speed told is the way's", (GlobeView.glide(40, 0, 0.6 + small) - GlobeView.glide(40, 0, 0.6)) / small, speed, 1e-3);
        assertEquals("goes on as fast", speed, GlobeView.glide(30, speed, small) / small, 1e-3);
        assertEquals("and gets there", 30, GlobeView.glide(30, speed, 1), 1e-9);
        assertEquals("at rest", 0, GlobeView.glideSpeed(30, speed, 1), 1e-9);
        for (int i = 0; i <= STEPS; i++) assertTrue("far past it", GlobeView.glide(30, speed, i / (double) STEPS) < 30 * 1.1);
    }

    /** Among countries of ordinary sizes the zoom stays; for one that is too large or too small for it, it changes only as far as needed. */
    @Test
    public void theZoomStaysWhereTheNextCountryIsSeenWell() {
        double europe = 2.2;
        for (double ideal : new double[]{1.3, 1.8, 2.8, 3.5}) assertEquals("ideal " + ideal, europe, GlobeView.steady(europe, ideal, 9, false, 0.8), 0);
        assertEquals("too close for a large one: out, but not all the way", 1.8, GlobeView.steady(3.5, 0.9, 9, false, 0.8), 1e-9);
        assertEquals("all of it stays in view", 1.2, GlobeView.steady(3.5, 0.9, 1.2, false, 0.8), 1e-9);
        assertEquals("too far for a small one: in, but not all the way", 1.75, GlobeView.steady(0.9, 3.5, 30, false, 0.8), 1e-9);
        assertEquals("then a large one leaves it there", 1.75, GlobeView.steady(1.75, 0.9, 9, false, 0.8), 0);
        assertEquals("one with its time zones needs their room", 2, GlobeView.steady(0.9, 2.6, 9, true, 0.8), 1e-9);
        assertEquals("never farther than the whole earth", 0.8, GlobeView.steady(0.5, 0.8, 1, false, 0.8), 1e-9);
    }

    /** Review of 2026-12-30: the close-up went by the country's own distance, up to six times closer than the one there was. */
    @Test
    public void theCloseUpIsThreeTimesCloserThanItWas() {
        assertEquals(6.6, GlobeView.closer(2.2, 2.8, 8.4), 1e-9);
        assertEquals("a small country comes closer still", 6, GlobeView.closer(1, 3.5, 21), 1e-9);
        assertEquals("never past the closest there is", 21, GlobeView.closer(7, 3.5, 21), 1e-9);
    }

    /** Close up, going on zooms only as far as needed (review of 2026-12-30: from Slovenia to Croatia it went out to half and in again). */
    @Test
    public void closeUpTheZoomStaysFromCountryToCountryToo() {
        assertEquals("small to ordinary", 16.2, GlobeView.steadyClose(16.2, 8.5, 10), 0);
        assertEquals("a small one comes closer", 12.7, GlobeView.steadyClose(6.3, 12.7, 21), 1e-9);
        assertEquals("then an ordinary one leaves it there", 12.7, GlobeView.steadyClose(12.7, 6.3, 8.1), 0);
        assertEquals("too close for a large one", 6, GlobeView.steadyClose(16, 2.5, 3), 1e-9);
    }
}
