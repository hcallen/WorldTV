package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.*;

/**
 * Radio's Prime time filter lists every station of every country it is prime time in (owner, 2026-12-28: "look at
 * radio's prime time filter to apply to all countries"). Until then it went through the 2,000 most listened-to
 * stations worldwide, so most of those countries' stations, and many a country, were missing. Against a directory that
 * answers as radio-browser.info does.
 */
public class PrimeCountriesTest {
    private static final int PAGE = RadioRepository.PAGE;
    private RadioDirectory directory;
    private RadioRepository radio;
    /** The countries asked for, a line for each request. */
    private List<String> asked;
    private Set<String> failing;
    /** Each country's answer waits for this, once it has told that it was asked: a download on its way. */
    private volatile java.util.concurrent.CountDownLatch held, arrived;

    @Before
    public void start() throws IOException {
        I18n.set("en");
        directory = new RadioDirectory();
        asked = directory.askedCountries;
        failing = directory.failing;
        directory.slow = params -> {
            java.util.concurrent.CountDownLatch wait = held;
            if (wait == null || !params.containsKey("countrycode")) return;
            arrived.countDown();
            try {
                wait.await(20, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        radio = new RadioRepository(null, directory.base);
        PrimeClock.at("2026-12-28T19:30:00Z"); // 20:30 in Berlin and Paris, 19:30 in London, 04:30 in Tokyo, 14:30 in New York
    }

    @After
    public void stop() throws IOException {
        directory.close();
        PrimeClock.reset();
    }

    private static String id(String code, int i) {
        return code.toLowerCase() + i;
    }

    /** Gives the directory this many stations in a country: every other one jazz, the rest news. */
    private void put(String code, int n) {
        for (int i = 0; i < n; i++) directory.station(id(code, i), code + " " + i, i % 2 == 0 ? "jazz" : "news", "", "").country = code;
    }

    /** What a list with Prime time on (and this category) loads: every station once, and how many parts they came in. */
    private Set<String> load(String genre, int[] parts) throws IOException {
        Set<String> ids = Collections.synchronizedSet(new TreeSet<>());
        new RadioBrowse.Query(null, genre, "", "any", true, false).load(radio, page -> {
            if (parts != null) parts[0]++;
            for (Channel c : page) assertTrue("listed twice: " + c.id, ids.add(c.id));
            return true;
        });
        return ids;
    }

    private static Set<String> all(String code, int n) {
        Set<String> ids = new TreeSet<>();
        for (int i = 0; i < n; i++) ids.add(id(code, i));
        return ids;
    }

    /** The owner's request itself: a country's stations are all there, far beyond the most listened-to, and only those in prime time. */
    @Test
    public void everyStationOfEveryCountryInPrimeTimeIsListed() throws Exception {
        put("DE", PAGE + 30); // more than one request's worth
        put("FR", 5);
        put("AD", 1); // a country the most listened-to stations never had one of
        put("GB", 7); // 19:30 there
        put("JP", 3);
        put("US", 9);
        Set<String> expected = all("DE", PAGE + 30);
        expected.addAll(all("FR", 5));
        expected.addAll(all("AD", 1));
        assertEquals(expected, load(null, null));
        assertEquals("only the countries in prime time are asked for", new HashSet<>(Arrays.asList("DE", "FR", "AD")), new HashSet<>(asked));
        assertEquals("Germany's in two requests, the others in one each", 4, asked.size());
    }

    /** The category is applied to what comes: the directory isn't asked for it. */
    @Test
    public void aCategoryNarrowsThem() throws Exception {
        put("DE", 10);
        put("FR", 4);
        Set<String> jazz = load("jazz", null);
        assertEquals(new HashSet<>(Arrays.asList("de0", "de2", "de4", "de6", "de8", "fr0", "fr2")), jazz);
    }

    /**
     * The list is made again when a country comes into prime time, and for every other filter chosen: only the
     * countries it lacks are downloaded, and those that left are let go of.
     */
    @Test
    public void onlyTheCountriesItLacksAreDownloaded() throws Exception {
        put("DE", 10);
        put("FR", 4);
        put("GB", 7);
        put("TR", 6); // 22:30 there
        assertEquals(20, load(null, null).size());
        assertEquals(20, radio.severalKept());
        asked.clear();
        assertEquals("another category", 10, load("news", null).size());
        assertEquals("nothing is downloaded again", Collections.emptyList(), asked);

        PrimeClock.at("2026-12-28T20:00:00Z"); // 20:00 in London now, 23:00 in Istanbul
        Set<String> later = load(null, null);
        assertEquals(Collections.singletonList("GB"), asked);
        assertTrue(later.containsAll(all("GB", 7)));
        assertFalse(later.contains("tr0"));
        assertEquals("Turkey's are let go of", 21, radio.severalKept());

        radio.letGoOfSeveral(); // Prime time turned off, or Radio left
        assertEquals(0, radio.severalKept());
        asked.clear();
        assertEquals(21, load(null, null).size());
        assertEquals("asked for anew then", 3, asked.size());
    }

    /** Countries at 20:30 or 21:30 on the tests' clock, a handful of stations each: none comes to a thousand. */
    private static final String[] SMALL = {"DE", "FR", "IT", "ES", "NL", "BE", "AT", "CH", "PL", "CZ", "SE", "NO", "DK", "HU", "GR", "FI", "RO", "BG"};

    private void holdTheAnswers(int untilAsked) {
        held = new java.util.concurrent.CountDownLatch(1);
        arrived = new java.util.concurrent.CountDownLatch(untilAsked);
    }

    /** The Prime time list, loading on a thread of its own for a listener that is wanted while {@code wanted} says so; what it ended with. */
    private java.util.concurrent.Future<String> loading(java.util.concurrent.atomic.AtomicBoolean wanted) {
        java.util.concurrent.FutureTask<String> job = new java.util.concurrent.FutureTask<>(() -> {
            try {
                new RadioBrowse.Query(null, null, "", "any", true, false).load(radio, RadioRepository.whileWanted(wanted::get, page -> true));
                return "loaded";
            } catch (IOException e) {
                return e.getMessage();
            }
        });
        new Thread(job).start();
        return job;
    }

    /**
     * A list that was left asks for nothing more (found by the review of 2026-12-28: it was only asked whether it
     * still wanted them once a thousand stations had come, so dozens of small countries were downloaded for nobody).
     */
    @Test
    public void aListThatWasLeftAsksForNoMoreCountries() throws Exception {
        for (String code : SMALL) put(code, 3);
        java.util.concurrent.atomic.AtomicBoolean wanted = new java.util.concurrent.atomic.AtomicBoolean(true);
        holdTheAnswers(RadioRepository.COUNTRIES_AT_ONCE);
        java.util.concurrent.Future<String> job = loading(wanted);
        assertTrue("never asked", arrived.await(10, java.util.concurrent.TimeUnit.SECONDS));
        wanted.set(false); // another list was opened
        held.countDown();
        assertEquals("Cancelled", job.get(20, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals("only those on their way when it was left: " + asked, RadioRepository.COUNTRIES_AT_ONCE, asked.size());
    }

    /**
     * What is still downloading when the stations are let go of (Prime time turned off, Radio left) isn't kept when
     * it has come (found by the review of 2026-12-28: it was, with nothing left to let go of it).
     */
    @Test
    public void whatStillDownloadsWhenTheyAreLetGoOfIsNotKept() throws Exception {
        for (String code : SMALL) put(code, 3);
        holdTheAnswers(RadioRepository.COUNTRIES_AT_ONCE);
        java.util.concurrent.Future<String> job = loading(new java.util.concurrent.atomic.AtomicBoolean(true)); // its listener never says no
        assertTrue("never asked", arrived.await(10, java.util.concurrent.TimeUnit.SECONDS));
        radio.letGoOfSeveral();
        held.countDown();
        assertEquals("Cancelled", job.get(20, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals("kept after they were let go of", 0, radio.severalKept());
        assertEquals("the rest were asked for too: " + asked, RadioRepository.COUNTRIES_AT_ONCE, asked.size());
        // And they are there again for the next list that asks.
        held = null;
        asked.clear();
        assertEquals(SMALL.length * 3, load(null, null).size());
        assertEquals(SMALL.length, asked.size());
    }

    /**
     * The same for a country whose last stations come right as they are let go of: its download ends well, and it
     * still isn't kept.
     */
    @Test
    public void whatComesRightWhenTheyAreLetGoOfIsNotKept() throws Exception {
        put("DE", RadioRepository.TOLD_AT_LEAST + 200); // told as soon as it has come, in one request
        try {
            new RadioBrowse.Query(null, null, "", "any", true, false).load(radio, page -> {
                radio.letGoOfSeveral(); // Prime time turned off while this part is put in the list
                return true;
            });
            fail("it ended as if it were still wanted");
        } catch (IOException expected) {
            assertEquals("Cancelled", expected.getMessage());
        }
        assertEquals(Collections.singletonList("DE"), asked);
        assertEquals("kept after they were let go of", 0, radio.severalKept());
    }

    /**
     * Where the letters start is looked up while countries still download (found by the review of 2026-12-28: both
     * went through the same three threads, so a jump to a letter waited behind every country).
     */
    @Test
    public void aLettersPlaceIsFoundWhileCountriesDownload() throws Exception {
        for (String code : SMALL) put(code, 3);
        holdTheAnswers(RadioRepository.COUNTRIES_AT_ONCE);
        java.util.concurrent.Future<String> job = loading(new java.util.concurrent.atomic.AtomicBoolean(true));
        assertTrue("never asked", arrived.await(10, java.util.concurrent.TimeUnit.SECONDS));
        java.util.concurrent.FutureTask<List<String>> marks = new java.util.concurrent.FutureTask<>(radio::marks);
        new Thread(marks).start();
        try {
            assertEquals("the first name of them all, at the only place there is", Collections.singletonList("AT 0"),
                    marks.get(5, java.util.concurrent.TimeUnit.SECONDS));
        } catch (java.util.concurrent.TimeoutException e) {
            fail("the marks waited for the countries");
        } finally {
            held.countDown();
        }
        assertEquals("loaded", job.get(20, java.util.concurrent.TimeUnit.SECONDS));
    }

    /**
     * The countries that are kept come as one part, however many stations they have: only what is downloaded comes a
     * thousand at a time (found in the audit of 2026-12-28: a list made again for another category was put on screen
     * a thousand stations at a time).
     */
    @Test
    public void whatIsKeptComesAsOnePart() throws Exception {
        put("DE", RadioRepository.TOLD_AT_LEAST + 500);
        put("FR", RadioRepository.TOLD_AT_LEAST + 200);
        put("IT", RadioRepository.TOLD_AT_LEAST + 100);
        put("ES", RadioRepository.TOLD_AT_LEAST + 50);
        int three = 3 * RadioRepository.TOLD_AT_LEAST + 800, all = three + RadioRepository.TOLD_AT_LEAST + 50;
        failing.add("ES");
        int[] first = {0}, mixed = {0}, again = {0};
        try {
            load(null, first);
            fail("nothing said of Spain");
        } catch (IOException expected) {
            assertEquals("as they are downloaded: a part for each of the three", 3, first[0]);
        }
        failing.clear();
        asked.clear();
        assertEquals(all, load(null, mixed).size());
        assertEquals(Collections.singletonList("ES"), asked);
        assertEquals("the three that are kept in one part, then Spain's", 2, mixed[0]);
        asked.clear();
        assertEquals(all, load(null, again).size());
        assertEquals("all kept: one part", 1, again[0]);
        assertEquals(Collections.emptyList(), asked);
    }

    /**
     * A country downloaded for Prime time's list a moment ago isn't downloaded a second time when it is chosen by
     * itself (found in the audit of 2026-12-28; the other way round is the test below).
     */
    @Test
    public void aCountryOfPrimeTimesListIsntDownloadedAgainByItself() throws Exception {
        put("DE", 10);
        put("FR", 4);
        assertEquals(14, load(null, null).size());
        asked.clear();
        List<Channel> told = new ArrayList<>();
        assertEquals(10, radio.byCountry("DE", told::addAll).size());
        assertEquals("the listener is told of them", 10, told.size());
        assertEquals("downloaded a second time", Collections.emptyList(), asked);
        radio.makeDue(); // Refresh: both are due
        assertEquals(10, radio.byCountry("DE", page -> true).size());
        assertEquals(Collections.singletonList("DE"), asked);
    }

    /** A country opened by itself a moment ago isn't downloaded a second time for Prime time, and Refresh makes all due. */
    @Test
    public void aCountrysOwnListIsUsedAndRefreshAsksAgain() throws Exception {
        put("DE", 10);
        put("FR", 4);
        assertEquals(10, radio.byCountry("DE", page -> true).size());
        asked.clear();
        assertEquals(14, load(null, null).size());
        assertEquals(Collections.singletonList("FR"), asked);
        asked.clear();
        radio.makeDue();
        assertEquals(14, load(null, null).size());
        assertEquals(new HashSet<>(Arrays.asList("DE", "FR")), new HashSet<>(asked));
    }

    /** A country the directory can't give leaves the others coming; it is told of at the end, and tried again the next time. */
    @Test
    public void aCountryThatFailsLeavesTheOthers() throws Exception {
        put("DE", 10);
        put("FR", 4);
        put("IT", 6);
        failing.add("FR");
        Set<String> ids = Collections.synchronizedSet(new TreeSet<>());
        try {
            new RadioBrowse.Query(null, null, "", "any", true, false).load(radio, page -> {
                for (Channel c : page) ids.add(c.id);
                return true;
            });
            fail("nothing said of France");
        } catch (IOException expected) {
            // told at the end
        }
        Set<String> others = all("DE", 10);
        others.addAll(all("IT", 6));
        assertEquals(others, ids);
        failing.clear();
        asked.clear();
        assertEquals(20, load(null, null).size());
        assertEquals("only the one that failed", Collections.singletonList("FR"), asked);
    }

    /** The viewer has moved on: nothing more is asked for, and nothing more told. */
    @Test
    public void aListNoLongerWantedStopsAsking() throws Exception {
        for (String code : new String[]{"DE", "FR", "IT", "ES", "NL", "BE", "AT", "CH", "PL", "SE", "NO", "DK"}) put(code, PAGE);
        int[] told = {0};
        try {
            new RadioBrowse.Query(null, null, "", "any", true, false).load(radio, page -> {
                told[0]++;
                return false;
            });
            fail("went on");
        } catch (IOException expected) {
            // stopped
        }
        assertEquals(1, told[0]);
        assertTrue("12 countries, " + asked.size() + " asked for", asked.size() <= RadioRepository.COUNTRIES_AT_ONCE + 1);
    }

    /** Dozens of small countries don't each make the screen put its list together again: they come a good many at a time. */
    @Test
    public void smallCountriesComeTogether() throws Exception {
        String[] codes = {"DE", "FR", "IT", "ES", "NL", "BE", "AT", "CH", "PL", "SE", "NO", "DK", "CZ", "HU", "HR", "SK", "SI", "LU", "MT", "AL"};
        for (String code : codes) put(code, 60);
        int[] parts = {0};
        assertEquals(codes.length * 60, load(null, parts).size());
        assertTrue(parts[0] + " parts for " + codes.length * 60 + " stations", parts[0] <= 2);
    }

    /** A country in prime time that the directory has no stations for isn't asked for. */
    @Test
    public void countriesWithoutStationsArentAskedFor() throws Exception {
        put("FR", 4);
        assertEquals(4, load(null, null).size());
        assertEquals(Collections.singletonList("FR"), asked);
    }
}
