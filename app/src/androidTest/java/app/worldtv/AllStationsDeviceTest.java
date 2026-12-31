package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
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
    private Runnable putBack;

    @Before
    public void start() {
        putBack = noFilters();
    }

    /** WorldTV opens on the menu, Radio without any filter. @return what puts the filters, and what playing changes, back */
    static Runnable noFilters() {
        Runnable played = Reach.keepPlays();
        Runnable filters = Reach.keep(Reach.prefs("worldtv_state"), "radioCountry", "radioGenre", "addedOnly", "primeOnly");
        Runnable language = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang");
        Reach.prefs("worldtv_state").edit().remove("last").remove("radioGenre").remove("addedOnly").remove("primeOnly")
                .putString("radioCountry", "").commit();
        Reach.startOnTheMenu();
        return () -> {
            played.run();
            filters.run();
            language.run();
        };
    }

    @After
    public void restore() {
        putBack.run();
    }

    interface Body {
        void run(ActivityScenario<MainActivity> scenario);
    }

    /** With Radio's Search & browse open; goes back to TV with nothing playing afterward. */
    private static void inRadio(Body body) {
        inRadio(null, scenario -> {
            scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
            loaded(scenario, false);
            body.run(scenario);
        });
    }

    /**
     * In Radio, its menu loaded; goes back to TV with nothing playing afterward.
     *
     * @param directory asked instead of the real one, or null
     */
    static void inRadio(RadioRepository directory, Body body) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            try {
                scenario.onActivity(a -> {
                    if (directory != null) Reach.set(a, "radio", directory);
                    Reach.call(a, "switchMode", true);
                });
                assertTrue("the radio menu never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), LOAD_MS));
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
    static List<Channel> list(MainActivity a, boolean pop) {
        return (List<Channel>) Reach.field(a, pop ? "splitPickerChannels" : "shown");
    }

    private static ListView rows(MainActivity a, boolean pop) {
        return (ListView) Reach.field(a, pop ? "splitPickerList" : "channelList");
    }

    static String count(MainActivity a, boolean pop) {
        return ((TextView) Reach.field(a, pop ? "splitPickerCount" : "middleCount")).getText().toString();
    }

    /** How many there are, without which of them has the highlight. */
    static String total(MainActivity a, boolean pop) {
        String all = count(a, pop).replaceAll("^\\d+ of ", "");
        assertTrue("it doesn't say of what: " + all, all.matches("\\d+ stations?( .*)?"));
        return all.substring(0, all.indexOf(' '));
    }

    static void loaded(ActivityScenario<MainActivity> scenario, boolean pop) {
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
            assertEquals("all of them, not only those loaded", String.valueOf(all), total(a, pop));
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
            assertEquals("the title holds the whole number still", String.valueOf((int) Reach.call(a, "listTotal", pop)), total(a, pop));
        });
    }

    private static Object all(MainActivity a, boolean pop) {
        return ((Object[]) Reach.field(a, "allLists"))[pop ? 1 : 0];
    }

    /** The highlighted row's number, as the count after the title tells it: "3 of 877 stations". */
    private static int numberOf(MainActivity a, boolean pop) {
        String said = count(a, pop);
        assertTrue("no number of the highlighted row: " + said, said.contains(" of "));
        return Integer.parseInt(said.substring(0, said.indexOf(' ')));
    }

    private static char letterAt(MainActivity a, boolean pop, int row) {
        return LetterJump.letter(((Channel) rows(a, pop).getAdapter().getItem(row)).name);
    }

    /**
     * A held ▼ in the list of all the stations (owner, 2026-12-28: "see if the letter jump can work smoothly for radio
     * when all stations are present"): past what is loaded only the letter shows, going on through A to Z; where the
     * key is let go, that letter's part of the directory is loaded and takes the list's place, the highlight on the
     * letter's first station. Not the tens of thousands before it, as until then. ▲ goes back the same way.
     */
    private static void aHeldKeyGoesStraightToALetter(ActivityScenario<MainActivity> scenario, boolean pop) {
        // Where the letters start is asked for while the list is open: a dozen seconds, once a day.
        assertTrue("where the letters start was never asked", Reach.waitFor(scenario,
                a -> Reach.field(Reach.field(a, "radio"), "marks") != null, LOAD_MS));
        int loadedFirst = Reach.read(scenario, a -> list(a, pop).size());
        scenario.onActivity(a -> {
            rows(a, pop).requestFocus();
            rows(a, pop).setSelection(0);
        });
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        long start = android.os.SystemClock.elapsedRealtime();
        Reach.hold(scenario, android.view.KeyEvent.KEYCODE_DPAD_DOWN, 3_600, a -> rows(a, pop));
        char letter = Reach.read(scenario, a -> (char) Reach.field(all(a, pop), "pending"));
        assertTrue("the held key came to no letter beyond what is loaded: " + (int) letter, letter >= 'F' && letter <= 'P');
        scenario.onActivity(a -> {
            TextView badge = (TextView) Reach.field(a, "letterBadge");
            assertEquals("the letter isn't shown", View.VISIBLE, badge.getVisibility());
            assertEquals(String.valueOf(letter), badge.getText().toString());
            assertEquals("nothing was loaded on the way", loadedFirst, list(a, pop).size());
        });
        assertTrue("the letter's stations never came", Reach.waitFor(scenario,
                a -> (char) Reach.field(all(a, pop), "pending") == LetterJump.NONE && letterAt(a, pop, rows(a, pop).getSelectedItemPosition()) == letter, 30_000));
        long took = android.os.SystemClock.elapsedRealtime() - start;
        assertTrue("it took " + took + " ms from the first key to " + letter, took < 20_000);
        Channel[] first = {null};
        int[] number = {0};
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        scenario.onActivity(a -> {
            ListView rows = rows(a, pop);
            int row = rows.getSelectedItemPosition();
            number[0] = numberOf(a, pop);
            assertTrue("its number is its place among those loaded, not among them all: " + number[0], number[0] > 8_000 && number[0] < 45_000);
            assertTrue("no station of the letter before above it", row > 0 && LetterJump.before(letterAt(a, pop, row - 1), letter));
            assertTrue("all the stations before it were loaded: " + list(a, pop).size(), list(a, pop).size() < 3 * RadioRepository.PAGE);
            assertTrue("the list doesn't know of the stations before these", (boolean) Reach.call(all(a, pop), "before"));
            assertEquals("the number is still all of them", String.valueOf((int) Reach.call(a, "listTotal", pop)), total(a, pop));
            assertTrue((int) Reach.call(a, "listTotal", pop) > 50_000);
            aToZ(list(a, pop));
            first[0] = (Channel) rows.getAdapter().getItem(row);
        });
        // The part before comes by itself when the letter starts near the top; the highlight stays on its station.
        assertTrue("it never finished loading", Reach.waitFor(scenario, a -> !(boolean) Reach.field(all(a, pop), "loading"), LOAD_MS));
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        scenario.onActivity(a -> {
            ListView rows = rows(a, pop);
            assertEquals("the highlight left its station", first[0].key(), ((Channel) rows.getAdapter().getItem(rows.getSelectedItemPosition())).key());
            assertEquals("its number changed when the part before came", number[0], numberOf(a, pop));
            assertTrue("fewer than " + MainActivity.NEAR_END + " stations above it, and no part before came",
                    rows.getSelectedItemPosition() >= MainActivity.NEAR_END || !(boolean) Reach.call(all(a, pop), "before"));
            aToZ(list(a, pop));
        });
        // And back up: to an earlier letter, through what is loaded or beyond it.
        Reach.hold(scenario, android.view.KeyEvent.KEYCODE_DPAD_UP, 1_500, a -> rows(a, pop));
        boolean earlier = Reach.waitFor(scenario, a -> (char) Reach.field(all(a, pop), "pending") == LetterJump.NONE
                && !(boolean) Reach.field(all(a, pop), "loading")
                && LetterJump.before(letterAt(a, pop, rows(a, pop).getSelectedItemPosition()), letter), 30_000);
        assertTrue("▲ never came to an earlier letter than " + letter + ": " + Reach.read(scenario, a -> {
            int row = rows(a, pop).getSelectedItemPosition();
            return "row " + row + " of " + list(a, pop).size() + " (" + (row < 0 ? "none" : ((Channel) rows(a, pop).getAdapter().getItem(row)).name)
                    + "), going to " + (int) (char) Reach.field(all(a, pop), "pending") + ", loading " + Reach.field(all(a, pop), "loading")
                    + ", the list has the highlight: " + rows(a, pop).hasFocus();
        }), earlier);
        scenario.onActivity(a -> {
            int row = rows(a, pop).getSelectedItemPosition();
            char now = letterAt(a, pop, row);
            assertTrue("not on that letter's first station", row == 0 || letterAt(a, pop, row - 1) != now);
            aToZ(list(a, pop));
        });
        assertTrue("the letter stayed on screen", Reach.waitFor(scenario,
                a -> ((View) Reach.field(a, "letterBadge")).getVisibility() != View.VISIBLE, 5_000));
    }

    @Test
    public void aHeldKeyGoesStraightToALettersStations() {
        inRadio(scenario -> aHeldKeyGoesStraightToALetter(scenario, false));
    }

    /**
     * A letter whose stations are still loading isn't shown over full screen, opened meanwhile: neither left there,
     * nor put there when the stations come (found in the audit of 2026-12-28).
     */
    @Test
    public void aLetterStillLoadingIsntShownOverFullScreen() {
        inRadio(scenario -> {
            scenario.onActivity(a -> {
                rows(a, false).requestFocus();
                rows(a, false).setSelection(0);
            });
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Reach.hold(scenario, android.view.KeyEvent.KEYCODE_DPAD_DOWN, 3_600, a -> rows(a, false));
            scenario.onActivity(a -> {
                assertTrue("the held key came to no letter beyond what is loaded", (char) Reach.field(all(a, false), "pending") != LetterJump.NONE);
                assertEquals("the letter isn't shown", View.VISIBLE, ((View) Reach.field(a, "letterBadge")).getVisibility());
                Reach.call(a, "play", new ArrayList<>(list(a, false).subList(0, 3)), 0, true);
            });
            assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            long until = android.os.SystemClock.elapsedRealtime() + 40_000;
            boolean landed = false;
            while (!landed && android.os.SystemClock.elapsedRealtime() < until) {
                landed = Reach.read(scenario, a -> {
                    assertNotEquals("the letter lies over full screen", View.VISIBLE, ((View) Reach.field(a, "letterBadge")).getVisibility());
                    return (char) Reach.field(all(a, false), "pending") == LetterJump.NONE && !(boolean) Reach.field(all(a, false), "loading");
                });
                android.os.SystemClock.sleep(100);
            }
            assertTrue("the letter's stations never came", landed);
            android.os.SystemClock.sleep(500);
            scenario.onActivity(a -> assertNotEquals("the letter came over full screen with its stations", View.VISIBLE,
                    ((View) Reach.field(a, "letterBadge")).getVisibility()));
        });
    }

    @Test
    public void inTheChangeStationPopUpAHeldKeyGoesStraightToALetterToo() {
        inRadio(scenario -> {
            scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(list(a, false).subList(1000, 1003)), 0, true));
            assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
            loaded(scenario, true);
            aHeldKeyGoesStraightToALetter(scenario, true);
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
            assertEquals("the count is what is listed", String.valueOf(metal.size()), total(a, pop));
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

    /**
     * Prime time alone lists every station of every country it is prime time in (owner, 2026-12-28: "look at radio's
     * prime time filter to apply to all countries"; until then it was the most listened-to stations of those
     * countries, 300 at most). At 10:00 UTC that is Australia's east and the Pacific: a few thousand stations.
     */
    @Test
    public void primeTimeListsEveryStationOfItsCountries() {
        long tenUtc = 1_798_452_000_000L; // 2026-12-28 10:00 UTC
        PrimeTime.clock = () -> tenUtc;
        try {
            inRadio(scenario -> {
                Set<String> prime = new HashSet<>();
                int[] directorys = {0};
                scenario.onActivity(a -> {
                    prime.addAll(PrimeTime.countries());
                    for (Object g : (List<?>) Reach.field(a, "radioCountries")) if (prime.contains(((Group) g).id)) directorys[0] += ((Group) g).count;
                    Reach.call(a, "setPrimeOnly", true);
                    Reach.call(a, "changeRadioFilter", false);
                });
                assertTrue("Australia isn't in prime time at 10:00 UTC: " + prime, prime.contains("AU") && !prime.contains("US") && !prime.contains("DE"));
                loaded(scenario, false);
                scenario.onActivity(a -> {
                    List<Channel> listed = list(a, false);
                    Set<String> countries = new HashSet<>();
                    for (Channel c : listed) {
                        assertTrue(c.name + " is of " + c.country, prime.contains(c.country));
                        countries.add(c.country);
                    }
                    assertTrue("of one country only: " + countries, countries.size() > 2 && countries.contains("AU"));
                    // The directory's own numbers for those countries; a stream it lists twice is here once.
                    assertTrue(listed.size() + " listed, the directory has " + directorys[0], listed.size() > 300
                            && listed.size() > directorys[0] * 0.9 && listed.size() <= directorys[0]);
                    assertEquals("the count is what is listed", String.valueOf(listed.size()), total(a, false));
                    aToZ(listed);
                    assertEquals("kept by country while the filter is on", listed.size(), (int) Reach.call(Reach.field(a, "radio"), "severalKept"), listed.size() / 10);
                    Reach.call(a, "setPrimeOnly", false);
                    assertEquals("let go of with the filter off", 0, (int) Reach.call(Reach.field(a, "radio"), "severalKept"));
                    Reach.call(a, "changeRadioFilter", false);
                });
                loaded(scenario, false);
            });
        } finally {
            PrimeClock.reset();
        }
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
            assertTrue("only " + greek(got) + " Greek names", greek(got) > 300);
        } finally {
            I18n.set("en");
        }
        assertFalse(I18n.ownLettersFirst());
    }

    /**
     * A jump to a letter with menus in Greek (owner, 2026-12-28: the letter jump in the list of all the stations): the
     * Greek names, at the directory's end, aren't read for it, and going back to the start brings them in between the
     * digits and A. After the digits a held key has no letter to jump to there: the Greek ones come first.
     */
    @Test
    public void inGreekMenusAJumpLeavesTheGreekNamesForTheWayBack() throws Exception {
        try {
            I18n.set("el");
            assertEquals(LetterJump.NONE, LetterJump.next(LetterJump.DIGITS, 1));
            assertEquals('C', LetterJump.next('B', 1));
            RadioRepository radio = new RadioRepository();
            RadioRepository.AllStations from = radio.allStations(radio.startFor('B'));
            from.reach('B');
            List<Channel> got = new ArrayList<>();
            from.load(0, 1, got::addAll);
            assertEquals("no Greek name for the jump", 0, greek(got));
            assertTrue(from.before());
            for (int part = 0; part < 10 && from.before(); part++) from.loadBefore(got.size(), got::addAll);
            assertFalse("the start wasn't reached", from.before());
            I18n.sortByName(got);
            assertTrue("only " + greek(got) + " Greek names", greek(got) > 300);
            assertEquals("the digits first", LetterJump.DIGITS, LetterJump.letter(got.get(0).name));
            int firstGreek = -1, firstLatin = -1;
            for (int i = 0; i < got.size() && firstLatin < 0; i++) {
                char first = LetterJump.letter(got.get(i).name);
                if (firstGreek < 0 && isGreek(first)) firstGreek = i;
                if (first >= 'A' && first <= 'Z') firstLatin = i;
            }
            assertTrue("Greek names before A: " + firstGreek + ", " + firstLatin, firstGreek > 0 && firstGreek < firstLatin);
        } finally {
            I18n.set("en");
        }
    }

    private static int greek(List<Channel> stations) {
        int greek = 0;
        for (Channel c : stations) {
            if (isGreek(LetterJump.letter(c.name))) greek++;
        }
        return greek;
    }

    /** Whether a letter to jump by is one of the Greek alphabet's. */
    private static boolean isGreek(char letter) {
        return letter >= 'Α' && letter <= 'Ω';
    }

    /** Choices that open while a letter's stations are on their way are about a row that is there: the letter goes, and the list stays (review of 2026-12-30). */
    @Test
    public void choicesOverTheListGiveUpALetterStillLoading() {
        inRadio(scenario -> givesUpTheLetter(scenario, false));
    }

    /** The same in the Change station pop-up. */
    @Test
    public void choicesOverThePopUpGiveUpALetterStillLoading() {
        inRadio(scenario -> {
            scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(list(a, false).subList(1000, 1003)), 0, true));
            assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
            loaded(scenario, true);
            givesUpTheLetter(scenario, true);
        });
    }

    private static void givesUpTheLetter(ActivityScenario<MainActivity> scenario, boolean pop) {
        assertTrue("where the letters start was never asked", Reach.waitFor(scenario, a -> Reach.field(Reach.field(a, "radio"), "marks") != null, LOAD_MS));
        scenario.onActivity(a -> {
            rows(a, pop).requestFocus();
            rows(a, pop).setSelection(0);
        });
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Reach.hold(scenario, android.view.KeyEvent.KEYCODE_DPAD_DOWN, 3_600, a -> rows(a, pop));
        Channel[] first = {null};
        scenario.onActivity(a -> {
            assertTrue("the held key came to no letter beyond what is loaded", (char) Reach.field(all(a, pop), "pending") != LetterJump.NONE);
            first[0] = list(a, pop).get(0);
            if (pop) Reach.call(a, "pickerRowOptions");
            else Reach.call(a, "longPressRow", rows(a, pop).getSelectedItemPosition());
            assertTrue("Hold OK opened nothing", (boolean) Reach.call(a, "listPickerShowing"));
            assertNotEquals("the letter lies over the choices", View.VISIBLE, ((View) Reach.field(a, "letterBadge")).getVisibility());
        });
        long until = android.os.SystemClock.elapsedRealtime() + 15_000; // a letter's stations take a few seconds
        while (android.os.SystemClock.elapsedRealtime() < until) {
            scenario.onActivity(a -> {
                assertNotEquals("the letter came over the choices", View.VISIBLE, ((View) Reach.field(a, "letterBadge")).getVisibility());
                assertEquals("other stations came under the choices", first[0].key(), list(a, pop).get(0).key());
            });
            android.os.SystemClock.sleep(250);
        }
        scenario.onActivity(a -> {
            assertFalse("still loading, so nothing further would be loaded", (boolean) Reach.field(all(a, pop), "loading"));
            Reach.call(a, "hideListPicker");
        });
    }

    /**
     * A part that was on its way when a jump began, and that the list was never told of as the jump was given up: its stations
     * come above the others with the next part, and the rows keep their places among them all (review of 2026-12-30: up to
     * 2,000 too high).
     */
    @Test
    public void aPartLeftForAJumpDoesntPutTheNumbersOut() {
        afterAPartIsLeft((scenario, at, place) -> {
            scenario.onActivity(a -> Reach.call(a, "loadFurther", false, rows(a, false).getCount() - 1));
            comesAboveInItsPlace(scenario, at, place);
        });
    }

    /** The same when the list is filled again before the next part comes, as when something in Settings changes. */
    @Test
    public void norWhenTheListIsFilledAgainMeanwhile() {
        afterAPartIsLeft((scenario, at, place) -> {
            scenario.onActivity(a -> Reach.call(a, "showListsAnew"));
            comesAboveInItsPlace(scenario, at, place);
        });
    }

    /** With nothing before the part that was left, ▲ at the top of the list still brings it. */
    @Test
    public void aLeftPartAtTheStartComesByScrollingUp() {
        afterAPartIsLeft((scenario, at, place) -> {
            scenario.onActivity(a -> {
                Object from = Reach.field(all(a, false), "from");
                Reach.set(from, "low", 0); // as if it had been the directory's first
                Reach.set(from, "before", false);
                Reach.call(a, "loadFurther", false, 0);
            });
            assertTrue("▲ brings nothing", Reach.waitFor(scenario, a -> rowOf(a, at) > 100, 30_000));
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(all(a, false), "loading"), 30_000));
            scenario.onActivity(a -> {
                assertEquals("the first of them all", 0, (int) Reach.field(all(a, false), "base"));
                assertFalse("asked for again and again", (boolean) Reach.field(all(a, false), "missed"));
            });
        });
    }

    private interface Left {
        /** @param at the list's first station, {@code place}: how many come before it among them all */
        void run(ActivityScenario<MainActivity> scenario, Channel at, int place);
    }

    /** After a jump to a letter, with the part before it read for the list and left for another jump that was given up. */
    private static void afterAPartIsLeft(Left then) {
        inRadio(scenario -> {
            aHeldKeyGoesStraightToALetter(scenario, false);
            assertTrue("never at rest", Reach.waitFor(scenario, a -> !(boolean) Reach.field(all(a, false), "loading"), 30_000));
            RadioRepository.AllStations from = Reach.read(scenario, a -> (RadioRepository.AllStations) Reach.field(all(a, false), "from"));
            int told = Reach.read(scenario, a -> (int) Reach.field(all(a, false), "told")), low = from.low();
            Channel at = Reach.read(scenario, a -> list(a, false).get(0));
            int place = Reach.read(scenario, a -> (int) Reach.field(all(a, false), "base"));
            try {
                from.loadBefore(told, page -> true); // read, and never told of
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            assertTrue("nothing came before it", from.low() < low);
            scenario.onActivity(a -> {
                Object all = all(a, false);
                Reach.set(all, "loading", true); // as while that part was read
                Reach.set(all, "pending", 'Z');
                Reach.call(a, "jumpToPlace", false);
                Reach.call(a, "giveUpJumps");
                assertFalse((boolean) Reach.field(all, "loading"));
            });
            then.run(scenario, at, place);
        });
    }

    private static int rowOf(MainActivity a, Channel c) {
        for (int i = 0; i < list(a, false).size(); i++) if (list(a, false).get(i).key().equals(c.key())) return i;
        return -1;
    }

    private static void comesAboveInItsPlace(ActivityScenario<MainActivity> scenario, Channel at, int place) {
        assertTrue("none came above it", Reach.waitFor(scenario, a -> rowOf(a, at) > 100 && !(boolean) Reach.field(all(a, false), "loading"), 30_000));
        scenario.onActivity(a -> {
            int now = (int) Reach.field(all(a, false), "base") + rowOf(a, at);
            assertTrue("its place went from " + place + " to " + now, Math.abs(now - place) < 150); // give or take those listed twice or left out
        });
    }
}
