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
        android.view.ViewGroup card = (android.view.ViewGroup) Reach.field(a, "radioStageCard");
        StringBuilder out = new StringBuilder(card.getWidth() + "x" + card.getHeight() + "@" + card.getLeft() + "," + card.getTop());
        for (int i = 0; i < card.getChildCount(); i++) {
            View v = card.getChildAt(i);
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
        return artwork != null && ImageLoader.key(artwork, 400).equals(art.getTag())
                && art.getDrawable() instanceof android.graphics.drawable.BitmapDrawable && art.getWidth() > 0 && !art.isLayoutRequested();
    }

    private final String[] placesBefore = new String[1];

    @Test
    public void albumArtFillsItsBoxAndFadesIntoTheStationsPicture() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            String first = null;
            boolean came = false;
            // The other one has its turn when the first plays nothing but ads and its own spots for a while.
            for (Channel station : new Channel[]{station("kiis-fm", "102.7 KIIS FM Los Angeles", "zc185"), station("z100", "Z100 New York", "zc1469")}) {
                scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(station), 0, true));
                // The page as it first settles, with the station's picture, before any song's art.
                assertTrue("the radio page never showed", Reach.waitFor(scenario, a -> {
                    View card = (View) Reach.field(a, "radioStageCard");
                    return card.isShown() && card.getHeight() > 0 && !card.isLayoutRequested();
                }));
                first = Reach.read(scenario, StageArtTest::places);
                came = Reach.waitFor(scenario, StageArtTest::artShown, 120_000);
                if (came) break;
            }
            assertTrue("no album art came from either station", came);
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
            assertTrue("the page never settled", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "radioStageCard")).isLayoutRequested()));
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
                return ImageLoader.key(gone, 400).equals(art.getTag()) && art.getDrawable() instanceof GlyphDrawable;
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
        return ImageLoader.key(c.logo, 400).equals(art.getTag()) && art.getDrawable() instanceof android.graphics.drawable.BitmapDrawable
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
}
