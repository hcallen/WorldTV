package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** The Quality filter's pill (owner, 2026-12-31: "build it only for tv and include an option for below 720p. put the filter after the language one"). */
@RunWith(AndroidJUnit4.class)
public class QualityFilterDeviceTest {
    private final List<Runnable> putBack = new ArrayList<>();

    @Before
    public void keep() {
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "primeOnly", "addedOnly", "guideCountry", "guideCategory", "radioCountry", "radioGenre"));
        Reach.prefs("worldtv_state").edit().remove("quality").remove("primeOnly").remove("addedOnly").remove("guideCountry").remove("guideCategory")
                .remove("browseCountry").remove("browseCategory").remove("radioCountry").remove("radioGenre").commit();
        Reach.prefs("worldtv").edit().remove("set_broadcastLang").commit();
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        for (Runnable r : putBack) r.run();
    }

    /** In Search & browse: each choice lists as many as it said, all with a stream like that; the other filters count what is left; ✕ takes it off. */
    @Test
    public void eachChoiceListsWhatItSays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            int all = Reach.read(scenario, a -> Reach.shown(a).size());
            assertEquals(Arrays.asList("country", "category", "lang", "quality"), Reach.read(scenario, a -> tags(a, "browseCountryRow").subList(0, 4)));
            assertFalse("lit with none chosen", Reach.read(scenario, a -> Reach.chip(a, "browseCountryRow", "quality").isSelected()));
            for (String choice : new String[]{"1080", "720", "below"}) {
                int said = choose(scenario, "browseCountryRow", choice);
                scenario.onActivity(a -> {
                    List<Channel> left = Reach.shown(a);
                    assertEquals(choice + " lists another number than it said", said, left.size());
                    assertTrue(choice + " left nothing out: " + left.size(), left.size() > 20 && left.size() < all);
                    for (Channel c : left) assertTrue(choice + ": " + c.name + " " + c.qualities(), fits(c.sources, choice));
                    assertTrue("not lit", Reach.chip(a, "browseCountryRow", "quality").isSelected());
                    assertTrue("the highlight left the pill", Reach.chip(a, "browseCountryRow", "quality").isFocused());
                    assertNotNull("no ✕", Reach.chip(a, "browseCountryRow", "clear"));
                });
            }
            // The countries count only what is below 720p now.
            scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "country").performClick());
            scenario.onActivity(a -> {
                assertEquals("All countries", String.valueOf(Reach.shown(a).size()), Reach.choices(a).get(0)[3]);
                Reach.call(a, "hideListPicker");
                Reach.chip(a, "browseCountryRow", "clear").performClick();
                assertEquals("✕ left the filter on", all, Reach.shown(a).size());
                assertFalse(Reach.chip(a, "browseCountryRow", "quality").isSelected());
                assertFalse("kept after ✕", Reach.prefs("worldtv_state").contains("quality"));
            });
        }
    }

    /** Change channel starts with Search & browse's, and what is chosen there is Search & browse's too; it is there at the next start. */
    @Test
    public void changeChannelSharesItAndItIsRemembered() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            choose(scenario, "browseCountryRow", "1080");
            scenario.onActivity(a -> {
                Reach.call(a, "play", new ArrayList<>(Reach.shown(a)), 0, true);
                Reach.call(a, "showSplitPicker", false);
                assertEquals(Arrays.asList("country", "category", "lang", "quality"), tags(a, "splitPickerFilterRow").subList(0, 4));
                assertTrue("not lit there", Reach.chip(a, "splitPickerFilterRow", "quality").isSelected());
            });
            int said = choose(scenario, "splitPickerFilterRow", "below");
            scenario.onActivity(a -> {
                List<?> picks = (List<?>) Reach.field(a, "splitPickerChannels");
                assertEquals(said, picks.size());
                for (Object c : picks) assertTrue(((Channel) c).name, fits(((Channel) c).sources, "below"));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
            assertTrue("Search & browse kept its own", Reach.waitFor(scenario, a -> Reach.shown(a).size() == said, 10_000));
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            assertTrue("forgotten", Reach.read(scenario, a -> Reach.chip(a, "browseCountryRow", "quality").isSelected()));
        }
    }

    /** In the Guide a row goes by the stream it plays; the globe lights and counts only the countries that have some. */
    @Test
    public void theGuideAndTheGlobeHaveItToo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.openGuide(scenario);
            assertTrue("no guide with enough channels", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 60 && !(boolean) Reach.field(a, "checkingGuides"), 90_000));
            assertEquals(Arrays.asList("country", "category", "lang", "quality"), Reach.read(scenario, a -> tags(a, "guideFilters").subList(0, 4)));
            int rows = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            int saidThere = choose(scenario, "guideFilters", "1080");
            scenario.onActivity(a -> {
                assertTrue("the Guide left nothing out", saidThere > 0 && saidThere < rows);
                assertEquals("the Guide lists another number than it said", saidThere, Reach.guideChannels(a).size());
                for (Channel c : Reach.guideChannels(a)) {
                    int stream = c.groupStream();
                    assertTrue(c.name, fits(stream < 0 ? c.sources : c.sources.subList(stream, stream + 1), "1080"));
                }
                Reach.chip(a, "guideFilters", "clear").performClick();
                assertFalse("the Guide's ✕ left it on", Reach.prefs("worldtv_state").contains("quality"));
                assertEquals("rows after the Guide's ✕", rows, Reach.guideChannels(a).size());
                Reach.call(a, "hideGuide");
                Reach.call(a, "showGlobe", (Object) null);
            });
            assertTrue("the globe never came", Reach.waitFor(scenario, a -> ((android.view.View) Reach.field(a, "globe")).hasFocus(), 60_000));
            assertEquals(Arrays.asList("country", "category", "lang", "quality"), Reach.read(scenario, a -> tags(a, "globeFilterRow").subList(0, 4)));
            scenario.onActivity(a -> Reach.call(a, "chooseGlobeCountry", "*"));
            int said = choose(scenario, "globeFilterRow", "720");
            scenario.onActivity(a -> {
                Map<?, ?> counts = (Map<?, ?>) Reach.field(a, "globeCounts");
                int most = 0;
                for (Object n : counts.values()) most += (Integer) n;
                assertTrue("countries add up to " + most + " of " + said, most > 0 && most <= said);
                assertEquals("the card", I18n.f("%s in all countries", I18n.count(said, false)), ((TextView) Reach.field(a, "globeMeta")).getText().toString());
                Reach.chip(a, "globeFilterRow", "clear").performClick();
                assertFalse("the globe's ✕ left it on", Reach.prefs("worldtv_state").contains("quality"));
                assertFalse(Reach.chip(a, "globeFilterRow", "quality").isSelected());
            });
        }
    }

    /** What plays from a list that a quality left short goes on through the new one: from another page too, to another quality or to none. */
    @Test
    public void channelUpAndDownFollowTheQualityChosen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            choose(scenario, "browseCountryRow", "1080");
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, false);
                Reach.call(a, "openGroup", new Group(Group.RECENT, "recent", "Recent", 0));
                for (Channel c : playlist(a)) assertTrue(c.name, fits(c.sources, "1080"));
            });
            for (String next : new String[]{"720", null}) {
                int before = Reach.read(scenario, a -> playlist(a).size());
                scenario.onActivity(a -> {
                    Reach.call(a, "setQuality", next); // as OK on a choice does
                    Reach.call(a, "toggleChanged", false);
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    List<Channel> list = playlist(a);
                    assertTrue("to " + next + ": still the " + before + " of before, " + list.size(), list.size() > before);
                    if (next != null) for (Channel c : list) assertTrue(next + ": " + c.name, fits(c.sources, next));
                    assertEquals("lost its place", ((Channel) Reach.call(a, "current")).key(),
                            list.get((int) Reach.field(Reach.call(a, "active"), "playIndex")).key());
                });
            }
        }
    }

    /**
     * Chosen in Change channel, with none picked there, channel up and down go by it at once too, in full screen, whatever was chosen
     * before (both reviews of 2026-12-31: they kept to the list from before); back on the page they go on with the page's list.
     */
    @Test
    public void channelUpAndDownFollowTheQualityChosenInThePopUp() {
        for (String first : new String[]{null, "1080"}) {
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                browse(scenario);
                if (first != null) choose(scenario, "browseCountryRow", first);
                scenario.onActivity(a -> {
                    int at = 0;
                    while (!fits(Reach.shown(a).get(at).sources, "1080")) at++; // in every list below, so it keeps its place
                    Reach.call(a, "play", Reach.shown(a), at, true);
                });
                for (String next : first == null ? new String[]{"1080", "720", null} : new String[]{"720", null, "1080"}) {
                    scenario.onActivity(a -> {
                        Reach.call(a, "showSplitPicker", false);
                        Reach.call(a, "setQuality", next); // as OK on a choice does
                        Reach.call(a, "toggleChanged", true);
                        Reach.call(a, "hideSplitPicker");
                    });
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    scenario.onActivity(a -> {
                        String key = ((Channel) Reach.call(a, "current")).key();
                        List<Channel> list = playlist(a);
                        int others = 0;
                        for (Channel c : list) {
                            if (next == null) others += fits(c.sources, "720") ? 0 : 1;
                            else assertTrue("from " + first + " to " + next + ": " + c.name, fits(c.sources, next));
                        }
                        assertTrue("to " + next + ": only " + list.size(), list.size() > 100 && (next != null || others > 100));
                        assertEquals("lost its place", key, list.get((int) Reach.field(Reach.call(a, "active"), "playIndex")).key());
                    });
                }
                scenario.onActivity(a -> Reach.call(a, "exitFullscreen"));
                assertTrue("not the page's list, back on it", Reach.waitFor(scenario, a -> playlist(a) == Reach.shown(a)));
            }
        }
    }

    /** A channel over Radio's page: it goes by the quality chosen in Change channel, and never on with the page's stations. */
    @Test
    public void aChannelOverRadiosPageNeverGetsItsStations() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            List<Channel> channels = Reach.read(scenario, a -> {
                List<Channel> listed = Reach.shown(a);
                Reach.call(a, "switchMode", true);
                return listed;
            });
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.shown(a).get(0).radio, 60_000));
            scenario.onActivity(a -> Reach.call(a, "play", channels, 0, false)); // the switch itself stops what plays
            Object before = Reach.read(scenario, a -> Reach.shown(a));
            scenario.onActivity(a -> {
                Reach.call(a, "enterFullscreen");
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "setQuality", "1080");
                Reach.call(a, "toggleChanged", true);
                Reach.call(a, "hideSplitPicker");
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> Reach.call(a, "exitFullscreen"));
            assertTrue("the page didn't list itself again", Reach.waitFor(scenario, a -> Reach.shown(a) != before && Reach.shown(a).size() > 20, 60_000));
            scenario.onActivity(a -> {
                for (Channel c : playlist(a)) assertFalse("a station: " + c.name, c.radio);
                assertTrue("only " + playlist(a).size(), playlist(a).size() > 100);
                Reach.call(a, "switchMode", false);
            });
        }
    }

    /** Random in a group plays from that group: a filter changed in Change channel afterwards doesn't take channel up and down out of it. */
    @Test
    public void randomInAGroupStaysInThatGroup() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                List<Channel> group = new java.util.ArrayList<>(Reach.shown(a).subList(0, 5));
                Reach.call(a, "play", Reach.shown(a), 9, true);
                Reach.call(a, "showSplitPicker", false);
                Reach.set(a, "splitPickerTab", Reach.field(a, "TAB_GROUPS"));
                @SuppressWarnings("unchecked") List<Channel> listed = (List<Channel>) Reach.field(a, "splitPickerChannels");
                listed.clear();
                listed.addAll(group);
                Reach.call(a, "playRandomFromPicker");
                assertEquals("not the group's", 5, playlist(a).size());
                Reach.set(a, "splitPickerTab", Reach.field(a, "TAB_BROWSE"));
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "setQuality", "1080");
                Reach.call(a, "toggleChanged", true);
                Reach.call(a, "hideSplitPicker");
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> assertEquals("left the group", 5, playlist(a).size()));
        }
    }

    /** Random goes on by itself when its pick fails: with the filters as they are by then, not as they were when it was chosen. */
    @Test
    public void randomGoesOnWithTheQualityChosenMeanwhile() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(Reach.call(a, "active"), "playRandom", Reach.shown(a));
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "setQuality", "1080");
                Reach.call(a, "toggleChanged", true);
                Reach.call(a, "leavePrimeLists"); // posted by that: at once, while the pick still loads
                @SuppressWarnings("unchecked") List<Channel> pool = (List<Channel>) Reach.field(Reach.call(a, "active"), "randomPool");
                assertTrue("only " + pool.size(), pool.size() > 100);
                for (Channel c : pool) assertTrue(c.name, fits(c.sources, "1080"));
                Reach.call(a, "hideSplitPicker");
            });
        }
    }

    /** A list that nothing plays from any more isn't kept: after a refresh the old one stayed, with all its channels. */
    @Test
    public void aListLeftBehindIsLetGoOf() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false); // notes what the page shows
                Reach.call(a, "hideSplitPicker");
            });
            List<Channel> old = Reach.read(scenario, QualityFilterDeviceTest::playlist);
            assertTrue("it was never noted", Reach.read(scenario, a -> ((java.util.Map<?, ?>) Reach.field(a, "primeLists")).containsKey(old)));
            scenario.onActivity(a -> {
                Reach.call(a, "exitFullscreen");
                Reach.call(a, "setResults", new java.util.ArrayList<Group>(), new java.util.ArrayList<>(old), "");
            });
            scenario.onActivity(a -> {
                assertTrue("what plays didn't go on with the new list", playlist(a) != old);
                assertFalse("the old list is still kept", ((java.util.Map<?, ?>) Reach.field(a, "primeLists")).containsKey(old));
            });
        }
    }

    /** What channel up and down go through. */
    @SuppressWarnings("unchecked")
    private static List<Channel> playlist(MainActivity a) {
        return (List<Channel>) Reach.field(Reach.call(a, "active"), "playlist");
    }

    /** Radio has no pictures: no pill, nothing left out, and its ✕ leaves TV's quality as it was. */
    @Test
    public void radioHasNoneAndLeavesTvsAlone() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            browse(scenario);
            int said = choose(scenario, "browseCountryRow", "1080");
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.shown(a).get(0).radio
                    && Reach.chip(a, "recentSearchRow", "country") != null, 60_000));
            scenario.onActivity(a -> {
                assertNull("in Radio", Reach.chip(a, "recentSearchRow", "quality"));
                assertNull("✕ with none of Radio's filters on", Reach.chip(a, "recentSearchRow", "clear"));
                Reach.call(a, "clearBrowseFilters", true);
                Reach.call(a, "switchMode", false);
            });
            assertTrue("TV's quality went", Reach.waitFor(scenario, a -> Reach.shown(a).size() == said && !Reach.shown(a).get(0).radio
                    && Reach.chip(a, "browseCountryRow", "quality").isSelected(), 10_000));
        }
    }

    private static void browse(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
        assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100 && Reach.chip(a, "browseCountryRow", "quality") != null));
    }

    private static List<String> tags(MainActivity a, String row) {
        return Reach.chipTags((ViewGroup) Reach.field(a, row));
    }

    /** Opens the pill's list, goes to a choice and presses OK. @return the number on its row */
    private static int choose(ActivityScenario<MainActivity> scenario, String row, String choice) {
        return choose(scenario, row, "quality", choice);
    }

    static int choose(ActivityScenario<MainActivity> scenario, String row, String pill, String choice) {
        scenario.onActivity(a -> Reach.chip(a, row, pill).requestFocus());
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("the list never opened", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "listPickerList")).hasFocus()
                && ((ListView) Reach.field(a, "listPickerList")).getChildCount() > 1, 5_000));
        int[] said = {-1};
        scenario.onActivity(a -> {
            List<String[]> items = Reach.choices(a);
            for (int i = 0; i < items.size(); i++) {
                if (!items.get(i)[0].equals(choice)) continue;
                said[0] = Integer.parseInt(items.get(i)[3]);
                ((ListView) Reach.field(a, "listPickerList")).setSelection(i);
            }
        });
        assertTrue("no " + choice + " to choose", said[0] >= 0);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("the list never closed", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing"), 5_000));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return said[0];
    }

    /** By the text in the lists, "1080i", "576p", worked out here anew. */
    private static boolean fits(List<Channel.Source> streams, String choice) {
        for (Channel.Source s : streams) {
            if (s.quality == null || !s.quality.matches("\\d+[pi].*")) continue;
            int lines = Integer.parseInt(s.quality.split("[pi]")[0]);
            if (choice.equals("below") ? lines < 720 : lines >= Integer.parseInt(choice)) return true;
        }
        return false;
    }
}
