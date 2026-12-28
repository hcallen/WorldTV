package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Full screen's channel info names the channel by its name alone: no number of its entry in the list in front
 * (owner, 2026-12-28: "you can remove the entry number from the screen overlay"; until then "2    Name" for the
 * second of the list it was started from).
 */
@RunWith(AndroidJUnit4.class)
public class ChannelInfoDeviceTest {
    /** What the info's first line says, without the mark of a channel that is in a group. */
    private static String named(MainActivity a) {
        assertTrue("the channel's info isn't up", ((View) Reach.field(a, "infoBar")).isShown());
        return ((TextView) Reach.field(a, "infoName")).getText().toString().replace("   📁", "");
    }

    @Test
    public void theChannelsNameHasNoEntryNumberInFront() {
        Runnable putBack = Reach.keepPlays(), settings = Reach.keep(Reach.prefs("worldtv"), "set_infoSecs");
        Reach.prefs("worldtv").edit().putString("set_infoSecs", "10").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> three = Reach.playFullScreen(scenario, 3); // the first of a list of three
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                assertEquals(three.get(0).name, named(a));
            });
            scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "zap", 1)); // ▼: the second
            assertTrue("the next channel never came", Reach.waitFor(scenario, a -> ((Channel) Reach.field(Reach.call(a, "active"), "channel")) == three.get(1)));
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                assertEquals(three.get(1).name, named(a));
            });
            Reach.exitFullScreen(scenario);
        } finally {
            settings.run();
            putBack.run();
        }
    }
}
