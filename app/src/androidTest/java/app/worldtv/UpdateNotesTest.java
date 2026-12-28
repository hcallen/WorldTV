package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The release notes in the Update available pop-up (owner, 2026-12-25): too long for it, they move up through it by
 * themselves until their last line shows, three times at most, then rest at their start; ▲ and ▼ still move them by
 * hand. The real pop-up, with notes made a line or so too long for this screen so that three times take seconds.
 */
@RunWith(AndroidJUnit4.class)
public class UpdateNotesTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu(); // nothing under the preview: the notes go by the clock, each look must get its turn at once
    }

    private static UpdateRelease release(int lines) throws Exception {
        StringBuilder notes = new StringBuilder("WorldTV 99.0.0 has more to read");
        for (int i = 2; i <= lines; i++) notes.append("\n- Line ").append(i).append(" of these notes");
        return UpdateRelease.parse(new JSONObject().put("tag_name", "v99.0.0").put("assets", new JSONArray()).put("body", notes.toString()));
    }

    private static void show(ActivityScenario<MainActivity> scenario, int lines) throws Exception {
        UpdateRelease release = release(lines);
        scenario.onActivity(a -> {
            Reach.set(a, "updateRelease", release);
            Reach.call(a, "showUpdatePopup");
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertTrue("the pop-up didn't open", Reach.read(scenario, a -> ((View) Reach.field(a, "updatePopup")).getVisibility() == View.VISIBLE));
    }

    private static void close(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            Reach.call(a, "hideUpdatePopup");
            Reach.set(a, "updateRelease", null);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** How many pixels the notes are taller than their window in the pop-up. */
    private static int over(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((View) Reach.field(a, "updateNotes")).getHeight() - ((View) Reach.field(a, "updateNotesScroll")).getHeight());
    }

    private static int scrolled(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((View) Reach.field(a, "updateNotesScroll")).getScrollY());
    }

    private static String title(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((TextView) Reach.field(a, "updateNotesTitle")).getText().toString());
    }

    /** Opens the pop-up with the fewest lines of notes that don't fit it on this screen; returns how many. */
    private static int showJustTooLong(ActivityScenario<MainActivity> scenario) throws Exception {
        for (int lines = 4; lines < 80; lines++) {
            show(scenario, lines);
            if (over(scenario) > 0) return lines;
            close(scenario);
        }
        throw new AssertionError("80 lines of notes fit the pop-up");
    }

    @Test
    public void notesTooLongMoveUpByThemselvesThreeTimesThenRest() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.waitForUpdateCheck(scenario);
            try {
                int lines = showJustTooLong(scenario);
                long shown = SystemClock.uptimeMillis();
                int over = over(scenario), line = Reach.read(scenario, a -> ((TextView) Reach.field(a, "updateNotes")).getLineHeight());
                assertTrue(lines + " lines: " + over + " px too long, more than two lines of " + line, over > 0 && over <= 2 * line);
                assertTrue("the title doesn't say they can be moved by hand: " + title(scenario), title(scenario).endsWith("▲ ▼"));
                assertEquals("they start at their first line", 0, scrolled(scenario));
                SystemClock.sleep(1500);
                assertEquals("they wait there first, to be read", 0, scrolled(scenario));
                // A pass: 3 s at the start, 2.5 s a line, 6 s at the end. Two lines at most here: 14 s at most.
                int arrivals = 0, last = 0, highest = 0;
                long until = shown + 3 * 14_000 + 6_000;
                long lastArrival = 0;
                while (SystemClock.uptimeMillis() < until) {
                    int now = scrolled(scenario);
                    assertTrue("past their last line: " + now + " of " + over, now >= 0 && now <= over);
                    if (now == over && last < over) {
                        arrivals++;
                        lastArrival = SystemClock.uptimeMillis();
                    }
                    if (now < last) assertEquals("they go back to their start in one go, never down line by line", 0, now);
                    highest = Math.max(highest, now);
                    last = now;
                    SystemClock.sleep(40);
                }
                assertEquals("their last line never showed", over, highest);
                assertEquals("times they went by", 3, arrivals);
                assertTrue("still going after three times", SystemClock.uptimeMillis() - lastArrival > 5_500);
                assertEquals("at rest they are at their start", 0, scrolled(scenario));
                assertFalse("still ticking at rest", ticking(scenario));
            } finally {
                close(scenario);
            }
        }
    }

    /** Watches the notes for ms: "" when they stay at px all that time, else where they were seen instead. */
    private static String movedFrom(ActivityScenario<MainActivity> scenario, int px, long ms) {
        for (long until = SystemClock.uptimeMillis() + ms; SystemClock.uptimeMillis() < until; SystemClock.sleep(100)) {
            int now = scrolled(scenario);
            if (now != px) return "at " + now + ", not " + px;
        }
        return "";
    }

    /** Whether the notes' mover has a turn waiting: its timer runs. */
    private static boolean ticking(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            View scroll = (View) Reach.field(a, "updateNotesScroll");
            return scroll.getHandler() != null && scroll.getHandler().hasCallbacks((Runnable) Reach.field(a, "updateNotesMover"));
        });
    }

    @Test
    public void notesThatFitStayWhereTheyAre() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.waitForUpdateCheck(scenario);
            try {
                show(scenario, 3);
                assertTrue("three lines don't fit", over(scenario) <= 0);
                assertEquals("Release notes", title(scenario));
                SystemClock.sleep(4_000); // past the wait at the start
                assertEquals(0, scrolled(scenario));
                assertFalse("a timer runs for notes that fit", ticking(scenario));
            } finally {
                close(scenario);
            }
        }
    }

    /** ▲ and ▼ take over: the notes stay where they are put. Closed, nothing runs; opened again, they start over. */
    @Test
    public void theArrowsTakeOverAndClosingStopsThem() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.waitForUpdateCheck(scenario);
            try {
                int lines = showJustTooLong(scenario);
                int over = over(scenario);
                assertTrue("they never set off", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "updateNotesScroll")).getScrollY() > 0, 6_000));
                Reach.press(KeyEvent.KEYCODE_DPAD_UP);
                assertEquals("▲ didn't bring them back to their start", 0, scrolled(scenario));
                assertFalse("they go on by themselves after ▲", ticking(scenario));
                // By themselves they would show their end for 2.5 s within any 8 s (a pass is 5.5 s and their way up).
                assertEquals("they moved again after ▲", "", movedFrom(scenario, 0, 8_000));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertEquals("▼ didn't show their end", over, scrolled(scenario));
                assertEquals("they moved again after ▼", "", movedFrom(scenario, over, 4_000)); // they would be back at their start

                // The screen goes (the TV's screen saver, Home) and comes back: they are where they were put.
                scenario.moveToState(Lifecycle.State.CREATED);
                assertFalse("a timer runs off screen", ticking(scenario));
                scenario.moveToState(Lifecycle.State.RESUMED);
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue("the pop-up closed", Reach.read(scenario, a -> ((View) Reach.field(a, "updatePopup")).getVisibility() == View.VISIBLE));
                assertEquals("back on screen, they left where they were put", "", movedFrom(scenario, over, 4_000));
                assertFalse("back on screen, they go by themselves again", ticking(scenario));

                // Closed with the notes at their end: nothing runs; open again, they are at their start and set off.
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertFalse("BACK didn't close it", Reach.read(scenario, a -> ((View) Reach.field(a, "updatePopup")).getVisibility() == View.VISIBLE));
                assertFalse("a timer runs with the pop-up closed", ticking(scenario));
                show(scenario, lines);
                assertEquals("opened again, they aren't at their start", 0, scrolled(scenario));
                assertTrue("opened again, they never set off", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "updateNotesScroll")).getScrollY() > 0, 6_000));

                // Not moved by hand, they stop while the screen is gone and start over when it is back.
                scenario.moveToState(Lifecycle.State.CREATED);
                assertFalse("a timer runs off screen while they moved", ticking(scenario));
                scenario.moveToState(Lifecycle.State.RESUMED);
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertEquals("back on screen, they wait at their start again", "", movedFrom(scenario, 0, 1_500));
                assertTrue("back on screen, they never set off", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "updateNotesScroll")).getScrollY() > 0, 6_000));
                scenario.onActivity(a -> Reach.call(a, "hideUpdatePopup")); // closed while they move
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertFalse("a timer runs with the pop-up closed while they moved", ticking(scenario));
            } finally {
                close(scenario);
            }
        }
    }
}
