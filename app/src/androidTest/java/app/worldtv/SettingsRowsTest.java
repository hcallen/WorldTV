package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ListView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Settings' rows with the remote: every one keeps what is chosen, and those with something to see at once show it. */
@RunWith(AndroidJUnit4.class)
public class SettingsRowsTest {
    /** Title and key of the settings that OK flips. */
    private static final String[][] SWITCHES = {{"Play the preview at start", "startPreview"}, {"Key hints", "keyHints"}, {"Hide region-locked TV channels", "hideGeo"},
            {"Sound in the preview", "previewSound"}, {"Even volume", "evenVolume"}, {"Low memory mode", "lowMemory"},
            {"Skip channels that fail", "skipBrokenZap"}, {"Hide streams that failed", "hideFailed"}, {"Stream health", "health"},
            {"Device status", "device"}, {"Check for updates automatically", "autoUpdates"}};
    /** Title and key of the settings that open a list. */
    private static final String[][] LISTS = {{"Start in", "startMode"}, {"Recently played", "recentCount"}, {"Mark as new for", "newDays"},
            {"Prime time start", "primeFrom"}, {"Prime time end", "primeTo"}, {"Give up on a stream after", "stallSecs"},
            {"Skip failed streams for", "skipFailedDays"}, {"Refresh lists", "refreshHours"},
            {"Download the guide ahead", "guideHours"}};
    /** Those that show their choices beside each other, with each value in turn, the one they start with first. */
    private static final String[][] BESIDE = {{"Show captions", "captions", "system", "on", "off"}, {"Channel info in full screen", "infoSecs", "5", "10", "3"}};
    private final SharedPreferences prefs = Reach.prefs("worldtv"), state = Reach.prefs("worldtv_state");
    private Runnable settings, plays, searches;
    private long refresh;

    /** Owner (2026-12-29): "make closed captions a three option horizontal toggle": OK goes to the next one, and round again. */
    @Test
    public void okGoesAlongTheChoicesBesideEachOther() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            for (String[] row : BESIDE) {
                View at = Keys.toSetting(scenario, row[0]);
                for (int i = 1; i <= row.length - 2; i++) {
                    String want = row[i == row.length - 2 ? 2 : i + 2];
                    Keys.ok();
                    assertTrue(row[0] + " never became " + want, Reach.waitFor(scenario, a -> want.equals(prefs.getString("set_" + row[1], null))));
                    assertFalse(row[0] + " opened a list", Reach.read(scenario, Keys::choicesOpen));
                    assertTrue(row[0] + " lost the highlight", Reach.read(scenario, a -> at.hasFocus()));
                }
            }
        }
    }

    @Before
    public void keep() {
        List<String> keys = new ArrayList<>();
        keys.add("groups");
        keys.add("set_lang");
        for (String[][] rows : new String[][][]{SWITCHES, LISTS}) for (String[] row : rows) keys.add("set_" + row[1]);
        for (String[] row : BESIDE) keys.add("set_" + row[1]);
        settings = Reach.keep(prefs, keys.toArray(new String[0]));
        searches = Reach.keep(state, "recentSearchesTv", "recentSearchesRadio");
        plays = Reach.keepPlays();
        refresh = TvRepository.maxAgeMs;
        SharedPreferences.Editor e = prefs.edit();
        for (String[] row : BESIDE) e.remove("set_" + row[1]);
        for (String[][] rows : new String[][][]{SWITCHES, LISTS}) for (String[] row : rows) e.remove("set_" + row[1]);
        e.commit();
        Reach.startOnTheMenu();
    }

    @After
    public void putBack() {
        settings.run();
        searches.run();
        plays.run();
        TvRepository.maxAgeMs = refresh;
    }

    /** OK on a setting with two values changes it to the other, and again back, on the screen and as it is kept. */
    @Test
    public void okFlipsEachSwitch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (String[] s : SWITCHES) {
                View row = Keys.toSetting(scenario, s[0]);
                String was = Keys.settingValue(scenario, row);
                Keys.ok();
                String first = prefs.getString("set_" + s[1], null), says = Keys.settingValue(scenario, row);
                assertTrue(s[0] + " is kept as " + first, "on".equals(first) || "off".equals(first));
                assertNotEquals(s[0] + " still says", was, says);
                Keys.ok();
                assertEquals(s[0] + " again", first.equals("on") ? "off" : "on", prefs.getString("set_" + s[1], null));
                assertEquals(s[0] + " says", was, Keys.settingValue(scenario, row));
            }
        }
    }

    /** OK on a setting with more values lists them; the one chosen is kept and shown, with the highlight back on the setting. */
    @Test
    public void eachListKeepsWhatIsChosen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (String[] s : LISTS) {
                View row = Keys.toSetting(scenario, s[0]);
                Keys.ok();
                assertTrue(s[0] + " has no list", Reach.waitFor(scenario, Keys::choicesOpen, 5_000));
                String[] other = Reach.read(scenario, a -> {
                    List<String[]> all = Reach.choices(a);
                    String[] last = all.get(all.size() - 1);
                    return last[0].equals(Reach.field(a, "listPickerCurrent")) ? all.get(0) : last;
                });
                Keys.choose(scenario, other[0]);
                assertTrue(s[0] + ": its list stayed", Reach.waitFor(scenario, a -> !Keys.choicesOpen(a), 5_000));
                assertEquals(s[0], other[0], prefs.getString("set_" + s[1], null));
                String says = Keys.settingValue(scenario, row);
                assertTrue(s[0] + " says " + says + ", not " + other[2], says.contains(other[2]));
                assertTrue(s[0] + " lost the highlight", Reach.read(scenario, a -> row.isFocused()));
            }
        }
    }

    /**
     * ▲ and ▼ move the highlight at the first press also from a row that the list's edge cuts a little off. Prime time end's
     * list opened that way on a TV whose ✓ is a pixel taller than its letters, and the first ▼ did nothing (found 2026-12-30).
     */
    @Test
    public void aRowCutOffByTheEdgeStillMovesAtTheFirstPress() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.toSetting(scenario, "Prime time end");
            Keys.ok();
            assertTrue("no list", Reach.waitFor(scenario, a -> Keys.choicesOpen(a) && choices(a).getSelectedView() != null, 5_000));
            scenario.onActivity(a -> choices(a).setSelection(24)); // not the row with the ✓, whose height differs on some TVs
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            int high = Reach.read(scenario, a -> choices(a).getSelectedView().getHeight());
            for (int key : new int[]{KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP}) {
                boolean down = key == KeyEvent.KEYCODE_DPAD_DOWN;
                for (int out : new int[]{1, 20}) {
                    scenario.onActivity(a -> {
                        ListView list = choices(a);
                        int room = list.getHeight() - list.getListPaddingBottom() - list.getListPaddingTop();
                        list.setSelectionFromTop(24, down ? room - high + out : -out);
                    });
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    scenario.onActivity(a -> {
                        ListView list = choices(a);
                        View row = list.getSelectedView();
                        assertEquals("the row isn't cut off by the edge, so this checks nothing", out, down
                                ? row.getBottom() - (list.getHeight() - list.getListPaddingBottom()) : list.getListPaddingTop() - row.getTop());
                    });
                    Reach.press(key);
                    String how = (down ? "▼" : "▲") + " with " + out + " px cut off";
                    assertEquals(how, down ? 25 : 23, (int) Reach.read(scenario, a -> choices(a).getSelectedItemPosition()));
                    assertTrue(how + ": the row it is on now isn't whole", Reach.read(scenario, a -> {
                        View row = choices(a).getSelectedView();
                        return row.getTop() >= choices(a).getListPaddingTop() && row.getBottom() <= choices(a).getHeight() - choices(a).getListPaddingBottom();
                    }));
                }
            }
        }
    }

    private static ListView choices(MainActivity a) {
        return (ListView) Reach.field(a, "listPickerList");
    }

    /** Menu language: the whole screen is in the language chosen a moment later, and Settings is open again. */
    @Test
    public void anotherLanguageIsShownAtOnce() {
        prefs.edit().putString("set_lang", "en").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.toSetting(scenario, "Menu language");
            Keys.ok();
            Keys.choose(scenario, "de");
            assertTrue("never in German", Reach.waitFor(scenario, a -> {
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.SETTINGS) return ((Group) g).name().equals("Einstellungen");
                return false;
            }, 20_000));
            assertTrue("Settings isn't open again", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "settingsShowing"), 5_000));
        } finally {
            I18n.set("en"); // as this test's screen was; KeepDevice puts the viewer's own back
        }
    }

    /** Recently played says how many Recent lists, and Off leaves it empty; the ones not listed are only out of sight. */
    @Test
    public void recentListsAsManyAsTheSettingSays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Recents recents = (Recents) Reach.field(a, "recents");
                recents.clear();
                for (int i = 0; i < 7; i++) recents.add(Customs.make(false, "Recent " + i, "https://example.invalid/recent" + i, null));
            });
            Keys.open(scenario, Group.RECENT);
            for (int limit : new int[]{5, 0, 10}) {
                Keys.toSetting(scenario, "Recently played");
                Keys.ok();
                Keys.choose(scenario, String.valueOf(limit));
                assertTrue("with " + limit + " it lists " + Reach.read(scenario, a -> Reach.shown(a).size()),
                        Reach.waitFor(scenario, a -> Reach.shown(a).size() == Math.min(limit, 7), 5_000));
            }
        }
    }

    /** Hide region-locked TV channels takes those out of the list that is open, and brings them back. */
    @Test
    public void regionLockedChannelsGoAndComeBack() {
        Predicate<MainActivity> locked = a -> Reach.shown(a).stream().anyMatch(Channel::allGeoBlocked);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no region-locked channel to hide", Reach.waitFor(scenario, locked));
            Keys.toSetting(scenario, "Hide region-locked TV channels");
            Keys.ok();
            assertTrue("they are still listed", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && !locked.test(a), 10_000));
            Keys.ok();
            assertTrue("they never came back", Reach.waitFor(scenario, locked, 10_000));
        }
    }

    /** Settings' Sleep timer: the time chosen from its list runs, and Off stops it. */
    @Test
    public void theSleepTimerRunsFromSettings() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            View row = Keys.toSetting(scenario, "Sleep timer");
            Keys.ok();
            Keys.choose(scenario, "45");
            int left = Reach.read(scenario, a -> (int) Reach.call(a, "sleepMinutesLeft"));
            assertTrue("minutes left: " + left, left == 45 || left == 44);
            assertTrue("the row says " + Keys.settingValue(scenario, row), Keys.settingValue(scenario, row).matches(".*(45|44).*"));
            Keys.ok();
            Keys.choose(scenario, "0");
            assertEquals(0, (int) Reach.read(scenario, a -> (int) Reach.call(a, "sleepMinutesLeft")));
        }
    }

    /** What deletes something asks for OK twice: once does nothing, nor does once more after leaving the row; twice does it. */
    @Test
    public void clearingTakesTwoPresses() {
        prefs.edit().putString("groups", "[{\"name\":\"Clear test\",\"radio\":false,\"channels\":[]}]").commit();
        state.edit().putString("recentSearchesTv", "[\"news\"]").putString("recentSearchesRadio", "[\"jazz\"]").commit();
        Channel broken = Customs.make(false, "Clear test", "https://example.invalid/clear", null);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                ((Recents) Reach.field(a, "recents")).add(broken);
                ((Stats) Reach.field(a, "stats")).failed(broken);
            });
            twice(scenario, "Restore failed streams", a -> ((Stats) Reach.field(a, "stats")).recentlyFailed(broken));
            twice(scenario, "Delete all groups", a -> ((ChannelGroups) Reach.field(a, "channelGroups")).size() > 0);
            twice(scenario, "Clear recently played", a -> (int) Reach.call(a, "recentShown") > 0);
            twice(scenario, "Clear recent searches", a -> state.contains("recentSearchesTv") || state.contains("recentSearchesRadio"));
        }
    }

    private static void twice(ActivityScenario<MainActivity> scenario, String title, Predicate<MainActivity> there) {
        View row = Keys.toSetting(scenario, title);
        assertTrue(title + ": nothing to clear", Reach.read(scenario, there::test));
        Keys.ok();
        assertTrue(title + " after one press", Reach.read(scenario, there::test));
        assertEquals(I18n.t("Press OK again"), Keys.settingValue(scenario, row));
        Reach.press(KeyEvent.KEYCODE_BACK); // to the sections: the press doesn't count any more
        Keys.toSetting(scenario, title);
        Keys.ok();
        assertTrue(title + " after one press more, come back to it", Reach.read(scenario, there::test));
        Keys.ok();
        assertFalse(title + " after two presses", Reach.read(scenario, there::test));
    }
}
