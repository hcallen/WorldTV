package app.worldtv;

import android.os.SystemClock;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * What the screen says while the TV channel list is downloaded, and when it couldn't be (2026-12-21 audit). Real
 * lists, downloaded in full.
 */
@RunWith(AndroidJUnit4.class)
public class ListLoadingTest {
    private static final long DOWNLOAD_MS = 240_000;

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    private static String says(MainActivity a) {
        return ((TextView) Reach.field(a, "emptyText")).getText().toString();
    }

    private static void search(ActivityScenario<MainActivity> scenario, String q) {
        scenario.onActivity(a -> {
            Reach.call(a, "openBrowse", false);
            Reach.call(Reach.field(a, "browsePill"), "set", q);
            Reach.call(a, "runSearch", q);
        });
        assertTrue("Search & browse never opened", Reach.waitFor(scenario,
                a -> Reach.field(a, "currentGroup") != null && ((Group) Reach.field(a, "currentGroup")).type == Group.SEARCH));
    }

    /**
     * Refresh channel list with a list open that has nothing in it (a search nothing matches): its own words stay,
     * while the lists download and after. They were replaced by "Downloading the channel list (…)…", which stayed
     * for good when the download failed.
     */
    @Test
    public void refreshLeavesWhatAnEmptyListSays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            search(scenario, "zzqqxxjj");
            assertTrue("the search found something", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() == 0 && !says(a).isEmpty()));
            String before = Reach.read(scenario, ListLoadingTest::says);

            scenario.onActivity(a -> {
                Reach.call(a, "refresh");
                assertTrue("nothing is downloaded", (boolean) Reach.field(a, "tvLoading"));
            });
            Set<String> said = new LinkedHashSet<>();
            long until = SystemClock.elapsedRealtime() + DOWNLOAD_MS;
            boolean done = false;
            while (!done && SystemClock.elapsedRealtime() < until) {
                said.add(Reach.read(scenario, ListLoadingTest::says));
                done = Reach.read(scenario, a -> !(boolean) Reach.field(a, "tvLoading"));
                SystemClock.sleep(20);
            }
            assertTrue("the lists never came", done);
            SystemClock.sleep(500); // the list is made again with the new lists
            said.add(Reach.read(scenario, ListLoadingTest::says));
            said.remove(before);
            assertEquals("the empty list said something else meanwhile", "[]", said.toString());
            scenario.onActivity(a -> {
                Reach.call(Reach.field(a, "browsePill"), "set", "");
                Reach.call(a, "runSearch", "");
            });
        }
    }

    /**
     * The first channel list couldn't be had (no internet at the first start): Search & browse says so and names
     * Refresh. It said "Loading…" for good, with nothing loading. While the list is on its way it does say so.
     */
    @Test
    public void searchAndBrowseSaysTheListCouldNotBeHadNotThatItLoads() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading")));
            Object real = Reach.read(scenario, a -> Reach.field(a, "tv"));
            try {
                scenario.onActivity(a -> Reach.set(a, "tv", new TvRepository())); // as after a first download that failed
                search(scenario, "");
                String failed = Reach.read(scenario, ListLoadingTest::says);
                assertEquals(0, (int) Reach.read(scenario, a -> Reach.channelList(a).getCount()));
                assertTrue("it doesn't say the list couldn't be had: " + failed, failed.contains(I18n.t("Couldn't load the channel list.")));
                assertTrue("it doesn't name Refresh: " + failed, failed.contains(I18n.t("Check the internet connection, then choose “Refresh channel list”.")));
                assertFalse("it says it is loading", failed.contains(I18n.t("Loading…")));

                scenario.onActivity(a -> Reach.set(a, "tvLoading", true)); // on its way
                search(scenario, "");
                assertEquals(I18n.t("Loading…"), Reach.read(scenario, ListLoadingTest::says));
            } finally {
                scenario.onActivity(a -> {
                    Reach.set(a, "tvLoading", false);
                    Reach.set(a, "tv", real);
                    Reach.call(a, "runSearch", "");
                });
            }
            assertTrue("the channels didn't come back", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 500));
        }
    }

    /**
     * The lists read ahead for the next start have a note of their own: when they are done, the note of a Refresh
     * pressed meanwhile stays until its own download is. It went away with theirs, and Refresh then ran with no sign
     * of it.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void theListsReadAheadLeaveRefreshItsNote() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading")));
            MainActivity activity = Reach.read(scenario, a -> a);
            Object note = Reach.read(scenario, a -> Reach.field(a, "busy"));
            try {
                scenario.onActivity(a -> ((BusyNote) note).start("tv", "Refresh's")); // as Refresh channel list starts it
                Reach.call(activity, "refreshListsForNextStart"); // here, as on its own thread: it asks the server what changed
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                Map<String, String> jobs = Reach.read(scenario, a -> new java.util.HashMap<>((Map<String, String>) Reach.field(note, "jobs")));
                assertEquals("Refresh's note went with the other's, or the other's stayed", "{tv=Refresh's}", jobs.toString());
            } finally {
                scenario.onActivity(a -> ((BusyNote) note).done("tv"));
            }
        }
    }
}
