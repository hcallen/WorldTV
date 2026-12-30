package app.worldtv;

import android.content.ComponentCallbacks2;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

/** When the Guide's programs are downloaded again, filled in again, or let go. */
public class GuideRefreshTest {
    private static final long HOUR = 60 * 60 * 1000L;
    private static final String FILE = "https://example.org/a.xml.gz";

    /**
     * With programs downloaded 6 hours ahead, they used to be downloaded again only once those 6 hours were up,
     * when the listings had run out: now after half that time. Longer ones are still downloaded again every 6 hours.
     */
    @Test
    public void programsAreDownloadedAgainBeforeTheyRunOut() throws Exception {
        assertEquals(3 * HOUR, Guide.keepMs(6 * HOUR));
        assertEquals(6 * HOUR, Guide.keepMs(12 * HOUR));
        assertEquals(6 * HOUR, Guide.keepMs(24 * HOUR));

        long now = 1_797_202_800_000L;
        Guide six = new Guide(Fakes.tempDir());
        try {
            six.ahead(6);
            six.put(FILE, Collections.emptyMap(), now - 2 * HOUR - HOUR / 2, six.aheadMs());
            assertFalse("2½ hours on", six.fileNeedsCheck(FILE, now));
            six.put(FILE, Collections.emptyMap(), now - 3 * HOUR - HOUR / 2, six.aheadMs());
            assertTrue("3½ hours on", six.fileNeedsCheck(FILE, now));
        } finally {
            six.shutdown();
        }
        Guide day = new Guide(Fakes.tempDir());
        try {
            day.put(FILE, Collections.emptyMap(), now - 3 * HOUR - HOUR / 2, day.aheadMs());
            assertFalse("a day ahead, 3½ hours on", day.fileNeedsCheck(FILE, now));
            day.put(FILE, Collections.emptyMap(), now - 6 * HOUR - HOUR / 2, day.aheadMs());
            assertTrue("a day ahead, 6½ hours on", day.fileNeedsCheck(FILE, now));
        } finally {
            day.shutdown();
        }
    }

    /**
     * Programs loaded while the clock was ahead are due now, not once the clock gets there: from a download, and
     * from the copy kept on disk.
     */
    @Test
    public void programsKeptWhileTheClockWasAheadAreDueNow() throws Exception {
        long now = System.currentTimeMillis(), tenDays = 10 * 24 * HOUR;
        Guide g = new Guide(Fakes.tempDir());
        try {
            g.put(FILE, Collections.emptyMap(), now + tenDays, g.aheadMs());
            assertTrue("loaded ten days from now", g.fileNeedsCheck(FILE, now));

            // Not https: asked for again, it fails at once, and says so.
            String file = "http://example.org/ahead.xml";
            Guide.writeSchedule(Collections.singletonMap("A", new Guide.Program[]{new Guide.Program(now - HOUR, now + 2 * HOUR, "On")}),
                    g.cacheFile(file), file, g.aheadMs(), null);
            assertTrue(g.cacheFile(file).setLastModified(now - HOUR));
            load(g, file);
            assertTrue("an hour old: read from disk", g.confirmed(new Guide.Ref("", file, "A"), now));
            assertFalse(g.failed(file));
            g.clearSchedules();
            assertTrue(g.cacheFile(file).setLastModified(now + tenDays));
            load(g, file);
            assertTrue("kept ten days from now, and read from disk as new", g.failed(file));
        } finally {
            g.shutdown();
        }
    }

    /**
     * A guide file that can't be downloaded again shows its older programs from disk, while some are still to come.
     * It failed all the same: it is asked for again after the half hour any failed one waits.
     */
    @Test
    public void aGuideThatCantBeDownloadedAgainShowsItsOlderPrograms() throws Exception {
        long now = System.currentTimeMillis();
        String file = "http://example.org/older.xml", over = "http://example.org/over.xml"; // not https: each fails at once
        Guide g = new Guide(Fakes.tempDir());
        try {
            // Kept 20 hours ago, when fewer hours ahead were asked for than now.
            Guide.writeSchedule(Collections.singletonMap("A", new Guide.Program[]{new Guide.Program(now - HOUR, now + 2 * HOUR, "On")}),
                    g.cacheFile(file), file, g.aheadMs() - HOUR, null);
            assertTrue(g.cacheFile(file).setLastModified(now - 20 * HOUR));
            load(g, file);
            Guide.Ref ref = new Guide.Ref("", file, "A");
            assertTrue("the older programs on disk weren't used", g.confirmed(ref, now));
            assertEquals("On", g.programs(ref, () -> { })[0].title);
            assertTrue("the download that failed isn't noted", g.failed(file));
            assertFalse("asked for again at once", g.fileNeedsCheck(file, now));
            forgetFailures(g);
            assertTrue("not asked for again after the half hour", g.fileNeedsCheck(file, now));

            // Programs that are all over aren't worth keeping in memory.
            Guide.writeSchedule(Collections.singletonMap("A", new Guide.Program[]{new Guide.Program(now - 30 * HOUR, now - 29 * HOUR, "Over")}),
                    g.cacheFile(over), over, g.aheadMs(), null);
            assertTrue(g.cacheFile(over).setLastModified(now - 40 * HOUR));
            load(g, over);
            assertTrue(g.failed(over));
            assertEquals(0, g.programs(new Guide.Ref("", over, "A"), () -> { }).length);
        } finally {
            g.shutdown();
        }
    }

    /** As after the half hour a failed guide file waits. */
    static void forgetFailures(Guide g) throws Exception {
        java.lang.reflect.Field f = Guide.class.getDeclaredField("failedAt");
        f.setAccessible(true);
        ((java.util.Map<?, ?>) f.get(g)).clear();
    }

    /** A guide file that failed while the clock was ahead is tried again now, not once the clock gets there. */
    @Test
    @SuppressWarnings("unchecked")
    public void aFailureNotedWhileTheClockWasAheadIsOver() throws Exception {
        Guide g = new Guide(Fakes.tempDir());
        try {
            java.lang.reflect.Field f = Guide.class.getDeclaredField("failedAt");
            f.setAccessible(true);
            java.util.Map<String, Long> failedAt = (java.util.Map<String, Long>) f.get(g);
            long now = System.currentTimeMillis();
            failedAt.put(FILE, now - 60_000);
            assertTrue("a minute ago: not tried again yet", g.failed(FILE));
            failedAt.put(FILE, now + 10 * 24 * HOUR);
            assertFalse("ten days from now", g.failed(FILE));
        } finally {
            g.shutdown();
        }
    }

    /** The Guide's rows, each of a channel of its own, in this order. */
    private static java.util.Map<Channel, Guide.Ref> rows(Guide.Ref... refs) {
        java.util.Map<Channel, Guide.Ref> rows = new java.util.LinkedHashMap<>();
        for (Guide.Ref r : refs) rows.put(Fakes.channel(r.id + ".us", r.id, "https://tv.example/" + r.id), r);
        return rows;
    }

    /** Asks for a guide file and waits until it is loaded or failed. */
    private static void load(Guide g, String file) throws InterruptedException {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        g.requestFile(file, done::countDown);
        assertTrue("never loaded", done.await(10, java.util.concurrent.TimeUnit.SECONDS));
    }

    /**
     * The Guide's tick fills the whole Guide again only when a row's listings ran out. A file that is only due to be
     * downloaded again (they come one at a time) is asked for, and its rows stay until it arrives.
     */
    @Test
    public void theGuideIsFilledAgainOnlyWhenListingsRunOut() throws Exception {
        long now = 1_797_202_800_000L;
        String fresh = "https://example.org/fresh.xml", over = "https://example.org/over.xml";
        Guide g = new Guide(Fakes.tempDir());
        try {
            g.put(FILE, Collections.singletonMap("A", new Guide.Program[]{new Guide.Program(now - HOUR, now + 2 * HOUR, "On")}),
                    now - 7 * HOUR, g.aheadMs()); // due again: kept for 6 hours
            g.put(fresh, Collections.singletonMap("B", new Guide.Program[]{new Guide.Program(now - HOUR, now + HOUR, "On")}),
                    now - HOUR, g.aheadMs());
            g.put(over, Collections.singletonMap("C", new Guide.Program[]{new Guide.Program(now - 2 * HOUR, now - HOUR, "Over")}),
                    now - HOUR, g.aheadMs());
            Guide.Ref due = new Guide.Ref("", FILE, "A"), ok = new Guide.Ref("", fresh, "B"), ran = new Guide.Ref("", over, "C");

            assertEquals(MainActivity.GUIDE_REDRAW, MainActivity.guideTickWork(g, rows(ok), now));
            assertEquals(MainActivity.GUIDE_CHECK, MainActivity.guideTickWork(g, rows(ok, due), now));
            assertEquals(MainActivity.GUIDE_REFILL, MainActivity.guideTickWork(g, rows(due, ran, ok), now));
            assertEquals(MainActivity.GUIDE_REDRAW, MainActivity.guideTickWork(g, rows(), now));
        } finally {
            g.shutdown();
        }
    }

    /**
     * Pressing HOME or the screensaver starting lets the guides' programs go, but not while the Guide is open (or
     * there to go back to from full screen): coming back found it empty, its highlight gone from its row.
     */
    @Test
    public void theOpenGuideKeepsItsProgramsWhileWorldTvIsAway() {
        int hidden = ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN;
        assertFalse("the Guide open", MainActivity.dropsGuideSchedules(true, hidden, true));
        assertTrue("the Guide open, but memory nearly gone", MainActivity.dropsGuideSchedules(true, ComponentCallbacks2.TRIM_MEMORY_COMPLETE, true));
        assertTrue("the Guide closed", MainActivity.dropsGuideSchedules(true, hidden, false));
        assertFalse("still on screen", MainActivity.dropsGuideSchedules(false, hidden, false));
        assertFalse("only running low", MainActivity.dropsGuideSchedules(true, ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, false));
    }
}
