package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The globe's turn from one country to the next, on its own clock: how far along it is at a given time. */
public class GlobeTurnTest {

    @Test
    public void aTurnStartsStillGoesFastThenSlowsAndEnds() {
        long start = 1_000;
        assertEquals("at the start", 0f, GlobeView.turned(start, start), 0f);
        assertEquals("half the time: nearly all the way, 1 - 0.5^4", 0.9375f, GlobeView.turned(start, start + GlobeView.HOP_MS / 2), 1e-4f);
        assertEquals("there at its end", 1f, GlobeView.turned(start, start + GlobeView.HOP_MS), 0f);
        assertEquals("and stays there", 1f, GlobeView.turned(start, start + 10 * GlobeView.HOP_MS), 0f);
        assertEquals("a frame stamped before it started", 0f, GlobeView.turned(start, start - 16), 0f);
        float last = 0;
        for (long t = start; t <= start + GlobeView.HOP_MS; t += 16) {
            float now = GlobeView.turned(start, t);
            assertTrue("never back: " + last + " then " + now, now >= last);
            last = now;
        }
    }
}
