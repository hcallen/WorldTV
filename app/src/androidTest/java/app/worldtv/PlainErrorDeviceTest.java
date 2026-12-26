package app.worldtv;

import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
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
            String wanted = plain + "  [" + name + "]\n", after = players + "  [" + name + "]";
            boolean both = Reach.waitUntil(() -> { // the log is written on a thread of its own
                try {
                    JSONArray sessions = Diagnostics.summary().getJSONArray("sessions");
                    StringBuilder all = new StringBuilder();
                    for (int i = 0; i < sessions.length(); i++) all.append(sessions.getJSONObject(i).getString("events")).append('\n');
                    log[0] = all.toString();
                } catch (org.json.JSONException e) {
                    throw new AssertionError(e);
                }
                int at = log[0].indexOf(wanted);
                // The line after the plain one is the player's own: the same moment, the same channel.
                return at >= 0 && log[0].substring(at + wanted.length()).replaceFirst("^[^\\n]*?(?=Error )", "").startsWith(after);
            }, 10_000);
            String about = java.util.Arrays.stream(log[0].split("\n")) // String.lines() came with Android 14
                    .filter(l -> l.contains("[" + name + "]")).reduce("", (x, y) -> x + "\n" + y);
            assertTrue("the lines about it:" + about, both);
            scenario.onActivity(a -> {
                Reach.call(a, "exitFullscreen");
                Reach.call(Reach.call(a, "active"), "halt", new Object[]{null});
            });
        }
    }
}
