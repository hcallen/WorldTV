package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

/**
 * A filter chosen on the globe is the highlighted country's: leaving the globe, Search & browse shows that country with
 * it, in TV and Radio alike (it used to keep its old country with the globe's category). Real catalog data.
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
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "radioCountry", "genre.*", "primeOnly", "addedOnly");
        Reach.prefs("worldtv").edit().putString("set_broadcastLang", "tlh").remove("set_hideFailed").commit(); // Klingon
        Reach.prefs("worldtv_state").edit().remove("primeOnly").putString("addedOnly", "on").commit();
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
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang");
        Reach.prefs("worldtv").edit().putString("set_broadcastLang", "any").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected() != null
                    && (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                Reach.call(a, "hideGlobe");
                Reach.prefs("worldtv").edit().putString("set_broadcastLang", "tlh").commit(); // Klingon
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
                assertEquals("TV: Search & browse after the globe", "JP · news", filters.get());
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
                assertEquals("Radio: Search & browse after the globe", "JP · news",
                        radio.get().country() + " · " + radio.get().genre());
            } finally {
                radio.get().genre(radioWas[1]);
                radio.get().country(radioWas[0]);
                scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            }
        }
    }

    /** Opens the globe on Japan, chooses the category there as its drop-down does, and leaves with BACK. */
    private static void chooseOnTheGlobe(ActivityScenario<MainActivity> scenario, String category) {
        scenario.onActivity(a -> Reach.call(a, "showGlobe", "JP"));
        assertTrue("the globe never turned to Japan", Reach.waitFor(scenario, a -> {
            Object g = Reach.call(a, "globeCountry");
            return (boolean) Reach.call(a, "globeShowing") && g != null && ((Group) g).id.equals("JP");
        }, 60_000));
        scenario.onActivity(a -> {
            Reach.call(a, "chooseGlobeCategory", category);
            Reach.call(a, "hideGlobe");
        });
    }
}
