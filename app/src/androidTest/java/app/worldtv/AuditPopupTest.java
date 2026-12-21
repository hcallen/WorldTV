package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.database.DataSetObserver;
import android.view.View;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What the code audit of 2026-12-17 found in Radio and in the Change channel pop-up, with the real lists: Random
 * while multi-view is in the preview, the highlight after a country is chosen in the pop-up, a country's station
 * count, and a group renamed in the pop-up.
 */
@RunWith(AndroidJUnit4.class)
public class AuditPopupTest {
    private static final long STATIONS_MS = 120_000;
    private Runnable putBack;

    @Before
    public void startOnTheMenu() {
        // What these tests choose and play: the open group, Radio's country and genres, the searches, Recent, Stats.
        Runnable chosen = Reach.keep(Reach.prefs("worldtv_state"), "group", "radioCountry", "genre.*", "genre.AT",
                "recentSearchesTv", "recentSearchesRadio"), played = Reach.keepPlays();
        putBack = () -> {
            chosen.run();
            played.run();
        };
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Radio's Search & browse with its stations there (none chosen country: the popular ones). */
    private static void radioStations(ActivityScenario<MainActivity> scenario) {
        scenario.onActivity(a -> {
            Reach.call(a, "switchMode", true);
            ((RadioBrowse) Reach.field(a, "radioBrowse")).country(null);
            Reach.call(a, "openBrowse", false);
        });
        assertTrue("the stations never came", Reach.waitFor(scenario, a ->
                !((List<?>) Reach.field(a, "radioCountries")).isEmpty() && !Reach.shown(a).isEmpty() && Reach.shown(a).get(0).radio, STATIONS_MS));
    }

    private static boolean inside(View v, View parent) {
        for (ViewParent p = v == null ? null : v.getParent(); p != null; p = p.getParent()) if (p == parent) return true;
        return false;
    }

    /** Random in Radio while TV's multi-view was in the preview said "No stations found.": a station plays alone. */
    @Test
    public void randomInRadioPlaysAStationWhileMultiViewIsInThePreview() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> channels = Reach.playFullScreen(scenario, 2);
            scenario.onActivity(a -> {
                Reach.call(a, "addPane", (Consumer<Object>) pane -> Reach.call(pane, "play", channels, 1));
                Reach.call(a, "exitFullscreen");
                assertTrue("multi-view isn't in the preview", (Boolean) Reach.call(a, "multiView"));
            });
            radioStations(scenario);
            try {
                scenario.onActivity(a -> {
                    assertTrue("multi-view left the preview when Radio opened", (Boolean) Reach.call(a, "multiView"));
                    Reach.call(a, "playRandom", new ArrayList<>(Reach.shown(a)));
                    Channel playing = (Channel) Reach.field(Reach.call(a, "active"), "channel");
                    assertTrue("no station plays: " + (playing == null ? null : playing.name), playing != null && playing.radio);
                    assertFalse("a station plays alone", (Boolean) Reach.call(a, "multiView"));
                    assertTrue("Random opens full screen", (Boolean) Reach.field(a, "fullscreen"));
                });
            } finally {
                scenario.onActivity(a -> {
                    if ((Boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                    Reach.call(a, "switchMode", false);
                });
            }
        }
    }

    /**
     * In Radio's Change station pop-up, OK on a country found by a search: its stations arrive a moment later, and
     * meanwhile the highlight left the pop-up for good.
     */
    @Test
    public void okOnACountryInThePopUpKeepsTheHighlightThere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            radioStations(scenario);
            try {
                scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(Reach.shown(a)), 0, true));
                assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (Boolean) Reach.field(a, "fullscreen")));
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(Reach.field(a, "pickerPill"), "set", "Austria");
                    Reach.call(a, "refreshSplitPickerList");
                    ListView list = (ListView) Reach.field(a, "splitPickerList");
                    List<?> countries = (List<?>) Reach.field(a, "splitPickerCountries");
                    assertEquals("the search finds Austria", "AT", ((Group) countries.get(0)).id);
                    list.setSelection(0);
                    assertTrue(list.requestFocus());
                    assertTrue(list.performItemClick(list.getChildAt(0), 0, list.getAdapter().getItemId(0)));
                    View focus = a.getCurrentFocus();
                    assertTrue("the highlight left the pop-up: " + focus, inside(focus, (View) Reach.field(a, "splitPickerOverlay")));
                });
                assertTrue("the highlight never came to Austria's stations", Reach.waitFor(scenario, a -> {
                    ListView list = (ListView) Reach.field(a, "splitPickerList");
                    return list.hasFocus() && list.getCount() > 0;
                }, STATIONS_MS));
                scenario.onActivity(a -> {
                    List<?> stations = (List<?>) Reach.field(a, "splitPickerChannels");
                    assertFalse("no stations at all", stations.isEmpty());
                    for (Object c : stations) assertEquals("AT", ((Channel) c).country);
                });
            } finally {
                scenario.onActivity(a -> {
                    Reach.call(a, "hideSplitPicker");
                    ((RadioBrowse) Reach.field(a, "radioBrowse")).country(null);
                    if ((Boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                    Reach.call(a, "switchMode", false);
                });
            }
        }
    }

    /**
     * A radio country found by a search opens with the genre kept for it: its row said how many stations the
     * country has, not how many that would show. Like the list of countries, it then gives no number.
     */
    @Test
    public void aRadioCountrysRowGivesNoCountWhileAGenreIsSet() {
        PrimeTime.clock = () -> java.time.Instant.parse("2026-12-20T09:00:00Z").toEpochMilli(); // 10 AM there: no prime time icon on the row
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            radioStations(scenario);
            RadioBrowse[] browse = new RadioBrowse[1];
            String[] was = new String[1];
            try {
                scenario.onActivity(a -> {
                    browse[0] = (RadioBrowse) Reach.field(a, "radioBrowse");
                    was[0] = browse[0].genre();
                    browse[0].genre(null);
                    ((EditText) Reach.field(a, "searchBox")).setText("Austria");
                    Reach.call(a, "runSearch", "Austria");
                });
                assertTrue("the search never found Austria", Reach.waitFor(scenario, a -> {
                    List<?> rows = (List<?>) Reach.field(a, "shownCountries");
                    return !rows.isEmpty() && "AT".equals(((Group) rows.get(0)).id);
                }, 30_000));
                String plain = I18n.t("Country") + Channel.KINDS + I18n.t("OK to open");
                scenario.onActivity(a -> {
                    String with = line(a);
                    assertTrue("no station count for Austria at all: " + with, with.length() > plain.length() && with.startsWith(I18n.t("Country")));
                    browse[0].genre("rock");
                    assertEquals(plain, line(a));
                });
            } finally {
                scenario.onActivity(a -> {
                    if (browse[0] != null) browse[0].genre(was[0]);
                    ((EditText) Reach.field(a, "searchBox")).setText("");
                    Reach.call(a, "switchMode", false);
                });
                Reach.resetPrimeTime();
            }
        }
    }

    /**
     * With Hide failed on, a radio country's number came from the directory even where a station of it had failed,
     * which the list then leaves out: more were said than shown. No number then until its list has been counted.
     */
    @Test
    public void aRadioCountrysNumberLeavesOutNothingHideFailedHides() {
        Runnable restore = Reach.keepPlays();
        Runnable settings = Reach.keep(Reach.prefs("worldtv"), "set_hideFailed");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            radioStations(scenario);
            scenario.onActivity(a -> {
                Group country = null;
                java.util.Map<?, ?> counted = (java.util.Map<?, ?>) Reach.field(a, "radioCounts");
                for (Object o : (List<?>) Reach.field(a, "radioCountries")) {
                    Group g = (Group) o;
                    if (g.type == Group.COUNTRY && g.count > 0 && counted.keySet().stream().noneMatch(k -> k.toString().startsWith(g.id + "|"))) {
                        country = g;
                        break;
                    }
                }
                assertNotNull("a country not counted yet", country);
                Reach.prefs("worldtv").edit().putString("set_hideFailed", "on").commit();
                assertEquals("nothing failed there: the directory's number", country.count, (int) Reach.call(a, "countOf", country, true));
                Channel failing = new Channel(true, "audit-failing", "Failing FM");
                failing.country = country.id;
                ((Stats) Reach.field(a, "stats")).failed(failing);
                assertEquals("one of them failed: no number", 0, (int) Reach.call(a, "countOf", country, true));
                Reach.prefs("worldtv").edit().remove("set_hideFailed").commit();
                assertEquals("nothing hidden: the directory's number", country.count, (int) Reach.call(a, "countOf", country, true));
                Reach.call(a, "switchMode", false);
            });
        } finally {
            settings.run();
            restore.run();
        }
    }

    /** What the first row of Search & browse, a country, says under its name. */
    private static String line(MainActivity a) {
        ListView list = Reach.channelList(a);
        View row = list.getAdapter().getView(0, null, list);
        return ((TextView[]) row.getTag())[1].getText().toString();
    }

    /**
     * Random in Radio's pop-up right after choosing a country, its stations still on their way: it said "No stations
     * found." It waits for them, as in Search & browse, and plays one of that country's.
     */
    @Test
    public void randomInThePopUpWaitsForStationsStillOnTheirWay() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            radioStations(scenario);
            try {
                scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(Reach.shown(a)), 0, true));
                assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (Boolean) Reach.field(a, "fullscreen")));
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    // Radio's pop-up has Search & browse's own country and genre.
                    ((RadioBrowse) Reach.field(a, "radioBrowse")).country("AT");
                    Reach.call(a, "refreshSplitPickerList");
                    assertTrue("Austria's stations are there at once: nothing to wait for",
                            (Boolean) Reach.field(a, "pickerLoading") && ((List<?>) Reach.field(a, "splitPickerChannels")).isEmpty());
                    Reach.call(a, "playRandomFromPicker");
                    assertTrue("it gave up with the stations still on their way", (Boolean) Reach.call(a, "splitPickerShowing"));
                });
                assertTrue("no station of Austria's was played once they came", Reach.waitFor(scenario, a -> {
                    Channel playing = (Channel) Reach.field(Reach.call(a, "active"), "channel");
                    return !(Boolean) Reach.call(a, "splitPickerShowing") && playing != null && playing.radio && "AT".equals(playing.country);
                }, STATIONS_MS));
            } finally {
                scenario.onActivity(a -> {
                    if ((Boolean) Reach.call(a, "splitPickerShowing")) Reach.call(a, "hideSplitPicker");
                    ((RadioBrowse) Reach.field(a, "radioBrowse")).country(null);
                    if ((Boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                    Reach.call(a, "switchMode", false);
                });
            }
        }
    }

    /**
     * A search in TV's pop-up that finds nothing left the highlight waiting for results, as if some were on their
     * way like radio's: the next list of any kind then took it from the filters.
     */
    @Test
    public void aSearchThatFindsNothingInTvsPopUpLeavesTheHighlightWhereItIs() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 2);
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(Reach.field(a, "pickerPill"), "set", "qzxqzxqzx");
                    Reach.call(a, "searchDone", true);
                    assertEquals("something was found", 0, ((ListView) Reach.field(a, "splitPickerList")).getCount());
                    assertFalse("the highlight waits for results that aren't coming", (Boolean) Reach.field(a, "pickerFocusWhenLoaded"));
                    // Results there are: the highlight goes to them, as it did.
                    Reach.call(Reach.field(a, "pickerPill"), "set", "");
                    Reach.call(a, "searchDone", true);
                    ListView list = (ListView) Reach.field(a, "splitPickerList");
                    assertTrue(list.getCount() > 0);
                    assertTrue("the highlight didn't go to the results", list.hasFocus());
                });
            } finally {
                scenario.onActivity(a -> {
                    Reach.call(a, "hideSplitPicker");
                    if ((Boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                });
            }
        }
    }

    /**
     * A group renamed in the pop-up while the Groups page under it had it open: back on the page it still had its
     * old name, and Rename and Delete there did nothing.
     */
    @Test
    public void aGroupRenamedInThePopUpIsRenamedOnThePageUnderIt() {
        String old = "Audit old", renamed = "Audit new", other = "Audit other";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                scenario.onActivity(a -> {
                    ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                    groups.add(old, false);
                    groups.add(other, false);
                    for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
                    Reach.call(a, "chooseGroup", old, false);
                    assertTrue(groupPill(a).contains(old));
                });
                Reach.playFullScreen(scenario, 2);
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    Reach.call(a, "selectSplitPickerTab", 1); // Groups
                    // Choosing among the groups in the pop-up changes nothing on the page under it: nothing of it
                    // is made again.
                    TextView pill = groupPillView(a);
                    ListAdapter listed = Reach.channelList(a).getAdapter();
                    int[] redone = {0};
                    DataSetObserver watch = new DataSetObserver() {
                        @Override public void onChanged() {
                            redone[0]++;
                        }
                    };
                    listed.registerDataSetObserver(watch);
                    Reach.call(a, "chooseGroup", other, true);
                    Reach.call(a, "chooseGroup", old, true);
                    listed.unregisterDataSetObserver(watch);
                    assertSame("the page's pills were made again", pill, groupPillView(a));
                    assertEquals("the page's list was filled again", 0, redone[0]);
                    assertTrue("couldn't rename", (Boolean) Reach.call(a, "renameGroup", old, renamed, true));
                    Reach.call(a, "hideSplitPicker");
                    Reach.call(a, "exitFullscreen");
                    assertEquals("the page still has the old name open", renamed, Reach.call(a, "openGroupName", false));
                    assertEquals("and so will the next start", renamed, Reach.prefs("worldtv_state").getString("group", null));
                    assertTrue("the page's pill still says " + groupPill(a), groupPill(a).contains(renamed));
                });
            } finally {
                scenario.onActivity(a -> {
                    if ((Boolean) Reach.field(a, "fullscreen")) Reach.call(a, "exitFullscreen");
                    ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                    groups.delete(old, false);
                    groups.delete(renamed, false);
                    groups.delete(other, false);
                    Reach.call(a, "groupsChanged");
                });
            }
        }
    }

    /** What the Groups page's pill that names the open group says. */
    private static String groupPill(MainActivity a) {
        return groupPillView(a).getText().toString();
    }

    private static TextView groupPillView(MainActivity a) {
        LinearLayout row = (LinearLayout) Reach.call(a, "filterRow", false);
        for (int i = 0; i < row.getChildCount(); i++) {
            View v = row.getChildAt(i);
            if ("group".equals(v.getTag())) return (TextView) v;
        }
        fail("no group pill");
        return null;
    }
}
