package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.TimeZone;

/** What Stats says over several days: streaks, months, the busiest day and the daily average, on a TV in New York. */
public class StatsDaysTest {
    private static final long MINUTE = 60_000;
    private final TimeZone before = TimeZone.getDefault();
    private final Stats stats = new Stats(new Fakes.MemoryPrefs());
    private final Channel channel = Fakes.channel("a", "A", "https://a.example/1"), station = Fakes.station("s");

    @Before
    public void inNewYork() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
    }

    @After
    public void asItWas() {
        Stats.clock = System::currentTimeMillis;
        TimeZone.setDefault(before);
    }

    /** It is this time on the TV. */
    private static void at(String local) {
        long time = LocalDateTime.parse(local).atZone(ZoneId.of("America/New_York")).toInstant().toEpochMilli();
        Stats.clock = () -> time;
    }

    /** Ten minutes watched on each of these days. */
    private void watchedOn(String... days) {
        for (String day : days) {
            at(day + "T20:00");
            stats.add(channel, null, null, 10 * MINUTE);
        }
    }

    @Test
    public void aStreakGoesOnAcrossNewYear() {
        watchedOn("2025-12-30", "2025-12-31", "2026-01-01", "2026-01-02");
        assertEquals(4, stats.currentStreak());
        assertEquals("ever", 4, stats.longestStreak(0));
        assertEquals("each year has its own days of it", 2, stats.longestStreak(2025));
        assertEquals(2, stats.longestStreak(2026));
    }

    /** The clocks go forward on 8 March 2026 (a day of 23 hours) and back on 1 November (one of 25). */
    @Test
    public void aStreakGoesOnWhenTheClocksChange() {
        watchedOn("2026-03-06", "2026-03-07", "2026-03-08", "2026-03-09");
        at("2026-03-09T00:30"); // 24 hours before this it was still 7 March
        assertEquals(4, stats.currentStreak());
        assertEquals(4, stats.longestStreak(0));
        assertEquals(10 * MINUTE, stats.averagePerActiveDay(4));

        watchedOn("2026-10-30", "2026-10-31", "2026-11-01", "2026-11-02", "2026-11-03");
        at("2026-11-01T23:30"); // 24 hours before this it was 1 November too
        assertEquals("30 and 31 October, 1 November", 3, stats.currentStreak());
        assertEquals(5, stats.longestStreak(0));
    }

    @Test
    public void aMissedDayEndsAStreak() {
        watchedOn("2026-05-01", "2026-05-02", "2026-05-03", "2026-05-05", "2026-05-06");
        at("2026-05-04T20:00");
        stats.add(channel, null, null, 9_999); // a moment short of a day watched
        at("2026-05-06T22:00");
        assertEquals(2, stats.currentStreak());
        assertEquals(3, stats.longestStreak(0));
    }

    @Test
    public void yesterdaysStreakCountsUntilTodayIsOver() {
        watchedOn("2026-05-01", "2026-05-02", "2026-05-03");
        at("2026-05-04T08:00");
        assertEquals("nothing watched yet today", 3, stats.currentStreak());
        stats.add(channel, null, null, 10 * MINUTE);
        assertEquals("and today", 4, stats.currentStreak());
        at("2026-05-06T00:01");
        assertEquals("a whole day without", 0, stats.currentStreak());
    }

    @Test
    public void eachMonthAddsUpItsOwnDaysOfThatYear() {
        watchedOn("2025-12-31", "2026-01-01", "2026-01-31", "2026-12-31");
        at("2026-01-31T23:59");
        stats.add(station, null, null, 5 * MINUTE);
        List<long[]> months = stats.monthlySeries(2026);
        assertEquals(12, months.size());
        for (int m = 0; m < 12; m++) {
            assertEquals("TV in month " + (m + 1), m == 0 ? 20 * MINUTE : m == 11 ? 10 * MINUTE : 0, months.get(m)[0]);
            assertEquals("radio in month " + (m + 1), m == 0 ? 5 * MINUTE : 0, months.get(m)[1]);
        }
        assertEquals("the year before", 10 * MINUTE, stats.monthlySeries(2025).get(11)[0]);
    }

    @Test
    public void theBusiestDayIsTheOneWithMostTimeOfThatYear() {
        watchedOn("2025-12-31", "2025-12-31", "2025-12-31", "2026-02-10", "2026-02-12");
        stats.add(station, null, null, MINUTE); // TV and radio together
        watchedOn("2026-02-14");
        assertEquals("2026-02-12", stats.busiestDay(2026));
        assertEquals(11 * MINUTE, stats.dayTotal("2026-02-12"));
        assertEquals("2025-12-31", stats.busiestDay(2025));
        assertNull("nothing that year", stats.busiestDay(2024));
        at("2024-06-01T12:00");
        stats.add(channel, null, null, 9_999);
        assertNull("too little for a day watched", stats.busiestDay(2024));
    }

    @Test
    public void theDailyAverageLeavesOutDaysWithoutAnything() {
        watchedOn("2026-05-01", "2026-05-08", "2026-05-08", "2026-05-08", "2026-05-10");
        at("2026-05-09T20:00");
        stats.add(channel, null, null, 9_999);
        at("2026-05-10T21:00");
        assertEquals("the 8th and the 10th, of the last 7 days", 20 * MINUTE, stats.averagePerActiveDay(7));
        assertEquals("only today", 10 * MINUTE, stats.averagePerActiveDay(1));
        assertEquals("and the 1st, of the last 10", 50 * MINUTE / 3, stats.averagePerActiveDay(10));
    }
}
