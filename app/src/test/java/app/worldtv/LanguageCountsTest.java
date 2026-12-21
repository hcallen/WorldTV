package app.worldtv;

import static org.junit.Assert.assertEquals;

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
