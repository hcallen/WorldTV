package app.worldtv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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
import java.util.concurrent.Executors;

/**
 * A stream that fails leaves two lines in Diagnostics (owner, 2026-12-26): what happened in plain words, then the
 * player's own name for it, as before. Played here from a web server on the device itself: an address that answers
 * with a web page labelled as a playlist (what the owner's channel did), and one that isn't there.
 */
@RunWith(AndroidJUnit4.class)
public class PlainErrorDeviceTest {
    private Runnable putBack;
    private ServerSocket server;
    private java.util.concurrent.ExecutorService workers;

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        server = TestServer.start(r -> r.path.endsWith("never.m3u8") && !goneNow ? neverAnswers() : r.path.endsWith("refuses.m3u8") ? refusesSlowly() : r.path.endsWith("page.m3u8")
                ? TestServer.reply(200, "Content-Type: application/vnd.apple.mpegurl\r\n", "<html><body><h1>404 Not Found</h1></body></html>\n")
                : TestServer.reply(404, "", ""), workers = Executors.newCachedThreadPool());
    }

    /** What never answered is gone now. */
    private volatile boolean goneNow;

    /** Three seconds for each refusal: the player, which asks four times, hasn't given up yet at the limit. */
    private static byte[] refusesSlowly() {
        android.os.SystemClock.sleep(3_000);
        return TestServer.reply(403, "", "");
    }

    /** Takes the request and says nothing for as long as the test runs. */
    private static byte[] neverAnswers() throws IOException {
        try {
            Thread.sleep(120_000);
        } catch (InterruptedException e) {
            // the test is over
        }
        throw new IOException("Nothing to say");
    }

    /**
     * A stream given up at "Give up on a stream after" says that it took too long, one that fails by itself that it
     * may be offline or blocked (owner, 2026-12-28). With two streams, one of each, waiting longer can still help.
     * With the time it has by default: at 10 seconds a stream that sends nothing had all of it anyway, at 15 it was
     * given up 3 seconds early and said not to work (owner's log, the same day).
     */
    @Test
    public void aStreamThatTookTooLongSaysSoAndOneThatIsGoneSaysItMayBeOffline() throws Exception {
        Runnable limit = Reach.keep(Reach.prefs("worldtv"), "set_stallSecs");
        Reach.prefs("worldtv").edit().remove("set_stallSecs").commit();
        Channel slow = PanePlayers.channel(server, "audit-says-slow.us", "Never answers", "never.m3u8");
        Channel gone = PanePlayers.channel(server, "audit-says-gone.us", "Isn't there", "gone.m3u8");
        Channel both = PanePlayers.channel(server, "audit-says-both.us", "One of each", "never.m3u8");
        both.sources.add(gone.sources.get(0));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            says(scenario, slow, "This channel took too long to load.\nSee ");
            says(scenario, gone, "This channel isn't working right now.\nIt may be offline or blocked in your region.\n");
            says(scenario, both, "This channel took too long to load.\nSee ");
            scenario.onActivity(PanePlayers::stop);
        } finally {
            limit.run();
        }
    }

    /** One that never answers while no name can be looked up is held up by the network, not slow itself (audit, 2026-12-31). */
    @Test
    public void aSilentStreamWhileTheLineIsDownIsTheNetworksDoing() throws Exception {
        Runnable limit = Reach.keep(Reach.prefs("worldtv"), "set_stallSecs");
        Reach.prefs("worldtv").edit().putString("set_stallSecs", "10").commit();
        java.util.function.Predicate<String> internet = MainActivity.internet;
        MainActivity.internet = host -> false;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            says(scenario, PanePlayers.channel(server, "audit-line-down.us", "Never answers", "never.m3u8"), "Network issues detected.");
            scenario.onActivity(PanePlayers::stop);
        } finally {
            MainActivity.internet = internet;
            limit.run();
        }
    }

    /** The backup stream is tried as soon as it always was, not after all the time a last stream gets (owner, 2026-12-28). */
    @Test
    public void theBackupStreamDoesntWaitForASilentOnesFullTime() throws Exception {
        Runnable limit = Reach.keep(Reach.prefs("worldtv"), "set_stallSecs");
        Reach.prefs("worldtv").edit().putString("set_stallSecs", "40").commit(); // left after 20 seconds
        java.util.concurrent.ExecutorService others = Executors.newCachedThreadPool();
        try (ServerSocket good = PanePlayers.serve("hls/muxed", others);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel c = PanePlayers.channel(server, "audit-backup-early.us", "Silent, with a backup", "never.m3u8");
            c.sources.add(PanePlayers.channel(good, "x", "x", "index.m3u8").sources.get(0));
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(c), 0, true));
            assertTrue("the backup never played, or only after the first had all its time", Reach.waitFor(scenario, PanePlayers::playing, 32_000));
            scenario.onActivity(a -> assertEquals(1, (int) Reach.field(Reach.call(a, "active"), "sourceIndex")));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            limit.run();
            others.shutdownNow();
        }
    }

    /** A server that refuses, but takes its time over it, is no slow stream (found in the review of 2026-12-28). */
    @Test
    public void aStreamThatIsRefusedSlowlyIsntSaidToTakeTooLong() throws Exception {
        Runnable limit = Reach.keep(Reach.prefs("worldtv"), "set_stallSecs");
        Reach.prefs("worldtv").edit().putString("set_stallSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            says(scenario, PanePlayers.channel(server, "audit-says-refused.us", "Refuses slowly", "refuses.m3u8"),
                    "This channel isn't working right now.\nIt may be offline or blocked in your region.");
            assertTrue("the limit wasn't what ended it:\n" + Reach.logged(), Reach.waitUntil(() -> Reach.logged().matches("(?s).*No data arrives: giving up on this stream  \\[Channel: Refuses slowly · Stream ID: audit-says-refused.us · Stream URL: \\S+ · Status code: \\d{3}\\]\n.*"), 5_000));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            limit.run();
        }
    }

    /**
     * What failed before a stream had played for a while is forgotten when WorldTV was left and comes back, as when it
     * breaks while it plays (found in the review of 2026-12-28): the slow stream of back then is tried again, and
     * what is said goes by how the streams fail now.
     */
    @Test
    public void aSlowStreamOfBeforeIsForgottenWhenWorldTvComesBack() throws Exception {
        Runnable limit = Reach.keep(Reach.prefs("worldtv"), "set_stallSecs");
        Reach.prefs("worldtv").edit().putString("set_stallSecs", "10").commit();
        java.util.concurrent.ExecutorService others = Executors.newCachedThreadPool();
        ServerSocket good = PanePlayers.serve("hls/muxed", others);
        Channel c = PanePlayers.channel(server, "audit-slow-then-back.us", "Slow, then back", "never.m3u8");
        c.sources.add(PanePlayers.channel(good, "x", "x", "index.m3u8").sources.get(0));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(c), 0, true));
            assertTrue("its second stream never played", Reach.waitFor(scenario, PanePlayers::playing, 40_000));
            scenario.onActivity(a -> {
                assertTrue("the first wasn't slow", (Boolean) Reach.field(Reach.call(a, "active"), "failedSlow"));
                PlaybackReviewDeviceTest.playedAMinute(Reach.call(a, "active"));
            });
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            good.close(); // both are gone now
            goneNow = true;
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            says(scenario, "This channel isn't working right now.\nIt may be offline or blocked in your region.", c.name);
            scenario.onActivity(PanePlayers::stop);
        } finally {
            limit.run();
            good.close();
            others.shutdownNow();
        }
    }

    private static void says(ActivityScenario<MainActivity> scenario, Channel c, String start) {
        scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(c), 0, true));
        says(scenario, start, c.name);
    }

    private static void says(ActivityScenario<MainActivity> scenario, String start, String name) {
        assertTrue(name + ": never given up", Reach.waitFor(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 60_000));
        String text = Reach.read(scenario, a -> ((android.widget.TextView) Reach.field(Reach.call(a, "active"), "status")).getText().toString());
        assertTrue(name + " says: " + text, text.startsWith(start));
    }

    @After
    public void restore() throws IOException {
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    /** iptv-org lists a few rtsp streams, and a link of one's own can be Smooth Streaming: starting one closed the app (audit of 2026-12-29). */
    @Test
    public void aStreamOfAKindNothingHerePlaysFailsLikeAnyOther() throws Exception {
        Channel rtsp = new Channel(false, "audit-rtsp.us", "Of another kind");
        rtsp.sources.add(new Channel.Source("rtsp://127.0.0.1/live", null, null, null, null, false));
        Channel smooth = PanePlayers.channel(server, "audit-smooth.us", "Smooth Streaming", "live.ism/Manifest");
        java.util.concurrent.ExecutorService others = Executors.newCachedThreadPool();
        try (ServerSocket good = PanePlayers.serve("hls/muxed", others);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            says(scenario, rtsp, "This channel isn't working right now.");
            says(scenario, smooth, "This channel isn't working right now.");
            Channel both = new Channel(false, "audit-rtsp-first.us", "Another kind first");
            both.sources.add(rtsp.sources.get(0));
            both.sources.add(PanePlayers.channel(good, "x", "x", "index.m3u8").sources.get(0));
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(both), 0, true));
            assertTrue("the next stream never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            others.shutdownNow();
        }
    }

    @Test
    public void anErrorPageInPlaceOfAPlaylistIsToldInPlainWordsAndByThePlayersName() throws Exception {
        told("audit-plain-page.us", "A page for a playlist", "page.m3u8",
                "The stream's server sent something that isn't a playlist, often an error page: the stream is probably off at its source",
                "Error ERROR_CODE_PARSING_MANIFEST_MALFORMED, ParserException", "");
    }

    @Test
    public void aStreamThatIsGoneIsToldInPlainWordsAndByThePlayersName() throws Exception {
        told("audit-plain-gone.us", "A stream that is gone", "gone.m3u8",
                "The stream is no longer at its address (HTTP 404)", "Error ERROR_CODE_IO_BAD_HTTP_STATUS", " · Status code: 404");
    }

    /**
     * A stream's error is its own: when the next stream is started just as the one before it fails, the player still
     * has that failure to tell, and told it of the next stream, which was then given up or loaded again for nothing
     * and got the error in the log under its name (found 2026-12-26). Here it is made to happen: the failing stream
     * starts and the good one follows in one go, the screen's thread kept busy between them until the first has failed.
     */
    @Test
    public void anErrorOfTheStreamBeforeIsntToldOfTheNextOne() throws Exception {
        java.util.concurrent.ExecutorService others = Executors.newCachedThreadPool();
        ServerSocket good = PanePlayers.serve("hls/muxed", others);
        List<Channel> fails = new ArrayList<>(), plays = new ArrayList<>();
        fails.add(PanePlayers.channel(server, "audit-late-page.us", "A page before", "page.m3u8"));
        plays.add(PanePlayers.channel(good, "audit-late-good.us", "A good one after", "index.m3u8"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "play", fails, 0, true);
                android.os.SystemClock.sleep(3000); // it fails meanwhile (not on this thread), which nobody here has heard yet
                Reach.call(a, "play", plays, 0, true);
            });
            assertTrue("the good stream never played:\n" + Reach.logged(), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            android.os.SystemClock.sleep(1000); // the log is written on a thread of its own
            String about = java.util.Arrays.stream(Reach.logged().split("\n")).filter(l -> l.contains("[Channel: A good one after")).reduce("", (x, y) -> x + "\n" + y);
            assertFalse("the error of the stream before is in the log as the good one's:" + about, about.matches("(?s).*(Error |isn't a playlist|Reloading|giving up).*"));
            assertTrue("the good stream's own lines are missing:" + about, about.contains("TV: loading stream 1 of 1") && about.contains("Plays after"));
            assertFalse("the good stream counts as failed", Reach.read(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed")));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            good.close();
            others.shutdownNow();
        }
    }

    /** Plays the file as a channel's only stream and waits for both lines, the plain one right before the player's. */
    private void told(String id, String name, String file, String plain, String players, String status) throws Exception {
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, id, name, file));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up on the stream", Reach.waitFor(scenario,
                    a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 60_000));
            String[] log = {""};
            // The line where it starts loading and the player's own line name the stream: its id and address (owner, 2026-12-26).
            String stream = "  [Channel: " + name + " · Stream ID: " + id + " · Stream URL: " + list.get(0).sources.get(0).url;
            String wanted = plain + "  [Channel: " + name + "]\n", after = players + stream + status + "]\n";
            boolean both = Reach.waitUntil(() -> { // the log is written on a thread of its own
                log[0] = Reach.logged();
                int at = log[0].indexOf(wanted);
                // The line after the plain one is the player's own: the same moment, the same channel.
                return log[0].replace("1 of 1, in low memory mode", "1 of 1").contains("TV: loading stream 1 of 1" + stream + "]\n") && at >= 0 && log[0].substring(at + wanted.length()).replaceFirst("^[^\\n]*?(?=Error )", "").startsWith(after);
            }, 10_000);
            String about = java.util.Arrays.stream(log[0].split("\n")) // String.lines() came with Android 14
                    .filter(l -> l.contains("[Channel: " + name)).reduce("", (x, y) -> x + "\n" + y);
            assertTrue("the lines about it:" + about, both);
            scenario.onActivity(PanePlayers::stop);
        }
    }
}
