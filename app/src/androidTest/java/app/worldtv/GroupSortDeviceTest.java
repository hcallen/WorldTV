package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * GitHub issue 3 and the owner (2026-12-18), on the screen: a group's Sort pill lists it in the order chosen for
 * that group alone; in its own order Hold OK moves a row; a time watched is one that played for ten seconds; and a
 * group of more than four channels has no Open in multi-view.
 */
@RunWith(AndroidJUnit4.class)
public class GroupSortDeviceTest {
    private static final String ONE = "Sort test one", TWO = "Sort test two";
    private Runnable putBack;

    @Before
    public void keep() {
        Reach.startOnTheMenu();
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups"), open = Reach.keep(Reach.prefs("worldtv_state"), "group");
        Runnable plays = Reach.keepPlays();
        putBack = () -> {
            groups.run();
            open.run();
            plays.run();
        };
        Reach.prefs("worldtv").edit().putString("groups", "[]").commit(); // others would come before these in Hold OK's choices
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Makes the groups with these channels, in this order, and opens the first on the Groups page. */
    private static void openGroups(MainActivity a, List<Channel> channels, String... names) {
        ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
        for (String name : names) {
            groups.add(name, false);
            for (Channel c : channels) groups.toggle(name, c, -1);
        }
        for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
        Reach.call(a, "chooseGroup", names[0], false);
    }

    private static TextView chip(MainActivity a, boolean pop, String tag) {
        LinearLayout row = (LinearLayout) Reach.call(a, "filterRow", pop);
        for (int i = 0; i < row.getChildCount(); i++) if (tag.equals(row.getChildAt(i).getTag())) return (TextView) row.getChildAt(i);
        return null;
    }

    /** Watches c this many times more, for this long each time, as a pane playing it would note it. */
    private static void watch(Stats stats, Channel c, int times, long msEach) {
        PlayCounter pane = new PlayCounter();
        long at = 1_000_000;
        for (int i = 0; i < times; i++) {
            pane.chosen();
            pane.record(stats, at += 1000, c, null, null, false);
            pane.record(stats, at += msEach, null, null, null, false);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> choices(MainActivity a) {
        List<String> out = new ArrayList<>();
        for (String[] item : (List<String[]>) Reach.field(a, "listPickerItems")) out.add(item[0]);
        return out;
    }

    private static String keys(MainActivity a) {
        return Reach.words(a, "hintsView");
    }

    /** Whether the keys on screen have this line, as the keys are written there. */
    private static boolean keysSay(MainActivity a, String line) {
        return keys(a).contains(KeyHints.row(I18n.t(line)).toString().replace("\u2060", "").replaceAll("[\\p{Zs}\\n]+", " "));
    }

    @Test
    public void aGroupIsListedInTheOrderChosenForItAlone() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> five = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 5));
            List<Channel> aToZ = five.subList(0, 3), added = new ArrayList<>(aToZ);
            Collections.reverse(added); // the catalog is A to Z: added the other way round
            scenario.onActivity(a -> {
                openGroups(a, added, ONE, TWO);
                assertEquals("its own order: as they were added", Waits.names(added), Waits.names(Reach.shown(a)));
                TextView sort = chip(a, false, "sort");
                assertNotNull("no Sort pill", sort);
                assertFalse("lit, with nothing chosen", sort.isSelected());
                // The page's title has how many right after it; its row says the group (owner, 2026-12-29).
                assertTrue(chip(a, false, "group").getText().toString(), chip(a, false, "group").getText().toString().contains(ONE));
                assertEquals("3", ((TextView) Reach.field(a, "middleCount")).getText().toString().replaceAll("^\\d+ of ", ""));
                assertFalse("a group in its own order jumps by letter", (boolean) Reach.call(a, "jumpsByLetter", Reach.channelList(a)));
                sort.performClick();
                assertEquals(GroupSort.ALL, choices(a));
                Reach.choose(a, GroupSort.A_TO_Z);
            });
            scenario.onActivity(a -> {
                assertEquals(Waits.names(aToZ), Waits.names(Reach.shown(a)));
                TextView sort = chip(a, false, "sort");
                assertTrue("the pill isn't lit", sort.isSelected());
                assertTrue(sort.getContentDescription().toString(), sort.getContentDescription().toString().contains(I18n.t("A to Z")));
                assertEquals("the highlight left the pill", sort, a.getCurrentFocus());
                assertTrue("from A to Z, it jumps by letter", (boolean) Reach.call(a, "jumpsByLetter", Reach.channelList(a)));
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
            });
            assertTrue("the list's keys", Reach.waitFor(scenario, a -> keysSay(a, "Hold ◀  ·  jump to group menu")));
            scenario.onActivity(a -> {
                // Saved for this group; the other one is as it was.
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                assertEquals(GroupSort.A_TO_Z, groups.sort(ONE, false));
                assertEquals(GroupSort.OWN, groups.sort(TWO, false));
                Reach.call(a, "chooseGroup", TWO, false);
                assertEquals(Waits.names(added), Waits.names(Reach.shown(a)));
                assertFalse(chip(a, false, "sort").isSelected());

                // By what was watched, whatever was watched before: the last one most often, then the middle
                // one, which is watched longest, and the first one least of both.
                Stats stats = (Stats) Reach.field(a, "stats");
                Channel first = aToZ.get(0), middle = aToZ.get(1), last = aToZ.get(2);
                int middleTimes = Math.max(1, stats.timesWatched(first) + 1 - stats.timesWatched(middle));
                int lastTimes = Math.max(1, stats.timesWatched(middle) + middleTimes + 1 - stats.timesWatched(last));
                watch(stats, last, lastTimes, stats.timeWatched(first) / lastTimes + 2 * Stats.MINUTE);
                watch(stats, middle, middleTimes, stats.timeWatched(last) / middleTimes + 2 * Stats.MINUTE);
                chip(a, false, "sort").performClick();
                Reach.choose(a, GroupSort.OFTEN);
                assertEquals(Waits.names(Arrays.asList(aToZ.get(2), aToZ.get(1), aToZ.get(0))), Waits.names(Reach.shown(a)));
                assertFalse("by times watched, it doesn't jump by letter", (boolean) Reach.call(a, "jumpsByLetter", Reach.channelList(a)));
                chip(a, false, "sort").performClick();
                Reach.choose(a, GroupSort.LONGEST);
                assertEquals(Waits.names(Arrays.asList(aToZ.get(1), aToZ.get(2), aToZ.get(0))), Waits.names(Reach.shown(a)));
                assertEquals("the first group kept its own", GroupSort.A_TO_Z, groups.sort(ONE, false));
            });
            // The pop-up lists each group in the same order, and has the same pill.
            Reach.playFullScreen(scenario, five.subList(3, 5));
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(a, "selectSplitPickerTab", 1); // Groups
                    Reach.call(a, "chooseGroup", ONE, true);
                    List<?> listed = (List<?>) Reach.field(a, "splitPickerChannels");
                    assertEquals(Waits.names(aToZ), Waits.names(listed));
                    assertTrue((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "splitPickerList")));
                    assertNotNull("no Sort pill in the pop-up", chip(a, true, "sort"));
                    assertTrue(chip(a, true, "sort").isSelected());
                    Reach.call(a, "chooseGroup", TWO, true);
                    assertEquals(Waits.names(Arrays.asList(aToZ.get(1), aToZ.get(2), aToZ.get(0))), Waits.names((List<?>) Reach.field(a, "splitPickerChannels")));
                    assertFalse((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "splitPickerList")));
                });
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "splitPickerShowing")) Reach.call(a, "hideSplitPicker");
                });
                Reach.exitFullScreen(scenario);
            }
        }
    }

    /**
     * A stream that stops being new (Mark as new for), in TV or Radio, while a row is being moved: it stays being
     * moved, the group as it was (Codex, 2026-12-20: the lists used to be made again, which put the row back).
     */
    @Test
    public void whatStopsBeingNewLeavesARowBeingMoved() {
        Runnable added = Reach.keep(Reach.prefs("worldtv_state"), "addedOnly");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            scenario.onActivity(a -> {
                Reach.call(a, "setAddedOnly", true); // Recently added is on, where it is (not in groups)
                openGroups(a, three, ONE);
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
                Reach.call(a, "longPressRow", 0);
                Reach.choose(a, "move");
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            scenario.onActivity(a -> {
                assertEquals(1, (int) Reach.field(a, "movingRow"));
                Reach.call(a, "newMarksMoved", true, true);
                assertEquals("still being moved", 1, (int) Reach.field(a, "movingRow"));
                assertTrue(rowName(a, 1), rowName(a, 1).startsWith(MainActivity.MOVE_ICON));
                assertEquals(Arrays.asList(three.get(1).name, three.get(0).name, three.get(2).name), Waits.names(Reach.shown(a)));
            });
            Reach.press(KeyEvent.KEYCODE_BACK);
        } finally {
            added.run();
        }
    }

    @Test
    public void holdOkMovesARowInAGroupThatIsInItsOwnOrder() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            String a0 = three.get(0).name, a1 = three.get(1).name, a2 = three.get(2).name;
            scenario.onActivity(a -> {
                openGroups(a, three, ONE);
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
                Reach.call(a, "play", Reach.shown(a), 0, false); // in the preview: its row is the one shaded
            });
            assertTrue("the keys don't say what Hold OK does", Reach.waitFor(scenario,
                    a -> keysSay(a, "Hold OK  ·  add or remove from group")));
            // With the remote: OK held opens its groups, starting on the open one, with Move under them (owner, 2026-12-29). The row is then
            // being moved, and stays so when OK is let go.
            holdOk();
            List<String> offered = Reach.read(scenario, a -> choices(a));
            assertEquals("Move last, after New group: " + offered, offered.size() - 2, offered.indexOf("new"));
            assertEquals(offered.size() - 1, offered.indexOf("move"));
            assertEquals("it starts on the open group", ONE, Reach.read(scenario, a -> ((List<String[]>) Reach.field(a, "listPickerItems"))
                    .get(((android.widget.ListView) Reach.field(a, "listPickerList")).getSelectedItemPosition())[2]));
            for (int i = 0; i < offered.size(); i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN); // stops at the last
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            scenario.onActivity(a -> {
                assertFalse("the choices are still open", (boolean) Reach.call(a, "listPickerShowing"));
                assertEquals(0, (int) Reach.field(a, "movingRow"));
                assertEquals("the row that plays isn't marked", 0, Reach.channelList(a).getCheckedItemPosition());
                assertTrue("the row doesn't show it is being moved", rowName(a, 0).startsWith(MainActivity.MOVE_ICON));
                assertTrue(keys(a), keysSay(a, "▲ ▼  ·  move channel") && keysSay(a, "BACK  ·  cancel move"));
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            scenario.onActivity(a -> {
                assertEquals(Arrays.asList(a1, a0, a2), Waits.names(Reach.shown(a)));
                assertEquals("the highlight didn't go with the row", 1, Reach.channelList(a).getSelectedItemPosition());
                assertTrue(rowName(a, 1), rowName(a, 1).startsWith(MainActivity.MOVE_ICON) && rowName(a, 1).endsWith(a0));
                assertEquals("the row it passed", a1, rowName(a, 0));
                assertEquals("the shade of the row that plays stayed behind", 1, Reach.channelList(a).getCheckedItemPosition());
                // Not the group's order yet: only once it is left there.
                assertEquals(Arrays.asList(a0, a1, a2), Waits.names(((ChannelGroups) Reach.field(a, "channelGroups")).list(ONE, false)));
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN); // the end of the list: it stays
            scenario.onActivity(a -> {
                assertEquals(Arrays.asList(a1, a2, a0), Waits.names(Reach.shown(a)));
                assertEquals(2, Reach.channelList(a).getSelectedItemPosition());
                assertTrue("the highlight left the list", Reach.channelList(a).hasFocus());
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            scenario.onActivity(a -> {
                assertEquals("still moving", -1, (int) Reach.field(a, "movingRow"));
                assertFalse("the row still shows it is being moved", rowName(a, 2).startsWith(MainActivity.MOVE_ICON));
                assertTrue(rowName(a, 2), rowName(a, 2).endsWith(a0)); // with the mark of what plays
                assertEquals(Arrays.asList(a1, a2, a0), Waits.names(new ChannelGroups(Reach.prefs("worldtv"), "Favorites").list(ONE, false)));
                assertFalse(keys(a), keysSay(a, "▲ ▼  ·  move channel"));
                assertFalse("leaving the row there played it", (boolean) Reach.field(a, "fullscreen"));
                // What plays from the group changes channel through its new order from here on.
                Object pane = Reach.call(a, "active");
                assertSame("channel up and down still go through the old order", Reach.shown(a), Reach.field(pane, "playlist"));
                assertEquals(2, (int) Reach.field(pane, "playIndex"));
                assertEquals(2, Reach.channelList(a).getCheckedItemPosition());

                // Moved again, and put back with BACK.
                Reach.call(a, "longPressRow", 2);
                Reach.choose(a, "move");
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            scenario.onActivity(a -> assertEquals(Arrays.asList(a1, a0, a2), Waits.names(Reach.shown(a))));
            Reach.press(KeyEvent.KEYCODE_BACK);
            scenario.onActivity(a -> {
                assertEquals(-1, (int) Reach.field(a, "movingRow"));
                assertEquals(Arrays.asList(a1, a2, a0), Waits.names(Reach.shown(a)));
                assertEquals("the highlight isn't on the row that was put back", 2, Reach.channelList(a).getSelectedItemPosition());
                assertEquals("the shade isn't back on the row that plays", 2, Reach.channelList(a).getCheckedItemPosition());
                assertTrue("BACK left the list", Reach.channelList(a).hasFocus());
                assertEquals(Arrays.asList(a1, a2, a0), Waits.names(((ChannelGroups) Reach.field(a, "channelGroups")).list(ONE, false)));

                // From A to Z there is no place to move a row to: Move isn't offered.
                ((ChannelGroups) Reach.field(a, "channelGroups")).setSort(ONE, false, GroupSort.A_TO_Z);
                Reach.call(a, "groupsChanged");
                Reach.call(a, "longPressRow", 0);
                assertFalse(choices(a).contains("move"));
                Reach.call(a, "hideListPicker");
            });
        }
    }

    /** Random in a group plays something from that group, on the page and in the pop-up, in TV and in Radio. */
    @Test
    public void randomInAGroupPlaysSomethingFromThatGroup() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            try {
                scenario.onActivity(a -> {
                    openGroups(a, three, ONE);
                    TextView random = chip(a, false, "random");
                    assertNotNull("no Random in the group's row", random);
                    random.requestFocus();
                });
                assertTrue("the keys never came: " + Reach.read(scenario, GroupSortDeviceTest::keys), Reach.waitFor(scenario, a -> keysSay(a, "▼  go to channels")));
                scenario.onActivity(a -> {
                    chip(a, false, "random").performClick();
                    assertTrue("Random didn't open full screen", (boolean) Reach.field(a, "fullscreen"));
                    Channel playing = (Channel) Reach.field(Reach.call(a, "active"), "channel");
                    assertTrue(playing == null ? "nothing" : playing.name, playing != null && Waits.names(three).contains(playing.name));
                    assertEquals("it picks from the group", Waits.names(three), Waits.names((List<?>) Reach.field(Reach.call(a, "active"), "randomPool")));
                    // The pop-up's Groups tab has it too, and picks from the group there (less what is playing).
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(a, "selectSplitPickerTab", 1);
                    Reach.call(a, "chooseGroup", ONE, true);
                    LinearLayout row = (LinearLayout) Reach.call(a, "filterRow", true);
                    assertEquals("random", row.getChildAt(row.getChildCount() - 1).getTag());
                    List<String> listed = Waits.names((List<?>) Reach.field(a, "splitPickerChannels"));
                    assertTrue(listed.toString(), listed.size() > 1 && Waits.names(three).containsAll(listed));
                    row.getChildAt(row.getChildCount() - 1).performClick();
                    assertFalse("the pop-up stayed", (boolean) Reach.call(a, "splitPickerShowing"));
                    assertEquals(listed, Waits.names((List<?>) Reach.field(Reach.call(a, "active"), "randomPool")));
                });
                Reach.exitFullScreen(scenario);
                // Radio: two stations that aren't in any directory, so nothing but the group can be where they came from.
                scenario.onActivity(a -> {
                    Reach.call(a, "switchMode", true);
                    ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                    groups.add(TWO, true);
                    List<Channel> stations = new ArrayList<>();
                    for (String name : new String[]{"Sort test FM", "Sort test AM"}) {
                        Channel s = new Channel(true, "sort-test-" + name, name);
                        s.sources.add(new Channel.Source("http://127.0.0.1:9/" + s.key() + ".mp3", null, null, null, null, false));
                        groups.toggle(TWO, s, -1);
                        stations.add(s);
                    }
                    for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
                    Reach.call(a, "chooseGroup", TWO, false);
                    chip(a, false, "random").requestFocus();
                    assertTrue(keys(a), keysSay(a, "▼  go to stations")); // owner, 2026-12-30: "back to channels or stations"
                    chip(a, false, "random").performClick();
                    assertEquals("Radio's Random didn't pick from the group", Waits.names(stations),
                            Waits.names((List<?>) Reach.field(Reach.call(a, "active"), "randomPool")));
                });
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "splitPickerShowing")) Reach.call(a, "hideSplitPicker");
                    if ((boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                    if ((boolean) Reach.field(a, "radioMode")) Reach.call(a, "switchMode", false);
                });
            }
        }
    }

    /**
     * The keys beside a group say how it is managed (owner, 2026-12-18): from a row, ▲ leads to choosing, sorting
     * and editing it; on its icons ◀ ▶ lead to the rest and ▼ back to the list (nothing was searched: no "results");
     * Open in multi-view opens, it has nothing to choose from; and Hold OK's first choice says where a row moves.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void theKeysSayHowAGroupIsManaged() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            scenario.onActivity(a -> {
                openGroups(a, three, ONE);
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
            });
            assertTrue(Reach.read(scenario, GroupSortDeviceTest::keys), Reach.waitFor(scenario,
                    a -> keysSay(a, "Hold ◀  ·  jump to group menu") && keysSay(a, "Hold OK  ·  add or remove from group")));
            for (String tag : new String[]{"group", "sort", "edit", "multi", "random"}) {
                scenario.onActivity(a -> chip(a, false, tag).requestFocus());
                assertTrue(tag + ": " + Reach.read(scenario, GroupSortDeviceTest::keys), Reach.waitFor(scenario, a -> keysSay(a, "▼  go to channels") && !keysSay(a, "Hold OK  ·  add or remove from group")));
            }
            scenario.onActivity(a -> {
                Reach.call(a, "longPressRow", 0);
                List<String[]> items = (List<String[]>) Reach.field(a, "listPickerItems");
                assertEquals(MainActivity.MOVE_ICON + "  " + I18n.t("Move up or down"), items.get(items.size() - 1)[1]);
                Reach.call(a, "hideListPicker");
            });
            // The pop-up's Groups tab says the same on its icons.
            Reach.playFullScreen(scenario, 1);
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(a, "selectSplitPickerTab", 1);
                    Reach.call(a, "chooseGroup", ONE, true);
                    chip(a, true, "sort").requestFocus();
                });
                assertTrue(Reach.read(scenario, a -> popKeys(a)), Reach.waitFor(scenario, a -> popKeys(a).replace('\u00A0', ' ').equals("▼  Go to channels")));
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "splitPickerShowing")) Reach.call(a, "hideSplitPicker");
                });
                Reach.exitFullScreen(scenario);
            }
        }
    }

    private static String popKeys(MainActivity a) {
        return ((TextView) Reach.field(a, "splitPickerKeys")).getText().toString();
    }

    /** OK held down on the remote, as long as it takes to count as held, then let go. */
    private static void holdOk() {
        Reach.hold(KeyEvent.KEYCODE_DPAD_CENTER);
    }

    /**
     * A group listed by what was watched comes back in another order when it is listed anew: the highlight stays
     * on its channel, not on its row. And a channel of the open group that goes into another group changes
     * nothing in this one's list: it isn't filled again.
     */
    @Test
    public void aGroupListedAnewKeepsTheHighlightOnItsChannel() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            scenario.onActivity(a -> {
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                Stats stats = (Stats) Reach.field(a, "stats");
                openGroups(a, three, ONE, TWO);
                groups.setSort(ONE, false, GroupSort.LONGEST);
                Reach.call(a, "groupsChanged");
                ListView list = Reach.channelList(a);
                list.requestFocus();
                Channel last = Reach.shown(a).get(2);
                list.setSelection(2);
                int[] filled = {0};
                android.database.DataSetObserver watch = new android.database.DataSetObserver() {
                    @Override public void onChanged() {
                        filled[0]++;
                    }
                };
                list.getAdapter().registerDataSetObserver(watch);
                try {
                    // Taken out of the other group: this one lists what it did.
                    groups.toggle(TWO, last, -1);
                    Reach.call(a, "groupsChanged", last.key());
                    assertEquals("the list was filled again though nothing in it changed", 0, filled[0]);
                    assertEquals(2, list.getSelectedItemPosition());
                    // Now watched longer than the others: it is first when the group is listed anew.
                    long most = 0;
                    for (Channel c : three) most = Math.max(most, stats.timeWatched(c));
                    watch(stats, last, 1, most + 10 * Stats.MINUTE);
                    groups.toggle(TWO, last, -1);
                    Reach.call(a, "groupsChanged", last.key());
                    assertTrue("the group wasn't listed anew", filled[0] > 0);
                    assertSame("it isn't first", last, Reach.shown(a).get(0));
                    assertEquals("the highlight stayed on the row, not on its channel", 0, list.getSelectedItemPosition());
                } finally {
                    list.getAdapter().unregisterDataSetObserver(watch);
                }
            });
        }
    }

    /**
     * Owner (2026-12-18): a channel watched again never went up in its group, listed by what is watched most
     * often: the list was only put in order again when the group was opened anew. It is on the way back from full
     * screen and when the menu opens, as Recent is, and never under the highlight.
     */
    @Test
    public void aGroupListedByWatchingIsPutInOrderAgainWhenTheMenuOpensAndAfterFullScreen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            Channel[] was = new Channel[3];
            scenario.onActivity(a -> {
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                Stats stats = (Stats) Reach.field(a, "stats");
                openGroups(a, three, ONE);
                groups.setSort(ONE, false, GroupSort.OFTEN);
                Reach.call(a, "groupsChanged");
                ListView list = Reach.channelList(a);
                list.requestFocus();
                list.setSelection(0);
                for (int i = 0; i < 3; i++) was[i] = Reach.shown(a).get(i);

                // The last one is watched more often than any, the highlight on the first.
                int most = 0;
                for (Channel c : three) most = Math.max(most, stats.timesWatched(c));
                watch(stats, was[2], most + 1, 2 * Stats.MINUTE);
                Reach.call(a, "recordPlayTime"); // the half-minute note of what plays, which is all that happens meanwhile
                assertTrue(list.hasFocus());
                assertEquals("the list was put in order under the highlight", Arrays.asList(was), Reach.shown(a));

                // ◀ to the menu: the list is in order again, the highlight still on its channel.
                Reach.call(a, "openMenu");
                assertEquals("the group wasn't put in order again when the menu opened", Arrays.asList(was[2], was[0], was[1]), Reach.shown(a));
                assertEquals("the highlight stayed on the row, not on its channel", 1, list.getSelectedItemPosition());
            });
            // Full screen, where the middle one is watched most of all; then back to the list.
            Reach.playFullScreen(scenario, Collections.singletonList(was[1]));
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                watch(stats, was[1], stats.timesWatched(was[2]) + 1, 2 * Stats.MINUTE);
                assertEquals("put in order behind full screen", Arrays.asList(was[2], was[0], was[1]), Reach.shown(a));
            });
            Reach.exitFullScreen(scenario);
            scenario.onActivity(a -> assertEquals("the group wasn't put in order again on the way back from full screen",
                    Arrays.asList(was[1], was[2], was[0]), Reach.shown(a)));
        }
    }

    /**
     * Two streams of one channel are two entries, to put in order and to watch side by side (owner, 2026-12-19), but one
     * channel: Random has nothing to pick from. And with a single entry the keys don't mention sorting.
     */
    @Test
    public void aGroupOfOneChannelsStreamsHasNoRandom() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel several = Reach.read(scenario, a -> Reach.channels(a, c -> c.sources.size() > 1 && Reach.unblocked(c), 1)).get(0);
            scenario.onActivity(a -> {
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                groups.add(ONE, false);
                groups.toggle(ONE, several, 0);
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
                Reach.call(a, "chooseGroup", ONE, false);
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
            });
            assertTrue(Reach.read(scenario, GroupSortDeviceTest::keys), Reach.waitFor(scenario,
                    a -> keysSay(a, "Hold ◀  ·  jump to group menu")));
            scenario.onActivity(a -> {
                ((ChannelGroups) Reach.field(a, "channelGroups")).toggle(ONE, several, 1);
                Reach.call(a, "groupsChanged");
                assertEquals(2, Reach.shown(a).size());
                LinearLayout row = (LinearLayout) Reach.call(a, "filterRow", false);
                List<Object> tags = new ArrayList<>();
                for (int i = 0; i < row.getChildCount(); i++) tags.add(row.getChildAt(i).getTag());
                assertEquals(Arrays.asList("group", "sort", "edit", "multi"), tags);
            });
            assertTrue(Reach.read(scenario, GroupSortDeviceTest::keys), Reach.waitFor(scenario,
                    a -> keysSay(a, "Hold ◀  ·  jump to group menu")));
        }
    }

    /** Switch stream is choosing: what plays from then on is another time watched. */
    @Test
    public void aStreamSwitchedToByHandIsWatchedAnotherTime() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> several = Reach.read(scenario, a -> Reach.channels(a, c -> c.sources.size() > 1 && Reach.unblocked(c), 1));
            Reach.playFullScreen(scenario, several);
            try {
                scenario.onActivity(a -> {
                    Object pane = Reach.call(a, "active"), counter = Reach.field(pane, "playTime");
                    Reach.set(counter, "viewed", true); // as after five minutes of it
                    Reach.set(counter, "visitMs", 5 * Stats.MINUTE);
                    Reach.call(a, "selectStreamSource", (int) Reach.field(pane, "sourceIndex") == 0 ? 1 : 0);
                    assertFalse("the stream chosen goes on as the same time watched", (boolean) Reach.field(counter, "viewed"));
                    assertEquals(0L, (long) Reach.field(counter, "visitMs"));
                });
            } finally {
                Reach.exitFullScreen(scenario);
            }
        }
    }

    private static String rowName(MainActivity a, int row) {
        ListView list = Reach.channelList(a);
        View v = list.getChildAt(row - list.getFirstVisiblePosition());
        assertNotNull("row " + row + " isn't on screen", v);
        return ((TextView) Reach.field(v.getTag(), "name")).getText().toString();
    }

    /** Open in multi-view is there for two to four channels: not for one stream, and not for more than fit. */
    @Test
    public void onlyAGroupOfTwoToFourChannelsHasAMultiViewButton() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> five = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 5));
            scenario.onActivity(a -> {
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                openGroups(a, five.subList(0, 1), ONE);
                assertNull("one stream is no multi-view", chip(a, false, "multi"));
                assertNull("and there is nothing to put in order", chip(a, false, "sort"));
                assertNull("or to pick at random", chip(a, false, "random"));
                TextView pill = null;
                for (int n = 2; n <= 4; n++) {
                    groups.toggle(ONE, five.get(n - 1), -1);
                    Reach.call(a, "groupsChanged");
                    assertNotNull(n + " channels fit the four panes", chip(a, false, "multi"));
                    // One more channel that changes nothing in the row: its icons aren't made again.
                    if (pill != null) assertSame("the row was made again for a channel that changes nothing in it", pill, chip(a, false, "group"));
                    pill = chip(a, false, "group");
                }
                // Sort comes right after the group's own pill, then Edit and Open in multi-view; Random is at the very end.
                LinearLayout row = (LinearLayout) Reach.call(a, "filterRow", false);
                List<Object> tags = new ArrayList<>();
                for (int i = 0; i < row.getChildCount(); i++) tags.add(row.getChildAt(i).getTag());
                assertEquals(Arrays.asList("group", "sort", "edit", "multi", "random"), tags);
                groups.toggle(ONE, five.get(4), -1);
                Reach.call(a, "groupsChanged");
                assertNull("five don't fit", chip(a, false, "multi"));
                tags.clear();
                for (int i = 0; i < row.getChildCount(); i++) tags.add(row.getChildAt(i).getTag());
                assertEquals(Arrays.asList("group", "sort", "edit", "random"), tags);
            });
        }
    }

    /**
     * Starts that never play aren't times watched; a channel that plays for ten seconds is, once (owner,
     * 2026-12-18: a minute was too long, going to and fro between two channels never counted).
     */
    @Test
    @SuppressWarnings("unchecked")
    public void onlyWhatPlayedForTenSecondsCountsAsWatched() throws java.io.IOException {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel dead = new Channel(false, "sort-test-dead", "Sort test dead");
            dead.sources.add(new Channel.Source("http://127.0.0.1:9/nothing.m3u8", null, null, null, null, false));
            try {
                for (int i = 0; i < 3; i++) {
                    scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(dead), 0, true));
                    android.os.SystemClock.sleep(1500);
                }
                scenario.onActivity(a -> {
                    Stats stats = (Stats) Reach.field(a, "stats");
                    Stats.Entry e = ((Map<String, Stats.Entry>) Reach.field(stats, "entries")).get(dead.key());
                    assertNotNull(e);
                    assertEquals("three starts", 3, e.tries);
                    assertEquals("and none of them a time watched", 0, stats.timesWatched(dead));
                });
                List<Channel> one = Reach.playFullScreen(scenario, Collections.singletonList(PanePlayers.channel(server, "sort-test-live", "Plays on", "live.m3u8")));
                int before = Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).timesWatched(one.get(0)));
                assertTrue(one.get(0).name + " never played", Reach.waitFor(scenario, a -> {
                    Object player = Reach.field(Reach.call(a, "active"), "player");
                    return player != null && ((androidx.media3.common.Player) player).isPlaying();
                }, 40_000));
                android.os.SystemClock.sleep(4_000);
                scenario.onActivity(a -> Reach.call(a, "recordPlayTime")); // what it played so far is noted: under ten seconds
                assertEquals("counted before it had played for ten seconds", before,
                        (int) Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).timesWatched(one.get(0))));
                android.os.SystemClock.sleep(9_000);
                // Left for another channel, as when going to and fro: what it played is noted then.
                scenario.onActivity(a -> Reach.call(a, "recordPlayTime"));
                assertTrue("not counted after more than ten seconds of playing", Reach.waitFor(scenario, a -> {
                    Reach.call(a, "recordPlayTime"); // a stream that stopped to load meanwhile needs a little longer
                    return ((Stats) Reach.field(a, "stats")).timesWatched(one.get(0)) == before + 1;
                }, 30_000));
                android.os.SystemClock.sleep(35_000); // the next half-minute note
                assertEquals("counted again as it played on", before + 1,
                        (int) Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).timesWatched(one.get(0))));
            } finally {
                Reach.exitFullScreen(scenario);
            }
        } finally {
            workers.shutdownNow();
        }
    }

    /** A 12-second clip that ends, in place of a channel that is off the air, is given up as not working: no time watched (owner, 2026-12-28). */
    @Test
    public void aClipInPlaceOfAChannelIsNoTimeWatched() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serve("hls/scan", workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel clip = PanePlayers.channel(server, "sort-test-clip", "Off the air", "progressive.m3u8");
            long before = Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).total(false)); // the time tuned in
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(clip), 0, true));
            assertTrue("never given up", Reach.waitFor(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 40_000));
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                assertTrue("it has to have played for ten seconds: " + (stats.total(false) - before), stats.total(false) - before >= Stats.WATCHED);
                assertEquals("a failed stream counted as watched", 0, stats.timesWatched(clip));
                assertEquals("nor for how long", 0, stats.timeWatched(clip));
            });
            // Watched for 40 seconds, then paused; the stream is gone when it is to play on.
            Channel gone = new Channel(false, "sort-test-gone", "Gone after a pause");
            gone.sources.add(new Channel.Source("http://127.0.0.1:9/nothing.m3u8", null, null, null, null, false));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Collections.singletonList(gone), 0, true);
                Stats stats = (Stats) Reach.field(a, "stats");
                Object pane = Reach.call(a, "active");
                PlayCounter counter = (PlayCounter) Reach.field(pane, "playTime");
                counter.record(stats, 1_000, gone, null, null, true);
                counter.record(stats, 41_000, null, null, null, true);
                assertEquals(1, stats.timesWatched(gone));
                Reach.call(pane, "unpause");
            });
            assertTrue("never given up", Reach.waitFor(scenario, a -> (Boolean) Reach.field(Reach.call(a, "active"), "failed"), 40_000));
            assertEquals("the watch before the pause was taken back", 1,
                    (int) Reach.read(scenario, a -> ((Stats) Reach.field(a, "stats")).timesWatched(gone)));
        } finally {
            workers.shutdownNow();
        }
    }

    /**
     * A stream that stops working under a limit is tried again without it: what it played stays watched while it may
     * play on, and is taken back once it is given up (found by the audit of 2026-12-29: it was lost at the first try).
     */
    @Test
    public void whatPlayedBeforeATryAtFullQualityIsLostOnlyWhenThatFailsToo() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serve("hls/muxed", workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = PanePlayers.channel(server, "sort-test-limit", "Tried without its limit", "index.m3u8");
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(c), 0, true));
            assertTrue("never played", Reach.waitFor(scenario, PanePlayers::playing, 40_000));
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                Object pane = Reach.call(a, "active");
                PlayCounter counter = (PlayCounter) Reach.field(pane, "playTime");
                counter.record(stats, 1_000, c, null, null, true);
                counter.record(stats, 21_000, null, null, null, true);
                long before = stats.timeWatched(c);
                assertTrue(before >= 20_000);
                Reach.set(Reach.field(pane, "options"), "autoLimit", 500_000);
                Reach.call(pane, "failover");
                assertFalse("it is tried again", (boolean) Reach.field(pane, "failed"));
                assertEquals(1, stats.timesWatched(c));
                assertTrue(stats.timeWatched(c) + " ms of " + before, stats.timeWatched(c) >= before);
                Reach.call(pane, "failover");
                assertTrue("nothing is left to try", (boolean) Reach.field(pane, "failed"));
                assertEquals(0, stats.timesWatched(c));
                assertEquals(0, stats.timeWatched(c));
            });
        } finally {
            workers.shutdownNow();
        }
    }

    /** However it stopped and is started again, 40 seconds watched before stay watched when the stream fails after it. */
    @Test
    public void whatWasWatchedBeforeAStopStaysWatchedHoweverItStartsAgain() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serve("hls/muxed", workers);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (String again : new String[]{"unpause", "resume", "playAgain", "failover"}) {
                Channel c = PanePlayers.channel(server, "sort-test-" + again, "Started again: " + again, "index.m3u8");
                scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(c), 0, true));
                assertTrue(again + ": never played", Reach.waitFor(scenario, PanePlayers::playing, 40_000));
                scenario.onActivity(a -> {
                    Stats stats = (Stats) Reach.field(a, "stats");
                    Object pane = Reach.call(a, "active");
                    PlayCounter counter = (PlayCounter) Reach.field(pane, "playTime");
                    counter.record(stats, 1_000, c, null, null, true);
                    counter.record(stats, 41_000, null, null, null, true);
                    long before = stats.timeWatched(c);
                    assertTrue(before >= 40_000);
                    if (again.equals("playAgain")) ((androidx.media3.common.Player) Reach.field(pane, "player")).setPlayWhenReady(false);
                    if (again.equals("failover")) Reach.set(pane, "blameless", true); // the TV had no decoder free
                    Reach.call(pane, again);
                    counter.failed(stats, c, null);
                    assertEquals(again, 1, stats.timesWatched(c));
                    assertTrue(again + ": " + stats.timeWatched(c) + " ms of " + before, stats.timeWatched(c) >= before);
                });
            }
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
        }
    }

    /**
     * The pop-up's keys in a group in its own order (review of 2026-12-30): ◀ held goes to the group's row, as in every
     * list, and not to another tab at once; ▼ comes back to the same row; a press still goes to the next tab. And a held
     * ▲ stops at the row over the list, never going on to the tabs.
     */
    @Test
    public void inThePopUpAHeldLeftGoesToTheGroupsRowAndAHeldUpStopsThere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 3));
            scenario.onActivity(a -> openGroups(a, three, ONE));
            Reach.playFullScreen(scenario, 1);
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(a, "selectSplitPickerTab", 1);
                    Reach.call(a, "chooseGroup", ONE, true);
                    ListView list = (ListView) Reach.field(a, "splitPickerList");
                    list.requestFocus();
                    list.setSelection(1);
                });
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue(Reach.read(scenario, GroupSortDeviceTest::popKeys), Reach.waitFor(scenario, a -> popKeys(a).replace('\u00A0', ' ').equals("Hold ◀  Jump to group menu")));
                Reach.hold(KeyEvent.KEYCODE_DPAD_LEFT);
                assertEquals("◀ held", "tab 1, the group's row", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertEquals("▼ after it", "tab 1, row 1", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT);
                assertEquals("▶ held does nothing", "tab 1, row 1", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                Reach.hold(KeyEvent.KEYCODE_DPAD_UP, 12);
                assertEquals("▲ held stops at the first row", "tab 1, row 0", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                Reach.hold(KeyEvent.KEYCODE_DPAD_UP, 12);
                assertEquals("▲ held from there", "tab 1, the group's row", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                Reach.press(KeyEvent.KEYCODE_DPAD_UP);
                assertEquals("▲ again", "tab 1, the tabs", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                scenario.onActivity(a -> ((View) Reach.field(a, "splitPickerList")).requestFocus());
                Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                assertTrue("◀ pressed goes to the tab before", Reach.waitFor(scenario, a -> popPlace(a).startsWith("tab 0")));
                // The search and its filters: the same.
                scenario.onActivity(a -> {
                    ListView list = (ListView) Reach.field(a, "splitPickerList");
                    list.requestFocus();
                    list.setSelection(0);
                });
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertEquals("tab 0, row 0", Reach.read(scenario, GroupSortDeviceTest::popPlace));
                Reach.hold(KeyEvent.KEYCODE_DPAD_UP, 12);
                String over = Reach.read(scenario, GroupSortDeviceTest::popPlace);
                assertTrue("▲ held from the first result: " + over, over.equals("tab 0, elsewhere") || over.equals("tab 0, the group's row")); // the search box, or its row of filters
                Reach.press(KeyEvent.KEYCODE_DPAD_UP);
                assertEquals("▲ again", "tab 0, the tabs", Reach.read(scenario, GroupSortDeviceTest::popPlace));
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "splitPickerShowing")) Reach.call(a, "hideSplitPicker");
                });
                Reach.exitFullScreen(scenario);
            }
        }
    }

    /** Where the highlight is in the pop-up. */
    private static String popPlace(MainActivity a) {
        ListView list = (ListView) Reach.field(a, "splitPickerList");
        return "tab " + Reach.field(a, "splitPickerTab") + ", " + (list.hasFocus() ? "row " + list.getSelectedItemPosition()
                : ((View) Reach.field(a, "splitPickerTabs")).hasFocus() ? "the tabs" : ((View) Reach.field(a, "splitPickerFilterRow")).hasFocus() ? "the group's row" : "elsewhere");
    }
}
