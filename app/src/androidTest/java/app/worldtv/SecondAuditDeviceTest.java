package app.worldtv;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** What the audit of 2026-12-21 found in the screens, each as it showed on a TV. */
@RunWith(AndroidJUnit4.class)
public class SecondAuditDeviceTest {
    private Runnable putBack;

    @Before
    public void keepWhatTheTestsChange() {
        Reach.startOnTheMenu();
        Runnable plays = Reach.keepPlays(), filters = Reach.keep(Reach.prefs("worldtv_state"), "primeOnly", "addedOnly", "guideCountry", "guideCategory");
        Reach.prefs("worldtv_state").edit().remove("primeOnly").remove("addedOnly").remove("guideCountry").remove("guideCategory").commit();
        putBack = () -> {
            plays.run();
            filters.run();
        };
    }

    @After
    public void putItBack() {
        putBack.run();
    }

    private static boolean shows(MainActivity a, String overlay) {
        return ((View) Reach.field(a, overlay)).getVisibility() == View.VISIBLE;
    }

    private static void key(int code) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    // ------------------------------------------------------------------ the update pop-up

    /**
     * Sync with another TV, chosen on the website while the TV offers an update: the pop-up closes for the list of
     * TVs. It stayed open under the list and took every key, so OK on what looked like the list could start the
     * update, and BACK closed the pop-up nobody saw.
     */
    @Test
    public void aSyncStartedOnTheWebsiteClosesTheUpdatePopupFirst() throws Exception {
        UpdateRelease release = UpdateRelease.parse(new JSONObject().put("tag_name", "v99.0.0").put("assets", new JSONArray()));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.waitForUpdateCheck(scenario);
            try {
                scenario.onActivity(a -> {
                    Reach.set(a, "updateRelease", release);
                    Reach.call(a, "showUpdatePopup");
                    assertTrue("the update pop-up didn't open", shows(a, "updatePopup"));
                    assertTrue("the website's row did nothing", (boolean) Reach.call(Reach.field(a, "settingsModel"), "run", "Sync with another TV"));
                    assertTrue("the list of TVs didn't open", (boolean) Reach.call(a, "listPickerShowing"));
                    assertFalse("the update pop-up is still open under the list", shows(a, "updatePopup"));
                });
                key(KeyEvent.KEYCODE_BACK);
                assertTrue("BACK didn't close the list of TVs", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing"), 5_000));
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "listPickerShowing")) Reach.call(a, "hideListPicker");
                    if (shows(a, "updatePopup")) Reach.call(a, "hideUpdatePopup");
                    Reach.set(a, "updateRelease", null);
                });
            }
        }
    }

    // ------------------------------------------------------------------ the options

    private static List<String> titles(MainActivity a) {
        ViewGroup rows = (ViewGroup) Reach.field(a, "quickMenuRows");
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rows.getChildCount(); i++) out.add(title(rows.getChildAt(i)));
        return out;
    }

    private static String title(View row) {
        View first = ((ViewGroup) row).getChildAt(0);
        return ((TextView) (first instanceof TextView ? first : ((ViewGroup) first).getChildAt(0))).getText().toString();
    }

    private static String highlighted(MainActivity a) {
        ViewGroup rows = (ViewGroup) Reach.field(a, "quickMenuRows");
        View f = a.getCurrentFocus();
        return f != null && f.getParent() == rows ? title(f) : "nothing in the options (" + f + ")";
    }

    private interface OnOptions {
        void run(ActivityScenario<MainActivity> scenario, String quality, String groups, List<String> whole) throws Exception;
    }

    /**
     * Plays a stream of three qualities that comes with the tests (real channels have them or not from one day to
     * the next), opens the options and waits for their Quality row, with the highlight on Groups, under it.
     *
     * @param then gets the titles of Quality and Groups, and of every row in order
     */
    private static void withTheOptionsOfAStreamWithQualities(OnOptions then) throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serve("hls/ladder", workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel ladder = PanePlayers.channel(server, "audit-quality-ladder", "Three qualities", "sized.m3u8");
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, Collections.singletonList(ladder));
            String quality = (String) Reach.read(scenario, a -> Reach.call(a, "option", "Quality"));
            String groups = (String) Reach.read(scenario, a -> Reach.call(a, "option", "Groups"));
            scenario.onActivity(a -> Reach.call(a, "showQuickMenu"));
            assertTrue("the stream never offered its qualities", Reach.waitFor(scenario, a -> titles(a).contains(quality), 30_000));
            List<String> whole = Reach.read(scenario, SecondAuditDeviceTest::titles);
            assertTrue(whole.toString(), whole.indexOf(groups) > whole.indexOf(quality)); // Groups is under Quality
            scenario.onActivity(a -> {
                ((ViewGroup) Reach.field(a, "quickMenuRows")).getChildAt(whole.indexOf(groups)).requestFocus();
                assertEquals(groups, highlighted(a));
            });
            then.run(scenario, quality, groups, whole);
        } finally {
            workers.shutdownNow();
        }
    }

    private static List<View> rows(MainActivity a) {
        return chips(a, "quickMenuRows");
    }

    /** What an options row says under its title. */
    private static TextView value(View row) {
        return (TextView) ((ViewGroup) ((ViewGroup) row).getChildAt(0)).getChildAt(1);
    }

    /**
     * The options opened (or made again) right after a stream started, before the player knew its tracks, had no
     * Quality row, and never got one; the highlight, put back by its place, landed on another row. Now they are made
     * again when the tracks come, and the highlight stays on its row.
     */
    @Test
    public void theOptionsGetTheRowsOfAStreamWhoseTracksComeLater() throws Exception {
        withTheOptionsOfAStreamWithQualities((scenario, quality, groups, whole) -> {
            scenario.onActivity(a -> {
                // The stream starts over, and the options are made again at once, as BACK from Switch stream makes them.
                Reach.call(Reach.call(a, "active"), "load");
                Reach.call(a, "populateQuickMenu", -1);
                assertFalse("the player still names the tracks of before: nothing to check", titles(a).contains(quality));
                assertEquals("the highlight left its row", groups, highlighted(a));
            });
            assertTrue("Quality never came back: " + Reach.read(scenario, SecondAuditDeviceTest::titles),
                    Reach.waitFor(scenario, a -> titles(a).contains(quality), 30_000));
            scenario.onActivity(a -> {
                assertEquals("the rows are others than before", whole, titles(a));
                assertEquals("the highlight left its row when Quality came back", groups, highlighted(a));
            });
        });
    }

    /**
     * A row that only says something else (another quality, another audio track) is told so in place: the rows
     * aren't all made again for it.
     */
    @Test
    public void anOptionsRowThatSaysSomethingElseIsToldSoInPlace() throws Exception {
        withTheOptionsOfAStreamWithQualities((scenario, quality, groups, whole) -> scenario.onActivity(a -> {
            List<View> before = rows(a);
            TextView says = value(before.get(whole.indexOf(quality)));
            String real = says.getText().toString();
            assertFalse("the Quality row says nothing", real.isEmpty());
            // As when it still says what was chosen before.
            String[] shown = ((String[]) Reach.field(a, "optionsTracks")).clone();
            assertEquals(real, shown[0]);
            shown[0] = "an older choice";
            Reach.set(a, "optionsTracks", shown);
            says.setText(shown[0]);
            Reach.call(a, "tracksChanged");
            assertEquals("the row doesn't say what plays", real, says.getText().toString());
            assertEquals("the rows were made again", before, rows(a));
            assertEquals(groups, highlighted(a));
        }));
    }

    /**
     * Another TV's question (Allow / Decline) opens over the options, and the stream's tracks change under it: the
     * options wait until it is answered. Made again at once, they took the highlight from the question, and OK
     * chose one of their rows unseen.
     */
    @Test
    public void theOptionsWaitUnderAnotherTvsQuestion() throws Exception {
        withTheOptionsOfAStreamWithQualities((scenario, quality, groups, whole) -> {
            List<View> before = Reach.read(scenario, SecondAuditDeviceTest::rows);
            scenario.onActivity(a -> {
                Reach.call(a, "showSyncQuestion", new TvSync.Question(false, "Test TV"));
                assertTrue("Decline doesn't have the highlight", ((View) Reach.field(a, "syncDeclineButton")).isFocused());
                Reach.call(Reach.call(a, "active"), "load"); // the stream starts over: its tracks go, and come back
            });
            // Until the player knows the tracks again (or the highlight has left the question).
            Reach.waitFor(scenario, a -> ((String[]) Reach.call(a, "trackRows"))[0] != null && (boolean) Reach.field(a, "optionsOld")
                    || !((View) Reach.field(a, "syncDeclineButton")).isFocused(), 30_000);
            scenario.onActivity(a -> {
                View decline = (View) Reach.field(a, "syncDeclineButton");
                assertTrue("the highlight left the question for " + a.getCurrentFocus(), decline.isFocused());
                assertEquals("the options were made again under the question", before, rows(a));
                decline.performClick();
                assertNull("the question didn't close", Reach.field(a, "syncOverlay"));
                assertEquals("the highlight didn't go back to its row", groups, highlighted(a));
            });
            assertTrue("the options never caught up: " + Reach.read(scenario, SecondAuditDeviceTest::titles),
                    Reach.waitFor(scenario, a -> titles(a).equals(whole), 30_000));
        });
    }

    /**
     * BACK from the Change channel pop-up, opened from the options, makes the options once, with the highlight on
     * the row it was opened from. They were made twice: once from the top, then again for that row.
     */
    @Test
    public void backFromThePopupMakesTheOptionsOnce() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 2);
            String change = (String) Reach.read(scenario, a -> Reach.call(a, "option", "Change channel"));
            int[] made = {0};
            scenario.onActivity(a -> {
                Reach.call(a, "showQuickMenu");
                ViewGroup rows = (ViewGroup) Reach.field(a, "quickMenuRows");
                rows.getChildAt(titles(a).indexOf(change)).requestFocus();
                rows.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                    @Override public void onChildViewAdded(View parent, View child) { made[0]++; }
                    @Override public void onChildViewRemoved(View parent, View child) { }
                });
                Reach.call(a, "openPickerFromMenu", false);
                assertTrue("the pop-up didn't open", (boolean) Reach.call(a, "splitPickerShowing"));
                made[0] = 0;
                Reach.call(a, "backFromSplitPicker");
                rows.setOnHierarchyChangeListener(null);
                assertTrue("the options didn't come back", (boolean) Reach.call(a, "quickMenuShowing"));
                assertEquals("each row was made more than once", rows.getChildCount(), made[0]);
                assertEquals(change, highlighted(a));
                Reach.call(a, "hideQuickMenu");
            });
        }
    }

    /** A TV channel's logo on the loading screen is the picture its row in the lists has, kept once: not a larger one of its own. */
    @Test
    public void aChannelsLogoWhileItLoadsIsTheListsOwnPicture() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> withLogo = Reach.read(scenario, a -> Reach.channels(a, c -> c.logo != null && !c.logo.isEmpty() && c.sources.size() == 1 && Reach.unblocked(c), 1));
            assertEquals("no channel with a logo", 1, withLogo.size());
            Reach.playFullScreen(scenario, withLogo);
            scenario.onActivity(a -> {
                View logo = (View) Reach.field(Reach.call(a, "active"), "logo");
                assertEquals(ImageLoader.key(withLogo.get(0).logo, ImageLoader.TILE_PX), logo.getTag());
            });
        }
    }

    // ------------------------------------------------------------------ needless work

    /** Opening Companion website saves no stats: a backup and a sync each save them before they read what is stored. */
    @Test
    public void openingTheCompanionWebsiteSavesNoStats() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Object stats = Reach.field(a, "stats");
                Reach.set(stats, "dirty", true); // something was watched since the last save
                Reach.call(a, "showBackup");
                try {
                    assertTrue("the page didn't open", shows(a, "backupOverlay"));
                    assertTrue("stats were saved on the screen's thread", (boolean) Reach.field(stats, "dirty"));
                } finally {
                    Reach.call(a, "hideBackup");
                }
            });
        }
    }

    /**
     * Sleep timer Off while it is off changes nothing, so the website isn't told its settings changed (it would
     * fetch them all again). Starting and stopping one still tells it.
     */
    @Test
    public void sleepTimerOffWhileOffTellsTheWebsiteNothing() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.waitForUpdateCheck(scenario); // it changes a Settings row too
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                BackupServer.Revisions told = (BackupServer.Revisions) Reach.field(Reach.field(a, "site"), "revisions");
                AtomicBoolean changed = (AtomicBoolean) Reach.field(told, "settingsDirty");
                assertEquals("a sleep timer is running", 0L, (long) Reach.field(a, "sleepEndAt"));
                changed.set(false);
                Reach.call(a, "setSleepTimer", 0);
                assertFalse("the website is told its settings changed", changed.get());
                Reach.call(a, "setSleepTimer", 15);
                assertTrue("a timer that starts isn't told", changed.get());
                changed.set(false);
                Reach.call(a, "setSleepTimer", 0);
                assertTrue("a timer that stops isn't told", changed.get());
            });
        }
    }

    /**
     * Stats is filled anew each time it opens, so it keeps none of its rows while it is closed. They all stayed in
     * memory.
     */
    @Test
    public void statsKeepsNoRowsWhileItIsClosed() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                ViewGroup rows = (ViewGroup) Reach.field(a, "statsCol");
                Reach.call(a, "showStats");
                assertTrue("Stats didn't open", shows(a, "statsOverlay"));
                int open = rows.getChildCount();
                assertTrue("Stats is empty", open > 1);
                Reach.call(a, "hideStats");
                assertFalse(shows(a, "statsOverlay"));
                assertEquals("its rows are kept", 0, rows.getChildCount());
                assertTrue("its rows to open are kept", ((List<?>) Reach.field(a, "statsActions")).isEmpty());
                assertNull(Reach.field(a, "lastStatsRow"));
                Reach.call(a, "showStats"); // and it is whole again
                assertEquals(open, rows.getChildCount());
                Reach.call(a, "hideStats");
            });
        }
    }

    /**
     * BACK on Stats' globe goes back to Stats without the list under them showing in between: it was shown, filled
     * and covered again within the same moment, for nothing.
     */
    @Test
    public void statsGlobeGoesBackToStatsWithoutShowingTheListUnderIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "showStats");
                View stats = (View) Reach.field(a, "statsOverlay"), globe = (View) Reach.field(a, "globeOverlay");
                ViewGroup browse = (ViewGroup) Reach.field(a, "browse");
                // As Stats' globe opens: over Stats, which goes once the globe is there.
                globe.setVisibility(View.VISIBLE);
                Reach.set(a, "globeFromStats", true);
                stats.setVisibility(View.GONE);
                assertNotEquals("the list isn't covered by the globe", View.VISIBLE, browse.getVisibility());
                int[] uncovered = {0};
                View probe = new View(a) {
                    @Override protected void onVisibilityChanged(View changed, int visibility) {
                        if (changed == browse && visibility == View.VISIBLE) uncovered[0]++;
                    }
                };
                browse.addView(probe, new ViewGroup.LayoutParams(0, 0));
                try {
                    Reach.call(a, "closeGlobe", true);
                    assertTrue("Stats isn't back", shows(a, "statsOverlay"));
                    assertFalse("the globe stayed", shows(a, "globeOverlay"));
                    assertEquals("the list under them was shown in between", 0, uncovered[0]);
                } finally {
                    browse.removeView(probe);
                    Reach.call(a, "hideStats");
                }
            });
        }
    }

    // ------------------------------------------------------------------ what is kept

    /**
     * The stats and the own channels are each kept in a file of their own, moved there from the one an older
     * version kept everything in; a save of the stats goes there, and the website is still told when the own
     * channels change.
     */
    @Test
    public void statsAndOwnChannelsAreKeptInFilesOfTheirOwn() {
        SharedPreferences main = Reach.prefs("worldtv"), stats = Reach.statsPrefs(), custom = Reach.prefs("worldtv_custom");
        Runnable back = Reach.keep(main, "stats", "custom"), backStats = Reach.keep(stats, "stats"), backCustom = Reach.keep(custom, "custom");
        try {
            // As an older version left them.
            stats.edit().remove("stats").commit();
            custom.edit().remove("custom").commit();
            Channel mine = new Channel(false, "audit-own-channel", "Audit own channel");
            mine.sources.add(new Channel.Source("https://tv.example/audit-own.m3u8", null, null, null, null, false));
            main.edit().putString("stats", "{\"days\":{\"2026-12-01\":[60000,0]}}")
                    .putString("custom", Channel.listToJson(Collections.singletonList(mine))).commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                assertFalse("the stats are still in the settings' file", main.contains("stats"));
                assertFalse("the own channels are still in the settings' file", main.contains("custom"));
                long[] told = {0};
                scenario.onActivity(a -> {
                    Stats st = (Stats) Reach.field(a, "stats");
                    Customs own = (Customs) Reach.field(a, "customs");
                    assertEquals("the stats didn't come along", 60_000L, st.dayTotal("2026-12-01"));
                    assertEquals("the own channels didn't come along", 1, own.list(false).size());
                    st.tried(mine);
                    st.save();
                    assertFalse("a save put the stats back in the settings' file", main.contains("stats"));
                    assertTrue(stats.getString("stats", "").contains("2026-12-01"));
                    BackupServer.Revisions revisions = (BackupServer.Revisions) Reach.field(Reach.field(a, "site"), "revisions");
                    told[0] = revisions.channels();
                    Channel more = new Channel(false, "audit-own-channel-2", "Audit own channel 2");
                    more.sources.add(new Channel.Source("https://tv.example/audit-own-2.m3u8", null, null, null, null, false));
                    own.addAll(Collections.singletonList(more));
                    assertFalse(main.contains("custom"));
                });
                assertTrue("the website isn't told that the own channels changed", Reach.waitFor(scenario, a ->
                        ((BackupServer.Revisions) Reach.field(Reach.field(a, "site"), "revisions")).channels() != told[0], 10_000));
            }
        } finally {
            back.run();
            backStats.run();
            backCustom.run();
        }
    }

    /**
     * WorldTV, opening anew after a backup was restored, saves what it holds again: until then, what it held from
     * before was kept from being saved over the backup.
     */
    @Test
    public void openingAnewAfterARestoreSavesAgain() {
        SharedPreferences main = Reach.prefs("worldtv");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            PrefWrites.restored(main, Collections.singleton("recents")); // as a restore leaves it
            assertTrue(PrefWrites.stale(main, "recents"));
            scenario.recreate(); // as WorldTV does once the backup is in
            assertFalse("Recent is never saved again", PrefWrites.stale(main, "recents"));
        } finally {
            PrefWrites.readAnew(main);
        }
    }

    /** The Guide is told which channels the lists have, so it keeps programs for those alone. */
    @Test
    public void theGuideKnowsTheListsChannels() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the Guide was never told the lists' channels", Reach.waitFor(scenario, a -> {
                Object lists = Reach.call(Reach.field(a, "tv"), "data");
                return lists != null && Reach.field(Reach.field(a, "guide"), "listed") == Reach.field(lists, "all");
            }, 10_000));
        }
    }

    // ------------------------------------------------------------------ filters

    private static List<View> chips(MainActivity a, String row) {
        ViewGroup chips = (ViewGroup) Reach.field(a, row);
        List<View> out = new ArrayList<>();
        for (int i = 0; i < chips.getChildCount(); i++) out.add(chips.getChildAt(i));
        return out;
    }

    /**
     * Turning Prime time on and off in Search & browse, with the same filters there before and after (a country is
     * chosen, so Clear is there already): the chips stay, only Prime time is lit. All of them were made again.
     */
    @Test
    public void turningAFilterOnKeepsTheRowsChips() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.set(a, "browseCountry", "DE");
                Reach.call(a, "openBrowse", false);
                Reach.call(a, "runSearch", "");
            });
            assertTrue("Search & browse never opened", Reach.waitFor(scenario, a -> Reach.chip(a, "browseCountryRow", "prime") != null
                    && Reach.chip(a, "browseCountryRow", "clear") != null));
            try {
                scenario.onActivity(a -> {
                    List<View> before = chips(a, "browseCountryRow");
                    View prime = Reach.chip(a, "browseCountryRow", "prime");
                    assertFalse(prime.isSelected());
                    prime.requestFocus();
                    prime.performClick();
                    List<View> on = chips(a, "browseCountryRow");
                    assertEquals("the chips aren't the same ones", before.size(), on.size());
                    for (int i = 0; i < before.size(); i++) assertSame("chip " + i + " was made again", before.get(i), on.get(i));
                    assertTrue("Prime time isn't lit", prime.isSelected());
                    assertTrue("the highlight left Prime time", prime.isFocused());
                    assertTrue("the filter isn't on", (boolean) Reach.call(a, "primeOnly"));
                    prime.performClick();
                    assertFalse("Prime time stayed lit", prime.isSelected());
                    assertEquals(before, chips(a, "browseCountryRow"));
                });
            } finally {
                scenario.onActivity(a -> {
                    Reach.call(a, "setPrimeOnly", false);
                    Reach.set(a, "browseCountry", null);
                    Reach.call(a, "runSearch", "");
                });
            }
        }
    }

    /**
     * Clear in the Guide, with only the Guide's own country chosen, lists the Guide again and nothing else: Search
     * & browse, under it, was searched again for nothing. With Prime time on, a filter of every page, it still is.
     */
    @Test
    public void clearInTheGuideLeavesTheOtherPagesAloneUnlessTheirFiltersChange() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "openBrowse", false);
                Reach.call(a, "runSearch", "");
            });
            assertTrue("Search & browse never opened", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 500));
            Reach.openGuide(scenario);
            try {
                String country = Reach.read(scenario, a -> Reach.guideChannels(a).get(0).country);
                for (boolean prime : new boolean[]{false, true}) {
                    scenario.onActivity(a -> {
                        Reach.call(a, "setGuideFilters", country, null);
                        if (prime) Reach.call(a, "setPrimeOnly", true);
                        Reach.call(a, "listGuide");
                        Reach.call(a, "fillGuideFilters");
                        Object chips = ((View) Reach.field(a, "guideFilters")).getTag();
                        Runnable clear = (Runnable) Reach.field(chips, "clear");
                        assertTrue("no Clear in the Guide", clear != null);
                        int searches = (int) Reach.field(a, "loadToken");
                        clear.run();
                        assertNull("the Guide's country stayed", Reach.field(a, "guideCountry"));
                        assertFalse("Prime time stayed on", (boolean) Reach.call(a, "primeOnly"));
                        if (prime) assertNotEquals("Search & browse still lists only prime time", searches, (int) Reach.field(a, "loadToken"));
                        else assertEquals("Search & browse was searched again", searches, (int) Reach.field(a, "loadToken"));
                    });
                }
            } finally {
                scenario.onActivity(a -> {
                    Reach.call(a, "setPrimeOnly", false);
                    Reach.call(a, "setGuideFilters", null, null);
                    Reach.call(a, "hideGuide");
                });
            }
        }
    }
}
