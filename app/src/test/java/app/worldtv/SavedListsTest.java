package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Lists saved by 2026.12.14 have streams nothing here plays (rtsp, mms): they are left out when those files are read,
 * which are otherwise used as they are, also without a network. The files are written here byte by byte as that version
 * wrote them (its formats and layout, not today's writers), so a change of format can't go unnoticed either.
 */
public class SavedListsTest {
    private static final long HOUR = 60 * 60_000L, DAY = 24 * HOUR;
    /** Nothing listens there: a start without a network. */
    private static final String NOWHERE = "http://127.0.0.1:1";

    private final long now = System.currentTimeMillis();
    private final long maxAgeMs = TvRepository.maxAgeMs, newForMs = TvRepository.newForMs;
    private final java.util.function.LongSupplier clock = TvRepository.clock;
    private File dir;

    @Before
    public void start() throws IOException {
        I18n.set("en");
        dir = Fakes.tempDir();
        TvRepository.maxAgeMs = DAY;
        TvRepository.newForMs = 7 * DAY;
        TvRepository.clock = () -> now;
    }

    @After
    public void stop() {
        TvRepository.maxAgeMs = maxAgeMs;
        TvRepository.newForMs = newForMs;
        TvRepository.clock = clock;
    }

    // ------------------------------------------------------------------ the files as 2026.12.14 wrote them

    private interface Body {
        void write(DataOutputStream out) throws IOException;
    }

    private File file(String name, int format, String header, Body body) throws IOException {
        File f = new File(dir, name);
        try (DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(f.toPath())))) {
            out.writeInt(format);
            out.writeUTF(header);
            body.write(out);
            out.writeInt(format);
        }
        return f;
    }

    private static void text(DataOutputStream out, String s) throws IOException {
        out.writeBoolean(s != null);
        if (s != null) out.writeUTF(s);
    }

    /** A channel or station of Germany's, in a category of its own when it has one. */
    private static void channel(DataOutputStream out, String id, String name, String category, String... urls) throws IOException {
        for (String s : new String[]{id, name, "DE", "Germany", null}) text(out, s); // no picture
        out.writeShort(category == null ? 0 : 1);
        if (category != null) text(out, category);
        out.writeShort(1);
        text(out, "de");
        out.writeShort(urls.length);
        for (String url : urls) {
            for (String s : new String[]{url, null, null, "720p", null}) text(out, s);
            out.writeBoolean(false);
            text(out, null);
        }
    }

    private static void station(DataOutputStream out, String id, String name, String url) throws IOException {
        channel(out, id, name, null, url);
        text(out, "pop"); // its tags
        out.writeInt(1); // and genres
    }

    /** Three channels: one plays, one has a stream of each kind (the one that can't be played first, the other with spaces around it), one can't be played. */
    private File catalog() throws IOException {
        return file("catalog.bin", 4, TvRepository.signature(dir), out -> {
            text(out, I18n.sortLanguage());
            out.writeInt(1);
            for (String s : new String[]{"DE", "Germany", null}) text(out, s);
            out.writeInt(2);
            for (String s : new String[]{"news", "News", "music", "Music"}) text(out, s);
            out.writeInt(3);
            channel(out, "a", "Alpha", "news", "HTTPS://s.example/a");
            channel(out, "b", "Bravo", "news", "rtsp://s.example/b1", " http://s.example/b2 ", "rtmp://s.example/b3");
            channel(out, "c", "Charlie", "music", "rtsp://s.example/c");
        });
    }

    /** What updates added, by channel and stream: a day ago, but Bravo's playable stream three days ago. */
    private void marks() throws IOException {
        file("added.bin", 3, "", out -> {
            out.writeInt(3);
            out.writeUTF("b\nrtsp://s.example/b1");
            out.writeLong(now - DAY);
            out.writeUTF("b\nhttp://s.example/b2");
            out.writeLong(now - 3 * DAY);
            out.writeUTF("c\nrtsp://s.example/c");
            out.writeLong(now - DAY);
        });
    }

    /** A radio list: one station that plays and one that doesn't, for each letter. */
    private void radioList(String name, String key, long at, String letters) throws IOException {
        File f = file(name, 1, key, out -> {
            out.writeLong(at);
            stations(out, letters);
        });
        assertTrue(f.setLastModified(at));
    }

    private static void stations(DataOutputStream out, String letters) throws IOException {
        out.writeInt(2 * letters.length());
        for (char c : letters.toCharArray()) {
            station(out, c + "-dead", "Radio " + c + " dead", "rtsp://s.example/" + c);
            station(out, c + "-good", "Radio " + c, "http://s.example/" + c);
        }
    }

    private static List<String> ids(List<Channel> l) {
        List<String> ids = new ArrayList<>();
        for (Channel c : l) ids.add(c.id);
        return ids;
    }

    private static List<String> urls(List<Channel> l) {
        List<String> urls = new ArrayList<>();
        for (Channel c : l) for (Channel.Source s : c.sources) urls.add(s.url);
        return urls;
    }

    // ------------------------------------------------------------------ TV

    private static void assertOnlyPlayable(TvRepository.Data d) {
        assertEquals(Arrays.asList("HTTPS://s.example/a", "http://s.example/b2"), urls(d.all));
        assertEquals(Arrays.asList("a", "b"), ids(d.all));
        assertEquals("the country counts them", 2, d.countries.get(0).count);
        assertEquals("no category without channels", 1, d.categories.size());
        assertEquals("news", d.categories.get(0).id);
    }

    @Test
    public void savedChannelsWithoutANetworkAreOnlyThoseThatPlay() throws Exception {
        File catalog = catalog();
        marks();
        byte[] kept = Files.readAllBytes(catalog.toPath());
        TvRepository tv = new TvRepository();
        tv.load(dir, NOWHERE + "/", false, m -> fail("asked for something: " + m));
        assertOnlyPlayable(tv.data());
        assertArrayEquals("not written again for it", kept, Files.readAllBytes(catalog.toPath()));

        // Recently added: Bravo by the stream that plays, new until a week after that one came.
        assertEquals(Collections.singleton("b"), tv.data().addedIds);
        assertEquals(Collections.singleton("http://s.example/b2"), tv.data().addedStreams);
        assertEquals(now - 3 * DAY + 7 * DAY, tv.newUntil());
    }

    @Test
    public void savedChannelsAreOnlyThoseThatPlayWhenTheServerHasNothingNew() throws Exception {
        List<String> full = Collections.synchronizedList(new ArrayList<>()), unchanged = Collections.synchronizedList(new ArrayList<>());
        try (ServerSocket server = TestServer.start(r -> {
            boolean same = "\"v1\"".equals(r.headers.get("if-none-match"));
            (same ? unchanged : full).add(r.path);
            return TestServer.reply(same ? 304 : 200, "ETag: \"v1\"\r\n", same ? "" : "[]");
        })) {
            String from = "http://127.0.0.1:" + server.getLocalPort() + "/";
            for (String n : TvRepository.FILES) assertTrue(Http.download(from + n, new File(dir, n), true));
            for (File f : dir.listFiles()) assertTrue(f.setLastModified(now - 2 * DAY)); // when they were asked for too
            File catalog = catalog();
            byte[] kept = Files.readAllBytes(catalog.toPath());
            full.clear();
            assertTrue(TvRepository.due(dir));

            new TvRepository().refresh(dir, from);
            assertEquals("nothing downloaded again", Collections.emptyList(), full);
            assertEquals("each list asked for", TvRepository.FILES.length, unchanged.size());
            assertArrayEquals("the catalog stays", kept, Files.readAllBytes(catalog.toPath()));
            TvRepository tv = new TvRepository();
            tv.load(dir, from, false, m -> { });
            assertOnlyPlayable(tv.data());
        }
    }

    /** The first update after it: a channel that was never listed isn't told as gone, nor its stream kept as left out. */
    @Test
    public void whatNeverPlayedIsntToldAsRemovedByTheNextUpdate() throws Exception {
        catalog();
        marks();
        TvRepository.Catalog update = new TvRepository.Catalog();
        update.all = new ArrayList<>(Arrays.asList(Fakes.channel("a", "Alpha", "HTTPS://s.example/a"), Fakes.channel("b", "Bravo", "http://s.example/b2")));
        TvRepository.noteAdded(dir, update, update.all);
        assertEquals("0 0 0", update.changes.added + " " + update.changes.grown + " " + update.changes.removed);
        assertFalse(new File(dir, "left-out.bin").exists());
        assertEquals("Bravo's date stays", now - 3 * DAY, update.marks.at("b\nhttp://s.example/b2"));
    }

    // ------------------------------------------------------------------ Radio

    private RadioRepository radio(String base) {
        RadioRepository r = new RadioRepository(dir, base);
        r.clock = () -> now;
        r.setMaxAge(DAY);
        r.setNewFor(7 * DAY);
        return r;
    }

    @Test
    public void savedStationsWithoutANetworkAreOnlyThoseThatPlay() throws Exception {
        for (long age : new long[]{HOUR, 3 * DAY}) { // fresh, and due but not to be had
            radioList("list-country_DE.bin", "country-DE", now - age, "AB");
            radioList("list-worldwide_de.bin", "worldwide-de", now - age, "CD");
            radioList("list-popular.bin", "popular", now - age, "EF");
            RadioRepository r = radio(NOWHERE);
            List<Channel> told = new ArrayList<>();
            List<Channel> country = r.byCountry("DE", told::addAll);
            assertEquals(Arrays.asList("A-good", "B-good"), ids(country));
            assertEquals(ids(country), ids(told));
            assertEquals("what follows a station left out is read right", "pop", country.get(0).tags);
            assertEquals(1, country.get(1).genreMask);
            assertEquals(Arrays.asList("C-good", "D-good"), ids(r.byLanguage("de", page -> true)));
            assertEquals(Arrays.asList("E-good", "F-good"), ids(r.popular()));
        }
    }

    @Test
    public void newStationsKeptAreOnlyThoseThatPlayWithTheirDates() throws Exception {
        for (long age : new long[]{HOUR, 3 * DAY}) {
            File f = file("new-stations.bin", 2, "", out -> {
                out.writeLong(now - age);
                out.writeLong(7 * DAY);
                out.writeInt(4);
                for (String id : new String[]{"A-dead", "A-good", "B-dead", "B-good"}) {
                    out.writeUTF(id);
                    out.writeLong(now - (id.equals("A-good") ? 5 : id.equals("B-good") ? 4 : 6) * DAY);
                }
                stations(out, "AB");
            });
            assertTrue(f.setLastModified(now - age));
            byte[] kept = Files.readAllBytes(f.toPath());
            RadioRepository r = radio(NOWHERE);
            List<Channel> added = r.added();
            assertEquals(Arrays.asList("A-good", "B-good"), ids(added));
            for (Channel c : added) assertTrue(c.added);
            assertEquals("the first to stop being new is one listed", now + 2 * DAY, r.newUntil());
            assertArrayEquals(kept, Files.readAllBytes(f.toPath()));
        }
    }

    /** All stations: the part on disk is a full one of the directory's, however many of it are left out. */
    @Test
    public void theNextPartFollowsTheWholeSavedOne() throws Exception {
        RadioDirectory directory = new RadioDirectory();
        try {
            Set<String> plays = new HashSet<>();
            for (int i = 0; i < 2 * RadioRepository.PAGE + 500; i++) {
                RadioDirectory.Station s = directory.station("s" + i, String.format("Station %05d", i), "pop", "english", "en");
                if (i % 3 == 0) s.url = "rtsp://s.example/" + s.id;
                else plays.add(s.id);
            }
            File f = file("list-all.bin", 1, "all", out -> {
                out.writeLong(now - HOUR);
                out.writeInt(RadioRepository.PAGE);
                for (RadioDirectory.Station s : directory.stations.subList(0, RadioRepository.PAGE)) station(out, s.id, s.name, s.url);
            });
            assertTrue(f.setLastModified(now - HOUR));

            List<Channel> all = new ArrayList<>();
            radio(directory.base).allStations().load(0, Integer.MAX_VALUE, all::addAll);
            assertEquals("none twice", new HashSet<>(ids(all)).size(), all.size());
            assertEquals("none skipped, and only what plays", plays, new HashSet<>(ids(all)));
            List<String> offsets = new ArrayList<>();
            for (Map<String, String> a : directory.asked) offsets.add(a.get("offset"));
            assertEquals("the first part isn't downloaded, the others where they were", Arrays.asList("1900", "3800"), offsets);
        } finally {
            directory.close();
        }
    }
}
