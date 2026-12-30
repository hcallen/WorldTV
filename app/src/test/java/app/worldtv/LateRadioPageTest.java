package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * What the radio directory was asked for before Refresh, and comes after it, neither takes the place of the new list
 * nor counts as what Refresh asked for; and a list that is kept asks again for the names its streams didn't tell
 * (both found by the review of 2026-12-29).
 */
public class LateRadioPageTest {
    private static final String LOST = "??? ???";
    private ServerSocket server;
    private RadioRepository radio;
    private File dir;
    private String base;
    /** The directory now: a request is answered with what this was when it came, however late the answer goes out. */
    private volatile List<String> stations = Collections.emptyList();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    /** The next request for this path is held until {@link #release}; {@code fails}: it then has no answer. */
    private volatile String hold;
    private volatile boolean fails;
    private volatile CountDownLatch held, release;
    /** What the stream of a station without a readable name tells: nothing at first. */
    private volatile String told;
    private volatile long now = System.currentTimeMillis();

    @Before
    public void start() throws IOException {
        I18n.set("en");
        server = TestServer.start(this::answer, r -> new Thread(r).start());
        base = "http://127.0.0.1:" + server.getLocalPort();
        dir = Fakes.tempDir();
        RadioNames.keepIn(null);
        RadioNames.clock = () -> now;
        radio = repository();
    }

    @After
    public void stop() throws IOException {
        if (release != null) release.countDown();
        server.close();
        RadioNames.clock = System::currentTimeMillis;
        RadioNames.keepIn(null);
    }

    private RadioRepository repository() {
        RadioRepository r = new RadioRepository(dir, base);
        r.clock = () -> now;
        r.setMaxAge(7 * Util.DAY_MS);
        return r;
    }

    private byte[] answer(TestServer.Request r) throws IOException {
        asked.add(r.path);
        byte[] reply = r.path.equals("/stream") ? TestServer.reply(200, told == null ? "" : "icy-name: " + told + "\r\n", "")
                : TestServer.reply(200, "Content-Type: application/json\r\n", directory(r));
        String wanted = hold;
        if (wanted != null && r.path.startsWith(wanted)) {
            hold = null;
            boolean fail = fails;
            held.countDown();
            try {
                assertTrue(release.await(20, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            if (fail) return TestServer.reply(404, "", "");
        }
        return reply;
    }

    private String directory(TestServer.Request r) {
        List<String> out = new ArrayList<>();
        boolean one = r.path.contains("&limit=1&") || r.path.endsWith("&limit=1");
        if (r.path.startsWith("/json/countries")) {
            out.add("{\"name\":\"Germany\",\"iso_3166_1\":\"DE\",\"stationcount\":" + String.join("", stations).length() + "}");
        } else if (r.path.contains("/changed")) {
            for (String name : stations) out.add("{\"changeuuid\":\"c" + name + "\",\"stationuuid\":\"" + name + "\",\"source\":\"new\"}");
        } else if (!one || r.path.contains("&offset=0&")) {
            for (String name : one ? stations.subList(0, 1) : stations) {
                out.add("{\"stationuuid\":\"" + name + "\",\"name\":\"" + name + "\",\"url_resolved\":\""
                        + (name.equals(LOST) ? base + "/stream" : "http://s.example/" + name) + "\",\"countrycode\":\"DE\",\"lastcheckok\":1}");
            }
        }
        return "[" + String.join(",", out) + "]";
    }

    private int count(String path) {
        int n = 0;
        for (String a : new ArrayList<>(asked)) if (a.startsWith(path)) n++;
        return n;
    }

    /** Asks on another thread, and waits until the directory has the request for this path but hasn't answered. */
    private FutureTask<List<String>> askSlowly(String path, Callable<List<String>> ask) throws Exception {
        held = new CountDownLatch(1);
        release = new CountDownLatch(1);
        hold = path;
        FutureTask<List<String>> job = new FutureTask<>(ask);
        new Thread(job).start();
        assertTrue("never asked", held.await(20, TimeUnit.SECONDS));
        return job;
    }

    private interface Ask {
        List<String> of(RadioRepository radio) throws Exception;
    }

    /** A list asked for before Refresh, whose answer comes before the new one or after it. */
    private void lateAnswer(String path, boolean onDisk, Ask ask) throws Exception {
        for (boolean last : new boolean[]{true, false}) for (boolean failed : new boolean[]{false, true}) {
            String when = path + (last ? ", after the new one" : ", before the new one") + (failed ? ", failed: " : ": ");
            dir = Fakes.tempDir();
            radio = repository();
            stations = Collections.singletonList("Before");
            ask.of(radio); // there is an older one to fall back on
            radio.makeDue();
            stations = Collections.singletonList("Old");
            fails = failed;
            FutureTask<List<String>> late = askSlowly(path, () -> ask.of(radio));
            radio.makeDue(); // Refresh
            stations = Arrays.asList("New One", "New Two");
            List<String> fresh = null;
            if (last) fresh = ask.of(radio);
            release.countDown();
            late.get(20, TimeUnit.SECONDS);
            if (!last) {
                asked.clear();
                fresh = ask.of(radio);
                assertTrue(when + "the late one counted as what Refresh asked for", count(path) > 0);
            }
            asked.clear();
            assertEquals(when + "in memory", fresh, ask.of(radio));
            assertEquals(when + "asked for again", 0, count(path));
            assertEquals(when + "not the new one", ask.of(new RadioRepository(null, base)), fresh);
            asked.clear();
            if (!onDisk) continue;
            assertEquals(when + "at the next start", fresh, ask.of(repository()));
            assertEquals(when + "not read from disk", 0, count(path));
        }
    }

    @Test
    public void aLateCountryDoesntUndoRefresh() throws Exception {
        lateAnswer("/json/stations/bycountrycodeexact/DE", true, r -> Fakes.names(r.byCountry("DE", page -> true)));
    }

    @Test
    public void lateCountriesDontUndoRefresh() throws Exception {
        lateAnswer("/json/countries", true, r -> {
            List<String> out = new ArrayList<>();
            for (Group g : r.countries()) out.add(g.id + " " + g.count);
            return out;
        });
    }

    @Test
    public void latePopularStationsDontUndoRefresh() throws Exception {
        lateAnswer("/json/stations/search", true, r -> Fakes.names(r.popular()));
    }

    @Test
    public void lateMarksDontUndoRefresh() throws Exception {
        // One asks at a time, so the late ones always come first here.
        stations = Collections.singletonList("Old");
        FutureTask<List<String>> late = askSlowly("/json/stations/search?hidebroken=true&order=name&offset=0&", radio::marks);
        radio.makeDue();
        stations = Collections.singletonList("New");
        release.countDown();
        assertEquals(Collections.singletonList("Old"), late.get(20, TimeUnit.SECONDS));
        assertEquals("not at the next start either", Collections.singletonList("New"), repository().marks());
        assertEquals(Collections.singletonList("New"), radio.marks());
    }

    @Test
    public void aLateSearchDoesntUndoRefresh() throws Exception {
        lateAnswer("/json/stations/search", false, r -> Fakes.names(r.search("e", page -> true)));
    }

    /** Prime time's countries, kept in memory alone. */
    @Test
    public void aLateCountryOfPrimeTimeDoesntUndoRefresh() throws Exception {
        lateAnswer("/json/stations/bycountrycodeexact/DE", false, r -> {
            List<String> out = Collections.synchronizedList(new ArrayList<>());
            r.inCountries(Collections.singletonList("DE"), page -> out.addAll(Fakes.names(page)));
            return out;
        });
    }

    /** Refresh while a list is being written: its file is due once it is there, for the next start too. */
    @Test
    public void refreshWhileAListIsWrittenLeavesItsFileDue() throws Exception {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < RadioRepository.PAGE - 1; i++) many.add("Station " + i);
        stations = many;
        for (int i = 0; i < 5; i++) {
            File kept = new File(dir, "list-country_DE.bin");
            FutureTask<List<String>> job = new FutureTask<>(() -> Fakes.names(radio.byCountry("DE", page -> true)));
            new Thread(job).start();
            while (!job.isDone() && dir.list((d, name) -> name.endsWith(Util.PART)).length == 0) Thread.yield();
            radio.makeDue();
            job.get(20, TimeUnit.SECONDS);
            assertTrue(kept.exists());
            assertEquals("written after Refresh, as if it were new", 0, kept.lastModified());
        }
    }

    /** The log of new stations: a late failure doesn't hold back what Refresh asks, nor do other days chosen make it count as asked. */
    @Test
    public void theNewStationsAreAskedForAfterRefresh() throws Exception {
        stations = Collections.singletonList("One");
        String log = "/json/stations/changed";
        radio.added();
        radio.makeDue();
        fails = true;
        FutureTask<List<String>> late = askSlowly(log, () -> Fakes.names(radio.added()));
        radio.makeDue();
        release.countDown();
        late.get(20, TimeUnit.SECONDS);
        assertFalse("held back for an hour by the ask before Refresh", radio.addedHeldBack());

        fails = false;
        late = askSlowly(log, () -> Fakes.names(radio.added()));
        radio.setNewFor(30 * Util.DAY_MS); // the stations kept are written for these days as well
        radio.makeDue();
        release.countDown();
        late.get(20, TimeUnit.SECONDS);
        assertTrue("the ask before Refresh counted for it", radio.addedDue());
        asked.clear();
        repository().added();
        assertTrue("and at the next start", count(log) > 0);
    }

    /** A jump to a letter while the first part can't be had takes the older one's names, and asks again at the next jump. */
    @Test
    public void anOlderFirstPartIsntTakenForANewOne() throws Exception {
        try (AutoClose directory = new AutoClose()) {
            for (int i = 0; i < 2 * RadioRepository.PAGE; i++) directory.it.station("s" + i, String.format("Name %05d", i), "pop", "english", "en");
            RadioRepository r = new RadioRepository(dir, directory.it.base);
            r.allStations().load(0, 1, page -> true);
            r.makeDue();
            directory.it.slow = params -> {
                if ("0".equals(params.get("offset"))) throw new IOException("Not now");
            };
            r.allStations(RadioRepository.PAGE).load(0, 1, page -> true);
            directory.it.slow = params -> { };
            directory.it.asked.clear();
            r.allStations(RadioRepository.PAGE).load(0, 1, page -> true);
            assertEquals("the first part and the one jumped to", 2, directory.it.asked.size());
            directory.it.asked.clear();
            r.allStations(RadioRepository.PAGE).load(0, 1, page -> true);
            assertEquals("a new one is kept", 1, directory.it.asked.size());
        }
    }

    private static final class AutoClose implements AutoCloseable {
        final RadioDirectory it = new RadioDirectory();

        AutoClose() throws IOException { }

        @Override
        public void close() throws IOException {
            it.close();
        }
    }

    // ------------------------------------------------------------------ names, of lists that are kept

    private List<String> listed(RadioBrowse.Query query) throws IOException {
        List<String> names = Collections.synchronizedList(new ArrayList<>());
        query.load(radio, page -> names.addAll(Fakes.names(page)) || true);
        return names;
    }

    /** Asked again a day later, in the background: the list opened then stays as it is, the next one has the station. */
    @Test
    public void aKeptListAsksForItsNamesAgainADayLater() throws Exception {
        stations = Arrays.asList("Good", LOST);
        for (RadioBrowse.Query query : new RadioBrowse.Query[]{
                new RadioBrowse.Query("DE", null, "", "any", false, false), RadioBrowse.Query.popular()}) {
            RadioNames.keepIn(null);
            told = null;
            assertEquals(Collections.singletonList("Good"), listed(query));
            assertEquals(1, count("/stream"));
            told = "Told Later";
            asked.clear();
            now += RadioNames.AGAIN_MS - 1000;
            assertEquals(Collections.singletonList("Good"), listed(query));
            Thread.sleep(300); // time for a request that mustn't come
            assertEquals("nothing is asked within the day", Collections.emptyList(), new ArrayList<>(asked));

            now += 2000;
            FutureTask<List<String>> list = askSlowly("/stream", () -> listed(query));
            assertEquals("the list waited for the answer", Collections.singletonList("Good"), list.get(3, TimeUnit.SECONDS));
            release.countDown();
            assertTrue("never asked again", Fakes.waitUntil(() -> RadioNames.readable(LOST, LOST).equals("Told Later"), 10_000));
            assertEquals(Arrays.asList("Good", "Told Later"), listed(query));
            assertEquals("one request, for the name, and none for the list", Collections.singletonList("/stream"), new ArrayList<>(asked));
            asked.clear();
        }
    }

    /** A stream that still tells none is asked once more for the day, however often its list is opened. */
    @Test
    public void aStreamThatStillTellsNoneIsAskedOnceADay() throws Exception {
        stations = Arrays.asList("Good", LOST);
        RadioBrowse.Query query = new RadioBrowse.Query("DE", null, "", "any", false, false);
        listed(query);
        for (int day = 0; day < 2; day++) {
            asked.clear();
            now += RadioNames.AGAIN_MS + 1000;
            for (int i = 0; i < 20; i++) listed(query);
            assertTrue("never asked again", Fakes.waitUntil(() -> count("/stream") > 0, 10_000));
            Thread.sleep(300);
            for (int i = 0; i < 20; i++) listed(query);
            Thread.sleep(300); // time for a second one that mustn't come
            assertEquals(1, count("/stream"));
        }
    }
}
