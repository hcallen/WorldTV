package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;

/**
 * The globe's info panel never covers the country it picks: the country is centred, and zoomed to fit, in the part of
 * the globe the panel leaves free (with the larger type the panel takes the top left ~44% of the screen, and Finland,
 * Lithuania and the United States used to end up under it). Real countries from the real TV catalog.
 */
@RunWith(AndroidJUnit4.class)
public class GlobeCoverTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    @Test
    public void theChosenCountryIsDrawnBesideTheInfoPanel() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FI"));
            assertTrue("the globe never turned to Finland", Reach.waitFor(scenario, a -> {
                Object g = Reach.call(a, "globeCountry");
                return (boolean) Reach.call(a, "globeShowing") && g != null && ((Group) g).id.equals("FI");
            }, 60_000));
            try {
                checkBeside(scenario, "globeCard");
                // Opened from Stats, the list of countries you've tuned in to stands down the left side instead.
                scenario.onActivity(a -> {
                    ((View) Reach.field(a, "globeCard")).setVisibility(View.GONE);
                    ((View) Reach.field(a, "exploredPanel")).setVisibility(View.VISIBLE);
                });
                checkBeside(scenario, "exploredPanel");
            } finally {
                scenario.onActivity(a -> {
                    ((View) Reach.field(a, "exploredPanel")).setVisibility(View.GONE);
                    ((View) Reach.field(a, "globeCard")).setVisibility(View.VISIBLE);
                });
                scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
            }
        }
    }

    /**
     * Changing countries, the globe zooms in only so far (owner, 2026-12-21: it went in too close): at most 3.5 times
     * for a small country (it was 7), and Germany with the land around it (it was 5 times). Real countries.
     */
    @Test
    public void changingCountriesTheGlobeDoesntZoomInTooFar() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            StringBuilder zooms = new StringBuilder();
            double[] most = {0}, germany = {0};
            for (String code : new String[]{"LU", "SG", "BE", "CH", "DE", "GB", "JP", "IT", "FR"}) {
                scenario.onActivity(a -> {
                    GlobeView globe = (GlobeView) Reach.field(a, "globe");
                    globe.selectCode(code, false);
                    if (globe.selected() == null || !globe.selected().code.equals(code)) return; // not on this TV's list
                    double zoom = (double) Reach.field(globe, "zoom");
                    zooms.append(code).append(' ').append(String.format(java.util.Locale.ROOT, "%.2f", zoom)).append("  ");
                    most[0] = Math.max(most[0], zoom);
                    if (code.equals("DE")) germany[0] = zoom;
                });
            }
            android.util.Log.i("GlobeZoom", zooms.toString());
            assertTrue("no country to turn to: " + zooms, most[0] > 0 && germany[0] > 0);
            assertTrue("zoomed in too far: " + zooms, most[0] <= 3.5);
            assertTrue("Germany zoomed in too far: " + zooms, germany[0] <= 2.6);
            scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
        }
    }

    /** The globe's zoom once it has stopped turning. */
    private static double settledZoom(ActivityScenario<MainActivity> scenario) {
        assertTrue("the globe never stopped turning", Reach.waitFor(scenario,
                a -> !(boolean) Reach.call(Reach.field(a, "globe"), "turning"), 10_000));
        return Reach.read(scenario, a -> (double) Reach.field(Reach.field(a, "globe"), "zoom"));
    }

    private static String globeKeys(ActivityScenario<MainActivity> scenario) {
        // As read: the keys' own spaces are no-break ones.
        return Reach.read(scenario, a -> ((android.widget.TextView) Reach.field(a, "globeKeys")).getText().toString())
                .replaceAll("[\\s\\u00A0\\u2007\\u202F]+", " ");
    }

    /**
     * Hold OK on the globe brings the country three times as close, and again back out (owner, 2026-12-21); the keys say
     * which it does next. A close-up stays for the next country, until the globe closes. A press still opens the
     * country. With All countries there is nothing to zoom to: no key for it.
     */
    @Test
    public void holdingOkZoomsInAndOut() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "DE"));
            assertTrue("the globe never turned to Germany", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null
                    && ((GlobeView) Reach.field(a, "globe")).selected().code.equals("DE"), 60_000));
            scenario.onActivity(a -> ((View) Reach.field(a, "globe")).requestFocus());
            double far = settledZoom(scenario);
            assertTrue(globeKeys(scenario), globeKeys(scenario).contains("Hold OK") && globeKeys(scenario).contains("Zoom in"));
            Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            double close = settledZoom(scenario);
            assertEquals("three times as close", far * 3, close, 0.01);
            assertTrue(globeKeys(scenario), globeKeys(scenario).contains("Zoom out"));
            assertTrue("Hold OK opened the country", Reach.read(scenario, a -> (boolean) Reach.call(a, "globeShowing")));
            // The next country is close up too.
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("FR", true));
            double franceClose = settledZoom(scenario);
            // A small country closer still (owner, 2026-12-21): past three times the usual 3.5 it used to stop at.
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("LU", true));
            double luxembourg = settledZoom(scenario);
            assertTrue("Luxembourg close up: " + luxembourg, luxembourg > 3 * 3.5 && luxembourg <= 3 * 7);
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("FR", true));
            settledZoom(scenario);
            Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            double franceFar = settledZoom(scenario);
            assertEquals("France was close up as well", franceFar * 3, franceClose, 0.01);
            assertTrue(globeKeys(scenario), globeKeys(scenario).contains("Zoom in"));
            // Close up again, then closed and opened: the usual distance.
            Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(franceFar * 3, settledZoom(scenario), 0.01);
            scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
            assertTrue("the globe never opened again", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 60_000));
            assertEquals("opened close up", franceFar, settledZoom(scenario), 0.01);
            // All countries: nothing to zoom to, no key for it, and holding OK does nothing.
            scenario.onActivity(a -> {
                ((View) Reach.field(a, "globe")).requestFocus();
                ((GlobeView) Reach.field(a, "globe")).selectNone(false);
            });
            assertTrue(globeKeys(scenario), Reach.waitFor(scenario, a -> !((android.widget.TextView) Reach.field(a, "globeKeys")).getText().toString().contains("Zoom"), 3_000));
            double whole = settledZoom(scenario);
            Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("All countries zoomed", whole, settledZoom(scenario), 0.001);
            assertTrue("Hold OK left the globe", Reach.read(scenario, a -> (boolean) Reach.call(a, "globeShowing")));
            // A press still opens what is chosen: here every country, in Search & browse.
            Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER, 0); // a press: down and up at once
            assertTrue("OK didn't open the list", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing"), 5_000));
        }
    }

    /**
     * With time zones on, no other country's time covers the chosen country, and its own sits centred on it when it
     * fits there without covering a border; where it would, it goes right beside the country instead (owner,
     * 2026-12-21). Countries of one time zone, small to large, at the usual distance and close up, so both happen.
     * Real countries and times.
     */
    @Test
    public void noTimeCoversTheChosenCountry() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "DE"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            scenario.onActivity(a -> {
                ((View) Reach.field(a, "globe")).requestFocus();
                android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "globeFilterRow");
                Reach.call(a, "toggleGlobeZones", row.getChildAt(row.getChildCount() - 1)); // Time zones on
            });
            try {
                assertTrue("no times", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(Reach.field(a, "globe"), "timeLabels")).isEmpty(), 10_000));
                int[] centred = {0}, beside = {0};
                for (boolean close : new boolean[]{false, true}) {
                    for (String code : new String[]{"DE", "FR", "GB", "LU", "ZA"}) {
                        scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode(code, false));
                        settledZoom(scenario);
                        android.os.SystemClock.sleep(500); // drawn at least once there
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                        scenario.onActivity(a -> {
                            GlobeView globe = (GlobeView) Reach.field(a, "globe");
                            String where = code + (close ? " close up" : "") + " at " + Reach.field(globe, "zoom");
                            android.graphics.Region country = (android.graphics.Region) Reach.field(globe, "chosenArea");
                            android.graphics.RectF bounds = (android.graphics.RectF) Reach.field(globe, "chosenBounds");
                            float[] placed = (float[]) Reach.field(globe, "placed");
                            int n = (int) Reach.field(globe, "placedCount"), stride = 6;
                            assertFalse(where + ": the country isn't drawn", country.isEmpty());
                            assertTrue(where + ": no time shows", n >= stride);
                            if (code.equals("ZA")) { // Lesotho, inside South Africa, has borders of its own: not a place for South Africa's time
                                float[] lesotho = globe.onScreenNow(((java.util.Map<String, GlobeView.Country>) Reach.field(globe, "byCode")).get("LS"));
                                assertTrue(where + ": Lesotho isn't in view", lesotho[2] > 0 && country.getBounds().contains((int) lesotho[0], (int) lesotho[1]));
                                assertFalse(where + ": Lesotho counts as South Africa", country.contains((int) lesotho[0], (int) lesotho[1]));
                            }
                            // Where it is drawn is where it is: the middle of Germany is Germany's (not worked out from the labels).
                            float[] centre = globe.selectedOnScreen();
                            if (code.equals("DE")) assertTrue(where + ": its middle isn't part of it", country.contains((int) centre[0], (int) centre[1]));
                            // Its outline is asked about the times near it only, not about every time on the globe at every
                            // frame (2026-12-21 audit): around Luxembourg, a handful of neighbours.
                            int asks = (int) Reach.field(globe, "outlineAsks");
                            if (code.equals("LU") && !close) assertTrue(where + ": its outline was asked about " + asks + " times of " + n / stride + " shown", asks <= 8);
                            for (int o = stride; o < n; o += stride) {
                                assertFalse(where + ": another's time over the country at " + placed[o] + "," + placed[o + 1],
                                        box(placed[o], placed[o + 1], placed[o + 4], placed[o + 5], 0).op(country, android.graphics.Region.Op.INTERSECT));
                            }
                            // Its own comes first: on the country's middle when that box is clear of every border by the
                            // white outline's width, else right beside the country and off it.
                            float density = a.getResources().getDisplayMetrics().density, border = 2 * density;
                            float[] middle = globe.selectedOnScreen();
                            float x = placed[0], y = placed[1], halfW = placed[4], halfH = placed[5];
                            boolean fits = !box(middle[0], middle[1], halfW, halfH, border).op(country, android.graphics.Region.Op.DIFFERENCE);
                            if (Math.abs(x - middle[0]) < 1 && Math.abs(y - middle[1]) < 1) {
                                assertTrue(where + ": its own time is on the country but over a border", fits);
                                centred[0]++;
                            } else {
                                assertFalse(where + ": its own time went beside the country though it fits on it", fits);
                                assertFalse(where + ": its own time is beside the country but over it",
                                        box(x, y, halfW, halfH, 0).op(country, android.graphics.Region.Op.INTERSECT));
                                float gapX = Math.max(Math.max(bounds.left - x, x - bounds.right), 0), gapY = Math.max(Math.max(bounds.top - y, y - bounds.bottom), 0);
                                assertTrue(where + ": its own time is far from it: " + x + "," + y + " vs " + bounds,
                                        gapX <= halfW + 8 * density && gapY <= halfH + 8 * density);
                                beside[0]++;
                            }
                        });
                    }
                    if (!close) Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER); // close up for the second round
                }
                assertTrue("no country's own time was centred on it", centred[0] > 0);
                assertTrue("no country's own time went beside it", beside[0] > 0);
            } finally {
                scenario.onActivity(a -> {
                    android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "globeFilterRow");
                    Reach.call(a, "toggleGlobeZones", row.getChildAt(row.getChildCount() - 1)); // off again, as it was
                });
            }
        }
    }

    /**
     * A wide time ("11:57 AM") doesn't leave the time zone beside it without its own (owner, 2026-12-25): the United
     * States' Mountain time was missing for as long as the Pacific's had two digits for its hour. At every hour of the
     * day each of the chosen country's four time zones side by side has its time, on it, and no two times touch. The
     * app's own globe beside its card, as on the TV; real time zones.
     */
    @Test
    public void aWideTimeLeavesTheTimeZoneBesideItItsOwn() {
        String[] ids = {"America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles"};
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            scenario.onActivity(a -> {
                ((View) Reach.field(a, "globe")).requestFocus();
                android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "globeFilterRow");
                Reach.call(a, "toggleGlobeZones", row.getChildAt(row.getChildCount() - 1)); // Time zones on
            });
            try {
                assertTrue("no times", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(Reach.field(a, "globe"), "timeLabels")).isEmpty(), 10_000));
                settledZoom(scenario); // closer, for the time zones
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                for (int hour = 0; hour < 24; hour++) {
                    long now = java.time.Instant.parse(String.format(java.util.Locale.ROOT, "2026-12-25T%02d:57:00Z", hour)).toEpochMilli();
                    scenario.onActivity(a -> {
                        GlobeView globe = (GlobeView) Reach.field(a, "globe");
                        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US);
                        PrimeTime.clock = () -> now;
                        globe.setTimes(format); // as the app writes them where the clock has 12 hours, told anew for this hour
                        List<String> seen = new java.util.ArrayList<>();
                        List<float[]> where = new java.util.ArrayList<>();
                        globe.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)) {
                            @Override
                            public void drawText(String text, float x, float y, android.graphics.Paint paint) {
                                seen.add(text);
                                where.add(new float[]{x, y});
                            }
                        });
                        GlobeView.Country us = globe.selected();
                        assertEquals("US", us.code);
                        float[] view = globe.onScreenNow(us);
                        double l0 = Math.toRadians((double) Reach.field(globe, "viewLon")), p0 = Math.toRadians((double) Reach.field(globe, "viewLat"));
                        for (String id : ids) {
                            GlobeView.Zone zone = null;
                            for (GlobeView.Zone z : us.zones) if (z.id.equals(id)) zone = z;
                            assertTrue(id + " isn't one of the US's time zones", zone != null);
                            float[] p = (float[]) Reach.call(globe, "onScreen", zone.lx, zone.ly, zone.lz, view[4], view[5], view[6],
                                    (float) Math.cos(l0), (float) Math.sin(l0), (float) Math.cos(p0), (float) Math.sin(p0));
                            float x = p[0], y = p[1];
                            format.setTimeZone(java.util.TimeZone.getTimeZone(id));
                            String time = format.format(new java.util.Date(now));
                            boolean there = false;
                            for (int i = 0; i < seen.size() && !there; i++) {
                                there = seen.get(i).equals(time) && Math.hypot(where.get(i)[0] - x, where.get(i)[1] - y) < 40;
                            }
                            assertTrue(id + " has no " + time + " at " + x + "," + y + ": " + seen, there);
                        }
                        float[] placed = (float[]) Reach.field(globe, "placed");
                        int n = (int) Reach.field(globe, "placedCount"), stride = 6;
                        // Each is drawn with round ends: a line as long as its straight part, as thick as it is high.
                        for (int i = 0; i < n; i += stride) {
                            for (int j = i + stride; j < n; j += stride) {
                                float straight = placed[i + 4] - placed[i + 5] + placed[j + 4] - placed[j + 5];
                                double apart = Math.hypot(Math.max(0, Math.abs(placed[i] - placed[j]) - straight), placed[i + 1] - placed[j + 1]);
                                assertTrue(time(now) + ": the times at " + placed[i] + "," + placed[i + 1] + " and " + placed[j] + "," + placed[j + 1] + " touch",
                                        apart > placed[i + 5] + placed[j + 5]);
                            }
                        }
                    });
                }
            } finally {
                Reach.resetPrimeTime();
                scenario.onActivity(a -> {
                    android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "globeFilterRow");
                    Reach.call(a, "toggleGlobeZones", row.getChildAt(row.getChildCount() - 1)); // off again, as it was
                });
            }
        }
    }

    private static String time(long utc) {
        return java.time.Instant.ofEpochMilli(utc).toString();
    }

    /** A label's box on screen around x, y, grown by margin on every side. */
    private static android.graphics.Region box(float x, float y, float halfW, float halfH, float margin) {
        return new android.graphics.Region((int) Math.floor(x - halfW - margin), (int) Math.floor(y - halfH - margin),
                (int) Math.ceil(x + halfW + margin), (int) Math.ceil(y + halfH + margin));
    }

    /** Turns to Finland, Lithuania and the United States, and checks each is drawn clear of panelField. */
    private static void checkBeside(ActivityScenario<MainActivity> scenario, String panelField) {
        for (String code : new String[]{"FI", "LT", "US"}) {
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode(code, true));
            // Settled: the turn has ended and the panel (whose chips follow the country) has been laid out.
            String settled = Reach.waitForQuiet(() -> Reach.read(scenario, a -> {
                GlobeView globe = (GlobeView) Reach.field(a, "globe");
                GlobeView.Country c = globe.selected();
                float[] at = globe.selectedOnScreen();
                View panel = (View) Reach.field(a, panelField);
                return c == null || at == null ? null
                        : c.code + Arrays.toString(at) + new Rect(panel.getLeft(), panel.getTop(), panel.getRight(), panel.getBottom());
            }), 1000, 10_000);
            assertNotNull(code + ": the globe never settled", settled);
            scenario.onActivity(a -> {
                GlobeView globe = (GlobeView) Reach.field(a, "globe");
                View panel = (View) Reach.field(a, panelField);
                assertTrue(code + " is the one chosen", globe.selected().code.equals(code));
                assertTrue(panelField + " shows", panel.isShown() && panel.getWidth() > 0);
                // The panel and the globe share a parent: its bounds in the globe's pixels.
                Rect covered = new Rect(panel.getLeft() - globe.getLeft(), panel.getTop() - globe.getTop(),
                        panel.getRight() - globe.getLeft(), panel.getBottom() - globe.getTop());
                float[] at = globe.selectedOnScreen();
                float x = at[0], y = at[1], fit = at[3];
                String where = panelField + ": " + code + " drawn at " + Arrays.toString(at) + ", panel " + covered;
                assertTrue(where + ": on the near side", at[2] > 0);
                assertTrue(where + ": its centre is on screen", x >= 0 && x <= globe.getWidth() && y >= 0 && y <= globe.getHeight());
                assertTrue(where + ": its centre is under the panel", !covered.contains((int) x, (int) y));
                // The circle it's zoomed to fill stays clear of the panel too, so the whole country shows.
                float dx = Math.max(Math.max(covered.left - x, 0), x - covered.right);
                float dy = Math.max(Math.max(covered.top - y, 0), y - covered.bottom);
                assertTrue(where + ": the country reaches under the panel", Math.hypot(dx, dy) >= fit);
                if (code.equals("US")) { // zoomed out all the way: the globe itself stays beside the panel, on screen
                    float cx = at[4], r = at[6];
                    assertTrue(where + ": the globe runs off the screen or under the panel",
                            cx + r <= globe.getWidth() + 1 && cx - r >= covered.right - 1);
                }
            });
        }
    }
}
