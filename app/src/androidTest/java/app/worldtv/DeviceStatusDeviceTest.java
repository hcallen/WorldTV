package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;

/**
 * Device status (owner, 2026-12-28: "a device status display like there is in Sidestream. Make sure it doesn't affect
 * the Stream health display and its position is correct"), with real channels, or a stored stream where any will do: a tile of the TV's own readings in
 * its corner of the screen, which never moves Stream health nor covers it, whatever corners the two are given; its
 * row is the last of the options pop-up; and it is sampled only while it shows.
 */
@RunWith(AndroidJUnit4.class)
public class DeviceStatusDeviceTest {
    private static final String[] KEYS = {"set_health", "set_healthCorner", "set_device", "set_deviceCorner", "set_infoSecs"};
    /** Puts back what playing real channels changed, and the four settings, once the activity has closed. */
    private Runnable putBack, settings;

    @Before
    public void keep() {
        putBack = Reach.keepPlays();
        settings = Reach.keep(Reach.prefs("worldtv"), KEYS);
    }

    @After
    public void putBack() {
        settings.run();
        putBack.run();
    }

    /** Sets the four settings before WorldTV opens. */
    private static void choose(String health, String healthCorner, String device, String deviceCorner) {
        Reach.prefs("worldtv").edit().putString(KEYS[0], health).putString(KEYS[1], healthCorner)
                .putString(KEYS[2], device).putString(KEYS[3], deviceCorner).commit();
    }

    /** Sets them while it is open, as Settings does: saved, then each tile told. */
    private static void choose(ActivityScenario<MainActivity> scenario, String health, String healthCorner, String device, String deviceCorner) {
        scenario.onActivity(a -> {
            ((SharedPreferences) Reach.field(a, "prefs")).edit().putString(KEYS[0], health).putString(KEYS[1], healthCorner)
                    .putString(KEYS[2], device).putString(KEYS[3], deviceCorner).commit();
            Reach.call(a, "syncHealth");
            Reach.call(a, "syncDevice");
        });
    }

    private static TextView health(MainActivity a) {
        return (TextView) Reach.field(a, "healthTile");
    }

    private static TextView device(MainActivity a) {
        return (TextView) Reach.field(a, "deviceTile");
    }

    /** A tile is hidden, or shows with its readings and has been laid out with them. */
    private static boolean settled(TextView tile) {
        return tile.getVisibility() != View.VISIBLE || tile.getWidth() > 0 && tile.length() > 0 && !tile.isLayoutRequested();
    }

    /** Waits until both tiles are as the settings say and laid out. */
    private static void settle(ActivityScenario<MainActivity> scenario, boolean health, boolean device) {
        assertTrue("the tiles never settled (Stream health " + health + ", Device status " + device + ")", Reach.waitFor(scenario, a ->
                health(a).isShown() == health && device(a).isShown() == device && settled(health(a)) && settled(device(a))
                        && !((View) Reach.field(a, "root")).isLayoutRequested()));
    }

    /**
     * Four streams with one large (Focus): the three small ones are a narrow column on the right, each with its
     * name. With both tiles at the top right, Device status stays in that column only where it fits between the names
     * (it is lower on a TV that can tell less of itself); with no room there it goes beside Stream health and still
     * shows. At the bottom right Stream health steps over the last stream's name instead of covering it, and Device
     * status again covers neither it nor a name.
     */
    @Test
    public void besideMultiViewsColumnOfSmallStreamsNothingIsCoveredOrMissing() {
        choose("on", "top-right", "on", "top-right");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> four = Reach.playFullScreen(scenario, 4);
            settle(scenario, true, true);
            scenario.onActivity(a -> {
                stopReading(a); // before Stream health gets multi-view's width: a reading that comes then would hide a width that was lost
                for (int i = 1; i < 4; i++) Reach.call(a, "addMultiViewStream", four, i);
            });
            assertTrue("multi-view didn't open four streams", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 4));
            for (String row : new String[]{"top", "bottom"}) {
                choose(scenario, "on", row + "-right", "on", row + "-right");
                scenario.onActivity(a -> {
                    Reach.call(Reach.field(a, "multiLayout"), "choose", MultiLayout.FOCUS, 4, Reach.field(a, "splitActive"));
                    Reach.call(a, "layoutPlayer");
                    Reach.call(a, "showSplitBar");
                });
                // At once, not only with the next reading a second later (found 2026-12-29).
                assertTrue(row + ": Device status isn't as wide as Stream health, in its corner", Reach.waitFor(scenario, a ->
                        health(a).getWidth() > 0 && device(a).getWidth() >= health(a).getWidth(), 5_000));
                assertTrue(row + ": Device status doesn't show", Reach.waitFor(scenario, a -> health(a).isShown() && device(a).isShown()
                        && settled(health(a)) && settled(device(a)) && !((View) Reach.field(a, "root")).isLayoutRequested()));
                scenario.onActivity(a -> {
                    Rect h = Reach.place(health(a)), d = Reach.place(device(a)), screen = Reach.place((View) Reach.field(a, "root"));
                    Rect bar = Reach.place((View) Reach.field(a, "splitBar"));
                    assertTrue(row + ": Stream health isn't whole on the screen: " + h, screen.contains(h));
                    assertTrue(row + ": Device status isn't whole on the screen: " + d, screen.contains(d));
                    assertTrue(row + ": Device status is on the keys along the bottom: " + d, d.bottom <= bar.top);
                    assertFalse(row + ": they cover each other: " + h + " and " + d, Rect.intersects(h, d));
                    int room = roomInColumn(names(a, 4), h, row.equals("top") ? h.bottom : screen.top, row.equals("top") ? bar.top : h.top, (int) Reach.call(a, "dp", 6f));
                    String where = row + ": " + d + ", Stream health " + h + ", room between the names " + room;
                    if (room < d.height()) assertTrue("no room in the column, and Device status isn't beside Stream health, toward the middle: " + where, d.right < h.left);
                    else if (room >= d.height() + (int) Reach.call(a, "dp", 8f)) assertEquals("room in its corner's column, and Device status isn't there: " + where, h.right, d.right);
                    for (View name : names(a, 4)) {
                        assertFalse(row + ": Stream health covers a stream's name: " + h + " over " + Reach.place(name), Rect.intersects(h, Reach.place(name)));
                        assertFalse(row + ": Device status covers a stream's name: " + d + " over " + Reach.place(name), Rect.intersects(d, Reach.place(name)));
                    }
                });
            }
            // With the names gone again there is room in the column: in its corner, right above Stream health.
            scenario.onActivity(a -> Reach.call(a, "hideSplitHud"));
            assertTrue("Device status didn't go back above Stream health", Reach.waitFor(scenario, a -> device(a).isShown()
                    && Reach.place(device(a)).right == Reach.place(health(a)).right && Reach.place(device(a)).bottom < Reach.place(health(a)).top));
            scenario.onActivity(a -> Reach.call(a, "exitSplitScreen", true));
            Reach.exitFullScreen(scenario);
        }
    }

    /** No more samples: what the tile does next it does without the help of a new reading laying it out again. */
    private static void stopReading(MainActivity a) {
        ((android.os.Handler) Reach.field(a, "ui")).removeCallbacks((Runnable) Reach.field(a, "deviceTick"));
    }

    /**
     * Badges that come while the channel's bar is up (a picture's size arrives after the bar) are kept clear of at
     * once, not at the next reading: with the tiles in both top corners the badges are between them, and a row of
     * them that reaches Device status sends it below.
     */
    @Test
    public void badgesThatComeAreKeptClearOfAtOnce() {
        choose("on", "top-left", "on", "top-right");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            scenario.onActivity(a -> Reach.call(a, "showInfo"));
            settle(scenario, true, true);
            scenario.onActivity(a -> {
                stopReading(a);
                for (int i = 0; i < 4; i++) Reach.call(a, "infoBadge", "Nature and animals 1080p");
            });
            assertTrue("the badges were never laid out", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "infoBadges")).isLayoutRequested()
                    && !((View) Reach.field(a, "root")).isLayoutRequested()));
            scenario.onActivity(a -> {
                assertTrue("the channel's bar isn't up any more", ((View) Reach.field(a, "infoBar")).isShown());
                assertTrue("Device status doesn't show", device(a).isShown());
                Rect d = Reach.place(device(a));
                ViewGroup badges = (ViewGroup) Reach.field(a, "infoBadges");
                int reach = 0;
                for (int i = 0; i < badges.getChildCount(); i++) {
                    View badge = badges.getChildAt(i);
                    if (!badge.isShown()) continue;
                    if (Reach.place(badge).right > d.left) reach++;
                    assertFalse("a badge covers Device status: " + Reach.place(badge) + " over " + d, Rect.intersects(d, Reach.place(badge)));
                }
                assertTrue("no badge reaches Device status' side: nothing was checked", reach > 0);
                assertTrue("Device status isn't whole on the screen: " + d, Reach.place((View) Reach.field(a, "root")).contains(d));
            });
            Reach.exitFullScreen(scenario);
        }
    }

    /**
     * A stream of multi-view that moves without changing size (as when another is removed) has its name somewhere
     * else: both tiles keep clear of where it is now, at once.
     */
    @Test
    public void aStreamThatMovesHasItsNameKeptClearOfWhereItIsNow() {
        choose("on", "top-left", "on", "top-left");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", two, 1));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> Reach.call(a, "showSplitBar"));
            settle(scenario, true, true);
            int[] was = new int[1];
            scenario.onActivity(a -> {
                stopReading(a);
                Object pane = Array.get(Reach.field(a, "panes"), 0);
                was[0] = Reach.place(names(a, 2).get(0)).top;
                android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) ((View) Reach.field(pane, "box")).getLayoutParams();
                Reach.call(pane, "place", lp.leftMargin, lp.topMargin + (int) Reach.call(a, "dp", 40f), lp.width, lp.height, (int) Reach.field(pane, "baseCaptionSize"));
            });
            assertTrue("the stream never moved", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "root")).isLayoutRequested()
                    && Reach.place(names(a, 2).get(0)).top != was[0]));
            scenario.onActivity(a -> {
                Rect h = Reach.place(health(a)), d = Reach.place(device(a));
                View name = names(a, 2).get(0);
                assertEquals("the name didn't move with its stream", was[0] + (int) Reach.call(a, "dp", 40f), Reach.place(name).top);
                assertFalse("Stream health covers the name where it is now: " + h + " over " + Reach.place(name), Rect.intersects(h, Reach.place(name)));
                assertFalse("Device status covers the name where it is now: " + d + " over " + Reach.place(name), Rect.intersects(d, Reach.place(name)));
                assertTrue("Stream health isn't below the name", h.top >= Reach.place(name).bottom);
                assertFalse("they cover each other: " + h + " and " + d, Rect.intersects(h, d));
            });
            scenario.onActivity(a -> Reach.call(a, "exitSplitScreen", true));
            Reach.exitFullScreen(scenario);
        }
    }

    /** The names of multi-view's first n streams, which must be showing. */
    private static List<View> names(MainActivity a, int n) {
        List<View> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            View name = (View) Reach.field(Array.get(Reach.field(a, "panes"), i), "badge");
            assertTrue("stream " + (i + 1) + "'s name doesn't show", name.isShown() && name.getWidth() > 0);
            out.add(name);
        }
        return out;
    }

    /** The highest free stretch from top to bottom in a tile's column, a gap kept to each stream's name in it. */
    private static int roomInColumn(List<View> names, Rect tile, int top, int bottom, int gap) {
        List<Rect> taken = new ArrayList<>();
        for (View name : names) {
            Rect n = Reach.place(name);
            if (n.right > tile.left && n.left < tile.right) taken.add(n);
        }
        taken.sort((x, y) -> Integer.compare(x.top, y.top));
        int most = 0, from = top;
        for (Rect n : taken) {
            most = Math.max(most, Math.min(n.top - gap, bottom) - from);
            from = Math.max(from, n.bottom + gap);
        }
        return Math.max(most, bottom - from);
    }

    /** The point of a tile that its corner holds: {x, y} of its outer corner there. */
    private static int[] held(Rect tile, String corner) {
        return new int[]{corner.endsWith("left") ? tile.left : tile.right, corner.startsWith("top") ? tile.top : tile.bottom};
    }

    /** How far a tile is from the two edges of the screen its corner is made of: {sideways, up or down}. */
    private static int[] fromEdges(Rect tile, Rect screen, String corner) {
        return new int[]{corner.endsWith("left") ? tile.left - screen.left : screen.right - tile.right,
                corner.startsWith("top") ? tile.top - screen.top : screen.bottom - tile.bottom};
    }

    /**
     * Stream health in each corner, Device status in each: sixteen pairs. Stream health is where it is without Device
     * status, to the pixel; Device status is in its own corner, as far from the screen's edges as Stream health is
     * from them, or, in Stream health's corner, right past it (below at the top, above at the bottom); the two never
     * touch, and both are whole on the screen.
     */
    @Test
    public void inEveryPairOfCornersStreamHealthStaysPutAndDeviceStatusIsBesideIt() {
        choose("on", "top-right", "off", "bottom-left");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            scenario.onActivity(a -> Reach.call(a, "setInfoVisible", false)); // the bar along the bottom lifts what is there
            for (String healthAt : StreamHealth.CORNERS) {
                choose(scenario, "on", healthAt, "off", "bottom-left");
                settle(scenario, true, false);
                int[] alone = Reach.read(scenario, a -> held(Reach.place(health(a)), healthAt));
                int[] margin = Reach.read(scenario, a -> fromEdges(Reach.place(health(a)), Reach.place((View) Reach.field(a, "root")), healthAt));
                assertTrue("Stream health isn't in its corner: " + margin[0] + ", " + margin[1], margin[0] > 0 && margin[0] == margin[1]);
                for (String deviceAt : StreamHealth.CORNERS) {
                    String pair = "Stream health " + healthAt + ", Device status " + deviceAt + ": ";
                    choose(scenario, "on", healthAt, "on", deviceAt);
                    settle(scenario, true, true);
                    scenario.onActivity(a -> {
                        Rect h = Reach.place(health(a)), d = Reach.place(device(a)), screen = Reach.place((View) Reach.field(a, "root"));
                        int gap = (int) Reach.call(a, "dp", 8f);
                        int[] now = held(h, healthAt);
                        assertEquals(pair + "Stream health moved sideways", alone[0], now[0]);
                        assertEquals(pair + "Stream health moved up or down", alone[1], now[1]);
                        assertFalse(pair + "they cover each other: " + h + " and " + d, Rect.intersects(h, d));
                        assertTrue(pair + "Device status isn't whole on the screen: " + d, screen.contains(d));
                        int[] from = fromEdges(d, screen, deviceAt);
                        assertEquals(pair + "Device status isn't at its side of the screen", margin[0], from[0]);
                        if (!deviceAt.equals(healthAt)) {
                            assertEquals(pair + "Device status isn't at its corner", margin[1], from[1]);
                        } else if (deviceAt.startsWith("top")) {
                            assertEquals(pair + "Device status isn't right below Stream health", h.bottom + gap, d.top);
                        } else {
                            assertEquals(pair + "Device status isn't right above Stream health", h.top - gap, d.bottom);
                        }
                        assertTrue(pair + "Device status is wider than half the screen: " + d.width(), d.width() <= screen.width() / 2);
                    });
                }
            }
            Reach.exitFullScreen(scenario);
        }
    }

    /**
     * The same sixteen pairs while the channel's bar is up, as after every change of channel: Stream health is where
     * it is without Device status; neither tile covers the other, the bar or the channel's badges at the top,
     * which keep to where no tile is; and Device status, whole on the screen above the bar, shows whenever the two
     * are on different sides (on one side there may be no room for it while the bar is up: then it waits unseen).
     */
    @Test
    public void withTheChannelsBarUpNothingIsCovered() throws java.io.IOException {
        choose("on", "top-right", "off", "bottom-left");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel channel = PanePlayers.channel(server, "device-status-live", "Plays on", "live.m3u8");
            channel.country = "CH"; // a line of info under its name, as a channel of the lists has
            channel.countryName = "Switzerland";
            channel.tags = "Animation / Kids";
            Reach.playFullScreen(scenario, java.util.Collections.singletonList(channel));
            assertTrue("the channel never played", Reach.waitFor(scenario, PanePlayers::playing));
            int seen = 0;
            for (String healthAt : StreamHealth.CORNERS) {
                choose(scenario, "on", healthAt, "off", "bottom-left");
                scenario.onActivity(a -> Reach.call(a, "showInfo"));
                settle(scenario, true, false);
                int alone = Reach.read(scenario, a -> {
                    assertTrue("the channel's bar isn't up", ((View) Reach.field(a, "infoBar")).isShown());
                    assertTrue("the bar is lower than a channel's: its line of info is missing", ((View) Reach.field(a, "infoMeta")).isShown());
                    return held(Reach.place(health(a)), healthAt)[0];
                });
                for (String deviceAt : StreamHealth.CORNERS) {
                    String pair = "Stream health " + healthAt + ", Device status " + deviceAt + ": ";
                    choose(scenario, "on", healthAt, "on", deviceAt);
                    scenario.onActivity(a -> Reach.call(a, "showInfo"));
                    assertTrue(pair + "never settled", Reach.waitFor(scenario, a -> health(a).isShown() && settled(health(a))
                            && device(a).getWidth() > 0 && !device(a).isLayoutRequested() && !((View) Reach.field(a, "root")).isLayoutRequested()));
                    seen += Reach.read(scenario, a -> {
                        View bar = (View) Reach.field(a, "infoBar");
                        assertTrue(pair + "the channel's bar isn't up", bar.isShown());
                        Rect h = Reach.place(health(a)), d = Reach.place(device(a)), screen = Reach.place((View) Reach.field(a, "root"));
                        // How high the bar is depends on what there is to tell: Stream health is told from the bar as it is now.
                        int margin = (int) Reach.call(a, "dp", 14f);
                        assertEquals(pair + "Stream health moved sideways", alone, held(h, healthAt)[0]);
                        if (healthAt.startsWith("top")) assertEquals(pair + "Stream health isn't at the top", screen.top + margin, h.top);
                        else assertEquals(pair + "Stream health isn't right above the bar", Reach.place(bar).top - margin, h.bottom);
                        ViewGroup badges = (ViewGroup) Reach.field(a, "infoBadges");
                        int shown = 0;
                        for (int i = 0; i < badges.getChildCount(); i++) {
                            View badge = badges.getChildAt(i);
                            if (!badge.isShown()) continue; // kept for a channel with more to tell
                            shown++;
                            assertFalse(pair + "a badge covers Stream health", Rect.intersects(h, Reach.place(badge)));
                            assertFalse(pair + "a badge covers Device status", device(a).isShown() && Rect.intersects(d, Reach.place(badge)));
                        }
                        assertTrue(pair + "the channel has no badge to keep clear of", shown > 0);
                        if (healthAt.endsWith("left") != deviceAt.endsWith("left")) assertTrue(pair + "Device status doesn't show, with a side to itself", device(a).isShown());
                        if (!device(a).isShown()) return 0;
                        assertFalse(pair + "they cover each other: " + h + " and " + d, Rect.intersects(h, d));
                        assertTrue(pair + "Device status isn't whole on the screen: " + d, screen.contains(d));
                        assertTrue(pair + "Device status is on the bar: " + d + ", the bar from " + Reach.place(bar).top, d.bottom <= Reach.place(bar).top);
                        return 1;
                    });
                }
            }
            assertTrue("Device status showed in only " + seen + " of the 16 pairs", seen >= 8);
            Reach.exitFullScreen(scenario);
        } finally {
            workers.shutdownNow();
        }
    }

    /** What the tile says: the TV itself and each reading every TV can give, on a line of its own, in this order. */
    @Test
    public void theTileTellsTheTvsOwnReadings() {
        choose("off", "top-right", "on", "bottom-left");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            settle(scenario, false, true);
            scenario.onActivity(a -> assertTrue("a TV with a long name could make it wider than half the screen: " + device(a).getMaxWidth(),
                    device(a).getMaxWidth() < ((View) Reach.field(a, "root")).getWidth() / 2));
            // The second sample has what needs a span of time: the processor's share and what came in.
            assertTrue("no share of the processor after two samples: " + Reach.read(scenario, a -> device(a).getText().toString()),
                    Reach.waitFor(scenario, a -> device(a).getText().toString().matches("(?s).*\\nCPU  \\d+% · .*"), 10_000));
            String[] lines = Reach.read(scenario, a -> device(a).getText().toString()).split("\n");
            assertTrue(lines[0], lines[0].matches("Device status  ● (Normal|Warm|Low on memory|Hot)"));
            List<String> names = new ArrayList<>();
            for (int i = 1; i < lines.length; i++) names.add(lines[i].substring(0, lines[i].indexOf("  ")));
            names.remove("Heat"); // only a TV that tells it has the line (Android 10 and up)
            assertEquals(java.util.Arrays.asList("Device", "CPU", "Memory", "Java heap", "Network", "Storage", "Display"), names);
            assertTrue(lines[1], lines[1].endsWith(Diagnostics.model() + " · " + Diagnostics.android()));
            assertTrue(lines[2], lines[2].matches("CPU  \\d+% · (Load \\d+\\.\\d · )?\\d+ cores"));
            assertTrue(lines[3], lines[3].matches("Memory  Using \\d+(\\.\\d+)? [MG]B · \\d+(\\.\\d+)? [MG]B free of \\d+(\\.\\d+)? [MG]B"));
            assertTrue(lines[4], lines[4].matches("Java heap  \\d+(\\.\\d+)? [KM]B of \\d+(\\.\\d+)? [MG]B"));
            assertTrue("a channel is playing: something comes in. " + lines[5], lines[5].matches("Network  (Wi-Fi|Ethernet|VPN)( / (Wi-Fi|Ethernet|VPN))* · \\d+(\\.\\d+)? [kM]bps down"));
            assertTrue(lines[6], lines[6].matches("Storage  \\d+(\\.\\d+)? [MG]B free"));
            assertTrue(lines[7], lines[7].matches("Display  \\d+×\\d+ · \\d+ Hz"));
            Reach.exitFullScreen(scenario);
        }
    }

    /**
     * The options and the channel pop-up cover the right side: a tile there shows across from it meanwhile, as Stream
     * health does. When that brings the two into one corner, Stream health is at the corner and Device status below it.
     */
    @Test
    public void aPopUpOnTheRightSendsBothAcrossWithoutCoveringEachOther() {
        choose("on", "top-right", "on", "top-left");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            scenario.onActivity(a -> Reach.call(a, "setInfoVisible", false));
            for (String deviceAt : new String[]{"top-left", "bottom-right", "top-right"}) {
                choose(scenario, "on", "top-right", "on", deviceAt);
                settle(scenario, true, true);
                int top = Reach.read(scenario, a -> Reach.place(health(a)).top);
                scenario.onActivity(a -> Reach.call(a, "showQuickMenu"));
                assertTrue(deviceAt + ": Stream health never went left", Reach.waitFor(scenario, a -> settled(health(a)) && settled(device(a))
                        && Reach.place(health(a)).right < ((View) Reach.field(a, "root")).getWidth() / 2));
                scenario.onActivity(a -> {
                    Rect h = Reach.place(health(a)), d = Reach.place(device(a));
                    int half = ((View) Reach.field(a, "root")).getWidth() / 2;
                    assertEquals(deviceAt + ": Stream health isn't at the top as it was", top, h.top);
                    assertTrue(deviceAt + ": Device status is under the pop-up: " + d, d.right <= half);
                    assertFalse(deviceAt + ": they cover each other: " + h + " and " + d, Rect.intersects(h, d));
                    if (deviceAt.startsWith("top")) assertEquals(deviceAt + ": Device status isn't right below Stream health", h.bottom + (int) Reach.call(a, "dp", 8f), d.top);
                    // The room it is given ends where the pop-up starts: it never goes beside its column under it.
                    View panel = ((ViewGroup) Reach.field(a, "quickMenuOverlay")).getChildAt(0);
                    assertEquals(deviceAt + ": the room for readings doesn't end at the pop-up", Reach.place(panel).left, (int) Reach.call(a, "freeWidth"));
                    Reach.call(a, "hideQuickMenu");
                    assertEquals(deviceAt + ": nor at the screen's edge without it", ((View) Reach.field(a, "root")).getWidth(), (int) Reach.call(a, "freeWidth"));
                });
                assertTrue(deviceAt + ": Stream health never went back", Reach.waitFor(scenario, a -> settled(health(a)) && settled(device(a))
                        && Reach.place(health(a)).left > ((View) Reach.field(a, "root")).getWidth() / 2));
                scenario.onActivity(a -> {
                    Rect h = Reach.place(health(a)), d = Reach.place(device(a));
                    assertEquals(deviceAt + ": Stream health isn't back at the top", top, h.top);
                    assertFalse(deviceAt + ": they cover each other afterwards: " + h + " and " + d, Rect.intersects(h, d));
                    assertEquals(deviceAt + ": Device status isn't back on its side", deviceAt.endsWith("left"), d.right < h.left);
                });
            }
            Reach.exitFullScreen(scenario);
        }
    }

    /**
     * The options end with Device status (owner, 2026-12-28: "make the device status toggle at the bottom of the
     * pop-up settings"), saying whether it shows, and Stream health is right above it (owner, later that day: "move
     * stream health to by above device status on the pop-up menu, so it should be second from the bottom"). Its own
     * rows, as Stream health's: OK on the first shows the tile at once, the second lists the corners with their
     * icons; BACK goes back to the row it was opened from.
     */
    @Test
    public void theOptionsEndWithDeviceStatusAndItsRowsShowAndPlaceIt() {
        choose("off", "top-right", "off", "bottom-left");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            scenario.onActivity(a -> {
                Reach.call(a, "showQuickMenu");
                List<String> titles = Reach.optionTitles(a);
                String last = titles.get(titles.size() - 1);
                assertEquals("the last row of " + titles, "🖥  Device status", last);
                String above = titles.get(titles.size() - 2);
                assertEquals("second from the bottom of " + titles, "📊  Stream health", above);
                assertEquals("each once", 2, titles.stream().filter(t -> t.endsWith("  Stream health") || t.endsWith("  Device status")).count());
                assertEquals("Hidden", Reach.optionText(Reach.optionRow(a, last), 1));
                assertFalse(device(a).isShown());
                Reach.optionRow(a, last).requestFocus();
                Reach.optionRow(a, last).performClick();
                assertEquals("no position while it is hidden (owner, 2026-12-29)", java.util.Collections.singletonList("Device status"), Reach.optionTitles(a));
                assertEquals("Hidden", Reach.optionText(Reach.optionRow(a, "Device status"), 1));
                Reach.optionRow(a, "Device status").performClick();
                assertEquals("Shown", Reach.optionText(Reach.optionRow(a, "Device status"), 1));
                assertEquals(java.util.Arrays.asList("Device status", "Device status position"), Reach.optionTitles(a));
                assertEquals("its own corner, not Stream health's", "◱  Bottom left", Reach.optionText(Reach.optionRow(a, "Device status position"), 1));
                assertEquals("on", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_device", ""));
                assertEquals("Stream health was not asked for", "off", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_health", "off"));
                assertTrue("the tile doesn't show at once", device(a).isShown());
                assertFalse("Stream health shows too", health(a).isShown());
                Reach.optionRow(a, "Device status position").requestFocus();
                Reach.optionRow(a, "Device status position").performClick();
                assertEquals(java.util.Arrays.asList("◰  Top left", "◳  Top right", "◱  Bottom left", "◲  Bottom right"), Reach.optionTitles(a));
                assertSame("the list starts on the corner in use", Reach.optionRow(a, "◱  Bottom left"), a.getCurrentFocus());
                Reach.optionRow(a, "◰  Top left").performClick();
                assertEquals("back in its rows, with the new corner", "◰  Top left", Reach.optionText(Reach.optionRow(a, "Device status position"), 1));
                assertEquals("top-left", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_deviceCorner", ""));
                assertEquals("Stream health's corner was left alone", "top-right", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_healthCorner", ""));
                Reach.call(a, "backFromQuickMenu");
                List<String> again = Reach.optionTitles(a);
                assertEquals("BACK goes back to the options", titles, again);
                assertSame("with the highlight on the row it was opened from", Reach.optionRow(a, last), a.getCurrentFocus());
                assertEquals("which says so now", "Shown", Reach.optionText(Reach.optionRow(a, last), 1));
                Reach.call(a, "hideQuickMenu");
            });
            settle(scenario, false, true);
            scenario.onActivity(a -> {
                Rect d = Reach.place(device(a)), screen = Reach.place((View) Reach.field(a, "root"));
                assertTrue("not at the top left: " + d, d.right < screen.centerX() && d.bottom < screen.centerY());
            });
            Reach.exitFullScreen(scenario);
            // Settings and the companion website have the same two rows, right after Stream health's.
            scenario.onActivity(a -> {
                ((SharedPreferences) Reach.field(a, "prefs")).edit().putString("set_health", "on").commit(); // its position is only there then
                Reach.call(a, "showSettings");
                List<String> texts = Reach.texts((View) Reach.field(a, "root"));
                int health = texts.indexOf("Stream health position"), status = texts.indexOf("Device status"), place = texts.indexOf("Device status position");
                assertTrue("Settings: " + texts, health >= 0 && status > health && place > status);
                assertTrue("Settings' row doesn't say its corner: " + texts, texts.contains("◰  Top left  ›"));
            });
            String site = Reach.read(scenario, a -> String.valueOf(Reach.call(Reach.field(a, "settingsModel"), "json")));
            int health = site.indexOf("\"healthCorner\""), status = site.indexOf("\"device\""), place = site.indexOf("\"deviceCorner\"");
            assertTrue("the website: " + site, health >= 0 && status > health && place > status);
            assertTrue(site, site.contains("\"Device status\"") && site.contains("\"Device status position\""));
        }
    }

    /**
     * The TV is read only while the tile shows: in full screen, with WorldTV on the screen. Back at the list, or
     * with WorldTV behind another app, nothing is left waiting to read it again.
     */
    @Test
    public void theTvIsReadOnlyWhileTheTileShows() {
        choose("off", "top-right", "on", "bottom-left");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertFalse("read at the list of channels", Reach.read(scenario, a -> Reach.waitsToRun(a, "deviceTick") || device(a).isShown()));
            Reach.playFullScreen(scenario, 1);
            settle(scenario, false, true);
            assertTrue("not read in full screen", Reach.read(scenario, a -> Reach.waitsToRun(a, "deviceTick")));
            String first = Reach.read(scenario, a -> device(a).getText().toString());
            assertTrue("the readings never changed: " + first, Reach.waitFor(scenario, a -> !device(a).getText().toString().equals(first), 15_000));

            scenario.moveToState(Lifecycle.State.CREATED); // another app in front
            assertFalse("read behind another app", Reach.read(scenario, a -> Reach.waitsToRun(a, "deviceTick") || device(a).getVisibility() == View.VISIBLE));
            scenario.moveToState(Lifecycle.State.RESUMED);
            settle(scenario, false, true);
            assertTrue("not read again once back", Reach.read(scenario, a -> Reach.waitsToRun(a, "deviceTick")));

            choose(scenario, "off", "top-right", "off", "bottom-left"); // turned off in Settings or on the website
            assertFalse("read after it was hidden", Reach.read(scenario, a -> Reach.waitsToRun(a, "deviceTick") || device(a).isShown()));
            choose(scenario, "off", "top-right", "on", "bottom-left");
            settle(scenario, false, true);

            Reach.exitFullScreen(scenario);
            assertTrue("still read at the list of channels", Reach.waitFor(scenario, a -> !Reach.waitsToRun(a, "deviceTick") && !device(a).isShown()));
        }
    }

    /**
     * In multi-view there is one Device status, for the screen (not one a stream), and Stream health keeps its size
     * and place. With both at the top left, where the streams' names are, Stream health steps below the name it
     * would cover and Device status below Stream health: neither covers a name or the other.
     */
    @Test
    public void multiViewHasOneForTheScreenAndStreamHealthKeepsItsSizeAndPlace() {
        choose("on", "top-left", "off", "top-left");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit(); // the names stay up long enough to be looked at
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", two, 1));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> Reach.call(a, "showSplitBar")); // the streams' names show
            settle(scenario, true, false);
            Rect alone = Reach.read(scenario, a -> Reach.place(health(a)));

            choose(scenario, "on", "top-left", "on", "top-left");
            scenario.onActivity(a -> Reach.call(a, "showSplitBar"));
            settle(scenario, true, true);
            scenario.onActivity(a -> {
                View root = (View) Reach.field(a, "root");
                List<TextView> tiles = Reach.shownStarting(root, "Device status ");
                assertEquals("one Device status on screen, not one a stream", 1, tiles.size());
                assertSame("it belongs to the screen, not to a stream", root, tiles.get(0).getParent());
                Rect h = Reach.place(health(a)), d = Reach.place(device(a));
                assertEquals("Stream health moved or changed size", alone, h);
                assertEquals("Device status isn't right below Stream health", h.bottom + (int) Reach.call(a, "dp", 8f), d.top);
                assertEquals("nor in line with it", h.left, d.left);
                assertTrue("Device status isn't whole on the screen: " + d, Reach.place(root).contains(d));
                for (View name : names(a, 2)) {
                    assertFalse("Stream health covers a stream's name", Rect.intersects(h, Reach.place(name)));
                    assertFalse("Device status covers a stream's name", Rect.intersects(d, Reach.place(name)));
                }
            });

            // Both at the bottom left, where a stream below has its name: Device status, above Stream health, steps over it.
            choose(scenario, "on", "bottom-left", "off", "bottom-left");
            scenario.onActivity(a -> {
                Reach.call(Reach.field(a, "multiLayout"), "choose", MultiLayout.VERTICAL, 2, Reach.field(a, "splitActive"));
                Reach.call(a, "layoutPlayer");
                Reach.call(a, "showSplitBar");
            });
            settle(scenario, true, false);
            Rect low = Reach.read(scenario, a -> Reach.place(health(a)));
            choose(scenario, "on", "bottom-left", "on", "bottom-left");
            scenario.onActivity(a -> Reach.call(a, "showSplitBar"));
            settle(scenario, true, true);
            scenario.onActivity(a -> {
                Rect h = Reach.place(health(a)), d = Reach.place(device(a)), bar = Reach.place((View) Reach.field(a, "splitBar"));
                assertEquals("Stream health moved or changed size at the bottom", low, h);
                assertTrue("Stream health isn't above the bar along the bottom", h.bottom <= bar.top);
                assertTrue("Device status isn't above Stream health: " + d + ", " + h, d.bottom <= h.top - (int) Reach.call(a, "dp", 8f));
                assertTrue("Device status isn't whole on the screen: " + d, Reach.place((View) Reach.field(a, "root")).contains(d));
                int covered = 0;
                for (View name : names(a, 2)) {
                    assertFalse("Device status covers a stream's name: " + d + " over " + Reach.place(name), Rect.intersects(d, Reach.place(name)));
                    if (Reach.place(name).top > d.bottom && Reach.place(name).bottom < h.top) covered++;
                }
                assertEquals("the stream below has its name between the two, where Device status would have been", 1, covered);
            });
            scenario.onActivity(a -> Reach.call(a, "exitSplitScreen", true));
            Reach.exitFullScreen(scenario);
        }
    }
}
