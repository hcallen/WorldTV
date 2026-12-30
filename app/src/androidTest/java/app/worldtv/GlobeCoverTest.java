package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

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
        zones = Reach.keep(Reach.prefs("worldtv_state"), "globeZones");
        Reach.prefs("worldtv_state").edit().remove("globeZones").commit(); // off: each test that needs them turns them on
    }

    private Runnable zones;

    @org.junit.After
    public void putTimeZonesBack() {
        PrimeTime.clock = System::currentTimeMillis; // set by some of the tests
        zones.run();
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

    /** Owner (2026-12-29): the card "stays the same size when moving through all the filters", and on the way there from the globe. */
    @Test
    public void theCardKeepsItsSizeAlongTheFilters() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FI"));
            assertTrue("the globe never came", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 60_000));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            android.graphics.Rect on = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "globeCard")));
            int filters = Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildCount());
            assertTrue("country, category, language, prime time, clear and time zones at least: " + filters, filters >= 6);
            java.util.Set<Integer> widths = new java.util.HashSet<>();
            for (int i = 0; i < filters; i++) {
                final int at = i;
                scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(at).requestFocus());
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                widths.add(Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(at).getWidth()));
                assertEquals("on filter " + at, on, Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "globeCard"))));
            }
            assertTrue("the highlighted ones open with names of other lengths: " + widths, widths.size() > 1);
        }
    }

    /** Owner (2026-12-29): "▲ ▼ Go to globe" didn't work and shouldn't be so: only ▼ goes there, from every filter, with it on or off, a country chosen or none, TV and Radio. */
    @Test
    public void downAloneGoesFromEveryFilterToTheGlobe() {
        Runnable putBack = Reach.keep(Reach.prefs("worldtv_state"), "primeOnly", "addedOnly", "globeZones", "browseCountry", "radioCountry", "last");
        StringBuilder wrong = new StringBuilder();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (boolean radio : new boolean[]{false, true}) {
                scenario.onActivity(a -> Reach.call(a, "switchMode", radio));
                if (radio) assertTrue("no countries with stations", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
                scenario.onActivity(a -> Reach.call(a, "showGlobe", "FI"));
                assertTrue("the globe never came, radio " + radio, Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 60_000));
                for (boolean none : new boolean[]{false, true}) {
                    if (none) scenario.onActivity(a -> Reach.call(a, "clearGlobeFilters"));
                    List<String> tags = Reach.read(scenario, a -> Reach.chipTags((ViewGroup) Reach.field(a, "globeFilterRow")));
                    for (String tag : tags) {
                        for (boolean ok : new boolean[]{false, true}) {
                            if (ok && !Arrays.asList("added", "prime", "zones").contains(tag)) continue;
                            for (int key : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN}) {
                                String step = (radio ? "radio" : "tv") + (none ? ", all countries, " : ", Finland, ") + tag + (ok ? " after OK, " : ", ") + (key == KeyEvent.KEYCODE_DPAD_UP ? "up" : "down");
                                if (Reach.read(scenario, a -> Reach.chip(a, "globeFilterRow", tag) == null)) continue;
                                scenario.onActivity(a -> Reach.chip(a, "globeFilterRow", tag).requestFocus());
                                if (ok) Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                                String says = globeKeys(scenario);
                                Reach.press(key);
                                boolean goes = key == KeyEvent.KEYCODE_DPAD_DOWN, there = goes ? Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 1_500)
                                        : !Reach.read(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus());
                                String then = globeKeys(scenario);
                                if (!there || !says.contains("▼ Go to globe") || then.contains("Go to globe") == goes) {
                                    wrong.append("\n").append(step).append(there ? "" : goes ? ": not on the globe" : ": on the globe").append("; said ").append(says).append("; then ").append(then);
                                }
                            }
                        }
                    }
                }
                scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
            }
            Reach.tv(scenario);
        } finally {
            putBack.run();
        }
        assertEquals("", wrong.toString());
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
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            double franceUsual = settledZoom(scenario);
            scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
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
            // Close up as well, but as near as Germany was, without zooming for it (owner, 2026-12-30).
            assertTrue("France was close up as well: " + franceClose + ", far " + franceFar, franceClose > 2 * franceFar && franceClose < 6.1 * franceFar);
            assertTrue(globeKeys(scenario), globeKeys(scenario).contains("Zoom in"));
            // Close up again, then closed and opened: the usual distance.
            Reach.hold(android.view.KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals(franceFar * 3, settledZoom(scenario), 0.01);
            scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
            assertTrue("the globe never opened again", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 60_000));
            assertEquals("not opened at the usual distance", franceUsual, settledZoom(scenario), 0.01);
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
     * With time zones on, no other country's time covers the chosen country. Its own sits on its middle, where it was
     * before it was chosen (owner, 2026-12-30: "I don't like that the timezone for the country I select moves"); only one too
     * small for a time has it right beside it, and keeps it there close up. Countries of one time zone, small to large, at the
     * usual distance and close up, so both happen.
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
                    for (String code : new String[]{"DE", "FR", "GB", "LU", "ZA", "IR", "IQ"}) {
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
                            // Its own comes first: on the country's middle, for Luxembourg beside the country and off it. Close
                            // up Luxembourg comes from another country, so it is large enough from the start.
                            float density = a.getResources().getDisplayMetrics().density;
                            float[] middle = globe.selectedOnScreen();
                            float x = placed[0], y = placed[1], halfW = placed[4], halfH = placed[5];
                            boolean fits = !code.equals("LU") || close;
                            if (Math.abs(x - middle[0]) < 1 && Math.abs(y - middle[1]) < 1) {
                                assertTrue(where + ": its own time is over the country, which is too small for it", fits);
                                centred[0]++;
                            } else {
                                assertFalse(where + ": its own time moved off the country", fits);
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
     * Owner (2026-12-30): "I don't like that the timezone for the country I select moves". Iran's time is on Iran while
     * Iraq is chosen, and at every moment of the turn to Iran and after it; it used to jump under the country. Luxembourg,
     * too small for one, has it beside it at every moment of coming close up too.
     */
    @Test
    public void theChosenCountrysTimeStaysWhereItWas() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "IQ"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            scenario.onActivity(a -> {
                ((View) Reach.field(a, "globe")).requestFocus();
                android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "globeFilterRow");
                Reach.call(a, "toggleGlobeZones", row.getChildAt(row.getChildCount() - 1)); // Time zones on
            });
            try {
                assertTrue("no times", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(Reach.field(a, "globe"), "timeLabels")).isEmpty(), 10_000));
                settledZoom(scenario);
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                // Always the same moment, 9:27 PM in Iraq and 9:57 PM in Iran: from 10 PM in Iraq on, its own time is so wide
                // that Iran's has no room beside it (found 2026-12-30, as this test passed at 10:25 and failed at 11:20).
                long evening = java.time.Instant.parse("2026-12-30T18:27:00Z").toEpochMilli();
                scenario.onActivity(a -> {
                    PrimeTime.clock = () -> evening;
                    ((GlobeView) Reach.field(a, "globe")).setTimes(new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US));
                });
                assertTrue("Iran has no time before it is chosen", Reach.read(scenario, a -> timeOn((GlobeView) Reach.field(a, "globe"), "IR")));
                scenario.onActivity(a -> {
                    GlobeView globe = (GlobeView) Reach.field(a, "globe");
                    globe.selectCode("IR", true);
                    timeOn(globe, "IR"); // its first frame starts its time
                    for (int ms = 0; ms < GlobeView.TURN_MS; ms += 20) { // each step of the turn, however slow the TV draws
                        Reach.set(globe, "turnStart", android.view.animation.AnimationUtils.currentAnimationTimeMillis() - ms);
                        assertTrue("it isn't turning", globe.turning());
                        assertTrue("Iran's time moved off it on the way, after " + ms + " ms", timeOn(globe, "IR"));
                    }
                });
                settledZoom(scenario);
                assertTrue("Iran's time moved off it once there", Reach.read(scenario, a -> timeOn((GlobeView) Reach.field(a, "globe"), "IR")));

                scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("LU", false));
                settledZoom(scenario);
                assertFalse("Luxembourg is too small for a time", Reach.read(scenario, a -> timeOn((GlobeView) Reach.field(a, "globe"), "LU")));
                scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).toggleCloseUp());
                for (int i = 0; i < 40; i++) {
                    assertFalse("Luxembourg's time jumped onto it", Reach.read(scenario, a -> timeOn((GlobeView) Reach.field(a, "globe"), "LU")));
                }
            } finally {
                scenario.onActivity(a -> {
                    android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "globeFilterRow");
                    Reach.call(a, "toggleGlobeZones", row.getChildAt(row.getChildCount() - 1)); // off again, as it was
                });
            }
        }
    }

    /** Whether a time lies on this country's middle in a frame drawn now. */
    private static boolean timeOn(GlobeView globe, String code) {
        globe.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)));
        float[] at = globe.onScreenNow(((java.util.Map<String, GlobeView.Country>) Reach.field(globe, "byCode")).get(code));
        float[] placed = (float[]) Reach.field(globe, "placed");
        for (int o = 0; o < (int) Reach.field(globe, "placedCount"); o += 6) {
            if (Math.hypot(placed[o] - at[0], placed[o + 1] - at[1]) < 20) return true;
        }
        return false;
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
                PrimeClock.reset();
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
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode(code, !code.equals("US"))); // at once: at its own zoom, not the one before's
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
                if (code.equals("US")) { // chosen by itself, zoomed out all the way: the globe itself stays beside the panel, on screen
                    float cx = at[4], r = at[6];
                    assertTrue(where + ": the globe runs off the screen or under the panel",
                            cx + r <= globe.getWidth() + 1 && cx - r >= covered.right - 1);
                }
            });
        }
    }

    /** Close up, going on to a country alike zooms no more than it does from farther away (review of 2026-12-30: 1.7 times closer at the first hop after a large country). */
    @Test
    public void theFirstHopCloseUpIsSteadyToo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "RU"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            settledZoom(scenario);
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("DE", true));
            settledZoom(scenario);
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).toggleCloseUp());
            double germany = settledZoom(scenario);
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("PL", true));
            assertEquals("Poland is as large", germany, settledZoom(scenario), 0.25 * germany);
            // From a small one, which comes closer, to an ordinary one: nothing zooms.
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("LU", true));
            double luxembourg = settledZoom(scenario);
            assertTrue("Luxembourg comes closer: " + luxembourg, luxembourg > 1.3 * germany);
            scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode("DE", true));
            assertEquals("Germany after it", luxembourg, settledZoom(scenario), 0.01);
            scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
        }
    }

    /** Hold OK comes three times as close as the globe was, and Hold OK again goes back to just there (review of 2026-12-30), also at a zoom kept from the country before. */
    @Test
    public void theCloseUpGoesBackToWhereItWas() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "CH"));
            assertTrue("the globe never showed", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                    && ((GlobeView) Reach.field(a, "globe")).selected() != null, 60_000));
            settledZoom(scenario);
            for (String code : new String[]{"FR", "ES"}) {
                scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).selectCode(code, true));
                double far = settledZoom(scenario);
                scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).toggleCloseUp());
                assertEquals(code + " close up", 3 * far, settledZoom(scenario), 0.01);
                scenario.onActivity(a -> ((GlobeView) Reach.field(a, "globe")).toggleCloseUp());
                assertEquals(code + " out again", far, settledZoom(scenario), 0.001);
            }
            scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
        }
    }
}
