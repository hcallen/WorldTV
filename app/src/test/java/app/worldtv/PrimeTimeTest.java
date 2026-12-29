package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.time.ZoneId;

/** Which countries are in prime time (owner, 2026-12-19): 8 to 11 PM there, or the hours chosen. */
public class PrimeTimeTest {
    @After
    public void asItWas() {
        PrimeClock.reset();
    }

    @Test
    public void itIsFromEightToElevenInTheEveningThere() {
        PrimeClock.at("2026-12-19T18:59:59Z"); // 19:59:59 in Paris
        assertFalse(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-19T19:00:00Z");
        assertTrue(PrimeTime.now("FR"));
        assertFalse("19:00 in London", PrimeTime.now("UK"));
        PrimeClock.at("2026-12-19T21:59:59Z");
        assertTrue(PrimeTime.now("FR"));
        assertTrue("iptv-org's code for the United Kingdom", PrimeTime.now("UK"));
        assertTrue("the radio directory's", PrimeTime.now("GB"));
        PrimeClock.at("2026-12-19T22:00:00Z"); // 23:00 in Paris
        assertFalse(PrimeTime.now("FR"));
        assertTrue(PrimeTime.now("UK"));
    }

    @Test
    public void summerTimeAndHalfHourZonesCount() {
        PrimeClock.at("2026-07-01T18:00:00Z"); // 20:00 in Paris in summer, 19:00 in winter
        assertTrue(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-19T14:29:00Z"); // 19:59 in India, 20:14 in Nepal
        assertFalse(PrimeTime.now("IN"));
        assertTrue(PrimeTime.now("NP"));
        PrimeClock.at("2026-12-19T14:30:00Z");
        assertTrue(PrimeTime.now("IN"));
    }

    /** A country with several time zones goes by the one most of its people live in. */
    @Test
    public void bigCountriesGoByWhereMostPeopleLive() {
        PrimeClock.at("2026-12-20T01:00:00Z"); // 20:00 in New York and Toronto, 17:00 in Los Angeles, 21:30 in Newfoundland
        assertTrue(PrimeTime.now("US"));
        assertTrue(PrimeTime.now("CA"));
        PrimeClock.at("2026-12-20T04:30:00Z"); // 23:30 in New York, 20:30 in Los Angeles
        assertFalse(PrimeTime.now("US"));
        PrimeClock.at("2026-12-19T17:30:00Z"); // 20:30 in Moscow, 19:30 in Kaliningrad
        assertTrue(PrimeTime.now("RU"));
        PrimeClock.at("2026-12-19T09:00:00Z"); // 20:00 in Sydney, 17:00 in Perth
        assertTrue(PrimeTime.now("AU"));
        PrimeClock.at("2026-12-19T23:00:00Z"); // 20:00 in São Paulo, 21:00 on Noronha
        assertTrue(PrimeTime.now("BR"));
    }

    /** The TV's own country is in prime time when the TV's clock says so, wherever most of the others live. */
    @Test
    public void theTvsOwnCountryGoesByTheTvsClock() {
        PrimeClock.at("2026-12-20T05:30:00Z"); // 21:30 in Los Angeles, 00:30 in New York
        assertFalse(PrimeTime.now("US"));
        PrimeTime.home("US", "America/Los_Angeles");
        assertTrue(PrimeTime.now("US"));
        PrimeClock.at("2026-12-20T01:30:00Z"); // 17:30 and 20:30
        assertFalse(PrimeTime.now("US"));
        assertTrue("the others stay as they are", PrimeTime.now("CA"));
        PrimeTime.home("001", "Etc/UTC"); // a TV set to no country's time
        assertTrue(PrimeTime.now("US"));
        assertFalse(PrimeTime.now("001"));
    }

    @Test
    public void anyRangeCanBeChosen() {
        PrimeClock.at("2026-12-19T23:30:00Z"); // 00:30 in Paris
        assertFalse(PrimeTime.now("FR"));
        PrimeTime.range(22 * 60, 2 * 60); // past midnight
        assertTrue(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-19T20:59:00Z"); // 21:59
        assertFalse(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-19T21:00:00Z");
        assertTrue(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-20T01:00:00Z"); // 02:00
        assertFalse(PrimeTime.now("FR"));
        PrimeTime.range(6 * 60 + 30, 9 * 60); // the morning, from half past
        PrimeClock.at("2026-12-19T05:29:00Z");
        assertFalse(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-19T05:30:00Z");
        assertTrue(PrimeTime.now("FR"));
        PrimeTime.range(20 * 60, 20 * 60); // the whole day
        assertTrue(PrimeTime.now("FR"));
        PrimeClock.at("2026-12-19T18:59:00Z");
        assertTrue(PrimeTime.now("FR"));
    }

    @Test
    public void whatHasNoCountryIsNeverInPrimeTime() {
        PrimeTime.range(0, 0); // all day, everywhere
        assertTrue(PrimeTime.now("XK"));
        assertFalse(PrimeTime.now(null));
        assertFalse(PrimeTime.now(""));
        assertFalse(PrimeTime.now("INT"));
        assertNull(PrimeTime.zone("INT"));
        assertNull(PrimeTime.zone("*")); // the All countries row
    }

    /**
     * Countries that have changed their hours lately are right on a TV that doesn't know of it: Kazakhstan was an hour
     * ahead on the TiVo. This computer's own rules are newer, so it is also checked that they aren't the ones used.
     */
    @Test
    public void countriesThatChangedTheirHoursAreRight() {
        // 20:00 there, winter and summer: the minute before it isn't prime time yet, and now it is.
        for (String day : new String[]{"2027-01-15T", "2027-07-15T"}) {
            for (String country : new String[]{"KZ 15:00", "MA 20:00", "PY 23:00", "JO 17:00", "IR 16:30", "MX 02:00", "SY 17:00", "TR 17:00", "VE 00:00"}) {
                String[] c = country.split(" ");
                assertTrue(country + " goes by the TV's rules", PrimeTime.zone(c[0]).startsWith("GMT"));
                PrimeClock.at(day + c[1] + ":00Z");
                assertTrue(day + country, PrimeTime.now(c[0]));
                long start = PrimeTime.clock.getAsLong();
                PrimeTime.clock = () -> start - 60_000;
                assertFalse(day + country + ", a minute before", PrimeTime.now(c[0]));
            }
        }
    }

    /** An unknown name would silently be UTC. */
    @Test
    public void everyZoneIsARealOne() {
        assertTrue(PrimeTime.zones().size() > 200);
        for (String zone : PrimeTime.zones()) assertTrue(zone, zone.matches("GMT[+-]\\d\\d:\\d\\d") || ZoneId.getAvailableZoneIds().contains(zone));
        assertEquals("Europe/Paris", PrimeTime.zone("fr"));
    }

    /** Looked at again as each quarter hour starts; a timer a moment early comes back right after it, not a quarter later. */
    @Test
    public void theNextLookIsWhenAQuarterHourStarts() {
        PrimeClock.at("2026-12-19T19:00:00Z");
        assertEquals(15 * 60_000, PrimeTime.untilNextStep());
        PrimeClock.at("2026-12-19T19:10:00Z");
        assertEquals(5 * 60_000, PrimeTime.untilNextStep());
        PrimeClock.at("2026-12-19T19:14:59.990Z");
        assertEquals(1000, PrimeTime.untilNextStep());
    }

    /** Held ▲ ▼ on the start or end went straight to the first or last time where the clock has 24 hours: all one "letter". */
    @Test
    public void timesAreNotJumpedThroughByLetter() {
        java.util.List<String[]> times = new java.util.ArrayList<>(), names = new java.util.ArrayList<>();
        for (int hour = 0; hour < 24; hour++) {
            String time = (hour < 10 ? "0" : "") + hour + ":00";
            times.add(new String[]{"", time, time});
            String name = (char) ('A' + hour) + "land";
            names.add(new String[]{"", name, name});
        }
        org.junit.Assert.assertEquals(-1, MainActivity.lettersFrom(times, 0));
        org.junit.Assert.assertEquals("names still are", 0, MainActivity.lettersFrom(names, 0));
    }
}
