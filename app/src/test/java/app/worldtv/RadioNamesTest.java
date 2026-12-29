package app.worldtv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/**
 * A station whose name the radio directory has lost the letters of shows the name its stream tells (owner,
 * 2026-12-28: "figure out what the ????? marks for the top ukraine, russian, and bulgarian radio station titles are
 * and fix it so it shows correctly", then "don't add a table to get the name, just try to read it from the stream").
 * The directory's rows and the streams' names here are the real ones of that day; a server of the test's own answers
 * as the streams do.
 */
public class RadioNamesTest {
    private static final String HOMER = "cc159bc6-2fe3-4b1e-b053-4f024362dc9f", SLAVIC = "5e20e1ac-de2f-4093-9605-eec6c24bcfda",
            SOFIA = "bb0ec624-7e9a-4a2a-bed0-e744ac2c4c25", GOOD = "960559b0-0601-11e8-ae97-52543be04c81";
    private ServerSocket server;
    private String base;
    /** What each stream calls itself, by its path; one that isn't here tells no name. */
    private final Map<String, String> tells = new HashMap<>();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private long now = 1_000_000_000L;

    @Before
    public void start() throws IOException {
        I18n.set("en");
        server = TestServer.start(r -> {
            asked.add(r.path);
            if (r.path.equals("/slow")) TestServer.pause(20_000);
            if (r.path.equals("/gone")) return TestServer.reply(404, "", "");
            if (r.path.startsWith("/hop")) { // sent on and on, each time after a while
                TestServer.pause(3000);
                return TestServer.reply(302, "Location: /hop" + (Integer.parseInt(r.path.substring(4)) + 1) + "\r\n", "");
            }
            String name = tells.get(r.path);
            return TestServer.reply(200, "Content-Type: audio/mpeg\r\n" + (name == null ? "" : "icy-name: " + name + "\r\n"), "sound");
        }, r -> new Thread(r).start());
        base = "http://127.0.0.1:" + server.getLocalPort();
        tells.put("/homer", "Радіо Гомер - інформаційна, культурно-просвітницька інтернет-радіостанція незрячих");
        tells.put("/slavic", "Первое Славянское");
        tells.put("/good", "Never asked");
        RadioNames.clock = () -> now;
        RadioNames.keepIn(null);
    }

    @After
    public void stop() throws IOException {
        server.close();
        RadioNames.clock = System::currentTimeMillis;
        RadioNames.keepIn(null);
    }

    private JSONObject row(String id, String name, String path) throws Exception {
        return new JSONObject().put("stationuuid", id).put("name", name).put("url_resolved", base + path);
    }

    /** The directory's rows: Ukraine's and Russia's with "?" for letters, Bulgaria's with the sign for "unreadable". */
    private JSONArray directory() throws Exception {
        return new JSONArray().put(row(HOMER, "????? ????? (???????)", "/homer")).put(row(SLAVIC, "?????? ??????????", "/slavic"))
                .put(row(SOFIA, "\uFFFD\uFFFD\uFFFD \uFFFD \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD", "/sofia"))
                .put(row(GOOD, "Radio Swiss Jazz", "/good"));
    }

    private Map<String, String> names() throws Exception {
        Map<String, String> names = new HashMap<>();
        for (Channel c : RadioRepository.stations(directory(), new HashSet<>(), new HashMap<>())) names.put(c.id, c.name);
        return names;
    }

    @Test
    public void aStationWithAnUnreadableNameShowsWhatItsStreamTells() throws Exception {
        Map<String, String> names = names();
        assertEquals("every row is a station", 4, names.size());
        assertEquals("only what comes before the description of a long name", "Радіо Гомер", names.get(HOMER));
        assertEquals("Первое Славянское", names.get(SLAVIC));
        assertEquals("a stream that tells none: as the directory has it",
                "\uFFFD\uFFFD\uFFFD \uFFFD \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD", names.get(SOFIA));
        assertEquals("Radio Swiss Jazz", names.get(GOOD));
        assertFalse("a stream whose station's name reads well is never asked: " + asked, asked.contains("/good"));
    }

    @Test
    public void aStreamIsAskedOnceAndOneWithoutANameAgainADayLater() throws Exception {
        names();
        assertEquals(asked.toString(), 3, asked.size());
        names();
        assertEquals("nothing asked for the same list again: " + asked, 3, asked.size());
        now += RadioNames.AGAIN_MS - 1000;
        names();
        assertEquals("nor within the day: " + asked, 3, asked.size());
        tells.put("/sofia", "БНР Радио София");
        now += 2000;
        Map<String, String> names = names();
        assertEquals("only the one without a name is asked again: " + asked, 4, asked.size());
        assertEquals("/sofia", asked.get(3));
        assertEquals("БНР Радио София", names.get(SOFIA));
    }

    @Test
    public void theNamesAreKeptBetweenStarts() throws Exception {
        File kept = new File(Fakes.tempDir(), "names");
        RadioNames.keepIn(kept);
        names();
        asked.clear();
        assertTrue(kept.delete());
        RadioNames.keepIn(kept); // only the screen was built anew: what is known stays, whatever the file holds
        assertEquals("Радіо Гомер", names().get(HOMER));
        assertEquals("nothing asked: " + asked, 0, asked.size());
        now += RadioNames.AGAIN_MS + 1000;
        names(); // the one without a name is asked again, and all of it is written
        asked.clear();
        RadioNames.keepIn(null);
        RadioNames.keepIn(kept); // WorldTV started again
        assertEquals("Радіо Гомер", names().get(HOMER));
        assertEquals("nothing asked again, the one without a name neither: " + asked, 0, asked.size());
    }

    /**
     * Found on a device, 2026-12-28: a list whose loading was stopped (its screen closed, a newer list wanted) noted
     * every stream that hadn't answered yet as one without a name, and those stayed unreadable for a day.
     */
    @Test
    public void aListStoppedWhileItAsksNotesNothingForThoseThatHadntAnswered() throws Exception {
        Thread.currentThread().interrupt();
        try {
            names();
        } finally {
            assertTrue("it stays stopped for whoever loads the list", Thread.interrupted());
        }
        Map<String, String> names = names();
        assertEquals("asked with the next list", "Радіо Гомер", names.get(HOMER));
        assertEquals("Первое Славянское", names.get(SLAVIC));
    }

    /** A station made before its stream had told (another list that was loading meanwhile) is never asked again, nor its name lost. */
    @Test
    public void aNameOnceToldIsKeptForAStationMadeBefore() throws Exception {
        Channel early = new Channel(true, SLAVIC, "?????? ??????????");
        early.sources.add(new Channel.Source(base + "/slavic", null, null, null, null, false));
        names();
        int before = asked.size();
        tells.remove("/slavic");
        List<Channel> list = RadioNames.named(Collections.singletonList(early));
        assertEquals("Первое Славянское", list.get(0).name);
        assertEquals("not asked again: " + asked, before, asked.size());
        assertEquals("Первое Славянское", names().get(SLAVIC));
    }

    /** A list kept in memory leaves a station out until its stream tells a name, and then has it, asking nothing itself. */
    @Test
    public void aKeptListShowsAStationOnceItsNameIsTold() throws Exception {
        Channel lost = new Channel(true, SLAVIC, "?????? ??????????"), good = new Channel(true, "g", "Good"), last = new Channel(true, "l", "Last");
        lost.sources.add(new Channel.Source(base + "/slavic", null, null, null, null, false));
        List<Channel> kept = java.util.Arrays.asList(good, lost, last);
        assertEquals(java.util.Arrays.asList("Good", "Last"), Fakes.names(RadioNames.listed(kept)));
        assertEquals("nothing asked: " + asked, 0, asked.size());
        names(); // another list, whose loading asks
        assertEquals(java.util.Arrays.asList("Good", "Первое Славянское", "Last"), Fakes.names(RadioNames.listed(kept)));
        List<Channel> whole = java.util.Arrays.asList(good, last);
        assertTrue("one with nothing to leave out is the same list", RadioNames.listed(whole) == whole);
    }

    /**
     * The directory lists some streams twice. An entry whose name can't be read doesn't stand for its stream when the
     * other's can, whichever comes first and in whichever part (found by the audit of 2026-12-29: neither was listed).
     */
    @Test
    public void aStreamIsListedByItsEntryWithAReadableName() throws Exception {
        JSONObject lost = row("lost", "??? ???", "/silent"), good = row("good", "Radio Good", "/silent");
        for (JSONObject[] order : new JSONObject[][]{{lost, good}, {good, lost}}) {
            JSONArray both = new JSONArray().put(order[0]).put(order[1]);
            assertEquals("in one part", java.util.Arrays.asList("Radio Good"), Fakes.names(RadioNames.listed(RadioRepository.stations(both, new HashSet<>(), new HashMap<>()))));
            HashSet<String> seen = new HashSet<>();
            List<Channel> parts = new ArrayList<>(RadioRepository.stations(new JSONArray().put(order[0]), seen, new HashMap<>()));
            parts.addAll(RadioRepository.stations(new JSONArray().put(order[1]), seen, new HashMap<>()));
            assertEquals("in two", java.util.Arrays.asList("Radio Good"), Fakes.names(RadioNames.listed(parts)));
        }
        // The stream tells a name after all: still listed once.
        HashSet<String> seen = new HashSet<>();
        List<Channel> kept = new ArrayList<>(RadioRepository.stations(new JSONArray().put(lost), seen, new HashMap<>()));
        kept.addAll(RadioRepository.stations(new JSONArray().put(good), seen, new HashMap<>()));
        tells.put("/silent", "Told Later");
        now += RadioNames.AGAIN_MS + 1000;
        assertEquals(java.util.Arrays.asList("Radio Good"), Fakes.names(RadioNames.listed(RadioNames.named(kept))));
        seen = new HashSet<>();
        kept = new ArrayList<>(RadioRepository.stations(new JSONArray().put(lost), seen, new HashMap<>()));
        kept.addAll(RadioRepository.stations(new JSONArray().put(good), seen, new HashMap<>()));
        assertEquals("told when it came", java.util.Arrays.asList("Told Later"), Fakes.names(RadioNames.listed(kept)));
    }

    /** One that couldn't be reached is asked again an hour later, not a day: its server may only have been busy. */
    @Test
    public void aStreamThatCouldntBeAskedIsAskedAgainSooner() throws Exception {
        JSONArray rows = new JSONArray().put(row("a", "??? ???", "/gone"));
        RadioRepository.stations(rows, new HashSet<>(), new HashMap<>());
        now += RadioNames.RETRY_MS - 1000;
        RadioRepository.stations(rows, new HashSet<>(), new HashMap<>());
        assertEquals("not within the hour: " + asked, 1, asked.size());
        now += 2000;
        RadioRepository.stations(rows, new HashSet<>(), new HashMap<>());
        assertEquals(asked.toString(), 2, asked.size());
    }

    /** What was saved with the unreadable name (Recent, a group, the station left playing) reads with the stream's. */
    @Test
    public void aStationSavedWithItsUnreadableNameHasTheStreamsOnceItIsKnown() throws Exception {
        JSONObject saved = new JSONObject().put("radio", true).put("id", SLAVIC).put("name", "?????? ??????????");
        assertEquals("not known yet", "?????? ??????????", Channel.fromJson(saved).name);
        names();
        assertEquals("Первое Славянское", Channel.fromJson(saved).name);
        assertEquals("a TV channel with that id is another thing", "?????? ??????????",
                Channel.fromJson(new JSONObject(saved.toString()).put("radio", false)).name);
        assertEquals("the directory has put the name right since", "Slavic One",
                Channel.fromJson(new JSONObject(saved.toString()).put("name", "Slavic One")).name);
        assertEquals("another name there that can't be read: its stream wasn't asked for that one yet", "??? ?????? FM",
                Channel.fromJson(new JSONObject(saved.toString()).put("name", "??? ?????? FM")).name);
    }

    /** A list kept on disk from before its streams were asked (an update of WorldTV) is named when it is read. */
    @Test
    public void aListKeptOnDiskIsNamedWhenItIsRead() throws Exception {
        File dir = Fakes.tempDir();
        String rows = "[" + row(SLAVIC, "?????? ??????????", "/slavic").put("countrycode", "RU") + "]";
        ServerSocket directory = TestServer.start(r -> TestServer.reply(200, "Content-Type: application/json\r\n",
                r.path.contains("/stations/") ? rows : "[]"));
        try {
            String dirBase = "http://127.0.0.1:" + directory.getLocalPort();
            tells.remove("/slavic"); // as it was kept: the stream told nothing then
            assertEquals("?????? ??????????", new RadioRepository(dir, dirBase).byCountry("RU", added -> true).get(0).name);
            tells.put("/slavic", "Первое Славянское");
            now += RadioNames.AGAIN_MS + 1000;
            directory.close(); // from disk: the directory isn't asked
            assertEquals("Первое Славянское", new RadioRepository(dir, dirBase).byCountry("RU", added -> true).get(0).name);
        } finally {
            directory.close();
        }
    }

    @Test
    public void aStreamThatCantBeAskedLeavesTheListWholeAndInTime() throws Exception {
        JSONArray rows = new JSONArray().put(row("a", "??? ???", "/gone")).put(row("b", "??? ????", "/slow"))
                .put(new JSONObject().put("stationuuid", "c").put("name", "???? ??").put("url_resolved", "http://127.0.0.1:1/closed"))
                .put(row("d", "?? ???", "/hop1")).put(row(SLAVIC, "?????? ??????????", "/slavic"));
        long from = System.nanoTime();
        List<Channel> list = RadioRepository.stations(rows, new HashSet<>(), new HashMap<>());
        long took = (System.nanoTime() - from) / 1_000_000;
        assertEquals(Fakes.names(list).toString(), 5, list.size());
        assertEquals("??? ???", list.get(0).name);
        assertEquals("??? ????", list.get(1).name);
        assertEquals("???? ??", list.get(2).name);
        assertEquals("?? ???", list.get(3).name);
        assertEquals("the one that answers has its name all the same", "Первое Славянское", list.get(4).name);
        // One that is sent on six times, three seconds each, would take 18 seconds by itself.
        assertTrue("streams that don't answer hold the list up for a few seconds at most: " + took + " ms", took < 8000);
    }

    @Test
    public void whatAStreamSendsIsMadeFitToShow() {
        assertEquals("letters of two bytes that were read as two letters", "Rádio Barcelos na NET",
                RadioNames.name(new String("Rádio Barcelos na NET".getBytes(java.nio.charset.StandardCharsets.UTF_8), java.nio.charset.StandardCharsets.ISO_8859_1)));
        assertEquals("one that was read as it is", "Rádio Barcelos na NET", RadioNames.name("Rádio Barcelos na NET"));
        assertEquals("Chat Rádio", RadioNames.name("  Chat   Rádio "));
        assertEquals("", RadioNames.name(null));
        assertEquals("", RadioNames.name("  "));
        assertEquals("what a server says for a stream nobody named", "", RadioNames.name("no name"));
        assertEquals("", RadioNames.name("Unspecified name"));
        assertEquals("unreadable itself", "", RadioNames.name("Radio \uFFFD\uFFFD\uFFFD"));
        assertEquals("", RadioNames.name("?????"));
        assertEquals("no letter", "", RadioNames.name("- / -"));
        assertEquals("a name with its description", "WDR 4 Muensterland aktuell",
                RadioNames.name("WDR 4 Muensterland aktuell, Westdeutscher Rundfunk Koeln, das Radio fuer das Muensterland"));
        String endless = RadioNames.name("Radiostationwithaverylongnamethatneverstopsandhasnoplacetocutitanywhereatall");
        assertEquals(RadioNames.MAX_LENGTH + 1, endless.length());
        assertTrue(endless, endless.endsWith("…"));
        assertEquals("a shorter one is left whole", "WDR 4 Muensterland aktuell, Westdeutscher Rundfunk Koeln",
                RadioNames.name("WDR 4 Muensterland aktuell, Westdeutscher Rundfunk Koeln"));
    }

    /**
     * A stream's entry that the filters take out never stands in for one they let through (found by the review of
     * 2026-12-29: once a stream told its name, a country's own entry was left out for another country's).
     */
    @Test
    public void anEntryTheFiltersTakeOutDoesntStandForItsStream() throws Exception {
        JSONObject lost = row("de", "??? ???", "/silent").put("tags", "metal"), good = row("fr", "Radio Good", "/silent").put("tags", "pop");
        List<Channel> kept = new ArrayList<>();
        for (JSONObject o : new JSONObject[]{good, lost}) kept.addAll(RadioRepository.stations(new JSONArray().put(o), new HashSet<>(), new HashMap<>()));
        tells.put("/silent", "Told Later");
        now += RadioNames.AGAIN_MS + 1000;
        RadioNames.named(kept); // now its stream has told
        RadioBrowse.Query metal = new RadioBrowse.Query("DE", "metal", "", "any", false, false), any = metal.withGenre(null);
        assertEquals("the genre's own", java.util.Arrays.asList("Told Later"), Fakes.names(metal.once().of(metal.taken(kept, null), null)));
        List<Channel> counted = new ArrayList<>(), listed = any.taken(kept, counted::addAll);
        assertEquals("both fit: once", java.util.Arrays.asList("Radio Good"), Fakes.names(any.once().of(listed, null)));
        assertEquals("the counts leave the copy out themselves", 2, counted.size());
        for (int k = 0; k < 2; k++) assertSame("another object than the one counted: what plays isn't known in the counts", counted.get(k), listed.get(k));

        // A language is chosen on the screen, after this: its own entry of the stream is listed, as its number says.
        listed.get(1).languages = new String[]{"de"};
        listed.get(0).languages = new String[]{"en"};
        MainActivity.RadioBase base = new MainActivity.RadioBase();
        base.start("c:DE");
        base.add("c:DE", counted);
        java.util.function.Predicate<Channel> german = c -> c.hasLanguage("de");
        int[] number = {0};
        new MainActivity.EachStreamOnce(base.stations.values(), base.copies(), german, null).forEach(c -> number[0]++);
        List<Channel> shown = new ArrayList<>();
        for (Channel c : listed) if (german.test(c)) shown.add(c);
        assertEquals(1, number[0]);
        assertEquals("the number and the list differ", number[0], any.once().of(shown, null).size());
    }
}
