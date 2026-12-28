package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Owner (2026-12-18): OK on a channel with several streams lists them; Hold OK on one there adds that stream to a
 * group, as Hold OK on a channel with one stream does. Real catalog channels; the groups are put back afterwards.
 */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class StreamGroupsTest {
    private static String title(MainActivity a) {
        return ((TextView) Reach.field(a, "listPickerTitle")).getText().toString();
    }

    private static ListView list(MainActivity a) {
        return (ListView) Reach.field(a, "listPickerList");
    }

    /** Presses BACK and waits until the list of choices shows this title, or (null) is closed. */
    private static void backTo(ActivityScenario<MainActivity> scenario, String title) {
        Reach.press(android.view.KeyEvent.KEYCODE_BACK);
        assertTrue("after BACK: " + Reach.read(scenario, a -> (boolean) Reach.call(a, "listPickerShowing") ? title(a) : "closed"),
                Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing") ? title(a).equals(title) : title == null));
    }

    /**
     * Owner (2026-12-28): Hold OK on a channel with several streams asks which stream, then shows its groups. BACK
     * there closed it all; it goes back to the streams, on the one that was chosen, and BACK there closes it.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void backInAStreamsGroupsShowsTheStreamsAgain() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                Channel ch = Reach.read(scenario, a -> Reach.channels(a, c -> c.streams(-1).size() >= 3, 1).get(0));
                String streams = "📡  " + ch.name, groups = "📁  " + ch.name;
                int[] third = new int[1];
                scenario.onActivity(a -> {
                    Reach.channelList(a).requestFocus();
                    Reach.call(a, "showGroupsOf", ch, -1, Reach.channelList(a), null);
                    assertEquals("which stream first", streams, title(a));
                    third[0] = Integer.parseInt(((List<String[]>) Reach.field(a, "listPickerItems")).get(2)[0]);
                    list(a).performItemClick(null, 2, 2);
                    assertEquals("then its groups", groups, title(a));
                    String keys = ((TextView) Reach.field(a, "listPickerHint")).getText().toString();
                    assertTrue("the keys say where BACK goes: " + keys, keys.contains(KeyHints.row(I18n.t("BACK  go back")).toString()));
                    assertFalse(keys, keys.contains(KeyHints.row(I18n.t("OK  select  ·  BACK  cancel")).toString()));
                });
                backTo(scenario, streams);
                scenario.onActivity(a -> {
                    List<String[]> rows = (List<String[]>) Reach.field(a, "listPickerItems");
                    assertEquals("on the stream that was chosen", String.valueOf(third[0]), rows.get(list(a).getSelectedItemPosition())[0]);
                    assertTrue("the highlight is in the list", list(a).hasFocus());
                    list(a).performItemClick(null, 1, 1); // another one: its groups, and back to it
                    assertEquals(groups, title(a));
                });
                backTo(scenario, streams);
                assertEquals("on the second now", 1, (int) Reach.read(scenario, a -> list(a).getSelectedItemPosition()));
                backTo(scenario, null);
                assertTrue("the highlight back on the list of channels", Reach.read(scenario, a -> Reach.channelList(a).hasFocus()));
                // A channel with one stream: its groups are the first list, and BACK cancels as before.
                Channel one = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 1).get(0));
                scenario.onActivity(a -> {
                    Reach.call(a, "showGroupsOf", one, -1, Reach.channelList(a), null);
                    String keys = ((TextView) Reach.field(a, "listPickerHint")).getText().toString();
                    assertTrue(keys, keys.contains(KeyHints.row(I18n.t("OK  select  ·  BACK  cancel")).toString()));
                });
                backTo(scenario, null);
                // Held on a stream in the list that OK opens: BACK from its groups shows that list again too.
                scenario.onActivity(a -> {
                    Reach.call(a, "chooseStream", ch, Reach.channelList(a), (Runnable) () -> { });
                    assertTrue(list(a).getOnItemLongClickListener().onItemLongClick(list(a), null, 2, 2));
                    assertEquals(groups, title(a));
                });
                backTo(scenario, streams);
                scenario.onActivity(a -> {
                    assertEquals("on the stream that was held", 2, list(a).getSelectedItemPosition());
                    // A choice in the groups closes everything, as before.
                    assertTrue(list(a).getOnItemLongClickListener().onItemLongClick(list(a), null, 2, 2));
                    assertEquals(groups, title(a));
                });
                backTo(scenario, streams);
                backTo(scenario, null);
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "listPickerShowing")) Reach.call(a, "hideListPicker");
                });
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void holdOkOnAStreamInItsListAddsItToAGroup() {
        String group = "Stream groups test";
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                Channel ch = Reach.read(scenario, a -> Reach.channels(a, c -> c.streams(-1).size() >= 3, 1).get(0));
                scenario.onActivity(a -> {
                    ((ChannelGroups) Reach.field(a, "channelGroups")).add(group, false);
                    Reach.call(a, "groupsChanged");
                    Reach.call(a, "chooseStream", ch, Reach.channelList(a), (Runnable) () -> { });
                    assertTrue("its streams should be listed", (boolean) Reach.call(a, "listPickerShowing"));
                    String keys = ((TextView) Reach.field(a, "listPickerHint")).getText().toString();
                    assertTrue("the keys: " + keys, keys.contains(KeyHints.row(I18n.t("Hold OK  ·  add to or remove from a group")).toString()));
                    List<String[]> streams = (List<String[]>) Reach.field(a, "listPickerItems");
                    int second = Integer.parseInt(streams.get(1)[0]);
                    assertTrue("Hold OK did nothing", list(a).getOnItemLongClickListener().onItemLongClick(list(a), null, 1, 1));
                    assertTrue("Hold OK should open the stream's groups", (boolean) Reach.call(a, "listPickerShowing"));
                    assertEquals("📁  " + ch.name, title(a));
                    List<String[]> rows = (List<String[]>) Reach.field(a, "listPickerItems");
                    int at = -1;
                    for (int i = 0; i < rows.size(); i++) {
                        if (rows.get(i)[1].equals("☐  " + group)) at = i;
                        assertFalse("nothing to take out of My channels here", rows.get(i)[1].contains("Remove from"));
                    }
                    assertTrue("the group isn't offered", at >= 0);
                    list(a).performItemClick(null, at, at);
                    List<Channel> in = ((ChannelGroups) Reach.field(a, "channelGroups")).list(group, false);
                    assertEquals("the group should hold one stream", 1, in.size());
                    assertEquals(ch.key(), in.get(0).key());
                    assertEquals("the stream held, not another", second, in.get(0).groupStream());
                });
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "listPickerShowing")) Reach.call(a, "hideListPicker");
                });
                groups.run();
            }
        }
    }
}
