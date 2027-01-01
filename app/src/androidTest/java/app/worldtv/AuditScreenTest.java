package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.pm.PackageInstaller;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;

/** What the code audit of 2026-12-19 found on the screens, on a device with real channels and stations, or a stored stream where any will do. */
@RunWith(AndroidJUnit4.class)
public class AuditScreenTest {
    private Runnable putBack;

    @Before
    public void startOnTheMenu() {
        Runnable played = Reach.keepPlays(), set = Reach.keep(Reach.prefs("worldtv"), "set_hideFailed", "set_startMode", "set_autoUpdates", "set_broadcastLang"),
                browse = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory");
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack = () -> {
            played.run();
            set.run();
            browse.run();
            Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit();
        };
        // Not now: its answer would change rows and pop-ups these tests look at.
        Reach.prefs("worldtv").edit().putString("set_autoUpdates", "off").putBoolean("radioMode", false).commit();
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        putBack.run();
    }

    private static Object[] panes(MainActivity a) {
        return (Object[]) Reach.field(a, "panes");
    }

    private static Object active(MainActivity a) {
        return Reach.call(a, "active");
    }

    private static boolean shows(MainActivity a, String overlay) {
        return ((View) Reach.field(a, overlay)).getVisibility() == View.VISIBLE;
    }

    /** The first real channels with at least this many different streams, none geo-blocked. */
    private static List<Channel> withStreams(MainActivity a, int streams, int n) {
        return Reach.channels(a, c -> c.streams(-1).size() >= streams && Reach.unblocked(c)
                && c.sources.stream().map(s -> s.url).distinct().count() == c.sources.size(), n);
    }

    // ------------------------------------------------------------------ the options pop-up

    /** After CH+ the options still had the last channel's rows: its streams and groups, for the new channel. */
    @Test
    public void theOptionsCloseWithWhatWasOpenedFromThemWhenTheChannelChanges() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            scenario.onActivity(a -> {
                Reach.call(a, "showQuickMenu");
                assertTrue(shows(a, "quickMenuOverlay"));
                Reach.call(a, "showGroupsOf", two.get(0), -1, a.getCurrentFocus(), null);
                assertTrue(shows(a, "listPickerOverlay"));
            });
            Reach.press(KeyEvent.KEYCODE_CHANNEL_UP);
            scenario.onActivity(a -> {
                assertEquals("CH+ didn't change the channel", two.get(1).key(), ((Channel) Reach.call(a, "current")).key());
                assertFalse("the last channel's groups are still there", shows(a, "listPickerOverlay"));
                assertFalse("the last channel's options are still there", shows(a, "quickMenuOverlay"));
                assertSame("the keys go to full screen again", Reach.field(a, "playerFocus"), a.getCurrentFocus());
            });
        }
    }

    /** A backup stream starting filled the options again under the groups opened from them, and took the highlight there. */
    @Test
    public void aBackupStreamLeavesTheHighlightInTheListOpenedFromTheOptions() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> several = Reach.playFullScreen(scenario, Reach.read(scenario, a -> withStreams(a, 3, 1)));
            scenario.onActivity(a -> {
                Reach.call(a, "showQuickMenu");
                Reach.call(a, "showGroupsOf", several.get(0), 0, a.getCurrentFocus(), null);
                View list = (View) Reach.field(a, "listPickerList");
                assertTrue(list.hasFocus());
                int stream = (int) Reach.field(active(a), "sourceIndex");
                Reach.call(active(a), "failover");
                assertNotEquals("no backup stream started", stream, Reach.field(active(a), "sourceIndex"));
                assertTrue("the highlight left the list for " + a.getCurrentFocus(), list.hasFocus());
                assertTrue(shows(a, "listPickerOverlay"));
                // Closed, the options say which stream plays now.
                Reach.call(a, "hideListPicker");
                String now = (String) Reach.call(a, "streamSourceLabel");
                ViewGroup rows = (ViewGroup) Reach.field(a, "quickMenuRows");
                java.util.ArrayList<View> texts = new java.util.ArrayList<>();
                rows.findViewsWithText(texts, now, View.FIND_VIEWS_WITH_TEXT);
                assertFalse("the options don't say " + now, texts.isEmpty());
                assertTrue("the highlight is lost", rows.hasFocus());
            });
        }
    }

    // ------------------------------------------------------------------ multi-view

    /** Back from multi-view the preview named the channel that was heard when multi-view opened. */
    @Test
    public void thePreviewNamesTheStreamHeardAfterMovingBetweenPanes() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            scenario.onActivity(a -> {
                Reach.call(a, "addMultiViewStream", two, 1);
                assertEquals(2, Reach.field(a, "splitCount"));
                Object was = active(a);
                Reach.call(a, "moveSplitFocus", was == panes(a)[0] ? 1 : 3); // the first press can only show the outline
                if (active(a) == was) Reach.call(a, "moveSplitFocus", was == panes(a)[0] ? 1 : 3);
                assertNotEquals("the sound didn't move", was, active(a));
                Reach.call(a, "exitFullscreen");
                assertEquals(((Channel) Reach.call(a, "current")).name, ((TextView) Reach.field(a, "nowName")).getText().toString());
                Reach.call(a, "exitSplitScreen", true);
            });
        }
    }

    /** Owner (2026-12-19): the same stream never plays in two panes, but different streams of one channel can. */
    @Test
    public void oneChannelsStreamsPlaySideBySideButNeverTheSameStreamTwice() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = Reach.read(scenario, a -> withStreams(a, 4, 1)).get(0);
            Channel other = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 1)).get(0);
            int first = c.streams(-1).get(0), third = c.streams(-1).get(2);
            Reach.playFullScreen(scenario, Collections.singletonList(c.withStream(c.sources.get(first).url)));
            scenario.onActivity(a -> {
                // A row tied to the stream on screen is refused; one tied to another of its streams isn't.
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c.withStream(c.sources.get(first).url)), 0);
                assertEquals("the same stream was added", 1, Reach.field(a, "splitCount"));
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c.withStream(c.sources.get(third).url)), 0);
                assertEquals("another stream of the channel was refused", 2, Reach.field(a, "splitCount"));
                assertEquals(third, Reach.field(panes(a)[1], "sourceIndex"));
                // The channel itself, with no stream chosen: one that isn't on screen.
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c), 0);
                assertEquals(3, Reach.field(a, "splitCount"));
                int added = (int) Reach.field(panes(a)[2], "sourceIndex");
                assertTrue("stream " + added + " plays twice", added != first && added != third);
                Reach.call(a, "addMultiViewStream", Collections.singletonList(other), 0);
                assertEquals(4, Reach.field(a, "splitCount"));
            });
            // Change channel for the first pane: not what another pane plays, but its own channel and those with more streams.
            scenario.onActivity(a -> {
                Reach.set(a, "splitActive", 0);
                Reach.call(a, "showSplitPicker", false);
                List<?> offered = (List<?>) Reach.field(a, "splitPickerChannels");
                assertTrue("the pop-up is empty", offered.size() > 100);
                assertFalse("Change channel offers the stream another pane plays", offered.contains(other));
                // What it would choose is looked at again: a pane can go on to another channel while the pop-up is open.
                Object taken = Reach.call(a, "playingToExclude", true);
                assertEquals("the other panes' streams, not its own", 3, ((java.util.Set<?>) taken).size());
                Reach.call(a, "hideSplitPicker");
            });
            // Asked which stream, only the free ones are offered, with the numbers they always have.
            scenario.onActivity(a -> {
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "chooseStream", c, Reach.field(a, "splitPickerList"), (Runnable) () -> { });
                int offered = c.streams(-1).size() - 2; // the other two panes with a stream of it
                assertTrue(offered > 1);
                List<?> rows = (List<?>) Reach.field(a, "listPickerItems");
                assertEquals(offered, rows.size());
                for (Object row : rows) {
                    int stream = Integer.parseInt(((String[]) row)[0]);
                    assertTrue("stream " + stream + " is in another pane", stream != third && stream != (int) Reach.field(panes(a)[2], "sourceIndex"));
                    assertTrue(((String[]) row)[1].startsWith(c.streams(-1).indexOf(stream) + 1 + Channel.KINDS));
                }
                Reach.call(a, "hideListPicker");
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitSplitScreen", true);
            });
        }
    }

    /** Closed and opened again, each pane plays the stream it had, also when several have one of the same channel. */
    @Test
    public void multiViewComesBackWithEachPanesOwnStream() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = Reach.read(scenario, a -> withStreams(a, 4, 1)).get(0);
            Reach.playFullScreen(scenario, Collections.singletonList(c));
            scenario.onActivity(a -> {
                Reach.call(active(a), "switchTo", 1);
                // A group's row, on a backup of the stream it is tied to.
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c.withStream(c.sources.get(2).url)), 0);
                Reach.call(panes(a)[1], "switchTo", 3);
            });
            scenario.recreate();
            assertTrue("multi-view didn't come back", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2, 60_000));
            scenario.onActivity(a -> {
                assertEquals("the first pane", 1, Reach.field(panes(a)[0], "sourceIndex"));
                assertEquals("the second pane", 3, Reach.field(panes(a)[1], "sourceIndex"));
                assertEquals("the backup was noted as the stream chosen", c.sources.get(2).url,
                        ((java.util.Map<?, ?>) Reach.call(a, "streamChoices")).get(c.key()));
                Reach.call(a, "exitSplitScreen", true);
            });
        }
    }

    /** One of a channel's streams breaking in one pane isn't the channel failing: it plays in another. */
    @Test
    public void aChannelThatPlaysInAnotherPaneHasntFailed() {
        Reach.prefs("worldtv").edit().putString("set_hideFailed", "on").commit();
        Runnable stats = Reach.keep(Reach.statsPrefs(), Stores.STATS);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = Reach.read(scenario, a -> Reach.channels(a, x -> x.sources.size() == 2 && x.streams(-1).size() == 2
                    && Reach.unblocked(x) && !x.sources.get(0).url.equals(x.sources.get(1).url), 1)).get(0);
            Reach.playFullScreen(scenario, Collections.singletonList(c));
            scenario.onActivity(a -> {
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c), 0);
                assertEquals(2, Reach.field(a, "splitCount"));
                Reach.call(panes(a)[1], "failover");
                assertTrue("it has no other stream to go on with", (boolean) Reach.field(panes(a)[1], "failed"));
                assertFalse("the channel was marked as not working", ((Stats) Reach.field(a, "stats")).recentlyFailed(c));
                Reach.call(a, "exitSplitScreen", true);
                ((Stats) Reach.field(a, "stats")).worked(c, 1);
            });
        } finally {
            stats.run();
        }
    }

    /** CH+ and CH- with nothing else in the pane's list leave what plays alone, also when the channel has a stream no pane plays. */
    @Test
    public void channelUpWithNothingElseToGoToLeavesTheStreamAlone() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = Reach.read(scenario, a -> withStreams(a, 3, 1)).get(0);
            Reach.playFullScreen(scenario, Collections.singletonList(c));
            scenario.onActivity(a -> {
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c), 0);
                assertEquals(2, Reach.field(a, "splitCount"));
                Object pane = panes(a)[0];
                Object item = ((androidx.media3.common.Player) Reach.field(pane, "player")).getCurrentMediaItem();
                assertNotNull(item);
                for (int delta : new int[]{1, -1}) {
                    Reach.call(pane, "zap", delta);
                    assertSame("the stream was started again", item, ((androidx.media3.common.Player) Reach.field(pane, "player")).getCurrentMediaItem());
                }
                Reach.call(a, "exitSplitScreen", true);
            });
        }
    }

    /** OK on a group's row whose stream failed goes to the pane playing its backup, and leaves multi-view as it is. */
    @Test
    public void okOnAGroupsRowGoesToThePanePlayingItsBackup() throws java.io.IOException {
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups"), stats = Reach.keep(Reach.statsPrefs(), Stores.STATS);
        Runnable open = Reach.keep(Reach.prefs("worldtv_state"), "group");
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = Reach.read(scenario, a -> withStreams(a, 3, 1)).get(0), other = PanePlayers.channel(server, "audit-other", "Plays beside it", "live.m3u8");
            Reach.playFullScreen(scenario, Collections.singletonList(other));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000)); // until something does, OK opens nothing
            scenario.onActivity(a -> {
                ((ChannelGroups) Reach.field(a, "channelGroups")).add("Audit", false);
                ((ChannelGroups) Reach.field(a, "channelGroups")).toggle("Audit", c, 0);
                Reach.call(a, "addMultiViewStream", Collections.singletonList(c.withStream(c.sources.get(0).url)), 0);
                assertEquals(2, Reach.field(a, "splitCount"));
                ((Stats) Reach.field(a, "stats")).streamFailed(c, 0, "failed");
                Reach.call(panes(a)[1], "switchTo", 1);
                Reach.set(a, "splitActive", 0);
                Reach.call(a, "exitFullscreen");
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
                Reach.call(a, "chooseGroup", "Audit", false);
                assertEquals(1, Reach.shown(a).size());
                assertEquals("the row isn't tied to the stream that failed", 0, Reach.shown(a).get(0).groupStream());
                Reach.call(a, "onChannelClicked", 0);
                assertEquals("multi-view was closed", 2, Reach.field(a, "splitCount"));
                assertEquals("the sound didn't go to the channel's pane", 1, Reach.field(a, "splitActive"));
                assertEquals("the backup doesn't play on", 1, Reach.field(panes(a)[1], "sourceIndex"));
                assertEquals("the other pane changed", other.key(), ((Channel) Reach.field(panes(a)[0], "channel")).key());
                assertTrue("it didn't open full screen", (boolean) Reach.field(a, "fullscreen"));
                Reach.call(a, "exitSplitScreen", true);
                ((ChannelGroups) Reach.field(a, "channelGroups")).delete("Audit", false);
            });
        } finally {
            workers.shutdownNow();
            groups.run();
            stats.run();
            open.run();
        }
    }

    /** A group's channel without a stream of its own (an older version's) takes the one that is free, not the one in another pane. */
    @Test
    public void addingAGroupsChannelTiesItToTheStreamThatIsFree() {
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = Reach.read(scenario, a -> Reach.channels(a, x -> x.sources.size() == 2 && x.streams(-1).size() == 2
                    && Reach.unblocked(x) && !x.sources.get(0).url.equals(x.sources.get(1).url), 1)).get(0);
            scenario.onActivity(a -> {
                ChannelGroups all = (ChannelGroups) Reach.field(a, "channelGroups");
                all.add("Audit", false);
                all.toggle("Audit", c, -1);
            });
            Reach.playFullScreen(scenario, Collections.singletonList(c));
            scenario.onActivity(a -> {
                int playing = (int) Reach.field(active(a), "sourceIndex");
                Reach.call(a, "showSplitPicker", true);
                Reach.call(a, "selectSplitPickerTab", 1); // Groups
                Reach.call(a, "chooseGroup", "Audit", true);
                List<?> offered = (List<?>) Reach.field(a, "splitPickerChannels");
                assertEquals(1, offered.size());
                android.widget.ListView list = (android.widget.ListView) Reach.field(a, "splitPickerList");
                list.performItemClick(null, 0, 0);
                assertEquals("it wasn't added", 2, Reach.field(a, "splitCount"));
                assertEquals(1 - playing, Reach.field(panes(a)[1], "sourceIndex"));
                assertEquals("the group has the stream of the other pane", 1 - playing,
                        ((ChannelGroups) Reach.field(a, "channelGroups")).list("Audit", false).get(0).groupStream());
                Reach.call(a, "exitSplitScreen", true);
                ((ChannelGroups) Reach.field(a, "channelGroups")).delete("Audit", false);
            });
        } finally {
            groups.run();
        }
    }

    /** Pause did nothing while a stream was reconnecting: it came back and played on. */
    @Test
    public void pauseCountsWhileAStreamReconnects() throws java.io.IOException {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, Collections.singletonList(PanePlayers.channel(server, "audit-screen-live", "Reconnects", "live.m3u8")));
            assertTrue("the channel never played", Reach.waitFor(scenario, a -> {
                Object player = Reach.field(active(a), "player");
                return player != null && ((androidx.media3.common.Player) player).isPlaying();
            }, 60_000));
            scenario.onActivity(a -> {
                Object pane = active(a);
                androidx.media3.exoplayer.ExoPlayer player = (androidx.media3.exoplayer.ExoPlayer) Reach.field(pane, "player");
                player.stop(); // as after an error: it stands still until it is loaded again
                Reach.call(pane, "reloadLater", player, 1500L, (BooleanSupplier) () -> true);
                Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PAUSE);
                assertTrue("Pause did nothing", (boolean) Reach.field(a, "paused"));
            });
            SystemClock.sleep(3000);
            scenario.onActivity(a -> {
                int state = ((androidx.media3.common.Player) Reach.field(active(a), "player")).getPlaybackState();
                assertEquals("it was loaded again in the pause", androidx.media3.common.Player.STATE_IDLE, state);
                Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PLAY);
                assertFalse((boolean) Reach.field(a, "paused"));
            });
        } finally {
            workers.shutdownNow();
        }
    }

    // ------------------------------------------------------------------ lists

    /** Lists shown again (downloaded, failed streams restored) sent the highlight to the top, or out of a radio list. */
    @Test
    public void aListShownAgainKeepsTheHighlightOnItsChannel() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            keepsItsRow(scenario, 200);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> {
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.POPULAR) Reach.call(a, "openGroup", g);
            });
            keepsItsRow(scenario, 60);
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** A list of thousands of stations comes in pages: the highlight waits for its station when that is in a later one. */
    @Test
    public void theHighlightFindsItsStationInALaterPage() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> {
                for (Object g : (List<?>) Reach.field(a, "radioCountries")) if (((Group) g).id.equals("US")) Reach.call(a, "openCountry", g);
            });
            assertTrue("the stations never loaded", Reach.waitFor(scenario, a -> Reach.shown(a).size() > RadioRepository.PAGE + 500
                    && !(boolean) Reach.field(a, "loadingMore"), 120_000));
            // One that comes after the first page: the directory gives them by popularity, the list is A to Z.
            List<Channel> first = new java.util.ArrayList<>();
            RadioRepository radio = Reach.read(scenario, a -> (RadioRepository) Reach.field(a, "radio"));
            radio.makeDue();
            try {
                radio.byCountry("US", page -> {
                    first.addAll(page);
                    return false;
                });
            } catch (java.io.IOException stopped) {
                // after its first page, as asked
            }
            java.util.Set<String> early = new java.util.HashSet<>();
            for (Channel c : first) early.add(c.key());
            int row = Reach.read(scenario, a -> {
                List<Channel> all = Reach.shown(a);
                for (int i = all.size() / 2; i < all.size(); i++) if (!early.contains(all.get(i).key())) return i;
                return -1;
            });
            assertTrue("every station is in the first page", row > 0 && !early.isEmpty());
            keepsItsRow(scenario, row);
            scenario.onActivity(a -> {
                Reach.call(Reach.field(a, "radioBrowse"), "country", (Object) null);
                Reach.call(a, "switchMode", false);
            });
        }
    }

    private static void keepsItsRow(ActivityScenario<MainActivity> scenario, int row) {
        assertTrue("the list never loaded", Reach.waitFor(scenario, a -> Reach.shown(a).size() > row && !(boolean) Reach.field(a, "loadingMore"), 60_000));
        Reach.focusTopChannel(scenario);
        scenario.onActivity(a -> Reach.channelList(a).setSelection(row + ((List<?>) Reach.field(a, "shownCountries")).size()));
        assertTrue(Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus() && selected(a) != null));
        String key = Reach.read(scenario, a -> selected(a).key());
        scenario.onActivity(a -> {
            Reach.call(a, "showListsAnew");
            assertTrue("the list went empty under the highlight", Reach.channelList(a).getCount() > 0);
            assertTrue("the highlight left the list for " + a.getCurrentFocus(), Reach.channelList(a).hasFocus());
        });
        assertTrue("the list never came again", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "loadingMore"), 60_000));
        SystemClock.sleep(500);
        scenario.onActivity(a -> {
            assertTrue("the highlight left the list for " + a.getCurrentFocus(), Reach.channelList(a).hasFocus());
            assertNotNull(selected(a));
            assertEquals("the highlight moved to " + selected(a).name, key, selected(a).key());
        });
    }

    private static Channel selected(MainActivity a) {
        int at = Reach.channelList(a).getSelectedItemPosition() - ((List<?>) Reach.field(a, "shownCountries")).size();
        return at >= 0 && at < Reach.shown(a).size() ? Reach.shown(a).get(at) : null;
    }

    /** Stations arriving late took the highlight out of the left menu, opened meanwhile, so the next OK played one. */
    @Test
    public void whatArrivesLateLeavesTheHighlightInTheMenuOpenedMeanwhile() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> some = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 5));
            scenario.onActivity(a -> {
                Reach.call(a, "setChannels", Collections.emptyList(), "");
                Reach.set(a, "focusChannelsWhenLoaded", true);
                Reach.call(a, "backToMenu");
                assertTrue(Reach.leftMenu(a).hasFocus());
                Reach.call(a, "setChannels", some, "");
                assertTrue("the highlight left the menu for " + a.getCurrentFocus(), Reach.leftMenu(a).hasFocus());
                Reach.call(a, "reopenCurrentGroup");
            });
        }
    }

    /** "Refresh lists now" chosen in Radio, then TV: Radio's menu and stations stayed on screen in TV. */
    @Test
    public void tvHasItsOwnMenuAndListWhileItIsDownloadedAgain() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading")));
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("Radio's menu never came", Reach.waitFor(scenario, a -> Reach.leftMenu(a).getCount() > 0
                    && !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> {
                Reach.call(a, "refreshAllNow");
                assertTrue("it isn't downloaded again", (boolean) Reach.field(a, "tvLoading"));
                Reach.call(a, "switchMode", false);
                tvIsThere(a);
            });
            assertTrue("the download never ended", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading"), 240_000));
            scenario.onActivity(AuditScreenTest::tvIsThere);
        }
    }

    private static void tvIsThere(MainActivity a) {
        boolean guide = false, popular = false;
        for (int i = 0; i < Reach.leftMenu(a).getCount(); i++) {
            int type = ((Group) Reach.leftMenu(a).getItemAtPosition(i)).type;
            guide |= type == Group.GUIDE;
            popular |= type == Group.POPULAR;
        }
        assertTrue("TV's menu has no Guide", guide);
        assertFalse("TV's menu has Radio's Popular worldwide", popular);
        assertNotNull("no list is open", Reach.field(a, "currentGroup"));
        for (Channel c : Reach.shown(a)) assertFalse("a station in TV's list: " + c.name, c.radio);
        assertTrue(Reach.shown(a).size() > 100);
    }

    // ------------------------------------------------------------------ the globe

    /** The globe kept the countries and counts from before its lists were shown again; its ✕ also opened lists without filters anew. */
    @Test
    @SuppressWarnings("unchecked")
    public void theGlobeFollowsTheListsAndItsCrossLeavesRecentAlone() {
        Reach.prefs("worldtv").edit().putString("set_hideFailed", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.RECENT) Reach.call(a, "openGroup", g);
                Reach.call(a, "showGlobe");
            });
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> shows(a, "globeOverlay"), 60_000));
            scenario.onActivity(a -> {
                Map<String, Group> lit = (Map<String, Group>) Reach.field(a, "globeLit");
                List<Channel> recent = Reach.shown(a);
                Reach.call(a, "clearGlobeFilters");
                assertSame("✕ on the globe made Recent anew", recent, Reach.shown(a));
                // A country with a single channel, which stops working.
                Channel only = Reach.channels(a, c -> {
                    Group g = lit.get(Util.isoCode(c.country == null ? "" : c.country));
                    return g != null && g.count == 1 && !((Stats) Reach.field(a, "stats")).recentlyFailed(c);
                }, 1).get(0);
                String code = Util.isoCode(only.country);
                ((Stats) Reach.field(a, "stats")).failed(only);
                Reach.call(a, "showListsAnew");
                Group now = ((Map<String, Group>) Reach.field(a, "globeLit")).get(code);
                assertTrue(code + " is still lit, with nothing to show", now == null || now.count == 0);
                ((Stats) Reach.field(a, "stats")).worked(only, 0);
            });
        }
    }

    /** A globe asked for while the map still loaded opened over what was chosen in the menu since. */
    @Test
    public void aGlobeStillLoadingDoesntOpenOverWhatIsChosenNext() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.set(a, "globeNext", (Runnable) () -> { });
                Reach.call(a, "openSearch", false);
                assertSame("the globe still opens", Reach.field(a, "GLOBE_PRELOAD"), Reach.field(a, "globeNext"));
            });
        }
    }

    // ------------------------------------------------------------------ starting again, the clock, updates

    /** With Start in TV, changing the language in Radio (or a restore, or a sync) came back in TV, with nothing playing. */
    @Test
    public void aScreenBuiltAnewStaysInItsModeWhateverStartInSays() {
        Reach.previewPlaysOnReturn(); // the screen is built anew while it still starts, which plays nothing with that off
        Reach.prefs("worldtv").edit().putString("set_startMode", "tv").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue(Reach.read(scenario, a -> (boolean) Reach.field(a, "radioMode")));
            Channel kiis = new Channel(true, "kiis-fm", "102.7 KIIS FM Los Angeles");
            kiis.sources.add(new Channel.Source("https://stream.revma.ihrhls.com/zc185", null, null, null, null, false));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Collections.singletonList(kiis), 0, false);
            });
            scenario.recreate();
            assertTrue("the station in the preview didn't come back", Reach.waitFor(scenario, a -> Reach.call(a, "current") != null
                    && ((Channel) Reach.call(a, "current")).key().equals(kiis.key())));
            assertTrue("it went back to TV", Reach.read(scenario, a -> (boolean) Reach.field(a, "radioMode")));
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
        }
        // Started again for real, it opens in TV, as Start in says.
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertFalse("Start in TV opened in Radio", Reach.read(scenario, a -> (boolean) Reach.field(a, "radioMode")));
        }
    }

    /** The Guide, the radio clock and the prime time choices kept the clock WorldTV started with. */
    @Test
    public void timesFollowTheTvsClockSettings() {
        TimeZone zone = TimeZone.getDefault();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            long noon = 1_750_000_000_000L; // 2025-06-15 15:06:40 UTC
            GuideTimeline header = Reach.read(scenario, a -> {
                GuideTimeline t = new GuideTimeline(a, true, (java.text.DateFormat) Reach.field(a, "guideClock"));
                t.times(noon, noon - 1, noon);
                t.layout(0, 0, 800, 60);
                return t;
            });
            String[] before = Reach.read(scenario, a -> labels(header));
            String clock = Reach.read(scenario, a -> (String) Reach.call(a, "clock", noon));
            assertEquals("the header and the Guide write the same times", clock, before[0]);
            scenario.moveToState(Lifecycle.State.CREATED);
            TimeZone.setDefault(TimeZone.getTimeZone(zone.getOffset(noon) == 9 * 3_600_000 ? "UTC" : "Asia/Tokyo"));
            scenario.moveToState(Lifecycle.State.RESUMED);
            String after = Reach.read(scenario, a -> (String) Reach.call(a, "clock", noon));
            assertNotEquals("the Guide still has the old time zone", clock, after);
            assertEquals("its header still has the old times", after, Reach.read(scenario, a -> labels(header))[0]);
        } finally {
            TimeZone.setDefault(zone);
        }
    }

    /** The header's times as it draws them. */
    private static String[] labels(GuideTimeline header) {
        header.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(800, 60, android.graphics.Bitmap.Config.ARGB_8888)));
        return (String[]) Reach.field(Reach.field(header, "times"), "labels");
    }

    /** An update offered from the website over the globe didn't hear the remote: the keys went to the globe under it. */
    @Test
    public void theUpdatePopupHasTheKeysOverThePageUnderIt() throws Exception {
        UpdateRelease release = Reach.release("99.0.0", "");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> shows(a, "globeOverlay"), 60_000));
            scenario.onActivity(a -> {
                Reach.set(a, "updateRelease", release);
                Reach.call(a, "showUpdatePopup");
                View popup = (View) Reach.field(a, "updatePopup");
                ViewGroup root = (ViewGroup) popup.getParent();
                assertTrue("the globe is over it", root.indexOfChild(popup) > root.indexOfChild((View) Reach.field(a, "globeOverlay")));
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ didn't go to Later", Reach.read(scenario, a -> ((View) Reach.field(a, "updateLaterButton")).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_BACK);
            scenario.onActivity(a -> {
                assertFalse("BACK didn't close it", shows(a, "updatePopup"));
                assertTrue("BACK closed the globe too", shows(a, "globeOverlay"));
                Reach.set(a, "updateRelease", null);
            });
        }
    }

    /** Before Android 13 any app could pass for Android's installer, and have WorldTV open a screen of its choice. */
    @Test
    public void onlyWorldTvItselfCanSayHowAnUpdateWent() throws Exception {
        String app = InstrumentationRegistry.getInstrumentation().getTargetContext().getPackageName();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            int failed = Reach.read(scenario, a -> (int) Reach.field(a, "UPDATE_INSTALL_FAILED"));
            int was = Reach.read(scenario, a -> (int) Reach.field(a, "updateState"));
            // From the shell, which is another app to WorldTV.
            android.os.ParcelFileDescriptor out = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(
                    "am broadcast -a app.worldtv.INSTALL_STATUS -p " + app + " --ei android.content.pm.extra.STATUS 1");
            try (java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(out)) {
                while (in.read() != -1) ; // until it has been sent
            }
            SystemClock.sleep(1500);
            assertEquals("another app was believed", was, (int) Reach.read(scenario, a -> (int) Reach.field(a, "updateState")));
            // WorldTV's own, which is whose name Android answers in, still arrives.
            Reach.installEnded(PackageInstaller.STATUS_FAILURE);
            assertTrue("the installer's answer no longer arrives", Reach.waitFor(scenario, a -> (int) Reach.field(a, "updateState") == failed, 10_000));
            scenario.onActivity(a -> Reach.set(a, "updateState", was));
        }
    }

    /** Closing a list of choices in Settings with nothing changed made the website load the settings again. */
    @Test
    public void choosingTheSameAgainInSettingsIsNoNewsForTheWebsite() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            SystemClock.sleep(1000);
            scenario.onActivity(a -> {
                BackupServer.Revisions r = (BackupServer.Revisions) Reach.field(Reach.field(a, "site"), "revisions");
                long before = r.settings();
                List<String[]> items = Arrays.asList(new String[]{"a", "A", "A"}, new String[]{"b", "B", "B"});
                Reach.call(a, "showListPicker", "", items, 0, "a", (java.util.function.Consumer<String>) v -> { }, a.getCurrentFocus());
                android.widget.ListView list = (android.widget.ListView) Reach.field(a, "listPickerList");
                list.performItemClick(null, 0, 0);
                assertFalse(shows(a, "listPickerOverlay"));
                assertEquals(before, r.settings());
            });
        }
    }
}
