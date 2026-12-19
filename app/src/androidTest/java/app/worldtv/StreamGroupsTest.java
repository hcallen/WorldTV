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
                    ListView list = (ListView) Reach.field(a, "listPickerList");
                    assertTrue("Hold OK did nothing", list.getOnItemLongClickListener().onItemLongClick(list, null, 1, 1));
                    assertTrue("Hold OK should open the stream's groups", (boolean) Reach.call(a, "listPickerShowing"));
                    assertEquals("📁  " + ch.name, ((TextView) Reach.field(a, "listPickerTitle")).getText().toString());
                    List<String[]> rows = (List<String[]>) Reach.field(a, "listPickerItems");
                    int at = -1;
                    for (int i = 0; i < rows.size(); i++) {
                        if (rows.get(i)[1].equals("☐  " + group)) at = i;
                        assertFalse("nothing to take out of My channels here", rows.get(i)[1].contains("Remove from"));
                    }
                    assertTrue("the group isn't offered", at >= 0);
                    ((ListView) Reach.field(a, "listPickerList")).performItemClick(null, at, at);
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
