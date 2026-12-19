package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Preferences are written only when their value changes (owner, 2026-12-16; found in a review, 2026-12-18). */
public class PrefWritesTest {
    @Test
    public void aValueAlreadyStoredIsNotWrittenAgain() {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        assertTrue(PrefWrites.putIfChanged(prefs, "k", "a"));
        assertFalse("the same value again", PrefWrites.putIfChanged(prefs, "k", "a"));
        assertTrue(PrefWrites.putIfChanged(prefs, "k", "b"));
        assertEquals("b", prefs.getString("k", null));
        assertTrue("null removes it", PrefWrites.putIfChanged(prefs, "k", null));
        assertFalse(prefs.contains("k"));
        assertFalse("nothing to remove", PrefWrites.putIfChanged(prefs, "k", null));
        assertEquals(3, prefs.writes);
    }

    @Test
    public void radiosFiltersWriteOnlyWhatChanged() {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        RadioBrowse radio = new RadioBrowse(prefs);
        radio.country("FR");
        radio.genre("jazz");
        int was = prefs.writes;
        radio.country("FR"); // the globe's category chosen again for the same country
        radio.genre("jazz");
        assertEquals("the same country and genre again", was, prefs.writes);

        radio.clear();
        assertNull(radio.country());
        assertNull("France's genre went", prefs.getString("genre.FR", null));
        assertEquals("the country and France's genre: nothing for the worldwide one, none was kept", was + 2, prefs.writes);
        radio.clear();
        assertEquals("cleared again: nothing to write", was + 2, prefs.writes);
    }
}
