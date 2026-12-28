package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** The station lists radio keeps in memory: how many, and what is noted of the ones it no longer keeps. */
public class RadioMemoryTest {
    private ServerSocket server;
    private RadioRepository radio;
    /** What each list holds: by country code, by searched name, by language or by tag, as the directory is asked. */
    private final Map<String, Integer> sizes = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicInteger asked = new AtomicInteger();
    /** The directory stops answering from this station of a list on. */
    private volatile int gone = Integer.MAX_VALUE;

    @Before
    public void start() throws IOException {
        server = TestServer.start(this::answer);
        radio = new RadioRepository(null, "http://127.0.0.1:" + server.getLocalPort()); // in memory only
    }

    @After
    public void stop() throws IOException {
        server.close();
    }

    /** As the directory answers: the page asked for (offset, limit) of the list's stations. */
    private byte[] answer(TestServer.Request r) {
        asked.incrementAndGet();
        int q = r.path.indexOf('?');
        String path = r.path.substring(0, q), list = null;
        Map<String, String> params = new HashMap<>();
        for (String p : r.path.substring(q + 1).split("&")) params.put(p.substring(0, p.indexOf('=')), p.substring(p.indexOf('=') + 1));
        if (path.startsWith("/json/stations/bycountrycodeexact/")) list = path.substring(path.lastIndexOf('/') + 1);
        else if (params.containsKey("name")) list = params.get("name");
        else if (params.containsKey("language")) list = params.get("language");
        else if (params.containsKey("tag")) list = params.get("tag");
        Integer size = list != null ? sizes.get(list) : null;
        if (size == null) return TestServer.reply(404, "", "");
        int from = Integer.parseInt(params.getOrDefault("offset", "0"));
        if (from >= gone) return TestServer.reply(503, "", "");
        int until = Math.min(size, from + Integer.parseInt(params.getOrDefault("limit", "100000")));
        StringBuilder b = new StringBuilder("[");
        for (int i = from; i < until; i++) {
            if (i > from) b.append(',');
            b.append("{\"stationuuid\":\"").append(list).append(i).append("\",\"name\":\"Station ").append(i)
                    .append("\",\"url_resolved\":\"http://s.example/").append(list).append('/').append(i).append("\"}");
        }
        return TestServer.reply(200, "Content-Type: application/json\r\n", b.append(']').toString());
    }

    /**
     * The screen's thread puts each page of stations into its list A to Z: what their names are sorted by is made
     * before it gets the page, on the thread that reads the directory (2026-12-21 audit: 2,000 at a time were made on
     * the screen's thread, while something played).
     */
    @Test
    public void aPageOfStationsComesWithWhatItIsSortedByAlreadyMade() throws Exception {
        sizes.put("CC", 300);
        List<String> pages = new ArrayList<>();
        new RadioBrowse.Query("CC", null, "", "any", false, false).load(radio, added -> {
            pages.add(added.size() + " stations, sort keys made: " + I18n.sortKeysMade(added));
            return true;
        });
        assertEquals(java.util.Collections.singletonList("300 stations, sort keys made: true"), pages);
    }

    @Test
    public void theTimesOfListsNoLongerKeptGoToo() throws Exception {
        // Two countries of 12 000 stations are more than the 20 000 kept: the first goes.
        sizes.put("AA", 12_000);
        sizes.put("BB", 12_000);
        radio.byCountry("AA", added -> true);
        assertTrue(radio.fetched.containsKey("country-AA"));
        radio.byCountry("BB", added -> true);
        assertFalse("the first country is still kept", radio.byCountry.containsKey("AA"));
        assertFalse("its time stayed for good", radio.fetched.containsKey("country-AA"));
        assertTrue(radio.fetched.containsKey("country-BB"));

        // The same for the lists worldwide, languages and genres alike: 10 000.
        sizes.put("german", 6_000);
        sizes.put("french", 6_000);
        sizes.put("blues", 1);
        radio.byLanguage("de", added -> true);
        radio.byGenre("blues", added -> true);
        radio.byLanguage("fr", added -> true);
        assertFalse("the first language is still kept", radio.worldwide.containsKey("de"));
        assertFalse("its time stayed for good", radio.fetched.containsKey("worldwide-de"));
        assertTrue(radio.fetched.containsKey("worldwide-genre-blues"));
        assertTrue(radio.fetched.containsKey("worldwide-fr"));

        // Two searches of 6 000 stations are more than the 10 000 kept.
        sizes.put("one", 6_000);
        sizes.put("two", 6_000);
        radio.search("one", added -> true);
        radio.search("two", added -> true);
        assertFalse("the first search is still kept", radio.searches.containsKey("one"));
        assertFalse(radio.fetched.containsKey("search:one"));
        assertTrue(radio.searches.containsKey("two"));
        int before = asked.get();
        radio.search("one", added -> true);
        assertEquals("downloaded again: three pages of 2 000 and the empty fourth", before + 4, asked.get());

        // The countries kept are untouched by the languages and the searches.
        assertTrue(radio.fetched.containsKey("country-BB"));
        assertTrue(radio.byCountry.containsKey("BB"));
    }

    /**
     * One common letter finds more stations than are kept for all searches: its list comes whole, but isn't held once
     * it closes, nor an older one of the same search, and the other searches stay.
     */
    @Test
    public void aSearchLongerThanAllThatIsKeptIsntKept() throws Exception {
        sizes.put("jazz", 3);
        sizes.put("a", 10_000); // as many as are kept
        radio.search("a", added -> true);
        assertTrue("one that just fits is kept", radio.searches.containsKey("a"));
        radio.makeDue();
        radio.search("jazz", added -> true);
        sizes.put("a", 10_001);
        int[] told = {0};
        assertEquals("the whole list", 10_001, radio.search("a", added -> (told[0] += added.size()) > 0).size());
        assertEquals("each of them shown", 10_001, told[0]);
        assertFalse("held in memory", radio.searches.containsKey("a"));
        assertFalse(radio.fetched.containsKey("search:a"));
        int before = asked.get();
        assertEquals(3, radio.search("jazz", added -> true).size());
        assertEquals("the other search was let go of for it", before, asked.get());
    }

    @Test
    public void refreshListsMakesEveryListInMemoryDue() throws Exception {
        sizes.put("AA", 2);
        sizes.put("jazz", 3);
        sizes.put("german", 1);
        radio.byCountry("AA", added -> true);
        radio.search("jazz", added -> true);
        radio.byLanguage("de", added -> true);
        assertEquals(3, radio.fetched.size());
        radio.makeDue();
        sizes.put("AA", 4);
        sizes.put("jazz", 5);
        sizes.put("german", 6);
        assertEquals(4, radio.byCountry("AA", added -> true).size());
        assertEquals(5, radio.search("jazz", added -> true).size());
        assertEquals(6, radio.byLanguage("de", added -> true).size());
    }

    /** The older list stands in only for one that didn't come at all: never after part of the new one, nor for a viewer who moved on. */
    @Test
    public void theOlderListIsntShownAfterPartOfTheNewOne() throws Exception {
        sizes.put("AA", 3_000); // two pages
        radio.byCountry("AA", added -> true);
        radio.makeDue();
        List<Integer> told = new ArrayList<>();
        gone = 2_000;
        try {
            radio.byCountry("AA", added -> told.add(added.size()));
            fail("half a list was taken as whole");
        } catch (Http.Status expected) {
            assertEquals(503, expected.code);
        }
        assertEquals("stations already listed came again", List.of(2_000), told);

        told.clear();
        gone = 0;
        assertEquals("the older list, whole", 3_000, radio.byCountry("AA", added -> told.add(added.size())).size());
        assertEquals(List.of(3_000), told);

        told.clear();
        gone = Integer.MAX_VALUE;
        try {
            radio.byCountry("AA", added -> told.add(added.size()) && false);
            fail("the country went on after it was stopped");
        } catch (IOException cancelled) {
            assertEquals("Cancelled", cancelled.getMessage());
        }
        assertEquals("told again after it was stopped", List.of(2_000), told);
    }

    /** The viewer moved on: a list kept in memory is stopped there too, as one being downloaded is. */
    @Test
    public void aListKeptInMemoryIsStoppedAsADownloadIs() throws Exception {
        sizes.put("jazz", 3);
        sizes.put("AA", 2);
        radio.search("jazz", added -> true);
        radio.byCountry("AA", added -> true);
        List<Integer> told = new ArrayList<>();
        try {
            radio.search("jazz", added -> told.add(added.size()) && false);
            fail("the search went on after it was stopped");
        } catch (IOException cancelled) {
            assertEquals("Cancelled", cancelled.getMessage());
        }
        try {
            radio.byCountry("AA", added -> told.add(added.size()) && false);
            fail("the country went on after it was stopped");
        } catch (IOException cancelled) {
            assertEquals("Cancelled", cancelled.getMessage());
        }
        assertEquals("each was told its stations once, from memory", List.of(3, 2), told);
        assertEquals("nothing was downloaded again", 2, asked.get());
    }
}
