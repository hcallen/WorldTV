package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

/**
 * Stats counts what adds up to ten seconds, the same threshold as a time watched (owner, 2026-12-18: it was a
 * minute here): in its lists of channels, stations, streams and countries, and for a day to be a day watched.
 */
public class StatsThresholdTest {
    private static Channel in(String country, Channel c) {
        c.country = country;
        return c;
    }

    private static List<String> names(List<Stats.Play> plays) {
        List<String> out = new ArrayList<>();
        for (Stats.Play p : plays) out.add(p.entry.name + (p.url == null ? "" : " " + p.url.substring(p.url.lastIndexOf('/') + 1)));
        return out;
    }

    @Test
    public void whatWasPlayedForTenSecondsIsListedAndLessIsNot() {
        String one = "https://tv.example/s/one", two = "https://tv.example/s/two";
        Channel short9 = in("FR", Fakes.channel("short", "Short", "https://tv.example/short"));
        Channel ten = in("DE", Fakes.channel("ten", "Ten", "https://tv.example/ten"));
        Channel streams = in("IT", Fakes.channel("streams", "Streams", one, two));
        Channel station = Fakes.station("nine");
        Stats st = new Stats(new Fakes.MemoryPrefs());
        st.add(short9, null, null, 9_999);
        st.add(ten, null, null, 10_000);
        st.add(streams, one, "One", 4_000);  // too little of this stream by itself
        st.add(streams, two, "Two", 25_000);
        st.add(station, null, null, 9_000);

        assertEquals("the channels watched: not the one a moment short of ten seconds", 2, st.count(false));
        assertEquals("no station was listened to for ten seconds", 0, st.count(true));
        assertEquals("longest first; each stream by itself", java.util.Arrays.asList("Streams two", "Ten"), names(st.plays(false, 0, 10)));
        assertTrue(st.plays(true, 0, 10).isEmpty());
        int year = Calendar.getInstance().get(Calendar.YEAR);
        assertEquals("this year's too", java.util.Arrays.asList("Streams two", "Ten"), names(st.plays(false, year, 10)));

        List<String> countries = new ArrayList<>();
        for (Map.Entry<String, Long> c : st.countriesBy(0, 10, null)) countries.add(c.getKey() + " " + c.getValue());
        assertEquals("the countries watched: all of a channel's streams together", java.util.Arrays.asList("IT 29000", "DE 10000"), countries);

        // Six seconds more of the station: fifteen in all.
        st.add(station, null, null, 6_000);
        assertEquals(1, st.count(true));
        assertEquals(java.util.Arrays.asList("FM nine"), names(st.plays(true, 0, 10)));
    }

    @Test
    public void aDayWithTenSecondsIsADayWatched() {
        int year = Calendar.getInstance().get(Calendar.YEAR);
        Channel c = Fakes.channel("day", "Day", "https://tv.example/day");
        Stats st = new Stats(new Fakes.MemoryPrefs());
        st.add(c, null, null, 9_999);
        assertEquals("under ten seconds today", 0, st.activeDays(year));
        assertEquals(0, st.currentStreak());
        assertEquals(0, st.longestStreak(0));
        assertEquals(0, st.averagePerActiveDay(7));

        st.add(c, null, null, 1);
        assertEquals("ten seconds today", 1, st.activeDays(year));
        assertEquals(1, st.currentStreak());
        assertEquals(1, st.longestStreak(0));
        assertEquals(1, st.longestStreak(year));
        assertEquals(10_000, st.averagePerActiveDay(7));
    }
}
