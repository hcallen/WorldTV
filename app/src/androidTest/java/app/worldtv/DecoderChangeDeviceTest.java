package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.util.Log;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * From a channel with interlaced pictures (1080i) to one without (720p), and back. A pane's player kept its video
 * decoder from channel to channel, and a MediaTek one (Google TV Streamer) can take the new channel's first pictures
 * and never give one back: the channel was given up as not working, and played when it was chosen again (owner's
 * log, 2026-12-28).
 */
@RunWith(AndroidJUnit4.class)
public class DecoderChangeDeviceTest {
    private static final int TIMES = 12;
    /** Too short for a stuck decoder to have been started again meanwhile, 4 seconds into the wait. */
    private static final long SOON_MS = 4_000;

    private Runnable putBack;
    private ServerSocket server;
    private ExecutorService workers;

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        long began = SystemClock.elapsedRealtime();
        server = PanePlayers.serve("hls/scan", workers = Executors.newCachedThreadPool(), path -> true, name ->
                name.equals("live.m3u8") ? PanePlayers.live(SystemClock.elapsedRealtime() - began, 0, true).replace("s0", "p") : null);
    }

    @After
    public void restore() throws IOException {
        WholePictures.renewsAfterInterlaced = true;
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    /** @return how long until it plays with a picture of this height, or -1 when it doesn't within that long */
    private static long plays(ActivityScenario<MainActivity> scenario, Channel c, int height, long within) {
        long from = SystemClock.elapsedRealtime();
        scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(c), 0, true));
        boolean there = Reach.waitFor(scenario, a -> PanePlayers.playing(a) && PanePlayers.player(a).getVideoSize().height == height, within);
        return there ? SystemClock.elapsedRealtime() - from : -1;
    }

    @Test
    public void aChannelPlaysAfterOneWithInterlacedPictures() throws IOException {
        Channel interlaced = PanePlayers.channel(server, "scan-i.us", "Interlaced", "interlaced.m3u8");
        Channel whole = PanePlayers.channel(server, "scan-p.us", "Not interlaced", "progressive.m3u8");
        List<String> stuck = new ArrayList<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (int i = 0; i < TIMES; i++) {
                long a = plays(scenario, interlaced, 1080, SOON_MS);
                SystemClock.sleep(i % 4 * 300L); // changed at once, or after a moment
                long b = plays(scenario, whole, 720, SOON_MS);
                Log.i("DecoderChange", i + ": interlaced after " + a + " ms, then the other after " + b + " ms");
                if (a < 0) stuck.add("the interlaced one, time " + i);
                if (b < 0) stuck.add("the one after it, time " + i);
            }
            scenario.onActivity(PanePlayers::stop);
        }
        assertEquals("channels that never showed a picture", Collections.emptyList(), stuck);
    }

    /**
     * A decoder that gets stuck all the same is started again, well before the stream is given up at 15 seconds. The
     * stream is live, with a new piece every 2 seconds: it never stands still, and was given up (found in the review of
     * 2026-12-28). On a TV whose decoder doesn't get stuck, the channel just plays.
     */
    @Test
    public void aStuckDecoderIsStartedAgain() throws IOException {
        String name = "Live " + Long.toString(System.nanoTime(), 36); // the log may hold an earlier run's
        Channel interlaced = PanePlayers.channel(server, "scan-i.us", "Interlaced", "interlaced.m3u8");
        Channel live = PanePlayers.channel(server, "scan-live.us", name, "live.m3u8");
        WholePictures.renewsAfterInterlaced = false;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the interlaced one never played", plays(scenario, interlaced, 1080, 15_000) >= 0);
            long after = plays(scenario, live, 720, 13_000);
            Log.i("DecoderChange", "live, without a decoder of its own: after " + after + " ms");
            assertTrue("it never played; the log:\n" + Reach.logged(), after >= 0);
            // The Streamer's gets stuck every time; another TV may be slow to show its first picture, which is no fault.
            if (PanePlayers.hardwareAvcDecoder().startsWith("c2.mtk.")) {
                assertTrue("played after " + after + " ms, but the decoder wasn't started again; the log:\n" + Reach.logged(),
                        Reach.waitUntil(() -> Reach.logged().contains("No picture comes out of the TV's decoder: starting it again  [Channel: " + name + "]"), 2_000));
            }
            scenario.onActivity(PanePlayers::stop);
        }
    }
}
