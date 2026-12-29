package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Drawing the globe, on the real map at a TV's 1920×1080: a few dozen path draws a frame at most, every kind of
 * country keeps its own colour, and enclaves (Lesotho inside South Africa, the Vatican inside Italy) show.
 *
 * The screen's GPU renderer draws every scene as the software canvas the other checks read does.
 *
 * With the instrumentation argument globeBench=<tag> it also times frames in each scene (software and with the GPU
 * renderer) and saves each scene as a PNG named after the tag, to compare the looks before and after a change;
 * globeScene=<name> keeps to one scene.
 */
@RunWith(AndroidJUnit4.class)
public class GlobeDrawTest {

    private static final int W = 1920, H = 1080;
    /** Countries left dark (no channels) in these scenes: Lesotho and the Vatican are enclaves of lit countries. */
    private static final List<String> EMPTY = Arrays.asList("AQ", "LS", "VA", "GL", "EH", "TF", "FK", "SJ", "KP", "TD", "MN");
    /** The countries you've tuned in to, most first, as Stats opens the globe with them. */
    private static final List<String> EXPLORED = Arrays.asList("FR", "BR", "JP", "DE", "IN", "CA", "AU", "ZA", "MX", "IT", "NG", "SE");

    /** A scene: a chosen country (or none), or a free view (lon, lat, zoom) as in the middle of a hop. */
    private static final class Scene {
        final String name, code;
        final double lon, lat, zoom;
        final boolean ranks;
        /** With the time in each country, as with the globe's Time zones pill. */
        boolean times;

        static Scene withTimes(String name, String code) {
            return new Scene(name, code, false).withTimes();
        }

        Scene withTimes() {
            times = true;
            return this;
        }

        Scene(String name, String code, boolean ranks) {
            this(name, code, 0, 0, 0, ranks);
        }

        Scene(String name, String code, double lon, double lat, double zoom, boolean ranks) {
            this.name = name;
            this.code = code;
            this.lon = lon;
            this.lat = lat;
            this.zoom = zoom;
            this.ranks = ranks;
        }
    }

    private static final Scene[] SCENES = {
            new Scene("us-zoomed-out", "US", false),
            new Scene("luxembourg-zoomed-in", "LU", false),
            new Scene("switzerland", "CH", false),
            new Scene("horizon-asia", "CN", 100, 30, 1, false),
            new Scene("mid-hop-europe-africa", "IT", 15, 25, 2.5, false),
            new Scene("explored-from-stats", "FR", true),
            new Scene("lesotho-enclave", "ZA", 28, -29.5, 7, false),
            new Scene("lesotho-beside-botswana", "BW", 28, -29.5, 7, false),
            Scene.withTimes("times-brazil", "BR"),
            Scene.withTimes("times-luxembourg", "LU"),
            Scene.withTimes("times-united-states", "US"),
            Scene.withTimes("times-russia", "RU"),
    };

    private static GlobeView globe(Scene s) throws Exception {
        GlobeView g = new GlobeView(InstrumentationRegistry.getInstrumentation().getTargetContext());
        long t0 = SystemClock.elapsedRealtimeNanos();
        g.load(s.times);
        Log.i("GlobeDraw", String.format(java.util.Locale.ROOT, "load %.1f ms", (SystemClock.elapsedRealtimeNanos() - t0) / 1e6));
        Map<String, Group> lit = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<GlobeView.Country> all = (List<GlobeView.Country>) Reach.field(g, "countries");
        for (GlobeView.Country c : all) {
            if (!EMPTY.contains(c.code)) lit.put(c.code, new Group(Group.COUNTRY, c.code, c.name, 1));
        }
        g.setGroups(lit, s.times ? new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT) : null);
        if (s.ranks) {
            List<Map.Entry<String, Long>> ranking = new ArrayList<>();
            for (int i = 0; i < EXPLORED.size(); i++) ranking.add(new java.util.AbstractMap.SimpleEntry<>(EXPLORED.get(i), 3_600_000L * (20 - i)));
            g.setRanking(ranking);
        }
        g.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        g.layout(0, 0, W, H);
        g.selectCode(s.code, false);
        if (s.zoom > 0) {
            Reach.set(g, "viewLon", s.lon);
            Reach.set(g, "viewLat", s.lat);
            Reach.set(g, "zoom", s.zoom);
        }
        return g;
    }

    /** What another test left isn't used here, nor what one here sets elsewhere. */
    @Before
    @After
    public void primeTimeAsItIs() {
        PrimeClock.reset();
    }

    /** The globe without the times and ranks on it, so that a country's own colour shows at its middle. */
    private static Bitmap withoutLabels(GlobeView g) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        g.draw(new Canvas(b) {
            @Override
            public void drawRoundRect(float left, float top, float right, float bottom, float rx, float ry, Paint paint) {
            }

            @Override
            public void drawText(String text, float x, float y, Paint paint) {
            }
        });
        return b;
    }

    /** The texts drawn on the globe, after how far across their middle is, with the height they stand at. */
    private static Map<String, Float> texts(GlobeView g) {
        Map<String, Float> out = new HashMap<>();
        eachText(g, (text, x, y, paint) -> out.put(Math.round(x) + " " + text, y));
        return out;
    }

    /** The colour each time drawn on the globe is written in. */
    private static Map<String, Integer> inks(GlobeView g) {
        Map<String, Integer> out = new HashMap<>();
        eachText(g, (text, x, y, paint) -> out.put(text, paint.getColor()));
        return out;
    }

    private interface TextSeen {
        void seen(String text, float x, float y, Paint paint);
    }

    /** Draws the globe, telling each text it writes. */
    private static void eachText(GlobeView g, TextSeen out) {
        g.draw(new Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
            @Override
            public void drawText(String text, float x, float y, Paint paint) {
                out.seen(text, x, y, paint);
                super.drawText(text, x, y, paint);
            }
        });
    }

    /**
     * With the globe's Time zones pill on it looks like a map of time zones (owner, 2026-12-19): countries with the same
     * time have the same colour, an hour apart another, and the time is on them; without it, it is as it always was.
     */
    @Test
    public void withTheTimesItLooksLikeAMapOfTimeZones() throws Exception {
        PrimeClock.at("2026-12-19T23:30:00Z");
        Reach.onMain(() -> {
            // All of South America in view.
            GlobeView with = southAmerica(), without = globe(new Scene("", "CO", -60, -15, 1, false));
            Bitmap b = withoutLabels(with), plain = withoutLabels(without);
            int[] colours = new int[3], before = new int[3];
            String[] codes = {"BR", "AR", "BO"}; // 3, 3 and 4 hours behind UTC
            for (int i = 0; i < 3; i++) {
                float[] p = at(with, codes[i]);
                colours[i] = b.getPixel(Math.round(p[0]), Math.round(p[1]));
                before[i] = plain.getPixel(Math.round(p[0]), Math.round(p[1]));
                assertEquals(codes[i] + " without times", hex(0xFF4F7CA8), hex(before[i]));
            }
            assertEquals("Brazil and Argentina have the same time", hex(colours[0]), hex(colours[1]));
            assertTrue("Bolivia's is an hour earlier", colours[2] != colours[0]);
            Map<String, Float> texts = texts(with);
            assertTrue("Colombia, chosen: " + texts, texts.containsKey(Math.round(at(with, "CO")[0]) + " 18:30"));
            assertTrue("Argentina: " + texts, texts.containsKey(Math.round(at(with, "AR")[0]) + " 20:30"));
            assertTrue("no times without", texts(without).isEmpty());
            return null;
        });
    }

    /**
     * Every country with room for it says its time, whatever the time there, all in white: amber, for prime time, only
     * means something with its filter on (owner, 2026-12-20; until then only prime time's and the chosen one had a time).
     */
    @Test
    public void everyCountrySaysItsTime() throws Exception {
        PrimeClock.at("2026-12-19T23:30:00Z"); // 20:30 in Brazil and Argentina, 19:30 in Bolivia and Venezuela, 18:30 in Colombia and Peru
        Reach.onMain(() -> {
            List<String> all = Arrays.asList("18:30", "19:30", "20:30");
            for (int[] hours : new int[][]{{20, 23}, {19, 20}, {4, 5}}) {
                PrimeTime.range(hours[0] * 60, hours[1] * 60);
                Map<String, Integer> inks = inks(southAmerica());
                assertEquals(hours[0] + " to " + hours[1], all, new ArrayList<>(new java.util.TreeSet<>(inks.keySet())));
                for (String time : all) assertEquals(hours[0] + " to " + hours[1] + ": " + time, hex(Color.WHITE), hex(inks.get(time)));
            }
            return null;
        });
    }

    /**
     * With the Prime time filter on, only the times within its hours show, in amber, and the chosen country's whatever its
     * time (owner, 2026-12-20).
     */
    @Test
    public void withThePrimeTimeFilterOnlyItsTimesShow() throws Exception {
        PrimeClock.at("2026-12-19T23:30:00Z"); // 20:30 in Brazil and Argentina, 19:30 in Bolivia and Venezuela, 18:30 in Colombia and Peru
        Reach.onMain(() -> {
            GlobeView g = southAmerica();
            g.setPrimeTimesOnly(true);
            assertEquals("8 to 11 PM, and Colombia, chosen", Arrays.asList("18:30", "20:30"), times(texts(g)));
            Map<String, Integer> inks = inks(g);
            assertEquals("Brazil's in amber", hex(Palette.RADIO), hex(inks.get("20:30")));
            assertEquals("Colombia's, chosen, not in prime time", hex(Color.WHITE), hex(inks.get("18:30")));
            g.setPrimeTimesOnly(false);
            assertEquals("off: all of them", Arrays.asList("18:30", "19:30", "20:30"), times(texts(g)));
            PrimeTime.range(4 * 60, 5 * 60);
            g = southAmerica();
            g.setPrimeTimesOnly(true);
            assertEquals("4 to 5 AM: only Colombia, chosen", Arrays.asList("18:30"), times(texts(g)));
            // In a country with several time zones too: 8 PM in New York is 7 PM in Chicago. (9 PM further east is
            // prime time as well: its time shows where it finds room, since 2026-12-25 a little aside too.)
            PrimeTime.range(20 * 60, 23 * 60);
            PrimeClock.at("2026-12-20T01:00:00Z");
            g = globe(new Scene("", "CU", -90, 35, 1, false).withTimes());
            g.setPrimeTimesOnly(true);
            List<String> shown = times(texts(g));
            assertTrue("New York's and Cuba's 8 PM: " + shown, shown.contains("20:00"));
            assertTrue("Chicago's 7 PM isn't prime time: " + shown, !shown.contains("19:00"));
            for (String time : shown) assertTrue("only 8 to 11 PM: " + shown, time.compareTo("20:00") >= 0 && time.compareTo("23:00") < 0);
            return null;
        });
    }

    private static GlobeView southAmerica() throws Exception {
        return globe(new Scene("", "CO", -60, -15, 1, false).withTimes());
    }

    /** The different times among texts(), in order. */
    private static List<String> times(Map<String, Float> texts) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (String t : texts.keySet()) out.add(t.substring(t.indexOf(' ') + 1));
        return new ArrayList<>(out);
    }

    private static float[] at(GlobeView g, double lon, double lat) {
        double lo = Math.toRadians(lon), la = Math.toRadians(lat);
        return at(g, Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la));
    }

    /**
     * Countries that span several time zones show them (owner, 2026-12-19): each in its colour, the chosen one's all with
     * their time where it fits. Phoenix has no summer time: Denver's in winter, Los Angeles' in summer.
     */
    @Test
    public void countriesShowTheTimeZonesInsideThem() throws Exception {
        double[][] places = {{-78, 41}, {-93, 42}, {-107, 41}, {-118, 37}, {-112, 34}}; // Pennsylvania, Iowa, Wyoming, California, Arizona
        for (String chosen : new String[]{"US", "CU"}) {
            PrimeClock.at("2026-12-19T20:00:00Z");
            int[] winter = Reach.onMain(() -> colours(chosen, places));
            PrimeClock.at("2026-07-01T20:00:00Z");
            int[] summer = Reach.onMain(() -> colours(chosen, places));
            for (int[] c : new int[][]{winter, summer}) {
                assertEquals("four colours, " + chosen + " chosen", 4, new java.util.HashSet<>(Arrays.asList(c[0], c[1], c[2], c[3])).size());
            }
            assertEquals("Arizona in winter", hex(winter[2]), hex(winter[4]));
            assertEquals("Arizona in summer", hex(summer[3]), hex(summer[4]));
        }
        PrimeClock.at("2026-12-19T20:00:00Z");
        Reach.onMain(() -> {
            GlobeView us = globe(Scene.withTimes("", "US"));
            Map<String, Float> texts = texts(us);
            List<String> times = times(texts);
            assertTrue("the US's own: " + times, times.containsAll(Arrays.asList("12:00", "13:00", "14:00", "15:00")));
            // Of the US's own times: Mexico's and Canada's have theirs too now (owner, 2026-12-20).
            long told = 0;
            for (Object label : (List<?>) Reach.field(us, "timeLabels")) {
                if ("US".equals(Reach.field(label, "code")) && "13:00".equals(Reach.field(label, "text"))) told++;
            }
            assertEquals("Arizona has Denver's time, told once", 1, told);
            // Another country than the chosen has its times too: 8 PM in New York, 7 PM in Chicago, 6 PM in Denver.
            PrimeClock.at("2026-12-20T01:00:00Z");
            times = times(texts(globe(new Scene("", "CU", -90, 35, 1, false).withTimes())));
            assertTrue("the US's: " + times, times.containsAll(Arrays.asList("20:00", "19:00", "18:00")));
            return null;
        });
    }

    private static int[] colours(String chosen, double[][] places) throws Exception {
        GlobeView g = globe(new Scene("", chosen, -95, 38, 1.6, false).withTimes());
        Bitmap b = withoutLabels(g);
        int[] out = new int[places.length];
        for (int i = 0; i < out.length; i++) {
            float[] p = at(g, places[i][0], places[i][1]);
            out[i] = b.getPixel(Math.round(p[0]), Math.round(p[1]));
        }
        return out;
    }

    /** Without the times a country is in one colour, as ever. */
    @Test
    public void withoutTimesNoCountryIsDivided() throws Exception {
        Reach.onMain(() -> {
            GlobeView g = globe(new Scene("", "CU", -95, 38, 1.6, false));
            g.load(true); // known, as after the setting was turned off
            Bitmap b = withoutLabels(g);
            for (double[] place : new double[][]{{-78, 41}, {-93, 42}, {-107, 41}, {-118, 37}}) {
                float[] p = at(g, place[0], place[1]);
                assertEquals(hex(0xFF4F7CA8), hex(b.getPixel(Math.round(p[0]), Math.round(p[1]))));
            }
            return null;
        });
    }

    /** Whichever country you go to, however small or far north, says what time it is there (owner, 2026-12-19). */
    @Test
    public void everyCountryYouGoToSaysItsTime() throws Exception {
        String now = "2026-12-19T13:37:00Z";
        PrimeClock.at(now);
        Reach.onMain(() -> {
            GlobeView g = globe(Scene.withTimes("", "FR"));
            @SuppressWarnings("unchecked")
            List<GlobeView.Country> all = (List<GlobeView.Country>) Reach.field(g, "countries");
            List<String> missing = new ArrayList<>();
            int looked = 0;
            for (GlobeView.Country c : all) {
                // Nobody lives on Heard Island or South Georgia: no channels, so the globe never goes there.
                if (!g.selectable(c.code) || c.code.equals("HM") || c.code.equals("GS")) continue;
                g.selectCode(c.code, false);
                looked++;
                String zone = PrimeTime.zone(c.code);
                String time = zone == null ? "no time zone" : java.time.Instant.parse(now).atZone(java.time.ZoneId.of(zone)).toLocalTime().toString();
                // In a country with several time zones it is in the one most people live in.
                float[] there = c.zones == null ? at(g, c.code) : at(g, c.zones[0].lx, c.zones[0].ly, c.zones[0].lz);
                Float y = texts(g).get(Math.round(there[0]) + " " + time);
                if (y == null || y < 0 || y > H) missing.add(c.code + " " + time);
            }
            assertTrue(looked + " countries", looked > 200);
            assertEquals(new ArrayList<String>(), missing);
            return null;
        }, 120);
    }

    /** On a TV far from most of its country (the Canaries, the Azores, Hawaii…) the country still has a time on it. */
    @Test
    public void aCountryHasATimeWhereverInItTheTvIs() throws Exception {
        java.time.Instant now = java.time.Instant.parse("2026-12-19T13:37:00Z");
        PrimeClock.at(now.toString());
        Reach.onMain(() -> {
            GlobeView g = globe(Scene.withTimes("", "FR"));
            android.view.View card = new android.view.View(g.getContext()); // where the globe's page has it
            card.layout(192, 36, 872, 518);
            g.setCovers(0, card);
            @SuppressWarnings("unchecked")
            List<GlobeView.Country> all = (List<GlobeView.Country>) Reach.field(g, "countries");
            List<String> missing = new ArrayList<>();
            int looked = 0;
            for (GlobeView.Country c : all) {
                if (c.zones == null || !g.selectable(c.code)) continue;
                for (GlobeView.Zone home : c.zones) {
                    PrimeTime.home(c.code, home.id);
                    g.setTimes(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT));
                    g.selectCode(c.code, false);
                    Map<String, Float> texts = texts(g);
                    android.graphics.Rect free = g.freeArea(); // not under the card beside it
                    boolean told = false;
                    for (GlobeView.Zone z : c.zones) {
                        String time = now.atZone(java.time.ZoneId.of(z.id)).toLocalTime().toString();
                        int x = Math.round(at(g, z.lx, z.ly, z.lz)[0]);
                        Float y = texts.get(x + " " + time);
                        told |= y != null && free.contains(x, Math.round(y));
                    }
                    looked++;
                    if (!told) missing.add(c.code + " from " + home.id);
                }
            }
            assertTrue(looked + " homes", looked > 50);
            assertEquals(new ArrayList<String>(), missing);
            return null;
        }, 120);
    }

    /** Stats' globe numbers the countries you've tuned in to: the chosen one's always, then the most watched that fit. */
    @Test
    public void statsGlobeHasItsRanks() throws Exception {
        Reach.onMain(() -> {
            // All of Europe small: France (1) and Germany (4) have room for one number only.
            GlobeView g = globe(new Scene("", "DE", 5, 20, 0.5, true));
            Map<String, Float> texts = texts(g);
            assertTrue("Germany, chosen: " + texts, texts.containsKey(Math.round(at(g, "DE")[0]) + " 4"));
            assertTrue("France, too close to it: " + texts, !texts.containsKey(Math.round(at(g, "FR")[0]) + " 1"));
            assertTrue("Nigeria: " + texts, texts.containsKey(Math.round(at(g, "NG")[0]) + " 11"));
            g.selectCode("FR", false);
            Reach.set(g, "viewLon", 5.0);
            Reach.set(g, "viewLat", 20.0);
            Reach.set(g, "zoom", 0.5);
            texts = texts(g);
            assertTrue("France, chosen: " + texts, texts.containsKey(Math.round(at(g, "FR")[0]) + " 1"));
            assertTrue("Germany, too close to it: " + texts, !texts.containsKey(Math.round(at(g, "DE")[0]) + " 4"));
            return null;
        });
    }

    /** However small, the chosen country has its time on it, clear of the ring round it. */
    @Test
    public void aTinyChosenCountryHasItsTimeUnderItsRing() throws Exception {
        PrimeClock.at("2026-12-19T19:05:00Z");
        Reach.onMain(() -> {
            GlobeView g = globe(Scene.withTimes("", "MC"));
            Map<String, Float> texts = texts(g);
            assertTrue("Monaco: " + texts, texts.containsKey(Math.round(at(g, "MC")[0]) + " 20:05"));
            // The ring reaches 14 dp down, and the time 10 dp up from its middle (its letters stand a little below that).
            float down = texts.get(Math.round(at(g, "MC")[0]) + " 20:05") - at(g, "MC")[1], density = g.getResources().getDisplayMetrics().density;
            assertTrue(down / density + " dp under Monaco", down >= (14 + 10) * density);
            return null;
        });
    }

    /** Every other 15° of the sea is lighter, from pole to pole, however the globe is turned: nothing beside its own band. */
    @Test
    public void theBandsAreWhereTheyShouldBeHoweverTheGlobeIsTurned() throws Exception {
        Reach.onMain(() -> {
            GlobeView g = globe(SCENES[0]);
            int size = 600, looked = 0;
            float R = 290;
            for (int viewLat = -75; viewLat <= 75; viewLat += 25) {
                for (int viewLon = -180; viewLon < 180; viewLon += 40) {
                    double l0 = Math.toRadians(viewLon), p0 = Math.toRadians(viewLat);
                    float cl = (float) Math.cos(l0), sl = (float) Math.sin(l0), cp = (float) Math.cos(p0), sp = (float) Math.sin(p0);
                    Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                    Reach.call(g, "drawBands", new Canvas(b), size / 2f, size / 2f, R, cl, sl, cp, sp, size, size);
                    for (int hour = -12; hour < 12; hour++) {
                        for (int lat = -70; lat <= 70; lat += 20) {
                            double lo = Math.toRadians(15 * hour), la = Math.toRadians(lat);
                            double[] at = new double[4];
                            GlobeView.turn(Math.cos(la) * Math.cos(lo), Math.cos(la) * Math.sin(lo), Math.sin(la), cl, sl, cp, sp, at);
                            if (at[2] < 0.25) continue; // behind, or too slim there to look at
                            int alpha = b.getPixel((int) Math.round(size / 2f + at[0] * R), (int) Math.round(size / 2f - at[1] * R)) >>> 24;
                            assertEquals("hour " + hour + ", latitude " + lat + " seen from " + viewLon + ", " + viewLat, hour % 2 != 0, alpha > 0);
                            looked++;
                        }
                    }
                }
            }
            assertTrue(looked + " places", looked > 1000);
            return null;
        });
    }

    private static Bitmap drawn(GlobeView g) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        g.draw(new Canvas(b));
        return b;
    }

    /** Where a country's label point is drawn, from the view's own projection. */
    private static float[] at(GlobeView g, String code) {
        @SuppressWarnings("unchecked")
        Map<String, GlobeView.Country> byCode = (Map<String, GlobeView.Country>) Reach.field(g, "byCode");
        GlobeView.Country c = byCode.get(code);
        return at(g, c.lx, c.ly, c.lz);
    }

    private static float[] at(GlobeView g, double x, double y, double z) {
        double l0 = Math.toRadians((double) Reach.field(g, "viewLon")), p0 = Math.toRadians((double) Reach.field(g, "viewLat"));
        float R = (float) (Math.min(W, H) * 0.44 * (double) Reach.field(g, "zoom"));
        float cx = W / 2f + (float) Reach.field(g, "shiftX"), cy = H / 2f + (float) Reach.field(g, "shiftY");
        return ((float[]) Reach.call(g, "onScreen", x, y, z, cx, cy, R, (float) Math.cos(l0), (float) Math.sin(l0),
                (float) Math.cos(p0), (float) Math.sin(p0))).clone();
    }

    private static String hex(int c) {
        return String.format("#%08X", c);
    }

    /**
     * Each frame fills and outlines the countries with a few dozen path draws at most, not two per outline (over 800
     * zoomed out, each rasterized on its own; zoomed in, every neighbour's covered the screen: too slow on a TV).
     */
    @Test
    public void aFrameTakesAFewDozenPathDrawsAtMost() throws Exception {
        for (Scene s : SCENES) {
            int paths = Reach.onMain(() -> {
                GlobeView g = globe(s);
                int[] n = {0};
                Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                g.draw(new Canvas(b) {
                    @Override
                    public void drawPath(Path path, Paint paint) {
                        n[0]++;
                        super.drawPath(path, paint);
                    }
                });
                return n[0];
            });
            // The graticule; each layer's countries, a colour at a time, and their outlines; the chosen one and its outline.
            Log.i("GlobeDraw", s.name + ": " + paths + " path draws");
            assertTrue(s.name + ": " + paths + " path draws", paths <= 40);
        }
        // Zoomed in on Luxembourg the ocean covers the whole screen: the stars and glow it would hide aren't drawn.
        int circles = Reach.onMain(() -> {
            GlobeView g = globe(SCENES[1]);
            int[] n = {0};
            Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            g.draw(new Canvas(b) {
                @Override
                public void drawCircle(float cx, float cy, float radius, Paint paint) {
                    n[0]++;
                    super.drawCircle(cx, cy, radius, paint);
                }
            });
            return n[0];
        });
        // The ocean, and the ring that marks a country as small as Luxembourg.
        assertTrue(circles + " circles", circles <= 2);
    }

    /**
     * The chosen country, lit ones, dark ones (no channels) and explored ones (opened from Stats) are each filled in their
     * own colour; enclaves (Lesotho in South Africa, the Vatican in Italy) are drawn over the country around them.
     */
    @Test
    public void everyCountryKeepsItsColour() throws Exception {
        Reach.onMain(() -> {
            // Zoomed in on South Africa, chosen: Lesotho (dark) lies inside it.
            GlobeView g = globe(SCENES[6]);
            Bitmap b = drawn(g);
            float[] ls = at(g, "LS");
            assertEquals("Lesotho, dark, inside South Africa (chosen)", hex(0xFF22303F), hex(b.getPixel(Math.round(ls[0]), Math.round(ls[1]))));
            float[] za = at(g, "ZA");
            assertEquals("South Africa, chosen", hex(Palette.ACCENT), hex(b.getPixel(Math.round(za[0]), Math.round(za[1]))));
            // The same with Botswana chosen: South Africa is lit, and Lesotho still shows inside it.
            g = globe(SCENES[7]);
            b = drawn(g);
            ls = at(g, "LS");
            assertEquals("Lesotho, dark, inside South Africa (lit)", hex(0xFF22303F), hex(b.getPixel(Math.round(ls[0]), Math.round(ls[1]))));
            za = at(g, "ZA");
            assertEquals("South Africa, lit", hex(0xFF4F7CA8), hex(b.getPixel(Math.round(za[0]), Math.round(za[1]))));

            g = globe(SCENES[0]);
            b = drawn(g);
            // Zoomed out, the sky shows round the globe.
            assertEquals("the sky", hex(0xFF05080F), hex(b.getPixel(2, 2)));
            float[] us = at(g, "US");
            assertEquals("the United States, chosen", hex(Palette.ACCENT), hex(b.getPixel(Math.round(us[0]), Math.round(us[1]))));
            float[] br = at(g, "BR");
            assertEquals("Brazil, lit", hex(0xFF4F7CA8), hex(b.getPixel(Math.round(br[0]), Math.round(br[1]))));
            float[] gl = at(g, "GL");
            assertEquals("Greenland, dark", hex(0xFF22303F), hex(b.getPixel(Math.round(gl[0]), Math.round(gl[1]))));

            g = globe(SCENES[5]);
            b = drawn(g);
            // Germany's middle carries its rank pin: just below it, outside the pin, it's in the explored colour.
            float[] de = at(g, "DE");
            float pin = 13 * g.getResources().getDisplayMetrics().density;
            assertEquals("Germany, explored", hex(Palette.RADIO), hex(b.getPixel(Math.round(de[0]), Math.round(de[1] + pin + 12))));
            float[] fr = at(g, "FR");
            assertEquals("France, chosen and explored", hex(Palette.ACCENT), hex(b.getPixel(Math.round(fr[0] + pin + 10), Math.round(fr[1]))));
            return null;
        });
    }

    /**
     * The screen draws with the GPU renderer, the checks above with a software canvas: both draw every scene alike (but
     * for anti-aliasing along a few edges), so nothing is left out or drawn otherwise on screen. With globeBench=<tag>
     * it also saves both and times frames (see the class comment).
     */
    @Test
    public void theScreenDrawsEverySceneAsTheChecksSeeIt() throws Exception {
        Assume.assumeTrue("the GPU renderer can be driven off screen from Android 10", Build.VERSION.SDK_INT >= 29);
        String tag = InstrumentationRegistry.getArguments().getString("globeBench");
        File dir = InstrumentationRegistry.getInstrumentation().getTargetContext().getExternalMediaDirs()[0];
        if (tag != null) dir.mkdirs();
        StringBuilder report = new StringBuilder("globe draw " + tag + " (median ms/frame: record on the UI thread, whole GPU frame, software)\n");
        String only = InstrumentationRegistry.getArguments().getString("globeScene");
        for (Scene s : SCENES) {
            if (only != null && !only.equals(s.name)) continue;
            GlobeView g = Reach.onMain(() -> globe(s));
            // The looks: software and GPU, at exactly the scene.
            Bitmap soft = Reach.onMain(() -> drawn(g));
            Bitmap gpu = Gpu.frames(g, 1, null);
            int[] a = new int[W * H], b = new int[W * H];
            soft.getPixels(a, 0, W, 0, 0, W, H);
            gpu.getPixels(b, 0, W, 0, 0, W, H);
            int differ = 0;
            for (int i = 0; i < a.length; i++) {
                int d = 0;
                for (int shift = 0; shift <= 16; shift += 8) d = Math.max(d, Math.abs((a[i] >> shift & 0xFF) - (b[i] >> shift & 0xFF)));
                if (d > 64) differ++;
            }
            Log.i("GlobeDraw", s.name + ": " + differ + " pixels differ on the GPU");
            assertTrue(s.name + ": " + differ + " pixels differ on the GPU", differ <= 100);
            if (tag == null) continue;
            save(soft, new File(dir, tag + "-soft-" + s.name + ".png"));
            save(gpu, new File(dir, tag + "-gpu-" + s.name + ".png"));
            // The speed: turning a little every frame, as in a hop, so nothing drawn can be cached.
            double lon0 = (double) Reach.field(g, "viewLon");
            long[] record = new long[40], frame = new long[40], software = new long[40];
            Gpu.frames(g, 10, null); // warm up
            Canvas c = new Canvas(soft);
            for (int i = 0; i < software.length; i++) {
                Reach.set(g, "viewLon", lon0 + 0.02 * i);
                software[i] = Reach.onMain(() -> {
                    long t0 = SystemClock.elapsedRealtimeNanos();
                    g.draw(c);
                    return SystemClock.elapsedRealtimeNanos() - t0;
                });
            }
            Reach.set(g, "viewLon", lon0);
            Gpu.frames(g, frame.length, new long[][]{record, frame});
            report.append(String.format(java.util.Locale.ROOT, "%-24s record %6.2f  gpu frame %6.2f  software %6.2f%n",
                    s.name, median(record), median(frame), median(software)));
        }
        if (tag == null) return;
        Log.i("GlobeDraw", report.toString());
        try (FileOutputStream out = new FileOutputStream(new File(dir, tag + "-timings.txt"))) {
            out.write(report.toString().getBytes("UTF-8"));
        }
    }

    private static double median(long[] ns) {
        long[] s = ns.clone();
        Arrays.sort(s);
        return s[s.length / 2] / 1e6;
    }

    private static void save(Bitmap b, File f) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** Apart, as Android before 10 lacks what it uses: JUnit looks through the test class's own methods, and none of its tests ran there. */
    private static final class Gpu {
        /**
         * Draws n frames with the GPU renderer, as the screen does, into an off-screen surface, turning a little each
         * frame. Times each frame's recording (the view's onDraw) and the whole frame into times[0] and times[1] when
         * given; returns the last frame.
         */
        static Bitmap frames(GlobeView g, int n, long[][] times) throws Exception {
            double lon0 = (double) Reach.field(g, "viewLon");
            ImageReader reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 3,
                    HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
            HardwareRenderer renderer = new HardwareRenderer();
            RenderNode node = new RenderNode("globe");
            node.setPosition(0, 0, W, H);
            renderer.setSurface(reader.getSurface());
            renderer.setContentRoot(node);
            renderer.setOpaque(true);
            renderer.start();
            Bitmap last = null;
            try {
                for (int i = 0; i < n; i++) {
                    if (times != null) Reach.set(g, "viewLon", lon0 + 0.02 * i);
                    long t0 = SystemClock.elapsedRealtimeNanos();
                    long rec = Reach.onMain(() -> {
                        long r0 = SystemClock.elapsedRealtimeNanos();
                        RecordingCanvas rc = node.beginRecording(W, H);
                        g.draw(rc);
                        node.endRecording();
                        return SystemClock.elapsedRealtimeNanos() - r0;
                    });
                    renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
                    Image img = null;
                    for (int tries = 0; img == null && tries < 200; tries++) {
                        img = reader.acquireLatestImage();
                        if (img == null) SystemClock.sleep(1);
                    }
                    if (times != null) {
                        times[0][i] = rec;
                        times[1][i] = SystemClock.elapsedRealtimeNanos() - t0;
                    }
                    if (img == null) throw new AssertionError("no frame");
                    if (i == n - 1 && times == null) {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(img.getHardwareBuffer(), ColorSpace.get(ColorSpace.Named.SRGB));
                        last = hw.copy(Bitmap.Config.ARGB_8888, false);
                        hw.recycle();
                    }
                    img.close();
                }
            } finally {
                if (times != null) Reach.set(g, "viewLon", lon0);
                renderer.destroy();
                reader.close();
            }
            return last;
        }
    }
}
