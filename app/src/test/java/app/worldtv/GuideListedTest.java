package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The Guide reads and keeps programs only for the channels WorldTV lists (2026-12-21 audit): about a quarter of the
 * channels with a guide have no stream, and their programs were kept in memory and on disk all the same. A channel
 * that comes into the lists later still gets its programs: what was read without it is read again.
 */
public class GuideListedTest {
    private static final long HOUR = 3_600_000L;
    // Not https: a download fails at once, so only what is on disk can be shown.
    private static final String SHARED = "http://example.org/shared.xml", OTHER = "http://example.org/other.xml";
    private static final Guide.Ref ALPHA = new Guide.Ref("", SHARED, "A1"), BRAVO = new Guide.Ref("", SHARED, "B1"),
            CHARLIE = new Guide.Ref("", OTHER, "C1");

    private final long now = System.currentTimeMillis();
    private final Channel alpha = Fakes.channel("Alpha.us", "Alpha", "https://tv.example/a"),
            bravo = Fakes.channel("Bravo.us", "Bravo", "https://tv.example/b"),
            charlie = Fakes.channel("Charlie.us", "Charlie", "https://tv.example/c");
    private File dir;
    private Guide g;

    @Before
    public void anIndexOfThreeChannelsInTwoFiles() throws Exception {
        dir = Fakes.tempDir();
        Files.write(new File(dir, "guides.txt").toPath(), ("Alpha.us\t\t" + SHARED + "\tA1\n" + "Bravo.us\t\t" + SHARED + "\tB1\n"
                + "Charlie.us\t\t" + OTHER + "\tC1\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        g = new Guide(dir);
        g.loadIndex("http://127.0.0.1:9/guides.json", true); // the one on disk
        assertTrue(g.hasIndex());
    }

    @After
    public void close() {
        g.shutdown();
    }

    private Guide.Program[] show(String title) {
        return new Guide.Program[]{new Guide.Program(now - HOUR, now + 2 * HOUR, title)};
    }

    /** On disk as downloaded an hour ago for these ids, with a program for each. */
    private void kept(String file, String... ids) throws IOException {
        Map<String, Guide.Program[]> s = new HashMap<>();
        for (String id : ids) s.put(id, show("On " + id));
        Guide.writeSchedule(s, g.cacheFile(file), file, g.aheadMs(), new HashSet<>(Arrays.asList(ids)));
        assertTrue(g.cacheFile(file).setLastModified(now - HOUR));
    }

    private void load(String file) throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        g.requestFile(file, done::countDown);
        assertTrue("never loaded", done.await(10, TimeUnit.SECONDS));
    }

    /** Waits until the guide's own thread has done what it was given. */
    private void settle() throws Exception {
        java.lang.reflect.Field f = Guide.class.getDeclaredField("work");
        f.setAccessible(true);
        ((java.util.concurrent.ExecutorService) f.get(g)).submit(() -> { }).get(10, TimeUnit.SECONDS);
    }

    private static Set<String> set(String... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    @Test
    public void aFileIsReadForTheChannelsOfTheListsAlone() {
        Guide.Index i = Guide.arrange(Arrays.asList(new Guide.Entry("Alpha.us", "", SHARED, "A1"), new Guide.Entry("Bravo.us", "", SHARED, "B1"),
                new Guide.Entry("Charlie.us", "", OTHER, "C1")));
        Set<String> both = set(SHARED, OTHER);

        Map<String, Set<String>> some = Guide.wanted(i, Arrays.asList(alpha, charlie), both);
        assertEquals(set("A1"), some.get(SHARED));
        assertEquals(set("C1"), some.get(OTHER));

        // No channel of the lists is in the other file: nothing is read from it.
        assertNull(Guide.wanted(i, Arrays.asList(alpha, bravo), both).get(OTHER));
        // Only the files asked about.
        assertEquals(Collections.singleton(SHARED), Guide.wanted(i, Arrays.asList(alpha, charlie), Collections.singleton(SHARED)).keySet());
        // The lists aren't there yet: every channel the index names.
        assertEquals(set("A1", "B1"), Guide.wanted(i, null, both).get(SHARED));
    }

    @Test
    public void programsOfChannelsThatAreNotListedAreNotKeptInMemory() throws Exception {
        kept(SHARED, "A1", "B1");
        g.channels(Collections.singletonList(alpha));
        load(SHARED);

        assertTrue("the listed channel's programs are missing", g.confirmed(ALPHA, now));
        assertEquals("On A1", g.programs(ALPHA, () -> { })[0].title);
        assertFalse("programs are kept for a channel WorldTV doesn't list", g.confirmed(BRAVO, now));
        assertFalse(g.failed(SHARED));
    }

    @Test
    public void whileTheListsAreNotKnownEveryChannelsProgramsAreKept() throws Exception {
        kept(SHARED, "A1", "B1");
        load(SHARED);
        assertTrue(g.confirmed(ALPHA, now));
        assertTrue(g.confirmed(BRAVO, now));

        // The lists arrive without Bravo: its programs go, Alpha's stay, and nothing is read again.
        g.channels(Collections.singletonList(alpha));
        settle();
        assertTrue(g.confirmed(ALPHA, now));
        assertFalse("programs stayed for a channel that isn't listed", g.confirmed(BRAVO, now));
        assertFalse("read again though nothing is missing", g.fileNeedsCheck(SHARED, now));
    }

    /** A refresh of the lists brings a channel with a guide: its file is due, and read again for it. */
    @Test
    public void aChannelThatComesIntoTheListsGetsItsPrograms() throws Exception {
        kept(SHARED, "A1"); // downloaded when Alpha was the only one listed
        List<Channel> before = Collections.singletonList(alpha);
        g.channels(before);
        load(SHARED);
        assertTrue(g.confirmed(ALPHA, now));
        assertFalse(g.fileNeedsCheck(SHARED, now));

        g.channels(before); // the same lists again: nothing changes
        settle();
        assertFalse(g.fileNeedsCheck(SHARED, now));

        g.channels(Arrays.asList(alpha, bravo));
        settle();
        assertTrue("the file isn't asked for again for the new channel", g.fileNeedsCheck(SHARED, now));
        assertTrue("what is loaded went meanwhile", g.confirmed(ALPHA, now));

        // What is on disk was read for Alpha alone: it won't do, and the download is tried (it fails here).
        load(SHARED);
        assertTrue("the copy on disk, read without the new channel, was used as if it had it", g.failed(SHARED));
        assertTrue("the older programs aren't shown meanwhile", g.confirmed(ALPHA, now));

        // Another file, whose channel was there all along, is left alone.
        kept(OTHER, "C1");
        g.channels(Arrays.asList(alpha, bravo, charlie));
        load(OTHER);
        assertTrue(g.confirmed(CHARLIE, now));
        g.channels(Arrays.asList(alpha, charlie)); // Bravo goes: nothing of the other file changes
        settle();
        assertFalse(g.fileNeedsCheck(OTHER, now));
        assertTrue(g.confirmed(CHARLIE, now));
    }

    /**
     * A channel that plays though the lists don't have it (from Recent or a group, after an update dropped it)
     * still shows what is on: asked about, its guide file is read for it too from then on.
     */
    @Test
    public void aChannelOutsideTheListsThatIsAskedAboutGetsItsPrograms() throws Exception {
        kept(SHARED, "A1", "B1");
        g.channels(Collections.singletonList(alpha));
        load(SHARED);
        assertFalse(g.confirmed(BRAVO, now));
        assertFalse(g.fileNeedsCheck(SHARED, now));

        CountDownLatch loaded = new CountDownLatch(1);
        assertEquals("nothing of it yet", 0, g.programs(BRAVO, loaded::countDown).length);
        assertTrue("its file was never read for it", loaded.await(10, TimeUnit.SECONDS));
        assertEquals("On B1", g.programs(BRAVO, () -> fail("read again though it has its programs"))[0].title);
        assertEquals("On A1", g.programs(ALPHA, () -> fail("read again for a channel it was read for"))[0].title);

        // It stays, when the lists come again without it.
        g.channels(Collections.singletonList(alpha));
        g.channels(Arrays.asList(alpha, charlie));
        settle();
        assertTrue("let go of again", g.confirmed(BRAVO, now));
        assertFalse(g.fileNeedsCheck(SHARED, now));
    }

    /**
     * A file that was downloaded (nothing of it on disk) is remembered as read for the channels it was read for,
     * like one read from disk: a channel outside the lists that is asked about later gets its programs too.
     */
    @Test
    public void aDownloadedFileKnowsWhichChannelsItWasReadFor() throws Exception {
        List<Set<String>> fetched = Collections.synchronizedList(new ArrayList<>());
        g.fetch = (file, ids, known, at, ahead) -> {
            fetched.add(new HashSet<>(ids));
            Map<String, Guide.Program[]> s = new HashMap<>();
            for (String id : ids) s.put(id, show("On " + id));
            return s;
        };
        g.channels(Collections.singletonList(alpha));
        load(SHARED);
        assertEquals("downloaded for the lists' channel alone", Collections.singletonList(set("A1")), fetched);
        assertEquals("On A1", g.programs(ALPHA, () -> fail("asked for again though it has its programs"))[0].title);

        CountDownLatch loaded = new CountDownLatch(1);
        assertEquals(0, g.programs(BRAVO, loaded::countDown).length);
        assertTrue("never downloaded for the channel asked about", loaded.await(10, TimeUnit.SECONDS));
        assertEquals(Arrays.asList(set("A1"), set("A1", "B1")), fetched);
        assertEquals("On B1", g.programs(BRAVO, () -> fail("asked for again though it has its programs"))[0].title);
        settle();
        assertEquals("downloaded more often than needed", 2, fetched.size());
    }

    /**
     * A file asked for before the lists are there (the channels wanted aren't known yet) is read from disk as it
     * is, not downloaded again for every channel it has; once the lists come it is checked against them.
     */
    @Test
    public void aFileAskedForBeforeTheListsAreThereIsReadFromDiskAsItIs() throws Exception {
        kept(SHARED, "A1"); // the index names B1 in it too
        List<String> fetched = Collections.synchronizedList(new ArrayList<>());
        g.fetch = (file, ids, known, at, ahead) -> {
            fetched.add(file);
            throw new IOException("not in this test");
        };
        load(SHARED);
        assertEquals("downloaded again though it is on disk", Collections.emptyList(), fetched);
        assertEquals("On A1", g.programs(ALPHA, () -> fail("asked for again though it has its programs"))[0].title);

        g.channels(Collections.singletonList(alpha)); // the lists have what it was read for
        settle();
        assertFalse("due again though it has what the lists want", g.fileNeedsCheck(SHARED, now));

        g.channels(Arrays.asList(alpha, bravo)); // and now a channel it wasn't read for
        settle();
        assertTrue("not read again for the channel the lists gained", g.fileNeedsCheck(SHARED, now));
    }

    /**
     * A channel that plays before the lists are there, whose file on disk wasn't read for it: asking what is on
     * again each time the file was loaded, as the player does, must not read it from disk over and over. Once the
     * lists come, the file is due for that channel.
     */
    @Test
    public void aFileThatLacksAChannelIsNotReadOverAndOverBeforeTheListsAreThere() throws Exception {
        kept(SHARED, "A1"); // the index names B1 in it too
        java.util.concurrent.atomic.AtomicInteger loads = new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch again = new CountDownLatch(3);
        Runnable[] loaded = new Runnable[1];
        loaded[0] = () -> {
            again.countDown();
            if (loads.incrementAndGet() < 5) g.programs(BRAVO, loaded[0]); // stops by itself, should it go on
        };
        assertNull("nothing is loaded yet", g.programs(BRAVO, loaded[0]));
        assertFalse("read again and again", again.await(1, TimeUnit.SECONDS));
        settle();
        assertEquals("read from disk once", 1, loads.get());

        g.channels(Collections.singletonList(alpha)); // the lists don't have the channel either: it was asked about
        settle();
        assertTrue("not read again for the channel asked about", g.fileNeedsCheck(SHARED, now));
    }

    /**
     * A download that breaks off part way (here a compressed file cut in the middle) shows what was read of it,
     * beside the older programs of the channels it didn't get to. It isn't kept on disk as the whole file, and it
     * is asked for again after the half hour any failed one waits.
     */
    @Test
    public void aDownloadThatBreaksOffShowsWhatWasReadAndIsAskedForAgain() throws Exception {
        kept(SHARED, "A1", "B1");
        File cache = g.cacheFile(SHARED);
        assertTrue(cache.setLastModified(now - 20 * HOUR)); // due
        byte[] onDisk = Files.readAllBytes(cache.toPath());
        java.text.SimpleDateFormat time = new java.text.SimpleDateFormat("yyyyMMddHHmmss Z", java.util.Locale.US);
        StringBuilder xml = new StringBuilder("<tv><programme channel=\"A1\" start=\"").append(time.format(now - HOUR))
                .append("\" stop=\"").append(time.format(now + 5 * HOUR)).append("\"><title>New on A1</title></programme>");
        java.util.Random random = new java.util.Random(1); // so that it doesn't shrink to nothing compressed
        for (int i = 0; i < 5000; i++) xml.append("<programme channel=\"x").append(random.nextLong()).append("\"/>");
        xml.append("<programme channel=\"B1\" start=\"").append(time.format(now - HOUR)).append("\" stop=\"")
                .append(time.format(now + 5 * HOUR)).append("\"><title>New on B1</title></programme></tv>");
        byte[] zipped = Fakes.gzip(xml.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] half = Arrays.copyOf(zipped, zipped.length / 2);
        g.fetch = (file, ids, known, at, ahead) -> Guide.readGuide(new java.io.ByteArrayInputStream(half), ids, known, at, ahead, 1 << 24);

        load(SHARED);
        assertEquals("what was read before it broke off is lost", "New on A1", g.programs(ALPHA, () -> { })[0].title);
        assertEquals("the older programs of a channel it didn't get to", "On B1", g.programs(BRAVO, () -> { })[0].title);
        org.junit.Assert.assertArrayEquals("kept on disk as if it were whole", onDisk, Files.readAllBytes(cache.toPath()));
        assertTrue("the download that broke off isn't noted as failed", g.failed(SHARED));
        GuideRefreshTest.forgetFailures(g);
        assertTrue("taken as loaded: not asked for again after the half hour", g.fileNeedsCheck(SHARED, now));
    }

    /**
     * A file's channel under a new prefix is found by the end of its id, when only one id the index names in that
     * file ends that way: among all it names, not only the ones kept, or one channel is shown another's programs.
     */
    @Test
    public void twoIdsThatEndTheSameAreNotToldApartByTheirEndThoughOnlyOneIsKept() throws Exception {
        String xml = "<?xml version=\"1.0\"?><tv>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"new-news\"><title>Headlines</title></programme>"
                + "<programme start=\"20261213230000 +0000\" stop=\"20261214000000 +0000\" channel=\"new-sport\"><title>Match</title></programme>"
                + "</tv>";
        long start = 1797202800000L; // 2026-12-13 23:00 UTC

        // Only "a-news" ends in news: the file's renamed channel is that one.
        Map<String, Guide.Program[]> alone = read(xml, set("a-news"), set("a-news", "b-sport"), start);
        assertEquals("Headlines", alone.get("a-news")[0].title);
        assertEquals("a channel that isn't kept was kept by its end", Collections.singleton("a-news"), alone.keySet());

        // The index names two that end in news: nothing says which the file's is, though only one is kept.
        assertTrue("one channel got programs that may be the other's", read(xml, set("a-news"), set("a-news", "b-news"), start).isEmpty());
    }

    private static Map<String, Guide.Program[]> read(String xml, Set<String> ids, Set<String> known, long start) throws IOException {
        return Guide.parseXmltv(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)), ids, known,
                start, start + 6 * HOUR);
    }

    @Test
    public void whatIsKeptOnDiskSaysWhichChannelsItWasReadFor() throws Exception {
        kept(SHARED, "A1", "B1");
        File f = g.cacheFile(SHARED);

        Map<String, Guide.Program[]> one = Guide.readSchedule(f, SHARED, g.aheadMs(), set("A1"), true);
        assertEquals("only what is asked for is kept", set("A1"), one.keySet());
        assertEquals("On A1", one.get("A1")[0].title);
        assertEquals(set("A1", "B1"), Guide.readSchedule(f, SHARED, g.aheadMs(), null, true).keySet());

        try {
            Guide.readSchedule(f, SHARED, g.aheadMs(), set("A1", "C1"), true);
            fail("read as whole for a channel it was never read for");
        } catch (IOException expected) {
            // downloaded again
        }
        // While a download fails, what there is of it will do.
        assertEquals(set("A1"), Guide.readSchedule(f, SHARED, g.aheadMs(), set("A1", "C1"), false).keySet());

        // Read for a channel that had no programs: it is whole all the same, and nothing is downloaded for it.
        Guide.writeSchedule(Collections.singletonMap("A1", show("On A1")), f, SHARED, g.aheadMs(), set("A1", "B1"));
        assertEquals(set("A1"), Guide.readSchedule(f, SHARED, g.aheadMs(), set("A1", "B1"), true).keySet());

        // Kept without saying what for: only good when nothing in particular is asked of it.
        Guide.writeSchedule(Collections.singletonMap("A1", show("On A1")), f, SHARED, g.aheadMs(), null);
        assertEquals(set("A1"), Guide.readSchedule(f, SHARED, g.aheadMs(), null, true).keySet());
        try {
            Guide.readSchedule(f, SHARED, g.aheadMs(), set("A1"), true);
            fail("taken as read for a channel though it doesn't say so");
        } catch (IOException expected) {
            // downloaded again
        }
    }

    /** Of a channel's several guides the row takes one with a program on now, as full screen's info does: its place was empty where the first of them lists only what comes later (found 2026-12-30). */
    @Test
    public void theGuideWithAProgramOnNowIsTaken() {
        Guide.Ref later = new Guide.Ref("SD", "first", "x"), on = new Guide.Ref("SD", "second", "x"), other = new Guide.Ref("HD", "third", "x"), over = new Guide.Ref("SD", "fourth", "x");
        List<Guide.Ref> refs = Arrays.asList(over, other, later, on);
        g.put("fourth", Collections.singletonMap("x", new Guide.Program[]{new Guide.Program(now - 2 * HOUR, now - HOUR, "Over")}), now, g.aheadMs());
        g.put("third", Collections.singletonMap("x", new Guide.Program[]{new Guide.Program(now - HOUR, now + HOUR, "Another feed's")}), now, g.aheadMs());
        assertNull("none has come that lists anything", g.showing(refs, "SD", now));
        g.put("first", Collections.singletonMap("x", new Guide.Program[]{new Guide.Program(now + HOUR, now + 2 * HOUR, "Later")}), now, g.aheadMs());
        assertEquals("the only one with something to come", later, g.showing(refs, "SD", now));
        g.put("second", Collections.singletonMap("x", new Guide.Program[]{new Guide.Program(now - HOUR, now + HOUR, "On now")}), now, g.aheadMs());
        assertEquals("the one with a program on now", on, g.showing(refs, "SD", now));
        assertEquals("another feed's own", other, g.showing(refs, "HD", now));
    }

    private static final long HALF = HOUR / 2;

    private static Map<String, Guide.Program[]> listing(Guide.Program... programs) {
        return Collections.singletonMap("x", programs);
    }

    /** Review of 2026-12-30: a guide that came with only later programs ended the search, and the one with what is on was never downloaded. */
    @Test
    public void anotherOfItsGuidesIsAskedForWhileNothingIsOn() {
        Guide.Ref later = new Guide.Ref("SD", "first", "x"), other = new Guide.Ref("HD", "third", "x"), on = new Guide.Ref("SD", "second", "x"), spare = new Guide.Ref("SD", "fourth", "x");
        List<Guide.Ref> refs = Arrays.asList(later, other, on, spare);
        assertEquals("the first of its own", later, g.toCheck(refs, "SD", now));
        g.put("first", listing(new Guide.Program(now + HOUR, now + 2 * HOUR, "Later")), now, g.aheadMs());
        assertEquals("nothing on yet: the next of its own", on, g.toCheck(refs, "SD", now));
        g.put("second", listing(new Guide.Program(now - HOUR, now + HOUR, "On now")), now, g.aheadMs());
        assertNull("what is on is there: no more downloads", g.toCheck(refs, "SD", now));
        assertEquals("another feed's own", other, g.toCheck(refs, "HD", now));
    }

    /** Review of 2026-12-30: when a program ended with nothing after it, the row stayed empty though another of its guides had a program on. */
    @Test
    public void aRowGoesToAnotherOfItsGuidesWhenItsProgramEnds() throws Exception {
        Files.write(new File(dir, "guides.txt").toPath(), "Alpha.us\t\tone\tx\nAlpha.us\t\ttwo\tx\nAlpha.us\tHD\tthree\tx\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Guide two = new Guide(dir);
        try {
            two.loadIndex("http://127.0.0.1:9/guides.json", true);
            List<Guide.Ref> refs = two.refs("Alpha.us");
            assertEquals(3, refs.size());
            Map<Channel, Guide.Ref> rows = Collections.singletonMap(alpha, refs.get(0));
            two.put("one", listing(new Guide.Program(now - HOUR, now + HALF, "Ends"), new Guide.Program(now + 3 * HOUR, now + 4 * HOUR, "Later")), now, two.aheadMs());
            two.put("three", listing(new Guide.Program(now - HOUR, now + 2 * HOUR, "Another feed's")), now, two.aheadMs());
            assertEquals("its own program is on", MainActivity.GUIDE_REDRAW, MainActivity.guideTickWork(two, rows, now));
            assertEquals("over: the other guide is asked for", MainActivity.GUIDE_CHECK, MainActivity.guideTickWork(two, rows, now + HALF));
            two.put("two", listing(new Guide.Program(now - HOUR, now + 2 * HOUR, "On")), now, two.aheadMs());
            assertEquals("still its own", MainActivity.GUIDE_REDRAW, MainActivity.guideTickWork(two, rows, now));
            assertEquals("over: the other has a program on", MainActivity.GUIDE_REFILL, MainActivity.guideTickWork(two, rows, now + HALF));
            assertEquals("and is what the row takes", refs.get(1), two.showing(refs, "", now + HALF));
            assertEquals("once taken, nothing more to do", MainActivity.GUIDE_REDRAW,
                    MainActivity.guideTickWork(two, Collections.singletonMap(alpha, refs.get(1)), now + HALF));
        } finally {
            two.shutdown();
        }
    }
}
