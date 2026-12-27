package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import androidx.media3.common.C;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A stream whose subtitles have a playlist of their own (found 2026-12-26 on three channels that showed a picture,
 * or played a few seconds, then buffered for good): when that playlist puts a break elsewhere than the picture's
 * does, the player waits without end for a subtitle piece and loads no more picture or sound meanwhile. WorldTV
 * plays such a stream on without its subtitles. Played here from a web server on the device: the tests' 12 second
 * stream with subtitles that agree with the picture (subs.m3u8) and with subtitles that count one break more than
 * the picture has had (subs-apart.m3u8), which the player by itself plays for 4 seconds only. And the same stream
 * as a live one, written by the server as it is asked for (live.m3u8, live-apart.m3u8): what the channels were.
 * And a live one whose subtitle pieces aren't there at all (live-gone.m3u8), for the error the player keeps of them.
 */
@RunWith(AndroidJUnit4.class)
public class SubtitlesHoldUpDeviceTest {
    /** Past everything the player loads of the stream with the subtitles apart (two pieces of 2 seconds). */
    private static final long BEYOND_MS = 7_000;
    private static final String LEFT_OUT = "Its subtitles hold the stream up: playing on without them", BACK = "Its subtitles are tried again";
    /** What the log says of a stream that was loaded again or given up ("Stalled: reloading", "Reloading in 2000 ms", "No data arrives: giving up…"). */
    private static final String TROUBLE = "(?is).*(giving up|reloading|None of).*";

    private Runnable putBack;
    private ServerSocket server;
    private ExecutorService workers;
    /** A file the server sends this many ms late, the first time it is asked for; none when null. */
    private volatile String late;
    /** Whether live-turn.m3u8's subtitle pieces are there (yet): without them the player leaves its subtitles and keeps their error. */
    private volatile boolean there;
    /** Part of the names of the channels whose log lines are counted on: the log may hold an earlier run's. */
    private final String run = Long.toString(System.nanoTime(), 36);
    private static final long LATE_MS = 6_000;

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        long began = SystemClock.elapsedRealtime();
        server = PanePlayers.serve("hls/muxed", workers = Executors.newCachedThreadPool(), path -> {
            if (path.endsWith("gone.vtt")) return false; // subtitle pieces that aren't there
            String held = late;
            if (held != null && path.endsWith(held)) {
                late = null;
                SystemClock.sleep(LATE_MS);
            }
            return true;
        }, name -> {
            long at = SystemClock.elapsedRealtime() - began;
            switch (name) {
                case "live.m3u8": return master("live-text.m3u8");
                case "live-apart.m3u8": return master("live-text-apart.m3u8");
                case "live-video.m3u8": return live(at, 0, true);
                case "live-text.m3u8": return live(at, 0, false);
                case "live-text-apart.m3u8": return live(at, 1, false);
                case "live-gone.m3u8": return master("live-text-gone.m3u8");
                case "live-text-gone.m3u8": return live(at, 0, false).replace("none.vtt", "gone.vtt");
                case "live-turn.m3u8": return master("live-text-turn.m3u8");
                case "live-text-turn.m3u8": return there ? live(at, 0, false) : live(at, 0, false).replace("none.vtt", "gone.vtt");
                default: return null;
            }
        });
    }

    private static String master(String subtitles) {
        return "#EXTM3U\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"subs\",NAME=\"English\",DEFAULT=YES,AUTOSELECT=YES,LANGUAGE=\"en\",URI=\"" + subtitles + "\"\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=300000,RESOLUTION=160x96,CODECS=\"avc1.42c00b,mp4a.40.2\",SUBTITLES=\"subs\"\nlive-video.m3u8\n";
    }

    /**
     * The tests' stream as a live one: its six pieces of 2 seconds over and over, four listed at a time and one more
     * every 2 seconds, with a break (a discontinuity) before each round's first piece.
     *
     * @param at    how long the server has been up, in ms
     * @param apart how many breaks more than there were this playlist says it has had
     * @param video the picture's playlist, or else the subtitles' (the same empty piece each time)
     */
    private static String live(long at, int apart, boolean video) {
        long first = at / 2000;
        StringBuilder b = new StringBuilder("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:" + first
                + "\n#EXT-X-DISCONTINUITY-SEQUENCE:" + (first / 6 + apart) + "\n");
        for (long i = first; i < first + 4; i++) {
            if (i > first && i % 6 == 0) b.append("#EXT-X-DISCONTINUITY\n");
            b.append("#EXTINF:2.000000,\n").append(video ? "s0" + i % 6 + ".ts" : "none.vtt").append('\n');
        }
        return b.toString();
    }

    @After
    public void restore() throws IOException {
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    private static boolean textOff(MainActivity a) {
        return PanePlayers.player(a).getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT);
    }

    /** Plays the file as a channel's only stream, in full screen. */
    private void play(ActivityScenario<MainActivity> scenario, String id, String name, String file) throws IOException {
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, id, name, file));
        Reach.tv(scenario);
        scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
    }

    /** Waits for the stream to play past this point, for at most that long; says where it got to when it doesn't. */
    private static void playsPast(ActivityScenario<MainActivity> scenario, long ms, String name, long within) {
        long[] at = {0};
        boolean there = Reach.waitFor(scenario, a -> {
            ExoPlayer p = PanePlayers.player(a);
            if (p != null) at[0] = Math.max(at[0], p.getCurrentPosition());
            return at[0] >= ms;
        }, within);
        assertTrue(name + " got to " + at[0] + " ms only; the log:\n" + about(name), there);
    }

    private static String about(String name) {
        return java.util.Arrays.stream(Reach.logged().split("\n")).filter(l -> l.contains("[" + name)).reduce("", (x, y) -> x + "\n" + y);
    }

    @Test
    public void aStreamHeldUpByItsSubtitlesPlaysOnWithoutThem() throws Exception {
        String name = "Subtitles apart";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            play(scenario, "subs-apart", name, "subs-apart.m3u8");
            // 4 seconds of playing, 4 of standing still, 3 more of playing. Loaded again each time it stalls, as
            // WorldTV does with any stream, it gets there too, but after two waits of 12 seconds.
            playsPast(scenario, BEYOND_MS, name, 22_000);
            assertTrue("the subtitles are still chosen", Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            assertTrue("the log doesn't say why:\n" + about(name), Reach.waitUntil(() -> about(name).contains(LEFT_OUT + "  [" + name + "]"), 5_000));
            assertFalse("it was given up or loaded again meanwhile:\n" + about(name), about(name).matches(TROUBLE));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * A live stream too, as the channels were: what is loaded of it is counted from the start of its playlist, which
     * moves on every 2 seconds here, so by where the loaded part ends it never stood still.
     */
    @Test
    public void aLiveStreamHeldUpByItsSubtitlesPlaysOnWithoutThem() throws Exception {
        String name = "Live subtitles apart";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            play(scenario, "live-apart", name, "live-apart.m3u8");
            // Well before the 12 seconds after which a stream that stalls is loaded again.
            assertTrue("its subtitles weren't left out:\n" + about(name), Reach.waitUntil(() -> about(name).contains(LEFT_OUT + "  [" + name + "]"), 20_000));
            assertTrue(Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            // It plays on from there: three looks, 2 seconds apart, more than the player had loaded when it stood still.
            for (int look = 0; look < 3; look++) {
                assertTrue("it doesn't play on (look " + look + "):\n" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 6_000));
                SystemClock.sleep(2_000);
            }
            assertFalse("it was given up or loaded again meanwhile:\n" + about(name), about(name).matches(TROUBLE));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** The error the player's text renderer has kept of a subtitle stream, or null. */
    private static Object keptTextError(MainActivity a) {
        ExoPlayer p = PanePlayers.player(a);
        try {
            for (int i = 0; p != null && i < p.getRendererCount(); i++) {
                if (p.getRenderer(i) instanceof androidx.media3.exoplayer.text.TextRenderer) return WholePictures.KEPT_TEXT_ERROR.get(p.getRenderer(i));
            }
            return null;
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * A subtitle error of the stream before doesn't hold the next stream up. The player keeps the first error a
     * subtitle stream had and, with one kept, waits for subtitles that have nothing to show: after a stream whose
     * subtitle pieces couldn't be loaded, the next one in the same pane (with quiet subtitles, as a music channel's)
     * showed its picture, went on loading and never played, until it was given up after 15 seconds (found
     * 2026-12-27 in the owner's log). Here it plays at once, with its subtitles.
     */
    @Test
    public void aSubtitleErrorOfTheStreamBeforeDoesntHoldTheNextOneUp() throws Exception {
        String before = "Subtitles gone " + run, name = "Quiet subtitles after " + run;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            play(scenario, "subs-gone", before, "live-gone.m3u8");
            assertTrue("the stream before never played:\n" + about(before), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            // After four tries at a subtitle piece (some 3 seconds) the player leaves those subtitles, and keeps the error.
            assertTrue("the player kept no error of the subtitles that aren't there", Reach.waitFor(scenario, a -> keptTextError(a) != null, 30_000));

            List<Channel> list = new ArrayList<>();
            list.add(PanePlayers.channel(server, "subs-quiet-after", name, "live.m3u8"));
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            // The error is forgotten as the stream starts, not a second later when it is first looked at.
            Reach.taken(scenario);
            assertEquals("the error of the stream before is still kept", null, Reach.read(scenario, SubtitlesHoldUpDeviceTest::keptTextError));
            // Well before the 15 seconds after which it was given up.
            boolean played = Reach.waitUntil(() -> about(name).contains("Plays after"), 10_000);
            assertTrue("it doesn't play:\n" + about(name), played);
            assertTrue("it stopped again:\n" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 6_000));
            assertFalse("it counts as failed", Reach.read(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed")));
            assertTrue("its subtitles, which are fine, aren't chosen",
                    Reach.read(scenario, a -> MainActivity.ownSubtitlesChosen(PanePlayers.player(a).getCurrentTracks())));
            assertFalse("its subtitles were left out", Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            assertFalse(about(name), about(name).contains(LEFT_OUT));
            assertFalse("it was given up or loaded again meanwhile:\n" + about(name), about(name).matches(TROUBLE));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * Nor does a subtitle error that is over hold up the stream it was in. The player leaves subtitles whose pieces
     * can't be loaded and keeps their error; when they are chosen again later (left out and brought back, as
     * WorldTV does itself) and have nothing to show just then, the player waited for them for good, though they
     * load fine by now. While a stream buffers, WorldTV has the kept error forgotten every second.
     */
    @Test
    public void aSubtitleErrorThatIsOverDoesntHoldItsOwnStreamUp() throws Exception {
        String name = "Subtitles there again " + run;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            play(scenario, "subs-turn", name, "live-turn.m3u8");
            assertTrue("it never played:\n" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            assertTrue("the player kept no error of the subtitles that aren't there", Reach.waitFor(scenario, a -> keptTextError(a) != null, 30_000));
            there = true; // from now on the subtitle pieces load
            scenario.onActivity(a -> PanePlayers.player(a).setTrackSelectionParameters(PanePlayers.player(a).getTrackSelectionParameters()
                    .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()));
            SystemClock.sleep(1_000);
            scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "bringSubtitlesBack"));
            assertTrue("its subtitles weren't chosen again", Reach.waitFor(scenario,
                    a -> !textOff(a) && MainActivity.ownSubtitlesChosen(PanePlayers.player(a).getCurrentTracks()), 5_000));
            // It plays on: four looks, 2 seconds apart; held up, it would stand still within a moment and for good.
            for (int look = 0; look < 4; look++) {
                SystemClock.sleep(2_000);
                assertTrue("it doesn't play on (look " + look + "):\n" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 3_000));
            }
            assertFalse("its subtitles were left out", Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            assertFalse("it was given up or loaded again meanwhile:\n" + about(name), about(name).matches(TROUBLE));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * The other way round: subtitles that keep up with the picture stay chosen, and nothing is said about them, also
     * while the stream waits a moment for a slow piece of its picture (its third, 6 seconds late: about 2 seconds of
     * standing still once the 4 seconds before it have played).
     */
    @Test
    public void subtitlesThatKeepUpStay() throws Exception {
        String name = "Subtitles in step";
        late = "s02.ts";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            play(scenario, "subs-in-step", name, "subs.m3u8");
            playsPast(scenario, BEYOND_MS, name, 40_000);
            assertTrue("it never waited for the late piece:\n" + about(name), Reach.waitUntil(() -> about(name).contains("Buffered for "), 5_000));
            assertTrue("its subtitles, with a playlist of their own, aren't chosen",
                    Reach.read(scenario, a -> MainActivity.ownSubtitlesChosen(PanePlayers.player(a).getCurrentTracks())));
            assertFalse(Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            assertFalse(about(name), about(name).contains(LEFT_OUT));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * Left out, they are tried again after a minute of playing for someone who has captions on, and at once when
     * captions are turned on by hand; with captions off they stay out, and a second time left out they do too.
     */
    @Test
    public void subtitlesLeftOutComeBackForSomeoneWithCaptionsOn() throws Exception {
        String name = "Subtitles back";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            play(scenario, "subs-back", name, "live.m3u8"); // live: it plays for as long as this takes
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            // As after a standstill a minute ago, captions off (whatever the TV's own caption switch says).
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                ExoPlayer p = PanePlayers.player(a);
                Reach.set(pane, "captionsOn", false);
                p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
                Reach.set(pane, "subtitlesLeftOut", true);
                Reach.set(pane, "subtitlesLeftOutTimes", 1);
                Reach.set(pane, "subtitlesLeftOutAt", SystemClock.elapsedRealtime() - StallWatch.SUBTITLES_BACK_MS - 1_000);
            });
            SystemClock.sleep(2_500); // more than two of the checks made every second while it plays
            assertTrue("back with captions off, where nobody reads them", Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            // Left out twice already: they stay out, captions on or not.
            scenario.onActivity(a -> {
                Reach.set(Reach.call(a, "active"), "subtitlesLeftOutTimes", 2);
                Reach.set(Reach.call(a, "active"), "captionsOn", true);
            });
            SystemClock.sleep(2_500);
            assertTrue("back after being left out twice", Reach.read(scenario, SubtitlesHoldUpDeviceTest::textOff));
            // Left out once, captions on: back within a check or two.
            scenario.onActivity(a -> Reach.set(Reach.call(a, "active"), "subtitlesLeftOutTimes", 1));
            assertTrue("not back after a minute with captions on", Reach.waitFor(scenario, a -> !textOff(a), 3_000));
            assertEquals(false, Reach.read(scenario, a -> Reach.field(Reach.call(a, "active"), "subtitlesLeftOut")));
            assertTrue(about(name), Reach.waitUntil(() -> about(name).contains(BACK + "  [" + name + "]"), 5_000));
            // Left out just now, and captions turned on by hand: back at once, not in a minute.
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                ExoPlayer p = PanePlayers.player(a);
                p.setTrackSelectionParameters(p.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
                Reach.set(pane, "subtitlesLeftOut", true);
                Reach.set(pane, "subtitlesLeftOutAt", SystemClock.elapsedRealtime());
                Reach.set(pane, "captionsOn", false);
                Reach.call(pane, "setCaptions", true);
                assertFalse("not back when captions were turned on", textOff(a));
            });
            scenario.onActivity(PanePlayers::stop);
        }
    }
}
