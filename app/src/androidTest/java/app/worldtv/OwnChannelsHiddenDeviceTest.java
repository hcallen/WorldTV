package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Logs saved before own channels were hidden (owner, 2026-12-29), where a line has only the name of one. */
@RunWith(AndroidJUnit4.class)
public class OwnChannelsHiddenDeviceTest {
    @Test
    public void aNameAloneIsKnownFromTheSavedOwnChannels() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.SharedPreferences saved = Stores.open(app).custom;
        String before = saved.getString(Stores.CUSTOM, null);
        Runnable logsBack = Reach.ownLogs();
        File dir = Reach.logFolder(), old = new File(dir, "session-1.txt");
        Channel own = Customs.make(false, "Harbour camera", "http://127.0.0.1:9/live.m3u8", null);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue(saved.edit().putString(Stores.CUSTOM, new JSONArray().put(own.toJson()).toString()).commit());
            assertTrue(dir.isDirectory() || dir.mkdirs());
            try (FileOutputStream out = new FileOutputStream(old)) {
                out.write("10:02\tPlays after 900 ms  [Channel: Harbour camera]\n".getBytes(StandardCharsets.UTF_8));
            }
            new File(dir, "cleaned").delete(); // as after an update
            java.lang.reflect.Method hide = Diagnostics.class.getDeclaredMethod("hideOwn");
            hide.setAccessible(true);
            hide.invoke(null);
            try (FileInputStream in = new FileInputStream(old)) {
                assertEquals("10:02\tPlays after 900 ms  [Own channel · Code: " + own.id.substring(7, 11) + "]\n",
                        new String(Util.readStart(in, 1000), StandardCharsets.UTF_8));
            }
        } finally {
            logsBack.run();
            android.content.SharedPreferences.Editor e = saved.edit();
            if (before == null) e.remove(Stores.CUSTOM);
            else e.putString(Stores.CUSTOM, before);
            e.commit();
        }
    }
}
