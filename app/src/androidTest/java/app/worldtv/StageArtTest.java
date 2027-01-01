package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.ImageView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/**
 * Owner (2026-12-17): on the full-screen radio page, a song's album art takes up its whole box (no grey margin
 * around it), and album art and the station's logo fade into each other. The real 102.7 KIIS FM Los Angeles plays
 * (the owner's test station), and its sister station Z100 when that has no song on; their streams name each song's
 * album art (iHeartRadio's amgArtworkURL).
 */
@RunWith(AndroidJUnit4.class)
public class StageArtTest {
    private Runnable putBack;

    @Before
    public void keepPlays() {
        Reach.startOnTheMenu();
        putBack = Reach.keepPlays();
    }

    @After
    public void putBackPlays() {
        putBack.run();
    }

    /** Where each of the radio page's parts lies in its card, and the card's size (the minute's drift aside). */
    private static String places(MainActivity a) {
        android.view.ViewGroup card = (android.view.ViewGroup) Reach.field(a, "radioStageBody");
        StringBuilder out = new StringBuilder(card.getWidth() + "x" + card.getHeight() + "@" + card.getLeft() + "," + card.getTop());
        java.util.List<View> parts = new java.util.ArrayList<>();
        for (int i = 0; i < card.getChildCount(); i++) parts.add(card.getChildAt(i));
        android.view.ViewGroup words = (android.view.ViewGroup) ((View) Reach.field(a, "radioStageName")).getParent();
        for (int i = 0; i < words.getChildCount(); i++) parts.add(words.getChildAt(i));
        for (View v : parts) {
            out.append(" | ").append(v.getLeft()).append(',').append(v.getTop()).append(' ').append(v.getWidth()).append('x').append(v.getHeight());
        }
        return out.toString();
    }

    private static Channel station(String id, String name, String stream) {
        Channel c = new Channel(true, id, name);
        c.sources.add(new Channel.Source("https://stream.revma.ihrhls.com/" + stream, null, null, null, null, false));
        return c;
    }

    /** Whether a song's art is on the page: a song whose art can't be had shows the station's icon in its place. */
    private static boolean artShown(MainActivity a) {
        ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
        String artwork = (String) Reach.field(Reach.call(a, "active"), "trackArtwork");
        return artwork != null && ImageLoader.key(artwork, MainActivity.RADIO_ART_PX).equals(art.getTag())
                && art.getDrawable() instanceof android.graphics.drawable.BitmapDrawable && art.getWidth() > 0 && !art.isLayoutRequested();
    }

    private final String[] placesBefore = new String[1];

    @Test
    public void albumArtFillsItsBoxAndFadesIntoTheStationsPicture() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            String first = null;
            boolean came = false;
            // The next one has its turn when a station plays nothing but ads and its own spots for a while: two of them did for
            // four minutes and more on New Year's Eve (2026-12-31), so there are four, of different kinds.
            for (Channel station : new Channel[]{station("kiis-fm", "102.7 KIIS FM Los Angeles", "zc185"), station("art-hits", "Hits", "zc1289"),
                    station("art-classics", "Classics", "zc1465"), station("z100", "Z100 New York", "zc1469")}) {
                scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(station), 0, true));
                // The page as it first settles, with the station's picture, before any song's art.
                assertTrue("the radio page never showed", Reach.waitFor(scenario, a -> {
                    View card = (View) Reach.field(a, "radioStageBody");
                    return card.isShown() && card.getHeight() > 0 && !card.isLayoutRequested();
                }));
                first = Reach.read(scenario, StageArtTest::places);
                came = Reach.waitFor(scenario, StageArtTest::artShown, 75_000);
                if (came) break;
            }
            assertTrue("no album art came from any of the stations", came);
            String settled = first;
            scenario.onActivity(a -> {
                assertEquals("the radio page moved when the song's art came", settled, places(a));
                ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
                View box = (View) art.getParent();
                assertEquals("album art has a margin", 0, art.getPaddingLeft() + art.getPaddingTop() + art.getPaddingRight() + art.getPaddingBottom());
                assertEquals("album art doesn't fill its box", ImageView.ScaleType.CENTER_CROP, art.getScaleType());
                assertEquals(box.getWidth(), art.getWidth());
                assertEquals(box.getHeight(), art.getHeight());
                assertTrue("the box's rounded corners don't cut the art", box.getClipToOutline());

                // The song ends (a spot without art): the station's picture comes back, the art fading over it.
                placesBefore[0] = places(a);
                Reach.call(a, "loadRadioArt", art, Reach.call(a, "current"), null);
                ImageView before = (ImageView) Reach.field(a, "radioStageLogoBefore");
                assertEquals("the art didn't stay to fade away", View.VISIBLE, before.getVisibility());
                assertNotNull(before.getDrawable());
                assertEquals("the fading art changed its look", 0, before.getPaddingLeft());
                assertEquals(ImageView.ScaleType.CENTER_CROP, before.getScaleType());
                assertTrue("the station's picture has no margin", art.getPaddingLeft() > 0);
                assertEquals(ImageView.ScaleType.FIT_CENTER, art.getScaleType());
            });
            assertTrue("the fade never ended", Reach.waitFor(scenario, a ->
                    ((View) Reach.field(a, "radioStageLogoBefore")).getVisibility() == View.GONE, 5_000));
            scenario.onActivity(a -> assertNull("the faded picture is still held",
                    ((ImageView) Reach.field(a, "radioStageLogoBefore")).getDrawable()));
            // Nothing on the page moved when the art gave way to the station's picture (owner, 2026-12-17).
            assertTrue("the page never settled", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "radioStageBody")).isLayoutRequested()));
            scenario.onActivity(a -> assertEquals("the radio page moved when the art changed", placesBefore[0], places(a)));
            Reach.exitFullScreen(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /**
     * A song's art that can't be had, on a station without a picture: the icon that takes its place is no album
     * art. It keeps its margin, and isn't blown up to fill the box (found 2026-12-18: this very test took the icon
     * for the art).
     */
    @Test
    public void theIconInPlaceOfArtThatCannotBeHadKeepsItsMargin() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel plain = new Channel(true, "art-test-no-picture", "Art test");
            String gone = "http://127.0.0.1:9/no-such-art.jpg"; // nothing listens there
            scenario.onActivity(a -> Reach.call(a, "loadRadioArt", Reach.field(a, "radioStageLogo"), plain, gone));
            assertTrue("the icon never came", Reach.waitFor(scenario, a -> {
                ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
                return ImageLoader.key(gone, MainActivity.RADIO_ART_PX).equals(art.getTag()) && art.getDrawable() instanceof GlyphDrawable;
            }, 20_000));
            scenario.onActivity(a -> {
                ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
                assertTrue("the icon has no margin, as album art", art.getPaddingLeft() > 0 && art.getPaddingTop() > 0);
                assertEquals("the icon is cut to fill the box, as album art", ImageView.ScaleType.FIT_CENTER, art.getScaleType());
            });
        }
    }

    /** The station's picture once it has loaded, its size known. */
    private static boolean stationPictureShown(MainActivity a, Channel c) {
        ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
        return ImageLoader.key(c.logo, MainActivity.RADIO_ART_PX).equals(art.getTag()) && art.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
                && art.getWidth() > 0 && !art.isLayoutRequested();
    }

    /**
     * Owner (2026-12-17): 011.fm's House of Hair has a square picture, solid to its edges, which sat small in its box.
     * It fills the box as album art does; BBC Radio 1's logo, a drawing on a see-through square, keeps its margin.
     */
    @Test
    public void aSquareStationPictureFillsItsBoxAndALogoKeepsItsMargin() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel hair = new Channel(true, "011fm-house-of-hair", "011.fm - House of Hair");
            hair.logo = "https://cdn-profiles.tunein.com/s296038/images/logoq.jpg";
            hair.sources.add(new Channel.Source("https://listen.011fm.com/stream16", null, null, null, null, false));
            Channel bbc = new Channel(true, "bbc-radio-1", "BBC Radio 1");
            bbc.logo = "https://cdn-radiotime-logos.tunein.com/s24939q.png";
            bbc.sources.add(new Channel.Source("http://as-hls-ww-live.akamaized.net/pool_01505109/live/ww/bbc_radio_one/bbc_radio_one.isml/bbc_radio_one-audio%3d128000.norewind.m3u8", null, null, null, null, false));
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", true);
                Reach.call(a, "play", Collections.singletonList(hair), 0, true);
            });
            assertTrue("House of Hair's picture never showed", Reach.waitFor(scenario, a -> stationPictureShown(a, hair), 60_000));
            scenario.onActivity(a -> {
                ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
                View box = (View) art.getParent();
                assertEquals("the square picture has a margin", 0, art.getPaddingLeft() + art.getPaddingTop() + art.getPaddingRight() + art.getPaddingBottom());
                assertEquals("the square picture doesn't fill its box", ImageView.ScaleType.CENTER_CROP, art.getScaleType());
                assertEquals(box.getWidth(), art.getWidth());
                Reach.call(a, "play", Collections.singletonList(bbc), 0, true);
            });
            assertTrue("BBC Radio 1's logo never showed", Reach.waitFor(scenario, a -> stationPictureShown(a, bbc), 60_000));
            scenario.onActivity(a -> {
                ImageView art = (ImageView) Reach.field(a, "radioStageLogo");
                assertTrue("the see-through logo lost its margin", art.getPaddingLeft() > 0);
                assertEquals(ImageView.ScaleType.FIT_CENTER, art.getScaleType());
            });
            Reach.exitFullScreen(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /**
     * Owner (2026-12-29, "the gray background is drab"; the first of five mock-ups): the page glows in the picture's
     * own colour, the app's blue for the icon in place of one, and changes along with the picture. A square in one
     * stands in for a station's picture, so the colour to expect is known; the station names no song, whose art would take
     * the square's place.
     */
    @Test
    public void thePageGlowsInItsPicturesColour() throws java.io.IOException {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serve("hls/muxed", workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel station = new Channel(true, "glow-test", "Glow test");
            station.sources.add(PanePlayers.channel(server, "glow-test", "Glow test", "index.m3u8").sources.get(0));
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", true);
                Reach.call(a, "play", Collections.singletonList(station), 0, true);
            });
            assertTrue("the radio page never showed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "radioStage")).isShown()
                    && ((ImageView) Reach.field(a, "radioStageLogo")).getDrawable() instanceof GlyphDrawable));
            assertEquals("without a picture", 0xFF1C4F80, glow(scenario));
            // Starting shows the page again, and with it the station's own picture, here none: on the slowest TV that came after
            // the square and took its place (found 2026-12-31).
            assertTrue("the station never played", Reach.waitFor(scenario, PanePlayers::playing));
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            picture(scenario, 0xFF339900);
            assertTrue("the glow never became the picture's green: " + Integer.toHexString(glow(scenario)),
                    Reach.waitFor(scenario, a -> ((StageGlow) Reach.field(a, "radioStageGlow")).color() == 0xFF339900, 5_000));
            picture(scenario, 0xFF808080);
            assertTrue("a grey picture keeps the last one's colour: " + Integer.toHexString(glow(scenario)),
                    Reach.waitFor(scenario, a -> ((StageGlow) Reach.field(a, "radioStageGlow")).color() == 0xFF1C4F80, 5_000));
            // Left in the middle of a change: back on the page, it is the new picture's.
            scenario.onActivity(a -> {
                show(a, 0xFF990033);
                Reach.call(a, "exitFullscreen");
            });
            assertEquals("after leaving in the middle of the fade", 0xFF990033, glow(scenario));
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        } finally {
            workers.shutdownNow();
        }
    }

    private static int glow(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((StageGlow) Reach.field(a, "radioStageGlow")).color());
    }

    private static void picture(ActivityScenario<MainActivity> scenario, int color) {
        scenario.onActivity(a -> show(a, color));
    }

    private static void show(MainActivity a, int color) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888);
        b.eraseColor(color);
        ((ImageView) Reach.field(a, "radioStageLogo")).setImageDrawable(new android.graphics.drawable.BitmapDrawable(a.getResources(), b));
        Reach.call(a, "fitStageArt");
    }

    /** The clock is at the top right, and goes to the top left while Stream health or Device status is there. */
    @Test
    public void theClockKeepsOutOfTheReadingsCorners() {
        Runnable[] back = {Reach.keep(Reach.prefs("worldtv"), "set_health"), Reach.keep(Reach.prefs("worldtv"), "set_healthCorner"),
                Reach.keep(Reach.prefs("worldtv"), "set_device"), Reach.keep(Reach.prefs("worldtv"), "set_deviceCorner")};
        Reach.prefs("worldtv").edit().putString("set_health", "off").putString("set_healthCorner", "top-right")
                .putString("set_device", "off").putString("set_deviceCorner", "top-left").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", true);
                Reach.call(a, "play", Collections.singletonList(station("clock-test", "Clock test", "zc185")), 0, true);
            });
            assertTrue("the radio page never showed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "radioStage")).isShown()));
            clockAt(scenario, "with no readings", false, true);
            readings(scenario, "set_health", "on");
            clockAt(scenario, "with Stream health at the top right", true, true);
            readings(scenario, "set_device", "on");
            clockAt(scenario, "with both at the top", false, false);
            readings(scenario, "set_health", "off");
            clockAt(scenario, "with Device status at the top left", false, true);
            Reach.exitFullScreen(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        } finally {
            for (Runnable each : back) each.run();
        }
    }

    private static void readings(ActivityScenario<MainActivity> scenario, String key, String value) {
        Reach.prefs("worldtv").edit().putString(key, value).commit();
        scenario.onActivity(a -> Reach.call(a, "syncReadings"));
    }

    private static void clockAt(ActivityScenario<MainActivity> scenario, String when, boolean left, boolean top) {
        assertTrue("the clock isn't at the " + (top ? "top " : "bottom ") + (left ? "left " : "right ") + when, Reach.waitFor(scenario, a -> {
            View clock = (View) Reach.field(a, "radioStageClock"), page = (View) Reach.field(a, "radioStage");
            android.graphics.Rect at = Reach.place(clock);
            for (String tile : new String[]{"healthTile", "deviceTile"}) {
                View v = (View) Reach.field(a, tile);
                if (v.isShown() && android.graphics.Rect.intersects(at, Reach.place(v))) return false;
            }
            return clock.isShown() && !clock.isLayoutRequested() && at.centerX() < page.getWidth() / 2 == left && at.centerY() < page.getHeight() / 2 == top;
        }, 5_000));
    }
}
