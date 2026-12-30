package app.worldtv;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Start in has TV - Groups and Radio - Groups (owner, 2026-12-28: "add startup options from TV Groups and Radio Groups"):
 * WorldTV opens in that mode, on its Groups page.
 */
@RunWith(AndroidJUnit4.class)
public class StartInGroupsDeviceTest {
    private Runnable putBack;

    @Before
    public void startOnTheMenu() {
        Runnable played = Reach.keepPlays(), set = Reach.keep(Reach.prefs("worldtv"), "set_startMode", "groups", "favorites");
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack = () -> {
            played.run();
            set.run();
            Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit();
        };
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Starts WorldTV as it was left in the other mode, and says where it opened: its mode and the open list's kind. */
    private static int[] opensIn(String startIn, boolean leftInRadio) {
        return opensIn(startIn, leftInRadio, -1);
    }

    /** @param page the menu's entry that is marked, when it isn't the open list's */
    private static int[] opensIn(String startIn, boolean leftInRadio, int page) {
        Reach.prefs("worldtv").edit().putString("set_startMode", startIn).putBoolean("radioMode", leftInRadio).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            return Reach.read(scenario, a -> {
                Group open = (Group) Reach.field(a, "currentGroup");
                List<Group> menu = (List<Group>) Reach.field(a, "groups");
                if (page < 0) assertSame("the menu's entry of the open list", open, menu.get(Reach.leftMenu(a).getSelectedItemPosition()));
                else assertEquals("the menu's marked entry", page, menu.get(Reach.leftMenu(a).getCheckedItemPosition()).type);
                return new int[]{(boolean) Reach.field(a, "radioMode") ? 1 : 0, open.type};
            });
        }
    }

    @Test
    public void tvGroupsOpensOnTvsGroupsPage() {
        int[] at = opensIn("tvGroups", true);
        assertEquals("in TV, though it was left in Radio", 0, at[0]);
        assertEquals("on the Groups page", Group.GROUPS, at[1]);
    }

    @Test
    public void radioGroupsOpensOnRadiosGroupsPage() {
        int[] at = opensIn("radioGroups", false);
        assertEquals("in Radio, though it was left in TV", 1, at[0]);
        assertEquals("on the Groups page", Group.GROUPS, at[1]);
    }

    @Test
    public void tvAndRadioStillOpenOnSearchAndBrowse() {
        int[] tv = opensIn("tv", true), radio = opensIn("radio", false);
        assertArrayEquals(new int[]{0, Group.SEARCH}, tv);
        assertArrayEquals(new int[]{1, Group.SEARCH}, radio);
    }

    /** Starts as Start in says and waits for the highlight to be on the list, with the menu folded beside it. */
    private static void startsOnTheList(String startIn) {
        Reach.prefs("worldtv").edit().putString("set_startMode", startIn).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue(startIn + ": the highlight never came to the list", Reach.waitFor(scenario,
                    a -> Reach.channelList(a).hasFocus() && Reach.channelList(a).getCount() > 0));
            scenario.onActivity(a -> {
                assertTrue(startIn + ": the menu is open", (boolean) Reach.field(a, "leftCollapsed"));
                assertEquals(startIn + ": the row", 0, Reach.channelList(a).getSelectedItemPosition());
            });
        }
    }

    /**
     * Owner (2026-12-29): "when you have a default start in something like tv groups, can the left menu not be expanded
     * and you end up on the channel list".
     */
    @Test
    public void aModeOrItsGroupsOpensOnTheListWithTheMenuFolded() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                groups.clear();
                groups.add("Start test", false);
                for (Channel c : Reach.singleStreamChannels(a, 3)) groups.toggle("Start test", c, -1);
                Channel station = new Channel(true, "start-test", "Start test station");
                station.sources.add(new Channel.Source("https://example.invalid/a", null, null, null, null, false));
                groups.add("Start test radio", true);
                groups.toggle("Start test radio", station, -1);
            });
        }
        for (String startIn : new String[]{"tv", "radio", "tvGroups", "radioGroups"}) startsOnTheList(startIn);
    }

    /** Owner (2026-12-29): "add another start in option for TV - Guide". Opened from Radio too, the menu folded beside it. */
    @Test
    public void tvGuideOpensOnTheGuide() {
        int[] at = opensIn("tvGuide", true, Group.GUIDE);
        assertEquals("in TV, though it was left in Radio", 0, at[0]);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                assertTrue("the Guide isn't open", (boolean) Reach.call(a, "guideShowing"));
                assertTrue("the menu is open", (boolean) Reach.field(a, "leftCollapsed"));
                assertTrue("the highlight isn't in the Guide", (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "guidePage")));
            });
            assertTrue("the highlight never came to the programs", Reach.waitFor(scenario,
                    a -> ((android.view.View) Reach.field(a, "guideList")).hasFocus(), 60_000));
        }
    }

    /** As a start while the lists still load: nothing opened yet, and the text that says so on screen. */
    private static void loading(ActivityScenario<MainActivity> scenario, boolean radio) {
        scenario.onActivity(a -> {
            Reach.call(a, "closePage");
            Reach.set(a, "resumedLast", false);
            Reach.set(a, "keyPressed", false);
            if (radio) {
                Reach.call(a, "setGroups", Group.menu(true), null, false);
                Reach.call(a, "setChannels", new java.util.ArrayList<Channel>(), "Loading");
                Reach.call(a, "menuFilled");
            } else {
                // As before the first list: none on screen, whose rows would hide the text.
                Reach.call(a, "setChannels", new java.util.ArrayList<Channel>(), "Loading");
                Reach.call(a, "showTvLoading");
            }
        });
        Reach.read(scenario, a -> {
            assertTrue("the menu is open while the list loads", (boolean) Reach.field(a, "leftCollapsed"));
            assertFalse("the highlight is in the menu while the list loads", (boolean) Reach.call(a, "menuHasFocus"));
            return null;
        });
        Reach.press(android.view.KeyEvent.KEYCODE_BACK);
        assertTrue("BACK didn't open the menu", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "menuHasFocus")));
    }

    /** ◀ while the TV list loads: the highlight stays in the menu, and TV - Guide doesn't open over it. */
    @Test
    public void theMenuOpenedWhileTheListLoadsStaysOpen() {
        for (String startIn : new String[]{"tvGuide", "tv"}) {
            Reach.prefs("worldtv").edit().putString("set_startMode", startIn).commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                Reach.opened(scenario);
                loading(scenario, false);
                scenario.onActivity(a -> {
                    Reach.call(a, "buildTvGroups");
                    assertTrue(startIn + ": the list took the highlight", (boolean) Reach.call(a, "menuHasFocus"));
                    assertFalse(startIn + ": the Guide opened", (boolean) Reach.call(a, "guideShowing"));
                });
            }
        }
    }

    /** The list couldn't be had: its text says to select Refresh in the menu, which stays open where someone is in it. */
    @Test
    public void theMenuStaysOpenWhenTheListFails() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tv").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            loading(scenario, false);
            scenario.onActivity(a -> {
                Reach.call(a, "setGroups", Group.menu(false), null, false);
                assertTrue("the highlight left the menu", (boolean) Reach.call(a, "menuHasFocus"));
            });
        }
    }

    /** A pop-up that came by itself while the list loads (an update offered) keeps the highlight: OK is for it. */
    @Test
    public void aPopUpKeepsTheHighlightWhenTheListComes() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tv").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "closePage");
                Reach.set(a, "resumedLast", false);
                Reach.set(a, "keyPressed", false);
                Reach.set(a, "manualUpdateCheck", true);
                Reach.call(a, "finishUpdateCheck", (Object) Reach.release("2999.1.1", "Test"));
                assertTrue("the offer isn't open", (boolean) Reach.call(a, "updatePopupShowing"));
                android.view.View on = a.getCurrentFocus();
                Reach.call(a, "buildTvGroups");
                assertSame("the highlight left the pop-up", on, a.getCurrentFocus());
            });
        }
    }

    /** The same in Radio, whose countries load at every start; and Settings opened meanwhile keeps its place and BACK. */
    @Test
    public void whatWasOpenedWhileRadioLoadsStaysOpen() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "radio").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            loading(scenario, true);
            scenario.onActivity(a -> {
                Reach.call(a, "buildRadioGroups");
                assertTrue("the list took the highlight", (boolean) Reach.call(a, "menuHasFocus"));
            });
            loading(scenario, true);
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                Reach.call(a, "buildRadioGroups");
                assertTrue("Settings closed", (boolean) Reach.call(a, "settingsShowing"));
            });
        }
    }

    /** TV - Guide, and Radio chosen on the switch while the TV list loads: Radio's list, never the Guide. */
    @Test
    public void theGuideNeverOpensInRadio() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tvGuide").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            loading(scenario, false);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("Radio never opened", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "resumedLast")
                    && Reach.field(a, "currentGroup") != null));
            assertFalse("the Guide opened in Radio", (boolean) Reach.read(scenario, a -> (boolean) Reach.call(a, "guideShowing")));
        }
    }

    /** While the Guide loads, its filters are there and have the highlight: its search was open and they weren't (audit of the same day). The same with no channel to list. */
    @Test
    public void theGuideThatStillLoadsOpensOnItsFilters() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tvGuide").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            for (boolean empty : new boolean[]{false, true}) {
                // What the round before set loading is there first: it came in the middle of the next one on a slow TV.
                assertTrue("the guide never loaded", Reach.waitFor(scenario, a -> Reach.field(Reach.field(a, "guide"), "index") != null));
                scenario.onActivity(a -> {
                    Reach.call(a, "closePage");
                    Reach.channelList(a).requestFocus();
                    ((android.view.ViewGroup) Reach.field(a, "guideFilters")).removeAllViews();
                    // As before it was read, or one that names nothing. Only in memory: the programs kept on the TV stay.
                    Reach.set(Reach.field(a, "guide"), "index", empty ? Guide.arrange(new java.util.ArrayList<>()) : null);
                    Reach.set(a, "resumedLast", false);
                    Reach.set(a, "keyPressed", false);
                    Reach.call(a, "buildTvGroups");
                    assertTrue("the Guide isn't open", (boolean) Reach.call(a, "guideShowing"));
                    assertFalse("its search is open", (boolean) Reach.field(Reach.field(a, "guidePill"), "open"));
                    assertTrue("the highlight isn't on its filters but on " + a.getCurrentFocus() + (empty ? ", with no channel to list" : ", while it loads"), (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "guideFilters")));
                });
            }
        }
    }

    /** The Guide that was opened before there was a list of channels has its rows as soon as that comes: at a start it stood on "Loading the guide…" (found 2026-12-30). */
    @Test
    public void theGuideOpenedBeforeTheChannelsCameIsFilled() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tv").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("the Guide has no channels", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "guideChannels")).isEmpty()));
            scenario.onActivity(a -> {
                Reach.set(a, "guideChannels", new java.util.ArrayList<>());
                Reach.set(a, "resumedLast", false);
                Reach.call(a, "setGroups", new java.util.ArrayList<>((List<?>) Reach.field(a, "groups")), "search", true);
                assertTrue("the Guide is still there", (boolean) Reach.call(a, "guideShowing"));
                assertFalse("the Guide is still empty", ((List<?>) Reach.field(a, "guideChannels")).isEmpty());
            });
        }
    }

    /** Settings opened without a key (a mouse) while the list loads stays, and BACK goes to the menu (audit of the same day). */
    @Test
    public void aPageOpenedWithoutAKeyStaysToo() {
        for (String startIn : new String[]{"tvGuide", "tv"}) {
            Reach.prefs("worldtv").edit().putString("set_startMode", startIn).commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                Reach.opened(scenario);
                scenario.onActivity(a -> {
                    Reach.call(a, "closePage");
                    Reach.set(a, "resumedLast", false);
                    Reach.set(a, "keyPressed", false);
                    Reach.call(a, "showSettings");
                    Reach.call(a, "buildTvGroups");
                    assertTrue(startIn + ": Settings closed", (boolean) Reach.call(a, "settingsShowing"));
                });
            }
        }
    }

    /** With no groups yet there is no row to be on: the menu is folded all the same, the highlight on the page's buttons. */
    @Test
    public void groupsWithNoneYetFoldTheMenuToo() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tvGroups").putString("groups", "[]").remove("favorites").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                assertEquals("there are groups", 0, ((ChannelGroups) Reach.field(a, "channelGroups")).size());
                assertTrue("the menu is open", (boolean) Reach.field(a, "leftCollapsed"));
                assertTrue("the highlight isn't on the page", (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "midPane")));
            });
        }
    }

    /** Where you left off, with nothing noted, still opens on the menu. */
    @Test
    public void whereYouLeftOffStillOpensOnTheMenu() {
        Reach.prefs("worldtv").edit().remove("set_startMode").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                assertFalse("the menu is folded", (boolean) Reach.field(a, "leftCollapsed"));
                assertTrue("the highlight isn't in the menu", (boolean) Reach.call(a, "menuHasFocus"));
            });
        }
    }

    /** A screen that Android only builds anew (another language, a restored backup) stays on the list it showed. */
    @Test
    public void aScreenBuiltAnewStaysOnItsList() {
        Reach.prefs("worldtv").edit().putString("set_startMode", "tvGroups").putBoolean("radioMode", false).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                for (Group g : (List<Group>) Reach.field(a, "groups")) if (g.type == Group.RECENT) Reach.call(a, "openGroup", g);
            });
            assertEquals(Group.RECENT, (int) Reach.read(scenario, a -> ((Group) Reach.field(a, "currentGroup")).type));
            scenario.recreate();
            Reach.opened(scenario);
            assertEquals("back on Recent, not on Groups", Group.RECENT,
                    (int) Reach.read(scenario, a -> ((Group) Reach.field(a, "currentGroup")).type));
        }
    }

    /** Settings lists the two after TV and Radio, and so does the website: one definition for both. */
    @Test
    public void startInListsBoth() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            String page;
            try {
                page = Reach.page(Reach.websitePort(scenario), "/settings.json", null);
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            // The page is named, not only the mode (owner, 2026-12-29: "make it more clear that they'll end up on Search and Browse").
            for (String named : new String[]{"TV - Search & browse", "TV - Guide", "Radio - Search & browse"}) assertTrue(named, page.contains("\"" + named + "\""));
            int tv = page.indexOf("\"TV - Groups\""), radio = page.indexOf("\"Radio - Groups\""), left = page.indexOf("\"Where you left off\"");
            assertTrue("in the settings the website shows: " + (page.length() > 300 ? page.substring(0, 300) : page), left >= 0 && tv > left && radio > tv);
        }
    }
}
