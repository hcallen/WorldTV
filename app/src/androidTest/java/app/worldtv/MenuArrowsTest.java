package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/** ◀ and ▶ in and out of the menus (owner, 2026-12-30: "add the using left and right to enter/exit the menus"). */
@RunWith(AndroidJUnit4.class)
public class MenuArrowsTest {
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private Runnable plays;

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
        plays = Reach.keepPlays();
    }

    @After
    public void asItWas() {
        plays.run();
    }

    private static boolean menu(ActivityScenario<MainActivity> scenario) {
        return Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus() && !(boolean) Reach.field(a, "leftCollapsed"), 5_000);
    }

    private static boolean list(ActivityScenario<MainActivity> scenario) {
        return Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus() && (boolean) Reach.field(a, "leftCollapsed"), 5_000);
    }

    /** From a list and back to the same row, whichever entry the menu's highlight was moved to: ▶ closes the menu and opens no page. */
    @Test
    public void leftOpensTheMenuFromAListAndRightComesBack() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            Reach.focusTopChannel(scenario);
            for (int i = 0; i < 3; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            int row = Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition());
            assertTrue("▼ never moved", row > 0);
            Reach.press(LEFT);
            assertTrue("◀ should open the menu", menu(scenario));
            Reach.press(LEFT);
            assertTrue("◀ in the menu left it", menu(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN); // to the Guide's entry
            Reach.press(RIGHT);
            assertTrue("▶ should close the menu", list(scenario));
            assertEquals("on another row", row, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            assertFalse("▶ opened a page", Reach.read(scenario, a -> (boolean) Reach.call(a, "pageShowing")));
            assertFalse("closing it with ▶ made BACK leave WorldTV", Reach.read(scenario, a -> (boolean) Reach.field(a, "mayLeave")));
        }
    }

    /** With nothing playing ▶ in a list has no full screen to go to, and a ▶ held on from the menu stops at the list also when something plays. */
    @Test
    public void rightGoesToFullScreenOnlyWithSomethingPlayingAndPressedAnew() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            Reach.focusTopChannel(scenario);
            scenario.onActivity(a -> Reach.set(Reach.call(a, "active"), "channel", null)); // as before anything was chosen
            Reach.press(RIGHT);
            assertTrue("▶ left the list with nothing playing", list(scenario));
            assertFalse(Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> Reach.call(a, "updateHints", Reach.channelList(a)));
            assertFalse("a key that does nothing is told of", Reach.read(scenario, a -> Reach.words(a, "hintsView").contains("Show preview in full screen")));

            scenario.onActivity(a -> Reach.call(a, "play", Reach.singleStreamChannels(a, 1), 0, false));
            Reach.press(LEFT);
            assertTrue("◀ should open the menu", menu(scenario));
            Reach.started(scenario);
            Reach.hold(RIGHT, 12);
            assertTrue("▶ should close the menu", list(scenario));
            assertFalse("the held ▶ went on to full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 1_000));
            Reach.started(scenario);
            Reach.press(RIGHT);
            assertTrue("▶ should go to full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            Reach.press(LEFT);
            assertTrue("◀ should come back to the list", list(scenario));
        }
    }

    /** ▶ held in the menu closes it and goes no further: in the Guide it would run on through the time. ◀ held on now goes to the filters, never the menu. */
    @Test
    public void aHeldArrowStopsWhereItArrives() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2 && ((View) Reach.field(a, "guideList")).hasFocus(), 60_000));
            Reach.press(LEFT);
            assertTrue("◀ on now should open the menu", menu(scenario));
            Reach.hold(RIGHT, 12);
            assertTrue("▶ should go back to the Guide", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideList")).hasFocus()));
            assertTrue("the held ▶ ran on through the time", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") <= System.currentTimeMillis()));
            Reach.hold(LEFT, 12);
            assertTrue("◀ held should go to the filters", Reach.read(scenario, a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(Reach.field(a, "guidePill"), "row"))));
        }
    }

    /**
     * ▶ held in the Guide opens what plays in full screen, from its own row and from any other, and ◀ there comes back to the row
     * it was held on (owner, 2026-12-31); pressed it goes to the next program.
     */
    @Test
    public void rightHeldInTheGuideOpensWhatPlays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2 && ((View) Reach.field(a, "guideList")).hasFocus(), 60_000));
            String plays = Reach.read(scenario, a -> {
                ((ListView) Reach.field(a, "guideList")).setSelection(0);
                Reach.previewFromGuide(a, 0);
                return ((Channel) Reach.call(a, "current")).key();
            });
            assertTrue("back in the Guide", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "guideShowing") && ((View) Reach.field(a, "guideList")).hasFocus()));
            Reach.started(scenario);
            Reach.hold(RIGHT, 12);
            assertTrue("held on the row that plays", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            Reach.press(LEFT);
            assertTrue("◀ should come back to the Guide", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "guideShowing") && ((View) Reach.field(a, "guideList")).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(RIGHT);
            assertFalse("pressed", Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            long at = Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor"));
            assertTrue("pressed, it didn't go on through the time", at > System.currentTimeMillis());
            Reach.started(scenario);
            Reach.hold(RIGHT, 12);
            assertTrue("held on another row", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            assertEquals("another channel plays", plays, Reach.read(scenario, a -> ((Channel) Reach.call(a, "current")).key()));
            Reach.press(LEFT);
            assertTrue("◀ should come back to the Guide", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "guideShowing") && ((View) Reach.field(a, "guideList")).hasFocus()));
            assertEquals("on the row it was held on", 1, (int) Reach.read(scenario, a -> ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition()));
            assertEquals("at the program it was held on", at, (long) Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor")));
        }
    }

    /**
     * A later time chosen in one row, and a program on now in another that lasts until then: one ◀ opens the menu, as going back
     * to now would change nothing to see there (review of 2026-12-30: the first press did nothing).
     */
    @Test
    public void leftInTheGuideNeverDoesNothing() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2 && !(boolean) Reach.field(a, "checkingGuides")
                    && ((View) Reach.field(a, "guideList")).hasFocus(), 90_000));
            boolean[] found = {false};
            scenario.onActivity(a -> {
                long now = System.currentTimeMillis();
                ListView rows = (ListView) Reach.field(a, "guideList");
                for (int i = 0; i < Reach.guideChannels(a).size() && !found[0]; i++) {
                    Guide.Program p = Guide.now((Guide.Program[]) Reach.call(a, "guidePrograms", i), now);
                    if (p == null || p.stop < now + 15 * 60_000) continue;
                    rows.setSelection(i);
                    Reach.set(a, "guideCursor", now + 10 * 60_000);
                    Reach.call(a, "refreshGuide");
                    found[0] = true;
                }
            });
            assertTrue("no program goes on for a quarter of an hour", found[0]);
            assertTrue("already on now", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") > System.currentTimeMillis()));
            Reach.press(LEFT);
            assertTrue("◀ did nothing", menu(scenario));
            Reach.press(RIGHT);
            assertTrue("▶ should go back to the Guide", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideList")).hasFocus()));
            // The same where the row has nothing listed, now or then (the review's second round).
            scenario.onActivity(a -> {
                Channel c = Reach.guideChannels(a).get(((ListView) Reach.field(a, "guideList")).getSelectedItemPosition());
                ((java.util.Map<?, ?>) Reach.field(a, "guideRefs")).remove(c);
                Reach.set(a, "guideCursor", System.currentTimeMillis() + 10 * 60_000);
                Reach.call(a, "refreshGuide");
            });
            Reach.press(LEFT);
            assertTrue("◀ did nothing where nothing is listed", menu(scenario));
        }
    }

    /** Settings: ▶ into a section and ◀ back, then to the menu, a held one a single step at a time; ▶ there goes to the page under it. */
    @Test
    public void settingsOpenAndCloseWithTheArrows() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            Reach.press(LEFT);
            Keys.fromMenu(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "settingsNavHasFocus")));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.hold(RIGHT, 12);
            scenario.onActivity(a -> {
                List<?> rows = (List<?>) Reach.call(a, "sectionRows");
                assertEquals("▶ should go to the section's first setting", rows.get(0), a.getCurrentFocus());
            });
            Reach.hold(LEFT, 12);
            assertTrue("◀ held should stop at the sections", Reach.read(scenario, a -> (boolean) Reach.call(a, "settingsShowing") && (boolean) Reach.call(a, "settingsNavHasFocus")));
            assertEquals("on another section", 1, (int) Reach.read(scenario, a -> (int) Reach.field(a, "settingsSectionIndex")));
            Reach.press(LEFT);
            assertTrue("◀ should open the menu", menu(scenario));
            assertFalse("Settings is still there", Reach.read(scenario, a -> (boolean) Reach.call(a, "settingsShowing"))); // owner, 2026-12-29: "it should just disappear"
            Reach.press(RIGHT);
            assertTrue("▶ should go to the list under it", list(scenario));
        }
    }

    /** Stats and a list without filters: ◀ opens the menu, but not where a held one arrives. ▶ on the switch goes to Radio first, then closes the menu. */
    @Test
    public void everyPageBesideTheMenuHasIt() {
        Runnable mode = Reach.keep(Reach.prefs("worldtv"), "radioMode");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            scenario.onActivity(Reach::watchedInFrance);
            Reach.press(LEFT);
            Keys.fromMenu(scenario, Group.STATS);
            assertTrue("Stats never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "statsShowing") && !(boolean) Reach.call(a, "menuHasFocus")));
            Reach.press(LEFT);
            assertTrue("◀ in Stats should open the menu", menu(scenario));
            Reach.press(RIGHT);
            assertTrue("▶ should go back into Stats", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "statsShowing") && !(boolean) Reach.call(a, "menuHasFocus")));
            // Stats' own globe has Stats under it, not the menu beside it: ◀ on its first tab stays.
            scenario.onActivity(a -> Reach.call(a, "showExploredGlobe"));
            assertTrue("Stats' globe never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && (boolean) Reach.field(a, "globeFromStats"), 30_000));
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "exploredFilterRow")).getChildAt(0).requestFocus());
            Reach.press(LEFT);
            assertTrue("◀ left the first tab of Stats' globe", Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "exploredFilterRow")).getChildAt(0).hasFocus()));
            Keys.back();
            assertTrue("BACK should go back to Stats", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "statsShowing") && !(boolean) Reach.call(a, "globeShowing")));

            scenario.onActivity(a -> {
                Recents recent = (Recents) Reach.field(a, "recents");
                recent.clear();
                for (Channel c : Reach.singleStreamChannels(a, 2)) recent.add(c);
            });
            Reach.press(LEFT); // out of Stats by its menu, as with the remote: opened from the code, Stats would stay over it
            assertTrue("◀ in Stats should open the menu again", menu(scenario));
            Keys.fromMenu(scenario, Group.RECENT);
            assertTrue("Recent never listed them", list(scenario));
            assertTrue("Recent's own list never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() == 2 && !(boolean) Reach.call(a, "pageShowing") && Reach.channelList(a).getChildCount() == 2));
            Reach.hold(LEFT, 12);
            assertTrue("◀ held in a list without filters left it, to " + Reach.lit(scenario), list(scenario));
            Reach.press(LEFT);
            assertTrue("◀ in Recent should open the menu", menu(scenario));

            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            Reach.press(RIGHT);
            assertTrue("▶ from TV should go to Radio", Reach.read(scenario, a -> ((View) Reach.field(a, "modeRadio")).hasFocus()));
            Reach.press(RIGHT);
            assertTrue("▶ from Radio should close the menu", list(scenario));
            assertFalse("and leave TV on", Reach.read(scenario, a -> (boolean) Reach.field(a, "radioMode")));
        } finally {
            mode.run();
        }
    }

    /** With nothing found, ◀ on the text that says so opens the menu too. */
    @Test
    public void leftOpensTheMenuFromAnEmptyList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            scenario.onActivity(a -> {
                Reach.call(a, "setChannels", new java.util.ArrayList<>(), "Nothing found");
                View says = (View) Reach.field(a, "emptyText");
                says.requestFocus();
                assertTrue("the text never took the highlight", says.hasFocus());
            });
            Reach.press(RIGHT);
            assertTrue("▶ left the text", Reach.read(scenario, a -> ((View) Reach.field(a, "emptyText")).hasFocus()));
            Reach.press(LEFT);
            assertTrue("◀ should open the menu", menu(scenario));
            Reach.press(RIGHT);
            assertTrue("▶ should go back to the text", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "emptyText")).hasFocus()));
            Reach.hold(LEFT, 12);
            assertTrue("◀ held should open it once, and stay there", menu(scenario));
        }
    }

    /** Owner (2026-12-31): the way up to the filters always ends on the leftmost, the search or the globe's country, never on a filter that is set. */
    @Test
    public void theWayToTheFiltersEndsOnTheLeftmost() {
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "guideCountry", "guideCategory", "globeFilters");
        Reach.prefs("worldtv_state").edit().putString("globeFilters", "{\"browseCategory\":\"news\"}").putString("browseCountry", "US").putString("browseCategory", "news").putString("guideCountry", "US").putString("guideCategory", "news").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            assertTrue("no filter is set", Reach.read(scenario, a -> Reach.call(a, "selectedChip", Reach.field(a, "browseCountryRow")) != null));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ in the list went to " + Reach.lit(scenario), Reach.read(scenario, a -> ((View) Reach.field(a, "searchBox")).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.hold(LEFT, 12);
            assertTrue("◀ held in the list went to " + Reach.lit(scenario), Reach.read(scenario, a -> ((View) Reach.field(a, "searchBox")).hasFocus()));

            Reach.openGuide(scenario);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> !Reach.guideChannels(a).isEmpty() && ((View) Reach.field(a, "guideList")).hasFocus(), 60_000));
            assertTrue("no filter is set", Reach.read(scenario, a -> Reach.call(a, "selectedChip", Reach.field(a, "guideFilters")) != null));
            scenario.onActivity(a -> ((ListView) Reach.field(a, "guideList")).setSelection(0)); // it opens on the channel that plays; ▲ leaves it from the first row
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            for (boolean held : new boolean[]{false, true}) {
                if (held) Reach.hold(LEFT, 12);
                else Reach.press(KeyEvent.KEYCODE_DPAD_UP);
                assertTrue((held ? "◀ held" : "▲") + " in the Guide went to " + Reach.lit(scenario), Reach.read(scenario, a -> ((View) Reach.field(Reach.field(a, "guidePill"), "box")).hasFocus()));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            }

            scenario.onActivity(a -> {
                Reach.call(a, "closePage"); // as the menu does: one page at a time
                Reach.call(a, "showGlobe", "US");
            });
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            for (int key : new int[]{LEFT, KeyEvent.KEYCODE_DPAD_UP}) {
                Reach.hold(key, 12);
                assertTrue("held on the globe it went to " + Reach.lit(scenario), Reach.read(scenario, a -> {
                    ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                    assertTrue("the category isn't set", row.getChildAt(1).isSelected());
                    return row.getChildAt(0).hasFocus();
                }));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            }
        } finally {
            state.run();
        }
    }

    /** The Change channel pop-up has no menu beside it: ◀ ▶ in its lists go to the tab before and after, from A to Z or not, never by letter. */
    @Test
    public void inThePopUpTheArrowsChangeTheTab() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            try {
                scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
                assertTrue("the pop-up never listed channels", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "splitPickerList")).getCount() > 100 && ((View) Reach.field(a, "splitPickerList")).hasFocus()));
                assertEquals(0, (int) Reach.read(scenario, a -> (int) Reach.field(a, "splitPickerTab")));
                Reach.press(RIGHT);
                assertEquals("▶ should go to the next tab", 1, (int) Reach.read(scenario, a -> (int) Reach.field(a, "splitPickerTab")));
                scenario.onActivity(a -> Reach.call(a, "selectSplitPickerTab", 0));
                scenario.onActivity(a -> ((View) Reach.field(a, "splitPickerList")).requestFocus());
                Reach.press(LEFT);
                int tabs = Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "splitPickerTabs")).getChildCount());
                assertEquals("◀ from the first goes round to the last", tabs - 1, (int) Reach.read(scenario, a -> (int) Reach.field(a, "splitPickerTab")));
                assertTrue("the pop-up closed", Reach.read(scenario, a -> (boolean) Reach.call(a, "splitPickerShowing")));
            } finally {
                Reach.exitFullScreen(scenario);
            }
        }
    }

    /** Come back to with Play the preview at start off, the preview asks for a channel again: there is nothing for ▶ to open until OK or Play carries on (review, 2026-12-30: it opened a black screen). */
    @Test
    public void rightDoesNothingWhileThePreviewAsksForAChannel() throws Exception {
        Runnable setting = Reach.keep(Reach.prefs("worldtv"), "set_startPreview");
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            Reach.focusTopChannel(scenario);
            Reach.prefs("worldtv").edit().putString("set_startPreview", "off").commit();
            Channel plays = PanePlayers.channel(server, "asks-test", "Plays", "live.m3u8");
            scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(plays), 0, false));
            assertTrue("no hint while it plays", Reach.waitFor(scenario, a -> Reach.words(a, "hintsView").contains("Show preview in full screen"), 30_000));
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            assertTrue("it should be paused, asking for a channel", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "paused"), 5_000));
            assertFalse("a hint that does nothing", Reach.read(scenario, a -> Reach.words(a, "hintsView").contains("Show preview in full screen")));
            Reach.press(RIGHT);
            assertFalse("▶ opened an empty full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 1_000));
            Reach.press(KeyEvent.KEYCODE_MEDIA_PLAY);
            assertTrue("Play should carry on", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused"), 5_000));
            assertTrue("no hint once it plays again", Reach.waitFor(scenario, a -> Reach.words(a, "hintsView").contains("Show preview in full screen"), 30_000));
            Reach.press(RIGHT);
            assertTrue("▶ should go to full screen again", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
            setting.run();
        }
    }
}
