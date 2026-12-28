package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Radio's lists worldwide with the real directory (owner, 2026-12-28): with no filter every station, a part at a time
 * as the list is gone through, and a category whole, in Search & browse and in the Change station pop-up alike.
 */
@RunWith(AndroidJUnit4.class)
public class AllStationsDeviceTest {
    private static final long LOAD_MS = 120_000;
    private final List<Runnable> putBack = new ArrayList<>();

    @Before
    public void noFilters() {
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "radioCountry", "radioGenre", "addedOnly", "primeOnly"));
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang"));
        Reach.prefs("worldtv_state").edit().remove("last").remove("radioGenre").remove("addedOnly").remove("primeOnly")
                .putString("radioCountry", "").commit();
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        for (Runnable r : putBack) r.run();
    }

    private interface Body {
        void run(ActivityScenario<MainActivity> scenario);
    }

    /** With Radio's Search & browse open; goes back to TV with nothing playing afterward. */
    private static void inRadio(Body body) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            try {
                scenario.onActivity(a -> Reach.call(a, "switchMode", true));
                assertTrue("the radio menu never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), LOAD_MS));
                scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
                loaded(scenario, false);
                body.run(scenario);
            } finally {
                scenario.onActivity(a -> {
                    if ((boolean) Reach.call(a, "splitPickerShowing")) Reach.call(a, "hideSplitPicker");
                    if ((boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                    Reach.call(a, "switchMode", false);
                });
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Channel> list(MainActivity a, boolean pop) {
        return (List<Channel>) Reach.field(a, pop ? "splitPickerChannels" : "shown");
    }

    private static ListView rows(MainActivity a, boolean pop) {
        return (ListView) Reach.field(a, pop ? "splitPickerList" : "channelList");
    }

    private static String count(MainActivity a, boolean pop) {
        return ((TextView) Reach.field(a, pop ? "splitPickerCount" : "middleCount")).getText().toString();
    }

    private static void loaded(ActivityScenario<MainActivity> scenario, boolean pop) {
        assertTrue("the stations never came", Reach.waitFor(scenario, a -> !list(a, pop).isEmpty()
                && !(boolean) Reach.field(a, pop ? "pickerLoading" : "loadingMore"), LOAD_MS));
    }

    private static void aToZ(List<Channel> l) {
        for (int i = 1; i < l.size(); i++) {
            assertTrue(l.get(i - 1).name + " before " + l.get(i).name, I18n.compareNames(l.get(i - 1), l.get(i)) <= 0);
        }
    }

    /** The highlight near the end of what is loaded brings the next part; it stays on its station, at its place on screen. */
    private static void theNextPartComes(ActivityScenario<MainActivity> scenario, boolean pop) {
        List<Channel> before = Reach.read(scenario, a -> new ArrayList<>(list(a, pop)));
        assertTrue("only " + before.size() + " stations", before.size() > 300);
        int row = before.size() - MainActivity.NEAR_END - 20;
        scenario.onActivity(a -> {
            rows(a, pop).requestFocus();
            rows(a, pop).setSelection(row);
        });
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertFalse("not near the end yet, nothing to load", Reach.read(scenario, a -> (boolean) Reach.field(a, pop ? "pickerLoading" : "loadingMore")));
        scenario.onActivity(a -> {
            int all = (int) Reach.call(a, "listTotal", pop);
            assertTrue("only " + all, all > 50_000);
            assertEquals("all of them, not only those loaded", String.valueOf(all), count(a, pop));
        });

        scenario.onActivity(a -> rows(a, pop).setSelectionFromTop(row + 60, 200));
        assertTrue("it didn't say that more are on their way", Reach.waitFor(scenario, a -> count(a, pop).endsWith(I18n.t("loading more…")), 5_000));
        assertTrue("the next part never came", Reach.waitFor(scenario, a -> list(a, pop).size() > before.size() + 1000, LOAD_MS));
        loaded(scenario, pop);
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        scenario.onActivity(a -> {
            ListView rows = rows(a, pop);
            assertEquals("the highlight moved to another station", before.get(row + 60).key(),
                    ((Channel) rows.getAdapter().getItem(rows.getSelectedItemPosition())).key());
            View at = rows.getSelectedView();
            assertNotNull(at);
            assertEquals("its row jumped", 200, at.getTop() - rows.getPaddingTop());
            aToZ(list(a, pop));
            assertEquals("the title holds the whole number still", String.valueOf((int) Reach.call(a, "listTotal", pop)), count(a, pop));
        });
    }

    @Test
    public void everyStationIsListedAPartAtATime() {
        inRadio(scenario -> {
            theNextPartComes(scenario, false);
            scenario.onActivity(a -> assertNull("a category's number from a part of the stations would be wrong", counted(a, null)));
        });
    }

    @Test
    public void theChangeStationPopUpListsThemTheSameWay() {
        inRadio(scenario -> {
            scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(list(a, false).subList(1000, 1003)), 0, true));
            assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
            loaded(scenario, true);
            theNextPartComes(scenario, true);
            int listed = Reach.read(scenario, a -> list(a, true).size());
            choose(scenario, true, "metal", false);
            aCategoryIsWhole(scenario, true);
            // The pop-up's parts are Search & browse's too, once that is as long: no second download of them.
            choose(scenario, true, null, false);
            assertTrue(listed + " before", Reach.read(scenario, a -> list(a, true).size()) > 300);
        });
    }

    private static void choose(ActivityScenario<MainActivity> scenario, boolean pop, String genre, boolean added) {
        scenario.onActivity(a -> {
            ((RadioBrowse) Reach.field(a, "radioBrowse")).genre(genre);
            Reach.call(a, "setAddedOnly", added);
            Reach.call(a, "changeRadioFilter", pop);
        });
        loaded(scenario, pop);
    }

    /** What the picker of categories (or with one, that of languages) would count from; null when it can't. */
    private static Object counted(MainActivity a, String genre) {
        Object base = Reach.field(a, "browseRadioBase");
        return genre == null ? Reach.call(a, "radioStations", null, null, "", "any", base) : Reach.call(a, "radioLanguages", null, genre, "", base);
    }

    /** With Metal chosen already. */
    private static void aCategoryIsWhole(ActivityScenario<MainActivity> scenario, boolean pop) {
        Set<String> metal = new HashSet<>();
        scenario.onActivity(a -> {
            for (Channel c : list(a, pop)) {
                assertTrue(c.name + " isn't metal", RadioGenres.matches(c.genreMask, "metal"));
                assertTrue("listed twice: " + c.name, metal.add(c.id));
            }
            aToZ(list(a, pop));
            assertEquals("the count is what is listed", String.valueOf(metal.size()), count(a, pop));
        });
        choose(scenario, pop, "metal", true);
        Set<String> added = new HashSet<>();
        scenario.onActivity(a -> {
            for (Channel c : list(a, pop)) added.add(c.id);
        });
        assertTrue("Metal shows " + metal.size() + ", with Recently added " + added.size(), metal.size() > added.size());
        assertTrue("only " + metal.size() + " metal stations worldwide", metal.size() > 300);
        choose(scenario, pop, "metal", false);
    }

    @Test
    public void aCategoryIsWholeAndNeverShorterThanWithRecentlyAdded() {
        inRadio(scenario -> {
            choose(scenario, false, "metal", false);
            aCategoryIsWhole(scenario, false);
            scenario.onActivity(a -> assertNotNull("the languages' numbers are known with a whole category", counted(a, "metal")));
        });
    }

    /** Random with no filter asks the directory for one of all its stations: not only of those loaded. */
    @Test
    public void randomPicksFromEveryStation() {
        inRadio(scenario -> {
            Set<String> loaded = new HashSet<>();
            scenario.onActivity(a -> {
                for (Channel c : list(a, false)) loaded.add(c.id);
                // Not the first part's: a number that always lands in the middle of the directory.
                Reach.set(a, "random", new java.util.Random() {
                    @Override public int nextInt(int n) { return n / 2; }
                });
                Reach.call(a, "playRandomHere");
            });
            assertTrue("Random never played a station", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 60_000));
            Channel playing = Reach.read(scenario, a -> (Channel) Reach.call(a, "current"));
            assertTrue(playing.radio);
            assertFalse("it was one of the stations loaded: " + playing.name, loaded.contains(playing.id));
        });
    }

    /** What plays from the list goes on with the stations near it once the list closes, instead of holding all of them. */
    @Test
    public void whatPlaysDoesntHoldEveryStationOnceTheListCloses() {
        inRadio(scenario -> {
            scenario.onActivity(a -> {
                assertTrue(list(a, false).size() > 1000);
                Reach.call(a, "play", list(a, false), 700, false);
                Reach.call(a, "openGroup", new Group(Group.RECENT, "recent", "Recent", 0));
                Object pane = Reach.call(a, "active");
                List<?> playlist = (List<?>) Reach.field(pane, "playlist");
                assertEquals(1000, playlist.size());
                assertEquals("its place in it", ((Channel) Reach.call(a, "current")).key(),
                        ((Channel) playlist.get((int) Reach.field(pane, "playIndex"))).key());
            });
        });
    }

    /** With menus in Greek the Greek names come before the Latin ones: from the directory's end, at their place. */
    @Test
    public void namesInTheMenusOwnLettersComeAtTheirPlace() throws Exception {
        try {
            I18n.set("el");
            assertTrue(I18n.ownLettersFirst());
            RadioRepository.AllStations all = new RadioRepository().allStations();
            List<Channel> got = new ArrayList<>();
            for (int part = 0; part < 10; part++) {
                List<Channel> next = new ArrayList<>();
                all.load(got.size(), got.size() + 1, next::addAll);
                I18n.sortByName(next);
                if (!got.isEmpty()) assertTrue("in above what is listed: " + next.get(0).name, I18n.compareNames(got.get(got.size() - 1), next.get(0)) <= 0);
                got.addAll(next);
                if (Character.isLetter(got.get(got.size() - 1).name.codePointAt(0))) break;
            }
            int greek = 0;
            for (Channel c : got) {
                char first = LetterJump.letter(c.name);
                if (first >= 'Α' && first <= 'Ω') greek++;
            }
            assertTrue("only " + greek + " Greek names", greek > 300);
        } finally {
            I18n.set("en");
        }
        assertFalse(I18n.ownLettersFirst());
    }
}
