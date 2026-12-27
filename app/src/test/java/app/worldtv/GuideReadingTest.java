package app.worldtv;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/** How a guide file is read: its times, which of its programs are kept, and files that are compressed or broken. */
public class GuideReadingTest {
    /** 2026-12-13 23:00 UTC. */
    private static final long T = 1_797_202_800_000L;
    private static final long MINUTE = 60_000L, HOUR = 60 * MINUTE;

    @Test
    public void timesWithOffsetsAndWithoutSecondsAreRead() {
        assertEquals(T, Guide.time("20261213230000 +0000"));
        assertEquals("India, half an hour off", T, Guide.time("20261214043000 +0530"));
        assertEquals("Newfoundland", T, Guide.time("20261213193000 -0330"));
        assertEquals("no offset: UTC", T, Guide.time("20261213230000"));
        assertEquals(T + 45_000, Guide.time("20261213230045 +0000"));
        assertEquals("no seconds", T, Guide.time("202612132300 +0000"));
        assertEquals("no seconds or offset", T, Guide.time("202612132300"));
        assertEquals("spaces around it", T, Guide.time("  20261213230000   +0000 "));
    }

    @Test
    public void timesAcrossLeapDaysAndTheNewYearAreRead() {
        assertEquals("2024-02-29 12:00 UTC", 1_709_208_000_000L, Guide.time("20240229120000 +0000"));
        assertEquals("2000-02-29, a leap day in a century year", 951_782_400_000L, Guide.time("20000229000000 +0000"));
        assertEquals("2024-03-01, after the leap day", 1_709_251_200_000L, Guide.time("20240301000000 +0000"));
        assertEquals("2027-01-01 00:30 UTC, an hour west of it", 1_798_763_400_000L, Guide.time("20261231233000 -0100"));
        assertEquals("2026-12-31 23:30 UTC, an hour east of it", 1_798_759_800_000L, Guide.time("20270101003000 +0100"));
    }

    @Test
    public void timesThatArentTimesAreZero() {
        assertEquals(0, Guide.time(null));
        assertEquals(0, Guide.time("soon"));
        assertEquals(0, Guide.time("2026121323"));
        assertEquals("a 13th month", 0, Guide.time("20261313230000 +0000"));
        assertEquals("letters in the hour", 0, Guide.time("20261213xx0000 +0000"));
        assertEquals("letters in the offset", 0, Guide.time("20261213230000 +01xx"));
    }

    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>";

    private static String program(String channel, String start, String stop, String title) {
        return "<programme start=\"" + start + " +0000\"" + (stop == null ? "" : " stop=\"" + stop + " +0000\"")
                + " channel=\"" + channel + "\"><title>" + title + "</title></programme>";
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, Guide.Program[]> read(byte[] file, Set<String> ids, long now, long ahead) throws IOException {
        return Guide.readGuide(new ByteArrayInputStream(file), ids, now, ahead, 1 << 20);
    }

    private static String titles(Guide.Program[] p) {
        if (p == null) return "(nothing found)";
        StringBuilder b = new StringBuilder();
        for (Guide.Program x : p) b.append(b.length() == 0 ? "" : ", ").append(x.title);
        return b.toString();
    }

    /**
     * Nothing before the current half hour is ever shown, so nothing that ended more than half an hour ago is kept
     * (it used to keep six hours of the past). At 23:10 that is everything that ended by 22:40.
     */
    @Test
    public void programsThatEndedMoreThanHalfAnHourAgoAreNotKept() throws Exception {
        String xml = HEAD
                + program("a", "20261213170000", "20261213180000", "Long over")
                + program("a", "20261213220000", "20261213224000", "Just over")
                + program("a", "20261213224000", "20261213225000", "Ended")
                + program("a", "20261213225000", "20261213233000", "On now")
                + program("a", "20261213233000", "20261214003000", "Next")
                + program("a", "20261214043000", "20261214051000", "Last")
                + program("a", "20261214051000", "20261214060000", "Too far")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), Collections.singleton("a"), T + 10 * MINUTE, 6 * HOUR);
        assertEquals("Ended, On now, Next, Last", titles(s.get("a")));
    }

    /** A compressed guide is read whatever its address ends in: iptv-org also marks such files by their format. */
    @Test
    public void aCompressedGuideIsReadWhateverItsName() throws Exception {
        String xml = HEAD + program("a", "20261213230000", "20261214000000", "News") + "</tv>";
        assertEquals("News", titles(read(Fakes.gzip(bytes(xml)), Collections.singleton("a"), T, 6 * HOUR).get("a")));
        assertEquals("and a plain one", "News", titles(read(bytes(xml), Collections.singleton("a"), T, 6 * HOUR).get("a")));
    }

    /** A compressed file that would grow past the limit unzipped is given up, not read on and on. */
    @Test
    public void aCompressedGuideThatGrowsTooLargeIsGivenUp() throws Exception {
        StringBuilder filler = new StringBuilder("<!--");
        while (filler.length() < 5_000) filler.append("0123456789");
        String xml = HEAD + program("a", "20261213230000", "20261214000000", "News") + filler + "--></tv>";
        byte[] file = Fakes.gzip(bytes(xml));
        assertTrue("it is small compressed: " + file.length, file.length < 1_000);
        try {
            Guide.readGuide(new ByteArrayInputStream(file), Collections.singleton("a"), T, 6 * HOUR, 2_000);
            fail("read past the limit");
        } catch (IOException expected) {
            // given up
        }
        assertEquals("with room for it", "News", titles(Guide.readGuide(new ByteArrayInputStream(file),
                Collections.singleton("a"), T, 6 * HOUR, 10_000).get("a")));
    }

    /** Two channels WorldTV knows end the same way: a third one that ends so too is neither of them. */
    @Test
    public void anEndingTwoIdsShareFindsNeither() throws Exception {
        String xml = HEAD
                + program("plex2-123", "20261213230000", "20261214000000", "Someone else's")
                + program("plex2-777", "20261213230000", "20261214000000", "Found by its end")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), new HashSet<>(Arrays.asList("plex1-123", "pluto-123", "plex1-777")),
                T, 6 * HOUR);
        assertEquals("plex1-777 only: " + s.keySet(), Collections.singleton("plex1-777"), s.keySet());
        assertEquals("Found by its end", titles(s.get("plex1-777")));
    }

    /** The file has the channel itself: another that only ends the same way adds nothing to it, before or after. */
    @Test
    public void aChannelOnlyEndingTheSameWayIsAnotherOne() throws Exception {
        String xml = HEAD
                + program("b-555", "20261213230000", "20261214000000", "Someone else's")
                + program("a-555", "20261213230000", "20261214000000", "Its own")
                + program("b-555", "20261214000000", "20261214010000", "Someone else's later")
                + program("b-888", "20261213230000", "20261214000000", "First found")
                + program("c-888", "20261214000000", "20261214010000", "A third channel's")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), new HashSet<>(Arrays.asList("a-555", "a-888")), T, 6 * HOUR);
        assertEquals("Its own", titles(s.get("a-555")));
        assertEquals("First found", titles(s.get("a-888")));
    }

    /**
     * XMLTV may leave out when a program stops: it stops when the channel's next one starts, even one past the
     * time kept. The last one, with nothing after it, can't be placed.
     */
    @Test
    public void aProgramWithoutAStopEndsWhenTheNextStarts() throws Exception {
        String xml = HEAD
                + program("a", "20261213230000", null, "First")
                + program("a", "20261213234500", null, "Second")
                + program("a", "20261214003000", "20261214010000", "Third")
                + program("a", "20261214040000", null, "Fourth")
                + program("a", "20261214053000", null, "Past the time kept")
                + program("b", "20261213230000", null, "Nothing after it")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), new HashSet<>(Arrays.asList("a", "b")), T, 6 * HOUR);
        Guide.Program[] a = s.get("a");
        assertEquals("First, Second, Third, Fourth", titles(a));
        assertEquals(T + 45 * MINUTE, a[0].stop);
        assertEquals(T + 90 * MINUTE, a[1].stop);
        assertEquals(T + 2 * HOUR, a[2].stop);
        assertEquals("until 05:30", T + 6 * HOUR + 30 * MINUTE, a[3].stop);
        assertFalse(s.containsKey("b"));
    }

    /**
     * A program without a stop ends where the channel's next one starts even when that one isn't kept: one that is
     * over, or has no title.
     */
    @Test
    public void aProgramWithoutAStopEndsAtTheNextOneEvenIfThatIsntKept() throws Exception {
        String xml = HEAD
                + program("c", "20261213200000", null, "Long over")
                + program("c", "20261213210000", "20261213220000", "Over")
                + program("c", "20261213230000", "20261214000000", "On now")
                + program("d", "20261213230000", null, "Show")
                + program("d", "20261213233000", "20261214000000", "")
                + program("d", "20261214000000", "20261214010000", "Later")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), new HashSet<>(Arrays.asList("c", "d")), T, 6 * HOUR);
        assertEquals("ended at 21:00, before the time kept", "On now", titles(s.get("c")));
        assertEquals("Show, Later", titles(s.get("d")));
        assertEquals("until the one without a title", T + 30 * MINUTE, s.get("d")[0].stop);
    }

    /**
     * A program that starts before the one before it has ended is kept, and the earlier one ends where it starts
     * (owner, 2026-12-26): it used to be left out, with a gap in its place. A repeat, which starts at the same
     * time, is still left out, and an earlier one that is over by the time kept (22:30 here) goes.
     */
    @Test
    public void aProgramThatOverlapsTheNextEndsWhereThatStarts() throws Exception {
        String xml = HEAD
                + program("a", "20261213230000", "20261214000500", "News")
                + program("a", "20261214000000", "20261214020000", "Film")
                + program("a", "20261214000000", "20261214013000", "Film again")
                + program("b", "20261213220000", "20261213233000", "Over at 22:20")
                + program("b", "20261213222000", "20261214000000", "On now")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), new HashSet<>(Arrays.asList("a", "b")), T, 6 * HOUR);
        Guide.Program[] a = s.get("a");
        assertEquals("News, Film", titles(a));
        assertEquals("the news until midnight", T + HOUR, a[0].stop);
        assertEquals("the film from midnight", T + HOUR, a[1].start);
        assertEquals("to 02:00", T + 3 * HOUR, a[1].stop);
        assertEquals("On now", titles(s.get("b")));
    }

    /**
     * A program ends where the next one starts whenever the file is read: also when that next one is over by then, or
     * has no title, and so isn't kept itself (found by the review of this change: read at 01:30, the news of 23:00
     * to 02:00 was on again, though the film of 00:00 to 01:00 had ended it).
     */
    @Test
    public void aProgramEndsWhereTheNextStartsEvenWhenThatOneIsntKept() throws Exception {
        String xml = HEAD
                + program("a", "20261213230000", "20261214020000", "News")
                + program("a", "20261214000000", "20261214010000", "Film")
                + program("b", "20261213230000", "20261214040000", "Long")
                + program("b", "20261214030000", "20261214033000", "")
                + "</tv>";
        Set<String> ids = new HashSet<>(Arrays.asList("a", "b"));
        Map<String, Guide.Program[]> early = read(bytes(xml), ids, T, 6 * HOUR);
        assertEquals("News, Film", titles(early.get("a")));
        assertEquals("the news until midnight", T + HOUR, early.get("a")[0].stop);
        assertEquals("until the one without a title", T + 4 * HOUR, early.get("b")[0].stop);
        // Read again at 01:30: the film is over, and so is the news it ended.
        Map<String, Guide.Program[]> late = read(bytes(xml), ids, T + 2 * HOUR + 30 * MINUTE, 6 * HOUR);
        assertNull("the news was on again: " + titles(late.get("a") == null ? new Guide.Program[0] : late.get("a")), late.get("a"));
        assertEquals(T + 4 * HOUR, late.get("b")[0].stop);
    }

    /**
     * The program that ends one without a stop may come before it in the file (XMLTV keeps no order), and may be
     * one that isn't kept for having no title.
     */
    @Test
    public void aProgramWithoutAStopEndsAtAnUntitledOneListedBeforeIt() throws Exception {
        String xml = HEAD
                + program("e", "20261213233000", "20261214000000", "")
                + program("e", "20261214000000", "20261214010000", "Later")
                + program("e", "20261213230000", null, "Show")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), Collections.singleton("e"), T, 6 * HOUR);
        assertEquals("Show, Later", titles(s.get("e")));
        assertEquals("until 23:30", T + 30 * MINUTE, s.get("e")[0].stop);
    }

    /**
     * At 23:00 the time kept starts at 22:30. A program without a stop that the one after it ends by then is over,
     * also when that one isn't kept and comes later in the file; ended only by the next one kept, it would last until
     * 23:00 and be kept.
     */
    @Test
    public void aProgramWithoutAStopIsOverWhenAnUntitledOneStartedBeforeTheTimeKept() throws Exception {
        String xml = HEAD
                + program("f", "20261213221000", null, "Over at 22:20")
                + program("f", "20261213230000", "20261214000000", "On now")
                + program("f", "20261213200000", "20261213210000", "")
                + program("f", "20261213222000", "20261213223000", "")
                + program("f", "20261213210000", "20261213215000", "")
                + "</tv>";
        Map<String, Guide.Program[]> s = read(bytes(xml), Collections.singleton("f"), T, 6 * HOUR);
        assertEquals("On now", titles(s.get("f")));
    }

    /**
     * A guide file holds days that are over: of its programs that aren't kept, only the latest before the time kept
     * is held to end others, not one for each.
     */
    @Test
    public void ofTheProgramsBeforeTheTimeKeptOnlyTheLatestIsHeld() {
        long from = T - 30 * MINUTE;
        Guide.Skipped skipped = new Guide.Skipped();
        for (int i = 1; i <= 1000; i++) skipped.add(from - i * MINUTE, from);
        skipped.add(from, from);
        skipped.add(T + HOUR, from);
        skipped.add(T, from);
        assertEquals("the latest up to 22:30, and the two after it", 3, skipped.held());
        assertEquals("ends one that started at 22:00 at 22:30", from, skipped.after(T - HOUR));
        assertEquals("one at 22:30 at 23:00", T, skipped.after(from));
        assertEquals(T + HOUR, skipped.after(T));
        assertEquals("nothing after midnight", 0, skipped.after(T + HOUR));
    }

    /** A name XML doesn't know (&nbsp;) or XML cut short loses only what comes after it. */
    @Test
    public void aGuideBrokenPartWayKeepsWhatCameBefore() throws Exception {
        String good = HEAD
                + program("a", "20261213230000", "20261214000000", "News")
                + program("a", "20261214000000", "20261214010000", "Weather");
        String nbsp = good + program("a", "20261214010000", "20261214020000", "Late&nbsp;show") + "</tv>";
        assertEquals("News, Weather", titles(read(bytes(nbsp), Collections.singleton("a"), T, 6 * HOUR).get("a")));
        String cut = good + "<programme start=\"20261214010000 +0000\" stop=\"20261214020000 +0000\" channel=\"a\"><title>Late sh";
        assertEquals("News, Weather", titles(read(Fakes.gzip(bytes(cut)), Collections.singleton("a"), T, 6 * HOUR).get("a")));
        try {
            read(bytes(HEAD + "<programme channel=\"a\">&nbsp;</programme></tv>"), Collections.singleton("a"), T, 6 * HOUR);
            fail("nothing could be read, yet it was taken as a guide");
        } catch (IOException expected) {
            // tried again later
        }
    }
}
