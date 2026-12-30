package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

/** Syncing with another TV, as far as the remote goes: the question another TV asks, and choosing a TV here. No other TV is asked anything. */
@RunWith(AndroidJUnit4.class)
public class SyncQuestionKeysTest {
    @Before
    public void onTheMenu() {
        Reach.startOnTheMenu();
    }

    private static boolean asking(MainActivity a) {
        return (boolean) Reach.call(a, "syncQuestionShowing");
    }

    /** OK alone and BACK decline, for either question; only ◀ and then OK allows. The highlight goes back to where it was. */
    @Test
    public void onlyLeftAndOkAllowsAnotherTv() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no list", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0 && Reach.channelList(a).hasFocus()));
            for (boolean offer : new boolean[]{true, false}) {
                for (int[] keys : new int[][]{{KeyEvent.KEYCODE_DPAD_CENTER}, {KeyEvent.KEYCODE_BACK}, {KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_CENTER}}) {
                    TvSync.Question q = new TvSync.Question(offer, "Test TV");
                    scenario.onActivity(a -> {
                        Reach.call(a, "showSyncQuestion", q);
                        assertTrue("no question", asking(a));
                    });
                    for (int key : keys) {
                        assertFalse("answered before the last key", q.settled());
                        Reach.press(key);
                    }
                    assertTrue("the question stayed", Reach.waitFor(scenario, a -> !asking(a), 5_000));
                    assertEquals("allowed, offer " + offer + ", keys " + keys.length, keys.length == 2, q.close());
                    assertTrue("the highlight isn't back in the list", Reach.read(scenario, a -> Reach.channelList(a).hasFocus()));
                }
            }
        }
    }

    /** OK on a TV that was found asks which way to copy, and starts on Cancel: a second quick OK starts nothing. */
    @Test
    public void choosingATvStartsOnCancel() {
        TvSync.Peer peer = new TvSync.Peer();
        peer.id = "test";
        peer.name = "Test TV";
        peer.model = "Test model";
        peer.version = "1";
        peer.ip = "192.0.2.1"; // an address that is nobody's
        peer.port = 9;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            View row = Keys.toSetting(scenario, "Sync with another TV");
            scenario.onActivity(a -> {
                Reach.call(a, "showSyncPeers", Collections.singletonList(peer), null, row);
                assertTrue("the TV isn't named", Reach.choices(a).get(0)[1].contains("Test TV"));
                assertEquals("then Scan again", "again", Reach.choices(a).get(1)[0]);
            });
            Keys.ok();
            assertTrue("OK should ask which way", Reach.waitFor(scenario, a -> Keys.choicesOpen(a) && Reach.choices(a).get(0)[0].equals("copy"), 5_000));
            assertEquals("send", Reach.read(scenario, a -> Reach.choices(a).get(1)[0]));
            Keys.ok();
            assertTrue("a second OK should close it", Reach.waitFor(scenario, a -> !Keys.choicesOpen(a), 5_000));
            assertNull("a second OK started a sync", Reach.read(scenario, a -> Reach.field(a, "syncCall")));
            assertTrue("the highlight isn't back on the setting", Reach.read(scenario, a -> row.isFocused()));
        }
    }
}
