package app.worldtv;

import app.worldtv.RadioDirectory.Station;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
    private RadioDirectory server;
    private RadioRepository radio;
    private String base;
    /** The directory's stations, the most popular first; the stations its log says were just added; what it was asked for. */
    private List<Station> directory;
    private List<String> added;
    private List<Map<String, String>> asked;

    @Before
    public void start() throws IOException {
        I18n.set("en");
        server = new RadioDirectory();
        directory = server.stations;
        added = server.added;
        asked = server.asked;
        base = server.base;
        radio = new RadioRepository(null, base);
    }

    @After
    public void stop() throws IOException {
        server.close();
    }

    private Station station(String id, String name, String tags, String language, String code) {
        return server.station(id, name, tags, language, code);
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

    /**
     * The directory lists some streams twice. One entry that a search finds but that isn't of the category ("popular"
     * for pop) doesn't stand for its stream: the other entry, which is, was left out as "seen already" (found in the
     * review of 2026-12-28).
     */
    @Test
    public void aStreamListedTwiceIsKeptByItsEntryOfTheCategory() throws Exception {
        station("first", "Hits", "popular", "english", "en").url = "http://s.example/same";
        station("second", "Hits Pop", "pop", "english", "en").url = "http://s.example/same";
        station("third", "Hits Pop again", "pop", "english", "en").url = "http://s.example/same";
        assertEquals("the first of the category, once", Collections.singleton("second"), load("pop", "any", false));
    }

    /**
     * A language alone lists the stations that give it by another name too (found in the review of 2026-12-28: on
     * that day about 100 stations said only "cantonese" or "mandarin", and Chinese alone left them out though each
     * shows as Chinese).
     */
    @Test
    public void aLanguageIsAskedForByItsOtherNamesToo() throws Exception {
        station("zh1", "One", "news", "chinese", "zh");
        station("zh2", "Two", "news", "cantonese", "yue");
        station("zh3", "Three", "news", "mandarin", "cmn");
        station("zh4", "Four", "news", "cantonese,mandarin,chinese", "zh"); // found three times, listed once
        station("en1", "Five", "news", "english", "en");
        assertEquals(new HashSet<>(Arrays.asList("zh1", "zh2", "zh3", "zh4")), load(null, "zh", false));
        List<Channel> kept = radio.byLanguage("zh", page -> true);
        assertEquals(4, kept.size());
        for (Channel c : kept) assertTrue(c.name + " shows as Chinese", c.hasLanguage("zh"));
        asked.clear();
        assertEquals(new HashSet<>(Arrays.asList("en1")), load(null, "en", false));
        assertEquals("a language with one name is asked for once", 1, asked.size());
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
        assertEquals("c:FR", new RadioBrowse.Query("FR", "metal", "", "de", true, false).source());
        assertTrue("prime time's: its countries", new RadioBrowse.Query(null, "metal", "", "de", true, false).source().startsWith("p:"));
        assertTrue("only a language alone is asked for in that language", new RadioBrowse.Query(null, null, "", "de", false, false).inOneLanguage());
        assertFalse(new RadioBrowse.Query(null, "metal", "", "de", false, false).inOneLanguage());
        assertFalse(new RadioBrowse.Query(null, null, "", "de", true, false).inOneLanguage());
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

    /**
     * A station whose name can't be read, and whose stream tells none, is in no list and never Random's pick (owner,
     * 2026-12-29: "just dont list the stations"). The list that is kept has it, for when its stream does tell one.
     */
    @Test
    public void aStationWhoseNameCantBeReadIsntListed() throws Exception {
        RadioNames.keepIn(null);
        String[] tells = {null};
        java.net.ServerSocket stream = TestServer.start(r -> TestServer.reply(200, tells[0] == null ? "" : "icy-name: " + tells[0] + "\r\n", "sound"));
        try {
            station("marks", "????? ?? FM", "pop", "english", "en").url = "http://127.0.0.1:" + stream.getLocalPort() + "/marks";
            station("one", "R\uFFFDdio One", "pop", "english", "en").url = base + "/tells-no-name-either";
            station("good", "Radio Good", "pop", "english", "en");
            station("asks", "Who? What?", "pop", "english", "en"); // question marks of its own
            added.addAll(Arrays.asList("marks", "one", "good", "asks"));
            Set<String> readable = new HashSet<>(Arrays.asList("good", "asks"));
            RadioBrowse.Query[] lists = {new RadioBrowse.Query("DE", null, "", "any", false, false), RadioBrowse.Query.popular(),
                    new RadioBrowse.Query(null, "pop", "", "any", false, false), new RadioBrowse.Query(null, null, "", "en", false, false),
                    new RadioBrowse.Query(null, null, "", "any", false, true), new RadioBrowse.Query(null, null, "", "any", false, false)};
            for (int i = 0; i < lists.length; i++) {
                Set<String> ids = new HashSet<>(), counted = new HashSet<>();
                lists[i].load(radio, page -> {
                    for (Channel c : page) ids.add(c.id);
                    return true;
                }, raw -> {
                    for (Channel c : raw) counted.add(c.id);
                });
                assertEquals("list " + i, readable, ids);
                if (!lists[i].everything()) assertEquals("what list " + i + "'s numbers are counted from", readable, counted);
            }
            Set<String> news = new HashSet<>();
            for (Channel c : radio.addedNow()) news.add(c.id);
            assertEquals("what the numbers of the new ones are counted from", readable, news);
            assertEquals("those kept are whole", 4, radio.keptNow().size());
            for (int i = 0; i < 20; i++) for (Channel c : radio.someOfAll(4, new java.util.Random(i))) assertTrue(c.name, readable.contains(c.id));
            assertEquals("the kept list is whole", 4, radio.byCountry("DE", page -> true).size());

            // Two days later its stream tells a name: it is listed as new, without WorldTV having been opened anew.
            tells[0] = "Marks FM";
            RadioNames.clock = () -> System.currentTimeMillis() + 2 * 24 * 3600_000L;
            radio.added();
            Set<String> names = new HashSet<>(Fakes.names(radio.addedNow()));
            assertEquals(new HashSet<>(Arrays.asList("Marks FM", "Radio Good", "Who? What?")), names);
        } finally {
            stream.close();
            RadioNames.clock = System::currentTimeMillis;
            RadioNames.keepIn(null);
        }
    }

    /** A letter gone past, or a list left, asks the directory for nothing more (found by the audit of 2026-12-29). */
    @Test
    public void aJumpNoLongerWantedAsksForNothingMore() throws Exception {
        threeParts();
        assertThrows(IOException.class, () -> radio.startFor('C', () -> false));
        assertEquals("not even where the parts start", 0, asked.size());
        int[] left = {1};
        assertThrows(IOException.class, () -> radio.startFor('C', () -> left[0]-- > 0));
        assertEquals("left while another one's answer was waited for", 0, asked.size());
        left[0] = 2;
        assertThrows(IOException.class, () -> radio.startFor('C', () -> left[0]-- > 0));
        int marks = asked.size();
        assertTrue(marks > 0);
        radio.marks();
        assertEquals("left once the marks were there: the places within the part weren't asked for", marks, asked.size());

        RadioRepository.AllStations from = radio.allStations(radio.startFor('C'));
        int before = asked.size();
        assertThrows(IOException.class, () -> from.reach('C', () -> false));
        assertThrows(IOException.class, () -> from.load(0, 1, RadioRepository.whileWanted(() -> false, page -> true)));
        assertThrows(IOException.class, () -> from.loadBefore(0, RadioRepository.whileWanted(() -> false, page -> true)));
        assertEquals("no part of the list either", before, asked.size());
        from.reach('C'); // wanted again
        assertTrue(asked.size() > before);

        // Left while the names with a sign in front, which come first, are waited for (found by the review of 2026-12-29).
        for (int way = 0; way < 2; way++) {
            RadioRepository fresh = new RadioRepository(null, base);
            RadioRepository.AllStations part = fresh.allStations(PAGE);
            boolean reach = way == 0;
            int had = asked.size();
            java.util.function.BooleanSupplier until = () -> asked.size() == had;
            assertThrows(IOException.class, () -> {
                if (reach) part.reach('C', until);
                else part.load(0, 1, RadioRepository.whileWanted(until, page -> true));
            });
            assertEquals("the part itself was asked for", had + 1, asked.size());
            List<Channel> got = new ArrayList<>();
            part.load(0, 1, got::addAll); // wanted again: nothing is missing
            List<Channel> all = new ArrayList<>();
            new RadioRepository(null, base).allStations(PAGE).load(0, 1, all::addAll); // one never left
            assertFalse(all.isEmpty());
            assertEquals(Fakes.names(all), Fakes.names(got));
        }
    }

    /** A new station whose stream an older one, just edited, has as well was in no list of what was added (found by the review of 2026-12-29). */
    @Test
    public void aNewStationIsListedThoughAnOlderOneHasItsStream() throws Exception {
        station("old", "Old", "pop", "english", "en").url = "http://s.example/same";
        station("new", "New", "pop", "english", "en").url = "http://s.example/same";
        added.add("new");
        assertEquals(Collections.singleton("new"), load(null, "any", true));
    }

    /** Left while the names with a sign are waited for, in a directory of less than a part: it was taken for read to its end, with nothing in it (review of 2026-12-29). */
    @Test
    public void aSmallDirectoryLeftHalfwayIsStillThere() throws Exception {
        int from = RadioRepository.OVERLAP + 20; // nearer to the start it is the list from the start
        assertTrue(from + 50 < PAGE);
        for (int i = 0; i < from + 50; i++) station("s" + i, String.format("Station %04d", i), "pop", "english", "en");
        RadioRepository.AllStations part = radio.allStations(from);
        assertThrows(IOException.class, () -> part.load(0, 1, RadioRepository.whileWanted(asked::isEmpty, page -> true)));
        assertEquals(1, asked.size());
        List<Channel> got = new ArrayList<>(), all = new ArrayList<>();
        part.load(0, 1, got::addAll);
        new RadioRepository(null, base).allStations(from).load(0, 1, all::addAll); // one never left
        assertTrue(all.size() >= 30);
        assertEquals(Fakes.names(all), Fakes.names(got));
    }

    /** One of those names, unreadable then, that its stream tells before the list is wanted again, is listed (review of 2026-12-29). */
    @Test
    public void aNameToldWhileTheListWasLeftIsListed() throws Exception {
        long[] now = {1_000_000_000L};
        String[] tells = {null};
        java.net.ServerSocket stream = TestServer.start(r -> TestServer.reply(200, tells[0] == null ? "" : "icy-name: " + tells[0] + "\r\n", "sound"));
        RadioNames.keepIn(null);
        RadioNames.clock = () -> now[0];
        try {
            threeParts();
            station("lost", "* Station ???", "jazz", "english", "en").url = "http://127.0.0.1:" + stream.getLocalPort() + "/lost";
            RadioRepository.AllStations part = radio.allStations(PAGE);
            assertThrows(IOException.class, () -> part.load(0, 1, RadioRepository.whileWanted(asked::isEmpty, page -> true)));
            tells[0] = "Station 02150 told";
            now[0] += RadioNames.AGAIN_MS + 1000;
            radio.byGenre("jazz", page -> true); // another list asks its stream
            List<Channel> got = new ArrayList<>();
            part.load(0, 1, got::addAll);
            assertTrue("it is missing", Fakes.names(got).contains("Station 02150 told"));
        } finally {
            stream.close();
            RadioNames.clock = System::currentTimeMillis;
            RadioNames.keepIn(null);
        }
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

        server.unreachable = true;
        RadioRepository.AllStations later = new RadioRepository(dir, base).allStations();
        List<Channel> offline = new ArrayList<>();
        later.load(0, 1, offline::addAll);
        assertTrue(offline.size() > PAGE / 2 && offline.size() < PAGE);
        assertThrows(IOException.class, () -> later.load(offline.size(), offline.size() + 1, offline::addAll));
        assertTrue("it can be asked for again", later.more(offline.size()));
        server.unreachable = false;
        later.load(offline.size(), Integer.MAX_VALUE, offline::addAll);
        assertEquals("nothing lost by the try that failed", new HashSet<>(Fakes.names(got)), new HashSet<>(Fakes.names(offline)));
    }

    // ------------------------------------------------------------------ a jump to a letter's place

    private static final String[] WORDS = {"Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot"};

    /**
     * 1,500 stations under each of six letters, ten with a digit in front and two with a sign, which belong under A
     * and E: each letter starts in another part.
     */
    private void sixLetters() {
        for (String word : WORDS) for (int i = 0; i < 1500; i++) station(word + i, String.format("%s %04d", word, i), "pop", "english", "en");
        for (int i = 0; i < 10; i++) station("digit" + i, "10" + i + " FM", "pop", "english", "en");
        station("sign", "* Echo 0300 B", "pop", "english", "en");
        station("sign2", "* Alpha 0700 B", "pop", "english", "en");
    }

    private int partsAsked() {
        int parts = 0;
        for (Map<String, String> a : new ArrayList<>(asked)) if (!"1".equals(a.get("limit"))) parts++;
        return parts;
    }

    /** One station is asked for at every 2,000th place, once; the names are kept for the next start and used when no new ones can be had. */
    @Test
    public void whereTheLettersStartIsAskedOnceAndKept() throws Exception {
        sixLetters();
        File dir = Fakes.tempDir();
        RadioRepository first = new RadioRepository(dir, base);
        List<String> marks = first.marks();
        assertEquals("the sign, then the names 2,000 apart", Arrays.asList("* Alpha 0700 B", "Bravo 0488", "Charlie 0988", "Delta 1488", "Foxtrot 0488"), marks);
        assertEquals("a station each, in rounds of three, until one place has none", 6, asked.size());
        for (Map<String, String> a : asked) assertEquals("1", a.get("limit"));
        assertSame(marks, first.marks());
        assertEquals("nothing asked for the second time", 6, asked.size());
        assertEquals("nor after a start", marks, new RadioRepository(dir, base).marks());
        assertEquals(6, asked.size());
        assertEquals("Echo starts in the part that starts with a D", 3, RadioRepository.partFor(marks, 'E'));

        first.makeDue(); // Refresh
        server.unreachable = true;
        assertEquals("the older ones do when the directory can't be reached", marks, first.marks());
        server.unreachable = false;
        directory.removeIf(s -> s.name.startsWith("Alpha"));
        assertEquals("asked for anew after Refresh", "Charlie 0488", first.marks().get(1));
        assertThrows("none at all", IOException.class, () -> {
            server.unreachable = true;
            new RadioRepository(null, base).marks();
        });
    }

    /**
     * Where a letter starts is found to within a quarter of a part: by three stations asked for at once, the first
     * time, so that a jump loads a few hundred stations before the list shows and not a whole part.
     */
    @Test
    public void aLettersStartIsFoundToWithinAQuarterOfAPart() throws Exception {
        sixLetters();
        radio.marks();
        asked.clear();
        // 12 names with a sign or a digit and 1,500 each of A and B before it: Charlie 0000 is the 3,013th.
        assertEquals("the last of the places asked that is still under B", 3000, radio.startFor('C'));
        assertEquals("three stations, one each", 3, asked.size());
        for (Map<String, String> a : asked) assertEquals("1", a.get("limit"));
        assertEquals(new HashSet<>(Arrays.asList("2500", "3000", "3500")), new HashSet<>(Arrays.asList(asked.get(0).get("offset"), asked.get(1).get("offset"), asked.get(2).get("offset"))));
        assertEquals(3000, radio.startFor('C'));
        assertEquals("kept", 3, asked.size());
        assertEquals("the digits are the start: nothing to ask", 0, radio.startFor(LetterJump.DIGITS));
        assertEquals(3, asked.size());
        assertEquals("Alpha starts in the first part's first quarter", 0, radio.startFor('A'));

        server.unreachable = true;
        assertEquals("its part's start does when the directory can't say: the list is read on from there", 6000, radio.startFor('E'));
        server.unreachable = false;
        assertEquals("and it is asked again the next time", 6000, radio.startFor('E')); // Echo 0000 is the 6,013th
        assertEquals(7500, radio.startFor('F'));
        radio.makeDue();
        asked.clear();
        assertEquals(3000, radio.startFor('C'));
        assertTrue("asked anew after Refresh, with the marks: " + asked.size(), asked.size() >= 9);
    }

    /** A jump to a letter loads the stations where it starts, not the ones before: its first station is there, with the end of the letter before above it. */
    @Test
    public void aJumpLoadsTheLettersPartAlone() throws Exception {
        sixLetters();
        int start = radio.startFor('E');
        asked.clear();
        RadioRepository.AllStations from = radio.allStations(start);
        assertNotSame("the list from the start stays as it is", radio.allStations(), from);
        from.reach('E');
        List<Channel> got = new ArrayList<>();
        from.load(0, 1, got::addAll);
        assertEquals("the directory's first part, for the names with a sign in front, and where the letter starts", 2, partsAsked());
        assertEquals("a few hundred stations, not a whole part", String.valueOf(RadioRepository.FIRST), asked.get(asked.size() - 1).get("limit"));
        assertTrue(got.size() + " stations", got.size() > RadioRepository.FIRST / 2 && got.size() <= RadioRepository.FIRST + 1);
        List<String> names = sorted(got);
        assertTrue(names.contains("Echo 0000"));
        assertTrue("the end of D above it", names.get(0).startsWith("Delta 1"));
        assertFalse(names.contains("Alpha 0000"));
        assertFalse("a digit's place is at the start", names.contains("100 FM"));
        assertEquals("the one with a sign, at its letter's place", names.indexOf("Echo 0300") + 1, names.indexOf("* Echo 0300 B"));
        assertFalse("the other one's place is before these", names.contains("* Alpha 0700 B"));
        assertTrue("stations come before these", from.before());
        assertTrue("and after", from.more(got.size()));
        assertSame("from 0 it is the list from the start", radio.allStations(), radio.allStations(0));

        // The next jump: the names with a sign in front are kept from the first one, not read from the first part again.
        asked.clear();
        RadioRepository.AllStations next = radio.allStations(radio.startFor('C'));
        next.reach('C');
        List<Channel> third = new ArrayList<>();
        next.load(0, 1, third::addAll);
        assertEquals("only where the letter starts", 1, partsAsked());
        assertTrue(sorted(third).contains("Charlie 0000"));
        next.loadBefore(third.size(), third::addAll);
        next.loadBefore(third.size(), third::addAll);
        assertFalse(next.before());
        assertTrue("the one with a sign is there once its letter is", sorted(third).contains("* Alpha 0700 B"));
        radio.makeDue();
        asked.clear();
        radio.allStations(4 * PAGE).load(0, 1, page -> true);
        assertEquals("after Refresh they are read anew", 2, partsAsked());
    }

    /** From there the list goes on in both directions, a part at a time, until every station is in it once. */
    @Test
    public void fromALettersPartTheListGoesOnBothWays() throws Exception {
        sixLetters();
        RadioRepository.AllStations from = radio.allStations(radio.startFor('E'));
        from.reach('E');
        List<Channel> got = new ArrayList<>();
        from.load(0, 1, got::addAll);
        String top = sorted(got).get(0);
        asked.clear();
        List<Channel> above = new ArrayList<>();
        from.loadBefore(got.size(), above::addAll);
        assertEquals("one part", 1, partsAsked());
        assertFalse(above.isEmpty());
        for (String name : Fakes.names(above)) assertTrue(name + " came in below " + top, I18n.compare(name, top) < 0);
        got.addAll(above);
        assertTrue(Fakes.names(got).contains("Delta 0000"));
        while (from.before()) from.loadBefore(got.size(), got::addAll);
        assertTrue("down to the start, digits and all", Fakes.names(got).contains("100 FM"));
        int before = got.size();
        from.loadBefore(got.size(), got::addAll);
        assertEquals("nothing more before the start", before, got.size());
        from.load(got.size(), Integer.MAX_VALUE, got::addAll);
        assertFalse(from.more(got.size()));
        assertEquals("each once", directory.size(), got.size());
        assertEquals("none left out", directory.size(), new HashSet<>(Fakes.names(got)).size());
        List<String> names = sorted(got);
        assertEquals("100 FM", names.get(0));
        assertEquals("* Alpha 0700 B", names.get(names.indexOf("Alpha 0700") + 1));
        assertEquals("Foxtrot 1499", names.get(names.size() - 1));
    }

    /** Marks a day old, or a part that starts with a name in other letters, may point a part too early or too late: it is read on from. */
    @Test
    public void aPartTooEarlyOrTooLateIsReadOnFrom() throws Exception {
        sixLetters();
        RadioRepository.AllStations early = radio.allStations(PAGE);
        early.reach('E');
        List<Channel> got = new ArrayList<>();
        early.load(0, 1, got::addAll);
        assertTrue("read on to E", Fakes.names(got).contains("Echo 0000"));

        RadioRepository.AllStations late = radio.allStations(4 * PAGE); // starts within F
        late.reach('E');
        got.clear();
        late.load(0, 1, got::addAll);
        List<String> names = sorted(got);
        assertTrue("read back to E's start", names.contains("Echo 0000"));
        assertTrue("and to the end of D: " + names.get(0), names.get(0).startsWith("Delta"));
    }

    /** A list filled again stays the part it was, without asking for anything; after Refresh it starts anew at the same part. */
    @Test
    public void aListFilledAgainStaysInItsPart() throws Exception {
        sixLetters();
        RadioRepository.AllStations from = radio.allStations(3 * PAGE);
        List<Channel> got = new ArrayList<>();
        from.load(0, 1, got::addAll);
        asked.clear();
        assertSame(from, radio.again(from));
        List<Channel> again = new ArrayList<>();
        radio.again(from).load(0, 1, again::addAll);
        assertEquals(Fakes.names(got), Fakes.names(again));
        assertEquals("nothing asked for", 0, asked.size());
        assertSame("no part to stay in: from the start", radio.allStations(), radio.again(null));

        radio.makeDue();
        RadioRepository.AllStations anew = radio.again(from);
        assertNotSame(from, anew);
        again.clear();
        anew.load(0, 1, again::addAll);
        assertEquals("the same part, asked for again", new HashSet<>(Fakes.names(got)), new HashSet<>(Fakes.names(again)));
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

    /**
     * Where the letters start is asked for ahead by one background thread, however often the list is opened while the
     * directory is slow, and a jump that is no longer wanted waits for it no longer (found by Codex, 2026-12-28: they
     * took all three threads, and nothing else loaded).
     */
    @Test
    public void onlyOneThreadWaitsForWhereTheLettersStart() throws Exception {
        sixLetters();
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1), arrived = new java.util.concurrent.CountDownLatch(1);
        server.slow = params -> {
            arrived.countDown();
            try {
                held.await(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        java.util.concurrent.ExecutorService three = java.util.concurrent.Executors.newFixedThreadPool(3);
        try {
            java.util.concurrent.Callable<Void> ahead = () -> {
                radio.marksAhead();
                return null;
            };
            java.util.concurrent.Future<Void> first = three.submit(ahead);
            assertTrue(arrived.await(10, java.util.concurrent.TimeUnit.SECONDS));
            three.submit(ahead).get(5, java.util.concurrent.TimeUnit.SECONDS);
            three.submit(ahead).get(5, java.util.concurrent.TimeUnit.SECONDS);
            java.util.concurrent.atomic.AtomicBoolean wanted = new java.util.concurrent.atomic.AtomicBoolean(true);
            java.util.concurrent.Future<Integer> jump = three.submit(() -> radio.startFor('C', wanted::get));
            assertThrows("a jump waits while it is wanted", java.util.concurrent.TimeoutException.class, () -> jump.get(600, java.util.concurrent.TimeUnit.MILLISECONDS));
            wanted.set(false);
            java.util.concurrent.ExecutionException left = assertThrows(java.util.concurrent.ExecutionException.class, () -> jump.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("Cancelled", left.getCause().getMessage());
            assertFalse(first.isDone());
            held.countDown();
            first.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(3000, radio.startFor('C'));
        } finally {
            held.countDown();
            three.shutdownNow();
        }
    }
}
