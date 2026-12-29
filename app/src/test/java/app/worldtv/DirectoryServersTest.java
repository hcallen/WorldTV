package app.worldtv;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * The radio directory has several servers, asked one after the other (found in the review of 2026-12-28): one that
 * answers with something that is no list, or that doesn't answer in time, is left for the next one.
 */
public class DirectoryServersTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private ServerSocket bad, good;
    private final AtomicInteger askedOfBad = new AtomicInteger(), askedOfGood = new AtomicInteger();
    /** What the first server answers with. */
    private volatile String badAnswer = "<html><body>Back soon</body></html>";
    private volatile long badWaits;
    private final int answerMs = RadioRepository.ANSWER_MS, wholeMs = RadioRepository.WHOLE_MS, steady = RadioRepository.STEADY;

    private static final String STATIONS = "[{\"stationuuid\":\"a\",\"name\":\"Station A\",\"url_resolved\":\"http://s.example/a\",\"countrycode\":\"DE\"}]";
    private static final String COUNTRIES = "[{\"name\":\"Germany\",\"iso_3166_1\":\"DE\",\"stationcount\":1}]";

    @Before
    public void start() throws IOException {
        I18n.set("en");
        bad = TestServer.start(r -> {
            askedOfBad.incrementAndGet();
            TestServer.pause(badWaits);
            return TestServer.reply(200, "Content-Type: text/html\r\n", badAnswer);
        }, r -> new Thread(r).start());
        good = TestServer.start(r -> {
            askedOfGood.incrementAndGet();
            return TestServer.reply(200, "Content-Type: application/json\r\n", r.path.startsWith("/json/countries") ? COUNTRIES : STATIONS);
        });
    }

    @After
    public void stop() throws IOException {
        bad.close();
        good.close();
        RadioRepository.ANSWER_MS = answerMs;
        RadioRepository.WHOLE_MS = wholeMs;
        RadioRepository.STEADY = steady;
    }

    private RadioRepository radio() {
        return new RadioRepository(null, "http://127.0.0.1:" + bad.getLocalPort(), "http://127.0.0.1:" + good.getLocalPort());
    }

    /** A page instead of a list (a server being worked on): the next server's list is used, and asked first from then on. */
    @Test
    public void aServerThatAnswersWithAPageIsLeftForTheNext() throws Exception {
        RadioRepository radio = radio();
        assertEquals(Collections.singletonList("Station A"), Fakes.names(radio.byCountry("DE", page -> true)));
        assertEquals(1, askedOfBad.get());
        assertEquals(Collections.singletonList("Station A"), Fakes.names(radio.search("station", page -> true)));
        assertEquals("the one whose answer was of use is asked first", 1, askedOfBad.get());
        assertEquals(2, askedOfGood.get());
    }

    /** The same for the countries, also when a server has an empty list of them. */
    @Test
    public void aServerWithoutCountriesIsLeftForTheNext() throws Exception {
        for (String answer : new String[]{badAnswer, "[]", "{\"error\":\"busy\"}"}) {
            badAnswer = answer;
            List<Group> countries = radio().countries();
            assertEquals(answer, 1, countries.size());
            assertEquals("DE", countries.get(0).id);
        }
    }

    /** One that doesn't answer in time is left as well: the list isn't waited for much longer than that time. */
    @Test
    public void aServerThatDoesntAnswerInTimeIsLeftForTheNext() throws Exception {
        badAnswer = STATIONS;
        badWaits = 5_000;
        RadioRepository.ANSWER_MS = 400;
        long start = System.nanoTime();
        assertEquals(1, radio().byCountry("DE", page -> true).size());
        long took = (System.nanoTime() - start) / 1_000_000;
        assertTrue("took " + took + " ms", took < 3_000);
        assertEquals(1, askedOfGood.get());
    }

    /** Sixty stations in some 30,000 bytes: a second and a half from a server that sends 20,000 bytes a second. */
    private static String manyStations() {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < 60; i++) {
            b.append(i == 0 ? "" : ",").append("{\"stationuuid\":\"s").append(i).append("\",\"name\":\"Station ").append(i)
                    .append("\",\"url_resolved\":\"http://s.example/").append(i).append("\",\"countrycode\":\"DE\",\"tags\":\"")
                    .append(new String(new char[400]).replace('\0', 'x')).append("\"}");
        }
        return b.append("]").toString();
    }

    /**
     * A big list on a slow connection takes longer than a server's whole answer may: it is waited for as long as it
     * keeps coming at a steady pace (found by the review of 2026-12-28: after a minute it was given up on and the next
     * server asked, as slow as the first, so no large list could be loaded). One that only trickles is still left.
     */
    @Test
    public void aSteadyAnswerIsWaitedForAndATrickleIsLeft() throws Exception {
        String many = manyStations();
        assertTrue(many.length() + " bytes", many.length() > 25_000);
        AtomicInteger askedOfSlow = new AtomicInteger();
        try (ServerSocket slow = TestServer.slow(r -> {
            askedOfSlow.incrementAndGet();
            return TestServer.reply(200, "Content-Type: application/json\r\n", many);
        }, r -> new Thread(r).start())) {
            RadioRepository.WHOLE_MS = 400; // a quarter of what it takes
            RadioRepository.STEADY = 4_000; // it comes five times as fast
            RadioRepository radio = new RadioRepository(null, "http://127.0.0.1:" + slow.getLocalPort(), "http://127.0.0.1:" + good.getLocalPort());
            assertEquals("the slow server's own list, whole", 60, radio.byCountry("DE", page -> true).size());
            assertEquals("the next server was asked", 0, askedOfGood.get());

            RadioRepository.STEADY = 100_000; // five times as fast as it comes: a trickle
            radio = new RadioRepository(null, "http://127.0.0.1:" + slow.getLocalPort(), "http://127.0.0.1:" + good.getLocalPort());
            long start = System.nanoTime();
            assertEquals("the next server's list", Collections.singletonList("Station A"), Fakes.names(radio.byCountry("DE", page -> true)));
            long took = (System.nanoTime() - start) / 1_000_000;
            assertTrue("gave up after " + took + " ms", took >= 350 && took < 1_400);
            assertEquals(2, askedOfSlow.get());
        }
    }

    /** By the numbers: after its time a reply is given up on unless it has come at the steady pace or faster; before, never. */
    @Test
    public void whenAReplyIsGivenUpOn() {
        long second = 1_000_000_000L;
        assertFalse("within its time", Http.tooLong(59 * second, 10, 60_000, 4_000));
        assertTrue("a trickle", Http.tooLong(61 * second, 10_000, 60_000, 4_000));
        assertFalse("a part of 2,000 stations at 30 KB a second, after 61 of its 80 seconds", Http.tooLong(61 * second, 61 * 30_000L, 60_000, 4_000));
        assertFalse("right at the pace", Http.tooLong(100 * second, 400_000, 60_000, 4_000));
        assertTrue("just under it", Http.tooLong(100 * second, 399_999, 60_000, 4_000));
        assertTrue("no pace counts (a logo that is a live stream)", Http.tooLong(61 * second, 50_000_000, 60_000, 0));
    }

    /**
     * A list just downloaded is in memory before it is noted as new and written to disk (megabytes for a large
     * country): another screen asking for it meanwhile was given the list before as the new one.
     */
    @Test
    public void aNewListIsInMemoryBeforeItIsNotedAsNew() throws Exception {
        RadioRepository radio = new RadioRepository(folder.newFolder(), "http://127.0.0.1:" + good.getLocalPort());
        List<Boolean> inMemory = Collections.synchronizedList(new ArrayList<>());
        radio.clock = () -> { // read for the time it is noted as new by
            inMemory.add(radio.byCountry.containsKey("DE"));
            return 1_800_000_000_000L;
        };
        assertEquals(1, radio.byCountry("DE", page -> true).size());
        assertFalse("never noted", inMemory.isEmpty());
        assertFalse("noted as new before it was in memory: " + inMemory, inMemory.contains(false));
    }
}
