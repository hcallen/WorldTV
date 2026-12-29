package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** How many channels each broadcast language would list: as many as choosing it shows (Codex, 2026-12-20). */
public class LanguageCountsTest {
    private static Channel speaking(String id, String... languages) {
        Channel c = Fakes.channel(id, id, "http://s/" + id);
        c.languages = languages;
        return c;
    }

    /**
     * Prime time puts the copies of a stream together. The one that plays may be among them: it is listed in every
     * language still (found by the audit of 2026-12-29: French lost it once the English one had a copy).
     */
    @Test
    public void whatPlaysCountsInEveryLanguageAlsoWhenItHasACopy() {
        Channel plays = speaking("en1", "en"), copy = speaking("en2", "de"), french = speaking("fr1", "fr");
        copy.sources.clear();
        copy.sources.addAll(plays.sources);
        MainActivity.RadioBase base = new MainActivity.RadioBase();
        base.start("p:US,FR");
        base.add("p:US,FR", Arrays.asList(copy, french));
        assertEquals(java.util.Collections.emptySet(), base.copies());
        base.add("p:US,FR", Arrays.asList(plays));
        java.util.Set<String> copies = base.copies();
        assertEquals("a page more, looked at again", java.util.Collections.singleton(plays.sources.get(0).url), copies);
        assertTrue("gone through once", copies == base.copies());

        MainActivity.Channels once = new MainActivity.EachStreamOnce(base.stations.values(), copies, c -> true, plays);
        int[] total = {0};
        Map<String, Integer> counts = MainActivity.languageCounts(once, total, plays);
        assertEquals("one for the two copies", 2, total[0]);
        assertEquals("the French one, and the one playing", 2, (int) counts.get("fr"));
        assertEquals(1, (int) counts.get("en"));
        assertEquals("its copy's language, not counted twice", 1, (int) counts.get("de"));

        // The copy alone gets through: what plays isn't listed, and counts nowhere.
        counts = MainActivity.languageCounts(new MainActivity.EachStreamOnce(base.stations.values(), copies, c -> c != plays, plays), new int[1], plays);
        assertEquals(1, (int) counts.get("fr"));

        base.start("p:US");
        assertEquals("another list's", java.util.Collections.emptySet(), base.copies());
    }

    /**
     * An English channel plays, and stays listed whatever language is chosen: French lists it with the French one,
     * so French counts two; English, which it is, counts it once.
     */
    @Test
    public void whatPlaysCountsInEveryLanguageItIsListedIn() {
        Channel english = speaking("en1", "en"), french = speaking("fr1", "fr"), both = speaking("enfr", "EN", "fr");
        List<Channel> all = Arrays.asList(english, french, both);
        int[] total = {0};
        Map<String, Integer> counts = MainActivity.languageCounts(all::forEach, total, english);
        assertEquals(3, total[0]);
        assertEquals("English: itself and the one speaking both", 2, (int) counts.get("en"));
        assertEquals("French: the two that speak it, and the one playing", 3, (int) counts.get("fr"));

        // Nothing kept, or what is kept isn't among them (another country's): only what speaks it.
        total[0] = 0;
        counts = MainActivity.languageCounts(all::forEach, total, null);
        assertEquals(2, (int) counts.get("fr"));
        counts = MainActivity.languageCounts(Arrays.asList(french, both)::forEach, new int[1], english);
        assertEquals(2, (int) counts.get("fr"));
        assertEquals(1, (int) counts.get("en"));
    }
}
