package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.inputmethod.EditorInfo;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Search & browse in TV: a typed search, Recent searches, and the category and language filters, each with the remote. */
@RunWith(AndroidJUnit4.class)
public class SearchKeysTest {
    private static final String ROW = "browseCountryRow", RECENT = "recentSearchesTv";
    private Runnable state, plays;

    @Before
    public void keep() {
        state = Reach.keep(Reach.prefs("worldtv_state"), RECENT);
        plays = Reach.keepPlays();
        Reach.startOnTheMenu();
    }

    @After
    public void putBack() {
        state.run();
        plays.run();
    }

    private static void recent(String json) {
        Reach.prefs("worldtv_state").edit().putString(RECENT, json).commit();
    }

    private static void open(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        Keys.open(scenario, Group.SEARCH);
        assertTrue("the channels never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100));
    }

    private static List<?> searches(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> (List<?>) Reach.call(a, "recentSearches", false));
    }

    private static String box(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((TextView) Reach.field(a, "searchBox")).getText().toString());
    }

    /** OK on a chip of the row of filters. */
    private static void chip(ActivityScenario<MainActivity> scenario, String tag) {
        assertTrue("no chip " + tag, Reach.waitFor(scenario, a -> Reach.chip(a, ROW, tag) != null, 5_000));
        scenario.onActivity(a -> Reach.chip(a, ROW, tag).requestFocus());
        Keys.ok();
    }

    /** Search on the keyboard goes to what was found, and the search is under Recent searches, before the older ones. */
    @Test
    public void aTypedSearchGoesToItsResultsAndIsRemembered() {
        recent("[\"weather\"]");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.shown(a).size());
            scenario.onActivity(a -> Reach.call(Reach.field(a, "browsePill"), "focus"));
            Keys.type(scenario, "searchBox", "news", EditorInfo.IME_ACTION_SEARCH);
            assertTrue("the highlight should go to the results", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus(), 5_000));
            scenario.onActivity(a -> {
                assertTrue("not narrowed: " + Reach.shown(a).size(), Reach.shown(a).size() < all);
                assertTrue("no channel of that name", Reach.shown(a).stream().anyMatch(c -> Channel.norm(c.name).contains("news")));
            });
            assertEquals(Arrays.asList("news", "weather"), searches(scenario));
        }
    }

    /** OK on a recent search searches again; Hold OK removes one and Clear all removes them all, each after asking. */
    @Test
    public void recentSearchesAreRepeatedRemovedAndCleared() {
        recent("[\"news\",\"weather\",\"sport\"]");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.shown(a).size());
            chip(scenario, "recent");
            Keys.choose(scenario, "weather");
            assertEquals("weather", box(scenario));
            assertTrue("the search wasn't made", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && Reach.shown(a).size() < all, 5_000));
            assertEquals("the newest now", Arrays.asList("weather", "news", "sport"), searches(scenario));

            chip(scenario, "recent");
            Keys.goTo(scenario, "news");
            Keys.holdOkUntil(scenario, "asks whether to remove it", a -> Keys.choicesOpen(a) && Reach.choices(a).get(0)[0].equals("yes"));
            assertEquals("removed before asking", 3, searches(scenario).size());
            Keys.choose(scenario, "yes");
            assertEquals(Arrays.asList("weather", "sport"), searches(scenario));

            // One that is still in the box when it is removed stays away, also when the box is typed in again or a result is played.
            chip(scenario, "recent");
            Keys.goTo(scenario, "weather");
            Keys.holdOkUntil(scenario, "asks whether to remove it", a -> Keys.choicesOpen(a) && Reach.choices(a).get(0)[0].equals("yes"));
            Keys.choose(scenario, "yes");
            assertEquals("weather", box(scenario));
            assertTrue("the highlight goes back to Recent searches first", Reach.waitFor(scenario, a -> !Keys.choicesOpen(a) && Reach.chip(a, ROW, "recent").hasFocus(), 5_000));
            scenario.onActivity(a -> Reach.call(a, "focusSearchBox"));
            assertEquals("typing again brought it back", Arrays.asList("sport"), searches(scenario));
            // From a filter too, with a search in the box, it is the box that has the highlight then (found 2026-12-30).
            assertTrue("the box is folded", Reach.read(scenario, a -> ((TextView) Reach.field(a, "searchBox")).hasFocus()));
            // Typed again on purpose it counts again (found 2026-12-30: it was left out until another search was made).
            Keys.type(scenario, "searchBox", "weather", EditorInfo.IME_ACTION_SEARCH);
            assertTrue("the highlight should go to the results", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus(), 5_000));
            assertEquals(Arrays.asList("weather", "sport"), searches(scenario));
            Keys.keyboardGone(scenario); // it would take the OK

            chip(scenario, "recent");
            Keys.choose(scenario, "sport");
            chip(scenario, "recent");
            Keys.choose(scenario, "\u0000clear");
            Keys.choose(scenario, "cancel");
            assertEquals("Cancel cleared them", 2, searches(scenario).size());
            chip(scenario, "recent");
            Keys.choose(scenario, "\u0000clear");
            Keys.choose(scenario, "yes");
            assertEquals(Collections.emptyList(), searches(scenario));
            assertNull("Recent searches with none", Reach.read(scenario, a -> Reach.chip(a, ROW, "recent")));

            // Clear all forgets the one in the box as well.
            assertEquals("sport", box(scenario));
            scenario.onActivity(a -> Reach.call(a, "focusSearchBox"));
            assertEquals("typing again brought it back after Clear all", Collections.emptyList(), searches(scenario));
            // Nor when WorldTV starts again with it still in the box (found 2026-12-30).
            scenario.onActivity(a -> {
                ((TextView) Reach.field(a, "searchBox")).setText("sport");
                Reach.set(Reach.field(a, "browsePill"), "forgotten", "sport"); // as Clear all left it: typed again it would count again
            });
            scenario.recreate();
            assertTrue("the search isn't in the box again", Reach.waitFor(scenario, a -> ((TextView) Reach.field(a, "searchBox")).getText().toString().equals("sport")));
            scenario.onActivity(a -> Reach.call(a, "focusSearchBox"));
            assertEquals("starting again brought it back", Collections.emptyList(), searches(scenario));
        }
    }

    /** A category and a language chosen from their lists narrow the channels to those that have both; ✕ lists everything again. */
    @Test
    public void categoryAndLanguageNarrowTheList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.shown(a).size());
            chip(scenario, "category");
            Keys.choose(scenario, "news");
            assertTrue("not narrowed to news", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && Reach.shown(a).size() < all, 5_000));
            int news = Reach.read(scenario, a -> {
                for (Channel c : Reach.shown(a)) assertTrue(c.name + " isn't news", (boolean) Reach.call(a, "inCategory", c, "news"));
                return Reach.shown(a).size();
            });
            chip(scenario, "lang");
            Keys.choose(scenario, "fr");
            assertTrue("not narrowed to French", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && Reach.shown(a).size() < news, 5_000));
            scenario.onActivity(a -> {
                for (Channel c : Reach.shown(a)) {
                    assertTrue(c.name + " isn't in French", c.hasLanguage("fr"));
                    assertTrue(c.name + " isn't news", (boolean) Reach.call(a, "inCategory", c, "news"));
                }
            });
            chip(scenario, "clear");
            assertTrue("✕ should list every channel again", Reach.waitFor(scenario, a -> Reach.shown(a).size() == all, 5_000));
            assertFalse("a filter is still lit", Reach.read(scenario, a -> Reach.chip(a, ROW, "category").isSelected() || Reach.chip(a, ROW, "lang").isSelected()));
        }
    }

    /** A country chosen from its list leaves only that country's channels, and OK on Random plays one of those in full screen. */
    @Test
    public void aCountryNarrowsTheListAndRandomPicksFromIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.shown(a).size());
            chip(scenario, "country");
            Keys.choose(scenario, "JP");
            assertTrue("not narrowed", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && Reach.shown(a).size() < all, 5_000));
            scenario.onActivity(a -> {
                for (Channel c : Reach.shown(a)) assertEquals(c.name, "JP", c.country);
            });
            chip(scenario, "random");
            assertTrue("Random never went to full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen") && Keys.playing(a) != null));
            assertEquals("Random played something from elsewhere", "JP", Reach.read(scenario, a -> Keys.playing(a).country));
            Reach.exitFullScreen(scenario);
        }
    }
}
