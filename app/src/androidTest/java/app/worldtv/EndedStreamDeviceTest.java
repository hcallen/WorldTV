package app.worldtv;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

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
        server = PanePlayers.serve("hls/muxed", workers = Executors.newCachedThreadPool());
    }

    @After
    public void restore() throws IOException {
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    /** The tests' recording as a channel with one stream, from the server on this device. */
    private List<Channel> recording() throws IOException {
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, "audit-ended-stream", "A twelve-second recording", "index.m3u8"));
        return list;
    }

    /** Plays it in full screen until its last seconds. */
    private static void playNearlyAll(ActivityScenario<MainActivity> scenario, List<Channel> list) {
        Reach.tv(scenario); // the channel list is there: its arrival doesn't start the player over meanwhile
        scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
        String[] seen = {"", ""}; // what the player did, each change once, and the last of them
        boolean played = Reach.waitFor(scenario, a -> {
            ExoPlayer p = player(a);
            Object pane = Reach.call(a, "active");
            String now = p == null ? "no player" : "state " + p.getPlaybackState() + (p.isPlaying() ? " playing" : "")
                    + (p.getPlayerError() == null ? "" : " " + p.getPlayerError()) + ((Boolean) Reach.field(pane, "failed") ? " failed" : "")
                    + " \"" + ((TextView) Reach.field(pane, "status")).getText() + "\"";
            if (!now.equals(seen[1])) seen[0] += " | " + (seen[1] = now) + (p == null ? "" : " from " + p.getCurrentPosition() + " ms");
            return position(a) > 3_000;
        }, 60_000);
        assertTrue("it never played:" + seen[0], played); // with what the player did meanwhile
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
