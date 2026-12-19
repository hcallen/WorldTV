package app.worldtv;

import org.junit.Test;

import static org.junit.Assert.*;

/** The small helpers several parts of WorldTV share. */
public class SharedHelpersTest {
    @Test
    public void aTimeIsFreshOnlyWhenItIsntInTheFuture() {
        assertTrue("just now", Util.fresh(1_000, 1_000, 10));
        assertTrue("9 ms ago, of 10", Util.fresh(991, 1_000, 10));
        assertFalse("10 ms ago, of 10", Util.fresh(990, 1_000, 10));
        assertFalse("1 ms in the future", Util.fresh(1_001, 1_000, 10));
        assertFalse("never", Util.fresh(0, 1_000, 10));
    }

    /** iptv-org writes "UK" for the United Kingdom, whose ISO code is GB. */
    @Test
    public void aCountrysIsoCodeIsInCapitalsAndGbForUk() {
        assertEquals("GB", Util.isoCode("UK"));
        assertEquals("GB", Util.isoCode("uk"));
        assertEquals("GB", Util.isoCode("gb"));
        assertEquals("UA", Util.isoCode("ua"));
        assertEquals("a name is no code of its own", "", Util.isoCode(""));
        // What goes by it, with its own answer for no country.
        assertEquals("🇬🇧", Util.flag("uk"));
        assertEquals("🌐", Util.flag(null));
        assertEquals("🌐", Util.flag("INT"));
        assertEquals("United Kingdom", I18n.countryEnglish("uk"));
        assertEquals("", I18n.countryEnglish(null));
        assertEquals("", I18n.countryEnglish("GBR"));
        assertEquals("World", I18n.country("INT", "World"));
        assertEquals("Europe/London", PrimeTime.zone("uk"));
        assertNull(PrimeTime.zone(null));
        assertNull(PrimeTime.zone("INT"));
    }

    @Test
    public void aLinksServerIsReadInLowerCase() {
        assertEquals("logos.example", Util.host("https://Logos.EXAMPLE/a.png"));
        assertEquals("www.example.org", Util.host("http://www.example.org:8080/x?y"));
        assertNull("no server", Util.host("file:///sdcard/list.m3u"));
        assertNull("not a link", Util.host("logos.example/a.png"));
        assertEquals("shown without www.", "example.org", Customs.hostName("http://WWW.Example.org/live.m3u8"));
        assertEquals("a link naming no server is shown as it is", "not a link", Customs.hostName("not a link"));
    }

    @Test
    public void aLinesTextStartsAfterByteOrderMarksAndBlankSpace() {
        assertEquals(0, Util.textStart("#EXTM3U"));
        assertEquals(3, Util.textStart("\uFEFF \t#EXTM3U"));
        assertEquals("all blank", 2, Util.textStart(" \uFEFF"));
        assertEquals(0, Util.textStart(""));
    }

    @Test
    public void aThreadIsMadeWithItsNamePriorityAndKind() {
        Thread t = Util.thread(() -> { }, "wtv-test", Thread.MIN_PRIORITY, true);
        assertEquals("wtv-test", t.getName());
        assertEquals(Thread.MIN_PRIORITY, t.getPriority());
        assertTrue(t.isDaemon());
        assertEquals("not started", Thread.State.NEW, t.getState());
        assertFalse(Util.thread(() -> { }, "x", Thread.NORM_PRIORITY, false).isDaemon());
    }
}
