package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

/** Prime time (owner, 2026-12-19): the marks in the lists and country filters, and the pill, always there (owner, 2026-12-20). */
@RunWith(AndroidJUnit4.class)
public class PrimeTimeDeviceTest {
    private final List<Runnable> putBack = new ArrayList<>();
    private static final String MARK = "🌇";

    @Before
    public void keep() {
        PrimeClock.reset();
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_primeFrom", "set_primeTo", "set_globeTimes", "set_broadcastLang"));
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "last", "primeOnly", "globeZones", "browseCountry", "browseCategory", "guideCountry", "guideCategory", "radioCountry", "genre.*"));
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().remove("set_primeFrom").remove("set_primeTo").remove("set_globeTimes").putString("set_broadcastLang", "any").commit();
        Reach.prefs("worldtv_state").edit().remove("last").remove("primeOnly").remove("globeZones").putString("browseCountry", "").putString("browseCategory", "-")
                .remove("guideCountry").remove("guideCategory").putString("radioCountry", "").remove("genre.*").commit();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York")); // the TV's own country goes by it
        paris(21, 0);
    }

    @After
    public void restore() {
        PrimeClock.reset();
        TimeZone.setDefault(null); // the TV's own again
        for (Runnable r : putBack) r.run();
    }

    /** It is this time in Paris, in winter: an hour earlier in London, 6 hours earlier in New York. */
    private static void paris(int hour, int minute) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Europe/Paris"));
        c.set(2026, Calendar.DECEMBER, 19, hour, minute, 0);
        long time = c.getTimeInMillis();
        PrimeTime.clock = () -> time;
    }


    @SuppressWarnings("unchecked")
    private static List<Channel> shown(MainActivity a) {
        return (List<Channel>) Reach.field(a, "shown");
    }

    private static Set<String> countries(List<Channel> channels) {
        Set<String> out = new HashSet<>();
        for (Channel c : channels) out.add(c.country);
        return out;
    }

    /** The line in the list's row of the first channel from a country. */
    private static String line(ActivityScenario<MainActivity> scenario, String country) {
        scenario.onActivity(a -> {
            List<Channel> all = shown(a);
            for (int i = 0; i < all.size(); i++) {
                if (!country.equals(all.get(i).country)) continue;
                Reach.channelList(a).setSelection(i);
                return;
            }
            throw new AssertionError("no channel from " + country);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return Reach.read(scenario, a -> {
            ListView list = Reach.channelList(a);
            int at = list.getSelectedItemPosition();
            assertEquals(country, shown(a).get(at).country);
            return Reach.rowLine(list.getChildAt(at - list.getFirstVisiblePosition()).getTag());
        });
    }

    private static ActivityScenario<MainActivity> launch() {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        Reach.tv(scenario);
        Reach.focusTopChannel(scenario);
        assertTrue("the list never came", Reach.waitFor(scenario, a -> shown(a).size() > 1000));
        return scenario;
    }

    /**
     * Nothing in a list says where it is prime time now: not the lists of channels (owner, 2026-12-20), nor the country
     * filter's entries, nor a country's row found by a search (owner, 2026-12-26: both had the icon until then).
     */
    @Test
    public void noRowIsMarkedWhereItIsPrimeTimeNow() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            String france = line(scenario, "FR");
            assertTrue(france, france.startsWith("🇫🇷 France"));
            assertFalse("no icon in the list: " + france, france.contains(MARK));
            scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "country").performClick());
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            String row = pickerRow(scenario, "FR");
            assertTrue("its flag and name, nothing after: " + row, row.matches("🇫🇷 +France")); // its number is a badge at the row's end
            for (String code : new String[]{"DE", "IT", "ES", "US", "*"}) { // 9 PM in the first three too
                String other = pickerRow(scenario, code);
                assertFalse("an icon in the country filter: " + other, other.contains(MARK));
            }
            scenario.onActivity(a -> Reach.call(a, "hideListPicker"));
            try {
                String found = countryRow(scenario, "France", "FR");
                assertTrue("what it is and how many, nothing after: " + found, found.matches("Country  ·  \\d+ channels"));
            } finally {
                noSearch(scenario);
            }
        }
    }

    /** The line under a country's name in Search & browse's list, once a search for it has put it first: the row on screen. */
    private static String countryRow(ActivityScenario<MainActivity> scenario, String name, String code) {
        scenario.onActivity(a -> {
            ((EditText) Reach.field(a, "searchBox")).setText(name);
            Reach.call(a, "runSearch", name);
        });
        assertTrue("the search never found " + name, Reach.waitFor(scenario, a -> {
            List<?> rows = (List<?>) Reach.field(a, "shownCountries");
            return !rows.isEmpty() && code.equals(((Group) rows.get(0)).id);
        }, 30_000));
        scenario.onActivity(a -> Reach.channelList(a).setSelection(0));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return Reach.read(scenario, a -> {
            ListView list = Reach.channelList(a);
            assertEquals(0, list.getFirstVisiblePosition());
            return ((TextView[]) list.getChildAt(0).getTag())[1].getText().toString();
        });
    }

    private static void noSearch(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            ((EditText) Reach.field(a, "searchBox")).setText("");
            Reach.call(a, "runSearch", "");
        });
    }

    private static String globeCountry(MainActivity a) {
        Object selected = Reach.call(Reach.field(a, "globe"), "selected");
        return selected == null ? null : ((GlobeView.Country) selected).code;
    }

    /** The pills but Recently added, which is there only once an update has added something. */
    private static List<String> withoutAdded(List<String> tags) {
        List<String> left = new java.util.ArrayList<>(tags);
        left.remove("added");
        return left;
    }

    private static String pickerRow(ActivityScenario<MainActivity> scenario, String code) {
        scenario.onActivity(a -> {
            @SuppressWarnings("unchecked")
            List<String[]> items = (List<String[]>) Reach.field(a, "listPickerItems");
            for (int i = 0; i < items.size(); i++) if (items.get(i)[0].equals(code)) ((ListView) Reach.field(a, "listPickerList")).setSelection(i);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return Reach.read(scenario, a -> {
            ListView list = (ListView) Reach.field(a, "listPickerList");
            ViewGroup row = (ViewGroup) list.getChildAt(list.getSelectedItemPosition() - list.getFirstVisiblePosition());
            return ((TextView) row.getChildAt(0)).getText().toString();
        });
    }

    /** After language and quality, and after Recently added when that is there (owner, 2026-12-20): see RecentlyAddedDeviceTest. */
    @Test
    public void thePillAfterLanguageLeavesOnlyCountriesInPrimeTime() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            int all = Reach.read(scenario, a -> shown(a).size());
            assertEquals(Arrays.asList("country", "category", "lang", "quality", "prime"),
                    Reach.read(scenario, a -> withoutAdded(Reach.chipTags((ViewGroup) Reach.field(a, "browseCountryRow"))).subList(0, 5)));
            scenario.onActivity(a -> {
                Reach.chip(a, "browseCountryRow", "prime").requestFocus();
                Reach.chip(a, "browseCountryRow", "prime").performClick();
            });
            scenario.onActivity(a -> {
                Set<String> left = countries(shown(a));
                assertTrue("France: " + left, left.contains("FR"));
                assertTrue("the UK, 8 PM there: " + left, left.contains("UK"));
                assertFalse("the US, 3 PM there", left.contains("US"));
                assertFalse("Japan, 5 AM there", left.contains("JP"));
                assertTrue(shown(a).size() < all);
                assertTrue("lit", Reach.chip(a, "browseCountryRow", "prime").isSelected());
                assertTrue("the highlight stays on it", Reach.chip(a, "browseCountryRow", "prime").isFocused());
                assertNotNull("✕ clears it", Reach.chip(a, "browseCountryRow", "clear"));
            });
            // The pop-up starts with it, and turning it off there turns it off here.
            scenario.onActivity(a -> {
                Reach.call(a, "play", shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
                assertTrue(Reach.chip(a, "splitPickerFilterRow", "prime").isSelected());
                @SuppressWarnings("unchecked")
                List<Channel> picks = (List<Channel>) Reach.field(a, "splitPickerChannels");
                assertFalse(countries(picks).contains("US"));
                Reach.chip(a, "splitPickerFilterRow", "prime").performClick();
                assertTrue(countries(picks).contains("US"));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
            assertTrue("Search & browse kept the filter", Reach.waitFor(scenario, a -> countries(shown(a)).contains("US")));
            // ✕ takes it off with the others.
            scenario.onActivity(a -> {
                Reach.chip(a, "browseCountryRow", "prime").performClick();
                assertFalse(countries(shown(a)).contains("US"));
                Reach.chip(a, "browseCountryRow", "clear").performClick();
                assertTrue(countries(shown(a)).contains("US"));
                assertFalse(Reach.chip(a, "browseCountryRow", "prime").isSelected());
            });
        }
    }

    /** Channel up and down kept to countries in prime time after it was turned off, unless it played from the list on screen. */
    @Test
    public void channelUpAndDownLeaveTheFilterTooOnceItIsOff() {
        for (String from : new String[]{"the Guide", "the pop-up", "Random", "Search & browse, with Recent open since"}) {
            Reach.prefs("worldtv_state").edit().remove("last").putString("primeOnly", "on").commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                Reach.tv(scenario);
                Reach.focusTopChannel(scenario);
                assertTrue(from, Reach.waitFor(scenario, a -> shown(a).size() > 2 && countries(shown(a)).stream().allMatch(PrimeTime::now)));
                if (from.equals("the Guide")) Reach.openGuide(scenario);
                scenario.onActivity(a -> {
                    if (from.equals("the Guide")) {
                        Reach.call(a, "playFromGuide", 0);
                        Reach.call(a, "closeGuide");
                    } else if (from.equals("the pop-up")) {
                        Reach.call(a, "play", shown(a), 0, true);
                        Reach.call(a, "showSplitPicker", false);
                        ListView list = (ListView) Reach.field(a, "splitPickerList");
                        @SuppressWarnings("unchecked")
                        List<Channel> picks = (List<Channel>) Reach.field(a, "splitPickerChannels");
                        int one = 0;
                        while (picks.get(one).sources.size() > 1) one++; // else it asks which stream
                        int row = one + ((List<?>) Reach.field(a, "splitPickerCountries")).size();
                        list.performItemClick(null, row, row);
                        Reach.call(a, "exitFullscreen");
                    } else if (from.equals("Random")) {
                        Reach.call(a, "playRandomHere");
                        Reach.call(a, "exitFullscreen");
                    } else {
                        Reach.call(a, "play", shown(a), 0, false);
                        Reach.call(a, "openGroup", new Group(Group.RECENT, "recent", "Recent", 0));
                    }
                    List<Channel> list = playlist(a);
                    assertTrue(from + " doesn't play from a list", list.size() > 2);
                    assertTrue(from + " isn't filtered", countries(list).stream().allMatch(PrimeTime::now));
                    Reach.call(a, "setPrimeOnly", false); // as OK on its pill does
                    Reach.call(a, "toggleChanged", false);
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    assertTrue(from + " keeps to prime time", countries(playlist(a)).contains("US"));
                    Object pane = Reach.call(a, "active");
                    assertEquals(from + " lost its place", ((Channel) Reach.call(a, "current")).key(),
                            playlist(a).get((int) Reach.field(pane, "playIndex")).key());
                });
            }
        }
    }

    /** What channel up and down go through. */
    @SuppressWarnings("unchecked")
    private static List<Channel> playlist(MainActivity a) {
        return (List<Channel>) Reach.field(Reach.call(a, "active"), "playlist");
    }

    @Test
    public void theRangeChosenInSettingsCounts() {
        Reach.prefs("worldtv").edit().putString("set_primeFrom", "870").putString("set_primeTo", "930").commit(); // 2:30 to 3:30 PM
        try (ActivityScenario<MainActivity> scenario = launch()) {
            // 9 PM in Paris is 3 PM in New York: the hours WorldTV was started with are the ones that count.
            assertTrue("3 PM in the US", Reach.read(scenario, a -> PrimeTime.now("US")));
            assertFalse("9 PM in France", Reach.read(scenario, a -> PrimeTime.now("FR")));
            scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "prime").performClick());
            assertTrue("the pill doesn't go by them", Reach.waitFor(scenario, a -> {
                Set<String> from = countries(shown(a));
                return from.contains("US") && !from.contains("FR");
            }));
        }
    }

    @Test
    public void theGuideAndTheGlobeHaveThePillToo() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            Reach.openGuide(scenario);
            int rows = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            scenario.onActivity(a -> {
                assertEquals("prime", withoutAdded(Reach.chipTags((ViewGroup) Reach.field(a, "guideFilters"))).get(4));
                Reach.chip(a, "guideFilters", "prime").performClick();
            });
            assertTrue("the Guide lists other countries", Reach.waitFor(scenario, a -> {
                @SuppressWarnings("unchecked")
                List<Channel> list = (List<Channel>) Reach.field(a, "guideChannels");
                for (Channel c : list) if (!PrimeTime.now(c.country)) return false;
                return !list.isEmpty() && list.size() < rows && Reach.chip(a, "guideFilters", "prime").isSelected();
            }));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            // Its rows have no icon at the end of their line, in prime time as they all are (owner, 2026-12-21).
            scenario.onActivity(a -> {
                ViewGroup list = (ViewGroup) Reach.field(a, "guideList");
                assertTrue(list.getChildCount() > 0);
                int read = 0;
                for (int i = 0; i < list.getChildCount(); i++) {
                    Object row = list.getChildAt(i).getTag();
                    if (row == null || !row.getClass().getSimpleName().equals("GuideHolder")) continue;
                    String line = Reach.rowLine(row);
                    assertFalse("an icon in the Guide: " + line, line.contains(MARK));
                    read++;
                }
                assertTrue("no Guide rows to read", read > 0);
            });
            scenario.onActivity(a -> {
                Reach.call(a, "closePage");
                Reach.call(a, "showGlobe");
            });
            // The globe's filters are its own (owner, 2026-12-31): off there, though on in the Guide.
            assertTrue("the globe's own pill", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing") && Reach.chip(a, "globeFilterRow", "prime") != null
                    && !Reach.chip(a, "globeFilterRow", "prime").isSelected()));
            scenario.onActivity(a -> Reach.chip(a, "globeFilterRow", "prime").performClick());
            boolean lit = Reach.waitFor(scenario, a -> {
                Set<?> countries = ((java.util.Map<?, ?>) Reach.field(a, "globeLit")).keySet();
                return countries.contains("FR") && !countries.contains("US") && Reach.chip(a, "globeFilterRow", "prime") != null
                        && Reach.chip(a, "globeFilterRow", "prime").isSelected();
            });
            assertTrue("the globe's countries: " + Reach.read(scenario, a -> ((View) Reach.field(a, "globeOverlay")).isShown() + " "
                    + ((java.util.Map<?, ?>) Reach.field(a, "globeLit")).keySet() + " " + Reach.chipTags((ViewGroup) Reach.field(a, "globeFilterRow"))), lit);
        }
    }

    /** With the filter on, the list follows the time too: not under the highlight, but as soon as that is elsewhere. */
    @Test
    public void theFilteredListFollowsTheTimeOnceTheHighlightIsElsewhere() {
        Reach.prefs("worldtv_state").edit().putString("primeOnly", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            assertTrue(Reach.waitFor(scenario, a -> countries(shown(a)).contains("FR")));
            paris(23, 0); // over in France, still on in the UK
            scenario.onActivity(a -> {
                assertTrue("the highlight in the list", Reach.channelList(a).hasFocus());
                List<Channel> before = shown(a);
                ((Runnable) Reach.field(a, "primeTick")).run();
                assertTrue("the list changed under the highlight", before == shown(a) && Reach.channelList(a).hasFocus());
                Reach.chip(a, "browseCountryRow", "lang").requestFocus();
                assertFalse("France is still there", countries(shown(a)).contains("FR"));
                assertTrue(countries(shown(a)).contains("UK"));
                assertTrue("the highlight moved", Reach.chip(a, "browseCountryRow", "lang").isFocused());
                // Nothing is listed again while the same countries are in prime time.
                List<Channel> now = shown(a);
                paris(23, 10);
                ((Runnable) Reach.field(a, "primeTick")).run();
                assertTrue("listed again for nothing", now == shown(a));
            });
        }
    }

    /** Owner (2026-12-19): a channel playing from elsewhere stayed in the filtered list, and so its country among the countries. */
    @Test
    public void whatPlaysFromElsewhereIsLeftOutToo() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                int us = 0;
                while (!shown(a).get(us).country.equals("US")) us++;
                Reach.call(a, "play", shown(a), us, false);
                assertEquals("US", ((Channel) Reach.call(a, "current")).country);
                Reach.chip(a, "browseCountryRow", "prime").performClick();
                Set<String> over = countries(shown(a));
                assertTrue(over.contains("FR"));
                over.removeIf(PrimeTime::now);
                assertEquals("listed from elsewhere", new HashSet<>(), over);
                Reach.chip(a, "browseCountryRow", "country").performClick();
                @SuppressWarnings("unchecked")
                List<String[]> items = (List<String[]>) Reach.field(a, "listPickerItems");
                assertTrue("countries to choose from", items.size() > 2);
                for (String[] item : items.subList(1, items.size())) assertTrue(item[1], PrimeTime.now(item[0]));
                assertEquals("All countries has as many as are listed", String.valueOf(shown(a).size()), items.get(0)[3]);
                Reach.call(a, "hideListPicker");
            });
        }
    }

    /** The Change channel pop-up's list does the same. */
    @Test
    public void thePopUpsFilteredListFollowsTheTimeToo() {
        Reach.prefs("worldtv_state").edit().putString("primeOnly", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            assertTrue(Reach.waitFor(scenario, a -> countries(shown(a)).contains("FR")));
            scenario.onActivity(a -> {
                Reach.call(a, "play", shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
                ((View) Reach.field(a, "splitPickerList")).requestFocus();
            });
            paris(23, 0);
            scenario.onActivity(a -> {
                @SuppressWarnings("unchecked")
                List<Channel> picks = (List<Channel>) Reach.field(a, "splitPickerChannels");
                int before = picks.size();
                ((Runnable) Reach.field(a, "primeTick")).run();
                assertEquals("the list changed under the highlight", before, picks.size());
                Reach.chip(a, "splitPickerFilterRow", "lang").requestFocus();
                assertTrue(countries(picks).contains("UK"));
                Set<String> over = countries(picks);
                over.removeIf(PrimeTime::now);
                assertEquals("countries it is over in", new HashSet<>(), over);
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
        }
    }

    /**
     * Its settings have a part of Browsing to themselves, on the TV and the website; there is none to turn it on
     * or off (owner, 2026-12-20).
     */
    @Test
    public void itsSettingsAreAllThereUnderTheirOwnHeading() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            List<String> titles = Arrays.asList("Prime time start", "Prime time end");
            scenario.onActivity(a -> {
                ViewGroup section = (ViewGroup) settingRow(a, titles.get(0)).getParent();
                assertEquals("in Browsing", "WHAT TO LIST", ((TextView) section.getChildAt(1)).getText().toString()); // its first heading, under its title: a section has no name over it
                int at = section.indexOfChild(settingRow(a, titles.get(0)));
                assertEquals("PRIME TIME", ((TextView) section.getChildAt(at - 1)).getText().toString());
                assertEquals("nothing else under it", at + titles.size(), section.getChildCount());
                for (int i = 0; i < titles.size(); i++) {
                    View row = settingRow(a, titles.get(i));
                    assertEquals(titles.get(i), at + i, section.indexOfChild(row));
                    assertEquals(titles.get(i), View.VISIBLE, row.getVisibility());
                }
                SettingsModel website = (SettingsModel) Reach.field(a, "settingsModel");
                assertEquals(titles, under(website, "Prime time"));
                // From 7 PM: London, where it is 7:30 PM, counts at once.
                paris(20, 30);
                assertFalse("7:30 PM in London, from 8 PM", PrimeTime.now("UK"));
                assertTrue(website.set("primeFrom", String.valueOf(19 * 60)));
                assertTrue("7:30 PM in London", PrimeTime.now("UK"));
                Reach.call(a, "closePage");
            });
        }
    }

    /** The titles the website shows under this heading, down to the next one. */
    /** The globe's keys, on one line. */
    private static String keys(MainActivity a) {
        return ((TextView) Reach.field(a, "globeKeys")).getText().toString().replaceAll("\\s+", " ");
    }

    private static List<String> under(SettingsModel website, String heading) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray sections = website.json();
            for (int s = 0; s < sections.length(); s++) {
                JSONArray rows = sections.getJSONObject(s).getJSONArray("rows");
                boolean here = false;
                for (int r = 0; r < rows.length(); r++) {
                    String title = rows.getJSONObject(r).optString("title");
                    if (rows.getJSONObject(r).getString("type").equals("heading")) here = title.equals(heading);
                    else if (here) out.add(title);
                }
            }
        } catch (JSONException e) {
            throw new AssertionError(e);
        }
        return out;
    }

    /** The row of the setting with this title. */
    private static View settingRow(MainActivity a, String title) {
        for (Object row : (List<?>) Reach.field(a, "settingsFocusRows")) {
            ArrayList<View> texts = new ArrayList<>();
            ((View) row).findViewsWithText(texts, title, View.FIND_VIEWS_WITH_TEXT);
            if (!texts.isEmpty()) return (View) row;
        }
        throw new AssertionError("no setting called " + title);
    }

    /** Kazakhstan is five hours ahead since 2024, whatever this TV's own rules say: the TiVo's made it six. */
    @Test
    public void countriesThatChangedTheirHoursAreRightOnThisTv() {
        PrimeTime.clock = () -> java.time.Instant.parse("2026-12-19T15:00:00Z").toEpochMilli(); // 20:00 there
        assertTrue(PrimeTime.now("KZ"));
        PrimeTime.clock = () -> java.time.Instant.parse("2026-12-19T14:59:00Z").toEpochMilli();
        assertFalse(PrimeTime.now("KZ"));
    }

    /** A zone this TV doesn't know would silently be UTC. */
    @Test
    public void thisTvKnowsEveryZone() {
        Set<String> unknown = new HashSet<>(PrimeTime.zones());
        unknown.removeAll(Arrays.asList(TimeZone.getAvailableIDs()));
        unknown.removeIf(zone -> TimeZone.getTimeZone(zone).getID().equals(zone)); // plain hours, such as GMT+05:00
        assertEquals(new HashSet<>(), unknown);
    }

    /** Radio's lists and country filter follow it too: the filter by what it offers, with no icon either. */
    @Test
    public void stationsAndRadioCountriesFollowIt() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            try {
                assertTrue("no stations", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "radioMode") && shown(a).size() > 20
                        && countries(shown(a)).contains("US") && Reach.chip(a, "recentSearchRow", "prime") != null));
                // On the globe, the US goes out: it turns to the country in prime time with the most stations.
                scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
                assertTrue("the globe never showed the US", Reach.waitFor(scenario, a -> "US".equals(globeCountry(a)) && Reach.chip(a, "globeFilterRow", "prime") != null));
                scenario.onActivity(a -> {
                    Reach.chip(a, "globeFilterRow", "prime").performClick();
                    String most = null;
                    int n = 0;
                    for (Object g : (List<?>) Reach.field(a, "radioCountries")) {
                        Group country = (Group) g;
                        if (country.type != Group.COUNTRY || !PrimeTime.now(country.id) || country.count <= n) continue;
                        n = country.count;
                        most = country.id;
                    }
                    assertEquals(most, globeCountry(a));
                    Reach.call(a, "closePage");
                    assertFalse("Search & browse keeps its own", Reach.chip(a, "recentSearchRow", "prime").isSelected());
                    Reach.chip(a, "recentSearchRow", "prime").performClick();
                });
                assertTrue("stations from elsewhere", Reach.waitFor(scenario, a -> {
                    for (Channel c : shown(a)) if (!PrimeTime.now(c.country)) return false;
                    return !shown(a).isEmpty();
                }));
                scenario.onActivity(a -> Reach.chip(a, "recentSearchRow", "country").performClick());
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertFalse("an icon in Radio's country filter", pickerRow(scenario, "FR").contains(MARK));
                scenario.onActivity(a -> {
                    @SuppressWarnings("unchecked")
                    List<String[]> items = (List<String[]>) Reach.field(a, "listPickerItems");
                    for (String[] item : items) assertFalse("the US would show nothing", item[0].equals("US"));
                    Reach.call(a, "hideListPicker");
                });
            } finally {
                scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            }
        }
    }

    /** A clock that goes on from this time in Paris. */
    private static void parisFrom(int hour, int minute, int second) {
        paris(hour, minute);
        long from = PrimeTime.clock.getAsLong() / 60_000 * 60_000 + second * 1000L, at = SystemClock.elapsedRealtime();
        PrimeTime.clock = () -> from + SystemClock.elapsedRealtime() - at;
    }

    /** The globe's time for a country (where most people live, if it has several time zones), and whether it is prime time there (teal with that filter on); null for none. */
    private static String globeTime(MainActivity a, String code) {
        for (Object label : (List<?>) Reach.field(Reach.field(a, "globe"), "timeLabels")) {
            if (!code.equals(Reach.field(label, "code")) || !(boolean) Reach.field(label, "main")) continue;
            return Reach.field(label, "text") + ((int) Reach.field(label, "ink") == Palette.RADIO ? " prime" : "");
        }
        return null;
    }

    private static String written(MainActivity a, int hour, int minute) {
        java.text.SimpleDateFormat f = (java.text.SimpleDateFormat) Reach.call(a, "clockFormat");
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date((hour * 60L + minute) * 60_000));
    }

    /** The time zones on the globe are a setting of their own, off unless turned on (owner, 2026-12-19). */
    /**
     * Time zones are a pill of the globe's (owner, 2026-12-20), no longer a setting: the last of its row, after
     * Clear, which leaves it as it is; its keys say what OK does.
     */
    @Test
    public void theGlobesTimeZonesAreAPillAtTheEndOfItsRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                SettingsModel website = (SettingsModel) Reach.field(a, "settingsModel");
                assertFalse(website.set("globeTimes", "on"));
                Reach.set(a, "browseCategory", "news"); // a filter in use, the US having some: Clear is there
                Reach.call(a, "showGlobe", "US");
            });
            assertTrue("the globe never showed the US", Reach.waitFor(scenario, a -> "US".equals(globeCountry(a)), 60_000));
            scenario.onActivity(a -> {
                assertNull("off by default", globeTime(a, "US"));
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                View zones = row.getChildAt(row.getChildCount() - 1), clear = row.getChildAt(row.getChildCount() - 2);
                assertEquals("the last pill", "zones", zones.getTag());
                assertEquals("after Clear", "clear", clear.getTag());
                assertFalse("not lit", zones.isSelected());
                zones.requestFocus();
                assertEquals("▼ Go to globe", keys(a));
                zones.performClick();
                assertTrue("lit", zones.isSelected());
                assertEquals("▼ Go to globe", keys(a));
                assertTrue("kept", Reach.prefs("worldtv_state").contains("globeZones"));
                Reach.call(a, "lightGlobe"); // a filter changed before the time zones are there
                assertNull("no times until the zones inside countries are loaded", globeTime(a, "US"));
            });
            // The zones inside countries are loaded only now.
            assertTrue("no time once they are", Reach.waitFor(scenario, a -> written(a, 15, 0).equals(globeTime(a, "US"))));
            scenario.onActivity(a -> {
                assertEquals("marked with prime time", written(a, 21, 0) + " prime", globeTime(a, "FR"));
                GlobeView globe = (GlobeView) Reach.field(a, "globe");
                assertTrue("the US by its time zones", globe.selected().zones.length > 4);
                assertTrue(globe.move(2));
                assertEquals("one hop leaves the US, whatever zones it has", "MX", globeCountry(a));

                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                row.getChildAt(row.getChildCount() - 2).performClick(); // Clear: the filters, not how the globe is drawn
                assertNull("Clear cleared", Reach.field(a, "browseCategory"));
                View zones = row.getChildAt(row.getChildCount() - 1);
                assertEquals("still the last pill", "zones", zones.getTag());
                assertTrue("still lit", zones.isSelected());
                assertEquals("Clear leaves the times", written(a, 21, 0) + " prime", globeTime(a, "FR"));
                // The Prime time pill leaves only its times on the globe (owner, 2026-12-20), and gives them all back.
                assertFalse("every country's time", (boolean) Reach.field(Reach.field(a, "globe"), "primeTimesOnly"));
                Reach.chip(a, "globeFilterRow", "prime").performClick();
                assertTrue("only prime time's", (boolean) Reach.field(Reach.field(a, "globe"), "primeTimesOnly"));
                Reach.chip(a, "globeFilterRow", "prime").performClick();
                assertFalse("every country's again", (boolean) Reach.field(Reach.field(a, "globe"), "primeTimesOnly"));
                Reach.call(a, "hideGlobe");
            });
        }
    }

    /** Stats' globe has ranks, never times: with the setting on it doesn't load the time zones inside countries either. */
    @Test
    public void statsGlobeNeedsNoTimeZones() {
        Reach.prefs("worldtv_state").edit().putString("globeZones", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.watchedInFrance(a);
                Reach.call(a, "showStats");
                Reach.call(a, "showExploredGlobe");
            });
            assertTrue("the globe never opened from Stats", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                assertFalse("the time zones were loaded", ((GlobeView) Reach.field(a, "globe")).isLoaded(true));
                assertNull(globeTime(a, "FR"));
                // Nor the Time zones pill (owner, 2026-12-20): the globe's own row isn't there, Stats' tabs don't have it.
                assertEquals(View.GONE, ((View) Reach.field(a, "globeFilterRow")).getVisibility());
                ViewGroup tabs = (ViewGroup) Reach.field(a, "exploredFilterRow");
                assertTrue(tabs.isShown());
                for (int i = 0; i < tabs.getChildCount(); i++) {
                    View tab = tabs.getChildAt(i);
                    assertFalse("Time zones on Stats' globe", "zones".equals(tab.getTag())
                            || String.valueOf(tab.getContentDescription()).contains("Time zones")
                            || (tab instanceof TextView && ((TextView) tab).getText().toString().contains("Time zones")));
                }
            });
        }
    }

    /** The globe tells the time in each country, marked where it is prime time, and keeps it right while it is open. */
    @Test
    public void theGlobeTellsTheTime() {
        // As it was set before it became a pill: it is on, and the setting itself is gone.
        Reach.prefs("worldtv").edit().putString("set_globeTimes", "on").commit();
        parisFrom(19, 59, 30);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the setting's choice is the pill's", Reach.prefs("worldtv_state").contains("globeZones"));
            assertFalse("the setting is gone", Reach.prefs("worldtv").contains("set_globeTimes"));
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
            assertTrue("the globe never showed France", Reach.waitFor(scenario, a -> "FR".equals(globeCountry(a)), 60_000));
            // Hold ▲ with no filter set goes to the country, not to Time zones, lit though it is.
            scenario.onActivity(a -> {
                Reach.call(a, "focusGlobeFilters");
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                assertTrue("Time zones is lit", row.getChildAt(row.getChildCount() - 1).isSelected());
                assertTrue("to the country", row.getChildAt(0).hasFocus());
                ((View) Reach.field(a, "globe")).requestFocus();
            });
            // Just before eight in Paris; then the clock turns by itself, and prime time starts there.
            parisFrom(19, 59, 56);
            scenario.onActivity(a -> {
                Reach.call(a, "refreshGlobe");
                assertEquals(written(a, 19, 59), globeTime(a, "FR"));
                assertEquals(written(a, 13, 59), globeTime(a, "US"));
            });
            boolean turned = Reach.waitFor(scenario, a -> (written(a, 20, 0) + " prime").equals(globeTime(a, "FR")), 10_000);
            // What it showed instead, for the one time it did (2026-12-31, Bedroom Fire TV; not again in six runs).
            assertTrue("the clock never turned: " + Reach.read(scenario, a -> globeTime(a, "FR") + ", on screen " + Reach.field(Reach.field(a, "globe"), "onScreen")
                    + ", covered " + Reach.field(Reach.field(a, "globe"), "covered") + ", prime " + PrimeTime.now("France")), turned);
            scenario.onActivity(a -> assertEquals(written(a, 14, 0), globeTime(a, "US")));

            // Not in prime time any more once Settings' hours say so.
            scenario.onActivity(a -> {
                Reach.prefs("worldtv").edit().putString("set_primeFrom", String.valueOf(21 * 60)).commit();
                GlobeView globe = (GlobeView) Reach.field(a, "globe");
                // A hop the opposite arrow undoes only because the globe remembers it: by itself it would lead elsewhere.
                @SuppressWarnings("unchecked")
                List<GlobeView.Country> all = (List<GlobeView.Country>) Reach.field(globe, "countries");
                String from = null;
                for (GlobeView.Country c : all) {
                    GlobeView.Country right = c.group == null ? null : GlobeView.next(all, c, 1);
                    if (right == null || GlobeView.next(all, right, 3) == c) continue;
                    from = c.code;
                    break;
                }
                assertNotNull(from);
                globe.selectCode(from, false);
                assertTrue(globe.move(1));
                Reach.call(a, "primeTimeChanged");
                assertEquals(written(a, 20, 0), globeTime(a, "FR"));
                globe.move(3);
                assertEquals("the opposite arrow still goes back", from, globeCountry(a));
                globe.selectCode("FR", false);
            });

            // Under a long list open as a page it doesn't follow the clock; in sight again, it is right at once.
            parisFrom(20, 29, 57);
            scenario.onActivity(a -> {
                Reach.call(a, "refreshGlobe");
                Reach.call(a, "showGlobeCountries", Reach.field(a, "globe"));
                assertTrue("the countries are a page", (boolean) Reach.call(a, "longListShowing"));
            });
            SystemClock.sleep(5000);
            scenario.onActivity(a -> {
                assertEquals("covered", written(a, 20, 29), globeTime(a, "FR"));
                Reach.call(a, "hideListPicker");
                assertEquals("in sight again", written(a, 20, 30), globeTime(a, "FR"));
            });

            // Closed, it doesn't follow the clock; opened again, it is right at once.
            parisFrom(21, 9, 57);
            scenario.onActivity(a -> {
                Reach.call(a, "refreshGlobe");
                Reach.call(a, "hideGlobe");
            });
            SystemClock.sleep(5000);
            scenario.onActivity(a -> {
                assertEquals("closed", written(a, 21, 9) + " prime", globeTime(a, "FR"));
                Reach.call(a, "showGlobe", "FR");
                assertEquals("open again", written(a, 21, 10) + " prime", globeTime(a, "FR"));

                // Stats' globe has ranks, no times.
                Reach.set(a, "globeFromStats", true);
                Reach.set(a, "explored", new ArrayList<>(java.util.Collections.singletonMap("FR", 60_000L).entrySet()));
                Reach.call(a, "lightGlobe");
                assertTrue("France is on it", ((GlobeView) Reach.field(a, "globe")).selectable("FR"));
                assertNull(globeTime(a, "FR"));
                Reach.set(a, "explored", new ArrayList<>());
                Reach.set(a, "globeFromStats", false);
                Reach.call(a, "refreshGlobe");
                assertNotNull(globeTime(a, "FR"));

                // Turned off with its pill, with the globe open.
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                View zones = row.getChildAt(row.getChildCount() - 1);
                zones.performClick();
                assertNull(globeTime(a, "FR"));
                Reach.call(a, "refreshGlobe");
                assertNull("off stays off", globeTime(a, "FR"));
                assertFalse(Reach.prefs("worldtv_state").contains("globeZones"));
                zones.performClick();
                assertNotNull(globeTime(a, "FR"));

                Reach.call(a, "hideGlobe");
            });
        }
    }
}
