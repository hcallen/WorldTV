package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/** Start-up → Play the preview at start (owner, 2026-12-29: "turn off/on the playing preview for start"). */
@RunWith(AndroidJUnit4.class)
public class StartPreviewDeviceTest {
    private Runnable putBack;
    private String left;

    @Before
    public void keep() {
        Runnable played = Reach.keepPlays(), set = Reach.keep(Reach.prefs("worldtv"), "set_startMode", "set_startPreview");
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack = () -> {
            played.run();
            set.run();
            Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit();
        };
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putBoolean("radioMode", false).remove("set_startMode").remove("set_startPreview").commit();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Plays a channel in the preview or in full screen, and leaves WorldTV with it playing. */
    private void leavePlaying(boolean full) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> {
                Channel c = Reach.channels(a, x -> true, 1).get(0);
                left = c.key();
                Reach.call(a, "play", Collections.singletonList(c), 0, full);
            });
        }
    }

    /** Starts WorldTV anew with these settings. @return the key of the channel it plays, or null; checks how it shows it */
    private String startsWith(String preview, String startIn, boolean full) {
        Reach.prefs("worldtv").edit().putString("set_startPreview", preview).putString("set_startMode", startIn).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            return Reach.read(scenario, a -> {
                assertEquals("full screen", full, (boolean) Reach.field(a, "fullscreen"));
                Channel c = (Channel) Reach.call(a, "current");
                return c == null ? null : c.key();
            });
        }
    }

    @Test
    public void offNothingPlaysInThePreviewAtStart() {
        leavePlaying(false);
        assertNull("where it was left", startsWith("off", "left", false));
        leavePlaying(false);
        assertNull("in TV", startsWith("off", "tv", false));
        leavePlaying(false);
        assertNull("in TV's groups", startsWith("off", "tvGroups", false));
    }

    @Test
    public void onTheLastChannelPlaysAsBefore() {
        leavePlaying(false);
        assertEquals("where it was left", left, startsWith("on", "left", false));
        leavePlaying(false);
        assertEquals("in TV", left, startsWith("on", "tv", false));
    }

    @Test
    public void offFullScreenStillComesBack() {
        leavePlaying(true);
        assertEquals(left, startsWith("off", "left", true));
    }

    /** Leaves WorldTV with a channel playing, in memory as TVs keep it, and comes back. @return whether it is paused then */
    private boolean pausedOnReturn(String preview, boolean full) {
        Reach.prefs("worldtv").edit().putString("set_startPreview", preview).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, x -> true, 1), 0, full));
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            return Reach.read(scenario, a -> {
                assertNotNull("the channel is gone", Reach.call(a, "current"));
                android.widget.TextView says = (android.widget.TextView) Reach.field(Reach.call(a, "active"), "status");
                if (!(boolean) Reach.field(a, "paused")) return false;
                assertEquals("Select a channel", says.getText().toString());
                Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                assertEquals("Play doesn't carry on", false, (boolean) Reach.field(a, "paused"));
                assertNotNull("nothing is loaded", Reach.field(Reach.call(a, "active"), "player"));
                assertTrue("the text stays over the picture", !says.getText().toString().equals("Select a channel"));
                return true;
            });
        }
    }

    /** Found by the review of 2026-12-29: a TV keeps WorldTV in memory, and coming back played the preview again. */
    @Test
    public void offComingBackLeavesThePreviewPaused() {
        assertTrue("it plays again", pausedOnReturn("off", false));
        Reach.startOnTheMenu();
        assertEquals("full screen plays on", false, pausedOnReturn("off", true));
        Reach.startOnTheMenu();
        assertEquals("on, it plays again", false, pausedOnReturn("on", false));
    }

    /** Built anew by Android (another language, a restored backup), the screen goes on playing. */
    @Test
    public void offAScreenBuiltAnewGoesOnPlaying() {
        Reach.prefs("worldtv").edit().putString("set_startPreview", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, x -> true, 1), 0, false));
            scenario.recreate();
            Reach.opened(scenario);
            assertNotNull("it stopped", Reach.read(scenario, a -> Reach.call(a, "current")));
        }
    }

    /** Found by the review of 2026-12-29: another menu language then started the preview that coming back had left paused. */
    @Test
    public void offAPausedPreviewStaysSoWhenTheScreenIsBuiltAnew() {
        Reach.prefs("worldtv").edit().putString("set_startPreview", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channels(a, c -> true, 1).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.channels(a, x -> true, 1), 0, false));
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            assertTrue("coming back didn't pause it", Reach.read(scenario, a -> (boolean) Reach.field(a, "paused")));
            scenario.onActivity(a -> Reach.set(a, "pausedByPlayer", true)); // whoever paused it (review, 2026-12-29)
            scenario.recreate();
            Reach.opened(scenario);
            assertNull("it plays", Reach.read(scenario, a -> Reach.call(a, "current")));
        }
    }
}
