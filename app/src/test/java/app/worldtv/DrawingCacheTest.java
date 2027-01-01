package app.worldtv;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** The Guide's time line keeps what it works out between frames, and is drawn again only when it looks different. */
public class DrawingCacheTest {
    /** Two hours on a time line 720 pixels wide: one pixel is ten seconds. */
    private static final long SPAN = 7_200_000L, FROM = 1_765_000_020_000L /* a whole minute */, HOUR = 3_600_000L;
    private static final int WIDTH = 720;

    /** One program on from an hour before the left edge until an hour in, the next until an hour past the right edge. */
    private static final Guide.Program[] PROGRAMS = {
            new Guide.Program(FROM - HOUR, FROM + HOUR, "Morning news"),
            new Guide.Program(FROM + HOUR, FROM + 3 * HOUR, "Football"),
    };

    /** Counts how often words are worked out, and says which item and room they were for. */
    private static final class CountingFit implements GuideDrawing.Fit {
        final List<String> calls = new ArrayList<>();

        @Override
        public String fit(int item, float room) {
            String words = "item " + item + " in " + room;
            calls.add(words);
            return words;
        }
    }

    @Test
    public void wordsAreWorkedOutOncePerItemAndRoom() {
        GuideDrawing cache = new GuideDrawing();
        CountingFit fit = new CountingFit();
        assertEquals("item 1 in 120.5", cache.fitted(PROGRAMS, 2, 1, 120.5f, fit));
        assertEquals("item 1 in 120.5", cache.fitted(PROGRAMS, 2, 1, 120.5f, fit));
        assertEquals("item 1 in 120.5", cache.fitted(PROGRAMS, 2, 1, 120.5f, fit));
        assertEquals(1, fit.calls.size());
        assertEquals("item 0 in 120.5", cache.fitted(PROGRAMS, 2, 0, 120.5f, fit)); // each item has its own words
        assertEquals(2, fit.calls.size());
    }

    @Test
    public void wordsAreFittedAgainWhenTheRoomChanges() {
        GuideDrawing cache = new GuideDrawing();
        CountingFit fit = new CountingFit();
        cache.fitted(PROGRAMS, 2, 0, 200f, fit);
        assertEquals("item 0 in 90.0", cache.fitted(PROGRAMS, 2, 0, 90f, fit));
        assertEquals("item 0 in 200.0", cache.fitted(PROGRAMS, 2, 0, 200f, fit));
        assertEquals(3, fit.calls.size());
    }

    @Test
    public void newItemsAreNeverGivenTheOldOnesWords() {
        GuideDrawing cache = new GuideDrawing();
        Guide.Program[] later = {new Guide.Program(FROM, FROM + HOUR, "Film")};
        assertEquals("Morning news", cache.fitted(PROGRAMS, 2, 0, 100f, (item, room) -> PROGRAMS[item].title));
        // Other items just as many (the guide downloaded again): words are only kept for the very same array.
        Guide.Program[] again = {PROGRAMS[1], PROGRAMS[0]};
        assertEquals("Football", cache.fitted(again, 2, 0, 100f, (item, room) -> again[item].title));
        // The same index and room, in a row given fewer programs (a list row reused for another channel).
        assertEquals("Film", cache.fitted(later, 1, 0, 100f, (item, room) -> later[item].title));
    }

    @Test
    public void forgottenWordsAreWorkedOutAgain() {
        GuideDrawing cache = new GuideDrawing();
        CountingFit fit = new CountingFit();
        cache.fitted(PROGRAMS, 2, 0, 100f, fit);
        cache.forget();
        cache.fitted(PROGRAMS, 2, 0, 100f, fit);
        assertEquals(2, fit.calls.size());
    }

    /** The line stands at whole minutes (2026-12-30), so the Guide's 30 s tick draws nothing in between. */
    @Test
    public void withinItsMinuteTheLineIsNotDrawnAgain() {
        long drawn = FROM + 10 * 60_000; // ten minutes in, the first program still on
        for (Guide.Program[] programs : new Guide.Program[][]{PROGRAMS, null}) { // the header has none
            assertFalse(GuideDrawing.nowMoved(programs, FROM, SPAN, WIDTH, drawn, drawn));
            assertFalse(GuideDrawing.nowMoved(programs, FROM, SPAN, WIDTH, drawn, drawn + 30_000));
            assertFalse(GuideDrawing.nowMoved(programs, FROM, SPAN, WIDTH, drawn, drawn + 59_999));
            assertTrue(GuideDrawing.nowMoved(programs, FROM, SPAN, WIDTH, drawn, drawn + 60_000));
            assertTrue("one second later, in the next minute", GuideDrawing.nowMoved(programs, FROM, SPAN, WIDTH, drawn + 59_500, drawn + 60_500));
        }
    }

    @Test
    public void minutesOfLessThanAPixelAddUpToOne() {
        // 50 pixels for two hours: compared with what was last drawn, not with the step before, so the line still moves.
        long drawn = FROM + 20 * 60_000;
        assertFalse(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, 50, drawn, drawn + 60_000));
        assertFalse(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, 50, drawn, drawn + 2 * 60_000));
        assertTrue(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, 50, drawn, drawn + 3 * 60_000));
    }

    @Test
    public void anotherProgramComingOnIsDrawnEvenWithinAPixel() {
        long end = FROM + HOUR; // the first program ends and the second starts
        assertTrue(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, end - 1, end));
        assertTrue(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, end - 2_000, end + 2_000));
        assertFalse(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, end, end + 2_000)); // already on when drawn
        assertFalse(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, end - 3_000, end - 1));
    }

    @Test
    public void theLineLeavingOrEnteringTheTimeLineIsDrawn() {
        long edge = FROM + SPAN; // the right edge, within the second program
        assertTrue(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, edge - 1, edge));
        assertTrue(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, FROM - 1, FROM)); // coming in at the left
        assertFalse(GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, edge, edge + 60_000)); // off it all along
    }

    @Test
    public void theHighlightMovesOnlyToAnotherProgram() {
        long drawn = FROM + 10 * 60_000;
        assertFalse(GuideDrawing.cursorMoved(PROGRAMS, true, drawn, drawn));
        assertFalse(GuideDrawing.cursorMoved(PROGRAMS, true, drawn, drawn + 30 * 60_000)); // still the first program
        assertTrue(GuideDrawing.cursorMoved(PROGRAMS, true, drawn, FROM + HOUR)); // the second starts
        assertTrue(GuideDrawing.cursorMoved(PROGRAMS, true, FROM + HOUR, drawn)); // and back
        assertFalse(GuideDrawing.cursorMoved(null, true, drawn, FROM + HOUR)); // nothing listed: it goes round the whole row
    }

    @Test
    public void theHighlightMovesFromAProgramToTheGapAfterIt() {
        Guide.Program[] withGap = {
                new Guide.Program(FROM, FROM + HOUR, "News"),
                new Guide.Program(FROM + 2 * HOUR, FROM + 3 * HOUR, "Weather"),
        };
        assertTrue(GuideDrawing.cursorMoved(withGap, true, FROM + HOUR - 1, FROM + HOUR)); // News ends: the gap
        assertFalse(GuideDrawing.cursorMoved(withGap, true, FROM + HOUR, FROM + HOUR + 30 * 60_000)); // within the gap
        assertTrue(GuideDrawing.cursorMoved(withGap, true, FROM + HOUR + 1, FROM + 2 * HOUR)); // Weather starts
    }

    /**
     * Only the selected row draws the highlight, so ◀ and ▶ draw only that row again, not every row on screen. A
     * row is drawn when it becomes selected anyway (View.setSelected), with the highlight where it is then.
     */
    @Test
    public void theHighlightMovingRedrawsOnlyTheSelectedRow() {
        long drawn = FROM + 10 * 60_000;
        assertTrue("the selected row", GuideDrawing.cursorMoved(PROGRAMS, true, drawn, FROM + HOUR));
        assertFalse("a row without the highlight", GuideDrawing.cursorMoved(PROGRAMS, false, drawn, FROM + HOUR));
        assertFalse(GuideDrawing.cursorMoved(PROGRAMS, false, FROM + HOUR, drawn));
    }

    /**
     * Whether anything is on a row's time line, which decides whether the words about the gap are drawn (and so
     * whether they need working out): a program on at the left edge, or one starting before the right edge.
     */
    @Test
    public void aProgramIsInViewFromTheLeftEdgeToJustBeforeTheRightOne() {
        assertTrue("on at the left edge", GuideDrawing.anyInView(PROGRAMS, FROM, SPAN));
        assertTrue("the second only", GuideDrawing.anyInView(PROGRAMS, FROM + HOUR, SPAN));
        Guide.Program[] later = {new Guide.Program(FROM + SPAN, FROM + SPAN + HOUR, "Late film")};
        assertFalse("starts at the right edge", GuideDrawing.anyInView(later, FROM, SPAN));
        assertTrue("starts a minute before it", GuideDrawing.anyInView(later, FROM + 60_000, SPAN));
        Guide.Program[] over = {new Guide.Program(FROM - 2 * HOUR, FROM, "Over")};
        assertFalse("ended at the left edge", GuideDrawing.anyInView(over, FROM, SPAN));
        assertTrue("a second before", GuideDrawing.anyInView(over, FROM - 1_000, SPAN));
        Guide.Program[] gap = {new Guide.Program(FROM - 2 * HOUR, FROM - HOUR, "Before"),
                new Guide.Program(FROM + 3 * HOUR, FROM + 4 * HOUR, "After")};
        assertFalse("only a gap in view", GuideDrawing.anyInView(gap, FROM, SPAN));
        assertFalse(GuideDrawing.anyInView(null, FROM, SPAN));
        assertFalse(GuideDrawing.anyInView(new Guide.Program[0], FROM, SPAN));
    }

    @Test
    public void theHeadersClockTimesAreFormattedOncePerLeftEdge() {
        GuideDrawing cache = new GuideDrawing();
        List<Long> formatted = new ArrayList<>();
        java.util.function.LongFunction<String> label = t -> {
            formatted.add(t);
            return (t - FROM) / 60_000 + " min";
        };
        String[] first = cache.labels(FROM, 4, HOUR / 2, label);
        assertArrayEquals(new String[]{"0 min", "30 min", "60 min", "90 min"}, first);
        assertEquals(4, formatted.size());
        // Redrawn (the now line moved a pixel, a row was highlighted): the same edge, nothing formatted again.
        assertArrayEquals(first, cache.labels(FROM, 4, HOUR / 2, label));
        cache.labels(FROM, 4, HOUR / 2, label);
        assertEquals(4, formatted.size());
        // Scrolled half an hour later: the times along the top are new.
        assertArrayEquals(new String[]{"30 min", "60 min", "90 min", "120 min"}, cache.labels(FROM + HOUR / 2, 4, HOUR / 2, label));
        assertEquals(8, formatted.size());
    }

    /** A block too narrow for its title is left empty rather than say "P…" (owner, 2026-12-30). */
    @Test
    public void aTitleCutToAStubIsLeftOut() {
        String title = "Police Interceptors";
        org.junit.Assert.assertTrue(GuideDrawing.stub(title, "P\u2026"));
        org.junit.Assert.assertTrue(GuideDrawing.stub(title, "Pol\u2026"));
        org.junit.Assert.assertTrue("nothing fits", GuideDrawing.stub(title, ""));
        org.junit.Assert.assertFalse(GuideDrawing.stub(title, "Poli\u2026"));
        org.junit.Assert.assertFalse("a short title whole", GuideDrawing.stub("ER", "ER"));
        org.junit.Assert.assertFalse("two characters say a word", GuideDrawing.stub("\u65B0\u95FB\u8054\u64AD", "\u65B0\u95FB\u2026"));
    }

    /** A program's hours in its block (owner, 2026-12-31): AM or PM once where both have the same, wherever a language writes it. */
    @Test
    public void hoursSayAmOrPmOnce() {
        String[] english = {"AM", "PM"}, chinese = {"上午", "下午"};
        assertEquals("7:22–7:51 AM", GuideDrawing.hours("7:22 AM", "7:51 AM", english));
        assertEquals("the narrow space newer Androids write", "7:22–7:51\u202FPM", GuideDrawing.hours("7:22\u202FPM", "7:51\u202FPM", english));
        assertEquals("one of each", "11:30 AM–12:10 PM", GuideDrawing.hours("11:30 AM", "12:10 PM", english));
        assertEquals("before the time", "上午7:22–7:51", GuideDrawing.hours("上午7:22", "上午7:51", chinese));
        assertEquals("上午11:30–下午12:10", GuideDrawing.hours("上午11:30", "下午12:10", chinese));
        assertEquals("오전 7:22–7:51", GuideDrawing.hours("오전 7:22", "오전 7:51", new String[]{"오전", "오후"}));
        assertEquals("a clock of 24 hours", "19:22–19:51", GuideDrawing.hours("19:22", "19:51", english));
        assertEquals("a language with no words for them", "7:22–7:51", GuideDrawing.hours("7:22", "7:51", new String[]{"", ""}));
    }

    /** Owner (2026-12-31): "show the time range and time left if there's enough space, otherwise just show the time left". */
    @Test
    public void aProgramOnNowSaysBothWhereTheyFitElseHowLongIsLeft() {
        GuideDrawing.Wide letters = String::length; // a letter is one wide
        String hours = "7:00–8:00 AM", left = "55 min left", both = "7:00–8:00 AM  ·  55 min left"; // 12, 11 and 28 letters
        assertEquals(both, GuideDrawing.time(hours, left, 28, letters));
        assertEquals("never cut", left, GuideDrawing.time(hours, left, 27.9f, letters));
        assertEquals(left, GuideDrawing.time(hours, left, 11, letters));
        assertEquals("nothing rather than a part", "", GuideDrawing.time(hours, left, 10.9f, letters));
        assertEquals("a later one: its hours", hours, GuideDrawing.time(hours, "", 100, letters));
        assertEquals(hours, GuideDrawing.time(hours, "", 12, letters));
        assertEquals("", GuideDrawing.time(hours, "", 11.9f, letters));
    }

    /** With later hours in view the line for now is off the row, but a long program on now still says how long is left. */
    @Test
    public void aProgramOnNowReachingIntoLaterHoursIsDrawnByTheMinute() {
        long now = FROM - 30 * 60_000; // the first program is on, until an hour into the view
        assertFalse("within its minute", GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, now, now + 59_999));
        assertTrue("a minute less is left", GuideDrawing.nowMoved(PROGRAMS, FROM, SPAN, WIDTH, now, now + 60_000));
        assertFalse("it ends where the view starts", GuideDrawing.nowMoved(PROGRAMS, FROM + HOUR, SPAN, WIDTH, now, now + 60_000));
        assertFalse("the times over the rows", GuideDrawing.nowMoved(null, FROM, SPAN, WIDTH, now, now + 60_000));
        Guide.Program[] later = {PROGRAMS[1]};
        assertFalse("nothing on now", GuideDrawing.nowMoved(later, FROM, SPAN, WIDTH, now, now + 60_000));
    }

    /** Review of 2026-12-30: a character outside the first 65,536 counted for nothing, and its title was left out as a stub. */
    @Test
    public void aRareCharacterOfAnAsianTitleCountsAsAnyOther() {
        org.junit.Assert.assertFalse(GuideDrawing.stub("\uD842\uDFB7\u91CE\u5BB6\u306E", "\uD842\uDFB7\u91CE\u2026"));
        org.junit.Assert.assertTrue("one alone is a stub", GuideDrawing.stub("\uD842\uDFB7\u91CE\u5BB6\u306E", "\uD842\uDFB7\u2026"));
    }

    /** Review of 2026-12-30: the line stands at the start of its minute, and whether it runs through a title went by the second. */
    @Test
    public void theLineIsFaintWhereItIsDrawnNotWhereTheSecondIs() {
        long minute = FROM + 30 * 60_000; // two hours on 1,200 pixels: 10 a minute
        for (long second : new long[]{0, 30_000, 59_000}) {
            int left = GuideDrawing.nowLeft(FROM, 2 * 3_600_000L, 1200, minute + second, 1);
            org.junit.Assert.assertEquals("where the line begins", 299, left);
            org.junit.Assert.assertTrue("a title that ends under it", GuideDrawing.nowCrosses(left, 200, 300, 1));
            org.junit.Assert.assertFalse("one that begins where the second is", GuideDrawing.nowCrosses(left, 309, 400, 1));
            org.junit.Assert.assertFalse("one that ended before it", GuideDrawing.nowCrosses(left, 200, 290, 1));
        }
        org.junit.Assert.assertEquals("never cut off at the start of the rows", 0, GuideDrawing.nowLeft(FROM, 2 * 3_600_000L, 1200, FROM, 2));
    }
}
