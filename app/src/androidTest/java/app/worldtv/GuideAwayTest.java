package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ComponentCallbacks2;
import android.os.Handler;
import android.widget.ListView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** The Guide with the real catalog and guides, when WorldTV goes out of sight and when its guides are due again. */
@RunWith(AndroidJUnit4.class)
public class GuideAwayTest {
    private static final long HOUR = 60 * 60 * 1000L;

    @Before
    public void fromTheMenu() {
        Reach.startOnTheMenu();
    }

    /**
     * HOME or the screensaver while the Guide is open: the TV tells WorldTV it may free memory. Coming back, the
     * Guide still lists the same channels, with the highlight on the same row (it used to come back empty, the
     * highlight on the filters).
     */
    @Test
    public void comingBackFindsTheGuideAsItWasLeft() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            AtomicReference<String> before = new AtomicReference<>();
            scenario.onActivity(a -> {
                ListView list = (ListView) Reach.field(a, "guideList");
                list.requestFocus();
                list.setSelection(3);
                before.set(Reach.guideChannels(a).size() + " rows, on " + Reach.guideChannels(a).get(3).key());
            });
            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.onActivity(a -> a.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN));
            scenario.moveToState(Lifecycle.State.RESUMED);
            scenario.onActivity(a -> {
                ListView list = (ListView) Reach.field(a, "guideList");
                int row = list.getSelectedItemPosition();
                assertEquals(before.get(), Reach.guideChannels(a).size() + " rows, on "
                        + (row >= 0 ? Reach.guideChannels(a).get(row).key() : "nothing"));
                assertTrue("the highlight left the list", list.hasFocus());
                Reach.call(a, "hideGuide");
            });
        }
    }

    /**
     * A guide file due to be downloaded again keeps its rows: the Guide's tick asks for it, and it updates them when
     * it arrives, without filling the whole Guide again every 30 seconds until every file has come. The file is one
     * no row on screen uses: those rows would ask for it themselves as they are drawn.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void aGuideDueAgainIsAskedForWithoutFillingTheGuideAgain() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            AtomicReference<String> file = new AtomicReference<>();
            int[] fills = new int[2];
            long now = System.currentTimeMillis();
            scenario.onActivity(a -> {
                Object guide = Reach.field(a, "guide");
                Map<Channel, Guide.Ref> refs = (Map<Channel, Guide.Ref>) Reach.field(a, "guideRefs");
                ListView list = (ListView) Reach.field(a, "guideList");
                java.util.Set<String> onScreen = new java.util.HashSet<>();
                for (int i = list.getFirstVisiblePosition(); i <= list.getLastVisiblePosition(); i++) {
                    onScreen.add(refs.get(Reach.guideChannels(a).get(i)).file);
                }
                Guide.Ref ref = null;
                for (Guide.Ref r : refs.values()) if (!onScreen.contains(r.file)) ref = r;
                assertTrue("every guide file is used by a row on screen", ref != null);
                file.set(ref.file);
                Object programs = ((Map<String, ?>) Reach.field(guide, "schedules")).get(ref.file);
                Reach.call(guide, "put", ref.file, programs, now - 7 * HOUR, Reach.call(guide, "aheadMs")); // due again
                assertTrue((boolean) Reach.call(guide, "fileNeedsCheck", ref.file, now));
                fills[0] = (int) Reach.field(a, "guideFillCount");
                Runnable tick = (Runnable) Reach.field(a, "guideTick");
                tick.run();
                fills[1] = (int) Reach.field(a, "guideFillCount");
                // The tick it set for 30 s on: while this waits for the file, only what this test did counts.
                ((Handler) Reach.field(a, "ui")).removeCallbacks(tick);
            });
            assertEquals("the Guide was filled again for a file due again", fills[0], fills[1]);
            assertTrue("the file due again was never asked for", Reach.waitFor(scenario, a -> {
                Long at = ((Map<String, Long>) Reach.field(Reach.field(a, "guide"), "loadedAt")).get(file.get());
                return at != null && at > now - 7 * HOUR;
            }, 60_000));
            scenario.onActivity(a -> {
                assertEquals("filled again when it arrived", fills[0], (int) Reach.field(a, "guideFillCount"));
                Reach.call(a, "hideGuide");
            });
        }
    }
}
