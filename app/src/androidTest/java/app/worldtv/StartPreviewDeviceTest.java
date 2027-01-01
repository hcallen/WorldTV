package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/** General → Play the preview at start (owner, 2026-12-29: "turn off/on the playing preview for start"). */
@RunWith(AndroidJUnit4.class)
public class StartPreviewDeviceTest {
    private Runnable putBack;
    private String left;

    @Before
    public void keep() {
        Runnable played = Reach.keepPlays(), set = Reach.keep(Reach.prefs("worldtv"), "set_startMode", "set_startPreview");
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack = () -> {
            played.run();
            set.run();
            Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit();
        };
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putBoolean("radioMode", false).remove("set_startMode").remove("set_startPreview").commit();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Plays a channel in the preview or in full screen, and leaves WorldTV with it playing. */
    private void leavePlaying(boolean full) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> {
                Channel c = Reach.channels(a, x -> true, 1).get(0);
                left = c.key();
                Reach.call(a, "play", Collections.singletonList(c), 0, full);
            });
        }
    }

    /** Starts WorldTV anew with these settings. @return the key of the channel it plays, or null; checks how it shows it */
    private String startsWith(String preview, String startIn, boolean full) {
        Reach.prefs("worldtv").edit().putString("set_startPreview", preview).putString("set_startMode", startIn).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            return Reach.read(scenario, a -> {
                assertEquals("full screen", full, (boolean) Reach.field(a, "fullscreen"));
                Channel c = (Channel) Reach.call(a, "current");
                return c == null ? null : c.key();
            });
        }
    }

    @Test
    public void offNothingPlaysInThePreviewAtStart() {
        leavePlaying(false);
        assertNull("where it was left", startsWith("off", "left", false));
        leavePlaying(false);
        assertNull("in TV", startsWith("off", "tv", false));
        leavePlaying(false);
        assertNull("in TV's groups", startsWith("off", "tvGroups", false));
    }

    /** Off until it is turned on (owner, 2026-12-31: "set the default to off"), and Settings says so. */
    @Test
    public void offIsTheDefault() {
        leavePlaying(false);
        assertNull("something plays", startsWith(null, "left", false));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            String says = Keys.settingValue(scenario, Keys.toSetting(scenario, "Play the preview at start"));
            assertEquals("Off", says);
        }
    }

    @Test
    public void onTheLastChannelPlaysAsBefore() {
        leavePlaying(false);
        assertEquals("where it was left", left, startsWith("on", "left", false));
        leavePlaying(false);
        assertEquals("in TV", left, startsWith("on", "tv", false));
    }

    /** Turned on again after a start that stayed quiet, the last channel plays at the next one (review of 2026-12-29). */
    @Test
    public void onAgainAfterAQuietStartTheLastChannelPlays() {
        leavePlaying(false);
        assertNull(startsWith("off", "left", false));
        assertNull("the quiet start's own note starts nothing", startsWith("off", "left", false));
        assertEquals(left, startsWith("on", "left", false));
    }

    /** A station played last isn't what a start in TV would have played: it doesn't start there later either (review of the same day). */
    @Test
    public void aStationPlayedLastDoesntStartInTvLater() {
        leavePlaying(false);
        Channel station = new Channel(true, "audit-last-station", "Played last");
        station.sources.add(new Channel.Source("http://127.0.0.1:9/none", null, null, null, null, false));
        try {
            Reach.prefs("worldtv_state").edit().putString("last", station.toJsonWithStream().toString()).commit();
        } catch (org.json.JSONException e) {
            throw new AssertionError(e);
        }
        assertNull(startsWith("off", "tv", false));
        assertNull("a radio station on TV's screen", startsWith("on", "left", false));
    }

    /** With nothing playing, the preview asks for what the side lists: it asked for a channel in Radio too. */
    @Test
    public void theEmptyPreviewAsksForAStationInRadio() {
        for (boolean radio : new boolean[]{false, true}) {
            leavePlaying(false);
            Reach.prefs("worldtv").edit().putString("set_startPreview", "off").putString("set_startMode", radio ? "radio" : "tv").commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                Reach.opened(scenario);
                scenario.onActivity(a -> {
                    assertEquals("at the start", radio ? "Select a station" : "Select a channel", asks(a));
                    Reach.call(a, "switchMode", !radio);
                    assertEquals("on the other side", radio ? "Select a channel" : "Select a station", asks(a));
                    Reach.call(a, "switchMode", radio);
                    assertEquals("back again", radio ? "Select a station" : "Select a channel", asks(a));
                });
            }
        }
    }

    /** A TV channel doesn't go on under Radio's lists (owner, 2026-12-31), multi-view's streams neither, nor does it come back with TV. */
    @Test
    public void switchingBetweenTvAndRadioStopsWhatPlays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.channels(a, c -> true, 2).size() == 2));
            scenario.onActivity(a -> {
                java.util.List<Channel> two = Reach.channels(a, c -> true, 2);
                Reach.call(a, "play", two, 0, true);
                Reach.call(a, "addMultiViewStream", two, 1);
                Reach.call(a, "backFromFullscreen");
            });
            assertTrue("two streams never played in the preview", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2
                    && Reach.field(((Object[]) Reach.field(a, "panes"))[1], "player") != null));
            for (boolean radio : new boolean[]{true, false}) {
                scenario.onActivity(a -> {
                    Reach.call(a, "switchMode", radio);
                    assertEquals("multi-view is still there", 1, (int) Reach.field(a, "splitCount"));
                    for (Object pane : (Object[]) Reach.field(a, "panes")) {
                        assertNull("a player is left", Reach.field(pane, "player"));
                        assertNull("a channel is left", Reach.field(pane, "channel"));
                    }
                    Object pane = Reach.call(a, "active");
                    assertEquals("the last picture shows", android.view.View.VISIBLE, ((android.view.View) Reach.field(pane, "cover")).getVisibility());
                    assertEquals(radio ? "Select a station" : "Select a channel", asks(a));
                    assertEquals("Nothing playing", ((android.widget.TextView) Reach.field(a, "nowName")).getText().toString());
                    nothingUnderThePreview(a);
                });
            }
        }
        for (String startIn : new String[]{"left", "tv"}) assertNull("it came back at the next start, in " + startIn, startsWith("on", startIn, false));
    }

    /** "Nothing playing" and no more: every line about a channel, a program or a song has gone. */
    private static void nothingUnderThePreview(MainActivity a) {
        assertEquals("Nothing playing", ((android.widget.TextView) Reach.field(a, "nowName")).getText().toString());
        for (Object line : new Object[]{Reach.field(a, "nowLabel"), Reach.field(Reach.field(a, "nowHead"), "line"), Reach.field(a, "nowRule"), Reach.field(Reach.field(a, "nowLine"), "box"),
                Reach.field(a, "nowProgram"), Reach.field(a, "nowTrack"), Reach.field(a, "nowArtist"), Reach.field(a, "nowWatched")})
            assertEquals(line.toString(), android.view.View.GONE, ((android.view.View) line).getVisibility());
    }

    /** The sleep timer runs out with nothing playing, TV and Radio having changed places: no pause and no message that Play can't end (review of 2026-12-31). */
    @Test
    public void theSleepTimerEndsQuietlyWithNothingPlaying() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.channels(a, c -> true, 1), 0, false);
                Reach.call(a, "switchMode", true);
                Reach.set(a, "sleepEndAt", android.os.SystemClock.elapsedRealtime() - 1);
                int chosen = (int) Reach.field(a, "choices");
                ((Runnable) Reach.field(a, "sleepTick")).run();
                assertTrue("Random's answer would still start something", (int) Reach.field(a, "choices") > chosen);
                assertEquals("the timer goes on", 0L, (long) Reach.field(a, "sleepEndAt"));
                assertEquals("Select a station", asks(a));
                assertEquals("paused, with nothing to play on", false, Reach.field(a, "paused"));
            });
        }
    }

    /**
     * Under the preview it says Loading… until the channel has started, then Now playing (owner, 2026-12-31: "it says something about
     * loading when a channel is attempting to be opened"); paused it isn't loading.
     */
    @Test
    public void theLabelSaysLoadingUntilItPlays() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            Channel c = PanePlayers.channel(server, "label-test", "Label test", "live.m3u8");
            scenario.onActivity(a -> {
                Reach.call(a, "play", Collections.singletonList(c), 0, false);
                assertEquals("Loading…", label(a));
                Reach.call(a, "pause");
                assertEquals("paused", "Now playing", label(a));
                Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                assertEquals("again", "Loading…", label(a));
            });
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            assertEquals("Now playing", Reach.read(scenario, StartPreviewDeviceTest::label));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
        }
    }

    /** What stands over the channel's name, the same under the preview and on its picture in the Guide. */
    private static String label(MainActivity a) {
        android.widget.TextView label = (android.widget.TextView) Reach.field(a, "nowLabel");
        assertEquals("not there", android.view.View.VISIBLE, label.getVisibility());
        assertEquals(label.getText().toString(), ((android.widget.TextView) Reach.field(a, "previewNoteLabel")).getText().toString());
        return label.getText().toString();
    }

    /**
     * What failed doesn't play (owner, 2026-12-31: "it shouldn't have the blue play button on the channel and the now playing pane …
     * should show the default nothing is playing"), whatever is brought up to date meanwhile; tried again it is named again.
     */
    @Test
    public void nothingPlaysOnceTheChannelHasFailed() {
        Channel dead = new Channel(false, "failed-label-test", "Failed");
        dead.country = "US";
        dead.countryName = "United States";
        dead.sources.add(new Channel.Source("http://127.0.0.1:9/x.m3u8", null, null, null, null, false));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> Reach.call(a, "setResults", new java.util.ArrayList<Group>(), new java.util.ArrayList<>(Collections.singletonList(dead)), ""));
            assertTrue("no row", Reach.waitFor(scenario, a -> Reach.channelHolders(a).size() == 1));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, false);
                assertEquals("Loading…", label(a));
                assertEquals("Failed", ((android.widget.TextView) Reach.field(a, "nowName")).getText().toString());
                assertTrue("no circle while it is tried", turns(a));
            });
            assertTrue("it never failed", Reach.waitFor(scenario, a -> (boolean) Reach.field(Reach.call(a, "active"), "failed"), 40_000));
            scenario.onActivity(a -> {
                nothingUnderThePreview(a);
                org.junit.Assert.assertFalse("▶ on a channel that failed", marked(a));
                for (String again : new String[]{"showHead", "showPreviewProgram", "watchedSet", "updateNowPlaying"}) Reach.call(a, again); // a group, the Guide or a setting changed
                nothingUnderThePreview(a);
                assertTrue("the preview no longer says why", asks(a).startsWith("This channel"));
                Reach.call(a, "enterFullscreen");
                Reach.call(a, "exitFullscreen");
                nothingUnderThePreview(a);
                org.junit.Assert.assertFalse("▶ after full screen", marked(a));
                Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                assertEquals("Loading…", label(a));
                assertEquals("Failed", ((android.widget.TextView) Reach.field(a, "nowName")).getText().toString());
                assertTrue("no circle when it is tried again", turns(a));
            });
        }
    }

    /**
     * In multi-view a stream that failed without ever starting isn't said to be loading for good. Full screen is told of while another one
     * plays, and no longer once that failed too or the sleep timer left the failed one alone; then nothing plays and no ▶ stays behind
     * (reviews of 2026-12-31).
     */
    @Test
    public void aFailedStreamOfMultiViewIsntLoading() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        Channel dead = new Channel(false, "failed-multi-test", "Failed");
        dead.sources.add(new Channel.Source("http://127.0.0.1:9/x.m3u8", null, null, null, null, false));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            for (boolean timer : new boolean[]{true, false}) {
                try (java.net.ServerSocket server = PanePlayers.serveLive(workers)) {
                    java.util.List<Channel> two = new java.util.ArrayList<>();
                    two.add(PanePlayers.channel(server, "plays-multi-test-" + timer, "Plays", "live.m3u8"));
                    two.add(dead);
                    scenario.onActivity(a -> Reach.call(a, "setResults", new java.util.ArrayList<Group>(), new java.util.ArrayList<>(two), ""));
                    Reach.focusTopChannel(scenario);
                    scenario.onActivity(a -> {
                        Reach.call(a, "play", two, 0, true);
                        Reach.call(a, "addMultiViewStream", two, 1);
                        assertEquals(2, (int) Reach.field(a, "splitCount"));
                        Reach.set(a, "splitActive", 1);
                        Reach.call(a, "backFromFullscreen");
                        Reach.channelList(a).requestFocus();
                    });
                    assertTrue("it never failed", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen") && (boolean) Reach.field(Reach.call(a, "active"), "failed"), 40_000));
                    assertEquals("a stream that failed", "Now playing", Reach.read(scenario, StartPreviewDeviceTest::label));
                    assertTrue("the other one plays: " + Reach.read(scenario, a -> Reach.words(a, "hintsView")), Reach.waitFor(scenario, StartPreviewDeviceTest::tellsOfFull, 30_000));
                    if (timer) scenario.onActivity(a -> {
                        Reach.set(a, "sleepEndAt", android.os.SystemClock.elapsedRealtime() - 1);
                        ((Runnable) Reach.field(a, "sleepTick")).run();
                        assertEquals(1, (int) Reach.field(a, "splitCount"));
                        nothingUnderThePreview(a);
                        for (Object row : Reach.channelHolders(a).values()) org.junit.Assert.assertFalse("▶ stayed", PlayingMark.on((android.widget.TextView) Reach.field(row, "name")));
                        org.junit.Assert.assertFalse("the key stayed", tellsOfFull(a));
                    });
                    else {
                        server.close();
                        assertTrue("the other never failed", Reach.waitFor(scenario, a -> (boolean) Reach.field(((Object[]) Reach.field(a, "panes"))[0], "failed"), 90_000));
                        scenario.onActivity(a -> org.junit.Assert.assertFalse("the key stayed with nothing left that plays", tellsOfFull(a)));
                    }
                }
            }
        } finally {
            workers.shutdownNow();
        }
    }

    private static boolean tellsOfFull(MainActivity a) {
        return Reach.words(a, "hintsView").contains("Show preview in full screen");
    }

    private static boolean marked(MainActivity a) {
        return PlayingMark.on((android.widget.TextView) Reach.field(Reach.channelHolders(a).values().iterator().next(), "name"));
    }

    private static boolean turns(MainActivity a) {
        return PlayingMark.turns((android.widget.TextView) Reach.field(Reach.channelHolders(a).values().iterator().next(), "name"));
    }

    private static String asks(MainActivity a) {
        return ((android.widget.TextView) Reach.field(Reach.call(a, "active"), "status")).getText().toString();
    }

    /** Built anew after a quiet start, the screen stays quiet: nothing played before either. */
    @Test
    public void offAQuietStartStaysQuietWhenTheScreenIsBuiltAnew() {
        leavePlaying(false);
        Reach.prefs("worldtv").edit().putString("set_startPreview", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertNull(Reach.read(scenario, a -> Reach.call(a, "current")));
            scenario.recreate();
            Reach.opened(scenario);
            assertNull("it plays", Reach.read(scenario, a -> Reach.call(a, "current")));
        }
    }

    @Test
    public void offFullScreenStillComesBack() {
        leavePlaying(true);
        assertEquals(left, startsWith("off", "left", true));
    }

    /** Leaves WorldTV with a channel playing, in memory as TVs keep it, and comes back. @return whether it is paused then */
    private boolean pausedOnReturn(String preview, boolean full) {
        Reach.prefs("worldtv").edit().putString("set_startPreview", preview).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, x -> true, 1), 0, full));
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            return Reach.read(scenario, a -> {
                assertNotNull("the channel is gone", Reach.call(a, "current"));
                android.widget.TextView says = (android.widget.TextView) Reach.field(Reach.call(a, "active"), "status");
                if (!(boolean) Reach.field(a, "paused")) return false;
                assertEquals("Select a channel", says.getText().toString());
                // Owner (2026-12-30): "using the same font as everyone else": the letters of a channel's name under it.
                android.widget.TextView name = (android.widget.TextView) Reach.field(a, "nowName");
                assertEquals("another size", name.getTextSize(), says.getTextSize(), 0);
                assertEquals("another font", name.getTypeface(), says.getTypeface());
                // Found by the review of 2026-12-31: under "Select a channel" it said "Now playing", and the row kept its ▶.
                nothingUnderThePreview(a);
                assertEquals("its row has the ▶", false, Reach.call(a, "markedPane"));
                Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                assertEquals("Play doesn't carry on", false, (boolean) Reach.field(a, "paused"));
                assertNotNull("nothing is loaded", Reach.field(Reach.call(a, "active"), "player"));
                assertEquals("carried on, it is named again", ((Channel) Reach.call(a, "current")).name, name.getText().toString());
                assertTrue("the text stays over the picture", !says.getText().toString().equals("Select a channel"));
                Reach.call(Reach.call(a, "active"), "status", "Paused");
                assertTrue("other messages are as small as before", says.getTextSize() < name.getTextSize() && !says.getTypeface().isBold());
                return true;
            });
        }
    }

    /** Found by the review of 2026-12-29: a TV keeps WorldTV in memory, and coming back played the preview again. */
    @Test
    public void offComingBackLeavesThePreviewPaused() {
        assertTrue("it plays again", pausedOnReturn("off", false));
        Reach.startOnTheMenu();
        assertEquals("full screen plays on", false, pausedOnReturn("off", true));
        Reach.startOnTheMenu();
        assertEquals("on, it plays again", false, pausedOnReturn("on", false));
    }

    /** Built anew by Android (another language, a restored backup), the screen goes on playing. */
    @Test
    public void offAScreenBuiltAnewGoesOnPlaying() {
        Reach.prefs("worldtv").edit().putString("set_startPreview", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, x -> true, 1), 0, false));
            scenario.recreate();
            Reach.opened(scenario);
            assertNotNull("it stopped", Reach.read(scenario, a -> Reach.call(a, "current")));
        }
    }

    /** Found by the review of 2026-12-29: another menu language then started the preview that coming back had left paused. */
    @Test
    public void offAPausedPreviewStaysSoWhenTheScreenIsBuiltAnew() {
        Reach.prefs("worldtv").edit().putString("set_startPreview", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, x -> true, 1), 0, false));
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            assertTrue("coming back didn't pause it", Reach.read(scenario, a -> (boolean) Reach.field(a, "paused")));
            scenario.onActivity(a -> Reach.set(a, "pausedByPlayer", true)); // whoever paused it (review, 2026-12-29)
            scenario.recreate();
            Reach.opened(scenario);
            assertNull("it plays", Reach.read(scenario, a -> Reach.call(a, "current")));
        }
    }
}
