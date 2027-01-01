package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

/** Lists, indexes and failures are not read, downloaded or worked out again when nothing changed. */
public class ReloadTest {
    private ServerSocket server;
    private String base;
    /** Path → its reply: body, ETag, Last-Modified (either may be null). */
    private final Map<String, String[]> routes = new ConcurrentHashMap<>();
    /** Path → how many full (200) replies and "not modified" (304) replies it got. */
    private final Map<String, AtomicInteger> full = new ConcurrentHashMap<>(), notModified = new ConcurrentHashMap<>();
    /** Path → the conditional headers of its last request ("If-None-Match|If-Modified-Since"). */
    private final Map<String, String> asked = new ConcurrentHashMap<>();
    /** Path → how many requests of any kind (HEAD too) it got, served or not. */
    private final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    /** Every address asked for, with what follows its path. */
    private final List<String> addresses = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Refresh lists' interval, as the app had it: tests that change it get it back. */
    private final long maxAgeMs = TvRepository.maxAgeMs;

    @Before
    public void start() throws IOException {
        server = TestServer.start(this::answer);
        base = "http://127.0.0.1:" + server.getLocalPort();
    }

    @After
    public void stop() throws IOException {
        TvRepository.maxAgeMs = maxAgeMs;
        server.close();
    }

    /** A request that names the ETag (or, without one, the Last-Modified) it would get gets 304, like GitHub Pages. */
    private byte[] answer(TestServer.Request r) {
        String path = r.path.contains("?") ? r.path.substring(0, r.path.indexOf('?')) : r.path;
        hits.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        addresses.add(r.path);
        String[] reply = routes.get(path);
        if (reply == null) return TestServer.reply(404, "", "");
        String body = reply[0], etag = reply[1], modified = reply[2];
        String inm = r.headers.get("if-none-match"), ims = r.headers.get("if-modified-since");
        asked.put(path, inm + "|" + ims);
        String headers = (etag != null ? "ETag: " + etag + "\r\n" : "") + (modified != null ? "Last-Modified: " + modified + "\r\n" : "");
        boolean same = etag != null ? etag.equals(inm) : modified != null && modified.equals(ims);
        (same ? notModified : full).computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
        return TestServer.reply(same ? 304 : 200, headers + "Content-Type: application/json\r\n", same ? "" : body);
    }

    /** Serves {body, ETag, Last-Modified} at a path; the array can be changed later. */
    private void serve(String path, String[] reply) {
        routes.put(path, reply);
    }

    private static int count(Map<String, AtomicInteger> m, String path) {
        AtomicInteger n = m.get(path);
        return n == null ? 0 : n.get();
    }

    // ------------------------------------------------------------------ radio lists on disk

    private static final String COUNTRIES = "[{\"name\":\"Germany\",\"iso_3166_1\":\"DE\",\"stationcount\":2},"
            + "{\"name\":\"Nowhere\",\"iso_3166_1\":\"XX\",\"stationcount\":0},"
            + "{\"name\":\"France\",\"iso_3166_1\":\"FR\",\"stationcount\":5}]";

    private static String station(String uuid, String name, String tags) {
        return "{\"stationuuid\":\"" + uuid + "\",\"name\":\"" + name + "\",\"url_resolved\":\"http://s.example/" + uuid
                + "\",\"countrycode\":\"DE\",\"country\":\"Germany\",\"tags\":\"" + tags + "\",\"languagecodes\":\"deu\","
                + "\"bitrate\":128,\"codec\":\"MP3\",\"favicon\":\"http://s.example/" + uuid + ".png\"}";
    }

    /** The station directory read from here, kept in dir, refreshed every refreshMs; on now's clock if given. */
    private RadioRepository radio(File dir, long refreshMs, AtomicLong now) {
        RadioRepository r = new RadioRepository(dir, base);
        if (now != null) r.clock = now::get;
        r.setMaxAge(refreshMs);
        return r;
    }

    private void serveRadio(String... countries) {
        serve("/json/countries", new String[]{COUNTRIES, null, null});
        for (String code : countries) {
            serve("/json/stations/bycountrycodeexact/" + code, new String[]{"[" + station(code + "1", "Eins " + code, "pop,rock,news")
                    + "," + station(code + "2", "Zwei " + code, "jazz") + "]", null, null});
        }
    }

    private static String describe(List<Channel> l) throws Exception {
        StringBuilder b = new StringBuilder();
        for (Channel c : l) b.append(c.toJson()).append(" mask=").append(c.genreMask).append(" radio=").append(c.radio).append('\n');
        return b.toString();
    }

    private static String describeGroups(List<Group> l) {
        StringBuilder b = new StringBuilder();
        for (Group g : l) b.append(g.type).append(' ').append(g.id).append(' ').append(g.label).append(' ').append(g.count).append('\n');
        return b.toString();
    }

    /**
     * The stations without a country, the directory's nameless ZZ, have a row of their own, as TV's channels do, from the disk too, and in the
     * menu's language (owner, 2026-12-31); any other place without a name has none.
     */
    @Test
    public void stationsWithoutACountryHaveARow() throws Exception {
        serve("/json/countries", new String[]{"[{\"name\":\"Poland\",\"iso_3166_1\":\"PL\",\"stationcount\":4},{\"name\":\"\",\"iso_3166_1\":\"ZZ\",\"stationcount\":3596},"
                + "{\"name\":\"\",\"iso_3166_1\":\"UN\",\"stationcount\":2},{\"name\":\"France\",\"iso_3166_1\":\"FR\",\"stationcount\":5}]", null, null});
        serve("/json/stations/bycountrycodeexact/ZZ", new String[]{"[" + station("z1", "Nowhere FM", "pop").replace("\"DE\"", "\"ZZ\"").replace("Germany", "") + "]", null, null});
        File dir = Fakes.tempDir();
        String rows = Group.COUNTRY + " FR 🇫🇷  France 5\n" + Group.COUNTRY + " ZZ 🚩  Other / unsorted 3596\n" + Group.COUNTRY + " PL 🇵🇱  Poland 4\n";
        assertEquals(rows, describeGroups(radio(dir, 60 * 60_000, null).countries()));
        RadioRepository restarted = radio(dir, 60 * 60_000, null);
        assertEquals("from the disk", rows, describeGroups(restarted.countries()));
        assertEquals("asked for once", 1, count(hits, "/json/countries"));
        try {
            I18n.set("de");
            String german = describeGroups(radio(dir, 60 * 60_000, null).countries()); // the app starts anew in another language
            assertTrue(german, german.contains(" ZZ 🚩  Sonstige / unsortiert 3596\n"));
        } finally {
            I18n.set("en");
        }
        List<Channel> there = restarted.byCountry("ZZ", added -> true);
        assertEquals("the row's stations", Collections.singletonList("Nowhere FM"), Fakes.names(there));
    }

    /**
     * Countries saved by an older WorldTV are without the row of those that have none: asked for anew at once, not when the lists are due;
     * with the directory out of reach they still show (owner, 2026-12-31: the row never came on a TV that had them).
     */
    @Test
    public void countriesAnOlderVersionSavedAreAskedForAnew() throws Exception {
        File dir = Fakes.tempDir();
        DataFile.write(new File(dir, "countries.bin"), 1, "countries", out -> {
            out.writeLong(System.currentTimeMillis());
            out.writeInt(1);
            out.writeUTF("PL");
            out.writeUTF("Poland");
            out.writeInt(4);
        });
        String poland = Group.COUNTRY + " PL 🇵🇱  Poland 4\n";
        assertEquals("out of reach", poland, describeGroups(radio(dir, 60 * 60_000, null).countries()));
        serve("/json/countries", new String[]{"[{\"name\":\"Poland\",\"iso_3166_1\":\"PL\",\"stationcount\":4},{\"name\":\"\",\"iso_3166_1\":\"ZZ\",\"stationcount\":3596}]", null, null});
        String both = Group.COUNTRY + " ZZ 🚩  Other / unsorted 3596\n" + poland;
        assertEquals("asked for anew", both, describeGroups(radio(dir, 60 * 60_000, null).countries()));
        int asked = count(hits, "/json/countries");
        assertEquals("from the disk", both, describeGroups(radio(dir, 60 * 60_000, null).countries()));
        assertEquals("asked for again", asked, count(hits, "/json/countries"));
    }

    /** Only the web's streams can be played: a station has the other address it was given, or isn't listed. */
    @Test
    public void stationsNothingHerePlaysAreLeftOut() throws Exception {
        serveRadio();
        String rtsp = station("a", "Only this", "pop").replace("http://s.example/a\"", "rtsp://s.example/a\"");
        String both = station("b", "Both", "pop").replace("\"url_resolved\":\"http://s.example/b\"", "\"url_resolved\":\"mms://s.example/b\",\"url\":\"http://s.example/b2\"");
        serve("/json/stations/bycountrycodeexact/DE", new String[]{"[" + rtsp + "," + both + "," + station("c", "Plain", "pop") + "]", null, null});
        List<String> urls = new ArrayList<>();
        for (Channel c : radio(Fakes.tempDir(), 60 * 60_000, null).byCountry("DE", added -> true)) urls.add(c.sources.get(0).url);
        assertEquals(new HashSet<>(Arrays.asList("http://s.example/b2", "http://s.example/c")), new HashSet<>(urls));
    }

    @Test
    public void radioListsAreReadFromDiskWhileFreshAndDownloadedWhenDue() throws Exception {
        serveRadio("DE");
        File dir = Fakes.tempDir();
        String countriesPath = "/json/countries", dePath = "/json/stations/bycountrycodeexact/DE";

        RadioRepository first = radio(dir, 60 * 60_000, null);
        List<Group> countries = first.countries();
        List<Channel> de = first.byCountry("DE", added -> true);
        assertEquals(1, count(full, countriesPath));
        assertEquals(1, count(full, dePath));
        Set<String> ids = new HashSet<>();
        for (Group g : countries) ids.add(g.id);
        assertEquals("one without stations is left out", new HashSet<>(Arrays.asList("DE", "FR")), ids);
        assertEquals(2, de.size());

        // A restart (new menu language, a sync or a restore): nothing is downloaded again.
        RadioRepository restarted = radio(dir, 60 * 60_000, null);
        assertEquals(describeGroups(countries), describeGroups(restarted.countries()));
        List<List<Channel>> pages = new ArrayList<>();
        List<Channel> again = restarted.byCountry("DE", added -> pages.add(added));
        assertEquals(describe(de), describe(again));
        assertEquals("the kept list is shown in one go", 1, pages.size());
        assertEquals(1, count(full, countriesPath));
        assertEquals(1, count(full, dePath));
        assertEquals("the station keeps what was worked out from its tags", "pop" + Channel.BETWEEN + "rock",
                again.get(0).tags);
        assertNotEquals("and its genres", 0, again.get(0).genreMask);

        // Older than Refresh lists: downloaded afresh.
        Thread.sleep(20);
        RadioRepository due = radio(dir, 10, null);
        due.countries();
        due.byCountry("DE", added -> true);
        assertEquals(2, count(full, countriesPath));
        assertEquals(2, count(full, dePath));

        // Refresh lists now: what was kept is due too, also after a restart.
        radio(dir, 60 * 60_000, null).makeDue();
        radio(dir, 60 * 60_000, null).countries();
        assertEquals(3, count(full, countriesPath));
    }

    /** Refresh stations with no connection: every list is asked for again, and stays until there is a new one. */
    @Test
    public void refreshingTheStationsOfflineKeepsTheListsThere() throws Exception {
        String countriesPath = "/json/countries", dePath = "/json/stations/bycountrycodeexact/DE", searchPath = "/json/stations/search";
        serveRadio("DE");
        serve(searchPath, new String[]{"[" + station("p1", "Popular One", "pop") + "]", null, null});
        File dir = Fakes.tempDir();
        RadioRepository r = radio(dir, 60 * 60_000, null);
        String countries = describeGroups(r.countries()), de = describe(r.byCountry("DE", added -> true));
        String popular = describe(r.popular());
        assertNotNull(r.cachedCountries());

        r.makeDue();
        routes.clear(); // the directory can't be reached
        assertNull("the countries aren't due", r.cachedCountries());
        assertEquals(countries, describeGroups(r.countries()));
        assertNull("the older countries were taken as new: Refresh stations wouldn't say it failed", r.cachedCountries());
        List<List<Channel>> pages = new ArrayList<>();
        assertEquals(de, describe(r.byCountry("DE", pages::add)));
        assertEquals("the older list is shown in one go", 1, pages.size());
        assertEquals(popular, describe(r.popular()));
        for (String path : new String[]{countriesPath, dePath, searchPath}) assertEquals(path + " wasn't asked for again", 2, count(hits, path));

        // After a restart nothing is in memory: the lists on disk are still there, and still due.
        RadioRepository restarted = radio(dir, 60 * 60_000, null);
        assertEquals(countries, describeGroups(restarted.countries()));
        assertEquals(de, describe(restarted.byCountry("DE", added -> true)));
        assertEquals(popular, describe(restarted.popular()));
        for (String path : new String[]{countriesPath, dePath, searchPath}) assertEquals(path + " was taken as new", 3, count(hits, path));

        // A reply without any country is no new list either.
        serve(countriesPath, new String[]{"[]", null, null});
        assertEquals(countries, describeGroups(r.countries()));

        // The directory is back: its new lists take their place.
        serve(countriesPath, new String[]{"[{\"name\":\"Spain\",\"iso_3166_1\":\"ES\",\"stationcount\":7}]", null, null});
        serve(dePath, new String[]{"[" + station("n1", "Neu", "pop") + "]", null, null});
        assertEquals("ES", r.countries().get(0).id);
        assertNotNull("downloaded just now", r.cachedCountries());
        assertEquals(Collections.singletonList("Neu"), Fakes.names(r.byCountry("DE", added -> true)));
        assertEquals(Collections.singletonList("Neu"), Fakes.names(radio(dir, 60 * 60_000, null).byCountry("DE", added -> true)));
    }

    /** Refresh stations while a list is being read from disk: that list stays due, in memory and at the next start. */
    @Test
    public void refreshWhileAListIsReadFromDiskLeavesItDue() throws Exception {
        serveRadio("DE");
        File dir = Fakes.tempDir();
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        radio(dir, 60 * 60_000, now).byCountry("DE", added -> true);
        serve("/json/stations/bycountrycodeexact/DE", new String[]{"[" + station("n1", "Neu", "pop") + "]", null, null});

        // Refresh comes once the reading has begun: it asks what time it is after it found the file to be fresh.
        RadioRepository r = radio(dir, 60 * 60_000, now);
        boolean[] refreshed = {false};
        r.clock = () -> {
            if (!refreshed[0]) {
                refreshed[0] = true;
                r.makeDue();
            }
            return now.get();
        };
        assertEquals("read from disk", Arrays.asList("Eins DE", "Zwei DE"), Fakes.names(r.byCountry("DE", added -> true)));
        assertTrue(refreshed[0]);
        File[] kept = dir.listFiles((d, name) -> name.startsWith("list-"));
        assertEquals(1, kept.length);
        assertEquals("its file is due as well, for the next start", 0, kept[0].lastModified());
        assertEquals("downloaded, as Refresh asked", Collections.singletonList("Neu"), Fakes.names(r.byCountry("DE", added -> true)));
    }

    /**
     * A station whose picture is in the reply itself (a data: address, longer than a text on disk can be) kept its whole
     * list from being written: it was downloaded again at every start. Only links to pictures are taken.
     */
    @Test
    public void aStationWithItsPictureInTheReplyDoesntKeepItsListFromDisk() throws Exception {
        String large = String.join("", Collections.nCopies(70_000, "A")), one = station("d1", "Data", "pop"), two = station("d2", "Long", "pop");
        serve("/json/stations/bycountrycodeexact/DE", new String[]{"[" + String.join(",",
                one.replace("http://s.example/d1.png", "data:image/png;base64," + large),
                two.replace("http://s.example/d2.png", "http://s.example/" + large),
                station("d3", "Short", "pop").replace("http://s.example/d3.png", "data:image/png;base64,AAAA"),
                station("d4", "Link", "pop")) + "]", null, null});
        File dir = Fakes.tempDir();
        radio(dir, 60 * 60_000, null).byCountry("DE", added -> true);
        List<Channel> restarted = radio(dir, 60 * 60_000, null).byCountry("DE", added -> true);
        assertEquals("read from disk, not downloaded again", 1, count(hits, "/json/stations/bycountrycodeexact/DE"));
        assertEquals(Arrays.asList("Data", "Long", "Short", "Link"), Fakes.names(restarted));
        List<String> logos = new ArrayList<>();
        for (Channel c : restarted) logos.add(c.logo);
        assertEquals(Arrays.asList(null, null, null, "http://s.example/d4.png"), logos);
    }

    /** Older than Refresh lists, with the directory out of reach: the lists on disk show, and are asked for each time. */
    @Test
    public void radioListsThatAreDueStillShowWhenTheDirectoryCantBeReached() throws Exception {
        serveRadio("DE");
        File dir = Fakes.tempDir();
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        RadioRepository first = radio(dir, 60 * 60_000, now);
        String countries = describeGroups(first.countries()), de = describe(first.byCountry("DE", added -> true));
        now.addAndGet(2 * 60 * 60_000);
        routes.clear();
        RadioRepository later = radio(dir, 60 * 60_000, now); // started again: nothing in memory
        for (int asked = 2; asked <= 3; asked++) {
            assertEquals(countries, describeGroups(later.countries()));
            assertNull("the older countries were taken as new", later.cachedCountries());
            assertEquals(de, describe(later.byCountry("DE", added -> true)));
            assertEquals(asked, count(hits, "/json/countries"));
            assertEquals(asked, count(hits, "/json/stations/bycountrycodeexact/DE"));
        }
        try {
            later.byCountry("FR", added -> true);
            fail("a country never downloaded came from nowhere");
        } catch (IOException expected) {
            // couldn't be loaded
        }
    }

    @Test
    public void radioListsInMemoryExpireWhenTheOldestFromDiskIsDue() throws Exception {
        serveRadio("DE");
        File dir = Fakes.tempDir();
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        RadioRepository first = radio(dir, 60 * 60_000, now);
        first.countries();
        now.addAndGet(600);
        // Read back 600 ms after it was fetched: with a 1 s interval it is due 400 ms from now, not in 1 s.
        RadioRepository next = radio(dir, 1000, now);
        next.countries();
        assertEquals(1, count(full, "/json/countries"));
        now.addAndGet(399);
        next.countries();
        assertEquals("not due yet", 1, count(full, "/json/countries"));
        now.addAndGet(2); // 1001 ms after it was fetched, 401 ms after it was read
        next.countries();
        assertEquals(2, count(full, "/json/countries"));
    }

    @Test
    public void oneRadioListDueLeavesTheOthersAsTheyAre() throws Exception {
        serveRadio("DE");
        String countriesPath = "/json/countries", dePath = "/json/stations/bycountrycodeexact/DE";
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        RadioRepository r = new RadioRepository(Fakes.tempDir(), base);
        r.clock = now::get;
        r.setMaxAge(1000);
        r.countries();
        now.addAndGet(600);
        List<Channel> de = r.byCountry("DE", added -> true);
        now.addAndGet(401); // the countries are 1001 ms old, due; Germany's stations 401 ms
        r.countries();
        assertEquals("the countries are downloaded again", 2, count(full, countriesPath));
        assertSame("Germany's stations stay in memory, not read from disk again", de, r.byCountry("DE", added -> true));
        assertEquals(1, count(full, dePath));
        now.addAndGet(600); // 1001 ms old: due as well
        assertNotSame(de, r.byCountry("DE", added -> true));
        assertEquals(2, count(full, dePath));
    }

    @Test
    public void radioCountriesTakeTheTvListsNamesAlsoWhenTheyArriveLater() throws Exception {
        serve("/json/countries", new String[]{"[{\"name\":\"Hong Kong\",\"iso_3166_1\":\"HK\",\"stationcount\":3}]", null, null});
        String android = I18n.countryEnglish("HK"); // "Hong Kong SAR China"; iptv-org's TV list says "Hong Kong"
        assertNotEquals("Hong Kong", android);
        try {
            I18n.catalogCountryNames(java.util.Collections.emptyMap()); // the TV list isn't read yet
            RadioRepository r = new RadioRepository(Fakes.tempDir(), base);
            List<Group> before = r.countries();
            assertEquals(Util.flag("HK") + "  " + android, before.get(0).label);
            assertSame("named once while the names stay", before, r.cachedCountries());

            I18n.catalogCountryNames(new java.util.HashMap<>(java.util.Map.of("HK", "Hong Kong"))); // the TV list arrives
            List<Group> after = r.cachedCountries();
            assertEquals("as the TV list names it", Util.flag("HK") + "  Hong Kong", after.get(0).label);
            assertSame(after, r.countries());
            I18n.catalogCountryNames(new java.util.HashMap<>(java.util.Map.of("HK", "Hong Kong"))); // read again, the same names
            assertSame("the same names: not named again", after, r.cachedCountries());
            assertEquals("downloaded once", 1, count(full, "/json/countries"));
        } finally {
            I18n.catalogCountryNames(java.util.Collections.emptyMap());
        }
    }

    /**
     * The Prime time filter lists the stations of its countries, each country downloaded once, and never the most
     * listened-to ones (until 2026-12-28 it was their first 2,000); Popular worldwide keeps its own 300, and neither is
     * downloaded again for the other, nor for another broadcast language.
     */
    @Test
    public void thePrimeTimeFilterListsItsCountriesNotTheMostListenedTo() throws Exception {
        String de = "/json/stations/bycountrycodeexact/DE", fr = "/json/stations/bycountrycodeexact/FR";
        serve("/json/countries", new String[]{COUNTRIES, null, null});
        serve("/json/stations/search", new String[]{"[" + station("p1", "Popular One", "pop") + "]", null, null});
        serve(de, new String[]{"[" + station("d1", "Eins", "pop") + "," + station("d2", "Zwei", "pop") + "]", null, null});
        serve(fr, new String[]{"[" + station("f1", "Un", "pop") + "]", null, null});
        PrimeClock.at("2026-12-28T19:30:00Z"); // 20:30 in Berlin and Paris
        try {
            RadioRepository r = radio(null, 60 * 60_000, new AtomicLong(System.currentTimeMillis()));
            for (boolean prime : new boolean[]{false, true, false, true}) {
                List<Channel> got = Collections.synchronizedList(new ArrayList<>());
                (prime ? new RadioBrowse.Query(null, null, "", "any", true, false) : RadioBrowse.Query.popular()).load(r, got::addAll);
                assertEquals(prime ? "every station of Germany and France" : "the most listened-to", prime ? 3 : 1, got.size());
            }
            assertEquals("the most listened-to, once", 1, count(full, "/json/stations/search"));
            assertEquals("Germany's, once", 1, count(full, de));
            assertEquals("France's, once", 1, count(full, fr));
            new RadioBrowse.Query(null, null, "", "fr", true, false).load(r, added -> true);
            assertEquals("another language is the same countries: nothing is asked", 1, count(full, de));
            assertEquals(1, count(full, fr));
            assertEquals(1, count(full, "/json/stations/search"));
            for (String address : addresses) {
                if (address.startsWith("/json/stations/search")) assertTrue("Popular worldwide's own: " + address, address.contains("limit=300"));
            }
        } finally {
            PrimeClock.reset();
        }
    }

    @Test
    public void anotherGenreOrLanguageDoesntDownloadAWorldwideSearchAgain() throws Exception {
        serve("/json/stations/search", new String[]{"[" + station("j1", "Jazz One", "jazz") + ","
                + station("j2", "Jazz Rock", "rock") + "]", null, null});
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        RadioRepository r = radio(null, 60 * 60_000, now);
        List<Channel> all = new ArrayList<>();
        new RadioBrowse.Query(null, null, "jazz", "en", false, false).load(r, added -> all.addAll(added));
        assertEquals(2, all.size());
        assertEquals(1, count(full, "/json/stations/search"));
        // Rock only: the stations found are filtered again, not downloaded again.
        List<Channel> rock = new ArrayList<>();
        new RadioBrowse.Query(null, "rock", "jazz", "en", false, false).load(r, added -> rock.addAll(added));
        assertEquals(1, rock.size());
        assertEquals("Jazz Rock", rock.get(0).name);
        // A search worldwide doesn't ask the directory for a broadcast language: in another, it is the same search,
        // still in memory.
        new RadioBrowse.Query(null, null, "jazz", "fr", false, false).load(r, added -> true);
        assertEquals(1, count(full, "/json/stations/search"));
        // Another search is downloaded, and so is this one once it is older than Refresh lists.
        r.search("rock", added -> true);
        assertEquals(2, count(full, "/json/stations/search"));
        now.addAndGet(60 * 60_000 + 1);
        r.search("jazz", added -> true);
        assertEquals(3, count(full, "/json/stations/search"));
        // One that was stopped halfway is never kept as if complete.
        r.makeDue();
        try {
            r.search("jazz", added -> false);
            fail("not stopped");
        } catch (IOException cancelled) {
            // moved on
        }
        r.search("jazz", added -> true);
        assertEquals(5, count(full, "/json/stations/search"));
    }

    @Test
    public void onlyTheStationListsUsedLastStayOnDisk() throws Exception {
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_SAVED_LISTS + 2; i++) codes.add("C" + (char) ('A' + i));
        serveRadio(codes.toArray(new String[0]));
        File dir = Fakes.tempDir();
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        RadioRepository r = radio(dir, 60 * 60_000, now);
        for (String code : codes) {
            r.byCountry(code, added -> true);
            now.addAndGet(1000); // apart in time, so the last use is clear
        }
        Set<String> kept = new HashSet<>();
        // The newest first: reading one back doesn't drop another, downloading one again does.
        for (int i = codes.size() - 1; i >= 0; i--) {
            String code = codes.get(i);
            RadioRepository fresh = radio(dir, 60 * 60_000, now); // memory empty: reads disk when it can
            int before = count(full, "/json/stations/bycountrycodeexact/" + code);
            fresh.byCountry(code, added -> true);
            if (count(full, "/json/stations/bycountrycodeexact/" + code) == before) kept.add(code);
            now.addAndGet(1000);
        }
        assertEquals(new HashSet<>(codes.subList(2, codes.size())), kept);
    }

    // ------------------------------------------------------------------ conditional downloads

    @Test
    public void unchangedListsKeepTheirFilesSignatureAndMergedCatalog() throws Exception {
        String[] names = TvRepository.FILES;
        for (String n : names) serve("/api/" + n, new String[]{"[]", "\"" + n + "-v1\"", null});
        File dir = Fakes.tempDir();
        for (String n : names) assertTrue(Http.download(base + "/api/" + n, new File(dir, n), true));
        File catalog = new File(dir, "catalog.bin");
        long old = System.currentTimeMillis() - 2L * 24 * 60 * 60_000;
        for (File f : dir.listFiles()) assertTrue(f.setLastModified(old));
        TvRepository.write(new TvRepository.Catalog(), catalog, TvRepository.signature(dir)); // made from the lists as they are
        assertTrue(catalog.setLastModified(old));
        byte[] catalogBytes = Files.readAllBytes(catalog.toPath());

        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        assertTrue(TvRepository.due(dir));
        String before = TvRepository.signature(dir);
        new TvRepository().refresh(dir, base + "/api/");
        for (String n : names) {
            assertEquals(n, 1, count(full, "/api/" + n));
            assertEquals(n, 1, count(notModified, "/api/" + n));
            assertEquals(n + " untouched", old, new File(dir, n).lastModified());
        }
        assertEquals("a 304 is no new content", before, TvRepository.signature(dir));
        assertEquals("the catalog isn't merged again", old, catalog.lastModified());
        assertArrayEquals(catalogBytes, Files.readAllBytes(catalog.toPath()));
        assertFalse("checked just now", TvRepository.due(dir));
    }

    @Test
    public void missingBlocklistDefersBothListsAndTheirRefreshUntilRetry() throws Exception {
        File dir = Fakes.tempDir();
        for (String name : TvRepository.FILES) {
            if (!name.equals("blocklist.json") && !name.equals(ExtraChannels.FREE_TV) && !name.equals(ExtraChannels.FAMELACK))
                Files.write(new File(dir, name).toPath(), "[]".getBytes(StandardCharsets.UTF_8));
        }
        new TvRepository().refresh(dir, base + "/api/");
        assertEquals(1, count(hits, "/api/blocklist.json"));
        assertEquals(0, count(hits, "/api/" + ExtraChannels.FREE_TV));
        assertEquals(0, count(hits, "/api/" + ExtraChannels.FAMELACK));
        assertFalse(TvRepository.due(dir));
        assertTrue(new File(dir, "blocklist.json.tried").delete());
        assertTrue(TvRepository.due(dir));
    }

    @Test
    public void bothExtraDownloadsStartBeforeEitherFinishes() throws Exception {
        CountDownLatch started = new CountDownLatch(2);
        AtomicInteger overlapped = new AtomicInteger();
        try (ServerSocket concurrent = TestServer.start(r -> {
            if (r.path.equals("/" + ExtraChannels.FREE_TV) || r.path.equals("/" + ExtraChannels.FAMELACK)) {
                started.countDown();
                try {
                    if (started.await(3, TimeUnit.SECONDS)) overlapped.incrementAndGet();
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
            return TestServer.reply(200, "", "[]");
        }, task -> new Thread(task).start())) {
            base = "http://127.0.0.1:" + concurrent.getLocalPort();
            File dir = Fakes.tempDir();
            try {
                new TvRepository().refresh(dir, base + "/");
            } catch (IOException ignored) {
                // Android JSON reader unavailable here. Both files must already be saved.
            }
            assertEquals(2, overlapped.get());
            assertEquals(2, new File(dir, ExtraChannels.FREE_TV).length());
            assertEquals(2, new File(dir, ExtraChannels.FAMELACK).length());
        }
    }

    @Test
    public void unusableExtrasNeverScanTheBaseCatalog() {
        Map<String, Channel> untouched = new HashMap<String, Channel>() {
            @Override public java.util.Collection<Channel> values() {
                throw new AssertionError("indexed the base catalog");
            }
        };
        for (boolean readable : new boolean[]{true, false}) {
            List<ExtraChannels.Entry> entries = readable ? Collections.emptyList()
                    : Collections.singletonList(new ExtraChannels.Entry());
            assertTrue(TvRepository.mergeExtras(readable, entries, Collections.emptyList(), untouched, id -> null,
                    Collections.emptyMap(), Collections.emptyMap(), Collections.emptySet()).isEmpty());
        }
    }

    @Test
    public void aListThatOnlyAddsChannelsAndCantBeHadWaitsForTheNextRefresh() throws Exception {
        for (String n : TvRepository.FILES) if (!n.equals(ExtraChannels.FAMELACK)) serve("/api/" + n, new String[]{"[]", "\"" + n + "\"", null});
        File dir = Fakes.tempDir();
        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        refreshIgnoringTheMerge(dir);
        assertEquals("asked for", 1, count(hits, "/api/" + ExtraChannels.FAMELACK));
        assertFalse("its list isn't there", new File(dir, ExtraChannels.FAMELACK).exists());
        // (In unit tests the merge itself fails, so other lists are due: only this one counts here.)
        assertTrue("not due again at the next start", TvRepository.fresh(new File(dir, ExtraChannels.FAMELACK)));
        refreshIgnoringTheMerge(dir);
        assertEquals("not asked for again before the Refresh lists interval", 1, count(hits, "/api/" + ExtraChannels.FAMELACK));

        // A list the catalog can't do without is asked for again at the next start.
        assertTrue(new File(dir, "channels.json").delete());
        routes.remove("/api/channels.json");
        refreshIgnoringTheMerge(dir);
        assertFalse(TvRepository.fresh(new File(dir, "channels.json")));
    }

    /** Unit tests have no Android JSON reader to merge with: what counts here is what was downloaded. */
    private void refreshIgnoringTheMerge(File dir) {
        try {
            new TvRepository().refresh(dir, base + "/api/");
        } catch (IOException ignored) {
            // merged on the device
        }
    }

    @Test
    public void conditionalDownloadsFollowTheServer() throws Exception {
        File dir = Fakes.tempDir();
        // ETag: unchanged → 304; changed → the new content and, next time, the new ETag.
        String[] tagged = {"one", "\"a\"", null};
        serve("/tagged", tagged);
        File f = new File(dir, "tagged.json");
        assertTrue(Http.download(base + "/tagged", f, true));
        assertEquals("null|null", asked.get("/tagged"));
        assertFalse(Http.download(base + "/tagged", f, true));
        assertEquals("\"a\"|null", asked.get("/tagged"));
        tagged[0] = "two";
        tagged[1] = "\"b\"";
        assertTrue(Http.download(base + "/tagged", f, true));
        assertEquals("two", Fakes.read(f));
        assertFalse(Http.download(base + "/tagged", f, true));
        assertEquals("\"b\"|null", asked.get("/tagged"));
        assertEquals(2, count(notModified, "/tagged"));

        // Last-Modified only.
        String date = "Wed, 16 Dec 2026 10:00:00 GMT";
        serve("/dated", new String[]{"dated", null, date});
        File d = new File(dir, "dated.json");
        assertTrue(Http.download(base + "/dated", d, true));
        assertFalse(Http.download(base + "/dated", d, true));
        assertEquals("null|" + date, asked.get("/dated"));

        // Neither: downloaded each time, as before.
        serve("/plain", new String[]{"plain", null, null});
        File p = new File(dir, "plain.json");
        assertTrue(Http.download(base + "/plain", p, true));
        assertTrue(Http.download(base + "/plain", p, true));
        assertEquals("null|null", asked.get("/plain"));
        assertEquals(2, count(full, "/plain"));
        assertEquals("plain", Fakes.read(p));

        // Without the file, its old validators are not sent: a 304 would leave nothing.
        assertTrue(f.delete());
        assertTrue(Http.download(base + "/tagged", f, true));
        assertEquals("null|null", asked.get("/tagged"));
        assertEquals("two", Fakes.read(f));
    }

    @Test
    public void refreshChannelListDownloadsInFullAndRepairsADamagedList() throws Exception {
        String good = "[{\"code\":\"DE\",\"name\":\"Germany\"}]";
        serve("/api/countries.json", new String[]{good, "\"c1\"", null});
        File dir = Fakes.tempDir();
        File f = new File(dir, "countries.json");
        assertTrue(Http.download(base + "/api/countries.json", f, true));
        String damaged = "[{\"code\":\"D";
        Files.write(f.toPath(), damaged.getBytes(StandardCharsets.UTF_8)); // what identifies the good copy is still kept
        // Asked only for something newer, the server says "not modified" and the damage stays.
        assertFalse(Http.download(base + "/api/countries.json", f, true));
        assertEquals(damaged, Fakes.read(f));

        TvRepository.fetch(base + "/api/", "countries.json", dir, true, m -> { });
        assertEquals("asked for in full", "null|null", asked.get("/api/countries.json"));
        assertEquals(good, Fakes.read(f));
        assertEquals(2, count(full, "/api/countries.json"));
        // What identifies the new copy is kept: next time it is asked for only when it changed.
        assertFalse(Http.download(base + "/api/countries.json", f, true));
        assertEquals("\"c1\"|null", asked.get("/api/countries.json"));
    }

    /**
     * Refresh channel list when a list the catalog needs can't be had: it fails with that (the screen says so), and
     * the copies on disk aren't merged again as if they were new. Only the lists that can be missing are let go.
     */
    @Test
    public void refreshChannelListSaysSoWhenTheListsCantBeDownloaded() throws Exception {
        File dir = Fakes.tempDir();
        for (String n : TvRepository.FILES) Files.write(new File(dir, n).toPath(), "[]".getBytes(StandardCharsets.UTF_8));
        TvRepository.Catalog last = new TvRepository.Catalog();
        Channel one = Fakes.channel("one.fr", "Channel One", "https://example.com/one.m3u8");
        one.country = "FR";
        last.all.add(one);
        last.sortedIn = I18n.sortLanguage();
        File catalog = new File(dir, "catalog.bin");
        TvRepository.write(last, catalog, TvRepository.signature(dir));
        byte[] merged = Files.readAllBytes(catalog.toPath());
        TvRepository.maxAgeMs = 24L * 60 * 60_000;

        // Nothing is served. WorldTV opened in Radio, so no TV list is there yet: the one on disk shows.
        TvRepository tv = new TvRepository();
        for (int i = 0; i < 2; i++) { // then again, with that list on screen
            TvRepository.Data before = tv.data();
            try {
                tv.load(dir, base + "/api/", true, m -> { });
                fail("a refresh that downloaded nothing said nothing");
            } catch (IOException e) {
                assertTrue("not for what couldn't be downloaded: " + e, e instanceof Http.Status);
            }
            assertNotNull("the channels on disk don't show", tv.data());
            assertEquals(Collections.singletonList("Channel One"), Fakes.names(tv.data().all));
            if (before != null) assertSame("made again although nothing is new", before, tv.data());
        }
        assertArrayEquals("the merged catalog was written again", merged, Files.readAllBytes(catalog.toPath()));

        // By itself: not forced, the older copy of any list will do; forced, only of one that can be missing.
        File channels = new File(dir, "channels.json"), feeds = new File(dir, "feeds.json");
        assertTrue(channels.setLastModified(1000) && feeds.setLastModified(1000));
        assertEquals(channels, TvRepository.fetch(base + "/api/", "channels.json", dir, false, m -> { }));
        assertEquals(feeds, TvRepository.fetch(base + "/api/", "feeds.json", dir, true, m -> { }));
        try {
            TvRepository.fetch(base + "/api/", "channels.json", dir, true, m -> { });
            fail("the older copy was taken for a new one");
        } catch (Http.Status expected) {
            assertEquals(404, expected.code);
        }
        assertEquals("the older copy stays", "[]", Fakes.read(channels));
    }

    /**
     * A server that takes the question and never answers is asked for one list, not for each of them after the other
     * (audit, 2026-12-31: two minutes for the set, with the lists locked). What is on disk stays in use.
     */
    @Test
    public void aServerThatNeverAnswersIsAskedForOneListOnly() throws Exception {
        File dir = Fakes.tempDir();
        for (String n : TvRepository.FILES) {
            File f = new File(dir, n);
            Files.write(f.toPath(), "[]".getBytes(StandardCharsets.UTF_8));
            assertTrue(f.setLastModified(1000));
        }
        TvRepository.Catalog last = new TvRepository.Catalog();
        last.all.add(Fakes.channel("one.fr", "Channel One", "https://example.com/one.m3u8"));
        TvRepository.write(last, new File(dir, "catalog.bin"), TvRepository.signature(dir));
        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        int readMs = Http.READ_MS;
        Http.READ_MS = 300;
        AtomicInteger asks = new AtomicInteger();
        java.util.concurrent.ExecutorService each = java.util.concurrent.Executors.newCachedThreadPool();
        try (ServerSocket silent = TestServer.start(r -> {
            asks.incrementAndGet();
            TestServer.pause(3_000);
            return TestServer.reply(200, "", "[]");
        }, each)) {
            assertNull("nothing was had, so nothing is new", new TvRepository().refresh(dir, "http://127.0.0.1:" + silent.getLocalPort() + "/"));
            assertEquals(1, asks.get());
            // The next update asks again.
            new TvRepository().refresh(dir, "http://127.0.0.1:" + silent.getLocalPort() + "/");
            assertEquals(2, asks.get());
        } finally {
            Http.READ_MS = readMs;
            each.shutdownNow();
        }
    }

    /** A list that only trickles in is given up on after its time, and the copy there stays; one that keeps coming is waited for. */
    @Test
    public void aDownloadThatTricklesIsGivenUpOn() throws Exception {
        String body = new String(new char[30_000]).replace('\0', 'x'); // a second and a half from that server
        int wholeMs = Http.WHOLE_MS, steady = Http.STEADY;
        File f = new File(Fakes.tempDir(), "list.json");
        Files.write(f.toPath(), "before".getBytes(StandardCharsets.UTF_8));
        try (ServerSocket slow = TestServer.slow(r -> TestServer.reply(200, "", body), r -> new Thread(r).start())) {
            String url = "http://127.0.0.1:" + slow.getLocalPort() + "/list.json";
            Http.WHOLE_MS = 400;
            Http.STEADY = 100_000; // five times as fast as it comes
            assertThrows(Http.TooLong.class, () -> Http.download(url, f, true));
            assertEquals("before", Fakes.read(f));
            Http.STEADY = 4_000; // it comes five times as fast
            assertTrue(Http.download(url, f, true));
            assertEquals(body, Fakes.read(f));
        } finally {
            Http.WHOLE_MS = wholeMs;
            Http.STEADY = steady;
        }
    }

    @Test
    public void offlineWithAListThatCantBeReadTheChannelsMergedLastTimeStillShow() throws Exception {
        // Nothing is served: offline. The lists on disk are damaged, cut short, so they can't be merged, and the
        // merged catalog was made from downloads since replaced.
        File dir = Fakes.tempDir();
        for (String n : TvRepository.FILES) Files.write(new File(dir, n).toPath(), "[{".getBytes(StandardCharsets.UTF_8));
        TvRepository.Catalog last = new TvRepository.Catalog();
        Channel one = Fakes.channel("one.fr", "Channel One", "https://example.com/one.m3u8");
        one.country = "FR";
        last.all.add(one);
        File catalog = new File(dir, "catalog.bin");
        TvRepository.write(last, catalog, "made from downloads since replaced");
        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        TvRepository tv = new TvRepository();
        tv.load(dir, base + "/api/", false, m -> { });
        assertEquals(1, tv.data().all.size());
        assertEquals("Channel One", tv.data().all.get(0).name);
        assertEquals(1, tv.data().byCountry.get("FR").size());

        // Refresh channel list says so: the failure is shown, and what is on screen stays.
        try {
            tv.load(dir, base + "/api/", true, m -> { });
            fail("a refresh that failed said nothing");
        } catch (IOException expected) {
            assertEquals("Channel One", tv.data().all.get(0).name);
        }

        // A catalog cut short isn't shown: the failure stands.
        byte[] whole = Files.readAllBytes(catalog.toPath());
        Files.write(catalog.toPath(), Arrays.copyOf(whole, whole.length - 4));
        try {
            new TvRepository().load(dir, base + "/api/", false, m -> { });
            fail("a damaged catalog was shown");
        } catch (IOException expected) {
            // no channel list
        }
    }

    /**
     * WorldTV closed while a refresh had put new lists in place but not merged them yet: the next start shows the
     * channels merged before at once, asking the servers for nothing, and the lists are due, so that they are merged
     * for the start after that, which shows the new channels.
     */
    @Test
    public void aRefreshCutOffBeforeItsMergeStartsFromTheChannelsMergedBefore() throws Exception {
        for (String n : TvRepository.FILES) serve("/api/" + n, new String[]{"[]", "\"" + n + "\"", null});
        File dir = Fakes.tempDir(), catalog = new File(dir, "catalog.bin");
        for (String n : TvRepository.FILES) Files.write(new File(dir, n).toPath(), "[]".getBytes(StandardCharsets.UTF_8));
        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        TvRepository.write(catalogOf("Channel One", "xx"), catalog, TvRepository.signature(dir));
        assertFalse("merged from the lists there", TvRepository.due(dir));

        File streams = new File(dir, "streams.json"); // the new one, downloaded just now
        Files.write(streams.toPath(), "[ ]".getBytes(StandardCharsets.UTF_8));
        for (int start = 1; start <= 2; start++) { // the next start may be cut off before its refresh as well
            TvRepository tv = new TvRepository();
            tv.load(dir, base + "/api/", false, m -> fail("nothing to wait for: " + m));
            assertEquals(Collections.singletonList("Channel One"), Fakes.names(tv.data().all));
            assertTrue("the new lists were never merged, start " + start, TvRepository.due(dir));
        }
        assertTrue("asked for although the lists are fresh: " + hits, hits.isEmpty());

        // The refresh merges the lists there although none changed on the server. Unit tests have no Android JSON
        // reader to merge with: that it tries shows by the first list it can't read being asked for in full next time.
        assertTrue(TvRepository.fresh(new File(dir, "countries.json")));
        refreshIgnoringTheMerge(dir);
        assertFalse("not merged", TvRepository.fresh(new File(dir, "countries.json")));

        // What the refresh ends with, once it has merged them.
        assertTrue(new File(dir, "countries.json").setLastModified(System.currentTimeMillis()));
        TvRepository.write(catalogOf("Channel Two", I18n.sortLanguage()), catalog, TvRepository.signature(dir));
        TvRepository tv = new TvRepository();
        tv.load(dir, base + "/api/", false, m -> fail("nothing to wait for: " + m));
        assertEquals(Collections.singletonList("Channel Two"), Fakes.names(tv.data().all));
        assertFalse("merged, and still due", TvRepository.due(dir));
    }

    /** A merged catalog of one channel, in order for a menu language. */
    private static TvRepository.Catalog catalogOf(String name, String sortedIn) {
        TvRepository.Catalog c = new TvRepository.Catalog();
        c.all.add(Fakes.channel(name, name, "https://example.com/one.m3u8"));
        c.sortedIn = sortedIn;
        return c;
    }

    @Test
    public void aListDownloadedWhileTheClockWasAheadIsntFreshForEver() throws Exception {
        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        File dir = Fakes.tempDir();
        File channels = new File(dir, "channels.json"), blocklist = new File(dir, "blocklist.json");
        Files.write(channels.toPath(), "[]".getBytes(StandardCharsets.UTF_8));
        Files.write(blocklist.toPath(), "[]".getBytes(StandardCharsets.UTF_8));
        long ahead = System.currentTimeMillis() + 10L * 24 * 60 * 60_000; // ten days ahead
        assertTrue(channels.setLastModified(ahead));
        assertTrue(blocklist.setLastModified(ahead));
        assertFalse("ten days in the future, and the list was taken as new", TvRepository.fresh(channels));
        assertFalse(TvRepository.fresh(blocklist));
        // Found unchanged on the server now: fresh from now, though the file keeps the time of its content.
        Http.keep(channels, new String[]{"\"v1\"", null});
        assertTrue(TvRepository.fresh(channels));
        assertEquals(ahead / 1000, channels.lastModified() / 1000);
        // An optional list that couldn't be had, last tried in the future, is asked for again too.
        File tried = new File(dir, "blocklist.json.tried");
        Files.write(tried.toPath(), new byte[0]);
        assertTrue(tried.setLastModified(ahead));
        assertFalse(TvRepository.fresh(blocklist));
    }

    @Test
    public void aListThatCantBeReadIsDownloadedInFullTheNextTime() throws Exception {
        String[] names = TvRepository.FILES;
        for (String n : names) serve("/api/" + n, new String[]{"[]", "\"" + n + "\"", null});
        File dir = Fakes.tempDir();
        for (String n : names) assertTrue(Http.download(base + "/api/" + n, new File(dir, n), true));
        File countries = new File(dir, "countries.json");
        Files.write(countries.toPath(), "[{\"code\":".getBytes(StandardCharsets.UTF_8)); // damaged on disk, still fresh

        TvRepository.maxAgeMs = 24L * 60 * 60_000;
        try {
            new TvRepository().load(dir, base + "/api/", false, m -> { });
            fail("a damaged list was merged");
        } catch (IOException expected) {
            // the channel list can't be shown
        }
        assertTrue("due at once", TvRepository.due(dir));
        try {
            new TvRepository().load(dir, base + "/api/", false, m -> { });
        } catch (IOException ignored) {
            // Unit tests have no Android JSON reader to merge with: what counts is what was downloaded.
        }
        assertEquals("asked for in full, not found unchanged", "null|null", asked.get("/api/countries.json"));
        assertEquals("[]", Fakes.read(countries));
        assertEquals(2, count(full, "/api/countries.json"));
        assertEquals(0, count(notModified, "/api/countries.json"));
    }

    @Test
    public void checkedAtIsTheLaterOfTheDownloadAndTheLastCheck() throws Exception {
        File dir = Fakes.tempDir();
        File f = new File(dir, "x.json");
        assertEquals(0, Http.checkedAt(f));
        Files.write(f.toPath(), "x".getBytes(StandardCharsets.UTF_8));
        long old = System.currentTimeMillis() - 3L * 24 * 60 * 60_000;
        assertTrue(f.setLastModified(old));
        assertEquals(old, Http.checkedAt(f));
        long before = System.currentTimeMillis() - 1000;
        Http.keep(f, new String[]{"\"e\"", null});
        assertTrue(Http.checkedAt(f) >= before);
        assertEquals("the file keeps the time of its content", old, f.lastModified());
    }

    /**
     * The server says a file is unchanged: its time of check moves on, but what identifies it isn't written again
     * (the same file, not a new one put in its place); when the "not modified" brings something new, it is.
     */
    @Test
    public void anUnchangedFileOnlyNotesTheTimeOfTheCheck() throws Exception {
        String[] tagged = {"one", "\"a\"", null};
        serve("/tagged", tagged);
        File dir = Fakes.tempDir();
        File f = new File(dir, "tagged.json");
        assertTrue(Http.download(base + "/tagged", f, true));
        File meta = new File(dir, "tagged.json.etag");
        String text = Fakes.read(meta);
        assertTrue(text.contains("\"a\""));
        Object same = fileKey(meta);
        long old = System.currentTimeMillis() - 3L * 24 * 60 * 60_000;
        assertTrue(f.setLastModified(old));
        assertTrue(meta.setLastModified(old));
        assertEquals(old, Http.checkedAt(f));

        long before = System.currentTimeMillis() - 1000;
        assertFalse(Http.download(base + "/tagged", f, true));
        assertEquals(1, count(notModified, "/tagged"));
        assertTrue("the check is noted", Http.checkedAt(f) >= before);
        assertEquals(old, f.lastModified());
        assertEquals(text, Fakes.read(meta));
        assertEquals("not written again", same, fileKey(meta));

        // The "not modified" adds a Last-Modified it hadn't sent before: that is kept.
        String date = "Wed, 16 Dec 2026 10:00:00 GMT";
        tagged[2] = date;
        assertFalse(Http.download(base + "/tagged", f, true));
        assertEquals("\"a\"\n" + date + "\n", Fakes.read(meta));
        assertEquals("one", Fakes.read(f));
    }

    private static Object fileKey(File f) throws IOException {
        Object key = Files.readAttributes(f.toPath(), java.nio.file.attribute.BasicFileAttributes.class).fileKey();
        assertNotNull("this file system tells files apart", key);
        return key;
    }

    // ------------------------------------------------------------------ the guide index

    /** A guide index of one entry, written in dir as the Guide keeps it. */
    private static File guideIndex(File dir) throws IOException {
        File index = new File(dir, "guides.txt");
        Files.write(index.toPath(), ("A.us\tSD\thttps://g.example/a.xml\tA.us@SD\n").getBytes(StandardCharsets.UTF_8));
        return index;
    }

    @Test
    public void guideIndexRecentlyFoundUnchangedIsNotAskedForAgain() throws Exception {
        File dir = Fakes.tempDir();
        File index = guideIndex(dir);
        long old = System.currentTimeMillis() - 30L * 24 * 60 * 60_000;
        assertTrue(index.setLastModified(old));
        Http.keep(index, new String[]{"\"g\"", null}); // the server said "not modified" just now

        Guide g = new Guide(dir);
        g.loadIndex(base + "/guides.json", true);
        assertTrue(g.hasIndex());
        assertEquals("fresh: not asked again", 0, count(hits, "/guides.json"));

        // Without that check the index is due, and asked for (the server hasn't got it: the one read stays).
        for (File f : dir.listFiles()) assertTrue(f.setLastModified(old));
        Guide due = new Guide(dir);
        due.loadIndex(base + "/guides.json", true);
        assertTrue(due.hasIndex());
        assertTrue("due: asked for", count(hits, "/guides.json") > 0);
        g.shutdown();
        due.shutdown();
    }

    /**
     * Opening the Guide asks for the index (Guide.loadIndex with what to do once it is there): read from disk the
     * first time, the Guide is filled with it; asked again while it is fresh, nothing changed, so nothing is filled.
     */
    @Test
    public void guideIndexAskedForAgainWhileFreshFillsNothing() throws Exception {
        File dir = Fakes.tempDir();
        File index = guideIndex(dir);
        Http.keep(index, new String[]{"\"g\"", null}); // checked just now: fresh, never asked for over the network

        Guide g = new Guide(dir);
        AtomicInteger filled = new AtomicInteger(), failed = new AtomicInteger();
        g.loadIndex(filled::incrementAndGet, e -> failed.incrementAndGet());
        drain(g);
        assertTrue(g.hasIndex());
        assertEquals("the index read from disk fills the Guide", 1, filled.get());
        g.loadIndex(filled::incrementAndGet, e -> failed.incrementAndGet());
        drain(g);
        assertEquals("the same index asked for again fills nothing", 1, filled.get());
        assertEquals(0, failed.get());
        g.shutdown();
    }

    /**
     * Two ask for the index before there is one (the info bar, then the Guide opened meanwhile): the second, queued
     * behind the first that read it, is told of it as well, or the Guide would wait for it for good.
     */
    @Test
    public void guideIndexAskedForTwiceBeforeItIsReadTellsBoth() throws Exception {
        File dir = Fakes.tempDir();
        File index = guideIndex(dir);
        Http.keep(index, new String[]{"\"g\"", null}); // fresh: read from disk, never asked for over the network

        Guide g = new Guide(dir);
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        work(g).execute(() -> {
            try {
                hold.await(); // the guide's thread is busy until both have asked
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        AtomicInteger info = new AtomicInteger(), guide = new AtomicInteger(), failed = new AtomicInteger();
        g.loadIndex(info::incrementAndGet, e -> failed.incrementAndGet());
        g.loadIndex(guide::incrementAndGet, e -> failed.incrementAndGet());
        assertFalse("read before the test let it", g.hasIndex());
        hold.countDown();
        drain(g);
        assertTrue(g.hasIndex());
        assertEquals("the first to ask is told", 1, info.get());
        assertEquals("the second, which asked before there was an index, is told too", 1, guide.get());
        assertEquals(0, failed.get());
        g.shutdown();
    }

    /** Waits for what the guide's thread was given so far. */
    private static void drain(Guide g) throws Exception {
        work(g).submit(() -> { }).get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    /** The guide's own thread. */
    private static java.util.concurrent.ExecutorService work(Guide g) throws Exception {
        java.lang.reflect.Field work = Guide.class.getDeclaredField("work");
        work.setAccessible(true);
        return (java.util.concurrent.ExecutorService) work.get(g);
    }

    /**
     * The index left out a file that is gone. The server's index is asked for only when it changed all the same,
     * and while it stays the same only the files left out are checked again: one that is back joins the index.
     */
    @Test
    public void guideIndexUnchangedChecksOnlyTheFilesLeftOut() throws Exception {
        serve("/guides.json", new String[]{"[]", "\"g\"", null});
        serve("/epg/there.xml", new String[]{"<tv/>", null, null}); // "/epg/gone.xml" answers 404 for now
        File dir = Fakes.tempDir();
        File index = new File(dir, "guides.txt");
        Guide.Entry there = new Guide.Entry("A.us", "SD", base + "/epg/there.xml", "A.us@SD");
        Guide.Entry gone = new Guide.Entry("B.us", "SD", base + "/epg/gone.xml", "B.us@SD");

        // Downloaded in full, as Guide.loadIndex does (Android's JSON reader isn't there in unit tests: the
        // entries stand for what it read).
        List<Guide.Entry> kept = Http.getIfChanged(base + "/guides.json", true, index, true,
                in -> Guide.keepIndex(new ArrayList<>(Arrays.asList(there, gone)), index));
        assertEquals(Arrays.asList(there), kept);
        assertEquals(1, count(full, "/guides.json"));
        assertEquals(1, count(hits, "/epg/there.xml"));
        assertEquals(1, count(hits, "/epg/gone.xml"));
        String onDisk = Fakes.read(index);

        // Due again: the index is asked for only when it changed, and only the file left out is checked.
        long old = System.currentTimeMillis() - 30L * 24 * 60 * 60_000;
        for (File f : dir.listFiles()) assertTrue(f.setLastModified(old));
        Guide g = new Guide(dir);
        g.loadIndex(base + "/guides.json", true);
        assertEquals("\"g\"|null", asked.get("/guides.json"));
        assertEquals(1, count(notModified, "/guides.json"));
        assertEquals(1, count(full, "/guides.json"));
        assertEquals("not checked again", 1, count(hits, "/epg/there.xml"));
        assertEquals(2, count(hits, "/epg/gone.xml"));
        assertEquals(1, g.refs("A.us").size());
        assertTrue(g.refs("B.us").isEmpty());
        assertEquals(onDisk, Fakes.read(index));
        assertEquals("nothing came back: not written again", old, index.lastModified());

        // The file is back: it joins the index, kept on disk too.
        serve("/epg/gone.xml", new String[]{"<tv/>", null, null});
        for (File f : dir.listFiles()) assertTrue(f.setLastModified(old));
        g.loadIndex(base + "/guides.json", true);
        assertEquals(2, count(notModified, "/guides.json"));
        assertEquals(1, count(full, "/guides.json"));
        assertEquals(1, count(hits, "/epg/there.xml"));
        assertEquals(3, count(hits, "/epg/gone.xml"));
        assertEquals(1, g.refs("B.us").size());
        assertEquals(base + "/epg/gone.xml", g.refs("B.us").get(0).file);
        Guide fromDisk = new Guide(dir);
        fromDisk.loadIndex(base + "/guides.json", true); // just checked: read from disk only
        assertEquals(2, count(notModified, "/guides.json"));
        assertEquals(1, fromDisk.refs("A.us").size());
        assertEquals(1, fromDisk.refs("B.us").size());

        // Nothing left out any more: nothing is checked.
        for (File f : dir.listFiles()) assertTrue(f.setLastModified(old));
        g.loadIndex(base + "/guides.json", true);
        assertEquals(3, count(notModified, "/guides.json"));
        assertEquals(1, count(hits, "/epg/there.xml"));
        assertEquals(3, count(hits, "/epg/gone.xml"));
        g.shutdown();
        fromDisk.shutdown();
    }

    /**
     * Of the files left out, only one the server says is there comes back. One whose check fails (here nothing
     * answers at its address), and those after it that weren't checked, stay left out, on disk too, and are
     * checked again the next time.
     */
    @Test
    public void guideFilesThatCouldNotBeCheckedStayLeftOut() throws Exception {
        serve("/epg/back.xml", new String[]{"<tv/>", null, null}); // "/epg/gone.xml" answers 404
        File index = new File(Fakes.tempDir(), "guides.txt");
        String use = "A.us\t\t" + base + "/epg/there.xml\tA\n", back = "B.us\t\t" + base + "/epg/back.xml\tB",
                silent = "C.us\t\thttp://127.0.0.1:9/silent.xml\tC\tgone\n", later = "D.us\t\t" + base + "/epg/gone.xml\tD\tgone\n";
        Files.write(index.toPath(), (use + back + "\tgone\n" + silent + later).getBytes(StandardCharsets.UTF_8));

        assertEquals("in use: the one there all along and the one that is back", Arrays.asList("A.us", "B.us"), channels(Guide.cameBack(index)));
        assertEquals("the others are still marked as gone on disk", use + back + "\n" + silent + later, Fakes.read(index));

        assertNull("nothing came back, yet the index changed", Guide.cameBack(index));
        assertEquals("one that is back is not checked again", 1, count(hits, "/epg/back.xml"));
    }

    /** Guide files are checked a few at a time, not one after another nor all at once, and each once; those gone are left out. */
    @Test
    public void guideFilesAreCheckedAFewAtATime() throws Exception {
        int files = 24;
        long each = 200;
        AtomicInteger now = new AtomicInteger(), most = new AtomicInteger(), asked = new AtomicInteger();
        try (ServerSocket slow = TestServer.start(r -> {
            asked.incrementAndGet();
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            TestServer.pause(each);
            now.decrementAndGet();
            return TestServer.reply(r.path.startsWith("/gone") ? 404 : 200, "", "");
        }, task -> new Thread(task).start())) {
            List<Guide.Entry> entries = new ArrayList<>();
            List<String> there = new ArrayList<>();
            for (int i = 0; i < files; i++) {
                boolean gone = i % 3 == 0;
                String file = "http://127.0.0.1:" + slow.getLocalPort() + (gone ? "/gone" : "/there") + i;
                for (String channel : new String[]{"A" + i, "B" + i}) { // two channels of the same file
                    entries.add(new Guide.Entry(channel, "", file, channel));
                    if (!gone) there.add(channel);
                }
            }
            File index = new File(Fakes.tempDir(), "guides.txt");
            long began = System.nanoTime();
            List<String> kept = channels(Guide.keepIndex(entries, index));
            long took = (System.nanoTime() - began) / 1_000_000;
            assertEquals("those there, in the index's order", there, kept);
            assertEquals("those gone are kept aside", 2 * files - there.size(), Fakes.read(index).split("\tgone\n", -1).length - 1);
            assertEquals("each file once", files, asked.get());
            assertTrue("one after another: " + took + " ms", took < files * each / 2);
            assertTrue("all at once: " + most, most.get() < files / 2);
        }
    }

    /** Addresses on this computer where nothing answers: servers that were opened and closed again. */
    private static List<String> deadServers(int count) throws IOException {
        List<ServerSocket> opened = new ArrayList<>();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ServerSocket s = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
            opened.add(s);
            out.add("http://127.0.0.1:" + s.getLocalPort());
        }
        for (ServerSocket s : opened) s.close();
        return out;
    }

    /** What {@link Guide#cameBack} makes of guide files that were gone: these of servers that don't answer first, then {@code files} of one that does. */
    private static List<Guide.Entry> backWith(List<String> dead, int perDead, int files, AtomicInteger asked) throws Exception {
        try (ServerSocket slow = TestServer.start(r -> {
            asked.incrementAndGet();
            TestServer.pause(200);
            return TestServer.reply(200, "", "");
        }, task -> new Thread(task).start())) {
            StringBuilder gone = new StringBuilder();
            for (String server : dead) {
                for (int i = 0; i < perDead; i++) gone.append("A\t\t").append(server).append("/").append(i).append("\tA\tgone\n");
            }
            for (int i = 0; i < files; i++) {
                gone.append("B").append(i).append("\t\thttp://127.0.0.1:").append(slow.getLocalPort()).append("/").append(i).append("\tB\tgone\n");
            }
            File index = new File(Fakes.tempDir(), "guides.txt");
            Files.write(index.toPath(), gone.toString().getBytes(StandardCharsets.UTF_8));
            return Guide.cameBack(index);
        }
    }

    /**
     * Without a network no guide file can be checked: once as many failed in a row as are checked at a time, the ones
     * not begun yet aren't (each would wait in vain), and the log says so once.
     */
    @Test
    public void withoutANetworkTheChecksNotBegunArentMade() throws Exception {
        int files = 40;
        AtomicInteger asked = new AtomicInteger();
        Diagnostics.open(Fakes.tempDir());
        List<Guide.Entry> back = backWith(deadServers(24), 1, files, asked);
        Diagnostics.log("Checked");
        assertTrue("checked all the same: " + asked, asked.get() < files / 2);
        assertEquals("only those the server said are there", asked.get(), back == null ? 0 : back.size());
        assertTrue(Fakes.waitUntil(() -> Diagnostics.report().contains("Checked"), 15_000));
        assertEquals("told once", 2, Diagnostics.report().split("The program guides couldn't all be checked: ", -1).length);
    }

    /**
     * One server that doesn't answer keeps only its own files from being checked: those of the others come back
     * (found by the review of this change: the files listed after it stayed left out, each time anew).
     */
    @Test
    public void aServerThatDoesntAnswerLeavesTheOthersFilesChecked() throws Exception {
        int files = 40;
        AtomicInteger asked = new AtomicInteger();
        List<Guide.Entry> back = backWith(deadServers(1), 3, files, asked);
        assertEquals("every file of the server that answers", files, asked.get());
        assertEquals(files, back == null ? 0 : back.size());
    }

    private static List<String> channels(List<Guide.Entry> entries) {
        List<String> out = new ArrayList<>();
        for (Guide.Entry e : entries) out.add(e.channel);
        return out;
    }

    @Test
    public void guideFileIdsAreWorkedOutOnceWithTheIndex() {
        List<Guide.Entry> all = new ArrayList<>();
        all.add(Guide.entry("A.us", "SD", "i.mjh.nz", "PlutoTV/us#123", null));
        all.add(Guide.entry("A.us", "SD", "i.mjh.nz", "Plex/us#7", null));
        all.add(Guide.entry("B.us", "SD", "i.mjh.nz", "Plex/us#8", null));
        all.add(Guide.entry("B.us", "East", "i.mjh.nz", "Plex/us#8", null)); // the same id twice in a file
        all.add(Guide.entry("A.us", "East", "i.mjh.nz", "Roku/all#e", null));
        all.add(Guide.entry("C.us", "SD", "plex.tv", "zz", "https://epg.kanya.io/us/guide.xml.gz"));
        all.add(Guide.entry("D.us", null, "plex.tv", "zz", "https://epg.kanya.io/us/guide.xml.gz"));
        Guide.Index index = Guide.arrange(all);

        // What load(file) used to collect by going through every stream's guides.
        Map<String, Set<String>> scanned = new HashMap<>();
        for (List<Guide.Ref> refs : index.byChannel.values()) {
            for (Guide.Ref r : refs) scanned.computeIfAbsent(r.file, k -> new HashSet<>()).add(r.id);
        }
        Map<String, Set<String>> kept = new HashMap<>();
        for (Map.Entry<String, String[]> e : index.idsByFile.entrySet()) {
            kept.put(e.getKey(), new HashSet<>(Arrays.asList(e.getValue())));
            assertEquals("each id once", kept.get(e.getKey()).size(), e.getValue().length);
        }
        assertEquals(scanned, kept);
        assertEquals(new HashSet<>(Arrays.asList("7", "8")),
                kept.get("https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/Plex/us.xml.gz"));
        assertEquals(new HashSet<>(Arrays.asList("C.us@SD", "D.us")), kept.get("https://epg.kanya.io/us/guide.xml.gz"));
        assertEquals(4, kept.size());
    }

    // ------------------------------------------------------------------ failures

    @Test
    public void hiddenChangesCountEveryChangeToWhatIsFailing() {
        Stats stats = new Stats(new Fakes.MemoryPrefs());
        Channel c = Fakes.channel("a.us", "A", "https://one.example/a", "https://two.example/a");
        Channel single = Fakes.channel("b.us", "B", "https://one.example/b");
        assertEquals(0, stats.hiddenChanges());
        stats.tried(c);
        stats.worked(c, 0);
        assertEquals("playing what wasn't failing changes nothing", 0, stats.hiddenChanges());
        stats.streamFailed(c, 1, "Two");
        assertEquals(1, stats.hiddenChanges());
        stats.streamFailed(single, 0, "B"); // nothing noted for a channel without other streams
        assertEquals(1, stats.hiddenChanges());
        stats.failed(c);
        assertEquals(2, stats.hiddenChanges());
        stats.failed(single);
        assertEquals(3, stats.hiddenChanges());
        stats.worked(c, 0); // the channel's streak ends: it is shown again
        assertEquals(4, stats.hiddenChanges());
        assertFalse(stats.recentlyFailed(c));
        stats.worked(c, 0); // already working
        assertEquals(4, stats.hiddenChanges());
        stats.worked(c, 1); // the stream that failed works again
        assertEquals(5, stats.hiddenChanges());
        assertFalse(stats.streamFailing(c, 1));
        stats.worked(c, 1); // and plays once more
        assertEquals(5, stats.hiddenChanges());
        stats.forgetFailing(); // B still failed
        assertEquals(6, stats.hiddenChanges());
        assertFalse(stats.recentlyFailed(single));
        stats.forgetFailing(); // nothing left to forget
        assertEquals(6, stats.hiddenChanges());
        stats.clear(); // nothing was failing any more: nothing that was hidden is back
        assertEquals(6, stats.hiddenChanges());
        stats.failed(single);
        assertEquals(7, stats.hiddenChanges());
        stats.clear(); // B, with the rest
        assertEquals(8, stats.hiddenChanges());
    }
}
