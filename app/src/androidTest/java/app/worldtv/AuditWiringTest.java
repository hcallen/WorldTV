package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** What the code audit of 2026-12-17 found in how MainActivity's parts work together, on a device with real channels, or a stored stream where any will do. */
@RunWith(AndroidJUnit4.class)
public class AuditWiringTest {
    private Runnable putBack;

    @Before
    public void startOnTheMenu() {
        // What these tests play and set: Recent, Stats, the last channel; Sound in the preview, Hide streams that failed.
        Runnable played = Reach.keepPlays(), set = Reach.keep(Reach.prefs("worldtv"), "set_previewSound", "set_hideFailed"),
                searched = Reach.keep(Reach.prefs("worldtv_state"), "recentSearchesTv");
        putBack = () -> {
            played.run();
            set.run();
            searched.run();
        };
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /**
     * TV, Radio, then TV again while the first channel list was still on its way: Radio's menu and stations stayed
     * on screen in TV mode until the list came.
     */
    @Test
    public void backInTvWhileItsListStillLoadsShowsThatNotRadiosMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading") && Reach.leftMenu(a).getCount() > 0));
            Object[] was = new Object[1];
            // As on a first start: no list yet, and its download under way.
            scenario.onActivity(a -> {
                Object tv = Reach.field(a, "tv");
                was[0] = Reach.field(tv, "data");
                Reach.set(tv, "data", null);
                Reach.set(a, "tvLoading", true);
                Reach.call(a, "switchMode", true);
            });
            try {
                assertTrue("Radio's menu never came", Reach.waitFor(scenario, a -> Reach.leftMenu(a).getCount() > 0, 60_000));
                scenario.onActivity(a -> {
                    Reach.call(a, "switchMode", false);
                    // TV's own menu, with nothing in it open (owner, 2026-12-18: its entries are there while the list loads).
                    assertEquals("Radio's menu is still there, in TV", menuIds(false), shownMenuIds(a));
                    assertEquals("an entry is marked as open", -1, Reach.leftMenu(a).getCheckedItemPosition());
                    assertEquals("Radio's stations are still listed, in TV", 0, Reach.channelList(a).getCount());
                    String says = ((TextView) Reach.field(a, "emptyText")).getText().toString();
                    assertTrue(says, says.startsWith(I18n.t("Loading the channel list…\nThe first launch takes a little longer.").split("\n")[0]));
                });
            } finally {
                scenario.onActivity(a -> {
                    Reach.set(Reach.field(a, "tv"), "data", was[0]);
                    Reach.set(a, "tvLoading", false);
                    Reach.call(a, "showMode");
                });
            }
            assertTrue("the channels are back", Reach.waitFor(scenario, a -> Reach.leftMenu(a).getCount() > 0));
        }
    }

    private static java.util.List<String> menuIds(boolean radio) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (Group g : Group.menu(radio)) ids.add(g.id);
        return ids;
    }

    private static java.util.List<String> shownMenuIds(MainActivity a) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (int i = 0; i < Reach.leftMenu(a).getCount(); i++) ids.add(((Group) Reach.leftMenu(a).getItemAtPosition(i)).id);
        return ids;
    }

    /**
     * Owner (2026-12-18): while the channel list loaded, most of the left menu's icons were missing: the menu was
     * empty until the list came. Its entries are there from the start; one chosen meanwhile is opened once the list
     * is there, and not before.
     */
    @Test
    public void theMenuIsThereWhileTheChannelListLoadsAndWhatWasChosenOpensAfterIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading") && Reach.leftMenu(a).getCount() > 0));
            // As on a start: no list yet. It is read from the TV's storage again; nothing of that reaches the
            // screen before this block ends.
            scenario.onActivity(a -> {
                Reach.set(Reach.field(a, "tv"), "data", null);
                Reach.call(a, "startTvLoad", false);
                assertTrue((Boolean) Reach.field(a, "tvLoading"));
                assertEquals("the menu's entries aren't there while the list loads",
                        java.util.Arrays.asList("search", "guide", "globe", "fav", "custom", "recent", "stats", "settings", "refresh"), shownMenuIds(a));
                assertEquals("an entry is marked as open", -1, Reach.leftMenu(a).getCheckedItemPosition());
                String says = ((TextView) Reach.field(a, "emptyText")).getText().toString();
                assertTrue(says, says.startsWith(I18n.t("Loading the channel list…\nThe first launch takes a little longer.").split("\n")[0]));
                assertEquals(0, Reach.channelList(a).getCount());

                // OK on Recent, while it loads.
                int recent = shownMenuIds(a).indexOf("recent");
                Reach.leftMenu(a).performItemClick(null, recent, recent);
                assertNull("an entry opened before the channel list was there", Reach.field(a, "currentGroup"));
                assertTrue("the screen no longer says the list is loading", ((TextView) Reach.field(a, "emptyText")).getText().toString().equals(says));
                assertEquals("OK shows nothing: the entry chosen isn't lit", recent, Reach.leftMenu(a).getCheckedItemPosition());

                // The remote's Search key waits for the list too, and what was chosen last is what opens.
                Reach.call(a, "openSearch", true);
                assertNull("Search & browse opened before the channel list was there", Reach.field(a, "currentGroup"));
                assertEquals("the entry chosen last isn't the one lit", shownMenuIds(a).indexOf("search"), Reach.leftMenu(a).getCheckedItemPosition());
                // Refresh has nothing to add to a load under way, and takes the choice back.
                int refresh = shownMenuIds(a).indexOf("refresh");
                Reach.leftMenu(a).performItemClick(null, refresh, refresh);
                assertEquals("an entry is still lit after Refresh", -1, Reach.leftMenu(a).getCheckedItemPosition());
                assertNull(Reach.field(a, "chosenWhileLoading"));
                Reach.leftMenu(a).performItemClick(null, recent, recent);
                assertEquals(recent, Reach.leftMenu(a).getCheckedItemPosition());
            });
            assertTrue("the channel list never came", Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading") && Reach.call(Reach.field(a, "tv"), "data") != null, 60_000));
            scenario.onActivity(a -> {
                Group open = (Group) Reach.field(a, "currentGroup");
                assertNotNull("nothing was opened once the list was there", open);
                assertEquals("what was chosen while it loaded isn't what opened", Group.RECENT, open.type);
                assertEquals("the menu doesn't mark it", shownMenuIds(a).indexOf("recent"), Reach.leftMenu(a).getCheckedItemPosition());
            });
        }
    }

    /**
     * WorldTV left in full screen opens there again once the list is read: an entry chosen in the menu meanwhile must
     * not open under it (the Guide, with no check of its own, came up over the picture).
     */
    @Test
    public void whatWasChosenWhileTheListLoadsStaysShutWhenFullScreenOpensAgain() {
        Runnable putBack = Reach.keepPlays();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading") && Reach.leftMenu(a).getCount() > 0));
            Reach.playFullScreen(scenario, 1);
            try {
                // The list is read again behind the picture, and the Guide chosen meanwhile.
                scenario.onActivity(a -> {
                    Reach.set(Reach.field(a, "tv"), "data", null);
                    Reach.call(a, "startTvLoad", false);
                    int guide = shownMenuIds(a).indexOf("guide");
                    Reach.leftMenu(a).performItemClick(null, guide, guide);
                    assertEquals("guide", Reach.field(a, "chosenWhileLoading"));
                });
                assertTrue("the channel list never came", Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading") && Reach.call(Reach.field(a, "tv"), "data") != null, 60_000));
                scenario.onActivity(a -> {
                    assertTrue("full screen was left", (Boolean) Reach.field(a, "fullscreen"));
                    assertFalse("the Guide opened over full screen", (Boolean) Reach.call(a, "guideShowing"));
                    assertNull("the choice is kept for a later load", Reach.field(a, "chosenWhileLoading"));
                });
            } finally {
                Reach.exitFullScreen(scenario);
            }
        } finally {
            putBack.run();
        }
    }

    /** Every pause, rebuffer and channel change of every pane told the window to keep the screen on (or not) again. */
    @Test
    public void theWindowIsToldToKeepTheScreenOnOnlyWhenThatChanges() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Window w = a.getWindow();
                Window.Callback real = w.getCallback();
                AtomicInteger told = new AtomicInteger();
                w.setCallback((Window.Callback) Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),
                        new Class<?>[]{Window.Callback.class}, (proxy, method, args) -> {
                            if (method.getName().equals("onWindowAttributesChanged")) told.incrementAndGet();
                            return method.invoke(real, args);
                        }));
                try {
                    Reach.call(a, "keepScreenOn", false); // whatever it was at the start
                    told.set(0);
                    Reach.call(a, "keepScreenOn", true);
                    int first = told.get();
                    assertEquals("the window is told once", 1, first);
                    for (int i = 0; i < 5; i++) Reach.call(a, "keepScreenOn", true);
                    assertEquals("told again though nothing changed", first, told.get());
                    Reach.call(a, "keepScreenOn", false);
                    assertTrue("not told that it may go off again", told.get() > first);
                    int off = told.get();
                    for (int i = 0; i < 5; i++) Reach.call(a, "updateKeepScreenOn"); // as each pane does when it pauses or plays on
                    boolean playing = false;
                    for (Object pane : (Object[]) Reach.field(a, "panes")) {
                        ExoPlayer player = (ExoPlayer) Reach.field(pane, "player");
                        playing |= player != null && player.isPlaying();
                    }
                    assertEquals("told for the one change there was, if any", playing ? 1 : 0, told.get() - off);
                    assertEquals("on while something plays, and only then", playing, (boolean) (Boolean) Reach.field(a, "keepingScreenOn"));
                } finally {
                    w.setCallback(real);
                    Reach.call(a, "updateKeepScreenOn");
                }
            });
        }
    }

    /** A pane's message was written again, the same, each time its stream started or played on. */
    @Test
    public void aPanesMessageIsWrittenOnlyWhenItChanges() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                TextView status = (TextView) Reach.field(pane, "status");
                String before = status.getVisibility() == View.VISIBLE ? status.getText().toString() : null;
                try {
                    // A text view keeps the very text it was given: written again, it holds the new copy.
                    String message = "Trying backup stream 2 of 3…";
                    Reach.call(pane, "status", message);
                    CharSequence shown = status.getText();
                    assertEquals(message, shown.toString());
                    assertEquals(View.VISIBLE, status.getVisibility());
                    Reach.call(pane, "status", new String(message.toCharArray()));
                    assertSame("the same message was written again", shown, status.getText());
                    Reach.call(pane, "status", "Trying backup stream 3 of 3…");
                    assertEquals("another message is shown", "Trying backup stream 3 of 3…", status.getText().toString());
                    Reach.call(pane, "status", new Object[]{null});
                    assertEquals("", status.getText().toString());
                    assertEquals(View.GONE, status.getVisibility());
                } finally {
                    Reach.call(pane, "status", new Object[]{before});
                }
            });
        }
    }

    /**
     * Random was trying another channel when full screen was left: that try is dropped, and trying the channel on
     * screen again later must not jump to a random other one.
     */
    @Test
    public void leavingFullScreenEndsRandomsSearchForAChannelThatWorks() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 3);
            scenario.onActivity(a -> {
                RandomPlayback random = (RandomPlayback) Reach.field(Reach.call(a, "active"), "random");
                random.begin();
                assertTrue(random.accepts(random.token()));
                Reach.call(a, "exitFullscreen");
                assertFalse("Random is still looking for a channel", random.accepts(random.token()));
                assertFalse("and would take the next failure as its own", random.retry());
            });
        }
    }

    /** A held ▼ in full screen started a whole channel change with every repeat of the key. */
    @Test
    public void aHeldChannelKeyPassesAFewChannelsASecond() {
        heldPassesAFewChannelsASecond(KeyEvent.KEYCODE_DPAD_DOWN);
    }

    /** The remote's own channel key goes the same way. */
    @Test
    public void aHeldChannelUpKeyPassesAFewChannelsASecond() {
        heldPassesAFewChannelsASecond(KeyEvent.KEYCODE_CHANNEL_UP);
    }

    private static void heldPassesAFewChannelsASecond(int key) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> channels = Reach.playFullScreen(scenario, 30);
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                assertEquals(0, (int) (Integer) Reach.field(pane, "playIndex"));
                // One second of holding the key: the press, then a repeat every 50 ms.
                long down = SystemClock.uptimeMillis();
                for (int repeat = 0; repeat < 20; repeat++) {
                    a.dispatchKeyEvent(new KeyEvent(down, down + repeat * 50L, KeyEvent.ACTION_DOWN, key, repeat));
                }
                a.dispatchKeyEvent(new KeyEvent(down, down + 1000, KeyEvent.ACTION_UP, key, 0));
                int at = (Integer) Reach.field(pane, "playIndex");
                assertEquals("channels passed in a second (the press, then one every 300 ms)", 4, at);
                assertEquals(channels.get(4).key(), ((Channel) Reach.field(pane, "channel")).key());
                // Pressed again and again, every press counts.
                for (int press = 0; press < 3; press++) {
                    long t = down + 1100 + press * 60L;
                    a.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0));
                    a.dispatchKeyEvent(new KeyEvent(t, t + 20, KeyEvent.ACTION_UP, key, 0));
                }
                assertEquals(7, (int) (Integer) Reach.field(pane, "playIndex"));
            });
            Reach.exitFullScreen(scenario);
        }
    }

    /**
     * With Sound in the preview off, the silent preview still asked other apps to stop their music. It asks only
     * while it can be heard: in full screen, or with that setting on.
     */
    @Test
    public void aPaneAsksForTheSoundOnlyWhileItIsHeard() {
        Reach.prefs("worldtv").edit().putString("set_previewSound", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> channels = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 1));
            scenario.onActivity(a -> Reach.call(a, "play", channels, 0, false)); // in the preview
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                assertFalse((Boolean) Reach.field(a, "fullscreen"));
                assertFalse("a preview that isn't heard has the sound", (Boolean) Reach.field(pane, "audible"));
                assertEquals(0f, ((ExoPlayer) Reach.field(pane, "player")).getVolume(), 0);
                Reach.call(a, "enterFullscreen");
                assertTrue("full screen is heard", (Boolean) Reach.field(pane, "audible"));
                assertEquals(1f, ((ExoPlayer) Reach.field(pane, "player")).getVolume(), 0);
                Reach.call(a, "exitFullscreen");
                assertFalse("back in the silent preview", (Boolean) Reach.field(pane, "audible"));
                Reach.call(pane, "halt", new Object[]{null});
            });
        }
    }

    /**
     * Clear stats also forgets which streams failed: with those hidden, the list on screen went on leaving them out
     * until it was opened again.
     */
    @Test
    public void clearingStatsShowsAgainWhatWasHiddenForFailing() {
        Reach.prefs("worldtv").edit().putString("set_hideFailed", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
            assertTrue("no channels listed", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty()));
            Channel[] one = new Channel[1];
            scenario.onActivity(a -> {
                for (Channel c : Reach.shown(a)) if (one[0] == null && c.sources.size() == 1) one[0] = c;
                Stats stats = (Stats) Reach.field(a, "stats");
                stats.tried(one[0]);
                stats.failed(one[0]);
                Reach.call(a, "showListsAnew");
                assertFalse("a channel that failed is still listed", listed(a, one[0]));
                Reach.call(a, "clearStats");
                assertTrue("it is back only once the list is opened again", listed(a, one[0]));
            });
        }
    }

    /** What played on through Clear stats gained time again, but was never counted as watched. */
    @Test
    public void whatPlaysOnAfterClearStatsIsWatchedAgain() throws java.io.IOException {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // From nothing: a run before this one may have left its count.
            scenario.onActivity(a -> Reach.call(a, "clearStats"));
            Reach.playFullScreen(scenario, java.util.Collections.singletonList(PanePlayers.channel(server, "audit-wiring-live", "Plays on", "live.m3u8")));
            assertTrue("nothing played for ten seconds", Reach.waitFor(scenario, a -> timesWatched(a) == 1, 120_000));
            scenario.onActivity(a -> {
                Reach.call(a, "clearStats");
                assertEquals("cleared", 0, timesWatched(a));
            });
            assertTrue("what plays on isn't counted as watched", Reach.waitFor(scenario, a -> timesWatched(a) == 1, 60_000));
            Reach.exitFullScreen(scenario);
        } finally {
            workers.shutdownNow();
        }
    }

    /** How many times the channel playing now was watched, up to this moment. */
    private static int timesWatched(MainActivity a) {
        Reach.call(a, "recordPlayTime");
        return ((Stats) Reach.field(a, "stats")).timesWatched((Channel) Reach.field(Reach.call(a, "active"), "channel"));
    }

    /**
     * The website's rows for failed streams and recent searches went stale: it is told when the first stream fails
     * and when one more search is kept, and not of every failure or of a search that was kept already.
     */
    @Test
    public void theWebsiteIsToldOfTheFirstFailureAndOfEachNewSearch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.waitForUpdateCheck(scenario); // its row is in the settings too
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                BackupServer.Revisions told = ((BackupServer.Site) Reach.field(a, "site")).revisions();
                List<Channel> several = Reach.channels(a, c -> c.sources.size() > 1, 2);
                stats.forgetFailing();
                Reach.prefs("worldtv_state").edit().remove("recentSearchesTv").commit();
                told.clearable((Integer) Reach.call(a, "recentSearchCount"), false); // what the page has
                long before = told.settings();

                Reach.call(a, "noteStreamFailed", several.get(0), 0);
                assertEquals("the first failure", before + 1, told.settings());
                Reach.call(a, "noteStreamFailed", several.get(1), 0);
                assertEquals("another one", before + 1, told.settings());

                Reach.call(a, "rememberSearch", "news", false);
                assertEquals("a search kept", before + 2, told.settings());
                Reach.call(a, "rememberSearch", "sport", false);
                assertEquals("a second one", before + 3, told.settings());
                Reach.call(a, "rememberSearch", "news", false);
                assertEquals("one kept already", before + 3, told.settings());
            });
        }
    }

    /** A recent search removed: only its drop-down can have changed, but the list was made again and lost its place (audit of 2026-12-29). */
    @Test
    public void aRecentSearchRemovedLeavesTheListWhereItIs() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.prefs("worldtv_state").edit().remove("recentSearchesTv").commit();
                Reach.call(a, "openBrowse", false);
                Reach.call(a, "rememberSearch", "news", false);
                Reach.call(a, "refreshRecentSearches", false);
                assertTrue("no drop-down for it", Reach.chipTags((android.view.ViewGroup) Reach.field(a, "browseCountryRow")).contains("recent"));
                Reach.channelList(a).setSelection(60);
            });
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                List<Channel> before = Reach.shown(a);
                assertEquals(60, Reach.channelList(a).getSelectedItemPosition());
                Reach.prefs("worldtv_state").edit().remove("recentSearchesTv").commit();
                Reach.call(a, "refreshRecentSearches", false);
                assertFalse("the drop-down is still there", Reach.chipTags((android.view.ViewGroup) Reach.field(a, "browseCountryRow")).contains("recent"));
                assertEquals("the list went to another place", 60, Reach.channelList(a).getSelectedItemPosition());
                assertTrue("the list was made again", before == Reach.shown(a));
            });
        }
    }

    private static boolean listed(MainActivity a, Channel c) {
        for (Channel x : Reach.shown(a)) if (x.key().equals(c.key())) return true;
        return false;
    }

    /**
     * The catalog is saved in A to Z order with the menu language that order is for, so the next start needn't
     * look through all of it (which doubled the time until the channels were there on a TV stick).
     */
    @Test
    public void theSavedCatalogSaysWhichLanguageItIsInOrderFor() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            java.io.File saved = new java.io.File(Reach.<java.io.File>read(scenario, a -> a.getFilesDir()), "catalog.bin");
            assertTrue("no catalog saved", Reach.waitUntil(() -> saved.length() > 0, 60_000));
            TvRepository.Catalog catalog = TvRepository.read(saved, null);
            assertEquals(I18n.sortLanguage(), catalog.sortedIn);
            assertTrue("hardly a catalog: " + catalog.all.size(), catalog.all.size() > 1000);
            List<Channel> inOrder = new java.util.ArrayList<>(catalog.all);
            java.util.Collections.reverse(inOrder);
            I18n.sortByName(inOrder);
            for (int i = 0; i < inOrder.size(); i++) {
                assertEquals("row " + i, 0, I18n.compareNames(inOrder.get(i), catalog.all.get(i)));
            }
        }
    }

    /**
     * What every channel is sorted by is made right after the list is there, off the screen's thread: the first
     * list of all channels (Search & browse with no country) made them on the screen's thread and held it up.
     */
    @Test
    public void everyChannelsSortKeyIsMadeOnceTheListIsThere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> all = Reach.read(scenario, a -> ((TvRepository) Reach.field(a, "tv")).data().all);
            assertTrue("hardly a catalog: " + all.size(), all.size() > 1000);
            assertTrue("the sort keys weren't made ahead", Reach.waitUntil(() -> I18n.sortKeysMade(all), 30_000));
        }
    }

    /**
     * Making the sort keys of a whole catalog took a regex matcher for every name: each holds memory outside the
     * Java heap until the next garbage collection, some 9 MB in all at every start.
     */
    @Test
    public void makingAWholeCatalogsSortKeysTakesNoMemoryOutsideTheHeap() {
        List<Channel> catalog = new java.util.ArrayList<>();
        for (int i = 0; i < 20_000; i++) catalog.add(new Channel(false, "keys" + i, "★ Channel " + i));
        Runtime.getRuntime().gc();
        long before = android.os.Debug.getNativeHeapAllocatedSize();
        I18n.sortKeysAhead(catalog);
        long grown = android.os.Debug.getNativeHeapAllocatedSize() - before;
        assertTrue("their keys weren't made", I18n.sortKeysMade(catalog));
        assertTrue("it took " + grown / 1024 + " KB outside the heap", grown < 1024 * 1024);
    }

    /**
     * The sleep timer ran on while WorldTV was off screen; ending there it left WorldTV paused (and ended
     * multi-view) for whoever opened it again.
     */
    @Test
    public void aSleepTimerThatEndsWhileWorldTvIsAwayLeavesItAsItWas() {
        Reach.previewPlaysOnReturn();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario); // something plays: else the timer has nothing to pause (StartPreviewDeviceTest)
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, c -> true, 1), 0, false));
            scenario.onActivity(a -> {
                assertFalse((Boolean) Reach.field(a, "paused"));
                // Long enough from now for a slow TV to be off screen by then.
                Reach.set(a, "sleepEndAt", SystemClock.elapsedRealtime() + 5000);
                ((Handler) Reach.field(a, "ui")).postDelayed((Runnable) Reach.field(a, "sleepTick"), 5100);
            });
            scenario.moveToState(Lifecycle.State.CREATED); // off screen
            assertTrue("it ended before WorldTV was off screen: the test was too slow",
                    Reach.read(scenario, a -> (Long) Reach.field(a, "sleepEndAt") > SystemClock.elapsedRealtime()));
            SystemClock.sleep(7000);
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                assertFalse("paused by a timer that ended while it was away", (Boolean) Reach.field(a, "paused"));
                assertEquals("the timer is over", 0L, (long) (Long) Reach.field(a, "sleepEndAt"));
            });

            // One that hasn't run out goes on counting, and ends as it always did.
            scenario.onActivity(a -> {
                Reach.set(a, "sleepEndAt", SystemClock.elapsedRealtime() + 4000);
                ((Handler) Reach.field(a, "ui")).post((Runnable) Reach.field(a, "sleepTick"));
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            SystemClock.sleep(1000);
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertTrue("still set after coming back", Reach.read(scenario, a -> (Long) Reach.field(a, "sleepEndAt") > 0));
            assertTrue("it never ended", Reach.waitFor(scenario, a -> (Boolean) Reach.field(a, "paused"), 10_000));
            scenario.onActivity(a -> {
                assertEquals(0L, (long) (Long) Reach.field(a, "sleepEndAt"));
                Reach.set(a, "paused", false);
                Reach.call(Reach.call(a, "active"), "status", new Object[]{null});
            });
        }
    }
}
