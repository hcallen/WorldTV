package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;

import java.io.File;

/** The tests leave the app as they found it ({@link KeepDevice}): the first test makes a mess, the second finds none. */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class KeepDeviceTest {
    private static java.util.Map<String, ?> settings, state;

    @Test
    public void aTestLeavesTheWebsiteOpenAndAnotherLanguage() {
        settings = Reach.prefs("worldtv").getAll();
        state = Reach.prefs("worldtv_state").getAll();
        SharedPreferences prefs = Reach.prefs("worldtv");
        boolean radio = prefs.getBoolean("radioMode", false);
        prefs.edit().putString("set_lang", "el").putString("webBrowsers", "[]").putBoolean("radioMode", !radio).commit();
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            Reach.websitePort(scenario);
            assertTrue("logged in the app's own folder: " + Reach.logFolder(), Reach.logFolder().equals(KeepDevice.logs));
        }
        assertFalse(settings.equals(prefs.getAll()));
        assertTrue("nothing to put back were the run cut off",
                new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir(), "before-the-tests").exists());
    }

    @Test
    public void theNextFindsTheDeviceAsItWas() {
        org.junit.Assume.assumeNotNull(settings); // the first one didn't run
        assertEquals(settings, Reach.prefs("worldtv").getAll());
        assertEquals(state, Reach.prefs("worldtv_state").getAll());
        String lang = Reach.prefs("worldtv").getString("set_lang", "auto");
        String said = I18n.t("Settings");
        I18n.set(lang);
        assertEquals("still in the other language", I18n.t("Settings"), said);
    }
}
