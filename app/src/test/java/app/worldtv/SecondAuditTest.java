package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** What the audit of 2026-12-21 found in the screen's code, the parts that need no screen to check. */
public class SecondAuditTest {
    @After
    public void showEveryStreamAgain() {
        Channel.hidden = Channel.NONE;
    }

    /**
     * A list of streams to choose from numbers each stream, and no two rows share a number. With Hide streams that
     * failed on, the stream playing is listed although it is hidden, and it had the number of the first one shown;
     * two hidden ones listed together (the others play in other panes) both had the number after the ones shown.
     */
    @Test
    public void noTwoStreamsOfAListHaveTheSameNumber() {
        Channel c = Fakes.channel("x", "X", "https://tv.example/0", "https://tv.example/1", "https://tv.example/2", "https://tv.example/3");

        Set<Integer> failed = new HashSet<>(Arrays.asList(0));
        Channel.hidden = (ch, stream) -> failed.contains(stream);
        List<Integer> listed = c.streams(0); // the hidden one plays: it is listed with the three shown
        assertEquals(Arrays.asList(0, 1, 2, 3), listed);
        assertEquals(Arrays.asList(1, 2, 3, 4), numbers(c, listed));

        failed.clear();
        failed.addAll(Arrays.asList(2, 3));
        assertEquals("only the two hidden ones are free", Arrays.asList(3, 4), numbers(c, Arrays.asList(2, 3)));
        // The ones shown keep the numbers they have everywhere else ("Stream 2 of 2").
        assertEquals(Arrays.asList(1, 2), numbers(c, c.streams(-1)));
        assertEquals(I18n.f("Stream %d of %d", 2, 2), c.streamNumber(1));
    }

    private static List<Integer> numbers(Channel c, List<Integer> listed) {
        List<Integer> out = new ArrayList<>();
        java.util.SortedSet<Integer> numbered = c.streamsNumbered(listed);
        for (int stream : listed) out.add(Channel.streamNumberAmong(numbered, stream));
        return out;
    }

    /**
     * The info bar shows the next program when the one it shows ends, however long the bar stays up: a long
     * description keeps it for up to half a minute, a pause for as long as it lasts. It only looked 10 seconds ahead,
     * so a program that ended 15 seconds on stayed in the bar after its end.
     */
    @Test
    public void theInfoBarMovesOnWhenItsProgramEndsHoweverFarOffThatIs() {
        long now = 1_800_000_000_000L;
        Guide.Program soon = new Guide.Program(now - 60_000, now + 4_000, "Soon over");
        Guide.Program later = new Guide.Program(now - 60_000, now + 15_000, "Over in a quarter of a minute");
        Guide.Program long_ = new Guide.Program(now - 60_000, now + 2 * 3_600_000L, "A long film");
        assertEquals(4_001, until(now, true, soon));
        assertEquals(15_001, until(now, true, later));
        assertEquals(7_200_001, until(now, true, long_));
        // Nothing to wait for with nothing listed from now on (one that is over, none at all), or with the line away.
        assertEquals(-1, until(now, true, new Guide.Program(now - 60_000, now - 5, "Over")));
        assertEquals(-1, until(now, true));
        assertEquals(-1, until(now, false, later));
        // In a gap in the listings, the next program's start is what to wait for (found 2026-12-26: nothing was, so
        // the line under the preview stayed away when the next program began).
        Guide.Program before = new Guide.Program(now - 3_600_000L, now - 600_000, "Before the gap");
        Guide.Program after = new Guide.Program(now + 30_000, now + 3_600_000L, "After the gap");
        assertEquals(now + 30_000, MainActivity.programChange(new Guide.Program[]{before, after}, now));
        assertEquals(30_001, until(now, true, before, after));
        // And once it is on, its end.
        assertEquals(now + 3_600_000L, MainActivity.programChange(new Guide.Program[]{before, after}, now + 30_000));
    }

    /** How long the line of what is on waits before it looks again, with this schedule. */
    private static long until(long now, boolean inSight, Guide.Program... schedule) {
        return MainActivity.untilNextProgram(MainActivity.programChange(schedule, now), now, inSight);
    }

    /**
     * A row of filters keeps its chips when the same ones stay: turning Prime time on or off, or choosing a
     * category, only lights a chip or changes what it says. All of them were made again each time. They are made
     * again when one comes or goes: Quality, Recently added, Clear, Recent searches, Random.
     */
    @Test
    public void aRowOfFiltersKeepsItsChipsWhileTheSameOnesStay() {
        String before = chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, false, true, false, true, true, true);
        // Lit or said otherwise: the same chips.
        assertTrue(MainActivity.sameChips(before, chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, true, true, false, true, true, true)));
        assertTrue(MainActivity.sameChips(before, chips("🇫🇷 France", true, "News", true, "French", true, false, true, true, true, true, true)));
        assertTrue(MainActivity.sameChips(before, before));
        assertTrue("another quality", MainActivity.sameChips(before, chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, false, true, false, true, true, true, "4K", true)));
        // One comes or goes: not the same.
        assertFalse("Recently added went", MainActivity.sameChips(before, chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, false, false, false, true, true, true)));
        assertFalse("Clear went", MainActivity.sameChips(before, chips("All countries", false, "All categories", false, "All languages", false, false, true, false, false, true, true)));
        assertFalse("Recent searches went", MainActivity.sameChips(before, chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, false, true, false, true, false, true)));
        assertFalse("Quality went, in Radio", MainActivity.sameChips(before, chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, false, true, false, true, true, true, "", false)));
        assertFalse("Random went", MainActivity.sameChips(before, chips("🇩🇪 Germany", true, "All categories", false, "All languages", false, false, true, false, true, true, false)));
    }

    private static String chips(String country, boolean countrySet, String category, boolean categorySet, String lang, boolean langSet,
                                boolean prime, boolean added, boolean addedSet, boolean clear, boolean recent, boolean random) {
        return chips(country, countrySet, category, categorySet, lang, langSet, prime, added, addedSet, clear, recent, random, "All qualities", false);
    }

    private static String chips(String country, boolean countrySet, String category, boolean categorySet, String lang, boolean langSet,
                                boolean prime, boolean added, boolean addedSet, boolean clear, boolean recent, boolean random, String quality, boolean qualitySet) {
        return MainActivity.filterChipsShow(country, countrySet, category, categorySet, lang, langSet, prime, added, addedSet, clear, recent, random, quality, qualitySet);
    }

    /**
     * WorldTV looks for a new version each time it comes to the screen, not only when it is started anew: a TV
     * keeps it in memory for days. GitHub is asked again only once its last answer is six hours old, and never over
     * a check or a download.
     */
    @Test
    public void comingBackToWorldTvLooksForUpdatesAgainOnceTheLastAnswerIsOld() {
        long now = 1_800_000_000_000L, hour = 3_600_000L;
        assertTrue("the first time", MainActivity.updateCheckDue(MainActivity.UPDATE_IDLE, 0, now));
        assertTrue("up to date seven hours ago", MainActivity.updateCheckDue(MainActivity.UPDATE_CURRENT, now - 7 * hour, now));
        assertFalse("up to date an hour ago", MainActivity.updateCheckDue(MainActivity.UPDATE_CURRENT, now - hour, now));
        assertTrue("it couldn't check, and never had an answer", MainActivity.updateCheckDue(MainActivity.UPDATE_CHECK_FAILED, 0, now));
        assertFalse("it couldn't check, but has an answer of an hour ago", MainActivity.updateCheckDue(MainActivity.UPDATE_CHECK_FAILED, now - hour, now));
        // An update on offer is looked for again as well since the review of 2026-12-28 (ReviewFixesTest).
        for (int busy : new int[]{MainActivity.UPDATE_CHECKING, MainActivity.UPDATE_DOWNLOADING}) {
            assertFalse("state " + busy, MainActivity.updateCheckDue(busy, 0, now));
        }
    }
}
