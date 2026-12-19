package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Owner (2026-12-18): a setting turns off checking for updates automatically. Off, starting WorldTV asks GitHub
 * nothing (the check 4 seconds after the start doesn't run); Check for updates still does, when chosen.
 */
@RunWith(AndroidJUnit4.class)
public class AutoUpdateCheckTest {
    private Runnable putBack;

    @Before
    public void keepTheSetting() {
        Reach.startOnTheMenu();
        putBack = Reach.keep(Reach.prefs("worldtv"), "set_autoUpdates");
    }

    @After
    public void putTheSettingBack() {
        putBack.run();
    }

    @Test
    public void offStartingWorldTvChecksNothingAndTheButtonStillDoes() {
        Reach.prefs("worldtv").edit().putString("set_autoUpdates", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            SystemClock.sleep(7_000); // well past the 4 seconds after which it would check
            assertEquals("it checked at the start", "idle", state(scenario));
            scenario.onActivity(a -> Reach.call(a, "checkOrInstallUpdate"));
            assertTrue("Check for updates did nothing", Reach.waitFor(scenario, a -> !"idle".equals(state(a))));
        }
    }

    @Test
    public void onByDefaultStartingWorldTvChecks() {
        Reach.prefs("worldtv").edit().remove("set_autoUpdates").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue("it never checked at the start", Reach.waitFor(scenario, a -> !"idle".equals(state(a)), 15_000));
        }
    }

    private static String state(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, AutoUpdateCheckTest::state);
    }

    private static String state(MainActivity a) {
        return Reach.field(a, "updateState").equals(Reach.field(a, "UPDATE_IDLE")) ? "idle" : "not idle";
    }
}
