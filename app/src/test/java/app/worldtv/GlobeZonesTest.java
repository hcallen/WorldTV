package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import app.worldtv.GlobeView.Country;
import app.worldtv.GlobeView.Zone;

import org.json.JSONArray;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The time zones inside the countries that span several (assets/timezones.json), as the globe reads them. */
public class GlobeZonesTest {
    private static final Map<String, Country> COUNTRIES = new HashMap<>();

    @BeforeClass
    public static void load() throws Exception {
        JSONArray a = read("countries.json"), zones = read("timezones.json");
        for (int i = 0; i < a.length(); i++) COUNTRIES.put(a.getJSONObject(i).getString("c"), GlobeView.country(a.getJSONObject(i)));
        for (int i = 0; i < zones.length(); i++) GlobeView.setZones(COUNTRIES.get(zones.getJSONObject(i).getString("c")), zones.getJSONObject(i));
    }

    private static JSONArray read(String name) throws Exception {
        return new JSONArray(new String(Files.readAllBytes(new File("src/main/assets/" + name).toPath()), StandardCharsets.UTF_8));
    }

    /** Places with the zone they are in: those with no summer time by their hours from UTC, as since 2026. */
    private static final String[] PLACES = {
            "US Paterson -74.2 40.9 America/New_York", "US Atlanta -84.4 33.7 America/New_York", "US Chicago -87.7 41.8 America/Chicago",
            "US Dallas -96.8 32.8 America/Chicago", "US Nashville -86.8 36.2 America/Chicago", "US Knoxville -83.9 36.0 America/New_York",
            "US Denver -105.0 39.7 America/Denver", "US El Paso -106.3 31.8 America/Denver", "US Boise -116.2 43.6 America/Denver",
            "US Phoenix -112.1 33.4 GMT-07:00", "US Los Angeles -118.2 34.1 America/Los_Angeles", "US Las Vegas -115.1 36.2 America/Los_Angeles",
            "US Seattle -122.2 47.5 America/Los_Angeles", "US Anchorage -149.7 61.2 America/Anchorage", "US Hilo -155.2 19.7 GMT-10:00",
            "CA Toronto -79.4 43.8 America/Toronto", "CA Saint-Jerome -74.0 45.8 America/Toronto", "CA Halifax -63.6 44.8 America/Halifax",
            "CA Gander -54.6 48.9 America/St_Johns", "CA Winnipeg -97.1 49.9 GMT-05:00", "CA Regina -104.6 50.4 GMT-06:00",
            "CA Calgary -114.1 51.0 GMT-06:00", "CA Kamloops -120.3 50.7 GMT-07:00", "CA Whitehorse -135.1 60.7 GMT-07:00",
            "MX Mexico City -99.1 19.4 GMT-06:00", "MX Cancun -87.0 21.0 GMT-05:00", "MX Hermosillo -110.9 29.1 GMT-07:00",
            "MX Mexicali -115.4 32.5 America/Tijuana", "BR Brasilia -47.9 -15.8 GMT-03:00", "BR Manaus -60.0 -3.0 GMT-04:00",
            "BR Rio Branco -67.9 -10.0 GMT-05:00", "RU Moscow 37.6 55.8 GMT+03:00", "RU Kaliningrad 20.8 54.7 GMT+02:00",
            "RU Samara 50.3 53.2 GMT+04:00", "RU Yekaterinburg 60.6 56.8 GMT+05:00", "RU Omsk 73.4 55.0 GMT+06:00",
            "RU Novosibirsk 82.9 55.0 GMT+07:00", "RU Irkutsk 104.3 52.4 GMT+08:00", "RU Yakutsk 129.7 62.0 GMT+09:00",
            "RU Khabarovsk 135.3 48.6 GMT+10:00", "RU Magadan 150.8 59.8 GMT+11:00", "RU Anadyr 176.9 64.9 GMT+12:00",
            "AU Canberra 149.1 -35.3 Australia/Sydney", "AU Toowoomba 151.9 -27.6 GMT+10:00", "AU Adelaide 138.8 -34.9 Australia/Adelaide",
            "AU Alice Springs 133.9 -23.7 GMT+09:30", "AU Perth 116.1 -32.0 GMT+08:00", "ID Bandung 107.6 -6.9 GMT+07:00",
            "ID Palangkaraya 113.9 -2.2 GMT+07:00", "ID Makassar 119.7 -5.1 GMT+08:00", "ID Wamena 138.9 -4.1 GMT+09:00",
            "MN Ulaanbaatar 106.9 47.9 GMT+08:00", "MN Khovd 91.6 48.0 GMT+07:00", "CD Kikwit 18.8 -5.0 GMT+01:00",
            "CD Lubumbashi 27.5 -11.6 GMT+02:00", "CL Santiago -70.7 -33.5 America/Santiago", "CL Coyhaique -72.1 -45.6 GMT-03:00",
            "ES Madrid -3.7 40.4 Europe/Madrid", "ES Tenerife -16.6 28.3 Atlantic/Canary", "EC Quito -78.5 -0.2 GMT-05:00",
            "EC Isabela -91.1 -0.8 GMT-06:00",
    };

    @Test
    public void placesAreInTheirTimeZone() {
        List<String> wrong = new ArrayList<>();
        for (String place : PLACES) {
            String[] p = place.split(" ");
            int n = p.length;
            Country c = COUNTRIES.get(p[0]);
            String zone = zoneAt(c, Double.parseDouble(p[n - 3]), Double.parseDouble(p[n - 2]));
            if (!p[n - 1].equals(zone)) wrong.add(place + ": " + zone);
        }
        assertEquals(new ArrayList<String>(), wrong);
    }

    /** The zone drawn at a place: the last one whose land covers it, else the country's first; null outside the country. */
    private static String zoneAt(Country c, double lon, double lat) {
        if (!covers(c.px, c.py, c.pz, lon, lat)) return null;
        String zone = c.zones[0].id;
        for (Zone z : c.zones) if (covers(z.px, z.py, z.pz, lon, lat)) zone = z.id;
        return zone;
    }

    private static boolean covers(float[][] px, float[][] py, float[][] pz, double lon, double lat) {
        for (int r = 0; r < px.length; r++) {
            boolean in = false;
            for (int k = 0, j = px[r].length - 1; k < px[r].length; j = k++) {
                double x1 = lon(px[r][k], py[r][k]), y1 = lat(pz[r][k]), x2 = lon(px[r][j], py[r][j]), y2 = lat(pz[r][j]);
                if (y1 > lat != y2 > lat && lon < (x2 - x1) * (lat - y1) / (y2 - y1) + x1) in = !in;
            }
            if (in) return true;
        }
        return false;
    }

    private static double lon(double x, double y) {
        return Math.toDegrees(Math.atan2(y, x));
    }

    private static double lat(double z) {
        return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, z))));
    }

    /** Names that even Android 7's rules have: all of them older than Android. */
    private static final List<String> KNOWN = java.util.Arrays.asList("America/New_York", "America/Chicago", "America/Denver",
            "America/Los_Angeles", "America/Anchorage", "America/Adak", "America/Toronto", "America/Halifax", "America/St_Johns",
            "America/Tijuana", "America/Santiago", "Australia/Sydney", "Australia/Adelaide", "Europe/Madrid", "Europe/Lisbon",
            "Atlantic/Canary", "Atlantic/Azores", "Pacific/Auckland", "Pacific/Chatham");

    /** Each time is written within its own zone, and each zone's clock is one every TV knows or its plain hours. */
    @Test
    public void everyZoneIsKnownAndHasItsTimeOnIt() {
        int countries = 0;
        for (Country c : COUNTRIES.values()) {
            if (c.zones == null) continue;
            countries++;
            assertTrue(c.code, c.zones.length > 1);
            for (Zone z : c.zones) {
                assertTrue(z.id, z.id.matches("GMT[+-]\\d\\d:\\d\\d") || KNOWN.contains(z.id));
                assertEquals(c.code + " " + z.id + "'s time", z.id, zoneAt(c, lon(z.lx, z.ly), lat(z.lz)));
            }
            for (String day : new String[]{"2026-12-19T12:00:00Z", "2026-07-01T12:00:00Z"}) {
                assertEquals(c.code + ": the zone most people live in comes first", minutes(PrimeTime.zone(c.code), day), minutes(c.zones[0].id, day));
            }
        }
        assertEquals(15, countries);
        assertNull("France has one", COUNTRIES.get("FR").zones);
    }

    /** Where two zones inside a country meet, summer and winter, another time is another colour. */
    @Test
    public void zonesThatMeetHaveAnotherColour() {
        List<String> wrong = new ArrayList<>();
        int borders = 0;
        for (Country c : COUNTRIES.values()) {
            if (c.zones == null) continue;
            assertNotNull(c.between);
            for (int[] two : c.between) {
                borders++;
                for (String day : new String[]{"2026-12-19T12:00:00Z", "2026-07-01T12:00:00Z"}) {
                    int one = minutes(c.zones[two[0]].id, day), other = minutes(c.zones[two[1]].id, day);
                    if (one != other && GlobeView.zoneFill(one) == GlobeView.zoneFill(other)) wrong.add(c.code + " " + one + " " + other);
                }
            }
        }
        assertTrue(borders + " borders", borders > 30);
        assertEquals(new ArrayList<String>(), wrong);
    }

    /**
     * The 49th parallel is one edge, 28 degrees long, drawn straight: the zones' points on it are on that straight line,
     * not up to a degree beside it, where a strip of the country's main colour showed along the border.
     */
    @Test
    public void zonesReachLongStraightBorders() {
        double[] from = at(-122.79, 48.99), to = at(-95.16, 48.99);
        for (String code : new String[]{"US", "CA"}) {
            int on = 0;
            for (Zone z : COUNTRIES.get(code).zones) {
                for (int r = 0; r < z.px.length; r++) {
                    for (int k = 0; k < z.px[r].length; k++) {
                        double lon = lon(z.px[r][k], z.py[r][k]);
                        double[] p = {z.px[r][k], z.py[r][k], z.pz[r][k]};
                        // Its ends are corners of the country's own; the line rises to 49.85 degrees halfway.
                        if (lon < -122.7 || lon > -95.3 || lat(p[2] / length(p)) < 48.9 || lat(p[2] / length(p)) > 49.9) continue;
                        if (length(p) > 0.99999) { // a place beside it
                            assertTrue(code + " " + z.id + " at " + lon + " is on the parallel", Math.abs(lat(p[2]) - 48.99) > 0.015);
                            continue;
                        }
                        double[] a = minus(p, from), b = minus(to, from);
                        double[] cross = {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
                        assertEquals(code + " " + z.id + " at " + lon, 0, length(cross) / length(b), 1e-3);
                        on++;
                    }
                }
            }
            assertTrue(code + ": " + on, on >= 4); // two zones' borders end on it at least, each in both zones
        }
    }

    private static double[] at(double lon, double lat) {
        double lo = Math.toRadians(lon), la = Math.toRadians(lat);
        return new double[]{Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la)};
    }

    private static double[] minus(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static double length(double[] a) {
        return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
    }

    private static int minutes(String zone, String day) {
        return java.util.TimeZone.getTimeZone(zone).getOffset(java.time.Instant.parse(day).toEpochMilli()) / 60_000;
    }
}
