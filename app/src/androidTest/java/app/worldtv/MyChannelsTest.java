package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * My channels is A to Z (owner, 2026-12-17), and the highlight stays on its channel when another one, added from the
 * companion website, files above it. The channels here are made up (nothing plays) and removed again.
 */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class MyChannelsTest {
    /** The highlight starts on the list's first row: what a test before left playing would have it on that channel's row. */
    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void theListIsAToZAndAnAdditionKeepsTheHighlight() {
        List<Channel> made = new ArrayList<>();
        for (String name : new String[]{"Test zebra", "Test Mango", "Test apple"}) {
            made.add(Customs.make(false, name, "https://example.invalid/" + made.size(), null));
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                scenario.onActivity(a -> {
                    Reach.call(Reach.field(a, "customs"), "addAll", made.subList(0, 2));
                    for (Group g : (List<Group>) Reach.field(a, "groups")) if (g.type == Group.CUSTOM) Reach.call(a, "openGroup", g);
                    Reach.channelList(a).requestFocus();
                    Reach.channelList(a).setSelection(position(a, "Test Mango"));
                });
                assertTrue("My channels never opened", Reach.waitFor(scenario, a -> "Test Mango".equals(highlighted(a))));
                scenario.onActivity(a -> {
                    Reach.call(Reach.field(a, "customs"), "addAll", Collections.singletonList(made.get(2)));
                    Reach.call(a, "customsChanged", false); // as the website does
                });
                assertTrue("the new one never showed", Reach.waitFor(scenario, a -> position(a, "Test apple") >= 0));
                List<String> names = Reach.read(scenario, a -> {
                    List<String> out = new ArrayList<>();
                    for (Channel c : Reach.shown(a)) if (c.name.startsWith("Test ")) out.add(c.name);
                    return out;
                });
                assertEquals("[Test apple, Test Mango, Test zebra]", names.toString());
                assertTrue("the highlight left its channel for " + Reach.read(scenario, MyChannelsTest::highlighted),
                        Reach.waitFor(scenario, a -> "Test Mango".equals(highlighted(a)), 3_000));
            } finally {
                scenario.onActivity(a -> {
                    for (Channel c : made) Reach.call(Reach.field(a, "customs"), "remove", c);
                });
            }
        }
    }

    /**
     * Owner (2026-12-18): a stream of your own can go in groups too. Hold OK in My channels opens its options, as in
     * every other list, with taking it out of My channels as one of the choices (before, Hold OK there removed it).
     */
    @Test
    @SuppressWarnings("unchecked")
    public void anOwnStreamCanBeAddedToAGroupFromMyChannels() {
        String group = "Own streams test";
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                for (boolean radio : new boolean[]{false, true}) {
                    String list = radio ? "My stations" : "My channels";
                    Channel made = Customs.make(radio, "Test own stream", "https://example.invalid/own", null);
                    try {
                        scenario.onActivity(a -> {
                            Reach.call(a, "switchMode", radio);
                            ((ChannelGroups) Reach.field(a, "channelGroups")).add(group, radio);
                            Reach.call(a, "groupsChanged");
                            Reach.call(Reach.field(a, "customs"), "addAll", Collections.singletonList(made));
                            for (Group g : (List<Group>) Reach.field(a, "groups")) if (g.type == Group.CUSTOM) Reach.call(a, "openGroup", g);
                            Reach.channelList(a).requestFocus();
                            Reach.channelList(a).setSelection(position(a, "Test own stream"));
                        });
                        assertTrue(list + " never opened", Reach.waitFor(scenario, a -> "Test own stream".equals(highlighted(a))));
                        scenario.onActivity(a -> {
                            assertTrue("the keys: " + text(a), text(a).contains("Hold OK Add or remove from group"));
                            Reach.call(a, "longPressRow", position(a, "Test own stream"));
                            assertTrue("Hold OK should open its groups", (boolean) Reach.call(a, "listPickerShowing"));
                            List<String[]> items = (List<String[]>) Reach.field(a, "listPickerItems");
                            assertTrue("taking it out of " + list + ": " + labels(items), labels(items).contains("Remove from " + list));
                            String rows = labels(items);
                            assertTrue("its groups: " + rows, rows.contains("☐  " + group));
                            choose(a, items, "☐  " + group);
                            List<Channel> in = ((ChannelGroups) Reach.field(a, "channelGroups")).list(group, radio);
                            assertEquals("the group should hold it", 1, in.size());
                            assertEquals(made.key(), in.get(0).key());
                            assertTrue("it should still be in " + list, position(a, "Test own stream") >= 0);
                            // Taken out of My channels, it stays in the group.
                            Reach.call(a, "longPressRow", position(a, "Test own stream"));
                            items = (List<String[]>) Reach.field(a, "listPickerItems");
                            assertTrue("now in the group: " + labels(items), labels(items).contains("☑  " + group));
                            Reach.call(a, "hideListPicker");
                            Reach.call(a, "longPressRow", position(a, "Test own stream"));
                            items = (List<String[]>) Reach.field(a, "listPickerItems");
                            choose(a, items, "Remove from " + list);
                        });
                        assertTrue("it should leave " + list, Reach.waitFor(scenario, a -> position(a, "Test own stream") < 0));
                        scenario.onActivity(a -> assertEquals("the group keeps it", 1,
                                ((ChannelGroups) Reach.field(a, "channelGroups")).list(group, radio).size()));
                    } finally {
                        scenario.onActivity(a -> Reach.call(Reach.field(a, "customs"), "remove", made));
                    }
                }
            } finally {
                scenario.onActivity(a -> Reach.call(a, "switchMode", false));
                groups.run();
            }
        }
    }

    /** Owner (2026-12-18): only your own can be deleted; a channel from the catalogs never gets that choice. */
    @Test
    @SuppressWarnings("unchecked")
    public void aCatalogChannelCantBeDeleted() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel catalog = Reach.read(scenario, a -> Reach.singleStreamChannels(a, 1).get(0));
            scenario.onActivity(a -> {
                for (Group g : (List<Group>) Reach.field(a, "groups")) if (g.type == Group.CUSTOM) Reach.call(a, "openGroup", g);
                Reach.call(a, "showGroupsOf", catalog, -1, Reach.channelList(a), (Runnable) () -> { });
                assertTrue("its groups should open", (boolean) Reach.call(a, "listPickerShowing"));
                String rows = labels((List<String[]>) Reach.field(a, "listPickerItems"));
                assertFalse("a catalog channel offered to be deleted: " + rows, rows.contains("Remove from"));
                Reach.call(a, "hideListPicker");
            });
        }
    }

    private static String labels(List<String[]> items) {
        StringBuilder out = new StringBuilder();
        for (String[] item : items) out.append(item[1]).append('\n');
        return out.toString();
    }

    /** Chooses the row whose label starts with this. */
    private static void choose(MainActivity a, List<String[]> items, String label) {
        for (int i = 0; i < items.size(); i++) {
            if (!items.get(i)[1].contains(label)) continue;
            ((android.widget.ListView) Reach.field(a, "listPickerList")).performItemClick(null, i, i);
            return;
        }
        throw new AssertionError("no choice " + label + " in " + labels(items));
    }

    private static String text(MainActivity a) {
        return Reach.words(a, "hintsView");
    }

    /** Its row in the list, or -1. */
    private static int position(MainActivity a, String name) {
        for (int i = 0; i < Reach.shown(a).size(); i++) {
            if (Reach.shown(a).get(i).name.equals(name)) return i + ((List<?>) Reach.field(a, "shownCountries")).size();
        }
        return -1;
    }

    private static String highlighted(MainActivity a) {
        int i = Reach.channelList(a).getSelectedItemPosition() - ((List<?>) Reach.field(a, "shownCountries")).size();
        return i >= 0 && i < Reach.shown(a).size() ? Reach.shown(a).get(i).name : "row " + i;
    }
}
