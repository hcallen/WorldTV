package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.view.View;
import android.widget.ListView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Every country filter offers the TV's own country right after All countries, as the language filter offers Device
 * language (owner, 2026-12-31), and it chooses the same as the country's own row further down. Real catalog data.
 */
@RunWith(AndroidJUnit4.class)
public class DeviceCountryTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    @Test
    public void everyCountryFilterOffersTheTvsOwn() {
        Runnable guide = Reach.keep(Reach.prefs("worldtv_state"), "guideCountry", "guideCategory");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            View none = null;
            try {
                offered(scenario, "Search & browse", a -> Reach.call(a, "showBrowseCountries", none, false),
                        a -> (String) Reach.field(a, "browseCountry"));
                globeOnFrance(scenario);
                offered(scenario, "the globe", a -> Reach.call(a, "showGlobeCountries", Reach.field(a, "globe")), a -> (String) Reach.call(a, "globeCountryId"));
                scenario.onActivity(a -> {
                    Reach.call(a, "hideGlobe");
                    Reach.call(a, "clearBrowseFilters", false);
                    Reach.call(a, "showSplitPicker", false);
                });
                offered(scenario, "the pop-up", a -> Reach.call(a, "showBrowseCountries", none, true),
                        a -> (String) Reach.field(a, "pickCountry"));
                scenario.onActivity(a -> Reach.call(a, "hideSplitPicker"));

                scenario.onActivity(a -> Reach.call(a, "setGuideFilters", null, null));
                Reach.openGuide(scenario);
                offered(scenario, "the Guide", a -> Reach.call(a, "showGuideCountries", none), a -> (String) Reach.field(a, "guideCountry"));
                scenario.onActivity(a -> Reach.call(a, "hideGuide"));

                scenario.onActivity(a -> Reach.call(a, "switchMode", true));
                assertTrue("the radio countries never loaded",
                        Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
                scenario.onActivity(a -> ((RadioBrowse) Reach.field(a, "radioBrowse")).clear());
                offered(scenario, "Radio", a -> Reach.call(a, "showRadioCountries", none, false),
                        a -> ((RadioBrowse) Reach.field(a, "radioBrowse")).country());
            } finally {
                scenario.onActivity(a -> {
                    Reach.call(a, "clearBrowseFilters", true);
                    Reach.call(a, "clearBrowseFilters", false);
                    Reach.call(a, "switchMode", false);
                });
            }
        } finally {
            guide.run();
        }
    }

    /**
     * Owner (2026-12-31): "account for issues when the devices country can't be determined". A language of no country
     * goes by the time zone; a clock that is nowhere either leaves the row out, and nothing else changes.
     */
    @Test
    public void aTvThatDoesntTellItsCountry() {
        assertEquals("BR", MainActivity.zoneCountry("America/Sao_Paulo"));
        assertEquals("a zone Android doesn't know", "", MainActivity.zoneCountry("Nowhere/Atall"));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            globeOnFrance(scenario); // its map is there from now on, so it opens at once
            scenario.onActivity(a -> {
                Reach.call(a, "hideGlobe");
                Configuration was = system();
                try {
                    assertEquals("this TV tells none itself: the test needs one that does", 2, was.getLocales().get(0).getCountry().length());
                    language(was, "es-419");
                    TimeZone.setDefault(TimeZone.getTimeZone("America/Sao_Paulo"));
                    assertEquals("by its clock", "BR", Reach.call(a, "deviceCountry"));
                    Reach.call(a, "showBrowseCountries", null, false);
                    assertTrue(Reach.choices(a).get(1)[1], Reach.choices(a).get(1)[1].endsWith("Device country  ·  Brazil"));
                    Reach.call(a, "hideListPicker");

                    TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
                    for (String language : new String[]{"es-419", "en"}) {
                        language(was, language);
                        assertEquals(language, "", Reach.call(a, "deviceCountry"));
                        Reach.call(a, "showBrowseCountries", null, false);
                        List<String[]> items = Reach.choices(a);
                        assertEquals("*", items.get(0)[0]);
                        for (String[] i : items) assertTrue(language + ": " + i[1], !i[0].equals("device"));
                        assertEquals("letters from the first country", 1, (int) Reach.field(a, "listPickerFixed"));
                        Reach.choose(a, "FR");
                        assertEquals("another country is chosen as ever", "FR", Reach.field(a, "browseCountry"));
                        Reach.call(a, "clearBrowseFilters", false);
                    }
                    Reach.call(a, "showGlobe");
                    assertTrue("the globe isn't open", (boolean) Reach.call(a, "globeShowing"));
                    assertEquals("the globe opens on All countries", null, Reach.call(a, "globeCountryId"));
                    Reach.call(a, "hideGlobe");
                } finally {
                    TimeZone.setDefault(null); // the TV's own again
                    system(was);
                }
            });
        }
    }

    /**
     * It is there only while the filters leave the country something (review of 2026-12-31: chosen, it stayed, with 0 channels):
     * the country's own row stays then, as the one chosen, and says 0. TV by a search, Radio by Prime time.
     */
    @Test
    public void itsRowGoesWhenTheFiltersLeaveNothingOfIt() {
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "primeOnly", "radioCountry");
        Runnable hours = Reach.keep(Reach.prefs("worldtv"), "set_primeFrom", "set_primeTo");
        Reach.prefs("worldtv").edit().remove("set_primeFrom").remove("set_primeTo").commit(); // 8 to 11 PM
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            Configuration was = system();
            scenario.onActivity(a -> {
                language(was, "en-US");
                android.widget.EditText search = (android.widget.EditText) Reach.field(a, "searchBox");
                Reach.call(a, "showBrowseCountries", null, false);
                Reach.choose(a, "device");
                goes(a, "with nothing searched for", true, () -> Reach.call(a, "showBrowseCountries", null, false));
                search.setText("zzqqxxzz");
                goes(a, "with a search that finds nothing", false, () -> Reach.call(a, "showBrowseCountries", null, false));
                search.setText("");
                Reach.call(a, "clearBrowseFilters", false);
                Reach.call(a, "switchMode", true);
            });
            assertTrue("the radio countries never loaded",
                    Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
            scenario.onActivity(a -> {
                RadioBrowse radio = (RadioBrowse) Reach.field(a, "radioBrowse");
                radio.clear();
                radio.country("US");
                goes(a, "Radio", true, () -> Reach.call(a, "showRadioCountries", null, false));
                java.util.Calendar noon = java.util.Calendar.getInstance(TimeZone.getTimeZone("America/New_York"));
                noon.set(2026, java.util.Calendar.DECEMBER, 19, 12, 0, 0);
                long time = noon.getTimeInMillis();
                PrimeTime.clock = () -> time;
                Reach.call(a, "setPrimeOnly", true);
                goes(a, "Radio, with Prime time on at noon", false, () -> Reach.call(a, "showRadioCountries", null, false));
                Reach.call(a, "setPrimeOnly", false);
                radio.clear();
                Reach.call(a, "switchMode", false);
            });
        } finally {
            PrimeClock.reset();
            TimeZone.setDefault(null); // the TV's own again
            system(kept);
            state.run();
            hours.run();
        }
    }

    /** What the TV said of itself before the test. */
    private final Configuration kept = system();

    /** Opens a country filter with the United States chosen: its own row is there, and Device country only when {@code offered}. */
    private static void goes(MainActivity a, String when, boolean offered, Runnable open) {
        open.run();
        List<String[]> items = Reach.choices(a);
        assertEquals(when + ": Device country", offered, items.get(1)[0].equals("device"));
        String count = items.get(at(items, "US"))[3];
        assertEquals(when + ": the country's own row says " + count, offered, !count.equals("0"));
        Reach.call(a, "hideListPicker");
    }

    /** Opens the globe, whose map is read the first time. */
    private static void globeOnFrance(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
        assertTrue("the globe never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                && "FR".equals(Reach.call(a, "globeCountryId")), 60_000));
    }

    /** The TV as it is, but in this language. */
    private static void language(Configuration was, String tag) {
        Configuration c = new Configuration(was);
        c.setLocale(Locale.forLanguageTag(tag));
        system(c);
    }

    /** What the TV tells every app of its language and region; only this app is told otherwise. */
    private static Configuration system() {
        return new Configuration(Resources.getSystem().getConfiguration());
    }

    @SuppressWarnings("deprecation")
    private static void system(Configuration c) {
        Resources.getSystem().updateConfiguration(c, Resources.getSystem().getDisplayMetrics());
    }

    /**
     * New schedules can put the TV's own country in the Guide's list while it is open: the highlight stays on its row, and
     * OK on the new one chooses that country (review of 2026-12-31: it crashed, as the list had opened without it).
     */
    @Test
    public void itsRowCanComeIntoTheGuidesOpenList() {
        Runnable guide = Reach.keep(Reach.prefs("worldtv_state"), "guideCountry", "guideCategory");
        Configuration was = system();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "setGuideFilters", null, null));
            Reach.openGuide(scenario);
            String[] last = new String[1];
            scenario.onActivity(a -> {
                language(was, "en-AQ"); // Antarctica has no channels, as a country whose schedules haven't come
                Reach.call(a, "showGuideCountries", (Object) null);
                List<String[]> items = Reach.choices(a);
                assertEquals("without the TV's own", 1, MainActivity.countriesFrom(items));
                last[0] = items.get(items.size() - 1)[0];
                ((ListView) Reach.field(a, "listPickerList")).setSelection(items.size() - 1);
            });
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                system(was);
                Reach.call(a, "updateGuidePicker");
                List<String[]> items = Reach.choices(a);
                assertEquals("it didn't come", "device", items.get(1)[0]);
                assertEquals("the letters start at the first country", 2, (int) Reach.field(a, "listPickerFixed"));
                assertEquals("the highlight", at(items, last[0]), ((ListView) Reach.field(a, "listPickerList")).getSelectedItemPosition());
                String own = own(a, items);
                Reach.choose(a, "device");
                assertEquals("OK on it", own, Reach.field(a, "guideCountry"));
                Reach.call(a, "hideGuide");
            });
        } finally {
            system(was);
            guide.run();
        }
    }

    /** Opens a country filter, looks at its first rows, chooses the TV's own country, and finds the highlight on it the next time. */
    private static void offered(ActivityScenario<MainActivity> scenario, String where, Consumer<MainActivity> open, Function<MainActivity, String> chosen) {
        scenario.onActivity(a -> {
            open.accept(a);
            List<String[]> items = Reach.choices(a);
            assertEquals(where, "*", items.get(0)[0]);
            String[] first = items.get(1);
            assertEquals(where + ": what comes after All countries", "device", first[0]);
            String own = own(a, items);
            String[] row = items.get(at(items, own));
            assertTrue(where + ": " + first[1], first[1].endsWith("Device country  ·  " + row[2]));
            assertEquals(where + ": its number", row[3], first[3]);
            Reach.choose(a, "device");
        });
        assertTrue(where + ": the TV's own country wasn't chosen", Reach.waitFor(scenario, a -> {
            String now = chosen.apply(a);
            return now != null && Util.isoCode(now).equals(Reach.call(a, "deviceCountry"));
        }));
        scenario.onActivity(a -> {
            open.accept(a);
            assertEquals(where + ": the highlight, once chosen", 1, ((ListView) Reach.field(a, "listPickerList")).getSelectedItemPosition());
            Reach.call(a, "hideListPicker");
        });
    }

    /** The TV's own country as this list writes it ("UK" for "GB"). */
    private static String own(MainActivity a, List<String[]> items) {
        for (String[] i : items) if (Util.isoCode(i[0]).equals(Reach.call(a, "deviceCountry"))) return i[0];
        throw new AssertionError("this TV's country isn't in the list: " + Reach.call(a, "deviceCountry"));
    }

    private static int at(List<String[]> items, String value) {
        for (int i = 0; i < items.size(); i++) if (items.get(i)[0].equals(value)) return i;
        throw new AssertionError("no row " + value);
    }
}
