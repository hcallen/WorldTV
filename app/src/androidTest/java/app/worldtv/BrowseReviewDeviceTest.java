package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the review of the browse screen, its pages and its pop-ups found on 2026-12-26, each as someone with a remote
 * would meet it: Random going off behind a page, the closed Change channel pop-up keeping its channels, a search
 * filtered twice, the Search key dead on the globe's filters, Hold OK on Clear all, an update check that disturbs
 * Settings and the website, and radio's countries that never came.
 */
@RunWith(AndroidJUnit4.class)
public class BrowseReviewDeviceTest {
    private static final String NEWS = "news";
    private final List<Runnable> putBack = new ArrayList<>();

    @Before
    public void keep() {
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang", "set_autoUpdates"));
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "recentSearchesTv"));
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack.add(() -> Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit());
        Reach.startOnTheMenu();
        // No update check of WorldTV's own meanwhile: it could put its pop-up in front, or count as the one tested.
        Reach.prefs("worldtv").edit().putString("set_autoUpdates", "off").commit();
    }

    @After
    public void restore() {
        for (Runnable r : putBack) r.run();
    }

    /**
     * Random chosen while a list still loads plays once the list is there, but not when Settings was opened meanwhile:
     * it went full screen behind it. Back on the list, the same wait does play, so it was Settings that held it back.
     */
    @Test
    public void aRandomThatWaitedDoesNotPlayBehindSettings() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                assertTrue("Settings didn't open", (boolean) Reach.call(a, "settingsShowing"));
                theListComesForRandom(a);
                assertFalse("Random went full screen behind Settings", (boolean) Reach.field(a, "fullscreen"));
                Reach.closeSettings(a);
                theListComesForRandom(a);
                assertTrue("with nothing in front, Random should have played", (boolean) Reach.field(a, "fullscreen"));
            });
            stopPlaying(scenario);
        }
    }

    /** Random waits for the list being loaded, and that list comes. */
    private static void theListComesForRandom(MainActivity a) {
        Object token = Reach.field(a, "loadToken");
        Reach.call(Reach.field(a, "randomWait"), "on", token);
        Reach.call(a, "randomOnceLoaded", token);
    }

    /**
     * The Change channel pop-up, once closed, holds none of the channels it listed, neither in its rows nor in what its
     * filters would do; opened again it is filled as before, and OK on its country filter lists the countries.
     */
    @Test
    public void theClosedChangeChannelPopUpLetsGoOfItsChannels() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            Reach.playFullScreen(scenario, 1);
            openPicker(scenario);
            int listed = Reach.read(scenario, a -> pickerChannels(a).size());
            scenario.onActivity(a -> {
                Object open = pickerFilters(a).getTag();
                Reach.call(a, "hideSplitPicker");
                assertEquals("channels held by the closed pop-up", 0, pickerChannels(a).size());
                assertEquals("countries held by the closed pop-up", 0, ((List<?>) Reach.field(a, "splitPickerCountries")).size());
                Object closed = pickerFilters(a).getTag();
                assertNotSame("the closed pop-up's filters still hold the list they came from",
                        Reach.field(open, "countries"), Reach.field(closed, "countries"));
                assertEquals("its filters should show the same", Reach.field(open, "shows"), Reach.field(closed, "shows"));
            });
            openPicker(scenario);
            assertEquals("opened again it lists the same channels", listed, (int) Reach.read(scenario, a -> pickerChannels(a).size()));
            scenario.onActivity(a -> Reach.chip(a, "splitPickerFilterRow", "country").requestFocus());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on the country filter of the pop-up opened again did nothing",
                    Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing"), 5_000));
            scenario.onActivity(a -> {
                assertTrue("no countries to choose from", Reach.choices(a).size() > 2);
                Reach.call(a, "hideListPicker");
                Reach.call(a, "hideSplitPicker");
            });
            stopPlaying(scenario);
        }
    }

    private static void openPicker(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
        assertTrue("the Change channel pop-up never filled", Reach.waitFor(scenario,
                a -> (boolean) Reach.call(a, "splitPickerShowing") && !pickerChannels(a).isEmpty()));
    }

    private static List<?> pickerChannels(MainActivity a) {
        return (List<?>) Reach.field(a, "splitPickerChannels");
    }

    private static View pickerFilters(MainActivity a) {
        return (View) Reach.field(a, "splitPickerFilterRow");
    }

    /**
     * With a broadcast language chosen, a search's results are narrowed to it as they are found and not gone through
     * a second time. "en" is English, as the language filter stores it.
     */
    @Test
    public void aSearchIsFilteredOnce() {
        Reach.prefs("worldtv").edit().putString("set_broadcastLang", "en").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                assertFalse("no channel named news in another language: the filter would have nothing to leave out",
                        Reach.channels(a, c -> Channel.norm(c.name).contains(NEWS) && !c.hasLanguage("en"), 1).isEmpty());
                int before = MainActivity.listsFiltered;
                Reach.call(a, "runSearch", NEWS);
                assertEquals("the results were gone through again for the filters", before, MainActivity.listsFiltered);
                assertFalse("the search found nothing", Reach.shown(a).isEmpty());
                for (Channel c : Reach.shown(a)) assertTrue(c.name + " isn't in English", c.hasLanguage("en"));
                Reach.call(a, "filterDisplayChannels", Reach.shown(a));
                assertEquals("a list gone through does count, with this filter on", before + 1, MainActivity.listsFiltered);
                Reach.call(a, "runSearch", "");
            });
        }
    }

    /** The remote's Search key on the globe's filters goes to Search & browse's box, as from anywhere else. */
    @Test
    public void theSearchKeyWorksOnTheGlobesFilters() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")));
            scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters"));
            assertTrue("the globe's filters never got the highlight", Reach.waitFor(scenario, a -> hasFocus(a, "globeFilterRow")));
            searchKeyOpensSearch(scenario, "the globe's filters");
        }
    }

    /** The same on Stats' globe, on its countries and on its TV / Radio tabs. Its own stats: an hour of two real channels. */
    @Test
    public void theSearchKeyWorksOnStatsGlobe() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                for (Channel c : Reach.channels(a, c -> "US".equals(c.country), 2)) ((Stats) Reach.field(a, "stats")).add(c, null, null, 3_600_000L);
            });
            openStatsGlobe(scenario);
            assertFalse("the highlight should start on the countries", Reach.read(scenario, a -> hasFocus(a, "exploredFilterRow")));
            searchKeyOpensSearch(scenario, "Stats' globe");
            openStatsGlobe(scenario);
            scenario.onActivity(a -> Reach.call(a, "focusExploredFilters"));
            assertTrue("the tabs never got the highlight", Reach.waitFor(scenario, a -> hasFocus(a, "exploredFilterRow")));
            searchKeyOpensSearch(scenario, "the tabs of Stats' globe");
        }
    }

    private static void openStatsGlobe(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            Reach.watchedInFrance(a);
            Reach.call(a, "showStats");
            Reach.call(a, "showExploredGlobe");
        });
        assertTrue("Stats' globe never opened", Reach.waitFor(scenario,
                a -> (boolean) Reach.call(a, "globeShowing") && (boolean) Reach.field(a, "globeFromStats")));
    }

    private static boolean hasFocus(MainActivity a, String row) {
        return ((ViewGroup) Reach.field(a, row)).hasFocus();
    }

    private static void searchKeyOpensSearch(ActivityScenario<MainActivity> scenario, String from) {
        Reach.press(KeyEvent.KEYCODE_SEARCH);
        assertTrue("the Search key did nothing on " + from, Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing"), 5_000));
        scenario.onActivity(a -> {
            assertFalse("Stats is in front", (boolean) Reach.call(a, "statsShowing"));
            assertTrue("not on Search & browse", (boolean) Reach.call(a, "onSearchPage"));
            assertTrue("the search box doesn't have the highlight", ((View) Reach.field(a, "searchBox")).hasFocus());
            Reach.call(a, "hideKeyboard");
        });
    }

    /**
     * Holding OK on Clear all, the last row of the recent searches, asks whether to clear them, as pressing it does: it
     * closed the list and did nothing. BACK leaves them all there.
     */
    @Test
    public void holdingOkOnClearAllAsksToo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "rememberSearch", NEWS, false);
                Reach.call(a, "runSearch", ""); // the filter row has its Recent searches now
                View chip = Reach.chip(a, "browseCountryRow", "recent");
                chip.requestFocus();
                Reach.call(a, "showRecentSearches", chip, false);
                ListView list = (ListView) Reach.field(a, "listPickerList");
                list.setSelection(Reach.choices(a).size() - 1);
            });
            assertTrue("Clear all never got the highlight", Reach.waitFor(scenario, a -> {
                ListView list = (ListView) Reach.field(a, "listPickerList");
                return list.hasFocus() && list.getSelectedView() != null && list.getSelectedItemPosition() == Reach.choices(a).size() - 1
                        && Reach.choices(a).get(list.getSelectedItemPosition())[1].contains(I18n.t("Clear all"));
            }, 5_000));
            // Held in real time: a list of choices counts it as held by the clock, not by the key's repeats.
            Reach.hold(scenario, KeyEvent.KEYCODE_DPAD_CENTER, 1_200, a -> (ListView) Reach.field(a, "listPickerList"));
            String question = I18n.t("Clear all recent searches?");
            assertTrue("Hold OK on Clear all didn't ask", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")
                    && question.contentEquals(((TextView) Reach.field(a, "listPickerTitle")).getText()), 5_000));
            assertTrue("cleared without an answer", Reach.read(scenario, BrowseReviewDeviceTest::newsIsKept));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK didn't close the question", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing"), 5_000));
            assertTrue("BACK cleared the searches", Reach.read(scenario, BrowseReviewDeviceTest::newsIsKept));
        }
    }

    private static boolean newsIsKept(MainActivity a) {
        return ((List<?>) Reach.call(a, "recentSearches", false)).contains(NEWS);
    }

    /**
     * When a check for a new version ends, Settings are brought up to date only if they are open, once, and the
     * website, which has the Check for updates row too, is told only when that row says something else than it did:
     * every check at a start refreshed hidden Settings twice and had the website load its settings again, whatever
     * came of it. (With no release to be had, the check says it couldn't check.)
     */
    @Test
    public void anUpdateCheckTouchesOnlyWhatShowsItsRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                Object was = Reach.field(a, "updateState");
                AtomicBoolean website = (AtomicBoolean) Reach.field(Reach.call(Reach.field(a, "site"), "revisions"), "settingsDirty");
                int[] refreshed = {0};
                Runnable count = () -> refreshed[0]++;
                @SuppressWarnings("unchecked") List<Runnable> refreshers = (List<Runnable>) Reach.field(a, "settingsRefreshers");
                refreshers.add(count);
                try {
                    updateCheckEnds(a); // whatever the row said before, it says that the check failed now
                    assertEquals("the check's end wasn't noted", MainActivity.UPDATE_CHECK_FAILED, Reach.field(a, "updateState"));
                    assertEquals("Settings were brought up to date while closed", 0, refreshed[0]);

                    website.set(false);
                    updateCheckEnds(a);
                    assertEquals("Settings were brought up to date while closed", 0, refreshed[0]);
                    assertFalse("the website was told of a row that says the same", website.get());

                    Reach.set(a, "updateState", MainActivity.UPDATE_CHECKING); // as when a check begins
                    Reach.call(a, "showUpdateState");
                    assertTrue("the website wasn't told that its row says Checking… now", website.get());
                    website.set(false);
                    updateCheckEnds(a);
                    assertTrue("the website wasn't told what came of the check", website.get());
                    assertEquals("Settings were brought up to date while closed", 0, refreshed[0]);

                    Reach.call(a, "showSettings");
                    refreshed[0] = 0;
                    website.set(false);
                    updateCheckEnds(a);
                    assertEquals("times the open Settings were brought up to date", 1, refreshed[0]);
                    assertFalse("the website was told of a row that says the same, with Settings open", website.get());
                    Reach.closeSettings(a);
                } finally {
                    refreshers.remove(count);
                    Reach.set(a, "updateState", was);
                    Reach.call(a, "showUpdateState"); // and the website's row back with it
                }
            });
        }
    }

    /** As when the newest release couldn't be looked up. */
    private static void updateCheckEnds(MainActivity a) {
        Reach.call(a, "finishUpdateCheck", new Object[]{null});
    }

    /**
     * Radio's countries that never came (a first start without a network) are asked for again when their filter is
     * opened, and are in it the next time. They come from the real directory.
     */
    @Test
    public void radiosCountriesAreAskedForAgain() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("radio's countries never came the first time", Reach.waitFor(scenario,
                    a -> !radioCountries(a).isEmpty() && Reach.chip(a, "recentSearchRow", "country") != null, 60_000));
            scenario.onActivity(a -> {
                Reach.set(a, "radioCountries", new ArrayList<Group>());
                openRadioCountries(a);
                assertEquals("without countries only All countries is listed", 1, Reach.choices(a).size());
                Reach.call(a, "hideListPicker");
            });
            assertTrue("the countries weren't asked for again", Reach.waitFor(scenario, a -> !radioCountries(a).isEmpty()));
            scenario.onActivity(a -> {
                openRadioCountries(a);
                assertTrue("the countries that came aren't listed", Reach.choices(a).size() > 2);
                Reach.call(a, "hideListPicker");
            });
            Reach.tv(scenario);
        }
    }

    /**
     * Radio's countries that come late are radio's: with TV's page up by then (the mode was switched meanwhile), they
     * are kept and its filters stay its own (found by a review: they turned into radio's until the list was filled
     * again).
     */
    @Test
    public void radiosCountriesComingLateLeaveTvsFiltersAlone() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                List<String> filters = Reach.texts((View) Reach.field(a, "browseBar"));
                Object before = Reach.field(a, "radioCountries"), radio = Reach.field(a, "radioBrowse");
                Object chosen = Reach.call(radio, "country");
                List<Group> late = new ArrayList<>();
                late.add(new Group(Group.COUNTRY, "FR", "France", 7));
                try {
                    Reach.call(radio, "country", "FR"); // radio's own filter: its filter would name France
                    Reach.call(a, "radioCountriesCameLate", late);
                    assertEquals("they weren't kept for radio", late, Reach.field(a, "radioCountries"));
                    assertEquals("TV's filters", filters, Reach.texts((View) Reach.field(a, "browseBar")));
                } finally {
                    Reach.call(radio, "country", new Object[]{chosen});
                    Reach.set(a, "radioCountries", before);
                }
            });
        }
    }

    /**
     * While radio's countries are being asked for (when Radio opens), opening their filter doesn't ask for them a
     * second time: one request at a time (found by the audit of this change: both downloaded them).
     */
    @Test
    public void radiosCountriesAreAskedForOnceAtATime() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("radio's countries never came", Reach.waitFor(scenario, a -> !radioCountries(a).isEmpty(), 60_000));
            boolean[] came = {false};
            scenario.onActivity(a -> {
                Object before = Reach.field(a, "radioCountries");
                java.util.function.Consumer<List<Group>> then = countries -> came[0] = true;
                Reach.call(a, "askForRadioCountries", then); // as when Radio opens without them
                Reach.set(a, "radioCountries", new ArrayList<Group>());
                Reach.set(a, "askedRadioCountriesAt", 0L);
                Reach.call(a, "askForRadioCountriesIfNone");
                assertEquals("they were asked for a second time meanwhile", 0L, Reach.field(a, "askedRadioCountriesAt"));
                Reach.set(a, "radioCountries", before);
            });
            assertTrue("the first request never ended", Reach.waitUntil(() -> came[0], 60_000));
            // And once it has ended, they can be asked for again.
            scenario.onActivity(a -> {
                Object before = Reach.field(a, "radioCountries");
                Reach.set(a, "radioCountries", new ArrayList<Group>());
                Reach.call(a, "askForRadioCountriesIfNone");
                assertTrue("they weren't asked for after the first request ended", (long) Reach.field(a, "askedRadioCountriesAt") != 0L);
                Reach.set(a, "radioCountries", before);
            });
            assertTrue("the second request never ended", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "askingRadioCountries"), 60_000));
            Reach.tv(scenario);
        }
    }

    /**
     * Owner (2026-12-30): "update the counts next to the filter entries to look like the counts that are next to the titles
     * and make right justified". In every filter's list and the list of groups: a badge in the title's letters at the row's
     * right end, its number no longer in the name; and none in a list without counts.
     */
    @Test
    public void aFiltersCountsAreBadgesAtTheRightEnd() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            for (String tag : new String[]{"country", "category", "lang", "quality"}) {
                scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", tag).performClick());
                int[] counted = countsAtTheEnd(scenario, tag, "channel");
                assertTrue(tag + ": rows with a count: " + counted[0], counted[0] >= 3);
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            try {
                assertTrue("no radio countries", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty()
                        && Reach.chip(a, "browseCountryRow", "country") != null, 60_000));
                scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "country").performClick());
                assertTrue("Radio's countries", countsAtTheEnd(scenario, "Radio's countries", "station")[0] >= 3);
            } finally {
                scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            }
            Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups");
            try {
                scenario.onActivity(a -> {
                    ((ChannelGroups) Reach.field(a, "channelGroups")).add("Counted", false);
                    Reach.call(a, "addToGroup", "Counted", Reach.singleStreamChannels(a, 1).get(0), -1);
                    Reach.call(a, "showGroups", Reach.field(a, "middleTitle"), null, false);
                });
                assertTrue("no group has its count", countsAtTheEnd(scenario, "groups", "channel")[0] >= 1);
            } finally {
                groups.run();
            }
            scenario.onActivity(a -> Reach.call(a, "showListPicker", "Uncounted", new ArrayList<>(java.util.Arrays.asList(new String[]{"a", "A", ""}, new String[]{"b", "B", ""})), 0, "a",
                    (java.util.function.Consumer<String>) v -> { }, Reach.field(a, "middleTitle")));
            assertEquals("a count in a list without any", 0, countsAtTheEnd(scenario, "uncounted", "channel")[0]);
        }
    }

    /** Change channel and Change station go by what plays, not by the page under them, and the Guide is always TV's (found in review, 2026-12-31). */
    @Test
    public void aPopUpsCountsAreOfWhatItLists() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            Channel channel = Reach.read(scenario, a -> Reach.shown(a).get(0));
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty()
                    && !Reach.shown(a).isEmpty() && Reach.shown(a).get(0).radio, 60_000));
            Channel station = Reach.read(scenario, a -> Reach.shown(a).get(0));
            for (boolean radio : new boolean[]{false, true}) { // a channel over Radio's page, then a station over TV's
                scenario.onActivity(a -> {
                    Reach.call(a, "switchMode", !radio);
                    Reach.call(a, "play", new ArrayList<>(Collections.singletonList(radio ? station : channel)), 0, true);
                    Reach.call(a, "showSplitPicker", false);
                    assertEquals("the page is in the mode that plays", !radio, Reach.field(a, "radioMode"));
                });
                assertTrue("no country filter", Reach.waitFor(scenario, a -> Reach.chip(a, "splitPickerFilterRow", "country") != null, 30_000));
                scenario.onActivity(a -> Reach.chip(a, "splitPickerFilterRow", "country").performClick());
                assertTrue(countsAtTheEnd(scenario, radio ? "Change station" : "Change channel", radio ? "station" : "channel")[0] >= 3);
                scenario.onActivity(a -> {
                    Reach.call(a, "hideSplitPicker");
                    Reach.call(a, "exitFullscreen");
                });
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", true)); // the page under it says stations
            Reach.openGuide(scenario);
            assertTrue("the Guide is over Radio's page", Reach.read(scenario, a -> (boolean) Reach.field(a, "radioMode")));
            assertTrue("the Guide has no country filter", Reach.waitFor(scenario, a -> Reach.chip(a, "guideFilters", "country") != null, 30_000));
            scenario.onActivity(a -> Reach.chip(a, "guideFilters", "country").performClick());
            assertTrue(countsAtTheEnd(scenario, "the Guide", "channel")[0] >= 1);
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** Looks at the rows of the open list of choices, then closes it; returns how many have a count, which says of what: "19 channels" (owner, 2026-12-31). */
    private static int[] countsAtTheEnd(ActivityScenario<MainActivity> scenario, String what, String of) {
        assertTrue(what + ": no list", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")
                && !((View) Reach.field(a, "listPickerList")).isLayoutRequested() && ((ListView) Reach.field(a, "listPickerList")).getChildCount() > 1));
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        int[] counted = {0};
        scenario.onActivity(a -> {
            ListView list = (ListView) Reach.field(a, "listPickerList");
            for (int i = 0; i < list.getChildCount(); i++) {
                ViewGroup row = (ViewGroup) list.getChildAt(i);
                String[] item = Reach.choices(a).get(list.getFirstVisiblePosition() + i);
                TextView name = (TextView) row.getChildAt(0), count = (TextView) row.getChildAt(row.getChildCount() - 1);
                String said = item.length > 3 ? item[3] : "";
                assertFalse(what + ": the number is still in the name: " + name.getText(), name.getText().toString().matches("(?s).*·\\s*\\d+\\s*")); // "Device language · English" has a dot of its own
                assertEquals(what + ": " + item[1], said.isEmpty() ? View.GONE : View.VISIBLE, count.getVisibility());
                if (said.isEmpty()) continue;
                counted[0]++;
                assertTrue(what + ": not a number: " + said, said.matches("\\d+"));
                assertEquals(said + " " + of + (said.equals("1") ? "" : "s"), count.getText().toString());
                assertEquals(what + ": not at the right end: " + item[1], row.getWidth() - row.getPaddingRight(), count.getRight());
                assertTrue("over the name", name.getRight() <= count.getLeft());
                TextView title = (TextView) Reach.field(a, "middleCount");
                assertEquals("not as large as beside a title", title.getTextSize(), count.getTextSize(), 0f);
                assertEquals("not its letters", title.getTypeface(), count.getTypeface());
                assertTrue("no outline", count.getBackground() != null);
            }
            Reach.call(a, "hideListPicker");
        });
        return counted;
    }

    /** OK let go on a list of choices that opened while it was down chooses nothing there (found in review, 2026-12-30: it did when the list before had closed by itself). */
    @Test
    public void okHeldFromAnotherListChoosesNothing() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            List<String> chosen = new ArrayList<>();
            scenario.onActivity(a -> open(a, "first", chosen));
            assertTrue(Reach.waitFor(scenario, a -> ((View) Reach.field(a, "listPickerList")).hasFocus() && ((ListView) Reach.field(a, "listPickerList")).getSelectedView() != null));
            scenario.onActivity(a -> {
                a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
                Reach.call(a, "hideListPicker");
                open(a, "second", chosen);
            });
            assertTrue(Reach.waitFor(scenario, a -> ((View) Reach.field(a, "listPickerList")).hasFocus() && ((ListView) Reach.field(a, "listPickerList")).getSelectedView() != null));
            scenario.onActivity(a -> a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)));
            assertEquals("letting go chose", Collections.emptyList(), chosen);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("a press there does", Collections.singletonList("second"), chosen);
        }
    }

    private static void open(MainActivity a, String name, List<String> chosen) {
        Reach.call(a, "showListPicker", name, new ArrayList<>(java.util.Arrays.asList(new String[]{name, name, ""}, new String[]{"other", "other", ""})), 0, name,
                (java.util.function.Consumer<String>) chosen::add, Reach.channelList(a));
    }

    private static void openRadioCountries(MainActivity a) {
        Reach.call(a, "showRadioCountries", Reach.chip(a, "recentSearchRow", "country"), false);
    }

    private static List<?> radioCountries(MainActivity a) {
        return (List<?>) Reach.field(a, "radioCountries");
    }

    /** Search & browse on TV, with its channels listed. */
    private static void browse(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        assertTrue("Search & browse never listed its channels", Reach.waitFor(scenario,
                a -> (boolean) Reach.call(a, "onSearchPage") && !Reach.shown(a).isEmpty()));
    }

    private static void stopPlaying(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(PanePlayers::stop);
    }
}
