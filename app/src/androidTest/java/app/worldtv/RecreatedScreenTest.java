package app.worldtv;

import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * Another menu language, a restored backup and a sync make WorldTV's screen anew. The one before must go: until
 * 2026-12-28 each stayed in memory whole (some 8 MB) and followed every key press as well.
 */
@RunWith(AndroidJUnit4.class)
public class RecreatedScreenTest {
    @Test
    public void theScreenBeforeIsLetGoOf() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            List<WeakReference<MainActivity>> before = new ArrayList<>();
            List<Object> watches = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                scenario.onActivity(a -> {
                    before.add(new WeakReference<>(a));
                    watches.add(Reach.field(a, "prefsWatch"));
                });
                scenario.recreate();
            }
            // Android keeps the last write and those who listened to it until the next one: they mustn't hold a screen.
            for (Object watch : watches) assertNull("a closed screen's listener still holds it", Reach.field(watch, "changed"));
            scenario.onActivity(a -> assertNotSame("the screen wasn't made anew", before.get(2).get(), a));
            int left = 3;
            for (long end = SystemClock.uptimeMillis() + 20_000; left > 0 && SystemClock.uptimeMillis() < end; ) {
                Runtime.getRuntime().gc();
                System.runFinalization();
                SystemClock.sleep(500);
                left = inMemory(before);
            }
            assertTrue(left + " of the 3 screens before are still in memory", left == 0);
        }
    }

    /** In a method of its own, so the loop above never holds a screen itself. */
    private static int inMemory(List<WeakReference<MainActivity>> screens) {
        int left = 0;
        for (WeakReference<MainActivity> screen : screens) if (screen.get() != null) left++;
        return left;
    }
}
