package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.Tracks;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The options pop-up in full screen: each row does what it says, chosen with ▲ ▼ and OK. Its channels are the tests' own streams. */
@RunWith(AndroidJUnit4.class)
@androidx.media3.common.util.UnstableApi
public class OptionsRowsTest {
    private static final String GROUP = "Options test";
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private Runnable plays, settings;
    private ServerSocket server;
    private Channel first, second;

    @Before
    public void serve() throws IOException {
        plays = Reach.keepPlays();
        settings = Reach.keep(Reach.prefs("worldtv"), "groups", "set_captions", "set_health", "set_device");
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putString("groups", "[{\"name\":\"" + GROUP + "\",\"radio\":false,\"channels\":[]}]")
                .putString("set_captions", "off").putString("set_health", "off").putString("set_device", "off").commit();
        server = PanePlayers.serveEveryRow(workers);
        first = PanePlayers.everyRow(server, "options-first", "Options first");
        second = PanePlayers.channel(server, "options-second", "Options second", "index.m3u8");
    }

    @After
    public void putBack() throws IOException {
        server.close();
        workers.shutdownNow();
        settings.run();
        plays.run();
    }

    /** Plays the first channel in full screen and opens its options, with the rows about its tracks there. */
    private void open(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        Reach.playFullScreen(scenario, new ArrayList<>(Arrays.asList(first, second)));
        assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 60_000));
        Keys.openOptions(scenario);
        assertTrue("the rows about its tracks never came: " + Reach.read(scenario, Reach::optionTitles), Reach.waitFor(scenario,
                a -> Keys.option(a, "Quality") != null && Keys.option(a, "Audio track") != null && Keys.option(a, "Closed captions") != null));
    }

    private static void close(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            Reach.call(a, "hideQuickMenu");
            PanePlayers.stop(a);
        });
    }

    /** The tracks of this type that the player has chosen. */
    private static List<Format> chosen(MainActivity a, int type) {
        List<Format> out = new ArrayList<>();
        for (Tracks.Group g : PanePlayers.player(a).getCurrentTracks().getGroups()) {
            for (int i = 0; g.getType() == type && i < g.length; i++) if (g.isTrackSelected(i)) out.add(g.getTrackFormat(i));
        }
        return out;
    }

    /** Quality lists what the stream has: the one chosen is the only one played, and Automatic lets the player choose again. */
    @Test
    public void qualityPlaysWhatWasChosen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            Keys.chooseOption(scenario, "Quality");
            List<String> levels = Reach.read(scenario, Reach::optionTitles);
            assertEquals("Automatic, then the stream's two: " + levels, 3, levels.size());
            assertTrue("no 48p in " + levels, levels.contains("48p"));
            Keys.okOnRow(scenario, levels.indexOf("48p"));
            assertTrue("48p isn't the one played: " + Reach.read(scenario, a -> chosen(a, C.TRACK_TYPE_VIDEO)), Reach.waitFor(scenario, a -> {
                List<Format> now = chosen(a, C.TRACK_TYPE_VIDEO);
                return now.size() == 1 && now.get(0).height == 48;
            }));
            assertEquals("the row should say so", "48p", Keys.optionValue(scenario, "Quality"));
            Keys.chooseOption(scenario, "Quality");
            Keys.okOnRow(scenario, 0);
            assertTrue("Automatic should leave it to the player", Reach.waitFor(scenario, a ->
                    PanePlayers.player(a).getTrackSelectionParameters().overrides.values().stream().noneMatch(o -> o.getType() == C.TRACK_TYPE_VIDEO)));
            assertEquals(levels.get(0), Keys.optionValue(scenario, "Quality"));
            close(scenario);
        }
    }

    /** Switch stream lists the channel's streams and plays the one chosen, which is remembered for the channel. */
    @Test
    public void switchStreamPlaysTheOtherOne() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            assertEquals("the stream it starts with", 0, stream(scenario));
            Keys.chooseOption(scenario, "Switch stream");
            assertEquals("its two streams", 2, (int) Reach.read(scenario, a -> Reach.optionRows(a).size()));
            Keys.okOnRow(scenario, 1);
            assertTrue("the other stream never played", Reach.waitFor(scenario, a ->
                    (int) Reach.field(Reach.call(a, "active"), "sourceIndex") == 1 && PanePlayers.playing(a)));
            assertEquals("remembered for the channel", first.sources.get(1).url, Reach.read(scenario,
                    a -> ((java.util.Map<?, ?>) Reach.call(a, "streamChoices")).get(first.key())));
            assertTrue("back in the options", Reach.read(scenario, a -> Keys.optionsOpen(a) && Keys.option(a, "Switch stream").isFocused()));
            close(scenario);
        }
    }

    private static int stream(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> (int) Reach.field(Reach.call(a, "active"), "sourceIndex"));
    }

    /** With two audio tracks, OK on Audio track plays the other one, and the row says which. */
    @Test
    public void audioTrackPlaysTheOtherLanguage() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            String was = Reach.read(scenario, a -> chosen(a, C.TRACK_TYPE_AUDIO).get(0).language), said = Keys.optionValue(scenario, "Audio track");
            assertTrue("one of its two: " + was, was.equals("en") || was.equals("de"));
            Keys.chooseOption(scenario, "Audio track");
            String other = was.equals("en") ? "de" : "en";
            assertTrue("the other track isn't played", Reach.waitFor(scenario, a -> {
                List<Format> now = chosen(a, C.TRACK_TYPE_AUDIO);
                return now.size() == 1 && other.equals(now.get(0).language);
            }));
            assertTrue("the row still says " + said, Reach.waitFor(scenario, a -> !Reach.optionText(Keys.option(a, "Audio track"), 1).equals(said)));
            close(scenario);
        }
    }

    /** Closed captions: OK turns them on right there, with their looks in the rows below, and off again (owner, 2026-12-31). */
    @Test
    public void captionsAreTurnedOnAndOff() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            assertEquals("Off to start with", I18n.t("Off"), Keys.optionValue(scenario, "Closed captions"));
            int rows = Reach.read(scenario, a -> Reach.optionRows(a).size());
            for (boolean on : new boolean[]{true, false}) {
                Keys.chooseOption(scenario, "Closed captions");
                assertEquals("the rows with captions " + on, on ? rows + 2 : rows, (int) Reach.read(scenario, a -> Reach.optionRows(a).size()));
                assertEquals("captions", on, Reach.read(scenario, a -> (boolean) Reach.call(a, "captionsOn")));
                assertEquals("the row says so", I18n.t(on ? "On" : "Off"), Keys.optionValue(scenario, "Closed captions"));
                assertTrue("not a switch, as in Settings", Reach.read(scenario, a -> {
                    android.view.ViewGroup row = (android.view.ViewGroup) Keys.option(a, "Closed captions");
                    return Reach.isSwitch(row.getChildAt(row.getChildCount() - 1));
                }));
                assertTrue("the highlight left the row", Reach.read(scenario, a -> Keys.option(a, "Closed captions").isFocused()));
            }
            close(scenario);
        }
    }

    /** Groups adds the channel to the group chosen there, and takes it out again; the row names the groups it is in. */
    @Test
    public void groupsAddsTheChannelAndTakesItOut() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            for (int in = 1; in >= 0; in--) {
                Keys.chooseOption(scenario, "Groups");
                Keys.choose(scenario, "0");
                assertTrue("the list of groups stayed", Reach.waitFor(scenario, a -> !Keys.choicesOpen(a), 3_000));
                assertEquals("channels in the group", in, (int) Reach.read(scenario,
                        a -> ((ChannelGroups) Reach.field(a, "channelGroups")).list(GROUP, false).size()));
                assertEquals("what the row says", in == 1 ? GROUP : I18n.t("Not in a group"), Keys.optionValue(scenario, "Groups"));
            }
            close(scenario);
        }
    }

    /** Sleep timer starts the time chosen and says what is left; Off stops it. */
    @Test
    public void theSleepTimerIsSetAndTurnedOff() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            assertEquals("no timer yet", I18n.t("Off"), Keys.optionValue(scenario, "Sleep timer"));
            Keys.chooseOption(scenario, "Sleep timer");
            int half = Reach.read(scenario, Reach::optionTitles).indexOf(I18n.f("%d min", 30));
            assertTrue("no 30 minutes to choose", half > 0);
            Keys.okOnRow(scenario, half);
            int left = Reach.read(scenario, a -> (int) Reach.call(a, "sleepMinutesLeft"));
            assertTrue("minutes left: " + left, left == 30 || left == 29);
            assertTrue("the row should say how long is left", Keys.optionValue(scenario, "Sleep timer").matches(".*(30|29).*"));
            Keys.chooseOption(scenario, "Sleep timer");
            Keys.okOnRow(scenario, 0);
            assertEquals("Off should stop it", 0, (int) Reach.read(scenario, a -> (int) Reach.call(a, "sleepMinutesLeft")));
            assertEquals(I18n.t("Off"), Keys.optionValue(scenario, "Sleep timer"));
            close(scenario);
        }
    }

    /** Change channel opens the channel pop-up, whose Recent tab plays what is chosen; Previous channel goes back. */
    @Test
    public void changeChannelAndPreviousChannelPlayTheirs() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            first.country = TvRepository.UNSORTED; // without a country it has no flag: "ZZ" was there in two boxes (review of 2026-12-31)
            scenario.onActivity(a -> ((Recents) Reach.field(a, "recents")).add(second));
            Reach.playFullScreen(scenario, new ArrayList<>(Collections.singletonList(first)));
            Keys.openOptions(scenario);
            assertTrue("a previous channel with nothing played before", Reach.read(scenario, a -> Keys.option(a, "Previous channel") == null));
            Keys.chooseOption(scenario, "Change channel");
            Keys.chooseFromRecent(scenario, second);
            assertTrue("the channel chosen never played", Reach.waitFor(scenario, a -> Keys.playing(a).key().equals(second.key()), 5_000));
            assertTrue("full screen was left", Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));

            Keys.openOptions(scenario);
            assertEquals("the row should name it alone", first.name, Keys.optionValue(scenario, "Previous channel"));
            Keys.chooseOption(scenario, "Previous channel");
            assertTrue("Previous channel didn't go back", Reach.waitFor(scenario, a -> Keys.playing(a).key().equals(first.key()) && !Keys.optionsOpen(a), 5_000));
            close(scenario);
        }
    }

    /** Stream health and Device status each put their readings on the screen, and take them off. */
    @Test
    public void theReadingsAreShownAndHidden() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            for (String[] tile : new String[][]{{"Stream health", "healthTile"}, {"Device status", "deviceTile"}}) {
                for (boolean shows : new boolean[]{true, false}) {
                    Keys.chooseOption(scenario, tile[0]); // on or off right there
                    assertTrue(tile[0] + (shows ? " never showed" : " never went"), Reach.waitFor(scenario,
                            a -> ((android.view.View) Reach.field(a, tile[1])).isShown() == shows, 10_000));
                    assertTrue("another pop-up opened", Reach.read(scenario, a -> Keys.optionsOpen(a) && Keys.option(a, "Sleep timer") != null));
                    if (shows) assertTrue("its position is out of sight", Reach.waitFor(scenario, a -> {
                        android.view.View position = Keys.option(a, tile[0] + " position");
                        android.graphics.Rect seen = new android.graphics.Rect();
                        return position != null && position.getGlobalVisibleRect(seen) && seen.height() == position.getHeight();
                    }, 3_000));
                    assertEquals("what the row says", I18n.t(shows ? "On" : "Off"), Keys.optionValue(scenario, tile[0]));
                }
            }
            close(scenario);
        }
    }
}
