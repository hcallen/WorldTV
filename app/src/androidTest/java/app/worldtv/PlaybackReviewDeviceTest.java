package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.common.collect.ImmutableList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * What the 2026-12-26 review found in playback, played here as WorldTV plays it: the tests' own twelve-second stream
 * from a web server on this device, which the test can take away and bring back.
 */
@RunWith(AndroidJUnit4.class)
public class PlaybackReviewDeviceTest {
    private Runnable putBack;
    private ServerSocket server;
    private java.util.concurrent.ExecutorService workers;
    /** Whether the server has the stream; what it was asked for. */
    private final AtomicBoolean there = new AtomicBoolean(true);
    /** Folders the server doesn't have now: a stream at "/two/index.m3u8" is gone with "two" ({@link #stream}). */
    private final Set<String> gone = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Part of the names of the channels whose log lines are counted on: the log may hold an earlier run's. */
    private final String run = Long.toString(System.nanoTime(), 36);
    private final List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());
    private final BooleanSupplier network = MainActivity.network;
    private final long networkLookMs = MainActivity.networkLookMs;
    private final java.util.function.Predicate<String> internet = MainActivity.internet;

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        Reach.previewPlaysOnReturn();
        long began = SystemClock.elapsedRealtime();
        server = PanePlayers.serve("hls/muxed", workers = Executors.newCachedThreadPool(), path -> {
            asked.add(path);
            return there.get() && !gone.contains(folder(path));
        }, name -> name.equals("live.m3u8") ? PanePlayers.live(SystemClock.elapsedRealtime() - began, 0, true) : null);
    }

    @After
    public void restore() throws IOException {
        MainActivity.network = network;
        MainActivity.networkLookMs = networkLookMs;
        MainActivity.internet = internet;
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    private static String folder(String path) {
        return path.substring(1, Math.max(1, path.lastIndexOf('/')));
    }

    /**
     * While the player stands still (another app took the sound), that isn't time played; what played before it still
     * is, also once it plays on (found in the reviews of 2026-12-29).
     */
    @Test
    public void standingStillIsNoTimePlayed() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> still = stream("still");
            for (boolean played : new boolean[]{false, true}) {
                scenario.onActivity(a -> Reach.call(a, "play", still, 0, true));
                playsAt(scenario, "still");
                scenario.onActivity(a -> {
                    Object pane = pane(a);
                    java.util.BitSet failed = (java.util.BitSet) Reach.field(pane, "streamsFailed");
                    failed.set(1);
                    assertTrue("its time isn't counted", counting(pane));
                    if (played) playedAMinute(pane);
                    ((Player) Reach.field(pane, "player")).setPlayWhenReady(false);
                    assertFalse("its time is counted while it stands still", counting(pane));
                    long ms = (long) Reach.call(pane, "playedMs");
                    assertEquals("while it stands still, after " + ms, played, ms >= StallWatch.PLAYED_A_WHILE_MS);
                    Reach.call(pane, "playAgain");
                    ms = (long) Reach.call(pane, "playedMs");
                    assertEquals("once it plays on, after " + ms, played, ms >= StallWatch.PLAYED_A_WHILE_MS);
                    Reach.call(pane, "halt", "Paused");
                    assertEquals("whether the other stream gets its turn again", !played, failed.get(1));
                });
            }
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** The pane's stream has played for a minute and a second more. */
    static void playedAMinute(Object pane) {
        Object played = Reach.field(pane, "played");
        Reach.set(played, "ms", (long) Reach.field(played, "ms") + StallWatch.PLAYED_A_WHILE_MS + 1_000);
    }

    /** Whether time passing now counts as time its stream plays. */
    private static boolean counting(Object pane) {
        return (long) Reach.field(Reach.field(pane, "played"), "since") >= 0;
    }

    /** Nor is the time it buffers, as when it is loaded again (found by the review of 2026-12-29). */
    @Test
    public void bufferingIsNoTimePlayed() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> again = stream("again");
            scenario.onActivity(a -> Reach.call(a, "play", again, 0, true));
            playsAt(scenario, "again");
            scenario.onActivity(a -> {
                Player p = (Player) Reach.field(pane(a), "player");
                assertTrue(counting(pane(a)));
                p.stop();
                p.prepare();
                assertEquals(Player.STATE_BUFFERING, p.getPlaybackState());
                assertFalse("while it is loaded again", counting(pane(a)));
            });
            assertTrue("not once it plays on", Reach.waitFor(scenario, a -> counting(pane(a))));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** Stopped by itself, then by an error: it is loaded again in a moment, and has to play then. */
    @Test
    public void whatIsLoadedAgainInAMomentPlaysOnComingBack() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> again = stream("again");
            scenario.onActivity(a -> Reach.call(a, "play", again, 0, true));
            playsAt(scenario, "again");
            scenario.onActivity(a -> {
                Player player = (Player) Reach.field(pane(a), "player");
                player.setPlayWhenReady(false);
                player.stop();
                Reach.call(pane(a), "playAgain");
                assertFalse("nothing is to be loaded", player.getPlayWhenReady());
                Reach.set(pane(a), "pendingReload", (Runnable) () -> { });
                Reach.call(pane(a), "playAgain");
                assertTrue(player.getPlayWhenReady());
                PanePlayers.stop(a);
            });
        }
    }

    /**
     * One given up because it took too long still says so after WorldTV was left for a minute: that message names the
     * setting that helps (found in the review of 2026-12-29).
     */
    @Test
    public void whyItFailedIsStillSaidAfterTimeAway() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> slow = stream("slow");
            scenario.onActivity(a -> Reach.call(a, "play", slow, 0, true));
            playsAt(scenario, "slow");
            String[] why = new String[1];
            scenario.onActivity(a -> {
                playedAMinute(pane(a)); // more than the moment it has played by now
                Reach.set(pane(a), "tookTooLong", true);
                Reach.call(pane(a), "failover");
                assertTrue((boolean) Reach.field(pane(a), "failed"));
                assertEquals("it keeps the time of a stream that is over", 0L, (long) Reach.call(pane(a), "playedMs"));
                why[0] = said(a);
                assertFalse("the time its message stands there is counted", counting(pane(a)));
            });
            assertTrue(why[0], why[0].contains("too long"));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertEquals(why[0], Reach.read(scenario, PlaybackReviewDeviceTest::said));
        }
    }

    /** A player that is let go of for another (the preview's, once multi-view opens) stops the time its stream has played, and keeps it (review of 2026-12-29). */
    @Test
    public void aPlayerLetGoOfStopsTheTimeItsStreamPlayed() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> goes = stream("letgo");
            scenario.onActivity(a -> Reach.call(a, "play", goes, 0, true));
            playsAt(scenario, "letgo");
            assertTrue("it never played on", Reach.waitFor(scenario, a -> counting(pane(a)), 20_000));
            scenario.onActivity(a -> {
                playedAMinute(pane(a));
                Reach.call(pane(a), "dropPlayer");
                assertFalse("time goes on with no player", counting(pane(a)));
                assertTrue("what it played is forgotten", (long) Reach.call(pane(a), "playedMs") >= StallWatch.PLAYED_A_WHILE_MS);
            });
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** While Switch stream's list is open, the other pane falls back to a stream in it: OK there leaves both as they are (release review of 2026-12-29). */
    @Test
    public void aStreamTheOtherPaneTookMeanwhileIsNotSwitchedTo() throws Exception {
        Channel three = stream("three-a").get(0);
        for (String f : new String[]{"three-b", "three-c"}) {
            three.sources.add(new Channel.Source(three.sources.get(0).url.replace("three-a", f), null, null, null, null, false));
        }
        List<Channel> list = new ArrayList<>();
        list.add(three);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", list, 0));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> {
                Object[] panes = (Object[]) Reach.field(a, "panes");
                Object mine = pane(a), other = panes[0] == mine ? panes[1] : panes[0];
                int here = (int) Reach.field(mine, "sourceIndex"), third = 3 - here - (int) Reach.field(other, "sourceIndex");
                Reach.call(a, "showQuickMenu");
                Reach.call(a, "chooseStreamSource");
                android.view.ViewGroup rows = (android.view.ViewGroup) Reach.field(a, "quickMenuRows");
                assertEquals("this pane's stream and the free one", 2, rows.getChildCount());
                Reach.call(other, "switchTo", third);
                Object chosen = Reach.call(a, "chosenStream", three);
                rows.getChildAt(third > here ? 1 : 0).performClick();
                assertEquals("the same stream in two panes", here, (int) Reach.field(mine, "sourceIndex"));
                assertEquals(third, (int) Reach.field(other, "sourceIndex"));
                assertEquals("it is remembered all the same", chosen, Reach.call(a, "chosenStream", three));
                Reach.call(a, "exitSplitScreen", true);
                PanePlayers.stop(a);
            });
        }
    }

    /** A stream found frozen altogether is loaded again, and the time it stood still is no time it played (release review of 2026-12-29). */
    @Test
    public void aFreezeIsNoTimePlayed() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> freezes = stream("freezes");
            scenario.onActivity(a -> Reach.call(a, "play", freezes, 0, true));
            playsAt(scenario, "freezes");
            assertTrue("it never played on", Reach.waitFor(scenario, a -> counting(pane(a)), 20_000));
            scenario.onActivity(a -> {
                Object pane = pane(a), clock = Reach.field(pane, "played"), watch = Reach.field(pane, "stall");
                Player player = (Player) Reach.field(pane, "player");
                Reach.set(clock, "since", (long) Reach.field(clock, "since") - 20_000); // it has played for 20 seconds and more
                long before = (long) Reach.call(pane, "playedMs");
                // As if nothing had moved for nine seconds: tried until the position is still the one noted a moment before.
                for (int i = 0; i < 100 && (long) Reach.field(watch, "stoodStillMs") == 0; i++) {
                    long now = SystemClock.elapsedRealtime();
                    Reach.set(watch, "frozenSeen", now);
                    Reach.set(watch, "positionAt", now - 9_000);
                    Reach.set(watch, "position", player.getCurrentPosition());
                    Reach.call(pane, "checkFrozen");
                }
                assertTrue("the freeze wasn't noticed", (long) Reach.field(watch, "stoodStillMs") >= 9_000);
                long after = (long) Reach.call(pane, "playedMs");
                assertTrue("played " + before + " ms before and " + after + " after", after <= before - 8_000 && after >= before - 10_000);
                PanePlayers.stop(a);
            });
        }
    }

    /** Whether the server was asked for anything of this folder. */
    private boolean askedFor(String folder) {
        synchronized (asked) {
            for (String path : asked) if (folder(path).equals(folder)) return true;
        }
        return false;
    }

    /** A channel for each of these folders of the server's, its one stream there. */
    private List<Channel> stream(String... folders) throws IOException {
        List<Channel> list = new ArrayList<>();
        for (String f : folders) list.add(PanePlayers.channel(server, "review-" + f + run, "Recording " + f + " " + run, f + "/index.m3u8"));
        return list;
    }

    /**
     * From here on the test says whether there is a network, by what is returned, and WorldTV looks for one every half
     * second. {@link #restore} puts both back.
     */
    private static AtomicBoolean networkIs(boolean there) {
        AtomicBoolean online = new AtomicBoolean(there);
        MainActivity.network = online::get;
        MainActivity.networkLookMs = 500;
        return online;
    }

    private static Object pane(MainActivity a) {
        return Reach.call(a, "active");
    }

    /** The folder the stream playing (or tried last) is in. */
    private static String at(MainActivity a) {
        return folder(android.net.Uri.parse((String) Reach.call(pane(a), "address")).getPath());
    }

    private static final String NO_NETWORK = "Network issues detected.\nPlayback resumes when the network is back.";

    /** The pane gives up for want of a network, says so, and does nothing more: no other stream or channel is tried. */
    private void saysThereIsNoNetworkAndStays(ActivityScenario<MainActivity> scenario) {
        assertTrue("it never gave up: \"" + Reach.read(scenario, PlaybackReviewDeviceTest::said) + "\"",
                Reach.waitFor(scenario, a -> (boolean) Reach.field(pane(a), "failed"), 90_000));
        String channel = Reach.read(scenario, PlaybackReviewDeviceTest::at);
        assertEquals(NO_NETWORK, Reach.read(scenario, PlaybackReviewDeviceTest::said));
        asked.clear();
        SystemClock.sleep(3_000); // going on to another takes 0.6 s
        assertEquals("the server was asked for something else", new ArrayList<>(), new ArrayList<>(asked));
        assertEquals("it went on to another", channel, Reach.read(scenario, PlaybackReviewDeviceTest::at));
        assertEquals(NO_NETWORK, Reach.read(scenario, PlaybackReviewDeviceTest::said));
    }

    private static void playsAt(ActivityScenario<MainActivity> scenario, String folder) {
        assertTrue("it doesn't play " + folder + " but " + Reach.read(scenario, PlaybackReviewDeviceTest::at) + ": \""
                + Reach.read(scenario, PlaybackReviewDeviceTest::said) + "\"", Reach.waitFor(scenario, a -> PanePlayers.playing(a) && at(a).equals(folder), 60_000));
    }

    private List<Channel> recording(String id) throws IOException {
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, id, "A twelve-second recording", "index.m3u8"));
        return list;
    }

    /**
     * Another app takes the sound for good, as a player does when it starts (here the test asks Android for it), and
     * gives it up again once WorldTV has taken that for a pause.
     */
    private static void anotherAppTakesTheSound(ActivityScenario<MainActivity> scenario) {
        AudioManager audio = (AudioManager) InstrumentationRegistry.getInstrumentation().getTargetContext().getSystemService(Context.AUDIO_SERVICE);
        AudioManager.OnAudioFocusChangeListener mine = change -> { };
        try {
            assertEquals("the sound wasn't given to the test", AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
                    audio.requestAudioFocus(mine, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN));
            assertTrue("it wasn't taken for a pause: \"" + Reach.read(scenario, PlaybackReviewDeviceTest::said) + "\"",
                    Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "paused"), 10_000));
        } finally {
            audio.abandonAudioFocus(mine);
        }
    }

    private static String said(MainActivity a) {
        return ((TextView) Reach.field(Reach.call(a, "active"), "status")).getText().toString();
    }

    /**
     * When another app takes the sound for good, the player stops by itself. That is a pause now, with its message
     * and its way back (found 2026-12-26: the picture stood still with nothing said, and OK didn't bring it back).
     * The other app is this test, asking Android for the sound as a player does.
     */
    @Test
    public void whenThePlayerStopsByItselfItIsAPauseWithItsMessage() throws Exception {
        List<Channel> list = recording("audit-self-pause");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            anotherAppTakesTheSound(scenario);
            scenario.onActivity(a -> {
                assertEquals("Paused  ·  Press OK or Play to resume", said(a));
                assertFalse("it plays on under the message", PanePlayers.playing(a));
            });
            // And OK plays on, as the message says.
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK didn't play on", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused") && PanePlayers.playing(a), 30_000));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * A pause the player made by itself ends with the time away: a TV that is switched off takes what the sound went
     * to with it just before its box sleeps, and WorldTV plays when it wakes, as it always did (found by the review
     * of this change). A pause somebody asked for stays one.
     */
    @Test
    public void aPauseNobodyAskedForEndsWithTheTimeAway() throws Exception {
        List<Channel> list = recording("audit-pause-away");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            anotherAppTakesTheSound(scenario);
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertTrue("back on screen it stayed paused: \"" + Reach.read(scenario, PlaybackReviewDeviceTest::said) + "\"",
                    Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused") && PanePlayers.playing(a), 60_000));
            // Paused with the remote, it is still paused after the same time away.
            scenario.onActivity(a -> Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PAUSE));
            assertTrue(Reach.read(scenario, a -> (boolean) Reach.field(a, "paused")));
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertFalse("a pause that was asked for ended by itself", Reach.waitFor(scenario, PanePlayers::playing, 3_000));
            scenario.onActivity(a -> {
                assertTrue((boolean) Reach.field(a, "paused"));
                PanePlayers.stop(a);
            });
        }
    }

    /**
     * A pause that was asked for stays when WorldTV comes back, also after another app had taken the sound once and
     * playback had gone on since (found in the review of 2026-12-28: that pause was still taken for one the player
     * made by itself, so it ended). The viewer's own, and the sleep timer's.
     */
    @Test
    public void aPauseAskedForStaysAlsoAfterAnotherAppHadTheSoundOnce() throws Exception {
        List<Channel> list = recording("review-pause-stays");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            for (boolean timer : new boolean[]{false, true}) {
                String who = timer ? "the sleep timer's" : "the viewer's";
                assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
                anotherAppTakesTheSound(scenario);
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue("OK didn't play on", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
                scenario.onActivity(a -> {
                    if (timer) { // it runs out now
                        Reach.set(a, "sleepEndAt", SystemClock.elapsedRealtime() - 1);
                        ((Runnable) Reach.field(a, "sleepTick")).run();
                    } else Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PAUSE);
                    assertTrue("no pause: " + who, (boolean) Reach.field(a, "paused"));
                    assertEquals((timer ? "Sleep timer ended" : "Paused") + "  ·  Press OK or Play to resume", said(a));
                });
                scenario.moveToState(Lifecycle.State.CREATED);
                scenario.moveToState(Lifecycle.State.RESUMED);
                assertFalse(who + " pause ended by itself", Reach.waitFor(scenario, a -> PanePlayers.playing(a) || !(boolean) Reach.field(a, "paused"), 3_000));
                scenario.onActivity(a -> Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PLAY));
            }
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * Paused while a stream that broke off waits to be loaded again, only "Paused" shows: the spinner turned on over
     * it for as long as the pause lasted (found in the review of 2026-12-28).
     */
    @Test
    public void pausedWhileItReconnectsNoSpinnerTurnsOverTheMessage() throws Exception {
        List<Channel> list = java.util.Collections.singletonList(PanePlayers.channel(server, "review-reconnect", "A live recording", "live.m3u8"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            there.set(false); // the stream breaks off
            assertTrue("it never waited to be loaded again with its spinner on", Reach.waitUntil(() -> Reach.read(scenario, a -> {
                View spinner = (View) Reach.field(pane(a), "spinner");
                if (Reach.field(pane(a), "pendingReload") == null || spinner.getVisibility() != View.VISIBLE
                        || PanePlayers.player(a).getPlaybackState() != Player.STATE_IDLE) return false;
                Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PAUSE); // that very moment
                return true;
            }), 60_000, 100));
            SystemClock.sleep(1_000);
            scenario.onActivity(a -> {
                assertEquals("Paused  ·  Press OK or Play to resume", said(a));
                assertEquals("the spinner turns over the message", View.GONE, ((View) Reach.field(pane(a), "spinner")).getVisibility());
                PanePlayers.stop(a);
            });
        }
    }

    /** Whether a stream that starts to buffer at that time would be given a lower quality for it. */
    private static boolean lowersQuality(MainActivity a, long at) {
        return ((StreamOptions) Reach.field(pane(a), "options")).canAdapt(at);
    }

    /** As long after the last change of tracks as it takes for buffering to count again. */
    private static void longAfterItsTracksChanged(MainActivity a) {
        Reach.set(Reach.field(pane(a), "options"), "ignoreBufferBefore", 0L);
        assertTrue("buffering never counts: the test can't tell", lowersQuality(a, SystemClock.elapsedRealtime()));
    }

    /**
     * The buffering that follows a change of tracks is no sign of a slow connection, and the quality isn't lowered for
     * it: the audio track chosen by hand, subtitles that were left out for holding the stream up, and subtitles tried
     * again (found in the review of 2026-12-28: none of the three said so).
     */
    @Test
    public void aChangeOfTracksIsNotTakenForASlowConnection() throws Exception {
        List<Channel> list = java.util.Collections.singletonList(PanePlayers.channel(server, "review-tracks", "Subtitles apart", "subs-apart.m3u8"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            scenario.onActivity(a -> {
                longAfterItsTracksChanged(a);
                Reach.call(a, "selectAudioTrack", ((List<?>) Reach.call(a, "audioOptions")).get(0));
                assertFalse("the audio track chosen by hand", lowersQuality(a, SystemClock.elapsedRealtime() + 2_000));
                longAfterItsTracksChanged(a);
            });
            // Its subtitles hold it up after 4 seconds of playing, and are left out 4 seconds later.
            assertTrue("its subtitles were never left out", Reach.waitFor(scenario, a -> (boolean) Reach.field(pane(a), "subtitlesLeftOut"), 30_000));
            scenario.onActivity(a -> {
                assertFalse("the subtitles left out", lowersQuality(a, (long) Reach.field(pane(a), "subtitlesLeftOutAt") + 2_000));
                longAfterItsTracksChanged(a);
                Reach.set(pane(a), "captionsOn", false); // whatever the TV's own caption switch says
                Reach.call(pane(a), "setCaptions", true); // turned on by hand
                assertFalse("they weren't tried again", (boolean) Reach.field(pane(a), "subtitlesLeftOut"));
                assertFalse("the subtitles tried again", lowersQuality(a, SystemClock.elapsedRealtime() + 2_000));
                PanePlayers.stop(a);
            });
        }
    }

    /**
     * The options pop-up has Switch stream right below Quality and the audio track next, before Closed captions and
     * Groups (owner, 2026-12-28; until then Switch stream came after Closed captions and the audio track near the end).
     */
    @Test
    public void switchStreamIsBelowQualityAndTheAudioTrackNext() throws Exception {
        java.util.concurrent.ExecutorService own = Executors.newCachedThreadPool();
        try (ServerSocket rows = PanePlayers.serveEveryRow(own);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel two = PanePlayers.everyRow(rows, "review-order" + run, "Two streams " + run);
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(two), 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            // Its rows for the tracks come once the player has told of them.
            List<String> wanted = java.util.Arrays.asList("Quality", "Switch stream", "Audio track", "Closed captions", "Groups");
            List<String> titles = new ArrayList<>();
            boolean all = Reach.waitFor(scenario, a -> {
                Reach.call(a, "showQuickMenu");
                titles.clear();
                for (String title : Reach.optionTitles(a)) titles.add(title.substring(title.indexOf("  ") + 2)); // without its icon
                return titles.containsAll(wanted);
            }, 30_000);
            assertTrue("the options never had all of " + wanted + ": " + titles + " with " + Reach.read(scenario, a -> {
                StringBuilder b = new StringBuilder();
                for (androidx.media3.common.Tracks.Group g : PanePlayers.player(a).getCurrentTracks().getGroups()) {
                    for (int i = 0; i < g.length; i++) b.append(g.getType()).append(':').append(androidx.media3.common.Format.toLogString(g.getTrackFormat(i))).append(" | ");
                }
                return b.toString();
            }), all);
            int quality = titles.indexOf("Quality");
            assertEquals("right below Quality in " + titles, quality + 1, titles.indexOf("Switch stream"));
            assertEquals("next in " + titles, quality + 2, titles.indexOf("Audio track"));
            assertEquals("then captions in " + titles, quality + 3, titles.indexOf("Closed captions"));
            assertEquals("then Groups in " + titles, quality + 4, titles.indexOf("Groups"));
            assertEquals("each once: " + titles, new java.util.HashSet<>(titles).size(), titles.size());
            scenario.onActivity(a -> {
                Reach.call(a, "hideQuickMenu");
                PanePlayers.stop(a);
            });
        } finally {
            own.shutdownNow();
        }
    }

    /**
     * Streams that failed get their turn again once another has played for a minute. The time WorldTV was left for
     * isn't time it played (found by the audit of 2026-12-29: a minute away was enough).
     */
    @Test
    public void timeAwayIsNoTimePlayed() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (boolean played : new boolean[]{false, true}) {
                scenario.onActivity(a -> {
                    try {
                        Reach.call(a, "play", stream("away" + played), 0, true);
                    } catch (IOException e) {
                        throw new AssertionError(e);
                    }
                });
                playsAt(scenario, "away" + played);
                scenario.onActivity(a -> {
                    ((java.util.BitSet) Reach.field(pane(a), "streamsFailed")).set(1);
                    if (played) playedAMinute(pane(a));
                });
                scenario.moveToState(Lifecycle.State.CREATED);
                scenario.onActivity(a -> assertFalse("the time away is counted", counting(pane(a))));
                scenario.moveToState(Lifecycle.State.RESUMED);
                playsAt(scenario, "away" + played);
                assertEquals(played ? "played for a minute before" : "only away for a minute", !played,
                        Reach.read(scenario, a -> ((java.util.BitSet) Reach.field(pane(a), "streamsFailed")).get(1)));
            }
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * Nothing starts playing while WorldTV is off screen: what is chosen for a pane meanwhile (a list that finished
     * loading just then picks what to play) starts when WorldTV is back (found 2026-12-26: it played behind the home
     * screen). The server is asked for nothing until then.
     */
    @Test
    public void nothingStartsPlayingWhileWorldTvIsOffScreen() throws Exception {
        List<Channel> list = recording("audit-off-screen");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.moveToState(Lifecycle.State.CREATED); // off screen, as behind the home screen
            assertTrue("WorldTV wasn't off screen", Reach.read(scenario, a -> (boolean) Reach.field(a, "stopped")));
            asked.clear();
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, false));
            assertFalse("it was asked for off screen: " + asked, Reach.waitUntil(() -> !asked.isEmpty(), 3_000));
            scenario.onActivity(a -> {
                ExoPlayer p = PanePlayers.player(a);
                assertTrue("a player was set going off screen", p == null || p.getPlaybackState() == Player.STATE_IDLE);
            });
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertTrue("back on screen, what was chosen never played; asked for " + asked,
                    Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            scenario.onActivity(a -> {
                assertEquals("audit-off-screen", ((Channel) Reach.field(Reach.call(a, "active"), "channel")).id);
                PanePlayers.stop(a);
            });
        }
    }

    /**
     * A pane that gave up while the TV had no network plays again by itself when the network is back (found
     * 2026-12-26: its message stood there until a key was pressed). The test says whether there is a network, and its
     * server has no stream until there is.
     */
    @Test
    public void aPaneThatGaveUpWithoutANetworkPlaysAgainWhenItIsBack() throws Exception {
        List<Channel> list = stream("back");
        AtomicBoolean online = networkIs(false);
        there.set(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up", Reach.waitFor(scenario, a -> {
                Object pane = Reach.call(a, "active");
                return (boolean) Reach.field(pane, "failed") && (boolean) Reach.field(pane, "failedOffline");
            }, 90_000));
            assertEquals("what it says", NO_NETWORK, Reach.read(scenario, PlaybackReviewDeviceTest::said));
            assertTrue("the log doesn't say why", Reach.waitUntil(() -> Reach.logged()
                    .contains("No network: it plays again when there is one  [" + Diagnostics.named(list.get(0)) + "]"), 5_000));
            // Still no network: it waits, and asks the server for nothing meanwhile.
            asked.clear();
            assertFalse("tried again without a network: " + asked, Reach.waitUntil(() -> !asked.isEmpty(), 2_500));
            assertTrue("the network isn't looked for", Reach.read(scenario, a -> Reach.waitsToRun(a, "networkWatch")));
            // During a pause it isn't looked for (nothing would be played if it came): playing on looks again. A pause
            // as in multi-view, where a pane beside this one plays; one stream that gave up can't be paused.
            scenario.onActivity(a -> Reach.set(a, "paused", true));
            assertTrue("the network is still looked for during a pause",
                    Reach.waitFor(scenario, a -> !Reach.waitsToRun(a, "networkWatch"), 3_000));
            assertFalse("it was looked for again during the pause", Reach.waitFor(scenario, a -> Reach.waitsToRun(a, "networkWatch"), 2_000));
            scenario.onActivity(a -> {
                Reach.set(a, "paused", false);
                Reach.call(a, "lookForNetwork");
            });
            there.set(true);
            online.set(true);
            assertTrue("it didn't play again by itself: \"" + Reach.read(scenario, PlaybackReviewDeviceTest::said) + "\", asked for " + asked,
                    Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            scenario.onActivity(a -> {
                assertFalse((boolean) Reach.field(Reach.call(a, "active"), "failed"));
                PanePlayers.stop(a);
            });
        }
    }

    /**
     * Without a network a channel that fails only says so (owner, 2026-12-28): its other stream isn't tried. With one,
     * it is, as before.
     */
    @Test
    public void withoutANetworkTheOtherStreamIsNotTried() throws Exception {
        Channel two = stream("one").get(0);
        two.sources.add(stream("two").get(0).sources.get(0));
        AtomicBoolean online = networkIs(false);
        gone.add("one");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(two), 0, true));
            assertTrue("it never gave up", Reach.waitFor(scenario, a -> (boolean) Reach.field(pane(a), "failed") || askedFor("two"), 90_000));
            assertFalse("the other stream was tried", askedFor("two"));
            saysThereIsNoNetworkAndStays(scenario);
            online.set(true); // back, and its first stream is still gone
            playsAt(scenario, "two");
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * A router that starts again: the TV has an address, but no name can be looked up yet (audit, 2026-12-31: the channel
     * was told as not working, its other stream tried, and nothing played when the line was back). Nothing is tried
     * until the internet is there again; then a stream whose server is really gone gives way to the other one, as ever.
     */
    @Test
    public void whileNoNameIsFoundItWaitsForTheLine() throws Exception {
        waitsForTheLine("http://no-such-server.invalid/one/index.m3u8");
    }

    /** The same where the name is still remembered, or there is none: the connection fails then (review of 2026-12-31). */
    @Test
    public void whileNoServerIsReachedItWaitsForTheLine() throws Exception {
        waitsForTheLine("http://127.0.0.1:1/one/index.m3u8"); // nobody is at port 1
    }

    private void waitsForTheLine(String gone) throws Exception {
        Channel two = new Channel(false, "review-line" + run, "Recording line " + run);
        two.sources.add(new Channel.Source(gone, null, null, null, null, false));
        two.sources.add(stream("two").get(0).sources.get(0));
        networkIs(true);
        AtomicBoolean line = new AtomicBoolean(false);
        MainActivity.internet = host -> line.get();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(two), 0, true));
            assertTrue("it never gave up", Reach.waitFor(scenario, a -> (boolean) Reach.field(pane(a), "failed") || askedFor("two"), 90_000));
            assertFalse("the other stream was tried", askedFor("two"));
            saysThereIsNoNetworkAndStays(scenario);
            assertFalse("the channel is kept as failing", Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).streamFailing(two, 0)));
            line.set(true);
            playsAt(scenario, "two");
            assertTrue("a server that is gone isn't kept as failing", Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).streamFailing(two, 0)));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** Found by the review of 2026-12-31: a stream that came just as it was given up as too slow kept that, and was told as too slow when it broke off much later. */
    @Test
    public void aStreamThatCameAfterAllIsntKeptAsTooSlow() throws Exception {
        List<Channel> list = stream("slow");
        MainActivity.internet = host -> true;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            playsAt(scenario, "slow");
            scenario.onActivity(a -> {
                Reach.set(pane(a), "tookTooLong", true); // as checkStall, a moment before the stream came
                Reach.call(pane(a), "failoverOnceLookedUp");
            });
            assertTrue("it is still kept as too slow", Reach.waitFor(scenario, a -> !(boolean) Reach.field(pane(a), "tookTooLong"), 10_000));
            assertFalse("it was given up", Reach.read(scenario, a -> (boolean) Reach.field(pane(a), "failed")));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** Nor is another quality: a stream that stops under a lowered one is tried without that limit only with a network. */
    @Test
    public void withoutANetworkNoOtherQualityIsTried() throws Exception {
        List<Channel> list = stream("quality");
        AtomicBoolean online = networkIs(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            playsAt(scenario, "quality");
            online.set(false);
            scenario.onActivity(a -> {
                StreamOptions options = (StreamOptions) Reach.field(pane(a), "options");
                options.autoLimit = 200_000; // as after buffering
                Reach.call(pane(a), "failover");
                assertTrue("it was loaded again without the limit", (boolean) Reach.field(pane(a), "failed"));
                assertEquals(200_000, options.autoLimit);
            });
            saysThereIsNoNetworkAndStays(scenario);
            online.set(true);
            playsAt(scenario, "quality");
            scenario.onActivity(a -> {
                StreamOptions options = (StreamOptions) Reach.field(pane(a), "options");
                options.autoLimit = 200_000;
                Reach.call(pane(a), "failover");
                assertFalse("with a network it isn't tried without the limit", (boolean) Reach.field(pane(a), "failed"));
                assertEquals(Integer.MAX_VALUE, options.autoLimit);
            });
            playsAt(scenario, "quality");
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * Going on with CH+ without a network stays on the channel it came to, and that one plays when the network is back
     * (found in the review of 2026-12-28: it went on through 15 channels). With one it skips what doesn't work.
     */
    @Test
    public void withoutANetworkSurfingStaysOnTheChannelItCameTo() throws Exception {
        List<Channel> list = stream("one", "two", "three");
        AtomicBoolean online = networkIs(true);
        gone.add("two");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            playsAt(scenario, "one");
            online.set(false);
            Reach.press(KeyEvent.KEYCODE_CHANNEL_UP);
            assertEquals("two", Reach.read(scenario, PlaybackReviewDeviceTest::at));
            saysThereIsNoNetworkAndStays(scenario);
            assertFalse(askedFor("three"));
            gone.clear();
            online.set(true);
            playsAt(scenario, "two");

            gone.add("two");
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            playsAt(scenario, "one");
            Reach.press(KeyEvent.KEYCODE_CHANNEL_UP);
            assertEquals("two", Reach.read(scenario, PlaybackReviewDeviceTest::at));
            playsAt(scenario, "three");
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** Random too keeps to its pick without a network; with one it goes on to the others when a pick doesn't work. */
    @Test
    public void withoutANetworkRandomKeepsToItsPick() throws Exception {
        List<Channel> list = stream("one", "two", "three");
        AtomicBoolean online = networkIs(false);
        java.util.Collections.addAll(gone, "one", "two", "three");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "playRandom", list));
            String pick = Reach.read(scenario, PlaybackReviewDeviceTest::at);
            saysThereIsNoNetworkAndStays(scenario);
            assertEquals(pick, Reach.read(scenario, PlaybackReviewDeviceTest::at));
            gone.clear();
            online.set(true);
            playsAt(scenario, pick);

            java.util.Collections.addAll(gone, "one", "two", "three");
            asked.clear();
            scenario.onActivity(a -> Reach.call(a, "playRandom", list));
            for (Channel other : list) {
                String folder = folder(android.net.Uri.parse(other.sources.get(0).url).getPath());
                if (!folder.equals(pick)) assertTrue(folder + " was never tried", Reach.waitUntil(() -> askedFor(folder), 90_000));
            }
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * The network may be back the very moment a pane gives up: it is still looked for a little later, and the pane
     * plays (found by the review of this change: looked for at once, the pane was started again in the middle of
     * giving up, which then stopped it for good with its message). Here the network is away for exactly one look.
     */
    @Test
    public void aNetworkBackTheMomentAPaneGivesUpStillPlaysIt() throws Exception {
        List<Channel> list = recording("audit-network-moment");
        java.util.concurrent.atomic.AtomicInteger looks = new java.util.concurrent.atomic.AtomicInteger();
        there.set(false);
        MainActivity.network = () -> {
            if (looks.getAndIncrement() > 0) return true;
            there.set(true); // back, stream and all, right after this look
            return false;
        };
        MainActivity.networkLookMs = 500;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up", Reach.waitUntil(() -> looks.get() > 0, 90_000));
            assertTrue("it didn't play: \"" + Reach.read(scenario, PlaybackReviewDeviceTest::said) + "\" after " + looks + " looks, asked for " + asked,
                    Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * Two panes that gave up without a network play again by themselves when it is back, each a stream of its own:
     * in multi-view the same stream never plays in two panes (found by the review of this change: both went back to
     * the one stream remembered for their channel).
     */
    @Test
    public void panesThatPlayAgainByThemselvesKeepToAStreamEach() throws Exception {
        Channel two = PanePlayers.channel(server, "audit-two-streams", "A recording with two streams", "index.m3u8");
        two.sources.add(new Channel.Source(two.sources.get(0).url.replace("index.m3u8", "keys-first.m3u8"), null, null, null, null, false));
        List<Channel> list = new ArrayList<>();
        list.add(two);
        AtomicBoolean online = networkIs(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", list, 0));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> {
                Object[] panes = (Object[]) Reach.field(a, "panes");
                assertEquals("the two streams, one each, to start with", 1,
                        (int) Reach.field(panes[0], "sourceIndex") + (int) Reach.field(panes[1], "sourceIndex"));
                // Both gave up while the network was away, and now it is back.
                for (int i = 0; i < 2; i++) {
                    Reach.set(panes[i], "failed", true);
                    Reach.set(panes[i], "failedOffline", true);
                }
                Reach.call(a, "lookForNetwork");
            });
            assertTrue("they weren't started again", Reach.waitFor(scenario, a -> { // once it is known that the server can be reached
                Object[] panes = (Object[]) Reach.field(a, "panes");
                return !(boolean) Reach.field(panes[0], "failed") && !(boolean) Reach.field(panes[1], "failed");
            }, 10_000));
            scenario.onActivity(a -> {
                Object[] panes = (Object[]) Reach.field(a, "panes");
                assertEquals("both took the same stream", 1,
                        (int) Reach.field(panes[0], "sourceIndex") + (int) Reach.field(panes[1], "sourceIndex"));
                Reach.call(a, "exitSplitScreen", true);
                PanePlayers.stop(a);
            });
        }
    }

    private static Format audio(String id, String language, String label, int channels) {
        return new Format.Builder().setId(id).setLanguage(language).setLabel(label).setChannelCount(channels)
                .setSampleMimeType(MimeTypes.AUDIO_AAC).build();
    }

    private static Tracks.Group group(Format... formats) {
        int[] support = new int[formats.length];
        java.util.Arrays.fill(support, C.FORMAT_HANDLED);
        return new Tracks.Group(new TrackGroup(formats), false, support, new boolean[formats.length]);
    }

    /**
     * What the player still tells of the stream before, when the next one was started meanwhile, isn't taken for the
     * next one's (found 2026-12-26): captions that came (Closed captions was then offered for a stream without any),
     * a song (shown as the new station's until it sent one of its own) and the size of the level playing. Told here
     * by hand in the moment after a stream was started, when the player can't have taken it up yet: none of it
     * counts. Told again once the stream plays, all of it does.
     */
    @Test
    public void whatThePlayerTellsOfTheStreamBeforeIsLeftOut() throws Exception {
        List<Channel> list = java.util.Collections.singletonList(PanePlayers.channel(server, "review-late-news", "Late news", "index.m3u8"));
        androidx.media3.common.text.CueGroup cues = new androidx.media3.common.text.CueGroup(java.util.Collections.singletonList(
                new androidx.media3.common.text.Cue.Builder().setText("Words of the stream before").build()), 0);
        androidx.media3.common.MediaMetadata song = new androidx.media3.common.MediaMetadata.Builder().setTitle("A song of the station before").build();
        androidx.media3.common.Format level = new androidx.media3.common.Format.Builder().setAverageBitrate(800_000).setHeight(480).build();
        java.util.function.Consumer<MainActivity> tell = a -> {
            Object pane = Reach.call(a, "active");
            Reach.call(pane, "onCues", cues);
            Reach.call(pane, "onMediaMetadataChanged", song);
            ((androidx.media3.exoplayer.analytics.AnalyticsListener) Reach.field(pane, "analytics")).onVideoInputFormatChanged(null, level, null);
        };
        java.util.function.Function<MainActivity, String> taken = a -> {
            Object pane = Reach.call(a, "active");
            return "captions " + Reach.field(pane, "cuesSeen") + ", song " + Reach.field(pane, "track") + ", level " + Reach.field(Reach.field(pane, "options"), "playingHeight");
        };
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            String[] early = new String[1];
            scenario.onActivity(a -> {
                Reach.call(a, "play", list, 0, true);
                tell.accept(a);
                early[0] = taken.apply(a);
            });
            assertEquals("told right after the stream was started", "captions false, song null, level 0", early[0]);
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            scenario.onActivity(tell::accept);
            assertEquals("told while the stream plays", "captions true, song " + RadioTrack.from(song).title + ", level 480", Reach.read(scenario, taken));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * The audio track chosen by hand is found again among the tracks of the same stream loaded anew (after a stall, a
     * pause, time off screen): until then it was back on the first one each time. It is told by its language, name,
     * channels and id, wherever it stands among the tracks then; one that isn't there any more gives none.
     */
    @Test
    public void theAudioTrackChosenIsFoundAgainWhenTheStreamLoadsAnew() {
        Format english = audio("a1", "en", "English", 2), french = audio("a2", "fr", "Français", 2), surround = audio("a3", "en", "English", 6);
        String chosen = MainActivity.audioKey(french);
        assertFalse("two tracks told alike", chosen.equals(MainActivity.audioKey(english)));
        assertFalse("stereo and surround told alike", MainActivity.audioKey(english).equals(MainActivity.audioKey(surround)));

        // Loaded anew: other objects, in another order, each track a group of its own after a video group.
        Format video = new Format.Builder().setId("v").setSampleMimeType(MimeTypes.VIDEO_H264).setHeight(720).build();
        Tracks again = new Tracks(ImmutableList.of(group(video),
                group(audio("a3", "en", "English", 6)),
                group(audio("a1", "en", "English", 2), audio("a2", "fr", "Français", 2))));
        TrackSelectionOverride found = MainActivity.chosenAudio(again, chosen);
        assertEquals(again.getGroups().get(2).getMediaTrackGroup(), found.mediaTrackGroup);
        assertEquals(ImmutableList.of(1), found.trackIndices);
        assertNull("nothing chosen", MainActivity.chosenAudio(again, null));
        // Picked from a list that was made before a backup stream took over (audit, 2026-12-31): the override was for a group the new one hasn't.
        androidx.media3.common.TrackGroup listed = new androidx.media3.common.TrackGroup(audio("a1", "en", "English", 2), audio("a2", "fr", "Français", 2), audio("a4", "it", "Italiano", 2));
        found = MainActivity.trackNow(again, listed, 1, chosen);
        assertEquals(again.getGroups().get(2).getMediaTrackGroup(), found.mediaTrackGroup);
        assertEquals(ImmutableList.of(1), found.trackIndices);
        assertNull("the new stream has no Italian", MainActivity.trackNow(again, listed, 2, MainActivity.audioKey(listed.getFormat(2))));
        // Two tracks told alike: the one that was picked, not the first of them.
        Tracks alike = new Tracks(ImmutableList.of(group(audio("a1", "en", "English", 2)), group(audio("a5", "de", "Deutsch", 2), audio("a1", "en", "English", 2))));
        androidx.media3.common.TrackGroup second = alike.getGroups().get(1).getMediaTrackGroup();
        assertEquals(second, MainActivity.trackNow(alike, second, 1, MainActivity.audioKey(second.getFormat(1))).mediaTrackGroup);
        assertNull("a track the stream no longer has", MainActivity.chosenAudio(again, MainActivity.audioKey(audio("a9", "de", "Deutsch", 2))));
        assertEquals("the tracks weren't made as a stream has them", C.TRACK_TYPE_VIDEO, again.getGroups().get(0).getType());
    }

    private static Format text(String mime, String codecs, String language, String label) {
        return new Format.Builder().setSampleMimeType(mime).setCodecs(codecs).setLanguage(language).setLabel(label).build();
    }

    /**
     * Closed captions is offered for a text track that names itself and has words to show. Subtitles that are
     * pictures (DVB's, a Blu-ray's, a DVD's) are never drawn, so they are nothing to offer: turned on, nothing showed.
     * The player's own cue format names the stream's format in codecs.
     */
    @Test
    public void captionsAreOfferedOnlyForSubtitlesThatAreWords() {
        assertTrue(MainActivity.declaresCaptions(text(MimeTypes.TEXT_VTT, null, "en", null)));
        assertTrue(MainActivity.declaresCaptions(text(MimeTypes.APPLICATION_CEA608, null, null, "CC1")));
        assertTrue(MainActivity.declaresCaptions(text(MimeTypes.APPLICATION_MEDIA3_CUES, MimeTypes.TEXT_VTT, "en", null)));
        assertFalse("unnamed: the player's empty caption track", MainActivity.declaresCaptions(text(MimeTypes.APPLICATION_CEA608, null, null, null)));
        assertFalse(MainActivity.declaresCaptions(text(MimeTypes.APPLICATION_CEA608, null, "und", null)));
        for (String pictures : new String[]{MimeTypes.APPLICATION_DVBSUBS, MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB}) {
            assertFalse(pictures, MainActivity.declaresCaptions(text(pictures, null, "en", "English")));
            assertFalse(pictures + " as the player's cues", MainActivity.declaresCaptions(text(MimeTypes.APPLICATION_MEDIA3_CUES, pictures, "en", "English")));
        }
    }

    private static boolean playsOn(MainActivity a, int pane) {
        ExoPlayer player = (ExoPlayer) Reach.field(((Object[]) Reach.field(a, "panes"))[pane], "player");
        return player != null && player.getPlayWhenReady() && player.isPlaying();
    }

    /**
     * CH+ while paused ends the pause and plays the next channel, and the other stream goes on (found by Codex,
     * 2026-12-28: the pause stayed on, and with two streams each started the other without end, a crash).
     */
    @Test
    public void anotherChannelWhilePausedEndsThePause() throws Exception {
        List<Channel> list = stream("one", "two", "three", "four");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            playsAt(scenario, "one");
            for (int streams = 1; streams <= 2; streams++) {
                if (streams == 2) {
                    scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", list, 3));
                    assertTrue("the second stream never played", Reach.waitFor(scenario, a -> playsOn(a, 0) && playsOn(a, 1), 60_000));
                }
                String before = Reach.read(scenario, PlaybackReviewDeviceTest::at);
                Reach.press(KeyEvent.KEYCODE_MEDIA_PAUSE);
                assertTrue("not paused", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "paused")));
                Reach.press(KeyEvent.KEYCODE_CHANNEL_UP);
                int all = streams;
                assertTrue(streams + " streams: it doesn't play on", Reach.waitFor(scenario, a -> {
                    for (int i = 0; i < all; i++) if (!playsOn(a, i)) return false;
                    return true;
                }, 60_000));
                scenario.onActivity(a -> {
                    assertFalse(all + " streams: still paused", (boolean) Reach.field(a, "paused"));
                    assertFalse((boolean) Reach.field(a, "pausedByPlayer"));
                });
                assertFalse("still on " + before, before.equals(Reach.read(scenario, PlaybackReviewDeviceTest::at)));
                Reach.press(KeyEvent.KEYCODE_MEDIA_PAUSE);
                assertTrue("it can't be paused again", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "paused") && !playsOn(a, 0)));
                Reach.press(KeyEvent.KEYCODE_MEDIA_PLAY);
                assertTrue("it can't be played again", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused") && playsOn(a, 0), 60_000));
            }
            scenario.onActivity(a -> {
                Reach.call(a, "exitSplitScreen", true);
                PanePlayers.stop(a);
            });
        }
    }
}
