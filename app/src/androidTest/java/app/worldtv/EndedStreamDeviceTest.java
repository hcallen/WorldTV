package app.worldtv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.InputStream;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * A stream that plays to its end (a recording, a station whose server closes the connection, a live playlist
 * marked as over) was taken for one that doesn't work: "This channel isn't working right now", counted as failed
 * and, with failed streams hidden, gone from the lists (found in the code audit of 2026-12-17). One that ends after
 * a few seconds still doesn't work. Played here: the tests' own 12-second stream, from a web server on the device
 * itself.
 */
@RunWith(AndroidJUnit4.class)
public class EndedStreamDeviceTest {
    private Runnable putBack;
    private ServerSocket server;
    private java.util.concurrent.ExecutorService workers;

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        server = TestServer.start(r -> {
            String name = r.path.substring(r.path.lastIndexOf('/') + 1);
            try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("hls/muxed/" + name)) {
                String type = name.endsWith(".m3u8") ? "application/vnd.apple.mpegurl" : "video/mp2t";
                return TestServer.reply(200, "Content-Type: " + type + "\r\n", Util.readAll(in, 16 * 1024 * 1024));
            } catch (IOException none) {
                return TestServer.reply(404, "", "");
            }
        }, workers = Executors.newCachedThreadPool());
    }

    @After
    public void restore() throws IOException {
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    /** The tests' recording as a channel with one stream, from the server on this device. */
    private List<Channel> recording() throws IOException {
        Channel recording = new Channel(false, "audit-ended-stream", "A twelve-second recording");
        // The address the server listens on: the device's own, which is ::1 on Android and 127.0.0.1 elsewhere.
        String link = new java.net.URL("http", server.getInetAddress().getHostAddress(), server.getLocalPort(), "/index.m3u8").toString();
        recording.sources.add(new Channel.Source(link, null, null, null, null, false));
        List<Channel> list = new ArrayList<>();
        list.add(recording);
        return list;
    }

    /** Plays it in full screen until its last seconds. */
    private static void playNearlyAll(ActivityScenario<MainActivity> scenario, List<Channel> list) {
        Reach.tv(scenario); // the channel list is there: its arrival doesn't start the player over meanwhile
        scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
        assertTrue("it never played", Reach.waitFor(scenario, a -> position(a) > 3_000, 60_000));
    }

    private static void close(MainActivity a) {
        Reach.call(a, "exitFullscreen");
        Reach.call(Reach.call(a, "active"), "halt", new Object[]{null});
    }

    @Test
    public void aStreamThatPlayedForAWhileThenEndedStartsOverAndIsntCountedAsFailed() throws IOException {
        List<Channel> list = recording();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            playNearlyAll(scenario, list);
            // As if it had played for two minutes by now: a station's stream, or a long recording.
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                Reach.set(pane, "playingSince", (Long) Reach.field(pane, "playingSince") - 120_000);
            });
            assertTrue("it never played to its last seconds", Reach.waitFor(scenario, a -> position(a) > 10_000, 60_000));
            // Its end (12 s), a pause, and from the start again; or given up on.
            boolean[] failed = {false};
            assertTrue("it neither started over nor gave up", Reach.waitFor(scenario, a -> {
                failed[0] = (Boolean) Reach.field(Reach.call(a, "active"), "failed");
                return failed[0] || (playing(a) && position(a) < 5_000);
            }, 60_000));
            scenario.onActivity(a -> {
                TextView status = (TextView) Reach.field(Reach.call(a, "active"), "status");
                assertFalse("taken for a stream that doesn't work: " + status.getText(), failed[0]);
                assertFalse("counted as failed", ((Stats) Reach.field(a, "stats")).recentlyFailed(list.get(0)));
                assertTrue("a message stayed over the picture: " + status.getText(), status.getVisibility() != View.VISIBLE);
                close(a);
            });
        }
    }

    /** Twelve seconds in place of a channel, then the end: that channel doesn't work, as before. */
    @Test
    public void aShortClipThatEndsIsTakenAsNotWorking() throws IOException {
        List<Channel> list = recording();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            playNearlyAll(scenario, list);
            long started = android.os.SystemClock.elapsedRealtime();
            assertTrue("it was neither given up on nor played on",
                    Reach.waitFor(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 60_000));
            // At its first end, nine seconds on, not after being played three more times.
            long took = android.os.SystemClock.elapsedRealtime() - started;
            assertTrue("given up on only after " + took + " ms", took < 20_000);
            scenario.onActivity(a -> {
                assertTrue("not noted as failing", ((Stats) Reach.field(a, "stats")).recentlyFailed(list.get(0)));
                close(a);
            });
        }
    }

    private static ExoPlayer player(MainActivity a) {
        return (ExoPlayer) Reach.field(Reach.call(a, "active"), "player");
    }

    private static boolean playing(MainActivity a) {
        ExoPlayer p = player(a);
        return p != null && p.isPlaying();
    }

    private static long position(MainActivity a) {
        ExoPlayer p = player(a);
        return p != null && p.isPlaying() ? p.getCurrentPosition() : 0;
    }
}
