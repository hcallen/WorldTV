package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

/** Radio's Recently added through later refreshes and the clock: what it keeps, asks and tells (Codex review, 2026-12-20). */
public class RadioNewStationsTest {
    private static final long DAY = 24 * 60 * 60_000L;

    private ServerSocket server;
    private String base;
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    /** The directory's stations, the ones changed last first; they are served page by page. */
    private final List<String> stations = new CopyOnWriteArrayList<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();

    @Before
    public void start() throws IOException {
        // As RecentlyAddedTest's directory: its log, its pages (hidebroken leaves out those not working) and its stations by id.
        server = TestServer.start(r -> {
            asked.add(r.path);
            int q = r.path.indexOf('?');
            String path = q < 0 ? r.path : r.path.substring(0, q), body = bodies.get(path);
            if (path.equals("/json/stations/search")) {
                Map<String, String> params = new HashMap<>();
                for (String p : r.path.substring(q + 1).split("&")) params.put(p.split("=")[0], p.split("=")[1]);
                List<String> listed = new ArrayList<>(stations);
                if ("true".equals(params.get("hidebroken"))) listed.removeIf(st -> st.contains("\"lastcheckok\":0"));
                int from = Math.min(listed.size(), Integer.parseInt(params.getOrDefault("offset", "0")));
                body = "[" + String.join(",", listed.subList(from, Math.min(listed.size(), from + Integer.parseInt(params.get("limit"))))) + "]";
            } else if (path.equals("/json/stations/byuuid")) {
                List<String> ids = Arrays.asList(r.path.substring(q + 1).split("=")[1].split(",")), found = new ArrayList<>();
                for (String st : stations) for (String id : ids) if (st.contains("\"stationuuid\":\"" + id + "\"")) found.add(st);
                body = "[" + String.join(",", found) + "]";
            }
            return body == null ? TestServer.reply(404, "", "") : TestServer.reply(200, "Content-Type: application/json\r\n", body);
        });
        base = "http://127.0.0.1:" + server.getLocalPort();
    }

    @After
    public void stop() throws IOException {
        server.close();
    }

    private static String station(String id, String name, String url) {
        return "{\"stationuuid\":\"" + id + "\",\"name\":\"" + name + "\",\"url\":\"" + url + "\",\"countrycode\":\"FR\",\"tags\":\"jazz\"}";
    }

    private static String broken(String station) {
        return station.replace("}", ",\"lastcheckok\":0}");
    }

    private static String change(String id, String source, String at) {
        return "{\"stationuuid\":\"" + id + "\",\"source\":\"" + source + "\",\"lastchangetime_iso8601\":\"" + at + "\"}";
    }

    private static long at(String iso) {
        return java.time.Instant.parse(iso).toEpochMilli();
    }

    private RadioRepository radio(File dir, long[] now) {
        RadioRepository radio = new RadioRepository(dir, base);
        radio.clock = () -> now[0];
        radio.setMaxAge(DAY);
        radio.setNewFor(14 * DAY);
        return radio;
    }

    private static List<String> urls(List<Channel> l) {
        List<String> out = new ArrayList<>();
        for (Channel c : l) out.add(c.sources.get(0).url);
        return out;
    }

    /**
     * A station kept as new that the directory has since marked broken, or given another address, is as the directory
     * has it now after the next refresh, and keeps when it was added; the pages already looked through are used for it
     * first, and only the others are asked for by their ids.
     */
    @Test
    public void newStationsKeptAreTakenAsTheDirectoryHasThemNow() throws Exception {
        long added = at("2026-12-01T10:00:00Z");
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + ","
                + change("n2", "new", "2026-12-01T10:00:00Z") + "]");
        stations.addAll(Arrays.asList(station("n1", "Un", "http://r/n1"), station("n2", "Deux", "http://r/n2"),
                station("n3", "Trois", "http://r/n3")));
        long[] now = {at("2026-12-01T12:00:00Z")};
        RadioRepository radio = radio(Fakes.tempDir(), now);
        assertEquals(Arrays.asList("http://r/n1", "http://r/n2"), urls(radio.added()));

        // A day on, Un doesn't work any more and Deux has another address; the log names both, and a new one, Trois.
        now[0] += DAY;
        stations.set(0, broken(station("n1", "Un", "http://r/n1")));
        stations.set(1, station("n2", "Deux", "http://r/n2-moved"));
        bodies.put("/json/stations/changed", "[" + change("n1", "url-normalize", "2026-12-02T09:00:00Z") + ","
                + change("n2", "url-change", "2026-12-02T09:00:00Z") + "," + change("n3", "new", "2026-12-02T10:00:00Z") + "]");
        asked.clear();
        List<Channel> got = radio.added();
        assertEquals("Un left out, Deux at its new address", new java.util.HashSet<>(Arrays.asList("http://r/n2-moved", "http://r/n3")),
                new java.util.HashSet<>(urls(got)));
        assertEquals("Deux from the page looked through for Trois, only Un by its id: " + asked,
                Collections.singletonList("/json/stations/byuuid?uuids=n1"), filter(asked, "/json/stations/byuuid"));
        assertEquals("Deux is new from when it was added, not from its new address", added + 14 * DAY, radio.newUntil());

        // Working again, and named again: back, still dated as when it was added (only by its id: no page is looked through).
        now[0] += DAY;
        stations.set(0, station("n1", "Un", "http://r/n1"));
        bodies.put("/json/stations/changed", "[" + change("n1", "tag-replace", "2026-12-03T09:00:00Z") + "]");
        asked.clear();
        assertTrue(urls(radio.added()).contains("http://r/n1"));
        assertEquals(asked.toString(), 2, asked.size());
        assertEquals(added + 14 * DAY, radio.newUntil());
    }

    /**
     * A station kept as new that the directory's own checks find broken, with nothing in its log about it: left out at
     * the next look at the log all the same, and back when it works again (Codex, 2026-12-20).
     */
    @Test
    public void aNewStationThatBreaksWithoutTheLogSayingSoIsLeftOut() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + "]");
        stations.add(station("n1", "Un", "http://r/n1"));
        long[] now = {at("2026-12-01T12:00:00Z")};
        RadioRepository radio = radio(Fakes.tempDir(), now);
        assertEquals(Collections.singletonList("http://r/n1"), urls(radio.added()));

        now[0] += DAY;
        stations.set(0, broken(station("n1", "Un", "http://r/n1")));
        bodies.put("/json/stations/changed", "[]");
        assertEquals("it doesn't work now", Collections.emptyList(), urls(radio.added()));

        now[0] += DAY;
        stations.set(0, station("n1", "Un", "http://r/n1"));
        assertEquals("it works again", Collections.singletonList("http://r/n1"), urls(radio.added()));
    }

    private static List<String> filter(List<String> paths, String prefix) {
        List<String> out = new ArrayList<>();
        for (String p : paths) if (p.startsWith(prefix)) out.add(p);
        return out;
    }

    /**
     * Refresh twice a minute apart, with the directory's log the same both times: the second asks only for the
     * minute's changes (an hour back at the least), and neither the list nor its file is made again.
     */
    @Test
    public void aSecondRefreshAsksOnlySinceTheFirstAndChangesNothingWhenNothingChanged() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + "]");
        stations.add(station("n1", "Un", "http://r/n1"));
        File dir = Fakes.tempDir(), kept = new File(dir, "new-stations.bin");
        long[] now = {at("2026-12-01T12:00:00Z")};
        RadioRepository radio = radio(dir, now);
        radio.setMaxAge(7 * DAY);
        List<Channel> first = radio.added();
        byte[] written = Files.readAllBytes(kept.toPath());

        now[0] += 60_000;
        radio.makeDue(); // Refresh lists now
        asked.clear();
        assertSame("the same list", first, radio.added());
        assertTrue("an hour's changes, not the refresh interval's: " + asked,
                asked.get(0).contains("&fallbackseconds=" + RadioRepository.LOG_OVERLAP_MS / 1000 + "&"));
        assertArrayEquals("not written again", written, Files.readAllBytes(kept.toPath()));
        assertEquals("only dated", now[0], kept.lastModified());

        now[0] += 3 * Util.HOUR_MS;
        radio.makeDue();
        asked.clear();
        radio.added();
        assertTrue("since the last time: " + asked, asked.get(0).contains("&fallbackseconds=" + 3 * Util.HOUR_MS / 1000 + "&"));
    }

    /**
     * The last new station stops being new while the counts read the list (they ask for it between the checks): the
     * next check still says the list changed, once, so the list on screen is made again.
     */
    @Test
    public void aStationThatStopsBeingNewIsToldOnceEvenWhenReadMeanwhile() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + "]");
        stations.add(station("n1", "Un", "http://r/n1"));
        long added = at("2026-12-01T10:00:00Z");
        long[] now = {added + Util.HOUR_MS};
        RadioRepository radio = radio(null, now);
        radio.setMaxAge(400 * DAY); // nothing due meanwhile
        assertEquals(1, radio.added().size());
        assertFalse("what added() gave is what is shown", radio.markAgain());
        assertEquals(added + 14 * DAY, radio.newUntil());

        now[0] = added + 14 * DAY + 1;
        assertEquals("the counts read it first", Collections.emptyList(), radio.addedNow());
        assertTrue("still due: " + radio.newUntil(), now[0] >= radio.newUntil());
        assertTrue(radio.markAgain());
        assertFalse("once", radio.markAgain());
        assertEquals(Long.MAX_VALUE, radio.newUntil());

        // Other stations kept (a refresh, which lists them itself): nothing to tell.
        now[0] += DAY;
        radio.makeDue();
        bodies.put("/json/stations/changed", "[" + change("n2", "new", "2026-12-15T11:00:00Z") + "]");
        stations.add(station("n2", "Deux", "http://r/n2"));
        assertEquals(1, radio.added().size());
        assertFalse(radio.markAgain());
    }
}
