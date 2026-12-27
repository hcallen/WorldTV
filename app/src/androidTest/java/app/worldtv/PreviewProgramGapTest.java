package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The program on now under the preview keeps up by itself (found 2026-12-26): it comes when a gap in the listings ends
 * (it stayed away for good), and is brought up to date when WorldTV comes back to the screen. A real channel of the real
 * Guide, with its listings in memory replaced by ones whose times are known. It is paused meanwhile: a stream that starts
 * or changes writes the line again too, which would hide that nothing else did.
 */
@RunWith(AndroidJUnit4.class)
public class PreviewProgramGapTest {
    private Runnable plays, settings, state;

    @Before
    public void keep() {
        plays = Reach.keepPlays();
        settings = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang", "set_autoUpdates");
        state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory");
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putString("set_autoUpdates", "off").commit(); // no pop-up over the preview
    }

    @After
    public void restore() {
        plays.run();
        settings.run();
        state.run();
    }

    @Test
    public void theLineComesAfterAGapAndIsUpToDateOnTheWayBack() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("no row of the Guide has a program on now and a single stream", Reach.waitFor(scenario, a -> {
                List<Channel> rows = Reach.guideChannels(a);
                for (int i = 0; i < rows.size(); i++) {
                    Channel c = rows.get(i);
                    if (c.sources.size() != 1 || !Reach.unblocked(c)) continue; // it can't go over to a stream with other listings
                    if (Guide.now((Guide.Program[]) Reach.call(a, "guidePrograms", i), System.currentTimeMillis()) == null) continue;
                    Reach.call(a, "playFromGuide", i); // in the preview
                    return true;
                }
                return false;
            }, 120_000));
            scenario.onActivity(a -> Reach.call(a, "hideGuide"));
            assertTrue("the preview never said what is on", Reach.waitFor(scenario, a -> line(a).isShown() && line(a).length() > 0));
            assertTrue("the preview never played", Reach.waitFor(scenario, a -> (boolean) Reach.call(Reach.call(a, "active"), "running"), 60_000));
            scenario.onActivity(a -> {
                Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PAUSE);
                assertTrue("not paused", (boolean) Reach.field(a, "paused"));
            });
            assertTrue("guides are still being loaded", Reach.waitFor(scenario, a -> ((Set<?>) Reach.field(guide(a), "pending")).isEmpty(), 120_000));

            long[] starts = {0};
            Guide.Program[] next = {null};
            scenario.onActivity(a -> {
                long now = System.currentTimeMillis();
                starts[0] = now + 6_000;
                list(a, next[0] = new Guide.Program(starts[0], now + 3_600_000, "After the gap", "What it is about."));
                Reach.call(a, "showPreviewProgram");
                assertEquals("in a gap the line should take no room", View.GONE, line(a).getVisibility());
            });
            boolean came = Reach.waitFor(scenario, a -> says(a, "After the gap"), 15_000);
            assertTrue("the line never came when the gap ended: " + Reach.read(scenario, PreviewProgramGapTest::state), came);
            assertTrue("it came before its program started", System.currentTimeMillis() >= starts[0]);
            scenario.onActivity(a -> listed(a, next[0]));

            scenario.moveToState(Lifecycle.State.CREATED);
            scenario.onActivity(a -> {
                long now = System.currentTimeMillis();
                list(a, next[0] = new Guide.Program(now - 60_000, now + 3_600_000, "While away", "What it is about."));
                assertFalse("told while off screen", line(a).getText().toString().startsWith("While away"));
            });
            assertFalse("off screen the line still waits for its next program", Reach.read(scenario, a -> Reach.waitsToRun(a, "previewProgramBoundary")));
            scenario.moveToState(Lifecycle.State.RESUMED);
            assertTrue("back on screen, the line still told of the program before", Reach.waitFor(scenario, a -> says(a, "While away"), 5_000));
            scenario.onActivity(a -> {
                listed(a, next[0]);
                PanePlayers.stop(a);
            });
        }
    }

    /** What the line depends on, for a failure's message. */
    private static String state(MainActivity a) {
        Object pane = Reach.call(a, "active");
        Channel c = (Channel) Reach.field(pane, "channel");
        Guide.Program on = (Guide.Program) Reach.call(a, "programNow", pane);
        return "line \"" + line(a).getText() + "\", visibility " + line(a).getVisibility() + ", shown " + line(a).isShown()
                + "; name shown " + ((View) Reach.field(a, "nowName")).isShown() + "; page over it " + Reach.call(a, "anyOverlayShowing")
                + "; full screen " + Reach.field(a, "fullscreen") + "; streams " + c.sources.size() + ", playing " + Reach.field(pane, "sourceIndex")
                + "; guides " + refs(a).size() + "; on now " + (on == null ? null : on.title);
    }

    private static boolean says(MainActivity a, String title) {
        return line(a).isShown() && line(a).getText().toString().startsWith(title);
    }

    private static TextView line(MainActivity a) {
        return (TextView) Reach.field(a, "nowProgram");
    }

    private static Guide guide(MainActivity a) {
        return (Guide) Reach.field(a, "guide");
    }

    private static List<Guide.Ref> refs(MainActivity a) {
        Channel playing = (Channel) Reach.field(Reach.call(a, "active"), "channel");
        List<Guide.Ref> refs = new java.util.ArrayList<>(guide(a).refs(playing.id));
        String feed = playing.sources.get(0).feed;
        refs.removeIf(r -> !r.feed.equals(feed == null ? "" : feed));
        assertFalse("the stream has no guide", refs.isEmpty());
        return refs;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Guide.Program[]>> schedules(MainActivity a) {
        return (Map<String, Map<String, Guide.Program[]>>) Reach.field(guide(a), "schedules");
    }

    /**
     * Makes this the only program of what plays, in every guide of its stream; it needs a description, as without one
     * there is no line. Put there as the Guide itself puts a file it has just read, so none is due and nothing is loaded
     * over it ({@link #listed} checks that).
     */
    private static void list(MainActivity a, Guide.Program program) {
        for (Guide.Ref ref : refs(a)) {
            Map<String, Guide.Program[]> was = schedules(a).get(ref.file), file = was == null ? new HashMap<>() : new HashMap<>(was);
            file.put(ref.id, new Guide.Program[]{program});
            guide(a).put(ref.file, file, System.currentTimeMillis(), guide(a).aheadMs());
        }
    }

    private static void listed(MainActivity a, Guide.Program program) {
        for (Guide.Ref ref : refs(a)) {
            assertSame("a guide was loaded over the test's own", program, schedules(a).get(ref.file).get(ref.id)[0]);
        }
    }
}
