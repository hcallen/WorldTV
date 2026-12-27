package app.worldtv;

import static org.junit.Assert.assertFalse;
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
        server = TestServer.start(r -> r.path.endsWith("page.m3u8")
                ? TestServer.reply(200, "Content-Type: application/vnd.apple.mpegurl\r\n", "<html><body><h1>404 Not Found</h1></body></html>\n")
                : TestServer.reply(404, "", ""), workers = Executors.newCachedThreadPool());
    }

    @After
    public void restore() throws IOException {
        server.close();
        workers.shutdownNow();
        putBack.run();
    }

    @Test
    public void anErrorPageInPlaceOfAPlaylistIsToldInPlainWordsAndByThePlayersName() throws Exception {
        told("audit-plain-page", "A page for a playlist", "page.m3u8",
                "The stream's server sent something that isn't a playlist, often an error page: the stream is probably off at its source",
                "Error ERROR_CODE_PARSING_MANIFEST_MALFORMED, ParserException");
    }

    @Test
    public void aStreamThatIsGoneIsToldInPlainWordsAndByThePlayersName() throws Exception {
        told("audit-plain-gone", "A stream that is gone", "gone.m3u8",
                "The stream is no longer at its address (HTTP 404)", "Error ERROR_CODE_IO_BAD_HTTP_STATUS, HTTP 404");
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
        fails.add(PanePlayers.channel(server, "audit-late-page", "A page before", "page.m3u8"));
        plays.add(PanePlayers.channel(good, "audit-late-good", "A good one after", "index.m3u8"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "play", fails, 0, true);
                android.os.SystemClock.sleep(3000); // it fails meanwhile (not on this thread), which nobody here has heard yet
                Reach.call(a, "play", plays, 0, true);
            });
            assertTrue("the good stream never played:\n" + Reach.logged(), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            android.os.SystemClock.sleep(1000); // the log is written on a thread of its own
            String about = java.util.Arrays.stream(Reach.logged().split("\n")).filter(l -> l.contains("[A good one after")).reduce("", (x, y) -> x + "\n" + y);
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
    private void told(String id, String name, String file, String plain, String players) throws Exception {
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, id, name, file));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up on the stream", Reach.waitFor(scenario,
                    a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 60_000));
            String[] log = {""};
            // The line where it starts loading and the player's own line name the stream: its id and address (owner, 2026-12-26).
            String stream = "  [" + name + " · " + id + " · " + list.get(0).sources.get(0).url + "]";
            String wanted = plain + "  [" + name + "]\n", after = players + stream;
            boolean both = Reach.waitUntil(() -> { // the log is written on a thread of its own
                log[0] = Reach.logged();
                int at = log[0].indexOf(wanted);
                // The line after the plain one is the player's own: the same moment, the same channel.
                return log[0].contains("TV: loading stream 1 of 1" + stream + "\n") && at >= 0 && log[0].substring(at + wanted.length()).replaceFirst("^[^\\n]*?(?=Error )", "").startsWith(after);
            }, 10_000);
            String about = java.util.Arrays.stream(log[0].split("\n")) // String.lines() came with Android 14
                    .filter(l -> l.contains("[" + name)).reduce("", (x, y) -> x + "\n" + y);
            assertTrue("the lines about it:" + about, both);
            scenario.onActivity(PanePlayers::stop);
        }
    }
}
