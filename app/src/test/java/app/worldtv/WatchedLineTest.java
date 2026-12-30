package app.worldtv;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Test;

/** The line under the preview that says how often and how long what plays was watched (owner, 2026-12-18). */
public class WatchedLineTest {
    /** Owner (2026-12-30): "159 min left" was hard to read: hours from the first one on, a full hour without "0 min". */
    @Test
    public void whatIsLeftIsToldInHoursFromAnHourOn() {
        assertEquals("1 min left", MainActivity.timeLeft(1));
        assertEquals("59 min left", MainActivity.timeLeft(59));
        assertEquals("1 h left", MainActivity.timeLeft(60));
        assertEquals("1 h 1 min left", MainActivity.timeLeft(61));
        assertEquals("2 h 39 min left", MainActivity.timeLeft(159));
    }

    @After
    public void english() {
        I18n.set("en");
    }

    /** Owner (2026-12-18): the time first, said as watched or, for a station, listened; then how many times. */
    @Test
    public void itSaysTheTimeWatchedOrListenedThenTheTimesAndNothingForWhatWasNeverWatched() {
        I18n.set("en");
        assertEquals("", MainActivity.watchedLine(false, 0, 0));
        assertEquals("played a few seconds, not yet a time watched", "", MainActivity.watchedLine(false, 0, 8_000));
        assertEquals("just short of ten seconds in all", "", MainActivity.watchedLine(false, 0, 9_999));
        // The time alone: watched for that long before times were counted, or only ever for a few seconds at a time.
        assertEquals("Watched under a minute", MainActivity.watchedLine(false, 0, 10_000));
        assertEquals("Listened 3 h 20 min", MainActivity.watchedLine(true, 0, 200 * 60_000));
        // The times alone, before the time adds up to ten seconds: then they start the line.
        assertEquals("under ten seconds is no time to say", "Once", MainActivity.watchedLine(false, 1, 9_999));
        assertEquals("3 times", MainActivity.watchedLine(true, 3, 5_000));
        assertEquals("Watched under a minute  ·  once", MainActivity.watchedLine(false, 1, 12_000));
        assertEquals("Watched 1 min  ·  once", MainActivity.watchedLine(false, 1, 90_000));
        assertEquals("Watched 59 min  ·  2 times", MainActivity.watchedLine(false, 2, 59 * 60_000 + 59_000));
        assertEquals("Watched 3 h 20 min  ·  12 times", MainActivity.watchedLine(false, 12, 200 * 60_000));
        // A station is listened to, not watched.
        assertEquals("Listened 5 min  ·  once", MainActivity.watchedLine(true, 1, 5 * 60_000));
        assertEquals("Listened 26 h 0 min  ·  40 times", MainActivity.watchedLine(true, 40, 26 * 60 * 60_000));
    }

    @Test
    public void itIsSaidInTheMenuLanguage() {
        I18n.set("de");
        assertEquals("1 Std. 5 Min. gesehen  ·  3-mal", MainActivity.watchedLine(false, 3, 65 * 60_000));
        assertEquals("unter einer Minute gehört  ·  einmal", MainActivity.watchedLine(true, 1, 30_000));
        assertEquals("Einmal", MainActivity.watchedLine(true, 1, 0));
        I18n.set("ja");
        assertEquals("10 分視聴  ·  3 回", MainActivity.watchedLine(false, 3, 10 * 60_000));
        I18n.set("el");
        assertEquals("Μία φορά", MainActivity.watchedLine(false, 1, 0));
    }
}
