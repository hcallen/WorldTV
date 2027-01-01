package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The globe has filters of its own, and a category chosen on it is the highlighted country's. OK lends them to Search & browse, where BACK
 * goes back to the globe; Search & browse keeps its own (owner, 2026-12-31), in TV and Radio alike. Real catalog data.
 */
@RunWith(AndroidJUnit4.class)
public class GlobeFiltersTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    /** With no filter and no country chosen Radio's globe says how many stations there are, as TV's its channels (review of 2026-12-31: an empty line). */
    @Test
    public void radiosGlobeSaysHowManyStationsThereAre() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((java.util.List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            RadioBrowse radio = Reach.read(scenario, a -> (RadioBrowse) Reach.field(a, "radioBrowse"));
            String country = radio.country(), genre = radio.genre();
            try {
                scenario.onActivity(a -> {
                    radio.clear();
                    Reach.call(a, "showGlobe", "US");
                });
                assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected() != null
                        && (boolean) Reach.call(a, "globeShowing"), 30_000));
                scenario.onActivity(a -> {
                    Reach.call(a, "chooseGlobeCountry", "*");
                    String says = ((android.widget.TextView) Reach.field(a, "globeMeta")).getText().toString();
                    assertTrue("no country: " + says, says.matches("[0-9]{5} stations in all countries")); // some 69,000 of them
                    Reach.call(a, "hideGlobe");
                    Reach.call(a, "showRadioCountries", null, false);
                    assertEquals("Search & browse's All countries", says.substring(0, 5), Reach.choices(a).get(0)[3]);
                    Reach.call(a, "hideListPicker");
                });
            } finally {
                scenario.onActivity(a -> {
                    radio.genre(genre);
                    radio.country(country);
                    Reach.call(a, "switchMode", false);
                });
            }
        }
    }

    /**
     * With Hide streams that failed on and one that did, the directory's number isn't what All countries shows: none is said, on
     * the card or in the country filter, as for a single country (review of 2026-12-31). TV counts its channels itself.
     */
    @Test
    public void radiosGlobeSaysNoNumberWhileFailedStationsAreHidden() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_hideFailed", "set_broadcastLang");
        Reach.prefs("worldtv").edit().putString("set_hideFailed", "off").putString("set_broadcastLang", "any").commit();
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "radioCountry", "genre.*", "primeOnly");
        Reach.prefs("worldtv_state").edit().remove("primeOnly").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((java.util.List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> {
                android.content.SharedPreferences own = Reach.prefs("worldtv-test-stats");
                own.edit().clear().commit();
                Reach.set(a, "stats", new Stats(own));
                ((RadioBrowse) Reach.field(a, "radioBrowse")).clear();
                Reach.call(a, "showGlobe", "US");
            });
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected() != null
                    && (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                saysHowMany(a, "nothing is hidden", true);
                Reach.prefs("worldtv").edit().putString("set_hideFailed", "on").commit();
                saysHowMany(a, "none has failed", true);
                Channel station = new Channel(true, "failed-station", "A station");
                station.country = "US";
                station.sources.add(new Channel.Source("https://example.com/station", null, null, null, null, false));
                ((Stats) Reach.field(a, "stats")).failed(station);
                saysHowMany(a, "one that failed is hidden", false);
                Reach.prefs("worldtv").edit().putString("set_hideFailed", "off").commit();
                saysHowMany(a, "it is shown again", true);
                Reach.call(a, "hideGlobe");
                Reach.call(a, "switchMode", false);
            });
        } finally {
            set.run();
            state.run();
        }
    }

    /** What was added last is all known: with nothing of it for the filters All countries says so too, as every country does (review of 2026-12-31). */
    @Test
    public void radiosGlobeSaysNoneWhereNothingNewFitsTheFilters() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang", "set_hideFailed");
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "radioCountry", "genre.*", "primeOnly", "addedOnly", "globeFilters");
        Reach.prefs("worldtv").edit().putString("set_broadcastLang", "tlh").remove("set_hideFailed").commit(); // Klingon
        Reach.prefs("worldtv_state").edit().remove("primeOnly").putString("addedOnly", "on").putString("globeFilters", "{\"lang\":\"tlh\",\"addedOnly\":\"on\"}").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((java.util.List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> ((RadioBrowse) Reach.field(a, "radioBrowse")).clear());
            assertTrue("what is new never came", Reach.waitFor(scenario, a -> Reach.call(a, "newCounts", "") != null, 60_000));
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                Reach.call(a, "chooseGlobeCountry", "*");
                assertEquals("No stations found.", ((android.widget.TextView) Reach.field(a, "globeMeta")).getText().toString());
                Reach.call(a, "showGlobeCountries", (Object) null);
                assertEquals("0", Reach.choices(a).get(0)[3]);
                Reach.call(a, "hideListPicker");
                Reach.call(a, "hideGlobe");
                Reach.call(a, "showRadioCountries", null, false);
                assertEquals("Search & browse", "0", Reach.choices(a).get(0)[3]);
                Reach.call(a, "hideListPicker");
                Reach.call(a, "switchMode", false);
            });
        } finally {
            set.run();
            state.run();
        }
    }

    /** TV knows its numbers: with filters that nothing fits every country is there, all with 0 as in Search & browse, and no Device country. */
    @Test
    public void tvsGlobeSaysNoneWhereNothingFitsTheFilters() {
        Runnable set = Reach.keep(Reach.prefs("worldtv_state"), "globeFilters");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected() != null
                    && (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                Reach.call(a, "hideGlobe");
                Reach.prefs("worldtv_state").edit().putString("globeFilters", "{\"lang\":\"tlh\"}").commit(); // Klingon
                Reach.call(a, "showGlobe", "US");
                Reach.call(a, "showGlobeCountries", (Object) null);
                java.util.List<String[]> items = Reach.choices(a);
                assertTrue("only " + items.size() + " countries", items.size() > 50);
                for (String[] i : items) {
                    assertEquals(i[1], "0", i[3]);
                    assertTrue("Device country has nothing", !i[0].equals("device"));
                }
                Reach.call(a, "hideListPicker");
                Reach.call(a, "hideGlobe");
            });
        } finally {
            set.run();
        }
    }

    private static void saysHowMany(MainActivity a, String when, boolean says) {
        Reach.call(a, "chooseGlobeCountry", "US");
        Reach.call(a, "chooseGlobeCountry", "*");
        String card = ((android.widget.TextView) Reach.field(a, "globeMeta")).getText().toString();
        assertEquals(when + ", the card: " + card, says, card.matches("[0-9]{5} stations in all countries"));
        if (!says) assertEquals(when, "", card);
        Reach.call(a, "showGlobeCountries", (Object) null);
        String all = Reach.choices(a).get(0)[3];
        assertEquals(when + ", All countries: " + all, says, all.matches("[0-9]{5}"));
        if (!says) assertEquals(when, "", all);
        Reach.call(a, "hideListPicker");
    }

    @Test
    public void aCategoryChosenOnTheGlobeComesWithItsCountry() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Object[] was = new Object[2];
            scenario.onActivity(a -> {
                was[0] = Reach.field(a, "browseCountry");
                was[1] = Reach.field(a, "browseCategory");
                Reach.set(a, "browseCountry", "US");
                Reach.set(a, "browseCategory", null);
            });
            try {
                AtomicReference<String> filters = new AtomicReference<>();
                chooseOnTheGlobe(scenario, "news");
                scenario.onActivity(a -> filters.set(Reach.field(a, "browseCountry") + " · " + Reach.field(a, "browseCategory")));
                assertEquals("TV: Search & browse after OK on the globe", "JP · news", filters.get());
            } finally {
                scenario.onActivity(a -> {
                    Reach.set(a, "browseCountry", was[0]);
                    Reach.set(a, "browseCategory", was[1]);
                    Reach.call(a, "saveBrowse");
                });
            }

            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> {
                Object countries = Reach.field(a, "radioCountries");
                return countries instanceof java.util.List && !((java.util.List<?>) countries).isEmpty();
            }, 60_000));
            AtomicReference<RadioBrowse> radio = new AtomicReference<>();
            String[] radioWas = new String[2];
            scenario.onActivity(a -> {
                RadioBrowse r = (RadioBrowse) Reach.field(a, "radioBrowse");
                radio.set(r);
                radioWas[0] = r.country();
                radioWas[1] = r.genre();
                r.country("US");
            });
            try {
                chooseOnTheGlobe(scenario, "news");
                assertEquals("Radio: Search & browse after OK on the globe", "JP · news",
                        radio.get().country() + " · " + radio.get().genre());
            } finally {
                radio.get().genre(radioWas[1]);
                radio.get().country(radioWas[0]);
                scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            }
        }
    }

    /** Every filter of Search & browse and of the globe, put back after a test. */
    private static Runnable keepFilters() {
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "radioCountry", "radioGenre", "quality",
                "addedOnly", "primeOnly", "ownFilters", "globeFilters", "globeLang", "globePage"), lang = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang", "set_primeFrom", "set_primeTo");
        return () -> {
            state.run();
            lang.run();
        };
    }

    /** As after an install: nothing chosen yet, in Search & browse or on the globe. */
    private static void nothingChosen() {
        Reach.startOnTheMenu();
        Reach.prefs("worldtv_state").edit().remove("browseCountry").remove("radioCountry").remove("radioGenre").remove("quality").remove("addedOnly")
                .remove("primeOnly").remove("ownFilters").remove("globeFilters").remove("globeLang").remove("globePage").commit();
    }

    /** Opens the globe from the menu, as OK on its entry does, and waits until it has turned to that country. */
    private static void openGlobe(ActivityScenario<MainActivity> scenario, String country) {
        scenario.onActivity(a -> choose(a, Group.GLOBE));
        assertTrue("the globe never opened on " + country, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && country.equals(on(a)), 60_000));
    }

    /** The country the globe is on, by its ISO code. */
    private static String on(MainActivity a) {
        Object id = Reach.call(a, "globeCountryId");
        return id == null ? "none" : Util.isoCode((String) id);
    }

    /** OK on that entry of the menu. */
    private static void choose(MainActivity a, int type) {
        List<?> groups = (List<?>) Reach.field(a, "groups");
        for (int i = 0; i < groups.size(); i++) if (((Group) groups.get(i)).type == type) {
            Reach.call(a, "chooseMenuEntry", i);
            return;
        }
        throw new AssertionError("no such entry: " + type);
    }

    private static String filters(MainActivity a) {
        return ((String) Reach.call(a, "filtersNow")).replace("\"", "");
    }

    /**
     * Owner (2026-12-31): "it seems like when the app loads, it sets the filter on the globe to my devices country which affects the search
     * and browse", "I'd prefer if search and browse was all countries by default": neither a start with nothing chosen yet nor the globe,
     * which opens on the TV's own country by itself, chooses anything there.
     */
    @Test
    public void searchAndBrowseStartsOnAllCountries() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                assertNull("at the start", Reach.field(a, "browseCountry"));
                assertEquals("{}", filters(a));
            });
            openGlobe(scenario, Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry")));
            scenario.onActivity(a -> {
                Reach.call(a, "chooseGlobeCategory", "news");
                choose(a, Group.SEARCH);
                assertEquals("after a category on the globe", "{}", filters(a));
            });
        } finally {
            putBack.run();
        }
    }

    /**
     * Owner (2026-12-31): "is there some way to disconnect the filters on the globe with the filter on the search and browse": the globe opens
     * with its own and remembers them, and Search & browse keeps its own, and its list, whatever is chosen on the globe.
     */
    @Test
    public void theGlobesFiltersAreItsOwn() {
        Runnable putBack = keepFilters();
        nothingChosen();
        Reach.prefs("worldtv").edit().putString("set_primeFrom", "1200").putString("set_primeTo", "1200").commit(); // all day, whenever this runs
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Object[] list = new Object[1];
            String own = "{browseCountry:FR,browseCategory:news,primeOnly:on,lang:fr}";
            scenario.onActivity(a -> {
                Reach.call(a, "setPrimeOnly", true);
                Reach.call(a, "setBroadcastLanguage", "fr");
                Reach.call(a, "chooseBrowseCountry", "FR", true);
                Reach.call(a, "chooseBrowseCategory", "news", true);
                assertEquals(own, filters(a));
                list[0] = Reach.field(a, "shown");
                assertFalse("nothing listed, so this checks nothing", Reach.shown(a).isEmpty());
            });
            openGlobe(scenario, Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry")));
            scenario.onActivity(a -> {
                assertEquals("the globe took Search & browse's", "{}", filters(a));
                Reach.call(a, "chooseGlobeCountry", "JP");
                Reach.call(a, "chooseGlobeCategory", "news");
                Reach.call(a, "setQuality", "720");
                Reach.call(a, "filtersChanged");
                choose(a, Group.SEARCH);
                assertEquals("Search & browse's", own, filters(a));
                assertEquals("FR · news", Reach.field(a, "browseCountry") + " · " + Reach.field(a, "browseCategory"));
                assertSame("its list was made again", list[0], Reach.field(a, "shown"));
            });
            openGlobe(scenario, "JP");
            scenario.onActivity(a -> {
                assertEquals("the globe's, the next time", "{browseCountry:JP,browseCategory:news,quality:720}", filters(a));
                Reach.call(a, "clearGlobeFilters");
                assertEquals("{}", filters(a));
                choose(a, Group.RECENT);
                assertEquals("✕ on the globe cleared Search & browse's", own, filters(a));
            });
        } finally {
            putBack.run();
        }
    }

    /**
     * Owner (2026-12-31): "if someoe goes to a country via the globe it changes the filters on search and browse when they navigate to the
     * channels and when they press return it takes them back to the globe and retains whatever filters were on search and browse before the
     * user navigated there via the globe". With what was searched for.
     */
    @Test
    public void backFromACountrysChannelsGoesToTheGlobe() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            String own = "{browseCountry:FR,browseCategory:news}";
            scenario.onActivity(a -> {
                Reach.call(a, "chooseBrowseCountry", "FR", true);
                Reach.call(a, "chooseBrowseCategory", "news", true);
                Reach.call(Reach.field(a, "browsePill"), "set", "24");
                Reach.call(a, "runSearch", "24");
            });
            List<String> names = Reach.read(scenario, GlobeFiltersTest::listed);
            assertFalse("nothing found, so this checks nothing", names.isEmpty());
            openGlobe(scenario, Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry")));
            for (String country : new String[]{"JP", "none"}) { // none: every country's
                scenario.onActivity(a -> {
                    Reach.call(a, "chooseGlobeCountry", country.equals("none") ? "*" : country);
                    ((android.view.View) Reach.field(a, "globe")).requestFocus();
                });
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue("OK never opened " + country, Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing") && Reach.channelList(a).hasFocus()));
                scenario.onActivity(a -> {
                    List<Channel> shown = Reach.shown(a);
                    assertFalse(shown.isEmpty());
                    if (country.equals("JP")) for (Channel c : shown) assertEquals(c.name, "JP", c.country);
                    else assertTrue("only " + shown.size(), shown.size() > 5000);
                    String keys = Reach.words(a, "hintsView");
                    assertTrue(keys, keys.contains("Go to globe"));
                });
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertTrue("BACK didn't go back to the globe on " + country, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && country.equals(on(a)), 5_000));
            }
            scenario.onActivity(a -> {
                choose(a, Group.SEARCH);
                assertEquals(own, filters(a));
                assertEquals("24", ((android.widget.TextView) Reach.field(a, "searchBox")).getText().toString());
                assertEquals("its list", names, listed(a));
            });
            assertTrue("BACK no longer goes to the globe", Reach.waitFor(scenario, a -> !Reach.words(a, "hintsView").contains("Go to globe"), 3_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK from its own list goes to the menu", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "menuHasFocus") && !(boolean) Reach.call(a, "globeShowing"), 5_000));
        } finally {
            putBack.run();
        }
    }

    /**
     * Owner (2026-12-31): "when the globe initally is navigated to and just press ok when it's on you're home country, it takes you to search
     * and browse without any filters set": OK right away opens the channels, or the stations, of the country the globe opened on by itself.
     */
    @Test
    public void okRightAwayOpensTheCountryTheGlobeOpenedOn() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            String own = Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry"));
            scenario.onActivity(a -> {
                Reach.call(a, "clearBrowseFilters", false);
                Reach.call(a, "reopenCurrentGroup");
            });
            for (boolean radio : new boolean[]{false, true}) {
                if (radio) {
                    scenario.onActivity(a -> Reach.call(a, "switchMode", true));
                    assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
                }
                for (int time = 1; time <= 2; time++) {
                    String when = (radio ? "Radio" : "TV") + ", time " + time;
                    openGlobe(scenario, own);
                    Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                    assertTrue(when + ": OK opened nothing", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing") && !Reach.shown(a).isEmpty() && !(boolean) Reach.field(a, "loadingMore"), 30_000));
                    scenario.onActivity(a -> {
                        String country = radio ? ((RadioBrowse) Reach.field(a, "radioBrowse")).country() : (String) Reach.field(a, "browseCountry");
                        assertEquals(when, own, country == null ? "none" : Util.isoCode(country));
                        String title = Reach.words(a, "middleTitle");
                        assertTrue(when + ": " + title, title.endsWith(" " + ((Group) Reach.call(a, "globeCountry")).name()));
                        for (Channel c : Reach.shown(a)) assertEquals(when + ": " + c.name, own, Util.isoCode(c.country));
                    });
                    Reach.press(KeyEvent.KEYCODE_BACK);
                }
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        } finally {
            putBack.run();
        }
    }

    /**
     * Owner (2026-12-31): "another page that is pretty much the same as search and browse but not the actual search and browse so the selection
     * on the left menu stays on the globe", then "the filters will be locked to whatever you set on the globe": its title says them, and
     * the pop-up's in full screen don't change them. It has no search and no Random (owner, the same evening: "remove the search and random on
     * the globe channel page"), only the pills for category, language and quality (owner, minutes later), where ◀ held and ▲ go.
     */
    @Test
    public void theGlobesChannelsAreAPageOfItsOwn() {
        Runnable putBack = keepFilters(), plays = Reach.keepPlays();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                assertEquals("Search & browse", words(a));
                assertEquals("Search & browse", lit(a));
                Reach.call(a, "showGlobe", "FR");
            });
            assertTrue("the globe never turned to France", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("FR"), 60_000));
            scenario.onActivity(a -> {
                Reach.call(a, "chooseGlobeCategory", "news");
                ((android.view.View) Reach.field(a, "globe")).requestFocus();
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK never opened France", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing") && Reach.channelList(a).hasFocus()));
            String set = "{browseCountry:FR,browseCategory:news}";
            List<String> names = Reach.read(scenario, GlobeFiltersTest::listed);
            scenario.onActivity(a -> {
                assertEquals(set, filters(a));
                assertEquals("France · News", words(a));
                assertEquals("Globe", lit(a));
                assertTrue("the pills don't show", rowShows(a));
                assertEquals(java.util.Arrays.asList("category", "lang", "quality", "clear"), Reach.chipTags((android.view.ViewGroup) Reach.field(a, "browseCountryRow")));
                assertFalse("🔍 shows", ((android.view.View) Reach.field(a, "searchChip")).isShown() || ((android.view.View) Reach.field(a, "searchBox")).isShown());
                String keys = Reach.words(a, "hintsView").toLowerCase(java.util.Locale.ROOT);
                assertTrue(keys, keys.contains("jump to filters"));
                assertFalse(keys, keys.contains("search"));
            });
            for (boolean held : new boolean[]{false, true}) {
                if (held) Reach.hold(KeyEvent.KEYCODE_DPAD_LEFT);
                else Reach.press(KeyEvent.KEYCODE_DPAD_UP);
                assertTrue(held ? "◀ held" : "▲", Reach.waitFor(scenario, a -> Reach.chip(a, "browseCountryRow", "category").isFocused(), 5_000));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue("▼ didn't go back to the list", Reach.read(scenario, a -> Reach.channelList(a).hasFocus()));
            }
            // On the first pill there is no search to go to: ◀ is the menu's.
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ on the first pill didn't open the menu", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "menuHasFocus"), 5_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            scenario.onActivity(a -> Reach.channelList(a).requestFocus());
            // Another country in the pop-up over it in full screen: the page is as it was.
            Reach.playFullScreen(scenario, Reach.read(scenario, Reach::shown));
            scenario.onActivity(a -> {
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "choosePickerCountry", "DE", false);
                Reach.call(a, "setPrimeOnly", true);
                assertEquals("the test changes nothing", "DE", Reach.field(a, "browseCountry"));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
                assertEquals("after the pop-up", set, filters(a));
                assertEquals(names, listed(a));
                assertEquals("France · News", words(a));
            });
            // ◀ opens the menu on Globe, and OK there goes back to it.
            scenario.onActivity(a -> Reach.channelList(a).requestFocus());
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ didn't open the menu", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "menuHasFocus"), 5_000));
            assertEquals("the menu opens on", "Globe", Reach.read(scenario, a -> {
                android.widget.ListView menu = Reach.leftMenu(a);
                return name((Group) ((List<?>) Reach.field(a, "groups")).get(menu.getSelectedItemPosition()));
            }));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on Globe didn't go back to it", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("FR"), 5_000));
            scenario.onActivity(a -> {
                choose(a, Group.SEARCH);
                assertEquals("Search & browse", words(a));
                assertEquals("Search & browse", lit(a));
                assertEquals("{}", filters(a));
                assertTrue("Search & browse lost its row of icons", rowShows(a));
                assertTrue(Reach.chipTags((android.view.ViewGroup) Reach.field(a, "browseCountryRow")).containsAll(java.util.Arrays.asList("country", "random")));
                assertTrue("only " + Reach.shown(a).size(), Reach.shown(a).size() > 5000);
                // What was started from France's channels goes on through them, as from any other page.
                List<?> through = (List<?>) Reach.field(Reach.call(a, "active"), "playlist");
                assertEquals("CH+/-", names.size(), through.size());
            });
        } finally {
            putBack.run();
            plays.run();
        }
    }

    /**
     * Found in the review of 2026-12-31, on the globe's page with other filters in the pop-up over it: the lists downloaded again meanwhile
     * went by the pop-up's, under the page's title, and the globe had them after WorldTV was ended there.
     */
    @Test
    public void thePopUpsFiltersNeverStayOnTheGlobesPage() {
        Runnable putBack = keepFilters(), plays = Reach.keepPlays();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            visitJapan(scenario);
            List<String> names = Reach.read(scenario, GlobeFiltersTest::listed);
            Reach.playFullScreen(scenario, Reach.read(scenario, Reach::shown));
            scenario.onActivity(a -> {
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "choosePickerCountry", "DE", false);
                Reach.call(a, "showListsAnew"); // as when a refresh ends
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
                assertEquals(names, listed(a));
            });
            Reach.playFullScreen(scenario, Reach.read(scenario, Reach::shown));
            scenario.onActivity(a -> {
                Reach.call(a, "showSplitPicker", false);
                Reach.call(a, "choosePickerCountry", "DE", false);
                assertEquals("the test changes nothing", "DE", Reach.field(a, "browseCountry"));
            });
            scenario.recreate();
            Reach.tv(scenario);
            assertEquals("{browseCountry:JP}", Reach.prefs("worldtv_state").getString("globeFilters", "none").replace("\"", ""));
        } finally {
            putBack.run();
            plays.run();
        }
    }

    /**
     * Found in the review of 2026-12-31: after the globe's page Search & browse opened on that page's channel, far down its own list; its pills
     * were the globe's after the recent searches were cleared on the website; and what played from the page went over to Search & browse's
     * list when a filter was turned on there, if the page had been left by way of Recent.
     */
    @Test
    public void nothingOfTheGlobesPageIsLeftInSearchAndBrowse() {
        Runnable putBack = keepFilters(), plays = Reach.keepPlays();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            visitJapan(scenario);
            assertTrue("no highlight in the list", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ didn't open the menu", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "menuHasFocus"), 5_000));
            scenario.onActivity(a -> choose(a, Group.SEARCH));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("the row it opens on", 0, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));

            openGlobe(scenario, "JP");
            scenario.onActivity(a -> {
                Reach.call(a, "refreshRecentSearches", false); // as the website's Clear does
                choose(a, Group.SEARCH);
                android.view.View country = Reach.chip(a, "browseCountryRow", "country");
                assertFalse("the pill says " + country.getContentDescription(), country.isSelected());
            });

            visitJapan(scenario);
            int through = Reach.read(scenario, a -> Reach.shown(a).size());
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, false);
                choose(a, Group.RECENT);
                choose(a, Group.SEARCH);
                Reach.call(a, "setQuality", "720");
                Reach.call(a, "filtersChanged");
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("CH+/- goes through", through, (int) Reach.read(scenario, a -> ((List<?>) Reach.field(Reach.call(a, "active"), "playlist")).size()));
        } finally {
            putBack.run();
            plays.run();
        }
    }

    /**
     * Owner (2026-12-31): "can the filters for category, languag, and quality be available on the globe channel page and they'll sync with
     * the filterss on the globe": each one chosen on the page lists by it at once, is in its title and is the globe's, and Search & browse
     * keeps its own. TV and Radio, which has no quality.
     */
    @Test
    public void theGlobesPageHasFiltersThatAreTheGlobes() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            visitJapan(scenario);
            int all = Reach.read(scenario, a -> Reach.shown(a).size());
            assertEquals("nothing to clear yet", java.util.Arrays.asList("category", "lang", "quality"), Reach.read(scenario, a -> Reach.chipTags((android.view.ViewGroup) Reach.field(a, "browseCountryRow"))));
            pickOnThePage(scenario, "browseCountryRow", "category", "news");
            int news = Reach.read(scenario, a -> Reach.shown(a).size());
            assertTrue(news + " of " + all, news > 0 && news < all);
            assertEquals("Japan · News", Reach.read(scenario, GlobeFiltersTest::words));
            pickOnThePage(scenario, "browseCountryRow", "quality", "720");
            pickOnThePage(scenario, "browseCountryRow", "lang", "ja");
            String set = "{browseCountry:JP,browseCategory:news,quality:720,lang:ja}";
            scenario.onActivity(a -> {
                assertEquals(set, filters(a));
                assertEquals("Japan · News · Japanese · 720p or better", words(a));
                assertEquals("Globe", lit(a));
                assertFalse("nothing listed", Reach.shown(a).isEmpty());
                for (Channel c : Reach.shown(a)) assertTrue(c.name, c.country.equals("JP") && java.util.Arrays.asList(c.categories).contains("news"));
                for (String pill : new String[]{"category", "lang", "quality"}) assertTrue(pill + " isn't lit", Reach.chip(a, "browseCountryRow", pill).isSelected());
                Reach.channelList(a).requestFocus();
            });
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK didn't go back to the globe", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("JP"), 5_000));
            scenario.onActivity(a -> {
                assertEquals("on the globe", set, filters(a));
                for (String pill : new String[]{"category", "lang", "quality"}) assertTrue(pill + " isn't lit on the globe", Reach.chip(a, "globeFilterRow", pill).isSelected());
                choose(a, Group.SEARCH);
                assertEquals("Search & browse's own", "{}", filters(a));
            });
            visit(scenario, set);
            pickOnThePage(scenario, "browseCountryRow", "category", "*"); // and none again
            assertEquals("{browseCountry:JP,quality:720,lang:ja}", Reach.read(scenario, GlobeFiltersTest::filters));
            scenario.onActivity(a -> {
                choose(a, Group.SEARCH);
                assertEquals("kept for the globe", "{browseCountry:JP,quality:720,lang:ja}", Reach.prefs("worldtv_state").getString("globeFilters", "").replace("\"", ""));
            });
            // Owner (the same evening): "add a clear button to the filters pane on the globe channel list": the page's own three, and
            // neither its country nor what only the globe sets.
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "JP"));
            assertTrue("the globe never turned to Japan", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("JP"), 60_000));
            scenario.onActivity(a -> {
                Reach.call(a, "chooseGlobeCategory", "news");
                ((android.view.View) Reach.field(a, "globe")).requestFocus();
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK never opened Japan", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing") && filters(a).equals(set)));
            scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "clear").requestFocus());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("✕ left " + Reach.read(scenario, GlobeFiltersTest::filters), Reach.waitFor(scenario, a -> filters(a).equals("{browseCountry:JP}"), 5_000));
            scenario.onActivity(a -> {
                assertEquals("its list", all, Reach.shown(a).size());
                assertEquals("Japan", words(a));
                assertEquals("kept for the globe", "{browseCountry:JP}", Reach.prefs("worldtv_state").getString("globeFilters", "").replace("\"", ""));
                assertEquals("✕ stays with nothing to clear", java.util.Arrays.asList("category", "lang", "quality"), Reach.chipTags((android.view.ViewGroup) Reach.field(a, "browseCountryRow")));
                assertTrue("the highlight isn't on the first pill", Reach.chip(a, "browseCountryRow", "category").isFocused());
            });
            // Radio: its own row of pills, and its stations come from the directory.
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "JP")); // Radio has a country of its own there, none yet
            assertTrue("the globe never turned to Japan", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("JP"), 60_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("no stations", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing") && !Reach.shown(a).isEmpty() && !(boolean) Reach.field(a, "loadingMore"), 30_000));
            scenario.onActivity(a -> assertEquals(java.util.Arrays.asList("category", "lang"), Reach.chipTags((android.view.ViewGroup) Reach.field(a, "recentSearchRow"))));
            List<String> every = Reach.read(scenario, GlobeFiltersTest::listed);
            pickOnThePage(scenario, "recentSearchRow", "category", "news");
            assertEquals("✕ in Radio", java.util.Arrays.asList("category", "lang", "clear"), Reach.read(scenario, a -> Reach.chipTags((android.view.ViewGroup) Reach.field(a, "recentSearchRow"))));
            assertTrue("Radio's title", Reach.read(scenario, GlobeFiltersTest::words).contains("News"));
            assertTrue("no news stations, or all of them", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && !(boolean) Reach.field(a, "loadingMore") && !listed(a).equals(every), 30_000));
            scenario.onActivity(a -> Reach.chip(a, "recentSearchRow", "clear").requestFocus());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("✕ didn't bring Radio's whole list back", Reach.waitFor(scenario, a -> words(a).equals("Japan") && !(boolean) Reach.field(a, "loadingMore") && listed(a).equals(every), 30_000));
            pickOnThePage(scenario, "recentSearchRow", "category", "news");
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK from a pill didn't go back to the globe", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("JP"), 5_000));
            assertTrue("Radio's category isn't the globe's", Reach.read(scenario, a -> Reach.chip(a, "globeFilterRow", "category").isSelected()));
            scenario.onActivity(a -> {
                choose(a, Group.SEARCH);
                Reach.call(a, "switchMode", false);
            });
        } finally {
            putBack.run();
        }
    }

    /** OK on that pill of the page, and on the choice in its list. */
    private static void pickOnThePage(ActivityScenario<MainActivity> scenario, String row, String pill, String value) {
        QualityFilterDeviceTest.choose(scenario, row, pill, value);
        assertTrue("the highlight isn't back on " + pill, Reach.waitFor(scenario, a -> Reach.chip(a, row, pill).isFocused(), 5_000));
    }

    /** The search or the filters over the list. */
    private static boolean rowShows(MainActivity a) {
        return ((android.view.View) Reach.field(a, "browseBar")).isShown();
    }

    /** The remote's Search key on the globe's page, which has no search: Search & browse's, with its own filters. */
    @Test
    public void theSearchKeyLeavesTheGlobesPageForSearchAndBrowse() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            visitJapan(scenario);
            Reach.press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("no search", Reach.waitFor(scenario, a -> rowShows(a) && ((android.view.View) Reach.field(a, "searchBox")).hasFocus(), 5_000));
            scenario.onActivity(a -> {
                assertEquals("Search & browse", words(a));
                assertEquals("{}", filters(a));
                assertTrue("only " + Reach.shown(a).size(), Reach.shown(a).size() > 5000);
            });
        } finally {
            putBack.run();
        }
    }

    /** The page's title without its icon. */
    private static String words(MainActivity a) {
        return Reach.words(a, "middleTitle").replaceFirst("^\\S+ ", "");
    }

    private static String name(Group g) {
        return g.label.replaceFirst("^\\S+\\s+", "");
    }

    /** The entry lit in the menu. */
    private static String lit(MainActivity a) {
        return name((Group) ((List<?>) Reach.field(a, "groups")).get(Reach.leftMenu(a).getCheckedItemPosition()));
    }

    /** Left by the menu instead, for its own entry as for another, or with WorldTV ended meanwhile, Search & browse has its own again too. */
    @Test
    public void aCountryOpenedFromTheGlobeIsOnlyLent() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "chooseBrowseCountry", "FR", true));
            for (int type : new int[]{Group.SEARCH, Group.RECENT, Group.STATS, Group.SETTINGS, Group.GUIDE}) {
                visitJapan(scenario);
                scenario.onActivity(a -> {
                    choose(a, type);
                    assertEquals("entry " + type, "{browseCountry:FR}", filters(a));
                    assertFalse((boolean) Reach.field(a, "visiting"));
                    Reach.call(a, "closePage");
                    choose(a, Group.SEARCH);
                    for (Channel c : Reach.shown(a)) assertEquals("entry " + type + ": " + c.name, "FR", c.country);
                });
            }
            visitJapan(scenario);
            scenario.recreate();
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                assertEquals("after another start", "{browseCountry:FR}", filters(a));
                assertEquals("FR", Reach.field(a, "browseCountry"));
            });
            openGlobe(scenario, "JP"); // and the globe its own
        } finally {
            putBack.run();
        }
    }

    /** TV's category Other is stored as no name at all, which was taken for none chosen (review of 2026-12-31). */
    @Test
    public void theCategoryOtherComesBackToo() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "chooseBrowseCategory", "", true));
            List<String> others = Reach.read(scenario, GlobeFiltersTest::listed);
            assertFalse("nothing in Other, so this checks nothing", others.isEmpty());
            openGlobe(scenario, Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry")));
            scenario.onActivity(a -> {
                assertNull("the globe took it", Reach.field(a, "browseCategory"));
                choose(a, Group.SEARCH);
                assertEquals("", Reach.field(a, "browseCategory"));
                assertEquals(others, listed(a));
            });
            visitJapan(scenario);
            scenario.onActivity(a -> {
                choose(a, Group.SEARCH);
                assertEquals("after a visit", "", Reach.field(a, "browseCategory"));
                assertEquals(others, listed(a));
            });
        } finally {
            putBack.run();
        }
    }

    /** What was searched for is there again also when WorldTV was ended during a visit, whose list has no search (review of 2026-12-31). */
    @Test
    public void theSearchComesBackAfterAnotherStartToo() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.call(Reach.field(a, "browsePill"), "set", "24");
                Reach.call(a, "runSearch", "24");
            });
            visitJapan(scenario);
            assertEquals("the country's list has no search", "", Reach.read(scenario, a -> Reach.words(a, "searchBox")));
            scenario.recreate();
            Reach.tv(scenario);
            assertTrue("the search is lost: " + Reach.read(scenario, a -> Reach.words(a, "searchBox")), Reach.waitFor(scenario, a -> Reach.words(a, "searchBox").equals("24"), 20_000));
        } finally {
            putBack.run();
        }
    }

    /**
     * Owner (2026-12-31): "make sure any hooks from the globe to search and browse aren't present anymore". WorldTV left on a channel of the
     * globe's page opened Search & browse on that channel the next time, far down a list it wasn't chosen from.
     */
    @Test
    public void theNextStartIsNotOnTheGlobesRow() {
        Runnable putBack = keepFilters(), plays = Reach.keepPlays();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            visitJapan(scenario);
            assertTrue("no highlight in the list", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("the test never left the top", 2, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            scenario.recreate();
            Reach.opened(scenario); // not tv(), which takes the highlight to the menu
            boolean there = Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus() && Reach.shown(a).size() > 5000, 30_000);
            assertTrue("no highlight in Search & browse's list: " + Reach.read(scenario, a -> a.getCurrentFocus() + ", " + Reach.shown(a).size() + " listed, "
                    + Reach.words(a, "middleTitle") + ", " + filters(a) + ", row " + Reach.channelList(a).getSelectedItemPosition()), there);
            assertEquals("the row it opens on", 0, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
        } finally {
            putBack.run();
            plays.run();
        }
    }

    /**
     * The language filter is a setting, which backups and syncs copy: the globe's never gets in there, nor does the globe put an old one over
     * one that a restore or a sync brought meanwhile (review of 2026-12-31).
     */
    @Test
    public void theGlobesLanguageIsNotInABackup() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "setBroadcastLanguage", "fr"));
            openGlobe(scenario, Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry")));
            scenario.onActivity(a -> {
                assertEquals("the globe took it", "any", Reach.call(a, "broadcastLang"));
                Reach.call(a, "setBroadcastLanguage", "ja");
                assertEquals("ja", Reach.call(a, "broadcastLang"));
                String backup = BackupServer.exportSetup(Stores.open(a));
                assertTrue(backup, backup.contains("\"set_broadcastLang\":\"fr\""));
            });
            Reach.prefs("worldtv").edit().putString("set_broadcastLang", "de").commit(); // as a restore does, which then starts WorldTV anew
            scenario.recreate();
            Reach.tv(scenario);
            assertEquals("de", Reach.read(scenario, a -> Reach.call(a, "broadcastLang")));
        } finally {
            putBack.run();
        }
    }

    /** Prime time moved on, or a list was still loading, while the globe's filters were in use: Search & browse's list is made again (review of 2026-12-31). */
    @Test
    public void aListThatIsNoLongerRightIsMadeAgain() {
        Runnable putBack = keepFilters();
        nothingChosen();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            String home = Reach.read(scenario, a -> (String) Reach.call(a, "deviceCountry"));
            Object[] list = new Object[1];
            scenario.onActivity(a -> {
                Reach.call(a, "setPrimeOnly", true);
                Reach.call(a, "reopenCurrentGroup");
                list[0] = Reach.field(a, "shown");
            });
            openGlobe(scenario, home);
            scenario.onActivity(a -> {
                Reach.set(a, "primeShown", java.util.Collections.singleton("none")); // as if other countries had been in prime time
                Reach.call(a, "primeTimeMoved");
                choose(a, Group.SEARCH);
                org.junit.Assert.assertNotSame("prime time moved on", list[0], Reach.field(a, "shown"));
                Reach.call(a, "setPrimeOnly", false);
                Reach.call(a, "switchMode", true);
            });
            assertTrue("the radio countries never loaded", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            assertTrue("the stations never came", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "loadingMore"), 60_000));
            scenario.onActivity(a -> {
                Reach.set(a, "loadingMore", true); // a part is still on its way
                int load = (int) Reach.field(a, "loadToken");
                Reach.call(a, "showGlobe");
                assertTrue((boolean) Reach.call(a, "globeShowing"));
                assertTrue("what still comes goes through the globe's filters", (int) Reach.field(a, "loadToken") > load);
                choose(a, Group.SEARCH);
                assertTrue("not loaded again", (boolean) Reach.field(a, "loadingMore"));
                Reach.call(a, "switchMode", false);
            });
        } finally {
            putBack.run();
        }
    }

    private static void visitJapan(ActivityScenario<MainActivity> scenario) {
        visit(scenario, "{browseCountry:JP}");
    }

    private static void visit(ActivityScenario<MainActivity> scenario, String filters) {
        scenario.onActivity(a -> Reach.call(a, "showGlobe", "JP"));
        assertTrue("the globe never turned to Japan", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && on(a).equals("JP"), 60_000));
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("OK never opened Japan", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing") && filters(a).equals(filters)));
    }

    private static List<String> listed(MainActivity a) {
        List<String> names = new java.util.ArrayList<>();
        for (Channel c : Reach.shown(a)) names.add(c.name);
        return names;
    }

    /** Opens the globe on Japan, chooses the category there as its drop-down does, and opens it with OK. */
    private static void chooseOnTheGlobe(ActivityScenario<MainActivity> scenario, String category) {
        scenario.onActivity(a -> Reach.call(a, "showGlobe", "JP"));
        assertTrue("the globe never turned to Japan", Reach.waitFor(scenario, a -> {
            Object g = Reach.call(a, "globeCountry");
            return (boolean) Reach.call(a, "globeShowing") && g != null && ((Group) g).id.equals("JP");
        }, 60_000));
        scenario.onActivity(a -> {
            Reach.call(a, "chooseGlobeCategory", category);
            ((android.view.View) Reach.field(a, "globe")).requestFocus();
        });
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("OK never opened the country", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "visiting") && !(boolean) Reach.call(a, "globeShowing")));
    }
}
