package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.*;

/**
 * Radio's lists worldwide are whole (owner, 2026-12-28): Metal showed 6 stations, those among the directory's 300 most
 * popular, but 24 with Recently added on; and with no filter only 300 of some 69,000 were there. Against a directory
 * that answers as radio-browser.info does.
 */
public class AllStationsTest {
    private static final int PAGE = RadioRepository.PAGE;
    private ServerSocket server;
    private RadioRepository radio;
    private String base;
    /** The directory's stations, the most popular first. */
    private final List<Station> directory = Collections.synchronizedList(new ArrayList<>());
    /** The stations its log says were just added. */
    private final List<String> added = Collections.synchronizedList(new ArrayList<>());
    private final List<Map<String, String>> asked = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean unreachable;

    private static final class Station {
        final String id, name, tags, language, code;

        Station(String id, String name, String tags, String language, String code) {
            this.id = id;
            this.name = name;
            this.tags = tags;
            this.language = language;
            this.code = code;
        }

        String json() {
            return "{\"stationuuid\":\"" + id + "\",\"name\":\"" + name + "\",\"url_resolved\":\"http://s.example/" + id
                    + "\",\"countrycode\":\"DE\",\"country\":\"Germany\",\"tags\":\"" + tags + "\",\"language\":\"" + language
                    + "\",\"languagecodes\":\"" + code + "\",\"lastcheckok\":1}";
        }
    }

    @Before
    public void start() throws IOException {
        I18n.set("en");
        server = TestServer.start(this::answer);
        base = "http://127.0.0.1:" + server.getLocalPort();
        radio = new RadioRepository(null, base);
    }

    @After
    public void stop() throws IOException {
        server.close();
    }

    private byte[] answer(TestServer.Request r) throws IOException {
        if (unreachable) return TestServer.reply(503, "", "");
        int q = r.path.indexOf('?');
        Map<String, String> params = new HashMap<>();
        for (String p : r.path.substring(q + 1).split("&")) {
            params.put(p.substring(0, p.indexOf('=')), URLDecoder.decode(p.substring(p.indexOf('=') + 1), "UTF-8"));
        }
        List<String> out = new ArrayList<>();
        if (r.path.startsWith("/json/stations/changed")) {
            for (String id : added) out.add("{\"changeuuid\":\"c" + id + "\",\"stationuuid\":\"" + id + "\",\"source\":\"new\"}");
        } else if (r.path.startsWith("/json/stations/search")) {
            asked.add(params);
            List<Station> found = new ArrayList<>();
            for (Station s : directory) {
                // As the directory looks: a tag or a language that holds the text.
                if (s.tags.contains(params.getOrDefault("tag", "")) && s.language.contains(params.getOrDefault("language", ""))) found.add(s);
            }
            if ("name".equals(params.get("order"))) {
                found.sort((a, b) -> a.name.compareToIgnoreCase(b.name)); // signs and spaces first, as its database sorts
                if ("true".equals(params.get("reverse"))) Collections.reverse(found);
            }
            int from = Math.min(found.size(), Integer.parseInt(params.getOrDefault("offset", "0")));
            for (Station s : found.subList(from, Math.min(found.size(), from + Integer.parseInt(params.get("limit"))))) out.add(s.json());
        } else return TestServer.reply(404, "", "");
        return TestServer.reply(200, "Content-Type: application/json\r\n", "[" + String.join(",", out) + "]");
    }

    private void station(String id, String name, String tags, String language, String code) {
        directory.add(new Station(id, name, tags, language, code));
    }

    /** The 300 most popular, 6 of them metal, then others, metal ones among them. */
    private void metalBeyondThePopular() {
        for (int i = 0; i < 300; i++) station("top" + i, "Top " + i, i % 50 == 0 ? "metal" : "pop", "english", "en");
        for (int i = 0; i < 40; i++) station("metal" + i, "Metal " + i, i % 2 == 0 ? "heavy metal" : "black metal,rock", i < 10 ? "german" : "english", i < 10 ? "de" : "en");
        for (int i = 0; i < 24; i++) added.add("metal" + i);
        added.add("top1");
    }

    private Set<String> load(String genre, String language, boolean onlyAdded) throws IOException {
        Set<String> ids = new TreeSet<>();
        new RadioBrowse.Query(null, genre, "", language, false, onlyAdded).load(radio, page -> {
            for (Channel c : page) assertTrue("listed twice: " + c.id, ids.add(c.id));
            return true;
        });
        return ids;
    }

    /** The owner's report itself: Recently added on top of a category never shows more than the category. */
    @Test
    public void recentlyAddedNeverShowsMoreOfACategoryThanTheCategoryAlone() throws Exception {
        metalBeyondThePopular();
        Set<String> metal = load("metal", "any", false), addedMetal = load("metal", "any", true);
        assertEquals("the new metal stations", 24, addedMetal.size());
        assertEquals("6 among the most popular and 40 others", 46, metal.size());
        assertTrue(metal.containsAll(addedMetal));
    }

    /** All pages of every text a category goes by, each station once, and none that only looks like it. */
    @Test
    public void aCategoryIsWholeAndHasOnlyItsOwn() throws Exception {
        for (int i = 0; i < PAGE + 50; i++) station("talk" + i, "Talk " + i, "talk radio", "english", "en");
        station("both", "Both", "talk,podcast", "english", "en");
        station("pod", "Pod", "podcast", "english", "en");
        station("fun", "Fun", "stand-up comedy", "english", "en");
        station("other", "Other", "jazz", "english", "en");
        Set<String> talk = load("talk", "any", false);
        assertEquals(PAGE + 53, talk.size());
        assertTrue(talk.containsAll(Arrays.asList("both", "pod", "fun")));

        directory.clear();
        station("p1", "One", "pop", "english", "en");
        station("p2", "Two", "synthpop", "english", "en");
        station("p3", "Three", "popular", "english", "en"); // the directory finds it, but it isn't pop
        assertEquals(new HashSet<>(Arrays.asList("p1", "p2")), load("pop", "any", false));
        assertEquals("nor is it kept in memory and on disk", 2, radio.byGenre("pop", page -> true).size());
    }

    /** What the directory is asked for a category: every text it goes by, but not one that another one finds already. */
    @Test
    public void aCategoryIsntAskedForTheSameStationsTwice() {
        assertEquals(Collections.singletonList("metal"), RadioGenres.searches("metal"));
        List<String> dance = RadioGenres.searches("dance");
        assertTrue(dance.toString(), dance.containsAll(Arrays.asList("dance", "electro", "techno")));
        assertFalse("found by electro", dance.contains("electronic"));
        assertEquals(Collections.emptyList(), RadioGenres.searches("no such category"));
    }

    @Test
    public void aLanguageIsWhole() throws Exception {
        for (int i = 0; i < PAGE + 7; i++) station("de" + i, "Sender " + i, "pop", "german", "de");
        for (int i = 0; i < 5; i++) station("en" + i, "Station " + i, "pop", "english", "en");
        assertEquals("not the 200 most popular", PAGE + 7, load(null, "de", false).size());
        int requests = asked.size();
        assertEquals(PAGE + 7, load(null, "de", false).size());
        assertEquals("kept for the next time", requests, asked.size());
    }

    /**
     * With both, the category is what is asked for, the language is applied here: another language needs no download,
     * and the list of languages can count what is there. The most popular and prime time's are lists of their own.
     */
    @Test
    public void whatIsAskedForWithEachFilter() {
        assertEquals("g:metal", new RadioBrowse.Query(null, "metal", "", "de", false, false).source());
        assertEquals("g:metal", new RadioBrowse.Query(null, "metal", "", "any", false, false).source());
        assertEquals("l:de", new RadioBrowse.Query(null, null, "", "de", false, false).source());
        assertEquals("p:de", new RadioBrowse.Query(null, "metal", "", "de", true, false).source());
        assertEquals("c:FR", new RadioBrowse.Query("FR", "metal", "", "de", false, false).source());
        assertTrue(new RadioBrowse.Query(null, null, "", "any", false, false).everything());
        assertFalse("Popular worldwide", RadioBrowse.Query.popular().everything());
        for (RadioBrowse.Query other : new RadioBrowse.Query[]{new RadioBrowse.Query("FR", null, "", "any", false, false),
                new RadioBrowse.Query(null, "pop", "", "any", false, false), new RadioBrowse.Query(null, null, "a", "any", false, false),
                new RadioBrowse.Query(null, null, "", "fr", false, false), new RadioBrowse.Query(null, null, "", "any", true, false),
                new RadioBrowse.Query(null, null, "", "any", false, true)}) assertFalse(other.source(), other.everything());
    }

    @Test
    public void popularWorldwideStaysTheMostListenedTo() throws Exception {
        metalBeyondThePopular();
        List<String> names = new ArrayList<>();
        RadioBrowse.Query.popular().load(radio, page -> names.addAll(Fakes.names(page)));
        assertEquals("300", asked.get(0).get("limit"));
        assertEquals("in the directory's order", Arrays.asList("Top 0", "Top 1", "Top 2"), names.subList(0, 3));
        assertEquals(300, names.size());
    }

    // ------------------------------------------------------------------ every station, in parts

    /** Three parts' worth of names, A to Z by their numbers, one with a sign in front that belongs in the last part. */
    private void threeParts() {
        for (int i = 0; i < 3 * PAGE - 500; i++) station("s" + i, String.format("Station %05d", i), "pop", "english", "en");
        station("sign", "* Station 05400 B", "pop", "english", "en"); // the directory's very first
    }

    private static List<String> sorted(List<Channel> l) {
        List<Channel> out = new ArrayList<>(l);
        I18n.sortByName(out);
        return Fakes.names(out);
    }

    /** Only the parts the list was scrolled to are asked for, and each goes after what is there. */
    @Test
    public void everyStationComesAPartAtATimeInOrder() throws Exception {
        threeParts();
        RadioRepository.AllStations all = radio.allStations();
        List<Channel> got = new ArrayList<>();
        all.load(0, 1, got::addAll);
        assertEquals("only the first part", 1, asked.size());
        assertTrue(got.size() > PAGE / 2 && got.size() <= PAGE);
        assertTrue(all.more(got.size()));
        assertFalse("listed before its place", Fakes.names(got).contains("* Station 05400 B"));

        while (all.more(got.size())) {
            List<Channel> next = new ArrayList<>();
            int before = asked.size();
            all.load(got.size(), got.size() + 1, next::addAll);
            assertEquals("a part at a time", before + 1, asked.size());
            assertFalse(next.isEmpty());
            assertTrue("nothing comes in above what is listed: " + sorted(next).get(0),
                    I18n.compare(sorted(next).get(0).replace("* ", ""), sorted(got).get(got.size() - 1)) > 0);
            got.addAll(next);
        }
        assertEquals("each once, none left out", directory.size(), new HashSet<>(Fakes.names(got)).size());
        assertEquals(directory.size(), got.size());
        List<String> names = sorted(got);
        assertEquals("Station 05400", names.get(5400));
        assertEquals("* Station 05400 B", names.get(5401));
        assertEquals("its three parts and no more", 3, asked.size());
    }

    /** Stations added to the directory between two parts push the others on: none of them is left out for it. */
    @Test
    public void stationsAddedBetweenTwoPartsLeaveNoneOut() throws Exception {
        threeParts();
        RadioRepository.AllStations all = radio.allStations();
        List<Channel> got = new ArrayList<>();
        all.load(0, 1, got::addAll);
        directory.removeIf(s -> s.id.matches("s[1-9]")); // nine gone: the next part would start nine further on
        all.load(got.size(), Integer.MAX_VALUE, got::addAll);
        Set<String> names = new HashSet<>(Fakes.names(got));
        for (Station s : directory) assertTrue("left out: " + s.name, names.contains(s.name));
    }

    /** The pop-up opens on what Search & browse has loaded, without a download; once due, it is all asked for again. */
    @Test
    public void whatIsLoadedIsSharedUntilItIsDue() throws Exception {
        threeParts();
        RadioRepository.AllStations all = radio.allStations();
        List<Channel> browse = new ArrayList<>();
        all.load(0, PAGE + 1, browse::addAll);
        assertTrue(browse.size() > PAGE);
        int requests = asked.size();
        assertSame(all, radio.allStations());
        List<Integer> pages = new ArrayList<>();
        radio.allStations().load(0, 1, page -> pages.add(page.size()));
        assertEquals("in one go", Collections.singletonList(browse.size()), pages);
        assertEquals(requests, asked.size());
        radio.makeDue();
        assertNotSame(all, radio.allStations());
    }

    /** Only the first part is kept on disk; with it a start without a network has a list, and the next part says it failed. */
    @Test
    public void theFirstPartIsKeptForTheNextStart() throws Exception {
        threeParts();
        File dir = Fakes.tempDir();
        RadioRepository first = new RadioRepository(dir, base);
        List<Channel> got = new ArrayList<>();
        first.allStations().load(0, Integer.MAX_VALUE, got::addAll);
        assertEquals(directory.size(), got.size());
        File[] kept = dir.listFiles((d, name) -> name.startsWith("list-"));
        assertEquals("one part alone", 1, kept.length);
        assertTrue("nothing noted for a list that isn't kept in memory: " + first.fetched, first.fetched.isEmpty());

        unreachable = true;
        RadioRepository.AllStations later = new RadioRepository(dir, base).allStations();
        List<Channel> offline = new ArrayList<>();
        later.load(0, 1, offline::addAll);
        assertTrue(offline.size() > PAGE / 2 && offline.size() < PAGE);
        assertThrows(IOException.class, () -> later.load(offline.size(), offline.size() + 1, offline::addAll));
        assertTrue("it can be asked for again", later.more(offline.size()));
        unreachable = false;
        later.load(offline.size(), Integer.MAX_VALUE, offline::addAll);
        assertEquals("nothing lost by the try that failed", new HashSet<>(Fakes.names(got)), new HashSet<>(Fakes.names(offline)));
    }

    /** Random with no filter can land on any station, the directory's first and last too, though the number is a little low. */
    @Test
    public void randomReachesEveryStation() throws Exception {
        for (int i = 0; i < 100; i++) station("s" + i, String.format("Station %03d", i), "pop", "english", "en");
        Set<String> met = new HashSet<>();
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < 300; i++) {
            List<Channel> some = radio.someOfAll(95, random);
            assertEquals(RadioRepository.SOME, some.size());
            met.addAll(Fakes.names(some));
        }
        assertEquals(100, met.size());
        assertEquals("one request each", 300, asked.size());
    }
}
