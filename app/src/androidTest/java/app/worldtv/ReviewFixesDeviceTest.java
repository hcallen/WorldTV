package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.pm.PackageInstaller;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * What the review of 2026-12-28 found in Radio's lists, what they keep in memory, the Guide's categories and the update
 * pop-up. Radio's lists come from a directory of the test's own, which can be slow or away when the test needs it.
 */
@RunWith(AndroidJUnit4.class)
public class ReviewFixesDeviceTest {
    private static final int PAGE = RadioRepository.PAGE;
    private Runnable putBack;
    private RadioDirectory directory;
    private ServerSocket streams;
    private ExecutorService workers;

    @Before
    public void start() throws Exception {
        Runnable filters = AllStationsDeviceTest.noFilters();
        Runnable updates = Reach.keep(Reach.prefs("worldtv"), "set_autoUpdates");
        Runnable guide = Reach.keep(Reach.prefs("worldtv_state"), "guideCountry", "guideCategory");
        putBack = () -> {
            filters.run();
            updates.run();
            guide.run();
        };
        Reach.prefs("worldtv").edit().putString("set_autoUpdates", "off").commit(); // the tests say what GitHub answers
        directory = new RadioDirectory();
        streams = PanePlayers.serve("hls/muxed", workers = Executors.newCachedThreadPool());
    }

    @After
    public void restore() throws Exception {
        directory.close();
        streams.close();
        workers.shutdownNow();
        putBack.run();
    }

    // ------------------------------------------------------------------ Radio's lists

    /** A station of the directory; its stream isn't there, so nothing is heard. */
    private void station(String id, String name, String tags) {
        directory.station(id, name, tags, "english", "en").url = directory.base + "/" + id;
    }

    private static String name(int i) {
        return String.format(java.util.Locale.ROOT, "Station %05d", i);
    }

    /** Nearly three parts of all the stations, A to Z by their numbers; ten of them metal. */
    private static final int ALL = 3 * PAGE - 500;

    private void threeParts() {
        for (int i = 0; i < ALL; i++) station("s" + i, name(i), i >= 3000 && i < 3010 ? "metal" : "pop");
    }

    private RadioRepository radio() {
        return new RadioRepository(null, directory.base);
    }

    private static void browse(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
    }

    /** Chooses a country and a category in Search & browse (null: all of them). */
    private static void choose(MainActivity a, String country, String genre) {
        RadioBrowse filters = (RadioBrowse) Reach.field(a, "radioBrowse");
        filters.country(country);
        filters.genre(genre);
        Reach.call(a, "changeRadioFilter", false);
    }

    private static List<String> listed(MainActivity a) {
        return Waits.names(AllStationsDeviceTest.list(a, false));
    }

    private static String message(MainActivity a) {
        return ((TextView) Reach.field(a, "emptyText")).getText().toString();
    }

    /** Left before the directory's end was read (a language whose own letters come first), a jump to the start wanted again lists all of it (review of 2026-12-29). */
    @Test
    public void aJumpLeftBeforeTheDirectorysEndListsItWhenWantedAgain() throws Exception {
        I18n.set("el");
        try {
            assertTrue(I18n.ownLettersFirst());
            threeParts();
            station("greek", "Ωμέγα", "pop");
            RadioRepository.AllStations part = radio().allStations(PAGE);
            part.load(0, 1, page -> true);
            assertThrows(java.io.IOException.class, () -> part.reach('S', () -> part.low() > 0)); // no longer once the start was read
            part.reach('S', () -> true);
            List<Channel> got = new ArrayList<>();
            part.load(0, 1, got::addAll);
            assertTrue("the start of the directory is missing", Waits.names(got).contains("Station 00000"));
            assertTrue("its end is missing", Waits.names(got).contains("Ωμέγα"));
        } finally {
            I18n.set("en");
        }
    }

    /**
     * Radio's countries are still on their way when Refresh is chosen: the refresh brings its list, they count as being
     * asked for until the last answer is there, and the late one changes nothing (found by the review of 2026-12-29).
     */
    @Test
    public void aRefreshWhileRadioFirstLoadsBringsItsList() throws Exception {
        for (int i = 0; i < 40; i++) station("s" + i, name(i), "pop");
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            CountDownLatch first = new CountDownLatch(1);
            java.util.concurrent.atomic.AtomicInteger asks = new java.util.concurrent.atomic.AtomicInteger();
            directory.beforeCountries = () -> {
                if (asks.incrementAndGet() > 1) return;
                try {
                    first.await(8, java.util.concurrent.TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };
            scenario.onActivity(a -> {
                ((RadioRepository) Reach.field(a, "radio")).makeDue();
                Reach.set(a, "radioCountries", new ArrayList<Group>());
                Reach.set(a, "currentGroup", null); // as its loading screen has it
                Reach.call(a, "buildRadioGroups");
            });
            assertTrue("the first request never came", Reach.waitUntil(() -> asks.get() == 1, 10_000));
            scenario.onActivity(a -> Reach.call(a, "refreshRadio"));
            assertTrue("its list never came", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "radioRefreshing")
                    && Reach.field(a, "currentGroup") != null, 6_000));
            assertTrue("the first request is over by now", Reach.read(scenario, a -> (boolean) Reach.field(a, "askingRadioCountries")));
            Object group = Reach.read(scenario, a -> Reach.field(a, "currentGroup"));
            first.countDown();
            assertTrue("never over", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "askingRadioCountries"), 20_000));
            scenario.onActivity(a -> {
                assertEquals("the late answer opened another list", group, Reach.field(a, "currentGroup"));
                assertEquals(1, ((List<?>) Reach.field(a, "radioCountries")).size());
            });
        });
    }

    /**
     * A first part of a list that the filters leave empty says nothing yet: "Loading…" stays until some station comes
     * (the message said there were none while the rest still loaded), and Random chosen meanwhile waits for it.
     * Once all parts have come with nothing in them, it says so.
     */
    @Test
    public void aFirstPartWithNothingToListIsStillLoading() throws Exception {
        for (int i = 0; i < PAGE; i++) station("pop" + i, name(i), "pop");
        station("metal", "The only metal one", "metal"); // in the second part
        CountDownLatch second = new CountDownLatch(1);
        directory.slow = params -> {
            if (String.valueOf(PAGE).equals(params.get("offset"))) {
                try {
                    second.await();
                } catch (InterruptedException e) {
                    throw new java.io.IOException(e);
                }
            }
        };
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            browse(scenario);
            scenario.onActivity(a -> choose(a, "DE", "metal"));
            assertTrue("the second part was never asked for", Reach.waitUntil(() -> directory.asked.stream()
                    .anyMatch(p -> String.valueOf(PAGE).equals(p.get("offset"))), 30_000));
            SystemClock.sleep(1_000); // the first part has been read by now, and has come to the screen
            scenario.onActivity(a -> {
                assertEquals(Collections.emptyList(), listed(a));
                assertEquals("Loading…", message(a));
                Reach.call(a, "playRandomHere");
                assertFalse("Random played before there was anything", (boolean) Reach.field(a, "fullscreen"));
            });
            second.countDown();
            assertTrue("the station of the second part never came", Reach.waitFor(scenario, a -> listed(a).equals(Collections.singletonList("The only metal one"))));
            assertTrue("Random, chosen while it loaded, never played it", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            assertEquals("metal", Reach.read(scenario, a -> ((Channel) Reach.call(a, "current")).id));
            Reach.exitFullScreen(scenario);

            scenario.onActivity(a -> choose(a, "DE", "jazz"));
            assertTrue("it never said that there are none: " + Reach.read(scenario, ReviewFixesDeviceTest::message),
                    Reach.waitFor(scenario, a -> message(a).equals("No stations found.")));
        });
    }

    /** All the stations, every part of them, in Search & browse. */
    private static void loadAll(ActivityScenario<MainActivity> scenario) {
        browse(scenario);
        loadRest(scenario);
    }

    /** The parts still to come of the list on screen, as the highlight at its end has them come. */
    private static void loadRest(ActivityScenario<MainActivity> scenario) {
        AllStationsDeviceTest.loaded(scenario, false);
        while (Reach.read(scenario, a -> listed(a).size()) < ALL) {
            int had = Reach.read(scenario, a -> listed(a).size());
            scenario.onActivity(a -> Reach.channelList(a).setSelection(Reach.channelList(a).getCount() - 1));
            assertTrue("no more than " + had + " came", Reach.waitFor(scenario, a -> listed(a).size() > had));
        }
        AllStationsDeviceTest.loaded(scenario, false);
    }

    @SuppressWarnings("unchecked")
    private static List<Channel> pane(MainActivity a, String playlist) {
        return (List<Channel>) Reach.field(Reach.call(a, "active"), playlist);
    }

    private static String playing(MainActivity a) {
        return ((Channel) Reach.call(a, "current")).name;
    }

    /** Plays the station before and then this one from the list of all, in one go: neither had time to fail. */
    private static void playTwo(MainActivity a, int row) {
        List<Channel> all = AllStationsDeviceTest.list(a, false);
        Reach.call(a, "play", all, row - 1, false);
        Reach.call(a, "play", all, row, false);
        assertTrue("the test needs both to hold the list", pane(a, "playlist") == all && pane(a, "prevPlaylist") == all);
    }

    private static void openRecent(MainActivity a) {
        Reach.call(a, "openGroup", new Group(Group.RECENT, "recent", "Recent", 0));
    }

    /**
     * What plays from the list of every station, and what played before it, keep only the 500 on either side once
     * another list shows, not all of them; the channel keys and Previous channel still go where they did.
     */
    @Test
    public void whatPlayedFromEveryStationKeepsOnlyThoseNearIt() throws Exception {
        threeParts();
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            loadAll(scenario);
            scenario.onActivity(a -> {
                assertEquals(ALL, listed(a).size());
                playTwo(a, 3500);
                openRecent(a);
                assertEquals("what plays", 1000, pane(a, "playlist").size());
                assertEquals("what played before", 1000, pane(a, "prevPlaylist").size());
                Object pane = Reach.call(a, "active");
                Reach.call(pane, "previous");
                assertEquals(name(3499), playing(a));
                Reach.call(pane, "zap", -1);
                assertEquals("▼ from there", name(3498), playing(a));
                Reach.call(pane, "zap", 1);
                Reach.call(pane, "zap", 1);
                assertEquals("▲ twice", name(3500), playing(a));
            });
        });
    }

    /** The same when only the channel before was played from it. */
    @Test
    public void onlyTheChannelBeforePlayedFromEveryStation() throws Exception {
        threeParts();
        Channel other = new Channel(true, "review-other", "Another one"); // a station too: Previous stays in Radio
        other.sources.addAll(PanePlayers.channel(streams, "review-other", "Another one", "index.m3u8").sources);
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            loadAll(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "play", AllStationsDeviceTest.list(a, false), 3500, false);
                Reach.call(a, "play", Collections.singletonList(other), 0, false);
                openRecent(a);
                assertEquals(1, pane(a, "playlist").size());
                assertEquals("what played before", 1000, pane(a, "prevPlaylist").size());
                Reach.call(Reach.call(a, "active"), "previous");
                assertEquals(name(3500), playing(a));
            });
        });
    }

    /** Each part that comes makes a new list: what played before moves on to it too, and the shorter one is let go of. */
    @Test
    public void theNextPartIsTakenUpByWhatPlayedBeforeToo() throws Exception {
        threeParts();
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            browse(scenario);
            AllStationsDeviceTest.loaded(scenario, false);
            scenario.onActivity(a -> playTwo(a, 1200));
            loadRest(scenario);
            scenario.onActivity(a -> {
                List<Channel> all = AllStationsDeviceTest.list(a, false);
                assertTrue("what plays goes by an older list", pane(a, "playlist") == all);
                assertTrue("what played before goes by an older list", pane(a, "prevPlaylist") == all);
                assertEquals(1199, (int) Reach.field(Reach.call(a, "active"), "prevPlayIndex"));
            });
        });
    }

    /**
     * A filter chosen while something plays from every station: nothing keeps them all while the new list loads, and
     * once it is there the channel keys go through it, as from any other list of Search & browse.
     */
    @Test
    public void aFilterChosenTakesWhatPlaysFromEveryStationAlong() throws Exception {
        threeParts();
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            loadAll(scenario);
            scenario.onActivity(a -> {
                playTwo(a, 3001);
                choose(a, null, "metal");
                List<?> waiting = (List<?>) Reach.field(a, "followFrom");
                assertTrue("all " + ALL + " are kept for the list to come", waiting == null || waiting.size() <= 1000);
                assertTrue(pane(a, "playlist").size() <= 1000 && pane(a, "prevPlaylist").size() <= 1000);
            });
            assertTrue("the metal ones never came", Reach.waitFor(scenario, a -> listed(a).size() == 10));
            scenario.onActivity(a -> {
                assertTrue("what plays doesn't go by the new list", pane(a, "playlist") == AllStationsDeviceTest.list(a, false));
                Reach.call(Reach.call(a, "active"), "zap", -1);
                Reach.call(Reach.call(a, "active"), "zap", -1);
                assertEquals("the last metal one comes before the first", name(3009), playing(a));
            });
        });
    }

    private static int kept(MainActivity a, String base) {
        return ((MainActivity.RadioBase) Reach.field(a, base)).stations.size();
    }

    /** The stations a list was made from go with it: the pop-up's when it closes, Search & browse's when TV is chosen. */
    @Test
    public void theStationsOfAClosedListAreLetGoOf() throws Exception {
        for (int i = 0; i < 40; i++) station("s" + i, name(i), "pop");
        RadioRepository radio = radio();
        AllStationsDeviceTest.inRadio(radio, scenario -> {
            browse(scenario);
            scenario.onActivity(a -> choose(a, "DE", null));
            AllStationsDeviceTest.loaded(scenario, false);
            assertTrue(Reach.waitFor(scenario, a -> kept(a, "browseRadioBase") == 40));
            scenario.onActivity(a -> {
                Reach.call(a, "play", AllStationsDeviceTest.list(a, false), 3, true);
                Reach.call(a, "showSplitPicker", false);
            });
            AllStationsDeviceTest.loaded(scenario, true);
            assertTrue("the pop-up's stations never came", Reach.waitFor(scenario, a -> kept(a, "pickerRadioBase") == 40));
            scenario.onActivity(a -> {
                Reach.call(a, "hideSplitPicker");
                assertEquals("the closed pop-up's", 0, kept(a, "pickerRadioBase"));
                assertEquals("Search & browse's are still on screen", 40, kept(a, "browseRadioBase"));
            });
            Reach.exitFullScreen(scenario);
            try { // as Prime time does, for its countries
                radio.inCountries(Collections.singletonList("DE"), page -> true);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            assertEquals(40, radio.severalKept());
            scenario.onActivity(a -> {
                Reach.call(a, "letGoOfPickerLists"); // the pop-up closing
                assertEquals("in Radio its own list may be showing them", 40, radio.severalKept());
                Reach.call(a, "switchMode", false);
                assertEquals("Search & browse's, with TV chosen", 0, kept(a, "browseRadioBase"));
                assertEquals("Prime time's, with TV chosen", 0, radio.severalKept());
            });
            // And a list that was still on its way when TV was chosen brings none back.
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", true);
                choose(a, "DE", null);
                Reach.call(a, "switchMode", false);
            });
            android.os.SystemClock.sleep(3_000);
            scenario.onActivity(a -> assertEquals("a list left while it loaded", 0, kept(a, "browseRadioBase")));
            // With TV chosen (a station can still play, and Change station list Prime time's), they go with the pop-up.
            try {
                radio.inCountries(Collections.singletonList("DE"), page -> true);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            assertEquals(40, radio.severalKept());
            scenario.onActivity(a -> {
                Reach.call(a, "letGoOfPickerLists");
                assertEquals("Prime time's, when the pop-up closes with TV chosen", 0, radio.severalKept());
            });
        });
    }

    /** The requests for all the stations that the directory couldn't answer. */
    private List<String> refusedAll() {
        List<String> out = new ArrayList<>();
        for (String path : new ArrayList<>(directory.refused)) if (path.contains("order=name")) out.add(path);
        return out;
    }

    /**
     * When the first part of all the stations can't be had, the list says so and that is all: it isn't asked for again
     * at once, with a second message when that fails too. In Search & browse and in the Change station pop-up.
     */
    @Test
    public void aFirstPartThatFailedIsntAskedForAgainAtOnce() throws Exception {
        for (int i = 0; i < 40; i++) station("s" + i, name(i), "pop");
        RadioRepository radio = radio();
        AllStationsDeviceTest.inRadio(radio, scenario -> {
            AllStationsDeviceTest.loaded(scenario, false); // as Radio opened
            directory.unreachable = true;
            radio.makeDue(); // as Refresh does: nothing is left of what was loaded
            assertEquals("messages over Search & browse", Collections.emptyList(), Reach.messages(scenario, () -> {
                browse(scenario);
                assertTrue("it never said so: " + Reach.read(scenario, ReviewFixesDeviceTest::message),
                        Reach.waitFor(scenario, a -> message(a).startsWith("Couldn't load this list.")));
                SystemClock.sleep(2_000);
            }));
            assertEquals("asked for once", 1, refusedAll().size());

            directory.unreachable = false;
            scenario.onActivity(a -> choose(a, "DE", null));
            AllStationsDeviceTest.loaded(scenario, false);
            scenario.onActivity(a -> {
                Reach.call(a, "play", AllStationsDeviceTest.list(a, false), 3, true);
                ((RadioBrowse) Reach.field(a, "radioBrowse")).country(null);
            });
            directory.unreachable = true;
            radio.makeDue();
            directory.refused.clear();
            assertEquals("messages over the pop-up", Collections.emptyList(), Reach.messages(scenario, () -> {
                scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
                assertTrue("it never gave up", Reach.waitFor(scenario, a -> !refusedAll().isEmpty() && !(boolean) Reach.field(a, "pickerLoading")));
                SystemClock.sleep(2_000);
            }));
            assertEquals("the pop-up asked for it once: " + directory.refused, 1, refusedAll().size());
        });
    }

    // ------------------------------------------------------------------ the Guide

    /** The Guide's chosen category stays in its list, with 0, when no channel has it, and the list opens on it. */
    @Test
    public void theGuidesChosenCategoryStaysInItsListWithNone() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            scenario.onActivity(a -> {
                try {
                    // A category some channel has, and a country without it.
                    Reach.call(a, "setGuideFilters", null, null);
                    List<String> categories = values(a, "guideCategories");
                    String[] pick = null;
                    for (String country : values(a, "guideCountries")) {
                        Reach.call(a, "setGuideFilters", country, null);
                        for (String c : categories) if (!values(a, "guideCategories").contains(c)) pick = new String[]{country, c};
                        if (pick != null) break;
                    }
                    assertTrue("every country has every category", pick != null);
                    Reach.call(a, "setGuideFilters", pick[0], pick[1]);
                    Reach.call(a, "showGuideCategories", (Object) null);
                    ListView rows = (ListView) Reach.field(a, "listPickerList");
                    String[] row = Reach.choices(a).stream().filter(r -> r[0].equals(Reach.field(a, "guideCategory"))).findFirst().orElse(null);
                    assertTrue(pick[1] + " isn't in the list", row != null);
                    assertEquals(row[1], "0", row[3]);
                    assertEquals("the highlight", Reach.choices(a).indexOf(row), rows.getSelectedItemPosition());
                    Reach.call(a, "hideListPicker");
                } finally {
                    Reach.call(a, "setGuideFilters", null, null);
                }
            });
        }
    }

    /** The values of a list of choices of the Guide's, without "all". */
    @SuppressWarnings("unchecked")
    private static List<String> values(MainActivity a, String choices) {
        List<String> out = new ArrayList<>();
        for (String[] row : (List<String[]>) Reach.call(a, choices)) if (!row[0].equals("*")) out.add(row[0]);
        return out;
    }

    /** Random asks the directory, which can take seconds: a station chosen meanwhile was replaced (audit of 2026-12-29). */
    @Test
    public void aStationChosenWhileRandomLooksForOneStays() throws Exception {
        whileRandomLooks(false, a -> Reach.call(a, "play", Reach.shown(a), 3, false));
    }

    /** The same for OK on the station that plays already, which opens it in full screen (review of the same day). */
    @Test
    public void theStationThatPlaysOpenedWhileRandomLooksStays() throws Exception {
        whileRandomLooks(true, a -> Reach.call(a, "enterFullscreen"));
    }

    /** And for OK on the station that is paused. */
    @Test
    public void theStationThatWasPausedStaysWhileRandomLooks() throws Exception {
        whileRandomLooks(false, a -> {
            Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);
            assertTrue((boolean) Reach.call(a, "endPause", Reach.call(a, "current")));
        });
    }

    /** And for another of its streams, chosen in the options (audit of the same day). */
    @Test
    public void aStreamChosenWhileRandomLooksStays() throws Exception {
        whileRandomLooks(false, a -> Reach.call(a, "selectStreamSource", 0));
    }

    /** Nor does Random's answer end a pause, or the sleep timer's (release review of 2026-12-29). */
    @Test
    public void aPauseWhileRandomLooksStays() throws Exception {
        whileRandomLooks(false, a -> Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PAUSE));
    }

    /** Also when nothing was chosen before, so there is nothing to pause yet. */
    @Test
    public void thePauseKeyWhileRandomLooksForTheFirstStationStopsIt() throws Exception {
        for (int i = 0; i < 30; i++) station("s" + i, name(i), "jazz");
        CountDownLatch answer = new CountDownLatch(1);
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            browse(scenario);
            AllStationsDeviceTest.loaded(scenario, false);
            int before = directory.asked.size();
            directory.slow = params -> {
                try {
                    answer.await();
                } catch (InterruptedException e) {
                    throw new java.io.IOException(e);
                }
            };
            scenario.onActivity(a -> {
                Reach.set(Reach.call(a, "active"), "channel", null);
                Reach.call(a, "playRandomStation", false);
            });
            assertTrue("Random never asked", Reach.waitFor(scenario, a -> directory.asked.size() > before, 10_000));
            scenario.onActivity(a -> {
                for (int action : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
                    a.dispatchKeyEvent(new android.view.KeyEvent(action, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE));
                }
            });
            answer.countDown();
            assertFalse("Random came all the same", Reach.waitFor(scenario, a -> Reach.call(a, "current") != null, 3_000));
            scenario.onActivity(a -> Reach.call(a, "playRandomStation", false));
            assertTrue("Random plays nothing", Reach.waitFor(scenario, a -> Reach.call(a, "current") != null, 10_000));
        });
    }

    @Test
    public void theSleepTimerEndingWhileRandomLooksStays() throws Exception {
        whileRandomLooks(false, a -> {
            Reach.set(a, "sleepEndAt", android.os.SystemClock.elapsedRealtime() - 1);
            ((Runnable) Reach.field(a, "sleepTick")).run();
            assertTrue("the timer didn't end", (boolean) Reach.field(a, "paused"));
        });
    }

    /** With a station in the preview, Random is chosen, then something else is done before its answer comes. */
    private void whileRandomLooks(boolean full, ActivityScenario.ActivityAction<MainActivity> meanwhile) throws Exception {
        for (int i = 0; i < 30; i++) station("s" + i, name(i), "jazz");
        CountDownLatch answer = new CountDownLatch(1);
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            browse(scenario);
            AllStationsDeviceTest.loaded(scenario, false);
            int before = directory.asked.size();
            directory.slow = params -> {
                try {
                    answer.await();
                } catch (InterruptedException e) {
                    throw new java.io.IOException(e);
                }
            };
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 1, false);
                Reach.call(a, "playRandomStation", false);
            });
            assertTrue("Random never asked", Reach.waitFor(scenario, a -> directory.asked.size() > before, 10_000));
            String chosen = Reach.read(scenario, a -> {
                meanwhile.perform(a);
                return ((Channel) Reach.call(a, "current")).key();
            });
            answer.countDown();
            assertFalse("Random came all the same", Reach.waitFor(scenario, a -> full != (boolean) Reach.field(a, "fullscreen")
                    || !chosen.equals(((Channel) Reach.call(a, "current")).key()), 3_000));
            assertEquals(chosen, Reach.read(scenario, a -> ((Channel) Reach.call(a, "current")).key()));
            if (full) return;
            scenario.onActivity(a -> Reach.call(a, "playRandomStation", false));
            assertTrue("Random plays nothing", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 10_000));
        });
    }

    // ------------------------------------------------------------------ the update pop-up

    private static final long SOON = 5_000, NEVER = 2_500;

    /** GitHub's answer to a check WorldTV made by itself: this is the newest version. */
    private static void found(ActivityScenario<MainActivity> scenario, String version) {
        UpdateRelease release = version == null ? null : Reach.release(version, "WorldTV " + version);
        scenario.onActivity(a -> Reach.call(a, "finishUpdateCheck", (Object) release));
    }

    private static boolean told(MainActivity a) {
        return (boolean) Reach.call(a, "updatePopupShowing");
    }

    private static void comes(ActivityScenario<MainActivity> scenario, String when, String version) {
        assertTrue("it never came " + when, Reach.waitFor(scenario, ReviewFixesDeviceTest::told, SOON));
        String text = Reach.read(scenario, a -> ((TextView) Reach.field(a, "updatePopupText")).getText().toString());
        assertTrue(text, text.startsWith("WorldTV " + version + " is ready to install."));
    }

    private static void staysAway(ActivityScenario<MainActivity> scenario, String when) {
        assertFalse("it came " + when, Reach.waitFor(scenario, ReviewFixesDeviceTest::told, NEVER));
    }

    /** Asked for on the website, or in Settings that were left before the answer came: nothing said that there is an update (audit of 2026-12-29). */
    @Test
    public void anUpdateAskedForIsToldOfOutsideSettingsToo() {
        inTv(scenario -> {
            scenario.onActivity(a -> {
                assertFalse((boolean) Reach.call(a, "settingsShowing"));
                Reach.set(a, "manualUpdateCheck", true);
            });
            found(scenario, "2099.1.1");
            comes(scenario, "over the list", "2099.1.1");
        });
    }

    /** Android's question was up while the screen was built anew (another language), and then canceled: WorldTV crashed (audit of 2026-12-29). */
    @Test
    public void anInstallCanceledAfterTheScreenWasBuiltAnewIsLetGo() {
        inTv(scenario -> scenario.onActivity(a -> {
            Reach.set(a, "updateRelease", null);
            Reach.set(a, "activeInstallSessionId", -1);
            android.content.Intent canceled = new android.content.Intent((String) Reach.field(a, "ACTION_INSTALL_STATUS"))
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED);
            ((android.content.BroadcastReceiver) Reach.field(a, "installReceiver")).onReceive(a, canceled);
            assertEquals("Settings offers the check", I18n.t("Check"), Reach.call(a, "updateLabel"));
        }));
    }

    /** With the TV's list and WorldTV open; what the test left open is closed afterward. */
    private static void inTv(AllStationsDeviceTest.Body body) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // Four seconds after the start an update not told of yet is told of too: past that, so it can't stand in for what is tested.
            assertTrue(Reach.waitFor(scenario, a -> !Reach.waitsToRun(a, "updateCheckAtStart"), 10_000));
            try {
                body.run(scenario);
            } finally {
                scenario.onActivity(a -> {
                    if (told(a)) Reach.call(a, "hideUpdatePopup");
                    Reach.call(a, "exitSplitScreen", true);
                    PanePlayers.stop(a);
                });
            }
        }
    }

    /** The pop-up comes over the Guide, Stats, Settings and the globe as over a list, and BACK goes back to that page. */
    @Test
    public void anUpdateIsToldOfOverEveryPage() {
        inTv(scenario -> {
            String[][] pages = {{null, null}, {"showGuide", "guideShowing"}, {"showStats", "statsShowing"},
                    {"showSettings", "settingsShowing"}, {"showGlobe", "globeShowing"}};
            for (int i = 0; i < pages.length; i++) {
                String open = pages[i][0], showing = pages[i][1], version = "2999.1." + i;
                if (open != null) {
                    scenario.onActivity(a -> {
                        Reach.call(a, "closePage");
                        Reach.call(a, open);
                    });
                    assertTrue(open, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, showing)));
                }
                found(scenario, version);
                comes(scenario, open == null ? "over the list" : "after " + open, version);
                Reach.press(KeyEvent.KEYCODE_BACK);
                scenario.onActivity(a -> {
                    assertFalse("BACK didn't close it", told(a));
                    if (open != null) assertTrue("the page is gone after " + open, (boolean) Reach.call(a, showing));
                });
            }
        });
    }

    /** Told of once: not again for the same version, nor when GitHub can't be asked; a newer one is told of anew. */
    @Test
    public void anUpdateIsToldOfOnceAndANewerOneAgain() {
        inTv(scenario -> {
            found(scenario, "2999.2.1");
            comes(scenario, "at first", "2999.2.1");
            scenario.onActivity(a -> Reach.call(a, "hideUpdatePopup"));
            staysAway(scenario, "again right after it was closed");
            found(scenario, "2999.2.1");
            staysAway(scenario, "again for the same version");
            found(scenario, null);
            staysAway(scenario, "without an answer");
            assertEquals("it is still on offer", MainActivity.UPDATE_AVAILABLE, (int) Reach.read(scenario, a -> (int) Reach.field(a, "updateState")));
            found(scenario, "2999.2.2");
            comes(scenario, "for a newer version", "2999.2.2");
        });
    }

    private Channel recording(String id) throws java.io.IOException {
        return PanePlayers.channel(streams, "review-update-" + id, "Recording " + id, id + "/index.m3u8");
    }

    /** Nothing comes over what is watched in full screen; it comes once that is left. */
    @Test
    public void anUpdateWaitsForTheEndOfFullScreen() throws Exception {
        List<Channel> list = Collections.singletonList(recording("one"));
        inTv(scenario -> {
            Reach.playFullScreen(scenario, list);
            found(scenario, "2999.3.1");
            staysAway(scenario, "over full screen");
            Reach.exitFullScreen(scenario);
            comes(scenario, "after full screen", "2999.3.1");
        });
    }

    /** Nor over multi-view, in full screen or in the preview; it comes once one stream is left there. */
    @Test
    public void anUpdateWaitsForTheEndOfMultiView() throws Exception {
        List<Channel> list = Arrays.asList(recording("one"), recording("two"), recording("three"));
        inTv(scenario -> {
            Reach.playFullScreen(scenario, list);
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", list, 1));
            assertEquals(2, (int) Reach.read(scenario, a -> (int) Reach.field(a, "splitCount")));
            found(scenario, "2999.4.1");
            staysAway(scenario, "over multi-view");
            Reach.exitFullScreen(scenario);
            assertEquals(2, (int) Reach.read(scenario, a -> (int) Reach.field(a, "splitCount")));
            staysAway(scenario, "over multi-view in the preview");
            scenario.onActivity(a -> Reach.call(a, "play", list, 2, false)); // one stream in the preview ends it
            assertEquals(1, (int) Reach.read(scenario, a -> (int) Reach.field(a, "splitCount")));
            comes(scenario, "after multi-view", "2999.4.1");
        });
    }

    /** Another pop-up is let finish: a list of choices and the companion website's address, each over Settings. */
    @Test
    public void anUpdateWaitsForAnotherPopUpToClose() {
        inTv(scenario -> {
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            List<Consumer<MainActivity>> popUps = Arrays.asList(a -> Reach.call(a, "showSleepTimerList", a.getCurrentFocus()), a -> Reach.call(a, "showBackup"));
            for (int i = 0; i < popUps.size(); i++) {
                String version = "2999.5." + i;
                scenario.onActivity(popUps.get(i)::accept);
                assertTrue("no pop-up", Reach.read(scenario, a -> (boolean) Reach.call(a, "overlayOverPage")));
                found(scenario, version);
                staysAway(scenario, "over another pop-up");
                Reach.press(KeyEvent.KEYCODE_BACK);
                comes(scenario, "after another pop-up closed", version);
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertFalse(Reach.read(scenario, ReviewFixesDeviceTest::told));
            }
        });
    }

    /**
     * An update on offer is looked for again while its pop-up is up: with Install chosen meanwhile, the answer changes
     * nothing of the download (found by the review of 2026-12-28: it was "on offer" again while it downloaded, its
     * note gone, and Settings would start a second download).
     */
    @Test
    public void anAnswerDuringADownloadLeavesItDownloading() {
        inTv(scenario -> {
            found(scenario, "2999.7.1");
            comes(scenario, "at first", "2999.7.1");
            scenario.onActivity(a -> {
                Reach.call(a, "hideUpdatePopup");
                Reach.set(a, "updateState", MainActivity.UPDATE_DOWNLOADING); // as Install leaves it
                ((BusyNote) Reach.field(a, "busy")).start("update", "Downloading the update…");
            });
            found(scenario, "2999.7.2"); // the check that was on its way ends
            scenario.onActivity(a -> {
                assertEquals("no longer downloading", MainActivity.UPDATE_DOWNLOADING, (int) Reach.field(a, "updateState"));
                assertTrue("the download's note is gone", ((java.util.Map<?, ?>) Reach.field(Reach.field(a, "busy"), "jobs")).containsKey("update"));
                assertEquals("the version being downloaded was changed under it", "2999.7.1", ((UpdateRelease) Reach.field(a, "updateRelease")).version);
                ((BusyNote) Reach.field(a, "busy")).done("update");
                Reach.set(a, "updateState", MainActivity.UPDATE_AVAILABLE);
            });
            staysAway(scenario, "for the answer that was left out");
        });
    }

    /**
     * An update on offer stays on offer while WorldTV looks for it again by itself: Settings and the website aren't
     * told "Checking…" and back (found in the audit of 2026-12-28), and the same answer tells them nothing either.
     */
    @Test
    public void anUpdateOnOfferStaysSoWhileItIsLookedForAgain() {
        inTv(scenario -> {
            found(scenario, "2999.8.1");
            comes(scenario, "at first", "2999.8.1");
            long[] before = {0};
            scenario.onActivity(a -> {
                Reach.call(a, "hideUpdatePopup");
                BackupServer.Revisions told = ((BackupServer.Site) Reach.field(a, "site")).revisions();
                before[0] = told.settings();
                Reach.set(a, "updateRechecking", true); // as a check by itself begins, with one on offer
                assertEquals(MainActivity.UPDATE_AVAILABLE, (int) Reach.field(a, "updateState"));
            });
            found(scenario, "2999.8.1"); // the same answer
            scenario.onActivity(a -> {
                BackupServer.Revisions told = ((BackupServer.Site) Reach.field(a, "site")).revisions();
                assertEquals("the website was told of a change", before[0], told.settings());
                assertEquals(MainActivity.UPDATE_AVAILABLE, (int) Reach.field(a, "updateState"));
                assertFalse("still looking", (boolean) Reach.field(a, "updateRechecking"));
                // And the check itself, begun with one on offer, says nothing.
                Reach.call(a, "checkUpdate", false);
                assertEquals("no longer on offer while it is looked for", MainActivity.UPDATE_AVAILABLE, (int) Reach.field(a, "updateState"));
                assertEquals("Release notes", Reach.call(a, "updateLabel"));
                assertEquals("the website was told of a change", before[0], told.settings());
                assertTrue((boolean) Reach.field(a, "updateRechecking"));
            });
            assertTrue("the check never ended", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "updateRechecking"), 60_000));
            staysAway(scenario, "again for what GitHub said meanwhile");
        });
    }

    /** Cancelled in Android's own question, an install is no failure: nothing is said, and the update stays on offer. */
    /**
     * A downloaded update is checked by its package and certificate. WorldTV's own file passes, as the next version's
     * does; the tests' app, another one, doesn't. On Android 9 and 10 every update was turned down (audit, 2026-12-31).
     */
    @Test
    public void aDownloadedUpdatePassesItsCheck() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            java.io.File own = new java.io.File(Reach.read(scenario, MainActivity::getPackageCodePath));
            java.io.File other = new java.io.File(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getContext().getPackageCodePath());
            Reach.read(scenario, a -> Reach.call(a, "verifyUpdateApk", own)); // throws when it isn't taken
            AssertionError refused = assertThrows(AssertionError.class, () -> Reach.read(scenario, a -> Reach.call(a, "verifyUpdateApk", other)));
            assertEquals("APK package mismatch", refused.getCause().getCause().getMessage());
        }
    }

    @Test
    public void aCancelledInstallLeavesTheUpdateOnOffer() {
        inTv(scenario -> {
            found(scenario, "2999.6.1");
            comes(scenario, "at first", "2999.6.1");
            scenario.onActivity(a -> {
                Reach.call(a, "hideUpdatePopup");
                Reach.set(a, "updateState", MainActivity.UPDATE_DOWNLOADING); // as Install leaves it
            });
            assertEquals("messages", Collections.emptyList(), Reach.messages(scenario, () -> {
                Reach.installEnded(PackageInstaller.STATUS_FAILURE_ABORTED);
                assertTrue("WorldTV was never told", Reach.waitFor(scenario, a -> (int) Reach.field(a, "updateState") != MainActivity.UPDATE_DOWNLOADING));
            }));
            scenario.onActivity(a -> {
                assertEquals(MainActivity.UPDATE_AVAILABLE, (int) Reach.field(a, "updateState"));
                assertEquals("Release notes", Reach.call(a, "updateLabel"));
                Reach.set(a, "updateState", MainActivity.UPDATE_DOWNLOADING);
            });
            assertEquals("one that failed is told of", Collections.singletonList("Couldn't install the update"), Reach.messages(scenario, () -> {
                Reach.installEnded(PackageInstaller.STATUS_FAILURE_INVALID);
                assertTrue("WorldTV was never told", Reach.waitFor(scenario, a -> (int) Reach.field(a, "updateState") == MainActivity.UPDATE_INSTALL_FAILED));
            }));
        });
    }

    /**
     * A newer version found while the pop-up is open: it tells of that one, which is what Install now installs (found
     * by Codex, 2026-12-28: it still told of the one before). One that is no longer on offer closes it.
     */
    @Test
    public void theOpenPopUpTellsOfTheVersionItInstalls() {
        inTv(scenario -> {
            found(scenario, "2999.9.1");
            comes(scenario, "at first", "2999.9.1");
            found(scenario, null);
            comes(scenario, "without an answer", "2999.9.1");
            found(scenario, "2999.9.2");
            comes(scenario, "with the newer one", "2999.9.2");
            scenario.onActivity(a -> {
                assertEquals("WorldTV 2999.9.2", ((TextView) Reach.field(a, "updateNotes")).getText().toString());
                assertEquals("2999.9.2", ((UpdateRelease) Reach.field(a, "updateRelease")).version);
            });
            found(scenario, "1.0.0"); // the newer ones were withdrawn
            assertFalse("it still offers what is gone", Reach.read(scenario, ReviewFixesDeviceTest::told));
        });
    }

    /**
     * A held key that goes on to the next letter while the last one's stations load: those are left when they come,
     * and the letter it came to gets its own (found by Codex, 2026-12-28: the list went to the letter before).
     */
    private void theLastLetterCounts(boolean pop) throws Exception {
        String[] words = {"Alpha", "Bravo", "Charlie", "Delta", "Echo"};
        for (String word : words) for (int i = 0; i < 1500; i++) station(word + i, String.format(java.util.Locale.ROOT, "%s %04d", word, i), "pop");
        java.util.concurrent.atomic.AtomicReference<CountDownLatch> held = new java.util.concurrent.atomic.AtomicReference<>();
        CountDownLatch arrived = new CountDownLatch(1);
        directory.slow = params -> {
            CountDownLatch wait = held.get();
            if (wait == null || "1".equals(params.get("limit"))) return;
            arrived.countDown();
            try {
                wait.await();
            } catch (InterruptedException e) {
                throw new java.io.IOException(e);
            }
        };
        AllStationsDeviceTest.inRadio(radio(), scenario -> {
            browse(scenario);
            AllStationsDeviceTest.loaded(scenario, false);
            if (pop) {
                scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(AllStationsDeviceTest.list(a, false).subList(0, 3)), 0, true));
                assertTrue(Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
                scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
                AllStationsDeviceTest.loaded(scenario, true);
            }
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(all(a, pop), "loading")));
            CountDownLatch charlie = new CountDownLatch(1);
            held.set(charlie);
            scenario.onActivity(a -> {
                Reach.set(all(a, pop), "pending", 'C');
                Reach.call(a, "jumpToPlace", pop);
            });
            assertTrue("C's stations were never asked for", Reach.waitUntil(() -> arrived.getCount() == 0, 20_000));
            scenario.onActivity(a -> {
                Reach.call(a, "stepInAll", all(a, pop), Reach.field(a, pop ? "splitPickerList" : "channelList"), null, 0, 1);
                assertEquals('D', (char) Reach.field(all(a, pop), "pending"));
                // Not started yet when C's come: done by hand below, so that they always come first.
                ((android.os.Handler) Reach.field(a, "ui")).removeCallbacks(((Runnable[]) Reach.field(a, "jumpsToPlace"))[pop ? 1 : 0]);
            });
            held.set(null);
            charlie.countDown();
            SystemClock.sleep(4_000);
            scenario.onActivity(a -> {
                assertEquals("C's stations took D's place", 'D', (char) Reach.field(all(a, pop), "pending"));
                Reach.call(a, "jumpToPlace", pop);
            });
            assertTrue("D's stations never came", Reach.waitFor(scenario, a -> (char) Reach.field(all(a, pop), "pending") == LetterJump.NONE, 30_000));
            String at = Reach.read(scenario, a -> {
                android.widget.ListView rows = (android.widget.ListView) Reach.field(a, pop ? "splitPickerList" : "channelList");
                return ((Channel) rows.getAdapter().getItem(rows.getSelectedItemPosition())).name;
            });
            assertEquals("Delta 0000", at);
        });
    }

    private static Object all(MainActivity a, boolean pop) {
        return ((Object[]) Reach.field(a, "allLists"))[pop ? 1 : 0];
    }

    @Test
    public void aHeldKeysLastLetterCountsInSearchAndBrowse() throws Exception {
        theLastLetterCounts(false);
    }

    @Test
    public void aHeldKeysLastLetterCountsInChangeStation() throws Exception {
        theLastLetterCounts(true);
    }

    /**
     * A stream the directory has in two countries is one row in Prime time's list and one in every filter's number,
     * in Search & browse and in the pop-up; one that failed under one country is still there under the other.
     */
    @Test
    public void aStreamInTwoCountriesIsListedAndCountedOnce() throws Exception {
        station("a", "Same", "jazz");
        station("b", "Same too", "news");
        station("c", "Other", "jazz");
        for (RadioDirectory.Station s : directory.stations) {
            if (!s.id.equals("c")) s.url = directory.base + "/same";
            if (s.id.equals("b")) s.country = "FR";
        }
        PrimeClock.at("2026-12-28T19:30:00Z"); // 20:30 in Berlin and Paris
        Runnable failing = Reach.keep(Reach.prefs("worldtv"), "set_hideFailed");
        try {
            AllStationsDeviceTest.inRadio(radio(), scenario -> {
                browse(scenario);
                AllStationsDeviceTest.loaded(scenario, false);
                scenario.onActivity(a -> {
                    Reach.call(a, "setPrimeOnly", true);
                    Reach.call(a, "changeRadioFilter", false);
                });
                AllStationsDeviceTest.loaded(scenario, false);
                scenario.onActivity(a -> assertEquals(listed(a).toString(), 2, listed(a).size()));
                assertEquals("{*=2, jazz=2, news=1}", counts(scenario));
                // Each category lists as many as its number says.
                for (String[] of : new String[][]{{"jazz", "2"}, {"news", "1"}}) {
                    scenario.onActivity(a -> choose(a, null, of[0]));
                    AllStationsDeviceTest.loaded(scenario, false);
                    assertEquals(of[0], of[1], Reach.read(scenario, a -> String.valueOf(listed(a).size())));
                }
                scenario.onActivity(a -> choose(a, null, null));
                AllStationsDeviceTest.loaded(scenario, false);
                Reach.prefs("worldtv").edit().putString("set_hideFailed", "on").commit();
                String first = Reach.read(scenario, a -> listed(a).contains("Same") ? "Same" : "Same too");
                scenario.onActivity(a -> {
                    for (Channel c : AllStationsDeviceTest.list(a, false)) if (c.name.equals(first)) Reach.call(Reach.field(a, "stats"), "failed", c);
                    Reach.call(a, "changeRadioFilter", false);
                });
                AllStationsDeviceTest.loaded(scenario, false);
                List<String> now = Reach.read(scenario, ReviewFixesDeviceTest::listed);
                assertEquals("the other country's went with it", 2, now.size());
                assertFalse(now.toString(), now.contains(first));
                assertTrue(counts(scenario), counts(scenario).startsWith("{*=2, "));
            });
        } finally {
            failing.run();
            PrimeClock.reset();
        }
    }

    /** What the filter of categories says each lists. */
    @SuppressWarnings("unchecked")
    private static String counts(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            Object stations = Reach.call(a, "radioStations", null, null, "", "any", Reach.field(a, "browseRadioBase"));
            java.util.Map<String, String> counts = new java.util.TreeMap<>();
            for (String[] item : (List<String[]>) Reach.call(a, "radioGenreItems", null, stations)) counts.put(item[0], item[3]);
            return counts.toString();
        });
    }

    /**
     * The copy of a stream that plays comes after another country's was listed: it takes that one's place, with the
     * highlight on it, and the stream still has one row (found by the review of 2026-12-28).
     */
    private void theCopyThatPlaysTakesTheRow(boolean pop) throws Exception {
        for (int i = 0; i < RadioRepository.TOLD_AT_LEAST; i++) station("de" + i, name(i), "pop"); // a part of its own
        station("twin-de", "Same", "pop");
        station("twin-fr", "Same", "pop");
        for (int i = 0; i < RadioRepository.TOLD_AT_LEAST + 50; i++) station("fr" + i, "Autre " + i, "pop"); // the larger country comes last
        for (RadioDirectory.Station s : directory.stations) {
            if (s.id.startsWith("twin")) s.url = directory.base + "/same";
            if (s.id.startsWith("fr") || s.id.equals("twin-fr")) s.country = "FR";
        }
        CountDownLatch french = new CountDownLatch(1);
        directory.slow = params -> {
            if (!"FR".equals(params.get("countrycode"))) return;
            try {
                french.await();
            } catch (InterruptedException e) {
                throw new java.io.IOException(e);
            }
        };
        Channel plays = new Channel(true, "twin-fr", "Same"); // as from Recent
        plays.country = "FR";
        plays.sources.add(new Channel.Source(directory.base + "/same", null, null, null, null, false));
        PrimeClock.at("2026-12-28T19:30:00Z"); // 20:30 in Berlin and Paris
        try {
            AllStationsDeviceTest.inRadio(radio(), scenario -> {
                browse(scenario);
                AllStationsDeviceTest.loaded(scenario, false);
                scenario.onActivity(a -> {
                    Reach.call(a, "play", new ArrayList<>(Collections.singletonList(plays)), 0, pop);
                    Reach.call(a, "setPrimeOnly", true);
                    if (pop) Reach.call(a, "showSplitPicker", false);
                    else Reach.call(a, "changeRadioFilter", false);
                });
                assertTrue("Germany's never came", Reach.waitFor(scenario, a -> twins(a, pop).equals(Collections.singletonList("twin-de")), 30_000));
                scenario.onActivity(a -> {
                    android.widget.ListView rows = (android.widget.ListView) Reach.field(a, pop ? "splitPickerList" : "channelList");
                    rows.requestFocus();
                    for (int i = 0; i < rows.getCount(); i++) {
                        Object row = rows.getAdapter().getItem(i);
                        if (row instanceof Channel && ((Channel) row).id.equals("twin-de")) rows.setSelection(i);
                    }
                });
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertEquals("twin-de", highlighted(scenario, pop));
                french.countDown();
                assertTrue("France's never came", Reach.waitFor(scenario, a -> twins(a, pop).contains("twin-fr"), 30_000));
                AllStationsDeviceTest.loaded(scenario, pop);
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertEquals("still one", Collections.singletonList("twin-fr"), Reach.read(scenario, a -> twins(a, pop)));
                assertEquals("the highlight left it", "twin-fr", highlighted(scenario, pop));
                scenario.onActivity(a -> {
                    Reach.call(a, "setPrimeOnly", false);
                    if (pop) Reach.call(a, "hideSplitPicker");
                    PanePlayers.stop(a);
                });
            });
        } finally {
            french.countDown();
            PrimeClock.reset();
        }
    }

    private static List<String> twins(MainActivity a, boolean pop) {
        List<String> ids = new ArrayList<>();
        for (Channel c : AllStationsDeviceTest.list(a, pop)) if (c.id.startsWith("twin")) ids.add(c.id);
        return ids;
    }

    private static String highlighted(ActivityScenario<MainActivity> scenario, boolean pop) {
        return Reach.read(scenario, a -> {
            Object row = ((android.widget.ListView) Reach.field(a, pop ? "splitPickerList" : "channelList")).getSelectedItem();
            return row instanceof Channel ? ((Channel) row).id : String.valueOf(row);
        });
    }

    @Test
    public void theCopyThatPlaysTakesTheRowInSearchAndBrowse() throws Exception {
        theCopyThatPlaysTakesTheRow(false);
    }

    @Test
    public void theCopyThatPlaysTakesTheRowInChangeStation() throws Exception {
        theCopyThatPlaysTakesTheRow(true);
    }
}
