package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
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
                String streams = "📡  " + ch.name, groups = "📁  Add or remove from group";
                int[] third = new int[1];
                scenario.onActivity(a -> {
                    Reach.channelList(a).requestFocus();
                    Reach.call(a, "showGroupsOf", ch, -1, Reach.channelList(a), null);
                    assertEquals("which stream first", streams, title(a));
                    third[0] = Integer.parseInt(((List<String[]>) Reach.field(a, "listPickerItems")).get(2)[0]);
                    list(a).performItemClick(null, 2, 2);
                    assertEquals("then its groups", groups, title(a));
                });
                backTo(scenario, streams);
                scenario.onActivity(a -> {
                    TextView note = (TextView) Reach.field(a, "listPickerSays"); // the streams' own again, not the groups'
                    assertTrue("the note over the streams: " + note.getText(), note.isShown() && note.getText().toString().startsWith(ch.streams(-1).size() + " streams."));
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
                    assertEquals("a box with nothing in it", View.GONE, ((View) Reach.field(a, "listPickerHint")).getVisibility());
                });
                backTo(scenario, null);
                // Held on a stream in the list that OK opens: BACK from its groups shows that list again too.
                scenario.onActivity(a -> {
                    Reach.call(a, "chooseStream", ch, Reach.channelList(a), (Runnable) () -> { });
                });
                holdOkOnRow(scenario, 2, groups);
                backTo(scenario, streams);
                assertEquals("on the stream that was held", 2, (int) Reach.read(scenario, a -> list(a).getSelectedItemPosition()));
                backTo(scenario, null);
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "listPickerShowing")) Reach.call(a, "hideListPicker");
                });
            }
        }
    }

    /**
     * OK held on the remote on this row of the list of choices, until these choices are there, and let go: the release must
     * not choose one of them (review of 2026-12-30: the tests called the list's listener, and no key was ever let go).
     */
    private static void holdOkOnRow(ActivityScenario<MainActivity> scenario, int row, String opens) {
        scenario.onActivity(a -> {
            list(a).requestFocus();
            list(a).setSelection(row);
        });
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Keys.holdOkUntil(scenario, opens, a -> (boolean) Reach.call(a, "listPickerShowing") && title(a).equals(opens));
        assertEquals("letting OK go did something", opens, Reach.read(scenario, a -> (boolean) Reach.call(a, "listPickerShowing") ? title(a) : "closed"));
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
                    assertTrue("the keys: " + keys, keys.contains(KeyHints.row(I18n.t("Hold OK  ·  add or remove from group")).toString()));
                    View note = (View) Reach.field(a, "listPickerSays"), box = (View) Reach.field(a, "listPickerHint");
                    assertTrue("the note under the title", note.getVisibility() == View.VISIBLE && note.getParent() == box.getParent());
                    assertTrue("the keys in their box under the list", box.getBackground() != null
                            && ((android.view.ViewGroup) box.getParent()).indexOfChild(box) > ((android.view.ViewGroup) box.getParent()).indexOfChild(list(a)));
                });
                int second = Reach.read(scenario, a -> Integer.parseInt(((List<String[]>) Reach.field(a, "listPickerItems")).get(1)[0]));
                holdOkOnRow(scenario, 1, "📁  Add or remove from group");
                scenario.onActivity(a -> {
                    assertEquals("letting OK go chose something", 0, ((ChannelGroups) Reach.field(a, "channelGroups")).list(group, false).size());
                    CharSequence says = ((TextView) Reach.field(a, "listPickerSays")).getText();
                    String where = ch.inCard(second).place;
                    assertEquals("which channel, and under it where from and which stream", ch.name + "\n" + (where.isEmpty() ? "" : where + "  ·  ") + ch.streamNumber(second), says.toString());
                    android.text.style.StyleSpan[] bold = ((android.text.Spanned) says).getSpans(0, says.length(), android.text.style.StyleSpan.class);
                    assertEquals("the name alone is bold", 1, bold.length);
                    assertEquals(ch.name.length(), ((android.text.Spanned) says).getSpanEnd(bold[0]));
                    assertTrue("they aren't shown", ((View) Reach.field(a, "listPickerSays")).isShown());
                    List<String[]> rows = (List<String[]>) Reach.field(a, "listPickerItems");
                    int at = -1;
                    for (int i = 0; i < rows.size(); i++) {
                        if (rows.get(i)[1].equals("☐  " + group)) at = i;
                        if (rows.get(i).length > 3) assertEquals("only a checked one says so", rows.get(i)[1].startsWith("☑") ? "In this group" : "", rows.get(i)[3]);
                        assertFalse("nothing to take out of My channels here", rows.get(i)[1].contains("Remove from"));
                    }
                    assertTrue("the group isn't offered", at >= 0);
                    list(a).setSelection(at);
                });
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                Keys.ok();
                assertTrue("a choice in the groups closes everything", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing")));
                scenario.onActivity(a -> {
                    List<Channel> in = ((ChannelGroups) Reach.field(a, "channelGroups")).list(group, false);
                    assertEquals("the group should hold one stream", 1, in.size());
                    assertEquals(ch.key(), in.get(0).key());
                    assertEquals("the stream held, not another", second, in.get(0).groupStream());
                    Reach.call(a, "showGroupsOf", ch, second, Reach.channelList(a), null); // now it is in it, and its row says so
                    String said = null;
                    for (String[] row : (List<String[]>) Reach.field(a, "listPickerItems")) if (row[1].startsWith("☑  " + group)) said = row[3];
                    assertEquals("In this group", said);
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
