package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.drawable.Drawable;
import android.widget.ImageView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.List;

/**
 * A station without a logo shows 📻 in the preview while it plays, as the lists show it, not a black box (a radio
 * stream has no picture to cover it). A real logo-less station from the radio directory: France musique La Jazz hifi.
 */
@RunWith(AndroidJUnit4.class)
public class RadioPreviewLogoTest {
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

    @Test
    public void aStationWithoutALogoShowsTheRadioEmojiInThePreview() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel station = station(scenario);
            List<Channel> list = Collections.singletonList(station);
            // Once WorldTV has started again what it was left playing: started later, that would replace the station
            // (the TiVo, 2026-12-26: a channel's picture then hid the emoji).
            Reach.opened(scenario);
            scenario.onActivity(a -> Reach.call(a, "play", list, 0, false)); // in the preview, as OK on its row does
            try {
                String radioIcon = MainActivity.kindIcon(true);
                // Still there after the stream has had time to start: nothing hides it, as a picture would.
                assertTrue("the preview never showed " + radioIcon + " for the station, but " + Reach.read(scenario, RadioPreviewLogoTest::shownGlyph),
                        Reach.waitFor(scenario, a -> radioIcon.equals(shownGlyph(a)), 10_000));
                android.os.SystemClock.sleep(6000);
                scenario.onActivity(a -> {
                    Object pane = Reach.call(a, "active");
                    // Playing, not given up on (a failed stream also shows the emoji, faded).
                    assertTrue("the station didn't play", !(boolean) Reach.field(pane, "failed") && (boolean) Reach.call(pane, "running"));
                    assertEquals("the station's preview after 6 s", radioIcon, shownGlyph(a));
                    ImageView logo = (ImageView) Reach.field(Reach.call(a, "active"), "logo");
                    assertTrue("the emoji is drawn at a size you can see", logo.getWidth() > 0 && logo.getHeight() > 0);
                });
            } finally {
                scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "release"));
            }
        }
    }

    /**
     * Also when the station is started just as the channel before it shows its first picture: what the player still
     * has to tell about that channel (its picture's size, its first frame) comes after the station was started, and
     * hid the emoji for good, with the channel's size as the station's (the TiVo, 2026-12-26, once in several runs).
     * Here it is made to happen: the channel starts and the station follows in one go, the screen's thread kept busy
     * between them until the channel's picture is there, so the player's news of it can only come afterwards.
     */
    @Test
    public void theEmojiShowsWhenTheStationIsStartedAsTheChannelBeforeItShowsItsPicture() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        java.net.ServerSocket server = PanePlayers.serve("hls/muxed", workers);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel station = station(scenario);
            List<Channel> channel = Collections.singletonList(PanePlayers.channel(server, "picture-first", "Picture first", "index.m3u8"));
            List<Channel> list = Collections.singletonList(station);
            Reach.opened(scenario);
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "play", channel, 0, false);
                    android.os.SystemClock.sleep(3000); // the channel's first picture is drawn meanwhile (not by this thread)
                    Reach.call(a, "play", list, 0, false);
                });
                String radioIcon = MainActivity.kindIcon(true);
                android.os.SystemClock.sleep(1500); // what the player had to tell about the channel has come by now
                assertEquals("the station's preview once the channel's news is in", radioIcon, Reach.read(scenario, RadioPreviewLogoTest::shownGlyph));
                assertEquals("the channel's picture size was taken for the station's", 0,
                        (int) Reach.read(scenario, a -> (int) Reach.field(Reach.call(a, "active"), "videoW")));
                assertTrue("the station never played", Reach.waitFor(scenario, a -> !(boolean) Reach.field(Reach.call(a, "active"), "failed") && PanePlayers.playing(a), 20_000));
                assertEquals("the station's preview while it plays", radioIcon, Reach.read(scenario, RadioPreviewLogoTest::shownGlyph));
                assertFalse("the log has the channel's picture as the station's:\n" + Reach.logged(), Reach.logged().matches("(?s).*Picture [^\\n]*\\[Station: " + java.util.regex.Pattern.quote(station.name) + ".*"));
            } finally {
                scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "release"));
            }
        } finally {
            server.close();
            workers.shutdownNow();
        }
    }

    /** The real station without a logo, from the radio directory. */
    private static Channel station(ActivityScenario<MainActivity> scenario) throws Exception {
        RadioRepository radio = Reach.read(scenario, a -> (RadioRepository) Reach.field(a, "radio"));
        Channel station = null;
        for (Channel c : radio.search("La Jazz hifi", added -> true)) {
            if (c.radio && c.logo == null && c.name.toLowerCase(java.util.Locale.ROOT).contains("france musique")) station = c;
        }
        assertNotNull("France musique La Jazz hifi, without a logo, is no longer in the radio directory", station);
        return station;
    }

    /** The emoji the active pane's logo shows, if it shows one, else what it shows. */
    private static String shownGlyph(MainActivity a) {
        Object pane = Reach.call(a, "active");
        ImageView logo = (ImageView) Reach.field(pane, "logo");
        if (!logo.isShown()) return "hidden";
        Drawable d = logo.getDrawable();
        return d instanceof GlyphDrawable ? ((GlyphDrawable) d).glyph : String.valueOf(d);
    }
}
