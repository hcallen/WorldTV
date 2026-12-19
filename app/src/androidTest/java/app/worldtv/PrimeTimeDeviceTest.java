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

/** Prime time (owner, 2026-12-19): the marks in the lists and country filters, and the pill, only while Settings shows it. */
@RunWith(AndroidJUnit4.class)
public class PrimeTimeDeviceTest {
    private final List<Runnable> putBack = new ArrayList<>();
    private static final String MARK = "🌇";

    @Before
    public void keep() {
        Reach.resetPrimeTime();
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_primeTime", "set_primeFrom", "set_primeTo", "set_globeTimes", "set_broadcastLang"));
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "last", "primeOnly", "browseCountry", "browseCategory", "guideCountry", "guideCategory", "radioCountry", "genre.*"));
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().remove("set_primeFrom").remove("set_primeTo").remove("set_globeTimes").putString("set_broadcastLang", "any").commit();
        Reach.prefs("worldtv_state").edit().remove("last").remove("primeOnly").putString("browseCountry", "").putString("browseCategory", "-")
                .remove("guideCountry").remove("guideCategory").putString("radioCountry", "").remove("genre.*").commit();
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York")); // the TV's own country goes by it
        paris(21, 0);
    }

    @After
    public void restore() {
        Reach.resetPrimeTime();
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

    private static void show(boolean on) {
        Reach.prefs("worldtv").edit().putString("set_primeTime", on ? "on" : "off").commit();
    }

    private static List<String> chips(ViewGroup row) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) out.add(String.valueOf(row.getChildAt(i).getTag()));
        return out;
    }

    private static View chip(MainActivity a, String row, String tag) {
        ViewGroup chips = (ViewGroup) Reach.field(a, row);
        int at = chips(chips).indexOf(tag);
        return at < 0 ? null : chips.getChildAt(at);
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
            ViewGroup texts = (ViewGroup) ((ViewGroup) list.getChildAt(at - list.getFirstVisiblePosition())).getChildAt(2);
            return ((TextView) texts.getChildAt(1)).getText().toString();
        });
    }

    private static ActivityScenario<MainActivity> launch() {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        Reach.tv(scenario);
        Reach.focusTopChannel(scenario);
        assertTrue("the list never came", Reach.waitFor(scenario, a -> shown(a).size() > 1000));
        return scenario;
    }

    @Test
    public void nothingSaysSoUnlessSettingsShowsIt() {
        Reach.prefs("worldtv").edit().remove("set_primeTime").commit(); // as installed
        try (ActivityScenario<MainActivity> scenario = launch()) {
            assertFalse(line(scenario, "FR").contains(MARK));
            assertEquals(Arrays.asList("country", "category", "lang"),
                    Reach.read(scenario, a -> chips((ViewGroup) Reach.field(a, "browseCountryRow")).subList(0, 3)));
            scenario.onActivity(a -> assertNull(chip(a, "browseCountryRow", "prime")));
        }
    }

    @Test
    public void rowsAndTheCountryFilterAreMarkedWhereItIsPrimeTimeNow() {
        show(true);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            String france = line(scenario, "FR"), us = line(scenario, "US");
            assertTrue(france, france.startsWith("🇫🇷 France  ·  ") && france.endsWith("  ·  " + MARK));
            assertEquals("once: " + france, france.indexOf(MARK), france.lastIndexOf(MARK));
            assertFalse("the icon alone: " + france, france.contains("Prime time"));
            assertFalse(us, us.contains(MARK));
            scenario.onActivity(a -> chip(a, "browseCountryRow", "country").performClick());
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue(pickerRow(scenario, "FR").matches("🇫🇷 +France  ·  \\d+  ·  " + MARK));
            assertFalse(pickerRow(scenario, "US").contains(MARK));
            assertFalse(pickerRow(scenario, "*").contains(MARK));
            scenario.onActivity(a -> Reach.call(a, "hideListPicker"));

            // Two hours on it is over in France and has begun nowhere a row is: the rows on screen say so by themselves.
            line(scenario, "FR");
            paris(23, 0);
            scenario.onActivity(a -> ((Runnable) Reach.field(a, "primeTick")).run());
            assertFalse(line(scenario, "FR").contains(MARK));
        }
    }

    private static String globeCountry(MainActivity a) {
        Object selected = Reach.call(Reach.field(a, "globe"), "selected");
        return selected == null ? null : ((GlobeView.Country) selected).code;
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

    @Test
    public void thePillAfterLanguageLeavesOnlyCountriesInPrimeTime() {
        show(true);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            int all = Reach.read(scenario, a -> shown(a).size());
            assertEquals(Arrays.asList("country", "category", "lang", "prime"),
                    Reach.read(scenario, a -> chips((ViewGroup) Reach.field(a, "browseCountryRow")).subList(0, 4)));
            scenario.onActivity(a -> {
                chip(a, "browseCountryRow", "prime").requestFocus();
                chip(a, "browseCountryRow", "prime").performClick();
            });
            scenario.onActivity(a -> {
                Set<String> left = countries(shown(a));
                assertTrue("France: " + left, left.contains("FR"));
                assertTrue("the UK, 8 PM there: " + left, left.contains("UK"));
                assertFalse("the US, 3 PM there", left.contains("US"));
                assertFalse("Japan, 5 AM there", left.contains("JP"));
                assertTrue(shown(a).size() < all);
                assertTrue("lit", chip(a, "browseCountryRow", "prime").isSelected());
                assertTrue("the highlight stays on it", chip(a, "browseCountryRow", "prime").isFocused());
                assertNotNull("✕ clears it", chip(a, "browseCountryRow", "clear"));
                assertTrue(((TextView) Reach.field(a, "middleTitle")).getText().toString().endsWith("Prime time"));
            });
            // The pop-up starts with it, and turning it off there turns it off here.
            scenario.onActivity(a -> {
                Reach.call(a, "play", shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
                assertTrue(chip(a, "splitPickerFilterRow", "prime").isSelected());
                @SuppressWarnings("unchecked")
                List<Channel> picks = (List<Channel>) Reach.field(a, "splitPickerChannels");
                assertFalse(countries(picks).contains("US"));
                chip(a, "splitPickerFilterRow", "prime").performClick();
                assertTrue(countries(picks).contains("US"));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
            assertTrue("Search & browse kept the filter", Reach.waitFor(scenario, a -> countries(shown(a)).contains("US")));
            // ✕ takes it off with the others.
            scenario.onActivity(a -> {
                chip(a, "browseCountryRow", "prime").performClick();
                assertFalse(countries(shown(a)).contains("US"));
                chip(a, "browseCountryRow", "clear").performClick();
                assertTrue(countries(shown(a)).contains("US"));
                assertFalse(chip(a, "browseCountryRow", "prime").isSelected());
            });
        }
    }

    /** Owner (2026-12-19): turned off in Settings with the filter on, nothing is filtered by it any more, wherever it was. */
    @Test
    public void turningItOffInSettingsTakesThePillItsFilterAndTheMarksAway() {
        show(true);
        Reach.prefs("worldtv_state").edit().putString("primeOnly", "on").commit(); // left on last time
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            assertTrue("remembered", Reach.waitFor(scenario, a -> !shown(a).isEmpty() && !countries(shown(a)).contains("US")));
            SettingsModel website = Reach.read(scenario, a -> (SettingsModel) Reach.field(a, "settingsModel"));
            for (String where : new String[]{"in Settings", "on the website"}) {
                if (where.equals("in Settings")) {
                    scenario.onActivity(a -> {
                        Reach.call(a, "showSettings");
                        Reach.call(a, "selectSettingsSection", ((List<?>) Reach.field(a, "settingsSections")).indexOf(settingRow(a, "Show prime time").getParent()));
                    });
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    scenario.onActivity(a -> assertTrue("the setting can't be highlighted", settingRow(a, "Show prime time").requestFocus()));
                    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
                    scenario.onActivity(a -> Reach.call(a, "closePage"));
                } else {
                    scenario.onActivity(a -> assertTrue(website.set("primeTime", "off")));
                }
                scenario.onActivity(a -> {
                    assertEquals(where, "off", Reach.prefs("worldtv").getString("set_primeTime", null));
                    assertTrue(where + ": still filtered", countries(shown(a)).contains("US"));
                    assertNull(where, chip(a, "browseCountryRow", "prime"));
                    String title = ((TextView) Reach.field(a, "middleTitle")).getText().toString();
                    assertFalse(where + ": " + title, title.contains("Prime time"));
                });
                assertFalse(where, line(scenario, "FR").contains(MARK));
                Reach.openGuide(scenario);
                assertTrue(where + ": the Guide is still filtered", Reach.waitFor(scenario, a -> !countries(Reach.guideChannels(a)).stream().allMatch(PrimeTime::now)));
                scenario.onActivity(a -> {
                    Reach.call(a, "closePage");
                    // Shown again, it starts without the filter; on once more, for the next round.
                    assertTrue(website.set("primeTime", "on"));
                    assertFalse("the filter came back by itself", chip(a, "browseCountryRow", "prime").isSelected());
                    assertTrue("the filter came back by itself", countries(shown(a)).contains("US"));
                    chip(a, "browseCountryRow", "prime").performClick();
                    assertFalse(countries(shown(a)).contains("US"));
                });
            }
        }
    }

    /** Channel up and down kept to countries in prime time after it was turned off, unless it played from the list on screen. */
    @Test
    public void channelUpAndDownLeaveTheFilterTooOnceItIsOff() {
        for (String from : new String[]{"the Guide", "the pop-up", "Random", "Search & browse, with Recent open since"}) {
            show(true);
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
                    assertTrue(((SettingsModel) Reach.field(a, "settingsModel")).set("primeTime", "off"));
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
        show(true);
        Reach.prefs("worldtv").edit().putString("set_primeFrom", "870").putString("set_primeTo", "930").commit(); // 2:30 to 3:30 PM
        try (ActivityScenario<MainActivity> scenario = launch()) {
            assertTrue("3 PM in the US", line(scenario, "US").contains(MARK));
            assertFalse("9 PM in France", line(scenario, "FR").contains(MARK));
        }
    }

    @Test
    public void theGuideAndTheGlobeHaveThePillToo() {
        show(true);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            Reach.openGuide(scenario);
            int rows = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            scenario.onActivity(a -> {
                assertEquals("prime", chips((ViewGroup) Reach.field(a, "guideFilters")).get(3));
                chip(a, "guideFilters", "prime").performClick();
            });
            assertTrue("the Guide lists other countries", Reach.waitFor(scenario, a -> {
                @SuppressWarnings("unchecked")
                List<Channel> list = (List<Channel>) Reach.field(a, "guideChannels");
                for (Channel c : list) if (!PrimeTime.now(c.country)) return false;
                return !list.isEmpty() && list.size() < rows && chip(a, "guideFilters", "prime").isSelected();
            }));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ViewGroup list = (ViewGroup) Reach.field(a, "guideList");
                assertTrue(list.getChildCount() > 0);
                for (int i = 0; i < list.getChildCount(); i++) {
                    View meta = (View) Reach.field(list.getChildAt(i).getTag(), "meta"), mark = (View) Reach.field(list.getChildAt(i).getTag(), "prime");
                    assertTrue("the Guide's rows are marked too", mark.isShown());
                    assertEquals(MARK, ((TextView) mark).getText().toString());
                    // At the end of its line, whole, however long the line is: the channel's column is narrow.
                    android.graphics.Rect seen = new android.graphics.Rect();
                    assertTrue(mark.getGlobalVisibleRect(seen));
                    assertEquals("cut off", mark.getWidth(), seen.width());
                    assertTrue("over the line", Reach.place(mark).left >= Reach.place(meta).right);
                }
            });
            // 11 PM in Paris: over there, and the rows on screen say so without being listed again.
            scenario.onActivity(a -> {
                paris(23, 0);
                ((Runnable) Reach.field(a, "primeTick")).run();
                ListView list = (ListView) Reach.field(a, "guideList");
                for (int i = 0; i < list.getChildCount(); i++) {
                    boolean still = PrimeTime.now(Reach.guideChannels(a).get(list.getFirstVisiblePosition() + i).country);
                    assertEquals(still, ((View) Reach.field(list.getChildAt(i).getTag(), "prime")).getVisibility() == View.VISIBLE);
                }
                paris(21, 0);
                ((Runnable) Reach.field(a, "primeTick")).run();
            });
            scenario.onActivity(a -> {
                Reach.call(a, "closePage");
                Reach.call(a, "showGlobe");
            });
            boolean lit = Reach.waitFor(scenario, a -> {
                Set<?> countries = ((java.util.Map<?, ?>) Reach.field(a, "globeLit")).keySet();
                return countries.contains("FR") && !countries.contains("US") && chip(a, "globeFilterRow", "prime") != null
                        && chip(a, "globeFilterRow", "prime").isSelected();
            });
            assertTrue("the globe's countries: " + Reach.read(scenario, a -> ((View) Reach.field(a, "globeOverlay")).isShown() + " "
                    + ((java.util.Map<?, ?>) Reach.field(a, "globeLit")).keySet() + " " + chips((ViewGroup) Reach.field(a, "globeFilterRow"))), lit);
        }
    }

    /** With the filter on, the list follows the time too: not under the highlight, but as soon as that is elsewhere. */
    @Test
    public void theFilteredListFollowsTheTimeOnceTheHighlightIsElsewhere() {
        show(true);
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
                chip(a, "browseCountryRow", "lang").requestFocus();
                assertFalse("France is still there", countries(shown(a)).contains("FR"));
                assertTrue(countries(shown(a)).contains("UK"));
                assertTrue("the highlight moved", chip(a, "browseCountryRow", "lang").isFocused());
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
        show(true);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                int us = 0;
                while (!shown(a).get(us).country.equals("US")) us++;
                Reach.call(a, "play", shown(a), us, false);
                assertEquals("US", ((Channel) Reach.call(a, "current")).country);
                chip(a, "browseCountryRow", "prime").performClick();
                Set<String> over = countries(shown(a));
                assertTrue(over.contains("FR"));
                over.removeIf(PrimeTime::now);
                assertEquals("listed from elsewhere", new HashSet<>(), over);
                chip(a, "browseCountryRow", "country").performClick();
                @SuppressWarnings("unchecked")
                List<String[]> items = (List<String[]>) Reach.field(a, "listPickerItems");
                assertTrue("countries to choose from", items.size() > 2);
                for (String[] item : items.subList(1, items.size())) assertTrue(item[1], PrimeTime.now(item[0]));
                assertTrue("All countries has as many as are listed: " + items.get(0)[1], items.get(0)[1].endsWith(" " + shown(a).size()));
                Reach.call(a, "hideListPicker");
            });
        }
    }

    /** The Change channel pop-up's list does the same. */
    @Test
    public void thePopUpsFilteredListFollowsTheTimeToo() {
        show(true);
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
                chip(a, "splitPickerFilterRow", "lang").requestFocus();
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
     * Its settings have a part of Browsing to themselves, all of them there also while it is off (owner, 2026-12-19),
     * on the TV and the website; hours chosen while it is off count once it is on.
     */
    @Test
    public void itsSettingsAreAllThereUnderTheirOwnHeading() {
        show(false);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            List<String> titles = Arrays.asList("Show prime time", "Prime time starts", "Prime time ends");
            scenario.onActivity(a -> {
                ViewGroup section = (ViewGroup) settingRow(a, titles.get(0)).getParent();
                assertEquals("in Browsing", "Browsing", ((TextView) section.getChildAt(0)).getText().toString());
                int at = section.indexOfChild(settingRow(a, titles.get(0)));
                assertEquals("PRIME TIME", ((TextView) section.getChildAt(at - 1)).getText().toString());
                assertEquals("nothing else under it", at + titles.size(), section.getChildCount());
                for (int i = 0; i < titles.size(); i++) {
                    View row = settingRow(a, titles.get(i));
                    assertEquals(titles.get(i), at + i, section.indexOfChild(row));
                    assertEquals(titles.get(i) + " while off", View.VISIBLE, row.getVisibility());
                }
                SettingsModel website = (SettingsModel) Reach.field(a, "settingsModel");
                assertEquals(titles, under(website, "Prime time"));
                // From 7 PM, chosen while off: London, where it is 7:30 PM, only counts once it is on.
                paris(20, 30);
                assertTrue(website.set("primeFrom", String.valueOf(19 * 60)));
                assertTrue(website.set("primeTime", "on"));
                assertTrue("7:30 PM in London", PrimeTime.now("UK"));
                Reach.call(a, "closePage");
            });
        }
    }

    /** The titles the website shows under this heading, down to the next one. */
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

    /** Radio's lists and country filter follow it too. */
    @Test
    public void stationsAndRadioCountriesFollowIt() {
        show(true);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            try {
                assertTrue("no stations", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "radioMode") && shown(a).size() > 20
                        && countries(shown(a)).contains("US") && chip(a, "recentSearchRow", "prime") != null));
                // On the globe, the US goes out: it turns to the country in prime time with the most stations.
                scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
                assertTrue("the globe never showed the US", Reach.waitFor(scenario, a -> "US".equals(globeCountry(a)) && chip(a, "globeFilterRow", "prime") != null));
                scenario.onActivity(a -> {
                    chip(a, "globeFilterRow", "prime").performClick();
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
                });
                assertTrue("stations from elsewhere", Reach.waitFor(scenario, a -> {
                    for (Channel c : shown(a)) if (!PrimeTime.now(c.country)) return false;
                    return !shown(a).isEmpty();
                }));
                scenario.onActivity(a -> chip(a, "recentSearchRow", "country").performClick());
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue(pickerRow(scenario, "FR").contains(MARK));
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

    /** What the globe says it is in a country (where most people live, if it has several time zones): its time, and whether it is marked as prime time; null for nothing. */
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

    /** The time zones on the globe are a setting of their own, off unless turned on, whatever prime time is (owner, 2026-12-19). */
    @Test
    public void theGlobesTimeZonesAreTheirOwnSetting() {
        show(true);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                SettingsModel website = (SettingsModel) Reach.field(a, "settingsModel");
                assertTrue("not under Prime time", under(website, "What's shown").contains("Time zones on the globe"));
                Reach.call(a, "showGlobe", "US");
            });
            assertTrue("the globe never showed the US", Reach.waitFor(scenario, a -> "US".equals(globeCountry(a)), 60_000));
            scenario.onActivity(a -> {
                assertNull("off by default, with prime time shown", globeTime(a, "US"));
                show(false);
                Reach.call(a, "primeTimeChanged", true);
                assertTrue(((SettingsModel) Reach.field(a, "settingsModel")).set("globeTimes", "on")); // the website, with the globe open
                Reach.call(a, "lightGlobe"); // a filter changed before the time zones are there
                assertNull("no times until the zones inside countries are loaded", globeTime(a, "US"));
            });
            // The zones inside countries are loaded only now.
            assertTrue("no time without prime time", Reach.waitFor(scenario, a -> written(a, 15, 0).equals(globeTime(a, "US"))));
            scenario.onActivity(a -> {
                assertEquals("not marked", written(a, 21, 0), globeTime(a, "FR"));
                GlobeView globe = (GlobeView) Reach.field(a, "globe");
                assertTrue("the US by its time zones", globe.selected().zones.length > 4);
                assertTrue(globe.move(2));
                assertEquals("one hop leaves the US, whatever zones it has", "MX", globeCountry(a));
                show(true);
                Reach.call(a, "primeTimeChanged", true);
                assertEquals("marked with prime time", written(a, 21, 0) + " prime", globeTime(a, "FR"));
                Reach.call(a, "hideGlobe");
            });
        }
    }

    /** Stats' globe has ranks, never times: with the setting on it doesn't load the time zones inside countries either. */
    @Test
    public void statsGlobeNeedsNoTimeZones() {
        Reach.prefs("worldtv").edit().putString("set_globeTimes", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                android.content.SharedPreferences played = Reach.prefs("globe-times-test");
                played.edit().clear().commit();
                Stats stats = new Stats(played);
                Channel tv = new Channel(false, "globe-times-test.fr", "Une chaîne");
                tv.country = "FR";
                stats.add(tv, null, null, 3_600_000L);
                Reach.set(a, "stats", stats);
                Reach.call(a, "showStats");
                Reach.call(a, "showExploredGlobe");
            });
            assertTrue("the globe never opened from Stats", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                assertFalse("the time zones were loaded", ((GlobeView) Reach.field(a, "globe")).isLoaded(true));
                assertNull(globeTime(a, "FR"));
            });
        }
    }

    /** The globe tells the time in each country, marked where it is prime time while that is shown, and keeps it right while it is open. */
    @Test
    public void theGlobeTellsTheTime() {
        show(true);
        Reach.prefs("worldtv").edit().putString("set_globeTimes", "on").commit();
        parisFrom(19, 59, 30);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGlobe", "FR"));
            assertTrue("the globe never showed France", Reach.waitFor(scenario, a -> "FR".equals(globeCountry(a)), 60_000));
            // Just before eight in Paris; then the clock turns by itself, and prime time starts there.
            parisFrom(19, 59, 56);
            scenario.onActivity(a -> {
                Reach.call(a, "refreshGlobe");
                assertEquals(written(a, 19, 59), globeTime(a, "FR"));
                assertEquals(written(a, 13, 59), globeTime(a, "US"));
            });
            assertTrue("the clock never turned", Reach.waitFor(scenario, a -> (written(a, 20, 0) + " prime").equals(globeTime(a, "FR")), 10_000));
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
                Reach.call(a, "primeTimeChanged", false);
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

                // Turned off from the website, with the globe open.
                SettingsModel website = (SettingsModel) Reach.field(a, "settingsModel");
                assertTrue(website.set("globeTimes", "off"));
                assertNull(globeTime(a, "FR"));
                Reach.call(a, "refreshGlobe");
                assertNull("off stays off", globeTime(a, "FR"));
                assertTrue("prime time itself is still shown", (boolean) Reach.call(a, "showsPrime"));
                assertTrue(website.set("globeTimes", "on"));
                assertNotNull(globeTime(a, "FR"));

                Reach.call(a, "hideGlobe");
            });
        }
    }
}
