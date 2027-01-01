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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.*;

/** Which channels and stations the Recently added filter lists: what the last update of the lists brought (owner, 2026-12-20). */
public class RecentlyAddedTest {
    private ServerSocket server;
    private String base;
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    /** The directory's stations, the ones changed last first; they are served page by page. */
    private final List<String> stations = new CopyOnWriteArrayList<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    /** The directory's log of changes when it is long enough to be read in parts; else it is one of {@link #bodies}. */
    private final List<String> log = new CopyOnWriteArrayList<>();
    /** Answers wait for it. */
    private volatile java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(0);

    @Before
    public void start() throws IOException {
        server = TestServer.start(r -> {
            asked.add(r.path);
            try {
                hold.await();
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            int q = r.path.indexOf('?');
            String path = q < 0 ? r.path : r.path.substring(0, q), body = bodies.get(path);
            if (path.equals("/json/stations/search")) {
                Map<String, String> params = new HashMap<>();
                for (String p : r.path.substring(q + 1).split("&")) params.put(p.split("=")[0], p.split("=")[1]);
                List<String> listed = new ArrayList<>(stations); // as the directory: hidebroken leaves out those not working
                if ("true".equals(params.get("hidebroken"))) listed.removeIf(st -> st.contains("\"lastcheckok\":0"));
                int from = Math.min(listed.size(), Integer.parseInt(params.getOrDefault("offset", "0")));
                body = "[" + String.join(",", listed.subList(from, Math.min(listed.size(), from + Integer.parseInt(params.get("limit"))))) + "]";
            } else if (path.equals("/json/stations/changed") && !log.isEmpty()) {
                body = logPage(r.path, log.size(), i -> numbered(i, log.get(i)));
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

    // ------------------------------------------------------------------ TV

    private static Set<String> ids(String... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    @Test
    public void aChannelIsNewWithMoreNewStreamsThanItLost() {
        List<Channel> before = Arrays.asList(
                Fakes.channel("same", "Same", "http://s/same"),
                Fakes.channel("moved", "Moved", "http://s/old-address"),
                Fakes.channel("extra", "Extra", "http://s/extra1"),
                Fakes.channel("grown", "Grown", "http://s/grown-old"),
                Fakes.channel("gone", "Gone", "http://s/gone"),
                Fakes.channel("fewer", "Fewer", "http://s/fewer1", "http://s/fewer2"),
                Fakes.channel("oldname", "Renamed", "http://s/renamed"));
        List<Channel> now = Arrays.asList(
                Fakes.channel("same", "Same", "http://s/same"),
                Fakes.channel("moved", "Moved", "http://s/new-address"), // only its address changed
                Fakes.channel("extra", "Extra", "http://s/extra1", "http://s/extra2"),
                Fakes.channel("grown", "Grown", "http://s/grown1", "http://s/grown2"), // one in place of the old one, and one more
                Fakes.channel("fewer", "Fewer", "http://s/fewer1"),
                Fakes.channel("newname", "Renamed", "http://s/renamed"), // the stream was there under another id
                Fakes.channel("new", "New", "http://s/new"));
        assertEquals(ids("extra", "grown", "new"), TvRepository.addedIds(before, now));
        assertEquals("the same lists again", Collections.emptySet(), TvRepository.addedIds(now, now));

        // The streams marked 🆕 in a channel's list of streams: those of the channels above that weren't there before.
        // A changed address alone marks none, as its channel isn't new.
        Set<String> streams = new HashSet<>();
        TvRepository.addedIds(before, now, streams);
        assertEquals(ids("http://s/extra2", "http://s/grown1", "http://s/grown2", "http://s/new"), streams);

        // What Refresh lists now says of it: New; Extra and Grown; Gone (Renamed is still there, under its new id).
        assertEquals("1 2 1", changes(before, now));
        assertEquals("0 0 0", changes(now, now));
    }

    /** Free-TV's or Famelack's list couldn't be had the last time: all of its channels being back is no news. */
    @Test
    public void aListThatWasMissingIsntNewWhenItIsBack() {
        List<Channel> before = Arrays.asList(Fakes.channel("a", "A", "http://s/a"), Fakes.channel("freetv:IT:One", "One", "http://s/f1"));
        List<Channel> now = Arrays.asList(Fakes.channel("a", "A", "http://s/a"), Fakes.channel("freetv:IT:One", "One", "http://s/f1"),
                Fakes.channel("freetv:IT:Two", "Two", "http://s/f2"), Fakes.channel("famelack:x", "X", "http://s/x"));
        assertEquals("Free-TV's was there, Famelack's wasn't", ids("freetv:IT:Two"), TvRepository.addedIds(before, now));
        assertEquals("1 0 0", changes(before, now));
        assertEquals("nor is it gone when the list can't be had", "0 0 1", changes(now, before));
    }

    private static TvRepository.Catalog catalog(Channel... channels) {
        TvRepository.Catalog c = new TvRepository.Catalog();
        c.all = new ArrayList<>(Arrays.asList(channels));
        return c;
    }

    /** An update of the lists: what it added is noted against the catalog before it, which it then takes the place of. */
    private static TvRepository.Catalog update(File dir, Channel... channels) throws IOException {
        TvRepository.Catalog now = catalog(channels);
        TvRepository.noteAdded(dir, now, now.all);
        TvRepository.write(now, new File(dir, "catalog.bin"), "test");
        return now;
    }

    private static final long DAY = 24 * 60 * 60_000L;

    /**
     * What an update added stays new for the days chosen in Settings, through the updates after it, rather than until
     * the next one (owner, 2026-12-20); a longer choice shows what came before it was chosen.
     */
    @Test
    public void aNewStreamStaysNewForTheDaysChosenThroughLaterUpdates() throws Exception {
        File dir = Fakes.tempDir();
        long[] now = {1_800_000_000_000L};
        java.util.function.LongSupplier clock = TvRepository.clock;
        long newFor = TvRepository.newForMs;
        TvRepository.clock = () -> now[0];
        try {
            TvRepository.write(catalog(Fakes.channel("a", "A", "http://s/a"), Fakes.channel("b", "B", "http://s/b")), new File(dir, "catalog.bin"), "test");
            update(dir, Fakes.channel("a", "A", "http://s/a", "http://s/a2"), Fakes.channel("b", "B", "http://s/b"));
            now[0] += 10 * DAY;
            TvRepository.Catalog last = update(dir, Fakes.channel("a", "A", "http://s/a", "http://s/a2"), Fakes.channel("b", "B", "http://s/b", "http://s/b2"));
            now[0] += DAY;
            update(dir, Fakes.channel("a", "A", "http://s/a", "http://s/a2"), Fakes.channel("b", "B", "http://s/b", "http://s/b2")); // nothing new

            TvRepository.newForMs = 14 * DAY;
            assertEquals("A's of 11 days ago and B's of a day ago, after an update that added nothing",
                    ids("http://s/a2", "http://s/b2"), TvRepository.markAdded(last, dir).addedStreams);
            assertTrue(last.all.get(0).added && last.all.get(1).added);
            now[0] += 4 * DAY;
            assertEquals("15 days on, only B's", ids("http://s/b2"), TvRepository.markAdded(last, dir).addedStreams);
            assertFalse("nor is A new", last.all.get(0).added);
            TvRepository.newForMs = 30 * DAY;
            assertEquals("for 30 days, A's again", ids("http://s/a2", "http://s/b2"), TvRepository.markAdded(last, dir).addedStreams);

            // Marked again, in place, when the first of them stops being new; then not again until another does.
            TvRepository.newForMs = 14 * DAY;
            TvRepository tv = new TvRepository();
            java.lang.reflect.Field data = TvRepository.class.getDeclaredField("data");
            data.setAccessible(true);
            last.marks = null; // read, as at a start
            data.set(tv, TvRepository.arrange(TvRepository.markAdded(last, dir)));
            assertEquals("B's of 5 days ago, for 14 days", now[0] + 9 * DAY, tv.newUntil());
            assertFalse("nothing has changed", tv.markAgain());
            now[0] += 9 * DAY;
            assertTrue(tv.markAgain());
            assertEquals(Collections.emptySet(), tv.data().addedStreams);
            assertFalse(tv.data().anyAdded);
            assertEquals(Long.MAX_VALUE, tv.newUntil());
            assertFalse("once", tv.markAgain());
            now[0] -= 9 * DAY;
            now[0] += NewMarks.KEPT_MS;
            TvRepository.newForMs = NewMarks.KEPT_MS;
            update(dir, Fakes.channel("a", "A", "http://s/a", "http://s/a2"), Fakes.channel("b", "B", "http://s/b", "http://s/b2"));
            assertEquals("kept no longer than the longest choice", Collections.emptySet(), TvRepository.markAdded(last, dir).addedStreams);
        } finally {
            TvRepository.clock = clock;
            TvRepository.newForMs = newFor;
        }
    }

    /** A new stream that only changes address in a later update stays new, from when it came: its channel too. */
    @Test
    public void aNewStreamThatMovesStaysNewFromWhenItCame() throws IOException {
        File dir = Fakes.tempDir();
        long[] now = {1_800_000_000_000L};
        java.util.function.LongSupplier was = TvRepository.clock;
        long wasFor = TvRepository.newForMs;
        TvRepository.clock = () -> now[0];
        TvRepository.newForMs = 14 * DAY;
        try {
            update(dir, Fakes.channel("a", "A", "http://s/a"));
            long came = now[0] += DAY;
            update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n"));
            now[0] += 3 * DAY;
            TvRepository.Catalog moved = update(dir, Fakes.channel("a", "A", "http://s/a"), Fakes.channel("n", "N", "http://s/n-moved"));
            assertEquals("still new, at its new address", ids("http://s/n-moved"), TvRepository.markAdded(moved, dir).addedStreams);
            assertTrue(moved.all.get(1).added);
            assertEquals("from when it came", came + 14 * DAY, moved.newUntil);
            assertEquals("nothing new in this one", 0, moved.changes.added + moved.changes.grown);

            // Moved again, while another new one comes: it keeps when it came.
            now[0] += 3 * DAY;
            TvRepository.Catalog both = update(dir, Fakes.channel("a", "A", "http://s/a"),
                    Fakes.channel("n", "N", "http://s/n-again", "http://s/n-second"));
            TvRepository.markAdded(both, dir);
            assertEquals("the earlier time is kept", came + 14 * DAY, both.newUntil);

            // A stream that only moves from another channel, as this one's new one goes: it didn't come new.
            now[0] += DAY;
            TvRepository.Catalog taken = update(dir, Fakes.channel("a", "A"),
                    Fakes.channel("n", "N", "http://s/n-second", "http://s/a"));
            assertEquals("only n-second, still new", ids("http://s/n-second"), TvRepository.markAdded(taken, dir).addedStreams);
        } finally {
            TvRepository.clock = was;
            TvRepository.newForMs = wasFor;
        }
    }

    /** Added while the clock was ahead, and set right since: not new for the days it was ahead as well. */
    @Test
    public void whatIsDatedAheadOfTheClockIsntNew() {
        long now = 1_800_000_000_000L;
        assertTrue(NewMarks.shows(now - DAY, now, 14 * DAY));
        assertFalse("ahead", NewMarks.shows(now + DAY, now, 14 * DAY));
        assertFalse("too old", NewMarks.shows(now - 15 * DAY, now, 14 * DAY));
        NewMarks marks = new NewMarks();
        marks.add("ahead", now + DAY);
        marks.add("kept", now - 89 * DAY);
        marks.add("old", now - 91 * DAY);
        assertTrue(marks.prune(now));
        assertEquals(Collections.singletonList("kept"), marks.within(now, NewMarks.KEPT_MS));
        assertEquals("what is dated ahead isn't lost, only not new yet", now + DAY, marks.at("ahead"));
        assertEquals(0, marks.at("old"));
        assertEquals(Collections.singletonList("ahead"), marks.within(now + 2 * DAY, 14 * DAY));
    }

    /**
     * Mark as new for chosen twice at once (each marked on a thread of its own): the channels end up marked by the
     * last choice, as the lists' own record of them says.
     */
    @Test
    public void markingAgainAtOnceLeavesTheChannelsAsTheListsSay() throws Exception {
        File dir = Fakes.tempDir();
        long[] now = {1_800_000_000_000L};
        java.util.function.LongSupplier was = TvRepository.clock;
        long wasFor = TvRepository.newForMs;
        TvRepository.clock = () -> now[0];
        try {
            int n = 200;
            Channel[] channels = new Channel[n];
            for (int i = 0; i < n; i++) channels[i] = Fakes.channel("c" + i, "C" + i, "http://s/" + i);
            update(dir, channels);
            TvRepository.Catalog last = null;
            for (int i = 0; i < n; i++) { // one more stream each hour
                now[0] += Util.HOUR_MS;
                channels[i] = Fakes.channel("c" + i, "C" + i, "http://s/" + i, "http://s/" + i + "b");
                last = update(dir, channels.clone());
            }
            TvRepository tv = new TvRepository();
            java.lang.reflect.Field data = TvRepository.class.getDeclaredField("data");
            data.setAccessible(true);
            data.set(tv, TvRepository.arrange(TvRepository.markAdded(last, dir)));
            List<Channel> later = last.all;
            // One marks by 50 hours and is held just before its marks go in place; meanwhile 150 hours is chosen.
            java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1), other = new java.util.concurrent.CountDownLatch(1);
            Thread a = new Thread(tv::markAgain);
            TvRepository.beforeMarked = () -> {
                if (Thread.currentThread() != a) return;
                held.countDown();
                try {
                    other.await(1, java.util.concurrent.TimeUnit.SECONDS); // the other one, if it can go meanwhile
                } catch (InterruptedException ignored) {
                    // on
                }
            };
            TvRepository.newForMs = 50 * Util.HOUR_MS;
            a.start();
            assertTrue(held.await(5, java.util.concurrent.TimeUnit.SECONDS));
            TvRepository.newForMs = 150 * Util.HOUR_MS;
            Thread b = new Thread(() -> {
                tv.markAgain();
                other.countDown();
            });
            b.start();
            a.join(5000);
            b.join(5000);
            TvRepository.beforeMarked = null;
            Set<String> marked = new HashSet<>(), expected = new HashSet<>();
            for (Channel ch : later) if (ch.added) marked.add(ch.id);
            // c<i> got its second stream i + 1 hours after the first list; the last update was n hours after it.
            for (int i = 0; i < n; i++) if (n - (i + 1) < 150) expected.add("c" + i);
            assertEquals("the channels marked", expected, marked);
            assertEquals(tv.data().addedIds, marked);
        } finally {
            TvRepository.clock = was;
            TvRepository.newForMs = wasFor;
            TvRepository.beforeMarked = null;
        }
    }

    /** The file of the version that kept only the last update's: what it held is new from when it was written. */
    @Test
    public void whatTheLastUpdateAddedBeforeThisVersionIsKeptDatedAsItsFile() throws IOException {
        File dir = Fakes.tempDir(), added = new File(dir, "added.bin");
        DataFile.write(added, 2, "", out -> {
            out.writeInt(1);
            DataFile.put(out, "a");
            out.writeInt(1);
            DataFile.put(out, "http://s/a2");
        });
        long written = 1_800_000_000_000L;
        assertTrue(added.setLastModified(written));
        long[] now = {written + 13 * DAY};
        java.util.function.LongSupplier clock = TvRepository.clock;
        long newFor = TvRepository.newForMs;
        TvRepository.clock = () -> now[0];
        TvRepository.newForMs = 14 * DAY;
        try {
            TvRepository.Catalog c = catalog(Fakes.channel("a", "A", "http://s/a", "http://s/a2"), Fakes.channel("b", "B", "http://s/b"));
            assertEquals(ids("http://s/a2"), TvRepository.markAdded(c, dir).addedStreams);
            now[0] += 2 * DAY;
            assertEquals("15 days after it was written", Collections.emptySet(), TvRepository.markAdded(c, dir).addedStreams);
        } finally {
            TvRepository.clock = clock;
            TvRepository.newForMs = newFor;
        }
    }

    private static String changes(List<Channel> before, List<Channel> now) {
        TvRepository.Changes c = TvRepository.Changes.between(before, now, TvRepository.addedIds(before, now));
        return c.added + " " + c.grown + " " + c.removed;
    }

    /**
     * The message once Refresh lists now is done: what was updated on its own row, then only what there is to tell.
     */
    @Test
    public void refreshingTheListsSaysWhatChanged() {
        assertEquals("Channel list updated\nNew channels: 12 · With new streams: 8 · Removed: 5",
                MainActivity.tvUpdated(new TvRepository.Changes(12, 8, 5), 900));
        assertEquals("Channel list updated\nRemoved: 5", MainActivity.tvUpdated(new TvRepository.Changes(0, 0, 5), 900));
        assertEquals("Channel list updated\nNothing new", MainActivity.tvUpdated(new TvRepository.Changes(0, 0, 0), 900));
        assertEquals("the first list of all", "Channel list updated\n900 channels", MainActivity.tvUpdated(null, 900));

        List<Group> before = Arrays.asList(stations("FR", 100), stations("DE", 50));
        assertEquals("Stations updated\n157 stations (+7)", MainActivity.radioUpdated(before, Arrays.asList(stations("FR", 90), stations("DE", 60), stations("IT", 7))));
        assertEquals("Stations updated\n100 stations (−50)", MainActivity.radioUpdated(before, Collections.singletonList(stations("FR", 100))));
        assertEquals("Stations updated\nNothing new · 150 stations", MainActivity.radioUpdated(before, before));
        assertEquals("as many, but France has 10 more and Germany 10 fewer: not nothing new", "Stations updated\n150 stations",
                MainActivity.radioUpdated(before, Arrays.asList(stations("FR", 110), stations("DE", 40))));
        List<Group> all = Arrays.asList(stations("FR", 100), stations("DE", 57), stations("ZZ", 3600));
        assertEquals("the row for those without a country is new, its stations aren't", "Stations updated\n3757 stations (+7)", MainActivity.radioUpdated(before, all));
        assertEquals("from then on it counts as any", "Stations updated\n3757 stations (+100)",
                MainActivity.radioUpdated(Arrays.asList(stations("FR", 100), stations("DE", 57), stations("ZZ", 3500)), all));
        assertEquals("Radio wasn't opened yet: nothing to compare with", "Stations updated\n150 stations", MainActivity.radioUpdated(Collections.emptyList(), before));
    }

    /** Refresh lists now refreshes TV and Radio, and tells of both at once, TV first, whichever is done first (owner, 2026-12-29). */
    @Test
    public void refreshTellsOfTvAndRadioTogether() {
        for (boolean radioFirst : new boolean[]{false, true}) {
            BothRefreshed both = new BothRefreshed();
            assertNull("told before the other was done", both.done(radioFirst, radioFirst ? "Radio\nNew" : "TV\nOld"));
            assertEquals("a row each", "TV · Old\nRadio · New", both.done(!radioFirst, radioFirst ? "TV\nOld" : "Radio\nNew"));
        }
    }

    private static Group stations(String country, int count) {
        return new Group(Group.COUNTRY, country, country, count);
    }

    // ------------------------------------------------------------------ Radio

    private static String station(String id, String country, String name) {
        return "{\"stationuuid\":\"" + id + "\",\"name\":\"" + name + "\",\"url\":\"http://r/" + id + "\",\"countrycode\":\"" + country + "\",\"tags\":\"jazz\"}";
    }

    private static String change(String id, String source, String at) {
        return change(id, source).replace("}", ",\"lastchangetime_iso8601\":\"" + at + "\"}");
    }

    private static String change(String id, String source) {
        return "{\"stationuuid\":\"" + id + "\",\"source\":\"" + source + "\"}";
    }

    @Test
    public void stationsTheDirectorysLogCallsNewAreTheOnesListed() throws Exception {
        bodies.put("/json/stations/changed", "[" + String.join(",", change("n1", "new"), change("e1", "stream-header-x,tag-replace"),
                change("n2", "url-normalize,new"), change("broken", "new"), change("n1", "favicon-check"), change("e2", "static-db-new")) + "]");
        stations.addAll(Arrays.asList(station("e1", "DE", "Edited"), station("n1", "FR", "Nouvelle"), station("e2", "DE", "Corrected"),
                station("n2", "DE", "Neu"), station("old", "FR", "Old")));
        File dir = Fakes.tempDir();
        RadioRepository radio = new RadioRepository(dir, base);
        radio.setMaxAge(3 * 24 * 60 * 60_000L);
        assertNull("not there before it is asked for", radio.addedNow());
        List<Channel> got = radio.added();
        assertEquals(Arrays.asList("Nouvelle", "Neu"), Fakes.names(got));
        for (Channel c : got) assertTrue(c.name, c.added);
        assertSame(got, radio.addedNow());
        assertTrue("at first, the log of as long ago as stations are marked new, a week by default: " + asked.get(0), asked.get(0).contains("&fallbackseconds=604800&"));
        assertTrue("only stations that work: " + asked.get(1), asked.get(1).contains("hidebroken=true"));
        assertEquals("one page holds every change", 2, asked.size());

        radio.added();
        RadioRepository restarted = new RadioRepository(dir, base);
        restarted.setMaxAge(3 * 24 * 60 * 60_000L);
        List<Channel> kept = restarted.added();
        assertEquals("nothing downloaded again while nothing is due", 2, asked.size());
        assertEquals(Fakes.names(got), Fakes.names(kept));
        for (Channel c : kept) assertTrue("from disk: " + c.name, c.added);
    }

    /**
     * New stations are kept through the refreshes after the one that found them, and shown for the days chosen, as
     * the directory dates them; also after a restart (owner, 2026-12-20).
     */
    @Test
    public void newStationsStayNewForTheDaysChosenThroughLaterRefreshes() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + "]");
        stations.addAll(Arrays.asList(station("n1", "FR", "Nouvelle"), station("n2", "DE", "Neu")));
        File dir = Fakes.tempDir();
        long[] now = {java.time.Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()};
        RadioRepository radio = new RadioRepository(dir, base);
        radio.clock = () -> now[0];
        radio.setMaxAge(DAY);
        radio.setNewFor(14 * DAY);
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        assertTrue("at first, as far back as they are new: " + asked, asked.get(0).contains("&fallbackseconds=" + 14 * DAY / 1000 + "&"));

        // Ten days on, the log since then has Neu: Nouvelle stays.
        now[0] += 10 * DAY;
        bodies.put("/json/stations/changed", "[" + change("n2", "new", "2026-12-11T09:00:00Z") + "]");
        assertTrue("due again", radio.addedDue());
        asked.clear();
        assertEquals(ids("Nouvelle", "Neu"), new HashSet<>(Fakes.names(radio.added())));
        assertTrue("since it was last asked, not only an interval: " + asked, asked.get(0).contains("&fallbackseconds=" + 10 * DAY / 1000 + "&"));
        for (Channel c : radio.addedNow()) assertTrue(c.name, c.added);

        // Five days more: Nouvelle is 15 days old, and only dated now. For 30 days, it is asked for by its id.
        now[0] += 5 * DAY;
        bodies.put("/json/stations/changed", "[]");
        assertEquals(Collections.singletonList("Neu"), Fakes.names(radio.added()));
        List<Channel> same = radio.addedNow();
        assertSame("nothing changed, the same list", same, radio.added());
        now[0] += Util.HOUR_MS; // worked out again, as each hour: the same stations, the same list (not counted again)
        assertSame("an hour on", same, radio.addedNow());
        radio.setNewFor(30 * DAY);
        assertTrue("another Mark as new for", radio.addedDue());
        asked.clear();
        assertEquals("for 30 days, both", ids("Nouvelle", "Neu"), new HashSet<>(Fakes.names(radio.added())));
        assertEquals("by its id alone: " + asked, Collections.singletonList("/json/stations/byuuid?uuids=n1"), asked);
        assertFalse(radio.addedDue());

        // Started again, before it is due: both, from disk, nothing asked.
        asked.clear();
        RadioRepository restarted = new RadioRepository(dir, base);
        restarted.clock = () -> now[0];
        restarted.setMaxAge(DAY);
        restarted.setNewFor(30 * DAY);
        assertNull("not there before it is read", restarted.addedNow());
        assertEquals(ids("Nouvelle", "Neu"), new HashSet<>(Fakes.names(restarted.added())));
        assertEquals("nothing asked again while nothing is due", Collections.emptyList(), asked);

        // The log can't be had: those kept are still there.
        now[0] += DAY;
        bodies.remove("/json/stations/changed");
        assertEquals(ids("Nouvelle", "Neu"), new HashSet<>(Fakes.names(restarted.added())));
    }

    /** Not a full log but no answer: each server is asked once, not again for an interval's. */
    @Test
    public void aLogThatCantBeHadIsAskedForOnce() {
        RadioRepository radio = new RadioRepository(null, base + "/down");
        radio.setMaxAge(DAY);
        assertThrows(IOException.class, radio::added);
        assertEquals(asked.toString(), 1, asked.stream().filter(p -> p.startsWith("/down/json/stations/changed")).count());
    }

    /**
     * Stations the log calls new that don't work now are dated too, and the stations asked for by their ids are only
     * those that work, as the log's are.
     */
    @Test
    public void newStationsThatDontWorkArentListedButAreDated() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + ","
                + change("off", "new", "2026-11-20T10:00:00Z") + "]");
        String off = station("off", "FR", "Off").replace("}", ",\"lastcheckok\":0}");
        stations.addAll(Arrays.asList(station("n1", "FR", "Nouvelle"), off));
        long now = java.time.Instant.parse("2026-12-01T12:00:00Z").toEpochMilli();
        RadioRepository radio = new RadioRepository(Fakes.tempDir(), base);
        radio.clock = () -> now;
        radio.setMaxAge(DAY);
        radio.setNewFor(30 * DAY);
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        radio.setNewFor(7 * DAY);
        radio.added();
        stations.set(1, station("off", "FR", "Off")); // working again
        radio.setNewFor(30 * DAY);
        asked.clear();
        assertEquals("dated, so asked for by its id", ids("Nouvelle", "Off"), new HashSet<>(Fakes.names(radio.added())));
        assertEquals(Collections.singletonList("/json/stations/byuuid?uuids=off"), asked);

        // Asked for by its id while it doesn't work: not listed, and not asked for again.
        stations.set(1, off);
        RadioRepository other = new RadioRepository(Fakes.tempDir(), base);
        other.clock = () -> now;
        other.setMaxAge(DAY);
        other.setNewFor(30 * DAY); // dated, not listed
        other.added();
        other.setNewFor(7 * DAY);
        other.added();
        other.setNewFor(30 * DAY);
        asked.clear();
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(other.added()));
        assertEquals(Collections.singletonList("/json/stations/byuuid?uuids=off"), asked);
        asked.clear();
        other.setNewFor(60 * DAY);
        other.added();
        assertEquals("not asked for again", Collections.emptyList(), asked);
    }

    /** Refresh, then a restart before the log is asked: it is asked from the last time, not only for the days chosen. */
    @Test
    public void afterRefreshAndARestartTheLogIsAskedFromTheLastTime() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + "]");
        stations.add(station("n1", "FR", "Nouvelle"));
        File dir = Fakes.tempDir();
        long[] now = {java.time.Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()};
        RadioRepository radio = new RadioRepository(dir, base);
        radio.clock = () -> now[0];
        radio.setMaxAge(DAY);
        radio.added();
        now[0] += 20 * DAY;
        radio.makeDue();
        RadioRepository restarted = new RadioRepository(dir, base);
        restarted.clock = () -> now[0];
        restarted.setMaxAge(DAY);
        asked.clear();
        restarted.added();
        assertTrue("20 days back, not only the days chosen: " + asked, asked.get(0).contains("&fallbackseconds=" + 20 * DAY / 1000 + "&"));
    }

    /** A file of new stations that can't be read is written anew, even when the log has nothing new. */
    @Test
    public void aDamagedFileOfNewStationsIsWrittenAnew() throws Exception {
        bodies.put("/json/stations/changed", "[]");
        File dir = Fakes.tempDir();
        java.nio.file.Files.write(new File(dir, "new-stations.bin").toPath(), new byte[]{1, 2, 3});
        RadioRepository radio = new RadioRepository(dir, base);
        radio.setMaxAge(DAY);
        radio.added();
        RadioRepository restarted = new RadioRepository(dir, base);
        restarted.setMaxAge(DAY);
        asked.clear();
        restarted.added();
        assertEquals("read, not asked again", Collections.emptyList(), asked);
    }

    /** Refresh while the log is being asked: asked again at the next list. */
    @Test
    public void refreshWhileTheLogIsAskedAsksAgain() throws Exception {
        bodies.put("/json/stations/changed", "[]");
        RadioRepository radio = new RadioRepository(Fakes.tempDir(), base);
        radio.setMaxAge(DAY);
        hold = new java.util.concurrent.CountDownLatch(1);
        Thread t = new Thread(() -> {
            try {
                radio.added();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        t.start();
        long until = System.currentTimeMillis() + 5000;
        while (asked.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(10);
        radio.makeDue();
        hold.countDown();
        t.join(5000);
        assertTrue("asked again", radio.addedDue());
    }

    /** A station stops being new on time, and is no longer listed nor marked, without a refresh. */
    @Test
    public void aStationStopsBeingNewOnTime() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new", "2026-12-01T10:00:00Z") + "]");
        stations.add(station("n1", "FR", "Nouvelle"));
        long at = java.time.Instant.parse("2026-12-01T10:00:00Z").toEpochMilli();
        long[] now = {at + 2 * Util.HOUR_MS};
        RadioRepository radio = new RadioRepository(Fakes.tempDir(), base);
        radio.clock = () -> now[0];
        radio.setMaxAge(400 * DAY); // nothing due meanwhile
        radio.setNewFor(14 * DAY);
        List<Channel> l = radio.added();
        assertEquals(1, l.size());
        assertEquals("14 days after it was added", at + 14 * DAY, radio.newUntil());
        assertFalse("nothing to do yet", radio.markAgain());
        now[0] = at + 14 * DAY;
        assertTrue(radio.markAgain());
        assertEquals(Collections.emptyList(), radio.addedNow());
        assertFalse("no longer marked", l.get(0).added);
        assertEquals(Long.MAX_VALUE, radio.newUntil());
    }

    /** A log since the last time with more changes than can be read at once: an interval's is asked for instead. */
    @Test
    public void aLogTooLongSinceTheLastTimeIsAskedForAnIntervalBack() throws Exception {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_CHANGES; i++) many.add(change("h" + i, "pull"));
        String full = "[" + String.join(",", many) + "]", one = "[" + change("n1", "new") + "]";
        stations.add(station("n1", "FR", "Nouvelle"));
        server.close();
        server = TestServer.start(r -> {
            asked.add(r.path);
            return TestServer.reply(200, "Content-Type: application/json\r\n", r.path.startsWith("/json/stations/changed")
                    ? r.path.contains("&fallbackseconds=" + DAY / 1000 + "&") ? one : full
                    : "[" + stations.get(0) + "]");
        });
        RadioRepository radio = new RadioRepository(null, "http://127.0.0.1:" + server.getLocalPort());
        radio.setMaxAge(DAY);
        radio.setNewFor(14 * DAY);
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        assertTrue("14 days, then a day: " + asked, asked.get(0).contains("&fallbackseconds=" + 14 * DAY / 1000 + "&")
                && asked.get(1).contains("&fallbackseconds=" + DAY / 1000 + "&"));
    }

    /** Refresh lists every 30 days: when a month has too many changes, a week's are asked for, not the month's again. */
    @Test
    public void aMonthsLogThatIsTooLongIsAskedForAWeekBack() throws Exception {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_CHANGES; i++) many.add(change("h" + i, "pull"));
        String full = "[" + String.join(",", many) + "]", one = "[" + change("n1", "new") + "]";
        stations.add(station("n1", "FR", "Nouvelle"));
        server.close();
        server = TestServer.start(r -> {
            asked.add(r.path);
            return TestServer.reply(200, "Content-Type: application/json\r\n", r.path.startsWith("/json/stations/changed")
                    ? r.path.contains("&fallbackseconds=604800&") ? one : full : "[" + stations.get(0) + "]");
        });
        RadioRepository radio = new RadioRepository(null, "http://127.0.0.1:" + server.getLocalPort());
        radio.setMaxAge(30 * DAY);
        radio.setNewFor(14 * DAY);
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        assertTrue("30 days first: " + asked, asked.get(0).contains("&fallbackseconds=2592000&"));
    }

    /** A change as the directory's log has it: with its own id, by which the log is read on from it. */
    private static String change(int n, String station, String source, String at) {
        return numbered(n, change(station, source, at));
    }

    private static String numbered(int n, String change) {
        return change.replace("{", "{\"changeuuid\":\"c" + n + "\",");
    }

    /**
     * As the directory answers for its log of {@code total} changes, {@link RadioRepository#MAX_CHANGES} at a time:
     * from its start when asked from a change it doesn't know, else from the one after. The changes have their
     * number in the log as their id ("c0", "c1"…).
     */
    private static String logPage(String path, int total, java.util.function.IntFunction<String> change) {
        String from = path.replaceFirst(".*lastchangeuuid=([^&]*)&.*", "$1");
        int start = from.matches("c\\d+") ? Integer.parseInt(from.substring(1)) + 1 : 0;
        List<String> page = new ArrayList<>();
        for (int i = start; i < start + RadioRepository.MAX_CHANGES && i < total; i++) page.add(change.apply(i));
        return "[" + String.join(",", page) + "]";
    }

    /**
     * Serves a log of {@code total} changes dated in December 2026, as {@link #logPage} does. The stations it calls new are
     * {@code added}, by the number of their change.
     */
    private RadioRepository busyDirectory(int total, List<Integer> added) throws IOException {
        server.close();
        server = TestServer.start(r -> {
            asked.add(r.path);
            if (!r.path.startsWith("/json/stations/changed")) return TestServer.reply(200, "Content-Type: application/json\r\n", "[" + String.join(",", stations) + "]");
            return TestServer.reply(200, "Content-Type: application/json\r\n", logPage(r.path, total,
                    i -> change(i, "s" + i, added.contains(i) ? "new" : "tag-replace", String.format("2026-12-%02dT12:00:00Z", 14 + i % 7))));
        });
        RadioRepository radio = new RadioRepository(null, "http://127.0.0.1:" + server.getLocalPort());
        radio.clock = () -> java.time.Instant.parse("2026-12-20T20:00:00Z").toEpochMilli();
        radio.setMaxAge(7 * DAY); // as long as stations are new for, the settings a TV starts with: no shorter log to fall back on
        radio.setNewFor(7 * DAY);
        return radio;
    }

    private List<String> logsAskedFrom() {
        return logsAskedFrom("");
    }

    private List<String> logsAskedFrom(String server) {
        List<String> from = new ArrayList<>();
        for (String path : asked) {
            if (path.startsWith(server + "/json/stations/changed")) from.add(path.replaceFirst(".*lastchangeuuid=([^&]*)&.*", "$1"));
        }
        return from;
    }

    /**
     * A week with more changes than the directory gives at once (found 2026-12-26: 26,000 in the week, and a TV asking
     * for the first time, with the settings it starts with, had no new stations at all, only "Couldn't load this
     * list"): the log is read on from where each reading ended, and the new stations of every part are found.
     */
    @Test
    public void aBusyWeeksLogIsReadOnFromWhereItEnded() throws Exception {
        int max = RadioRepository.MAX_CHANGES, total = 2 * max + 3;
        stations.addAll(Arrays.asList(station("s5", "FR", "In the first part"), station("s" + (max + 7), "DE", "In the second"),
                station("s" + (2 * max + 2), "NZ", "In the last")));
        RadioRepository radio = busyDirectory(total, Arrays.asList(5, max + 7, 2 * max + 2));
        List<String> names = Fakes.names(radio.added());
        Collections.sort(names);
        assertEquals(Arrays.asList("In the first part", "In the last", "In the second"), names);
        List<String> from = logsAskedFrom();
        assertEquals("three readings: " + from, 3, from.size());
        assertFalse("the first from a change the directory can't know, so by the seconds: " + from, from.get(0).matches("c\\d+"));
        assertEquals("then on from the last change of each reading", Arrays.asList("c" + (max - 1), "c" + (2 * max - 1)), from.subList(1, 3));
    }

    /** A log that has no end is given up after so many readings, like a directory that can't be reached. */
    @Test
    public void aLogWithoutEndIsReadOnlySoManyTimes() throws Exception {
        RadioRepository radio = busyDirectory(Integer.MAX_VALUE, Collections.emptyList());
        try {
            radio.added();
            fail("an endless log was taken for what is new");
        } catch (IOException expected) {
            // no new stations to be had
        }
        assertEquals("fifty readings, no more", 50, logsAskedFrom().size());
    }

    /**
     * Each reading asks for few changes, so that it takes little memory while something plays (10,000 at once were tens
     * of MB, found 2026-12-26), and still a log of 99,000 is read to its end.
     */
    @Test
    public void aLongLogIsReadToItsEndInSmallParts() throws Exception {
        stations.add(station("s98999", "NZ", "The last change"));
        RadioRepository radio = busyDirectory(99_000, Collections.singletonList(98_999));
        assertEquals(Collections.singletonList("The last change"), Fakes.names(radio.added()));
        for (String path : asked) {
            if (!path.startsWith("/json/stations/changed")) continue;
            int limit = Integer.parseInt(path.replaceFirst(".*&limit=(\\d+).*", "$1"));
            assertTrue("changes asked for at once: " + limit, limit <= 2_500);
        }
    }

    /**
     * Two servers: "/first" has a log of {@code total} changes, all made in January and copied late but for those
     * {@code recent} says (by their number), and s0 new; "/other" has one new station, n1.
     */
    private RadioRepository copiedLate(int total, java.util.function.IntPredicate recent) throws IOException {
        stations.addAll(Arrays.asList(station("s0", "DE", "In the first's log"), station("n1", "FR", "In the other's")));
        return twoServers(path -> path.startsWith("/other/") ? "[" + change("n1", "new", "2026-12-20T10:00:00Z") + "]"
                : logPage(path, total, i -> change(i, "s" + i, i == 0 ? "new" : "pull", recent.test(i) ? "2026-12-19T12:00:00Z" : "2026-01-14T22:54:03Z")),
                7 * DAY, 7 * DAY);
    }

    /**
     * A server that copied its history anew after a first reading's worth of this week's own changes: found out once
     * 10,000 were read, not after all that can be, and the other server's log is read from its own start.
     */
    @Test
    public void aHistoryCopiedAfterTheFirstReadingIsPassedOverToo() throws Exception {
        RadioRepository radio = copiedLate(200_000, i -> i < RadioRepository.MAX_CHANGES);
        assertEquals(Collections.singletonList("In the other's"), Fakes.names(radio.added()));
        assertEquals("10,000 of its changes, no more", 10_000 / RadioRepository.MAX_CHANGES, logsAsked("/first"));
        assertEquals(1, logsAsked("/other"));
        assertFalse("where the first server's reading ended was asked of the other: " + logsAskedFrom("/other"),
                logsAskedFrom("/other").get(0).matches("c\\d+"));
    }

    /** Late copies that fill most of a first reading don't make a server's log a history copied anew: it is read on. */
    @Test
    public void lateCopiesInTheFirstReadingDontCondemnAServer() throws Exception {
        RadioRepository radio = copiedLate(2 * RadioRepository.MAX_CHANGES + 3, i -> i == 0 || i > RadioRepository.MAX_CHANGES);
        assertEquals(Collections.singletonList("In the first's log"), Fakes.names(radio.added()));
        assertEquals("the other server wasn't asked", 0, logsAsked("/other"));
    }

    /** How many pages of stations were asked for. */
    private int pagesAsked() {
        return (int) asked.stream().filter(p -> p.startsWith("/json/stations/search")).count();
    }

    /** New stations past the first page are found too, and no page is asked for once all of them have been. */
    @Test
    public void newStationsAreLookedForOnlyAsFarAsThereAreChanges() throws Exception {
        for (int i = 0; i < 2 * RadioRepository.PAGE + 1; i++) {
            boolean isNew = i == 0 || i == RadioRepository.PAGE + 5;
            log.add(change("s" + i, isNew ? "new" : "tag-replace")); // read in parts
            stations.add(station("s" + i, "FR", "S" + i));
        }
        for (int i = 0; i < 3 * RadioRepository.PAGE; i++) stations.add(station("o" + i, "FR", "O" + i));
        assertEquals(Arrays.asList("S0", "S" + (RadioRepository.PAGE + 5)), Fakes.names(new RadioRepository(null, base).added()));
        assertEquals("two pages", 2, pagesAsked());

        // One that is nowhere (it is broken, so left out): as many pages as there can be changed stations, no more.
        asked.clear();
        log.add(change("broken", "new"));
        assertEquals(2, new RadioRepository(null, base).added().size());
        assertEquals("three pages of the six there are", 3, pagesAsked());

        // A log that names the same few stations over and over: pages for as many stations as it names, not for as
        // many changes as it has (a busy week, 2026-12-26: 26,000 changes would have been 13 pages for one broken station).
        asked.clear();
        log.clear();
        for (int i = 0; i < 3 * RadioRepository.PAGE; i++) log.add(change("s" + i % 2, "tag-replace"));
        log.add(change("broken", "new"));
        assertEquals(Collections.emptyList(), new RadioRepository(null, base).added());
        assertEquals("one page: three stations are named", 1, pagesAsked());

        // Nothing new: no page at all.
        asked.clear();
        log.clear();
        log.add(change("s1", "auto"));
        assertEquals(Collections.emptyList(), new RadioRepository(null, base).added());
        assertEquals("only the log", 1, asked.size());
    }

    /** One of the directory's servers had copied years of changes as of now, none of them "new": no new stations at all. */
    @Test
    public void aServerThatCopiedItsWholeHistoryIsPassedOver() throws Exception {
        List<String> history = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_CHANGES; i++) history.add(change("h" + i, "pull"));
        bodies.put("/copied/json/stations/changed", "[" + String.join(",", history) + "]");
        bodies.put("/json/stations/changed", "[" + change("n1", "new") + "]");
        stations.add(station("n1", "FR", "Nouvelle"));
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(new RadioRepository(null, base + "/copied", base).added()));
        try {
            new RadioRepository(null, base + "/copied").added();
            fail("such a history was taken for what is new");
        } catch (IOException expected) {
            // like a directory that can't be reached
        }
    }

    /**
     * Two servers: "/first", asked first, and "/other". Each one's log of changes is its answer for how far back it is
     * asked (in seconds); any other window gets {@code full}. Pages of stations are {@link #stations}'.
     */
    private RadioRepository twoServers(Map<String, String> firstLogs, Map<String, String> otherLogs, String full) throws IOException {
        return twoServers(firstLogs, otherLogs, path -> full);
    }

    /** @param full the answer for any other window, by what was asked (its path) */
    private RadioRepository twoServers(Map<String, String> firstLogs, Map<String, String> otherLogs,
                                       java.util.function.Function<String, String> full) throws IOException {
        return twoServers(path -> {
            String seconds = path.replaceFirst(".*&fallbackseconds=(\\d+)&.*", "$1");
            String body = (path.startsWith("/first/") ? firstLogs : otherLogs).get(seconds);
            return body != null ? body : full.apply(path);
        }, DAY, 14 * DAY);
    }

    /**
     * Two servers, "/first", asked first, and "/other", on 20 December 2026: a log of changes is {@code log}'s answer
     * for what was asked (its path), pages of stations are {@link #stations}'.
     *
     * @param maxAge how often the lists are refreshed, which is how far back the log is asked when 14 days are too many
     * @param newFor how long a station is new
     */
    private RadioRepository twoServers(java.util.function.Function<String, String> log, long maxAge, long newFor) throws IOException {
        server.close();
        server = TestServer.start(r -> {
            asked.add(r.path);
            String body = r.path.contains("/json/stations/changed") ? log.apply(r.path) : "[" + String.join(",", stations) + "]";
            return TestServer.reply(200, "Content-Type: application/json\r\n", body);
        });
        String at = "http://127.0.0.1:" + server.getLocalPort();
        RadioRepository radio = new RadioRepository(null, at + "/first", at + "/other");
        radio.clock = () -> java.time.Instant.parse("2026-12-20T20:00:00Z").toEpochMilli();
        radio.setMaxAge(maxAge);
        radio.setNewFor(newFor);
        return radio;
    }

    private int logsAsked(String server) {
        return logsAskedFrom(server).size();
    }

    /**
     * A log of the last 14 days with more changes than are ever read, dated within those days (and a few old ones
     * copied late): every server's would be as long, so none other is asked for it; the last day's comes next.
     */
    @Test
    public void aLogFullOfItsOwnWindowsChangesIsntAskedOfTheOtherServers() throws Exception {
        // 1 in 100 made in January and copied late; the rest made over the last 14 days.
        java.util.function.IntFunction<String> busy = i -> change(i, "b" + i, "tag-replace",
                i % 100 == 0 ? "2026-01-14T22:54:03Z" : String.format("2026-12-%02dT12:00:00Z", 7 + i % 13));
        stations.add(station("n1", "FR", "Nouvelle"));
        String lastDay = String.valueOf(DAY / 1000), oneNew = "[" + change("n1", "new", "2026-12-20T10:00:00Z") + "]";
        RadioRepository radio = twoServers(Collections.singletonMap(lastDay, oneNew), Collections.singletonMap(lastDay, oneNew),
                path -> logPage(path, Integer.MAX_VALUE, busy));
        assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        assertEquals("14 days as far as it is read, then a day, from the first server", RadioRepository.MAX_CHANGE_READS + 1, logsAsked("/first"));
        assertEquals("the other server's megabytes weren't downloaded", 0, logsAsked("/other"));
    }

    /**
     * A server whose full log can't be read on (its changes have no ids to go on from) says nothing of what came
     * after: another server is asked, rather than taking it that there is too much to read anywhere (found by the
     * review of this change).
     */
    @Test
    public void aServerWhoseLogCantBeReadOnIsPassedOver() throws Exception {
        List<String> full = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_CHANGES; i++) full.add(change("b" + i, "tag-replace", String.format("2026-12-%02dT12:00:00Z", 7 + i % 13)));
        stations.add(station("n1", "FR", "Nouvelle"));
        String fourteenDays = String.valueOf(14 * DAY / 1000);
        RadioRepository radio = twoServers(Collections.emptyMap(),
                Collections.singletonMap(fourteenDays, "[" + change("n1", "new", "2026-12-10T10:00:00Z") + "]"),
                "[" + String.join(",", full) + "]");
        assertEquals("added 10 days ago: only in the 14 days' log", Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        assertEquals(1, logsAsked("/first"));
        assertEquals(1, logsAsked("/other"));
    }

    /** A server whose full log is a history copied anew, dated months before the window (as on 2026-12-20): another is asked. */
    @Test
    public void aServerThatCopiedItsDatedHistoryIsPassedOver() throws Exception {
        List<String> history = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_CHANGES; i++) history.add(change("h" + i, "pull", "2026-01-14T22:54:03Z"));
        stations.add(station("n1", "FR", "Nouvelle"));
        String fourteenDays = String.valueOf(14 * DAY / 1000);
        RadioRepository radio = twoServers(Collections.emptyMap(),
                Collections.singletonMap(fourteenDays, "[" + change("n1", "new", "2026-12-10T10:00:00Z") + "]"),
                "[" + String.join(",", history) + "]");
        assertEquals("added 10 days ago: only in the 14 days' log", Collections.singletonList("Nouvelle"), Fakes.names(radio.added()));
        assertEquals(1, logsAsked("/first"));
        assertEquals(1, logsAsked("/other"));
    }

    /** When no server could say what is new, its log (megabytes) isn't downloaded again at every list for an hour. */
    @Test
    public void aLogNoServerCouldTellIsntAskedForAgainAtOnce() {
        List<String> history = new ArrayList<>();
        for (int i = 0; i < RadioRepository.MAX_CHANGES; i++) history.add(change("h" + i, "pull"));
        bodies.put("/copied/json/stations/changed", "[" + String.join(",", history) + "]");
        RadioRepository radio = new RadioRepository(null, base + "/copied");
        long[] now = {1_000_000_000L};
        radio.clock = () -> now[0];
        java.util.function.IntSupplier logs = () -> (int) asked.stream().filter(p -> p.startsWith("/copied/json/stations/changed")).count();
        for (int i = 0; i < 3; i++) {
            try {
                radio.added();
                fail("a full log was taken for what is new");
            } catch (IOException expected) {
                // no new stations to be had
            }
        }
        // Once: as far back as stations are marked new, then, that being too long, an interval back.
        assertEquals("asked once", 2, logs.getAsInt());
        assertTrue("held back, for what would ask at every hop", radio.addedHeldBack());
        now[0] += RadioRepository.ADDED_RETRY_MS;
        assertFalse("an hour later, asked again", radio.addedHeldBack());
        assertThrows(IOException.class, radio::added);
        assertEquals("an hour later, again", 4, logs.getAsInt());
        radio.makeDue(); // Refresh lists now
        assertFalse("Refresh asks at once", radio.addedHeldBack());
        assertThrows(IOException.class, radio::added);
        assertEquals("and when asked to", 6, logs.getAsInt());
    }

    /** Changes made long ago and copied late are in the log of this week too. */
    @Test
    public void aStationAddedLongAgoIsntNewBecauseItsChangeWasCopiedLate() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("old", "new", "2026-01-14T22:54:03Z") + "," + change("n1", "new", "2026-12-14T08:00:00Z")
                + "," + change("n2", "new", "2026-12-20T19:32:09Z") + "]");
        stations.addAll(Arrays.asList(station("old", "FR", "Ancienne"), station("n1", "FR", "Nouvelle"), station("n2", "DE", "Neu")));
        RadioRepository radio = new RadioRepository(null, base);
        radio.clock = () -> java.time.Instant.parse("2026-12-20T20:00:00Z").toEpochMilli(); // just after the newest: not the real clock
        radio.setMaxAge(7 * 24 * 60 * 60_000L);
        assertEquals(Arrays.asList("Nouvelle", "Neu"), Fakes.names(radio.added()));
    }

    /** The list on screen and the globe's counts ask for them at the same moment: both got all of it from the directory. */
    @Test
    public void askedForTwiceAtOnceTheyAreDownloadedOnce() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new") + "]");
        stations.add(station("n1", "FR", "Nouvelle"));
        hold = new java.util.concurrent.CountDownLatch(1);
        RadioRepository radio = new RadioRepository(null, base);
        java.util.concurrent.ExecutorService two = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.CountDownLatch both = new java.util.concurrent.CountDownLatch(2);
            java.util.concurrent.Callable<List<Channel>> ask = () -> {
                both.countDown();
                return radio.added();
            };
            java.util.concurrent.Future<List<Channel>> one = two.submit(ask), other = two.submit(ask);
            assertTrue(both.await(10, java.util.concurrent.TimeUnit.SECONDS));
            hold.countDown(); // no answer came before both had asked
            assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(one.get(10, java.util.concurrent.TimeUnit.SECONDS)));
            assertEquals(Collections.singletonList("Nouvelle"), Fakes.names(other.get(10, java.util.concurrent.TimeUnit.SECONDS)));
            assertEquals("the log once and the stations once: " + asked, 2, asked.size());
        } finally {
            hold.countDown();
            two.shutdownNow();
        }
    }

    @Test
    public void theOtherFiltersNarrowTheNewStations() throws Exception {
        bodies.put("/json/stations/changed", "[" + change("n1", "new") + "," + change("n2", "new") + "," + change("n3", "new") + "]");
        stations.addAll(Arrays.asList(station("n1", "FR", "Café Paris"), station("n2", "DE", "Cafe Berlin"), station("n3", "FR", "Nice")));
        RadioRepository radio = new RadioRepository(null, base);
        assertEquals(Arrays.asList("Café Paris", "Cafe Berlin", "Nice"), load(radio, null, null, ""));
        assertEquals(Arrays.asList("Café Paris", "Nice"), load(radio, "FR", null, ""));
        assertEquals(Arrays.asList("Café Paris", "Cafe Berlin"), load(radio, null, null, "cafe"));
        assertEquals(Collections.singletonList("Café Paris"), load(radio, "FR", "jazz", "cafe"));
        assertEquals(Collections.emptyList(), load(radio, "FR", "news", ""));
        assertEquals("one list for them all", 2, asked.size());
    }

    private static List<String> load(RadioRepository radio, String country, String genre, String search) throws IOException {
        List<Channel> got = new ArrayList<>();
        new RadioBrowse.Query(country, genre, search, "any", false, true).load(radio, got::addAll);
        return Fakes.names(got);
    }

    /** The clock was a year ahead for two updates of the lists: all marks were too old by it and gone for good. */
    @Test
    public void aClockFarAheadDoesntDeleteTheMarks() {
        long now = 1_800_000_000_000L, ahead = now + 365 * DAY;
        NewMarks marks = new NewMarks();
        for (int d = 0; d < 80; d += 10) marks.add("before " + d, now - d * DAY);
        assertFalse(marks.prune(ahead));
        marks.add("while ahead", ahead);
        assertFalse(marks.prune(ahead + DAY));
        assertEquals("those of the last week, once the clock is right", Collections.singletonList("before 0"), marks.within(now, 7 * DAY));
        assertEquals("all eight", 8, marks.within(now, NewMarks.KEPT_MS).size());
        // It was no wrong clock, after all: once what came after is too old itself, everything before it goes.
        for (int d = 10; d <= 100; d += 10) marks.add("after " + d, ahead + d * DAY);
        assertTrue(marks.prune(ahead + 100 * DAY));
        assertEquals("from 20 days after it on", 9, marks.size());
        assertEquals(0, marks.at("before 0"));
    }

    /** What has no country has no place on the globe: alone it lights nothing there, so all countries stay lit. */
    @Test
    public void whatHasNoCountryIsntOnTheGlobe() {
        java.util.Set<String> countries = new java.util.HashSet<>();
        assertFalse(MainActivity.anyOnTheGlobe(countries));
        countries.add("ZZ");
        assertFalse("alone", MainActivity.anyOnTheGlobe(countries));
        countries.add("FR");
        assertTrue(MainActivity.anyOnTheGlobe(countries));
        countries.remove("ZZ");
        assertTrue(MainActivity.anyOnTheGlobe(countries));
    }
}
