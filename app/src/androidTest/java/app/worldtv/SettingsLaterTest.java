package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Settings is made after the start, in steps, or whole at the moment it is asked for (owner, 2026-12-30: "q123 yes"). */
@RunWith(AndroidJUnit4.class)
public class SettingsLaterTest {
    private static final int SECTIONS = 9;
    private Runnable settings, searches;

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
        settings = Reach.keep(Reach.prefs("worldtv"), "set_rowDetails", "set_autoUpdates");
        searches = Reach.keep(Reach.prefs("worldtv_state"), "recentSearchesTv", "recentSearchesRadio");
        MainActivity.settingsAheadMs = 600_000; // not by itself, unless a test wants that
    }

    @After
    public void asItWas() {
        MainActivity.settingsAheadMs = 3000;
        settings.run();
        searches.run();
    }

    private static int missing(MainActivity a) {
        return ((Collection<?>) Reach.field(a, "settingsSteps")).size();
    }

    /** A start makes none of Settings' rows, and the lists' rows still go by the details chosen there. */
    @Test
    public void aStartMakesNoSettingsButGoesByTheDetailsChosen() {
        Reach.prefs("worldtv").edit().putString("set_rowDetails", "language,-flag,-country").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                assertEquals("steps left after a start", SECTIONS + 2, missing(a)); // the frame, the sections, putting them together
                MainActivity.Details d = (MainActivity.Details) Reach.field(a, "rowDetails");
                assertTrue("the language was chosen", d.tell(Channel.Row.LANGUAGE));
                assertFalse("the flag was turned off", d.tell(Channel.Row.FLAG));
            });
        }
    }

    /** Opened with the remote before any of it was made: all nine sections are there, the first one has the highlight and its settings show. */
    @Test
    public void settingsOpensWholeBeforeItWasMade() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertEquals("made too early", SECTIONS + 2, (int) Reach.read(scenario, SettingsLaterTest::missing));
            Keys.fromMenu(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "settingsShowing") && (boolean) Reach.call(a, "settingsNavHasFocus")));
            assertEquals("steps left with Settings open", 0, (int) Reach.read(scenario, SettingsLaterTest::missing));
            assertEquals(SECTIONS, (int) Reach.read(scenario, a -> ((List<?>) Reach.field(a, "settingsNavItems")).size()));
            assertTrue("General's settings don't show", Reach.waitFor(scenario, a -> {
                ViewGroup general = (ViewGroup) ((List<?>) Reach.field(a, "settingsSections")).get(0);
                return general.isShown() && general.getHeight() > 0 && general.getChildCount() > 4;
            }));
        }
    }

    /** The website lists, changes and runs any setting also when it asks before they were made, each time on a new start. */
    @Test
    public void theWebsiteGetsAllSettingsBeforeTheyWereMade() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            org.json.JSONArray sections = new org.json.JSONObject(site(scenario).settings()).getJSONArray("sections");
            assertTrue("sections: " + sections.length(), sections.length() >= SECTIONS - 1); // Companion website is only on the TV
        }
        Reach.prefs("worldtv").edit().putString("set_autoUpdates", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("the website's change was refused", site(scenario).set("autoUpdates", "on")); // in the last section
            assertEquals("on", Reach.prefs("worldtv").getString("set_autoUpdates", null));
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "rememberSearch", "Nature", false));
            assertTrue("the website's button was refused", site(scenario).run("Clear recent searches"));
            assertEquals(0, (int) Reach.read(scenario, a -> (int) Reach.call(a, "recentSearchCount")));
        }
    }

    /** What the website's server asks, on a screen without any of Settings yet; to be asked from another thread than the screen's. */
    private static BackupServer.Site site(ActivityScenario<MainActivity> scenario) {
        assertEquals("made too early", SECTIONS + 2, (int) Reach.read(scenario, SettingsLaterTest::missing));
        return Reach.read(scenario, a -> (BackupServer.Site) Reach.field(a, "site"));
    }

    /** Left alone, all of it is made by itself. */
    @Test
    public void itIsMadeByItself() {
        MainActivity.settingsAheadMs = 0;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("never made", Reach.waitFor(scenario, a -> missing(a) == 0, 60_000));
        }
    }

    /** No step while the remote is in use, until a second after the last key. */
    @Test
    public void noStepWhileKeysArePressed() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the list never came", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0 && !(boolean) Reach.field(a, "tvLoading")));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            scenario.onActivity(a -> {
                assertFalse("a step right after a key", takesAStep(a));
                longAfterAKey(a);
                assertTrue("no step a second after the last key", takesAStep(a));
            });
        }
    }

    /** No step while the list is still awaited, nor behind a page that hides that it is. */
    @Test
    public void noStepBeforeTheListIsThere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the list never came", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0 && !(boolean) Reach.field(a, "tvLoading")));
            scenario.onActivity(a -> {
                Object tv = Reach.field(a, "tv"), data = Reach.field(tv, "data");
                longAfterAKey(a);
                Reach.set(tv, "data", null);
                Reach.set(a, "tvLoading", true);
                assertFalse("the list is no longer awaited on screen, so this checks nothing", (boolean) Reach.call(a, "listOnItsWay"));
                assertFalse("a step while the list is read behind a page", takesAStep(a));
                Reach.set(tv, "data", data);
                Reach.set(a, "tvLoading", false);

                Reach.call(a, "setChannels", new ArrayList<>(), Reach.call(a, "loadingTvText", false));
                assertTrue("the list isn't awaited, so this checks nothing", (boolean) Reach.call(a, "listOnItsWay"));
                assertFalse("a step while the page waits for its list", takesAStep(a));
            });
        }
    }

    private static void longAfterAKey(MainActivity a) {
        Reach.set(a, "lastKeyAt", SystemClock.uptimeMillis() - 1_100);
    }

    private static boolean takesAStep(MainActivity a) {
        int before = missing(a);
        ((Runnable) Reach.field(a, "settingsAhead")).run();
        return missing(a) < before;
    }
}
