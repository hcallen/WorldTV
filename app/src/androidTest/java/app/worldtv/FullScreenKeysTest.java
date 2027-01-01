package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Full screen, one stream: what each key of the remote does there. Its channels are the tests' own stream. */
@RunWith(AndroidJUnit4.class)
@androidx.media3.common.util.UnstableApi
public class FullScreenKeysTest {
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private Runnable plays, settings;
    private ServerSocket server;

    @Before
    public void serve() throws IOException {
        plays = Reach.keepPlays();
        settings = Reach.keep(Reach.prefs("worldtv"), "set_infoSecs", "set_skipBrokenZap");
        Reach.startOnTheMenu();
        server = PanePlayers.serveLive(workers);
    }

    @After
    public void putBack() throws IOException {
        server.close();
        workers.shutdownNow();
        settings.run();
        plays.run();
    }

    private List<Channel> three() throws IOException {
        List<Channel> out = new ArrayList<>();
        for (String name : new String[]{"One", "Two", "Three"}) out.add(PanePlayers.channel(server, "full-screen-" + name, "Keys " + name, name + "-live.m3u8")); // a stream each, for multi-view
        return out;
    }

    private static boolean info(MainActivity a) {
        return ((View) Reach.field(a, "infoBar")).isShown();
    }

    private static boolean full(MainActivity a) {
        return (boolean) Reach.field(a, "fullscreen");
    }

    private static void plays(ActivityScenario<MainActivity> scenario, String after, Channel c) {
        assertTrue(after + " should play " + c.name + ", not " + Reach.read(scenario, a -> Keys.playing(a).name),
                Reach.waitFor(scenario, a -> Keys.playing(a).key().equals(c.key()), 5_000));
    }

    /** OK shows and hides the channel's info; BACK closes it before it leaves full screen (owner, 2026-12-29). */
    @Test
    public void okShowsAndHidesTheInfoAndBackClosesItBeforeItLeaves() throws IOException {
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        List<Channel> three = three();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, three);
            scenario.onActivity(a -> Reach.call(a, "dismissInfo"));
            Keys.ok();
            assertTrue("OK should show the info", Reach.waitFor(scenario, FullScreenKeysTest::info, 3_000));
            assertTrue("the info should name the channel", Reach.read(scenario, a -> ((TextView) Reach.field(a, "infoName")).getText().toString()).startsWith("Keys One"));
            Keys.ok();
            assertTrue("OK again should hide it", Reach.waitFor(scenario, a -> !info(a), 3_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertFalse("▶ showed the info", Reach.waitFor(scenario, FullScreenKeysTest::info, 1_000));
            Keys.ok();
            assertTrue("OK should show the info", Reach.waitFor(scenario, FullScreenKeysTest::info, 3_000));
            String keys = Reach.read(scenario, a -> ((TextView) Reach.field(a, "infoHint")).getText().toString().replace('\u00a0', ' '));
            assertTrue("the hints don't say what closes it: " + keys, keys.contains("Close overlay"));
            Keys.back();
            assertTrue("BACK should close the info first", Reach.waitFor(scenario, a -> !info(a), 3_000));
            assertTrue("BACK left full screen with the info still up", Reach.read(scenario, FullScreenKeysTest::full));
            Keys.back();
            assertTrue("BACK should leave full screen", Reach.waitFor(scenario, a -> !full(a), 5_000));
            plays(scenario, "the preview", three.get(0));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * ◀ leaves full screen at once, its info up or not, and held goes no further than the list; ▶ does nothing there (owner,
     * 2026-12-30: "in full screen and only one stream is being watched, then left can take you back").
     */
    @Test
    public void leftLeavesFullScreenAndRightDoesnt() throws IOException {
        List<Channel> three = three();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, three);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertFalse("▶ left full screen", Reach.waitFor(scenario, a -> !full(a), 1_500));
            scenario.onActivity(a -> Reach.call(a, "showInfo"));
            assertTrue("its info isn't up", Reach.waitFor(scenario, a -> ((android.view.View) Reach.field(a, "infoBar")).isShown(), 5_000));
            Reach.hold(KeyEvent.KEYCODE_DPAD_LEFT, 12);
            assertTrue("◀ held should stop at the list", Reach.waitFor(scenario, a -> !full(a) && Reach.channelList(a).hasFocus(), 5_000));
            plays(scenario, "◀", three.get(0));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** The info goes by itself, after as long as Channel info in full screen says. */
    @Test
    public void theInfoGoesByItselfAfterTheTimeInSettings() throws IOException {
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "3").commit();
        List<Channel> three = three();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, three);
            scenario.onActivity(a -> {
                Reach.call(a, "dismissInfo");
                Reach.call(a, "showInfo");
                assertTrue("no info", info(a));
            });
            assertTrue("still there after twice its 3 seconds", Reach.waitFor(scenario, a -> !info(a), 6_000));
            assertTrue("full screen went with it", Reach.read(scenario, FullScreenKeysTest::full));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** ▼ is the next channel of the list and ▲ the one before, round its ends; the remote's Previous keys go back and forth. */
    @Test
    public void upDownAndPreviousChangeTheChannel() throws IOException {
        List<Channel> three = three();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, three);
            List<String> said = Reach.messages(scenario, () -> Keys.give(scenario, KeyEvent.KEYCODE_LAST_CHANNEL));
            assertTrue("nothing played before: " + said, said.contains(I18n.t("No previous channel yet")));
            plays(scenario, "Last channel with none before", three.get(0));
            Keys.down();
            plays(scenario, "▼", three.get(1));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            plays(scenario, "▲", three.get(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            plays(scenario, "▲ on the first", three.get(2));
            Keys.give(scenario, KeyEvent.KEYCODE_LAST_CHANNEL);
            plays(scenario, "Last channel", three.get(0));
            Keys.give(scenario, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            plays(scenario, "Previous", three.get(2));
            Keys.down();
            plays(scenario, "▼ on the last", three.get(0));
            Reach.press(KeyEvent.KEYCODE_CHANNEL_DOWN);
            plays(scenario, "CH−", three.get(2));
            Reach.press(KeyEvent.KEYCODE_CHANNEL_UP);
            plays(scenario, "CH+", three.get(0));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /**
     * TV and Radio each go back to what played before there (owner, 2026-12-30: "I would've expected it to offer to take me to the
     * previous station"), whatever the other one played in between; coming back to the same one forgets nothing.
     */
    @Test
    public void previousStaysInTvOrInRadio() throws IOException {
        List<Channel> tv = three(), radio = new ArrayList<>();
        for (Channel c : tv) {
            Channel station = new Channel(true, c.key() + "-radio", c.name + " FM");
            station.sources.add(c.sources.get(0));
            radio.add(station);
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, tv);
            tune(scenario, tv, 1, "Keys One");
            tune(scenario, radio, 0, null); // the first station: no channel is offered
            tune(scenario, radio, 1, "Keys One FM");
            tune(scenario, tv, 1, "Keys One"); // back on the same channel
            tune(scenario, tv, 2, "Keys Two");
            tune(scenario, radio, 2, "Keys Two FM"); // the station played last
            Keys.openOptions(scenario);
            assertTrue("no station offered", Reach.read(scenario, a -> Keys.option(a, "Previous channel") == null && Keys.option(a, "Previous station") != null));
            Keys.chooseOption(scenario, "Previous station");
            plays(scenario, "Previous station", radio.get(1));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** The same when TV and Radio change places by the menu's switch, which stops what plays (review of 2026-12-31: Previous was forgotten there). */
    @Test
    public void previousStaysThroughTheSwitch() throws IOException {
        List<Channel> tv = three(), radio = new ArrayList<>();
        for (Channel c : tv) {
            Channel station = new Channel(true, c.key() + "-radio", c.name + " FM");
            station.sources.add(c.sources.get(0));
            radio.add(station);
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            tune(scenario, tv, 0, null);
            tune(scenario, tv, 1, "Keys One");
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            tune(scenario, radio, 0, null); // the first station: no channel is offered
            tune(scenario, radio, 1, "Keys One FM");
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            tune(scenario, tv, 2, "Keys Two"); // what played last in TV
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            tune(scenario, radio, 1, "Keys One FM"); // the last station again: the one before it
            // Multi-view meanwhile, in which the first stream goes: the one left took its place without what it knew (review of 2026-12-31).
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            tune(scenario, tv, 0, "Keys Three");
            scenario.onActivity(a -> {
                Reach.call(a, "enterFullscreen");
                Reach.call(a, "addMultiViewStream", tv, 1);
                assertEquals(2, (int) Reach.field(a, "splitCount"));
                Reach.set(a, "splitActive", 1);
                Reach.call(a, "exitSplitScreen", true);
                assertEquals("Keys Two", ((Channel) Reach.call(a, "current")).name);
                Reach.call(a, "exitFullscreen");
                Reach.call(a, "switchMode", true);
            });
            tune(scenario, radio, 2, "Keys Two FM");
            // The first of three removed.
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            tune(scenario, tv, 0, "Keys Two");
            scenario.onActivity(a -> {
                Reach.call(a, "enterFullscreen");
                Reach.call(a, "addMultiViewStream", tv, 1);
                Reach.call(a, "addMultiViewStream", tv, 2);
                assertEquals(3, (int) Reach.field(a, "splitCount"));
                Reach.set(a, "splitActive", 0);
                Reach.call(a, "removeActiveMultiViewStream");
                Reach.call(a, "exitSplitScreen", true);
                Reach.call(a, "exitFullscreen");
                Reach.call(a, "switchMode", true);
            });
            tune(scenario, radio, 0, "Keys Three FM");
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", false);
                PanePlayers.stop(a);
            });
        }
    }

    /** Plays that one; Previous then goes to the one of this name, or nowhere. */
    private static void tune(ActivityScenario<MainActivity> scenario, List<Channel> list, int at, String before) {
        scenario.onActivity(a -> {
            Object pane = Reach.call(a, "active");
            Reach.call(pane, "play", list, at);
            Reach.set(pane, "failed", false);
            Channel prev = (Channel) Reach.field(pane, "prevChannel");
            assertEquals("before " + list.get(at).name, before, prev == null ? null : prev.name);
        });
    }

    /** Radio in full screen: ▼ is the next station, and the options change stations and go back, with nothing of a picture's in them. */
    @Test
    public void aStationsKeysAndOptionsAreRadios() throws IOException {
        List<Channel> stations = new ArrayList<>();
        for (Channel tv : three()) {
            Channel station = new Channel(true, tv.key() + "-radio", tv.name + " FM");
            station.sources.add(tv.sources.get(0));
            stations.add(station);
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, stations);
            Keys.down();
            plays(scenario, "▼", stations.get(1));
            // Not that BACK leaves it (owner, 2026-12-30: "you can remove the back exits hint on the overlay").
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                assertEquals("▲ ▼ Change station Hold OK Open options", Reach.words(a, "infoHint"));
            });
            Keys.openOptions(scenario);
            scenario.onActivity(a -> {
                assertTrue("no Change station", Keys.option(a, "Change station") != null);
                for (String tv : new String[]{"Add stream", "Change channel", "Quality", "Closed captions"}) {
                    assertTrue(tv + " in " + Reach.optionTitles(a), Keys.option(a, tv) == null);
                }
            });
            Keys.chooseOption(scenario, "Previous station");
            plays(scenario, "Previous station", stations.get(0));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** From a list: OK plays in the preview, OK again goes to full screen, BACK back to the list, and BACK there opens the menu; ▶ and ◀ go the same way: menu, list, full screen. */
    @Test
    public void okGoesToFullScreenAndBackToTheListAndThenToTheMenu() throws IOException {
        List<Channel> three = three();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Recents recents = (Recents) Reach.field(a, "recents");
                recents.clear();
                for (Channel c : three) recents.add(c); // the last one is listed first
            });
            Keys.open(scenario, Group.RECENT);
            assertTrue("Recent never listed them", Reach.waitFor(scenario, a -> Reach.shown(a).size() == 3 && Reach.channelList(a).hasFocus()));
            Keys.ok();
            plays(scenario, "OK in the list", three.get(2));
            assertFalse("one OK is the preview, not full screen", Reach.read(scenario, FullScreenKeysTest::full));
            hint(scenario, "OK or ▶ Show preview in full screen");
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ in the list should go to full screen", Reach.waitFor(scenario, FullScreenKeysTest::full, 5_000));
            plays(scenario, "▶", three.get(2));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should go back to the list", Reach.waitFor(scenario, a -> !full(a) && Reach.channelList(a).hasFocus(), 5_000));
            // From another row too it is what plays that fills the screen, and a held ▶ does the same (owner, 2026-12-31).
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            hint(scenario, "▶ Show preview in full screen"); // OK would play that row in the preview
            Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT, 12);
            assertTrue("▶ held should go to full screen", Reach.waitFor(scenario, FullScreenKeysTest::full, 5_000));
            plays(scenario, "▶ held", three.get(2));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should go back to the list", Reach.waitFor(scenario, a -> !full(a) && Reach.channelList(a).hasFocus(), 5_000));
            assertEquals("◀ lost the row ▶ was held on", 1, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ from another row should go to full screen", Reach.waitFor(scenario, FullScreenKeysTest::full, 5_000));
            plays(scenario, "▶ from another row", three.get(2));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue(Reach.waitFor(scenario, a -> !full(a) && Reach.channelList(a).hasFocus(), 5_000));
            assertEquals("◀ lost the row one was on", 1, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            // Another channel chosen in full screen: that one's row then.
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue(Reach.waitFor(scenario, FullScreenKeysTest::full, 5_000));
            Keys.down();
            Keys.down();
            plays(scenario, "▼ twice", three.get(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue(Reach.waitFor(scenario, a -> !full(a) && Reach.channelList(a).hasFocus(), 5_000));
            assertTrue("not on the row that plays now", Reach.waitFor(scenario, a -> {
                int at = Reach.channelList(a).getSelectedItemPosition();
                return at >= 0 && Reach.shown(a).get(at).key().equals(three.get(0).key());
            }, 5_000));
            hint(scenario, "OK or ▶ Show preview in full screen");
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ in the list should open the menu", Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus(), 5_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should close the menu", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus(), 5_000));
            Keys.ok();
            assertTrue("OK again should go to full screen", Reach.waitFor(scenario, FullScreenKeysTest::full, 5_000));
            scenario.onActivity(a -> Reach.call(a, "dismissInfo"));
            Keys.back();
            assertTrue("BACK should go back to the list", Reach.waitFor(scenario, a -> !full(a) && Reach.channelList(a).hasFocus(), 5_000));
            plays(scenario, "the preview", three.get(0));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK in the list should open the menu", Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus(), 5_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus(), 5_000));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** Hold OK and Menu open the options, BACK closes them; Bookmark opens the channel's groups, and BACK closes those. */
    @Test
    public void holdOkMenuAndBookmarkOpenTheirPopUps() throws IOException {
        List<Channel> three = three();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, three);
            Keys.openOptions(scenario);
            assertEquals("the options of", "📺  Keys One", Reach.read(scenario, a -> ((TextView) Reach.field(a, "quickMenuTitle")).getText().toString()));
            Keys.back();
            assertTrue("BACK should close the options", Reach.waitFor(scenario, a -> !Keys.optionsOpen(a), 3_000));
            Keys.give(scenario, KeyEvent.KEYCODE_MENU);
            assertTrue("Menu should open the options", Reach.read(scenario, Keys::optionsOpen));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ closed the options", Reach.read(scenario, Keys::optionsOpen));
            Keys.back();
            assertTrue("BACK should close the options", Reach.waitFor(scenario, a -> !Keys.optionsOpen(a), 3_000));
            Keys.give(scenario, KeyEvent.KEYCODE_BOOKMARK);
            assertTrue("Bookmark should open the channel's groups", Reach.read(scenario, Keys::choicesOpen));
            assertEquals("of another channel", "Keys One", Reach.read(scenario, a -> ((TextView) Reach.field(a, "listPickerSays")).getText().toString())); // it has no country or stream to tell of
            Keys.back();
            assertTrue("BACK should close the groups", Reach.waitFor(scenario, a -> !Keys.choicesOpen(a), 3_000));
            assertTrue("something left full screen", Reach.read(scenario, FullScreenKeysTest::full));
            plays(scenario, "none of these keys", three.get(0));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** OK on a channel that failed tries it again, and it plays when its server is back. */
    @Test
    public void okTriesAFailedChannelAgain() throws IOException {
        AtomicBoolean there = new AtomicBoolean();
        try (ServerSocket gone = PanePlayers.serve("hls/muxed", workers, path -> there.get());
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> one = new ArrayList<>();
            one.add(PanePlayers.channel(gone, "full-screen-gone", "Keys gone", "index.m3u8"));
            Reach.playFullScreen(scenario, one);
            assertTrue("it never failed", Reach.waitFor(scenario, FullScreenKeysTest::failed, 90_000));
            there.set(true);
            Keys.ok();
            assertTrue("OK didn't play it again", Reach.waitFor(scenario, a -> !failed(a) && PanePlayers.playing(a), 30_000));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    private static boolean failed(MainActivity a) {
        return (boolean) Reach.field(Reach.call(a, "active"), "failed");
    }

    /** With Skip broken channels while surfing on, ▼ goes on past a channel that doesn't play; off, it stays on it and says so. */
    @Test
    public void surfingSkipsABrokenChannelOnlyWithThatSettingOn() throws IOException {
        List<Channel> three = three();
        try (ServerSocket gone = PanePlayers.serve("hls/muxed", workers, path -> false);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            three.set(1, PanePlayers.channel(gone, "full-screen-broken", "Keys broken", "index.m3u8"));
            Reach.prefs("worldtv").edit().putString("set_skipBrokenZap", "on").commit();
            Reach.playFullScreen(scenario, three);
            Keys.down();
            plays(scenario, "▼", three.get(1));
            assertTrue("it never went on to the next", Reach.waitFor(scenario, a -> Keys.playing(a).key().equals(three.get(2).key()), 90_000));

            Reach.prefs("worldtv").edit().putString("set_skipBrokenZap", "off").commit();
            scenario.onActivity(a -> Reach.call(a, "play", three, 0, true));
            Keys.down();
            plays(scenario, "▼", three.get(1));
            assertTrue("it never failed", Reach.waitFor(scenario, a -> failed(a) || !Keys.playing(a).key().equals(three.get(1).key()), 90_000));
            scenario.onActivity(a -> {
                assertEquals("it went on with the setting off", three.get(1).key(), Keys.playing(a).key());
                assertEquals("it is about to go on", 0, (int) Reach.field(Reach.call(a, "active"), "zapDirection"));
                TextView says = (TextView) Reach.field(Reach.call(a, "active"), "status");
                assertTrue("it says nothing", says.isShown() && says.getText().length() > 0);
                PanePlayers.stop(a);
            });
        }
    }

    /** The list's last key, of how to get to full screen (owner, 2026-12-30). */
    private static void hint(ActivityScenario<MainActivity> scenario, String says) {
        assertTrue("the keys: " + Reach.read(scenario, a -> Reach.words(a, "hintsView")), Reach.waitFor(scenario, a -> {
            String keys = Reach.words(a, "hintsView");
            return keys.endsWith(says) && keys.contains("OK or ▶") == says.startsWith("OK");
        }, 30_000)); // it is told of once the channel plays
    }
}
