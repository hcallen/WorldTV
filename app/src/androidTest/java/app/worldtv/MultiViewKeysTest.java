package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.lang.reflect.Array;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Multi-view with the remote: adding, changing, enlarging and removing streams, and moving the sound. Its channels are the tests' own stream. */
@RunWith(AndroidJUnit4.class)
@androidx.media3.common.util.UnstableApi
public class MultiViewKeysTest {
    private static final String GROUP = "Multi-view test";
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final List<Channel> three = new ArrayList<>();
    private Runnable plays, settings;
    private ServerSocket server;

    @Before
    public void serve() throws IOException {
        plays = Reach.keepPlays();
        settings = Reach.keep(Reach.prefs("worldtv"), "groups", "set_multiFocus", "set_multiVertical");
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putString("set_multiFocus", "off").putString("set_multiVertical", "off").commit();
        server = PanePlayers.serveLive(workers);
        for (String name : new String[]{"one", "two", "three"}) three.add(PanePlayers.channel(server, "multi-" + name, "Multi " + name, name + "-live.m3u8")); // each its own address: one stream never plays in two panes
    }

    @After
    public void putBack() throws IOException {
        server.close();
        workers.shutdownNow();
        settings.run();
        plays.run();
    }

    /** The first n of the three side by side, in full screen. */
    private void start(ActivityScenario<MainActivity> scenario, int n) {
        Reach.tv(scenario);
        scenario.onActivity(a -> {
            for (Channel c : three) ((Recents) Reach.field(a, "recents")).add(c); // what the pop-up's Recent tab offers
        });
        Reach.playFullScreen(scenario, new ArrayList<>(three));
        scenario.onActivity(a -> {
            for (int i = 1; i < n; i++) Reach.call(a, "addMultiViewStream", new ArrayList<>(three), i);
        });
        assertEquals("streams on screen", n, count(scenario));
    }

    private static int count(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> (int) Reach.field(a, "splitCount"));
    }

    private static Object pane(MainActivity a, int i) {
        return Array.get(Reach.field(a, "panes"), i);
    }

    /** The channels on screen, by name, in their panes' order. */
    private static List<String> names(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < (int) Reach.field(a, "splitCount"); i++) out.add(((Channel) Reach.field(pane(a, i), "channel")).name);
            return out;
        });
    }

    private static int active(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> (int) Reach.field(a, "splitActive"));
    }

    /** ▶ to the stream beside the first; the first press may only bring the outline back. */
    private static void right(ActivityScenario<MainActivity> scenario) {
        assertEquals("it starts on the first stream", 0, active(scenario));
        for (int press = 0; press < 2 && active(scenario) == 0; press++) Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue("▶ never left the first stream", active(scenario) != 0);
    }

    /** Only this pane is heard. */
    private static void heard(ActivityScenario<MainActivity> scenario, int which) {
        assertTrue("the sound isn't stream " + (which + 1) + "'s alone", Reach.waitFor(scenario, a -> {
            for (int i = 0; i < (int) Reach.field(a, "splitCount"); i++) if ((boolean) Reach.field(pane(a, i), "audible") != (i == which)) return false;
            return true;
        }, 5_000));
    }

    private static void close(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            Reach.call(a, "exitSplitScreen", true);
            PanePlayers.stop(a);
        });
    }

    /** Add stream in the options opens the channel pop-up, and what is chosen there plays beside the first. */
    @Test
    public void addStreamPutsAChannelBesideTheFirst() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 1);
            Keys.openOptions(scenario);
            Keys.chooseOption(scenario, "Add stream");
            Keys.chooseFromRecent(scenario, three.get(2));
            assertEquals(Arrays.asList("Multi one", "Multi three"), names(scenario));
            heard(scenario, 0);
            assertTrue("full screen was left", Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            close(scenario);
        }
    }

    /** The arrows take the outline, and the sound with it, to the next stream and back. */
    @Test
    public void theArrowsMoveTheSound() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 2);
            heard(scenario, 0);
            right(scenario);
            heard(scenario, 1);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("◀ should go back to the first", 0, active(scenario));
            heard(scenario, 0);
            assertEquals("an arrow changed a channel", Arrays.asList("Multi one", "Multi two"), names(scenario));
            close(scenario);
        }
    }

    /** OK changes the stream that has the outline, and only that one. */
    @Test
    public void okChangesTheOutlinedStream() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 2);
            right(scenario);
            Keys.ok();
            Keys.chooseFromRecent(scenario, three.get(2));
            assertTrue("it never changed: " + names(scenario), Reach.waitFor(scenario,
                    a -> ((Channel) Reach.field(pane(a, 1), "channel")).name.equals("Multi three"), 5_000));
            assertEquals(Arrays.asList("Multi one", "Multi three"), names(scenario));
            close(scenario);
        }
    }

    /** Remove this stream takes away the outlined one and leaves the others; of two, the other one stays, in full screen. */
    @Test
    public void removeTakesAwayTheOutlinedStream() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 3);
            right(scenario);
            for (int left = 2; left >= 1; left--) {
                List<String> stay = names(scenario);
                stay.remove(active(scenario)); // by its place
                Keys.openOptions(scenario);
                Keys.chooseOption(scenario, "Remove this stream");
                assertEquals("streams left", left, count(scenario));
                assertEquals(stay, names(scenario));
            }
            assertTrue("the last one isn't in full screen", Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            heard(scenario, 0);
            close(scenario);
        }
    }

    /** Watch this one full screen leaves only the outlined stream. */
    @Test
    public void watchThisOneLeavesOnlyTheOutlinedStream() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 2);
            right(scenario);
            Keys.openOptions(scenario);
            Keys.chooseOption(scenario, "Watch this one full screen");
            assertEquals(java.util.Collections.singletonList("Multi two"), names(scenario));
            assertTrue("full screen was left", Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            heard(scenario, 0);
            close(scenario);
        }
    }

    /** In the layout with a large stream, Put in main view makes the outlined small one the large one; the large one has no such row. */
    @Test
    public void putInMainViewMakesTheOutlinedStreamLarge() {
        Reach.prefs("worldtv").edit().putString("set_multiFocus", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 2);
            assertTrue("the first isn't the large one", Reach.waitFor(scenario, a -> width(a, 0) > width(a, 1) && width(a, 1) > 0));
            Keys.openOptions(scenario);
            assertNull("the large one can't be made large", Reach.read(scenario, a -> Keys.option(a, "Put in main view")));
            Keys.back();
            right(scenario);
            Keys.openOptions(scenario);
            assertNotNull("no Put in main view", Reach.read(scenario, a -> Keys.option(a, "Put in main view")));
            Keys.chooseOption(scenario, "Put in main view");
            assertTrue("the second never grew", Reach.waitFor(scenario, a -> width(a, 1) > width(a, 0) && width(a, 0) > 0));
            assertEquals("the channels stay where they are", Arrays.asList("Multi one", "Multi two"), names(scenario));
            heard(scenario, 1);
            close(scenario);
        }
    }

    private static int width(MainActivity a, int pane) {
        return ((View) Reach.field(pane(a, pane), "box")).getWidth();
    }

    /** BACK goes back to the page, with every stream kept in the preview. */
    @Test
    public void backKeepsTheStreams() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            start(scenario, 2);
            Keys.back();
            assertTrue("BACK should leave full screen", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen"), 5_000));
            assertEquals(Arrays.asList("Multi one", "Multi two"), names(scenario));
            close(scenario);
        }
    }

    /** Open in multi-view, on the Groups page, plays the group's channels together, the first with the sound. */
    @Test
    public void openInMultiViewPlaysTheWholeGroup() {
        Reach.prefs("worldtv").edit().putString("groups", "[]").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                groups.add(GROUP, false);
                for (Channel c : three) groups.toggle(GROUP, c, -1);
            });
            Keys.open(scenario, Group.GROUPS);
            assertTrue("no Open in multi-view", Reach.waitFor(scenario, a -> Reach.chip(a, "browseCountryRow", "multi") != null));
            List<String> listed = Reach.read(scenario, a -> Waits.names(Reach.shown(a)));
            assertEquals("the group's three", 3, listed.size());
            scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "multi").requestFocus());
            Keys.ok();
            assertTrue("never in full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            assertEquals(listed, names(scenario));
            heard(scenario, 0);
            assertFalse("the page is still in front", Reach.read(scenario, a -> Reach.channelList(a).hasFocus()));
            close(scenario);
        }
    }
}
