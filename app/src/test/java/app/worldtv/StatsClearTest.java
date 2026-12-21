package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

public class StatsClearTest {
    /**
     * The writer thread holds the "writing" lock and then wants the Stats lock. Clear stats, on the main
     * thread, must not hold the Stats lock while it waits for "writing", or both wait for ever.
     */
    @Test
    public void clearDuringAWriteDoesNotDeadlock() throws Exception {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        Field f = Stats.class.getDeclaredField("writing");
        f.setAccessible(true);
        Object writing = f.get(st);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch clearing = new CountDownLatch(1);
        Thread writer = new Thread(() -> {
            synchronized (writing) {              // as write() does: "writing" first...
                holding.countDown();
                try {
                    clearing.await(2, TimeUnit.SECONDS);
                    Thread.sleep(200);            // let clear() take what it takes
                } catch (InterruptedException ignored) {
                }
                synchronized (st) {               // ...then the Stats lock
                    st.total(false);
                }
            }
        });
        writer.setDaemon(true);
        writer.start();
        assertTrue(holding.await(2, TimeUnit.SECONDS));
        Thread main = new Thread(() -> {
            clearing.countDown();
            st.clear();
        });
        main.setDaemon(true);
        main.start();
        main.join(3000);
        writer.join(3000);
        assertFalse("Clear stats deadlocked with the writer", main.isAlive() || writer.isAlive());
        assertEquals(0, st.total(false));
    }

    /** What played on through Clear stats gained time again, but was never one more time watched. */
    @Test
    public void whatPlaysOnAfterAClearIsWatchedAgain() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        Channel two = Fakes.channel("two", "Two", "https://x.example/1", "https://x.example/2");
        String stream = "https://x.example/1";
        PlayCounter pane = new PlayCounter();
        pane.chosen();
        pane.record(st, 1_000, two, stream, "First", true);
        pane.record(st, 31_000, two, stream, "First", true);
        assertEquals(1, st.watched(two, null)[0]);

        st.clear();
        pane.startOver();
        pane.record(st, 40_000, two, stream, "First", true);
        assertEquals("nothing from before", 0, st.watched(two, null)[1]);
        pane.record(st, 49_999, two, stream, "First", true);
        assertEquals("not for ten seconds yet", 0, st.watched(two, null)[0]);
        pane.record(st, 70_000, two, stream, "First", true);
        assertEquals("the time since", 30_000, st.watched(two, null)[1]);
        assertEquals("the channel, once", 1, st.watched(two, null)[0]);
        assertEquals("its stream, once", 1, st.watched(two, stream)[0]);
    }

    /** A radio station that failed makes its country's number from the directory untrustworthy with Hide failed on. */
    @Test
    public void theCountriesOfFailedStationsAreKnown() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        Channel jazz = new Channel(true, "r1", "Jazz FM");
        jazz.country = "FR";
        Channel news = new Channel(false, "t1", "News");
        news.country = "DE";
        assertTrue(st.radioFailedIn().isEmpty());
        st.failed(jazz);
        st.failed(news);
        assertEquals("radio's only", java.util.Collections.singleton("FR"), st.radioFailedIn());
        st.worked(jazz, 0);
        assertTrue("once failed, it may be hidden again: no number from the directory", st.radioFailedIn().contains("FR"));
    }
}
