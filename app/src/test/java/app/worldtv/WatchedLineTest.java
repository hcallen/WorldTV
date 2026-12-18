package app.worldtv;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Test;

/** The line under the preview that says how often and how long what plays was watched (owner, 2026-12-18). */
public class WatchedLineTest {
    @After
    public void english() {
        I18n.set("en");
    }

    @Test
    public void itSaysTheTimesThenTheTimeAndNothingForWhatWasNeverWatched() {
        I18n.set("en");
        assertEquals("", MainActivity.watchedLine(false, 0, 0));
        assertEquals("played a few seconds, not yet a time watched", "", MainActivity.watchedLine(false, 0, 8_000));
        assertEquals("just short of ten seconds in all", "", MainActivity.watchedLine(false, 0, 9_999));
        // The time alone: watched for that long before times were counted, or only ever for a few seconds at a time.
        assertEquals("under a minute", MainActivity.watchedLine(false, 0, 10_000));
        assertEquals("3 h 20 min", MainActivity.watchedLine(true, 0, 200 * 60_000));
        assertEquals("under ten seconds is no time to say", "Watched once", MainActivity.watchedLine(false, 1, 9_999));
        assertEquals("Watched once  ·  under a minute", MainActivity.watchedLine(false, 1, 12_000));
        assertEquals("Watched once  ·  1 min", MainActivity.watchedLine(false, 1, 90_000));
        assertEquals("Watched 2 times  ·  59 min", MainActivity.watchedLine(false, 2, 59 * 60_000 + 59_000));
        assertEquals("Watched 12 times  ·  3 h 20 min", MainActivity.watchedLine(false, 12, 200 * 60_000));
        // A station is played, not watched.
        assertEquals("Played once  ·  5 min", MainActivity.watchedLine(true, 1, 5 * 60_000));
        assertEquals("Played 40 times  ·  26 h 0 min", MainActivity.watchedLine(true, 40, 26 * 60 * 60_000));
    }

    @Test
    public void itIsSaidInTheMenuLanguage() {
        I18n.set("de");
        assertEquals("3-mal gesehen  ·  1 Std. 5 Min.", MainActivity.watchedLine(false, 3, 65 * 60_000));
        assertEquals("Einmal gehört  ·  unter einer Minute", MainActivity.watchedLine(true, 1, 30_000));
        I18n.set("ja");
        assertEquals("3回視聴  ·  10 分", MainActivity.watchedLine(false, 3, 10 * 60_000));
    }
}
