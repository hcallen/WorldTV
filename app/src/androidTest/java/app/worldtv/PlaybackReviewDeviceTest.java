package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.media.AudioManager;
import android.view.KeyEvent;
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
    private final List<String> asked = java.util.Collections.synchronizedList(new ArrayList<>());
    private final BooleanSupplier network = MainActivity.network;
    private final long networkLookMs = MainActivity.networkLookMs;

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        server = PanePlayers.serve("hls/muxed", workers = Executors.newCachedThreadPool(), path -> {
            asked.add(path);
            return there.get();
        });
    }

    @After
    public void restore() throws IOException {
        MainActivity.network = network;
        MainActivity.networkLookMs = networkLookMs;
        server.close();
        workers.shutdownNow();
        putBack.run();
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
        List<Channel> list = recording("audit-network-back");
        AtomicBoolean online = new AtomicBoolean(false);
        MainActivity.network = online::get;
        MainActivity.networkLookMs = 500;
        there.set(false);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up", Reach.waitFor(scenario, a -> {
                Object pane = Reach.call(a, "active");
                return (boolean) Reach.field(pane, "failed") && (boolean) Reach.field(pane, "failedOffline");
            }, 90_000));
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
        AtomicBoolean online = new AtomicBoolean(true);
        MainActivity.network = online::get;
        MainActivity.networkLookMs = 500;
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
                assertFalse("they weren't started again", (boolean) Reach.field(panes[0], "failed") || (boolean) Reach.field(panes[1], "failed"));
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
}
