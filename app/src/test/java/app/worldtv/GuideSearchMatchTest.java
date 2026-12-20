package app.worldtv;

import org.junit.Test;

import static org.junit.Assert.*;

/** What the Guide's search finds: which titles have what was typed in them, and which of a stream's programs that is. */
public class GuideSearchMatchTest {
    private static final long NOW = 1_797_202_800_000L, HOUR = 60 * 60_000L;

    private static boolean has(String title, String typed) {
        return Channel.has(title, Channel.norm(typed));
    }

    @Test
    public void aTitleIsFoundByAnyPartOfItWhateverTheCase() {
        assertTrue(has("Football Tonight", "football"));
        assertTrue("typed in capitals", has("football tonight", "FOOTBALL"));
        assertTrue("in the middle", has("The Late News", "late n"));
        assertTrue("at the end", has("Evening News", "news"));
        assertTrue("the whole title", has("News", "news"));
        assertTrue("after a start that only looked right", has("Nenews", "news"));
        assertTrue("digits and signs", has("24/7: Live!", "/7: l"));
        assertFalse(has("Football Tonight", "tennis"));
        assertFalse("only its beginning is there", has("Foot", "football"));
        assertFalse("cut off at the end", has("Evening New", "news"));
        assertFalse("a sign 32 places from another isn't its small letter", has("a@b", "a`b"));
        assertFalse(has("", "news"));
    }

    @Test
    public void accentsAndOtherScriptsAreFoundAsChannelNamesAre() {
        assertTrue("typed without the accent", has("Télé Matin", "tele"));
        assertTrue("typed with one the title hasn't", has("Cafe Society", "café"));
        assertTrue("Greek capitals", has("ΕΙΔΗΣΕΙΣ", "ειδήσεις"));
        assertTrue("Japanese", has("夜のニュース", "ニュース"));
        assertFalse(has("夜のニュース", "news"));
    }

    private static Guide.Program program(int from, int to, String title) {
        return new Guide.Program(NOW + from * HOUR, NOW + to * HOUR, title);
    }

    @Test
    public void theFirstProgramThatIsntOverIsFound() {
        Guide.Program[] p = {program(-3, -2, "News"), program(-2, 0, "News at noon"), program(0, 1, "Cooking"),
                program(1, 2, "Evening News"), program(2, 3, "News")};
        assertSame("not those that ended, also just now", p[3], Guide.find(p, "news", NOW));
        assertSame("the one on now", p[2], Guide.find(p, "cook", NOW));
        assertSame("one that began earlier and is still on", p[1], Guide.find(p, "noon", NOW - 1));
        assertNull(Guide.find(p, "tennis", NOW));
        assertNull("all over", Guide.find(p, "news", NOW + 3 * HOUR));
        assertNull("not loaded", Guide.find((Guide.Program[]) null, "news", NOW));
    }
}
