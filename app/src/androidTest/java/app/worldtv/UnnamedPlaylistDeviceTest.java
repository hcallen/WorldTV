package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A stream that is an HLS playlist though its address doesn't say so (no ".m3u8": ".../streams/3/hls") plays (found
 * 2026-12-27: a channel of the owner's failed as ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, UnrecognizedInputFormatException,
 * while its address answered a good playlist). Played here from a web server on the device itself, which sends the
 * folder's playlist at "/hls" and a web page at "/page". A guess that was wrong doesn't stick, and a stream that has
 * played isn't guessed about.
 */
@RunWith(AndroidJUnit4.class)
public class UnnamedPlaylistDeviceTest {
    private Runnable putBack;
    private ServerSocket server;
    private java.util.concurrent.ExecutorService workers;
    /** How often the playlist's address was asked for. */
    private final AtomicInteger asked = new AtomicInteger();
    /** Part of each channel's name: the log may hold lines of an earlier run. */
    private final String run = Long.toString(System.nanoTime(), 36);

    @Before
    public void serve() throws IOException {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu();
        MainActivity.UNNAMED_PLAYLISTS.clear(); // what an earlier test found out
        String playlist;
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("hls/muxed/index.m3u8")) {
            playlist = new String(Util.readAll(in, 1 << 20), StandardCharsets.UTF_8);
        }
        server = PanePlayers.serve("hls/muxed", workers = Executors.newCachedThreadPool(), path -> true, name -> {
            if (name.equals("hls")) asked.incrementAndGet();
            return name.equals("hls") ? playlist : name.equals("page") ? "<html><body><h1>It works!</h1></body></html>\n" : null;
        });
    }

    @After
    public void restore() throws IOException {
        server.close();
        workers.shutdownNow();
        MainActivity.UNNAMED_PLAYLISTS.clear();
        putBack.run();
    }

    /** The lines of the log about the channel of that name. */
    private static String about(String name) {
        return java.util.Arrays.stream(Reach.logged().split("\n")).filter(l -> l.contains("[" + name)).reduce("", (x, y) -> x + "\n" + y);
    }

    private static int times(String text, String part) {
        return text.split(java.util.regex.Pattern.quote(part), -1).length - 1;
    }

    /**
     * Read as a media file it isn't recognized; it is then loaded as a playlist and plays, with one line in the log
     * that says so and none about an error. Started again, it is taken for a playlist at once: its address is asked
     * for as a playlist only, and nothing is tried twice.
     */
    @Test
    public void aPlaylistWhoseAddressDoesntSayItIsOnePlaysAndIsKnownNextTime() throws Exception {
        String name = "A playlist by another name " + run;
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, "audit-unnamed-hls", name, "hls"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played:" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            assertFalse("it counts as failed", Reach.read(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed")));
            String[] log = {""};
            String tried = "trying it as a playlist";
            boolean told = Reach.waitUntil(() -> { // the log is written on a thread of its own
                log[0] = about(name);
                return log[0].contains(tried) && log[0].contains("Plays after");
            }, 10_000);
            assertTrue("no line about its first start:" + log[0], told);
            assertEquals("tried as a playlist once:" + log[0], 1, times(log[0], tried));
            assertEquals("loaded as a file, then as a playlist:" + log[0], 2, times(log[0], "TV: loading stream 1 of 1"));
            assertFalse("an error is in the log for a stream that plays:" + log[0], log[0].matches("(?s).*(Error |Reloading|isn't |neither ).*"));
            // The line names the stream, as the one where it starts loading does.
            assertTrue(log[0], log[0].contains(tried + ", which its address doesn't say it is  [" + name + " · audit-unnamed-hls · "
                    + list.get(0).sources.get(0).url + "]"));

            // Once more: it is a playlist from the start.
            scenario.onActivity(PanePlayers::stop);
            int before = asked.get();
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played again:" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            told = Reach.waitUntil(() -> {
                log[0] = about(name);
                return times(log[0], "Plays after") == 2;
            }, 10_000);
            assertTrue("no line about its second start:" + log[0], told);
            assertEquals("tried as a playlist again though it is known to be one:" + log[0], 1, times(log[0], tried));
            assertEquals("loaded twice at its second start:" + log[0], 3, times(log[0], "TV: loading stream 1 of 1"));
            assertEquals("its address was asked for more than the once a playlist that has ended takes", 1, asked.get() - before);
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * What is neither a media file nor a playlist (a web page here) still fails, after one try as a playlist, and
     * the log says it is neither, before the player's own line.
     */
    @Test
    public void whatIsNeitherAFileNorAPlaylistIsToldAsNeither() throws Exception {
        String name = "A page by no name " + run;
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, "audit-unnamed-page", name, "page"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up on the stream:" + about(name), Reach.waitFor(scenario,
                    a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 60_000));
            String[] log = {""};
            String neither = "The stream's server sent neither a media file WorldTV plays nor a playlist  [" + name + "]\n";
            boolean told = Reach.waitUntil(() -> {
                log[0] = about(name) + "\n";
                int at = log[0].indexOf(neither);
                // The line after the plain one is the player's own: the same moment, the same channel.
                return at >= 0 && log[0].substring(at + neither.length()).replaceFirst("^[^\\n]*?(?=Error )", "")
                        .startsWith("Error ERROR_CODE_PARSING_MANIFEST_MALFORMED, ParserException  [" + name + " · audit-unnamed-page · ");
            }, 10_000);
            assertTrue("the lines about it:" + log[0], told);
            assertEquals("tried as a playlist once:" + log[0], 1, times(log[0], "trying it as a playlist"));
            assertFalse("it is still taken for a playlist", MainActivity.UNNAMED_PLAYLISTS.containsKey(list.get(0).sources.get(0).url));
            assertTrue("the try as a playlist comes before it is given up:" + log[0],
                    log[0].indexOf("trying it as a playlist") < log[0].indexOf(neither));
            assertFalse("the plain line for a named playlist is there too:" + log[0], log[0].contains("isn't a playlist"));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * A channel of one's own with such an address (owner, 2026-12-27: "make sure that it supports adding your own
     * streams when the stream url doesn't end in .m3u8"): given to the companion website as a link, it is one channel
     * in My channels with that very address, and it plays.
     */
    @Test
    public void anOwnChannelWhoseAddressDoesntSayItIsAPlaylistIsAddedAndPlays() throws Exception {
        String name = "Own unnamed " + run;
        String link = PanePlayers.channel(server, "", "", "hls").sources.get(0).url;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            int port = Reach.websitePort(scenario);
            String key = null;
            try {
                org.json.JSONObject added = new org.json.JSONObject(Reach.page(port, "/channels/add",
                        new org.json.JSONObject().put("link", link).put("name", name).toString()));
                assertTrue("it wasn't added: " + added, added.getBoolean("ok"));
                assertEquals("it is one channel: " + added, 1, added.getInt("added"));
                key = Reach.ownKey(Reach.page(port, "/channels.json", null), name);
                List<Channel> mine = new ArrayList<>();
                scenario.onActivity(a -> {
                    for (Channel c : ((Customs) Reach.field(a, "customs")).list(false)) if (c.name.equals(name)) mine.add(c);
                });
                assertEquals("in My channels", 1, mine.size());
                assertEquals("with the address it was given", link, mine.get(0).sources.get(0).url);
                assertEquals("its address wasn't read to add it", 0, asked.get());

                scenario.onActivity(a -> Reach.call(a, "play", mine, 0, true));
                assertTrue("it never played:" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
                assertEquals("tried as a playlist once:" + about(name), 1, times(about(name), "trying it as a playlist"));
                scenario.onActivity(PanePlayers::stop);
            } finally {
                if (key != null) Reach.page(port, "/channels/remove", new org.json.JSONObject().put("key", key).toString());
            }
        }
    }

    /**
     * A wrong guess doesn't stick: a stream that is a media file, whose server sent a page for once (a station that
     * was off), is tried as a playlist that once and read as a media file again the next time. Kept as a playlist it
     * would fail from then on, also once it is back, until WorldTV is started again. Here an address sends a page
     * first, then the tests' first piece of video.
     */
    @Test
    public void aStreamTakenForAPlaylistByMistakeIsReadAsAFileAgain() throws Exception {
        byte[] video;
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("hls/muxed/s00.ts")) {
            video = Util.readAll(in, 1 << 20);
        }
        java.util.concurrent.atomic.AtomicBoolean back = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.ExecutorService others = Executors.newCachedThreadPool();
        ServerSocket turning = TestServer.start(r -> back.get() ? TestServer.reply(200, "Content-Type: video/mp2t\r\n", video)
                : TestServer.reply(200, "Content-Type: text/html\r\n", "<html><body><h1>Off the air</h1></body></html>\n"), others);
        String name = "A file behind a page " + run;
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(turning, "audit-unnamed-turn", name, "stream"));
        String address = list.get(0).sources.get(0).url;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never gave up on the page:" + about(name), Reach.waitFor(scenario,
                    a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 60_000));
            boolean tried = Reach.waitUntil(() -> about(name).contains("neither a media file WorldTV plays nor a playlist"), 10_000);
            assertTrue("it wasn't tried as a playlist and told as neither:" + about(name), tried);
            assertFalse("it is still taken for a playlist", MainActivity.UNNAMED_PLAYLISTS.containsKey(address));

            back.set(true); // the station is back
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            boolean played = Reach.waitUntil(() -> about(name).contains("Plays after"), 20_000);
            assertTrue("back at its address, it doesn't play:" + about(name), played);
            assertFalse("a media file was noted as a playlist", MainActivity.UNNAMED_PLAYLISTS.containsKey(address));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            turning.close();
            others.shutdownNow();
        }
    }

    /**
     * A stream that has played is what it played as: when the player then can't make out what it is sent (an error
     * page while the stream is loaded again), that is an error like any other, with the tries a stream that has
     * played gets, and its address isn't noted as a playlist's. Told to the pane by hand here, as the player would.
     */
    @Test
    public void aStreamThatHasPlayedIsntTakenForAPlaylistLater() throws Exception {
        String name = "Played before " + run;
        List<Channel> list = new ArrayList<>();
        list.add(PanePlayers.channel(server, "audit-unnamed-played", name, "index.m3u8"));
        String address = list.get(0).sources.get(0).url;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, true));
            assertTrue("it never played:" + about(name), Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            Reach.taken(scenario);
            scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "onPlayerError", new androidx.media3.common.PlaybackException("made up",
                    new androidx.media3.exoplayer.source.UnrecognizedInputFormatException("a page", android.net.Uri.parse(address)),
                    androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED)));
            assertFalse("its address was noted as a playlist's", MainActivity.UNNAMED_PLAYLISTS.containsKey(address));
            // The error is told as any other: in plain words, then by the player's name for it.
            boolean told = Reach.waitUntil(() -> about(name).contains("Error ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, UnrecognizedInputFormatException"), 10_000);
            assertTrue("the error isn't in the log:" + about(name), told);
            assertFalse("it was tried as a playlist:" + about(name), about(name).contains("trying it as a playlist"));
            scenario.onActivity(PanePlayers::stop);
        }
    }
}
