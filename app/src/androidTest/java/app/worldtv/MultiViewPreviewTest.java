package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Owner (2026-12-17): BACK in multi-view goes back to the page it came from, and the preview keeps every stream,
 * side by side; nothing added is lost. OK on one of them in the list gives it the sound and opens multi-view full
 * screen again; OK on another channel plays it alone in the preview.
 */
@RunWith(AndroidJUnit4.class)
public class MultiViewPreviewTest {
    private Runnable putBack;

    @Before
    public void keepPlays() {
        putBack = Reach.keepPlays();
    }

    @After
    public void putBackPlays() {
        putBack.run();
    }

    @Test
    public void backKeepsEveryStreamInThePreview() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // From the list on screen, so OK can be pressed on them there.
            assertTrue("the list never filled", Reach.waitFor(scenario, a -> candidates(a).size() == 3));
            List<Channel> three = Reach.read(scenario, MultiViewPreviewTest::candidates);
            assertEquals(3, three.size());
            scenario.onActivity(a -> Reach.call(a, "play", three, 0, true));
            assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", three, 1));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));

            scenario.onActivity(a -> Reach.call(a, "backFromFullscreen"));
            assertTrue("the streams never settled in the preview", Reach.waitFor(scenario, a -> {
                for (Object pane : panes(a)) if (((View) Reach.field(pane, "box")).isLayoutRequested()) return false;
                return !(boolean) Reach.field(a, "fullscreen");
            }));
            scenario.onActivity(a -> {
                assertEquals("BACK lost a stream", 2, (int) Reach.field(a, "splitCount"));
                View slot = (View) Reach.field(a, "previewSlot");
                Rect preview = Reach.place(slot);
                Rect first = null;
                for (Object pane : panes(a)) {
                    View box = (View) Reach.field(pane, "box");
                    assertEquals("a stream isn't showing", View.VISIBLE, box.getVisibility());
                    Rect at = Reach.place(box);
                    assertTrue("a stream outside the preview: " + at + " in " + preview, preview.contains(at));
                    assertTrue("a stream fills the whole preview", at.width() < preview.width());
                    if (first == null) first = at;
                    else assertFalse("the streams lie on top of each other", Rect.intersects(first, at));
                    assertEquals("a stream's name shows over the preview", View.GONE, ((View) Reach.field(pane, "badge")).getVisibility());
                }
                assertEquals("the multi-view keys show over the list", View.GONE, ((View) Reach.field(a, "splitBar")).getVisibility());
                int heard = 0;
                for (Object pane : panes(a)) if ((boolean) Reach.field(pane, "audible")) heard++;
                assertEquals("one stream is heard", 1, heard);
            });

            // OK on the other stream's channel: it gets the sound, and multi-view opens full screen again.
            Reach.started(scenario);
            scenario.onActivity(a -> {
                Object other = panes(a)[0] == Reach.call(a, "active") ? panes(a)[1] : panes(a)[0];
                Channel c = (Channel) Reach.field(other, "channel");
                List<?> shown = (List<?>) Reach.field(a, "shown");
                int row = shown.indexOf(c);
                assertTrue("the channel isn't in the list", row >= 0);
                Reach.call(a, "onChannelClicked", row);
                assertTrue("OK didn't open full screen", (boolean) Reach.field(a, "fullscreen"));
                assertEquals(2, (int) Reach.field(a, "splitCount"));
                assertSame("the chosen stream didn't get the sound", other, Reach.call(a, "active"));
            });

            // Back again; OK on a channel not on screen plays it alone in the preview (owner, 2026-12-17).
            scenario.onActivity(a -> {
                Reach.call(a, "backFromFullscreen");
                List<?> shown = (List<?>) Reach.field(a, "shown");
                int row = shown.indexOf(three.get(2));
                assertTrue("the channel isn't in the list", row >= 0);
                Reach.call(a, "onChannelClicked", row);
                assertFalse("a new channel opened full screen", (boolean) Reach.field(a, "fullscreen"));
                assertEquals("the preview kept the other streams", 1, (int) Reach.field(a, "splitCount"));
                assertEquals("the preview doesn't play the chosen channel", three.get(2).key(),
                        ((Channel) Reach.field(Reach.call(a, "active"), "channel")).key());
            });
            scenario.onActivity(a -> Reach.call(a, "exitSplitScreen", true));
        }
    }

    /**
     * OK on the other stream before any has started opens nothing yet, but it has the sound: it is the one named under the preview, and
     * marked and checked in the list (review of 2026-12-31: all three stayed with the one before, the name also once it played).
     */
    @Test
    public void theOtherStreamIsNamedBeforeItHasStarted() throws Exception {
        try (java.net.ServerSocket server = PanePlayers.silent(); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the list never filled", Reach.waitFor(scenario, a -> !Reach.channelHolders(a).isEmpty()));
            List<Channel> two = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) two.add(PanePlayers.channel(server, "other" + i, "Other " + i, i + ".m3u8"));
            scenario.onActivity(a -> {
                Reach.call(a, "setResults", new java.util.ArrayList<Group>(), two, "");
                Reach.call(a, "play", two, 0, true);
                Reach.call(a, "addMultiViewStream", two, 1);
                Reach.call(a, "backFromFullscreen");
            });
            assertTrue("the rows never came", Reach.waitFor(scenario, a -> Reach.channelHolders(a).size() == 2 && !Reach.channelList(a).isLayoutRequested()));
            scenario.onActivity(a -> {
                assertEquals(2, (int) Reach.field(a, "splitCount"));
                int heard = (int) Reach.field(a, "splitActive"), other = 1 - heard;
                assertEquals("Other " + heard + " named, " + heard + " marked, " + heard + " checked", told(a));
                Reach.call(a, "onChannelClicked", other);
                assertFalse("it opened before it started", (boolean) Reach.field(a, "fullscreen"));
                assertEquals("it didn't get the sound", other, (int) Reach.field(a, "splitActive"));
                assertEquals("Other " + other + " named, " + other + " marked, " + other + " checked", told(a));
                Reach.call(a, "exitSplitScreen", true);
                PanePlayers.stop(a);
            });
        }
    }

    /** Which of the two is named under the preview, and marked and checked in the list. */
    private static String told(MainActivity a) {
        StringBuilder marked = new StringBuilder();
        for (java.util.Map.Entry<Integer, ?> row : Reach.channelHolders(a).entrySet()) {
            if (PlayingMark.on((android.widget.TextView) Reach.field(row.getValue(), "name"))) marked.append(row.getKey());
        }
        return ((android.widget.TextView) Reach.field(a, "nowName")).getText() + " named, " + marked + " marked, " + Reach.channelList(a).getCheckedItemPosition() + " checked";
    }

    /** Three channels of the list on screen that play at once, one stream each. */
    private static List<Channel> candidates(MainActivity a) {
        List<Channel> out = new java.util.ArrayList<>();
        for (Object o : (List<?>) Reach.field(a, "shown")) {
            Channel c = (Channel) o;
            if (out.size() < 3 && c.sources.size() == 1 && Reach.unblocked(c)) out.add(c);
        }
        return out;
    }

    private static Object[] panes(MainActivity a) {
        Object[] all = (Object[]) Reach.field(a, "panes");
        int n = (int) Reach.field(a, "splitCount");
        Object[] shown = new Object[n];
        System.arraycopy(all, 0, shown, 0, n);
        return shown;
    }
}
