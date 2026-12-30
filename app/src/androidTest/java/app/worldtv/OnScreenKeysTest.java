package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The keys named on screen do what is said, wherever the highlight is (owner, 2026-12-17): each is read from the
 * screen, then pressed as the remote does.
 */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class OnScreenKeysTest {
    private Runnable putBack;

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
        Runnable lang = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        Reach.prefs("worldtv").edit().putString("set_lang", "en").commit();
        Runnable plays = Reach.keepPlays(), filters = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "primeOnly", "addedOnly");
        // No filters left by whoever used the profile before: a category can leave one country, with no other to choose.
        Reach.prefs("worldtv_state").edit().remove("browseCountry").remove("browseCategory").remove("primeOnly").remove("addedOnly").commit();
        putBack = () -> {
            plays.run();
            filters.run();
            lang.run();
        };
    }

    @After
    public void putPlaysAndFiltersBack() {
        putBack.run();
    }

    /** BACK goes back the way the list was come to: the menu, then out of it, then out of WorldTV. */
    @Test
    public void backInAListOpenedFromTheMenuGoesBackToTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ never went into the list", on(scenario, "channelList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("◀ or BACK Show the menu"));
            assertFalse("the keys: " + hints(scenario), hints(scenario).contains("Exit"));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu again", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));

            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("BACK Close the menu"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", on(scenario, "channelList"));
            assertEquals("on the row it was", 1, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("BACK Exit"));
            assertEquals(Lifecycle.State.RESUMED, scenario.getState());

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        }
    }

    /** What ▼ is said to lead to, from the switch, Random and the search box, down to the list. */
    @Test
    public void theArrowsLeadWhereTheKeysSay() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ never went to the switch", on(scenario, "modeTv"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).startsWith("◀ ▶ TV or Radio\nOK Select\n▼ Navigate to the menu"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to Radio", on(scenario, "modeRadio"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the menu", on(scenario, "leftList"));

            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT); // into the channel list
            assertTrue("▶ should go to the list", on(scenario, "channelList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP); // lands on the lit Country filter chip (or searchBox if none lit)
            boolean onFilter = Reach.read(scenario, a -> a.getCurrentFocus() != null
                    && a.getCurrentFocus().getParent() == Reach.field(a, "browseCountryRow"));
            if (onFilter) Reach.press(KeyEvent.KEYCODE_DPAD_LEFT); // expands 🔍 onto search box on the same row
            assertTrue("◀ from first filter should expand the search box", on(scenario, "searchBox"));
            // Its keys alone: no remark about typing a name after OK (owner, 2026-12-26).
            assertTrue("the keys: " + hints(scenario), hints(scenario).startsWith("OK Search\n▶ Navigate to filters\n"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to the filters", Reach.waitFor(scenario, a -> a.getCurrentFocus() != null
                    && a.getCurrentFocus().getParent() == Reach.field(a, "browseCountryRow")));
            assertTrue("the keys: " + hints(scenario), hints(scenario).startsWith("OK Select\n◀ ▶ Navigate filters\n▼ Navigate to results"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the results", on(scenario, "channelList"));
        }
    }

    /** A row that opens something (Add a channel) has nothing to play or to remove; the channels under it do. */
    @Test
    public void aRowThatOpensSomethingSaysSo() {
        Channel made = Customs.make(false, "Test keys", "https://example.invalid/keys", null);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                scenario.onActivity(a -> {
                    Reach.call(Reach.field(a, "customs"), "addAll", Collections.singletonList(made));
                    for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.CUSTOM) Reach.call(a, "openGroup", g);
                    Reach.channelList(a).requestFocus();
                    Reach.channelList(a).setSelection(0);
                });
                assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> text(a, "hintsView").startsWith("OK Open\n")));
                assertFalse("the keys: " + hints(scenario), hints(scenario).contains("Hold OK"));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> text(a, "hintsView").startsWith("OK Play in the preview\n")
                        && text(a, "hintsView").contains("Hold OK Change its groups or remove it")));
            } finally {
                scenario.onActivity(a -> Reach.call(Reach.field(a, "customs"), "remove", made));
            }
        }
    }

    /** Owner (2026-12-17): Stats has the left menu beside it, as the lists do: folded to its icons, opened by ◀ and BACK. */
    @Test
    public void statsHasTheMenuBesideItAsTheListsDo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened", inStats(scenario));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "statsOverlay")));
            assertEquals("the icon lit", Group.STATS, lit(scenario));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").contains("◀ or BACK Show the menu"));
            View row = Reach.read(scenario, MainActivity::getCurrentFocus);

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            assertTrue("over Stats", showing(scenario, "statsOverlay"));
            assertEquals("the highlight in it", Group.STATS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("▶ or BACK Close the menu"));
            assertTrue("the keys start under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "statsKeys"), 3_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));
            assertEquals("where the highlight was", row, Reach.read(scenario, MainActivity::getCurrentFocus));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("◀ Show the menu BACK Exit"));

            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back into Stats", inStats(scenario));

            scenario.onActivity(a -> Reach.call(a, "showRecap"));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("◀ Show the menu BACK Back to Stats"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("the recap should still be open", inStats(scenario) && (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "statsRecap")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should go back to Stats", inStats(scenario) && !(boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "statsRecap")));

            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        }
    }

    /** From the menu open over Stats, a list or the other mode takes Stats' place. */
    @Test
    public void theMenuOverStatsLeadsElsewhere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened", inStats(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "statsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus() && ((View) Reach.field(a, "browse")).isShown()));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened again", inStats(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the switch", on(scenario, "modeTv"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("Radio should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "statsShowing")
                    && (boolean) Reach.field(a, "radioMode") && Reach.leftMenu(a).hasFocus()));
        } finally {
            Reach.prefs("worldtv").edit().remove("radioMode").commit();
        }
    }

    /**
     * The highlight stays in the menu open over Stats, whose rows further down are below the menu's last entry; the Search
     * key leads from Stats to the search box; and the list chosen then is where the menu opens next.
     */
    @Test
    public void theHighlightNeverSlipsFromTheMenuIntoStats() {
        android.content.SharedPreferences played = ownStats();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openStats(scenario, played);
            assertTrue("a row to open further down", (int) Reach.read(scenario, a -> ((List<?>) Reach.field(a, "statsActions")).size()) > 1);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            int last = Reach.read(scenario, a -> {
                Reach.leftMenu(a).setSelection(Reach.leftMenu(a).getCount() - 1);
                return Reach.leftMenu(a).getCount() - 1;
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ from the last entry left the menu", on(scenario, "leftList"));
            assertEquals(last, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));

            // The globe of countries explored, with a list opened again under it meanwhile (the website can): Stats stays lit.
            scenario.onActivity(a -> Reach.call(a, "showExploredGlobe"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 30_000));
            scenario.onActivity(a -> {
                Reach.call(a, "openGroup", (Object) Reach.field(a, "currentGroup"));
                Reach.call(a, "hideGlobe");
            });
            assertTrue("Stats should be back", inStats(scenario));
            assertEquals("the icon lit after the globe", Group.STATS, lit(scenario));

            // The menu is empty while the lists are downloaded again: the highlight goes to the switch over it.
            List<Object> was = new ArrayList<>(Reach.read(scenario, a -> {
                List<?> groups = (List<?>) Reach.field(a, "groups");
                Reach.call(a, "setGroups", new ArrayList<Group>(), null, false);
                return groups;
            }));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("with an empty menu, the switch", on(scenario, "modeTv"));
            scenario.onActivity(a -> Reach.call(a, "setGroups", was, null, false));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the menu, filled again", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));

            Reach.press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("the Search key should lead to the search box", on(scenario, "searchBox"));
            assertFalse("with Stats closed", showing(scenario, "statsOverlay"));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));

            // Into the list that was open already, by way of Stats: the menu opens on that list again.
            scenario.onActivity(a -> {
                Reach.channelList(a).requestFocus();
                Reach.call(a, "backToMenu");
            });
            choose(scenario, Group.STATS);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "midPane")).hasFocus()));
            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            assertTrue("the menu never opened", on(scenario, "leftList"));
            assertEquals("the menu opens on the list", Group.SEARCH, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
        } finally {
            dropOwnStats(played);
        }
    }

    /**
     * Owner (2026-12-17): the most watched channels and most played stations are only to read, in Stats and in the recap.
     * ▼ goes past them to the page's end, and a row it highlights on the way is never half faded by the edge,
     * and looks like the others again once the highlight has left it.
     */
    @Test
    public void theMostWatchedChannelsAreOnlyToRead() {
        android.content.SharedPreferences played = ownStats();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openStats(scenario, played);
            for (boolean recap : new boolean[]{false, true}) {
                String page = recap ? "the recap" : "Stats";
                if (recap) scenario.onActivity(a -> Reach.call(a, "showRecap"));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                String opens = Reach.read(scenario, a -> {
                    StringBuilder b = new StringBuilder();
                    for (Object row : (List<?>) Reach.field(a, "statsActions")) b.append(name((ViewGroup) row)).append("; ");
                    return b.toString();
                });
                assertEquals(page + ": the rows to choose", recap ? "Countries explored; "
                        : "Your " + java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + " in WorldTV; Countries explored; ", opens);
                assertTrue(page + ": the channels are listed", Reach.read(scenario, a -> texts((ViewGroup) Reach.field(a, "statsCol")).contains("4.  ")));
                if (!recap) {
                    // Not useful there (owner, 2026-12-29); the stats made for this test have one.
                    assertFalse("Stats: streams that failed are listed",
                            Reach.read(scenario, a -> texts((ViewGroup) Reach.field(a, "statsCol")).contains("Failed ")));
                }
                assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").contains("OK Open"));

                // Down until a press changes nothing more: the first row may have the highlight from the start, the last only at the end.
                List<String> way = new ArrayList<>();
                way.add(Reach.read(scenario, OnScreenKeysTest::statsPlace));
                for (int i = 0; i < 40; i++) {
                    Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                    Reach.waitForQuiet(() -> Reach.read(scenario, a -> ((View) Reach.field(a, "statsScroll")).getScrollY()), 150, 5_000);
                    assertEquals(page + ", press " + (i + 1), "", Reach.read(scenario, OnScreenKeysTest::fadedHighlight));
                    Reach.waitFor(scenario, a -> leftBehind(a).isEmpty(), 1_000); // it takes a moment to shrink
                    assertEquals(page + ", press " + (i + 1) + ": rows that still look highlighted", "", Reach.read(scenario, OnScreenKeysTest::leftBehind));
                    String place = Reach.read(scenario, OnScreenKeysTest::statsPlace);
                    if (place.equals(way.get(way.size() - 1))) break;
                    way.add(place);
                }
                android.util.Log.i("OnScreenKeysTest", page + ": " + way);
                assertFalse(page + ": ▼ never reached the end", Reach.read(scenario, a -> ((View) Reach.field(a, "statsScroll")).canScrollVertically(1)));
                assertTrue(page + ": highlighted on the way: " + way, way.toString().contains("Countries explored"));

                // The last row highlighted with the page at its end: ▼ has nothing more to show, so the row keeps the highlight.
                // (Stats ends with that row; the recap goes on below it, which ▼ scrolls to.)
                if (recap) continue;
                scenario.onActivity(a -> {
                    List<?> rows = (List<?>) Reach.field(a, "statsActions");
                    View last = (View) rows.get(rows.size() - 1);
                    Reach.set(a, "lastStatsRow", last);
                    last.requestFocus();
                });
                Reach.waitForQuiet(() -> Reach.read(scenario, a -> ((View) Reach.field(a, "statsScroll")).getScrollY()), 150, 5_000);
                assertFalse(page + ": the page should still be at its end", Reach.read(scenario, a -> ((View) Reach.field(a, "statsScroll")).canScrollVertically(1)));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertEquals(page + ": ▼ at the end should leave the highlight on the last row",
                        "Countries explored", Reach.read(scenario, a -> a.getCurrentFocus() instanceof ViewGroup ? name((ViewGroup) a.getCurrentFocus()) : ""));
            }
        } finally {
            dropOwnStats(played);
        }
    }

    /** The rows of Stats without the highlight that are still drawn larger, or whose title still scrolls. */
    private static String leftBehind(MainActivity a) {
        StringBuilder b = new StringBuilder();
        for (Object o : (List<?>) Reach.field(a, "statsActions")) {
            ViewGroup row = (ViewGroup) o;
            boolean larger = Math.abs(row.getScaleX() - 1f) > 0.0005f; // the end of an animation isn't 1 to the last digit
            if (!row.isFocused() && (larger || row.isSelected())) b.append(name(row)).append(' ').append(row.getScaleX()).append(' ').append(row.isSelected()).append("; ");
        }
        return b.toString();
    }

    /** The country filter's whole label in Search & browse. */
    private static String countryFilter(MainActivity a) {
        return ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).getContentDescription().toString();
    }

    /** How far Stats is scrolled, and the row highlighted (none when the page itself is). */
    private static String statsPlace(MainActivity a) {
        View f = a.getCurrentFocus(), scroll = (View) Reach.field(a, "statsScroll");
        return scroll.getScrollY() + " " + (f == scroll ? "" : name((ViewGroup) f));
    }

    /** A Stats row's name, without its icon. */
    private static String name(ViewGroup row) {
        return texts(row).split("\n")[0].replaceAll("[^\\p{L}\\p{N} ]", "").trim();
    }

    /** How a highlighted row of Stats reaches into the edges where rows fade out, or "". There are none at the page's ends. */
    private static String fadedHighlight(MainActivity a) {
        View f = a.getCurrentFocus(), scroll = (View) Reach.field(a, "statsScroll");
        if (f == scroll) return "";
        int fade = scroll.getVerticalFadingEdgeLength(), from = scroll.getScrollY(), to = from + scroll.getHeight();
        assertTrue("no fade to keep clear of", fade > 0);
        if (scroll.canScrollVertically(-1) && f.getTop() < from + fade) return "its top, " + f.getTop() + ", fades from " + (from + fade);
        if (scroll.canScrollVertically(1) && f.getBottom() > to - fade) return "its bottom, " + f.getBottom() + ", fades from " + (to - fade);
        return "";
    }

    /** Stats of their own, apart from the real ones, for openStats to fill. */
    private static android.content.SharedPreferences ownStats() {
        android.content.SharedPreferences own = InstrumentationRegistry.getInstrumentation().getTargetContext().getSharedPreferences("stats-keys-test", 0);
        own.edit().clear().commit();
        return own;
    }

    private static void dropOwnStats(android.content.SharedPreferences own) {
        own.edit().clear().commit();
        new java.io.File(InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationInfo().dataDir, "shared_prefs/stats-keys-test.xml").delete();
    }

    /** Stats, from the menu, with an hour watched of four real channels. */
    private static void openStats(ActivityScenario<MainActivity> scenario, android.content.SharedPreferences own) {
        openMenu(scenario);
        scenario.onActivity(a -> {
            Stats stats = new Stats(own);
            List<Channel> us = Reach.channels(a, c -> "US".equals(c.country), 4);
            for (Channel c : us) stats.add(c, null, null, 3_600_000L);
            if (!us.isEmpty()) {
                stats.tried(us.get(0));
                stats.failed(us.get(0));
            }
            Reach.set(a, "stats", stats);
        });
        choose(scenario, Group.STATS);
        assertTrue("Stats never opened", inStats(scenario));
    }

    /** OK on an entry of the open menu. */
    private static void choose(ActivityScenario<MainActivity> scenario, int type) {
        scenario.onActivity(a -> Reach.leftMenu(a).setSelection(entry(a, type)));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
    }

    /** Where the menu has its entry of this kind. */
    private static int entry(MainActivity a, int type) {
        List<?> groups = (List<?>) Reach.field(a, "groups");
        for (int i = 0; i < groups.size(); i++) if (((Group) groups.get(i)).type == type) return i;
        throw new AssertionError("the menu has no entry of kind " + type);
    }

    private static boolean showing(ActivityScenario<MainActivity> scenario, String page) {
        return Reach.read(scenario, a -> ((View) Reach.field(a, page)).isShown());
    }

    private static boolean inStats(ActivityScenario<MainActivity> scenario) {
        return in(scenario, "statsOverlay");
    }

    /** Whether this page is up and has the highlight. */
    private static boolean in(ActivityScenario<MainActivity> scenario, String page) {
        return Reach.waitFor(scenario, a -> ((View) Reach.field(a, page)).isShown() && ((View) Reach.field(a, page)).hasFocus(), 5_000);
    }

    /** What is wrong with a page that should have the folded menu beside it, and nothing drawn under it; or "". */
    private static String besideTheMenu(MainActivity a, String name) {
        View menu = (View) Reach.field(a, "leftPane"), page = (View) Reach.field(a, name);
        int[] at = new int[2], beside = new int[2];
        menu.getLocationOnScreen(at);
        page.getLocationOnScreen(beside);
        return (menu.isShown() ? "" : "no menu; ") + ((boolean) Reach.field(a, "leftCollapsed") ? "" : "not folded; ")
                + (at[0] + menu.getWidth() == beside[0] ? "" : "the menu ends at " + (at[0] + menu.getWidth()) + ", the page starts at " + beside[0] + "; ")
                + (((View) Reach.field(a, "browse")).isShown() ? "the list under it is drawn; " : "");
    }

    /** Whether this line of keys starts where the open menu ends, or further right: none of it is under the menu. */
    private static boolean clearOfTheMenu(MainActivity a, String keys) {
        TextView said = (TextView) Reach.field(a, keys);
        View menu = (View) Reach.field(a, "leftPane");
        int[] at = new int[2], pane = new int[2];
        said.getLocationOnScreen(at);
        menu.getLocationOnScreen(pane);
        return said.isShown() && menu.getWidth() > 0 && !menu.isLayoutRequested() && at[0] + said.getPaddingLeft() >= pane[0] + menu.getWidth();
    }

    /** The section of Settings with the highlight, or -1 when it is elsewhere. */
    private static int section(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((List<?>) Reach.field(a, "settingsNavItems")).indexOf(a.getCurrentFocus()));
    }

    /** The menu entry marked as the one on screen. */
    private static int lit(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((Group) ((List<?>) Reach.field(a, "groups")).get(Reach.leftMenu(a).getCheckedItemPosition())).type);
    }

    /** Settings' keys, in the list of sections and in a section, where ◀ does something else. */
    @Test
    public void settingsNamesTheKeysOfItsSideWithTheHighlight() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            assertTrue("the sections' keys: " + keys(scenario, "settingsKeys"),
                    Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK Open ◀ or BACK Show the menu")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("a section's keys: " + keys(scenario, "settingsKeys"),
                    Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK Select ◀ or BACK Go back")));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should go back to the sections", Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK Open ◀ or BACK Show the menu")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK in a section should go back to the sections, with Settings still open",
                    Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK Open ◀ or BACK Show the menu")) && section(scenario) == 0);
        }
    }

    /**
     * Owner (2026-12-18): Settings has the left menu beside it, as Search &amp; browse and Stats do: folded to its icons
     * with Settings' own lit, opened over it by ◀ and BACK from the sections, and BACK leaves WorldTV only after that.
     */
    @Test
    public void settingsHasTheMenuBesideItAsTheListsDo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "settingsOverlay")));
            assertEquals("the icon lit", Group.SETTINGS, lit(scenario));
            assertEquals("the keys", "OK Open ◀ or BACK Show the menu", keys(scenario, "settingsKeys"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("▼ ▼ in the sections", 2, section(scenario));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            assertTrue("over Settings", showing(scenario, "settingsOverlay"));
            assertEquals("the highlight in it", Group.SETTINGS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertEquals("the menu's keys", "OK Open Hold ▲ Navigate to the TV / Radio switch ▶ or BACK Close the menu", keys(scenario, "settingsKeys"));
            assertTrue("the keys aren't under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "settingsKeys"), 3_000));
            // The menu starts at the screen's edge and the sections beside its icons: the end of each section's row would show.
            assertFalse("the sections under the open menu are drawn", showing(scenario, "settingsSide"));
            android.graphics.Rect rows = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "settingsScroll")));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", in(scenario, "settingsOverlay"));
            assertEquals("where the highlight was", 2, section(scenario));
            assertTrue("the sections are back", showing(scenario, "settingsSide"));
            assertEquals("the settings never moved", rows, Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "settingsScroll"))));
            assertEquals("the keys", "OK Open ◀ Show the menu BACK Exit", keys(scenario, "settingsKeys"));

            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back into Settings", in(scenario, "settingsOverlay"));
            assertEquals("where the highlight was", 2, section(scenario));
            assertEquals("the keys, come from the menu", "OK Open ◀ or BACK Show the menu", keys(scenario, "settingsKeys"));

            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK in a section goes to the sections, not to the menu", 2, section(scenario));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", in(scenario, "settingsOverlay"));
            // Going back some other way than the key (by voice, say) from a section is to its sections too, not out.
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            scenario.onActivity(MainActivity::onBackPressed);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("going back from a section", 2, section(scenario));
            assertEquals("WorldTV was left from a section", Lifecycle.State.RESUMED, scenario.getState());
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        }
    }

    /**
     * Settings opened again after a change of language, while WorldTV starts and its list loads: the menu is folded
     * beside it, as when it is opened by hand, the keys are those of a page come to from the menu, and it stays so
     * once the list is there. (The highlight is put there before the screen is up, and the menu folds when it is.)
     */
    @Test
    public void settingsOpenedAgainAfterAChangeOfLanguageHasTheMenuFolded() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            Reach.prefs("worldtv").edit().putBoolean("reopenSettings", true).commit(); // as a change of language leaves it
            scenario.recreate();
            assertTrue("Settings never opened again", in(scenario, "settingsOverlay"));
            assertEquals("the highlight in the sections", 0, section(scenario));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "settingsOverlay")));
            assertTrue("the sections are under the menu", showing(scenario, "settingsSide"));
            assertEquals("the keys", "OK Open ◀ or BACK Show the menu", keys(scenario, "settingsKeys"));
            assertTrue("the channel list never came", Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading")
                    && Reach.call(Reach.field(a, "tv"), "data") != null && Reach.leftMenu(a).getCheckedItemPosition() >= 0, 60_000));
            assertEquals("the icon lit, with the list there", Group.SETTINGS, lit(scenario));
            assertEquals("the highlight, with the list there", 0, section(scenario));
            assertEquals("the menu's icons beside it, with the list there", "", Reach.read(scenario, a -> besideTheMenu(a, "settingsOverlay")));
        } finally {
            Reach.prefs("worldtv").edit().remove("reopenSettings").commit();
        }
    }

    /**
     * The left menu is there while going through the groups (owner, 2026-12-19): a long list of them is beside its
     * icons, and ◀ opens the menu from it, long or short. BACK then closes the menu, back on what opened the list.
     */
    @Test
    public void theListOfGroupsHasTheMenuBesideIt() {
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups"), shown = Reach.keep(Reach.prefs("worldtv_state"), "group");
        try {
            for (int n : new int[]{12, 3}) {
                StringBuilder json = new StringBuilder();
                for (int i = 1; i <= n; i++) json.append(i > 1 ? "," : "").append("{\"name\":\"Group ").append(i).append("\",\"radio\":false,\"channels\":[]}");
                Reach.prefs("worldtv").edit().putString("groups", "[" + json + "]").commit();
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    openMenu(scenario);
                    choose(scenario, Group.GROUPS);
                    assertTrue("the groups never opened", Reach.waitFor(scenario, a -> chipWithFocus(a, "browseCountryRow", "group")));
                    Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                    assertTrue("the list of " + n + " groups never opened", in(scenario, "listPickerOverlay"));
                    assertEquals(n + 1, (int) Reach.read(scenario, a -> ((ListView) Reach.field(a, "listPickerList")).getCount())); // and New group
                    if (n == 12) assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "listPickerOverlay")));
                    assertEquals("the keys", "◀ Show the menu OK Select BACK Cancel", keys(scenario, "listPickerHint"));
                    Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                    assertTrue("◀ should open the menu", on(scenario, "leftList"));
                    assertFalse("the list is still open", showing(scenario, "listPickerOverlay"));
                    assertFalse("the menu is folded", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
                    Reach.press(KeyEvent.KEYCODE_BACK);
                    assertTrue("BACK should go back to the group", Reach.waitFor(scenario, a -> chipWithFocus(a, "browseCountryRow", "group"), 5_000));
                    // A list of something else has the whole screen again, and ◀ there jumps by letter.
                    scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
                    scenario.onActivity(a -> {
                        android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, "browseCountryRow");
                        row.getChildAt(0).requestFocus();
                        row.getChildAt(0).performClick();
                    });
                    assertTrue("the countries never opened", in(scenario, "listPickerOverlay"));
                    assertEquals("the countries' list has the whole width", 0, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "listPickerOverlay")).getLeft()));
                    Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                    assertTrue("◀ closed the list of countries", in(scenario, "listPickerOverlay"));
                    Reach.press(KeyEvent.KEYCODE_BACK);
                }
            }
        } finally {
            groups.run();
            shown.run();
        }
    }

    /** Whether the highlight is on the chip with this tag. */
    private static boolean chipWithFocus(MainActivity a, String row, String tag) {
        View f = a.getCurrentFocus();
        return f != null && f.getParent() == Reach.field(a, row) && tag.equals(f.getTag());
    }

    /**
     * Opening the menu from the sections takes the highlight straight to the menu: never by way of the section's first
     * setting, which scrolled the settings back to their top beside the opening menu (review, 2026-12-18).
     */
    @Test
    public void openingTheMenuFromTheSectionsLeavesTheSettingsWhereTheyAre() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            int playback = 2; // the longest section
            for (int i = 0; i < playback; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            for (int i = 0; i < 8; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("◀ goes back to the sections", playback, section(scenario));
            int scrolled = Reach.read(scenario, a -> ((View) Reach.field(a, "settingsScroll")).getScrollY());
            assertTrue("the section isn't long enough to scroll: " + scrolled, scrolled > 0);
            List<String> strayed = new ArrayList<>();
            android.view.ViewTreeObserver.OnGlobalFocusChangeListener watch = (was, now) -> {
                for (View v = now; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
                    if (v.getId() == android.R.id.content) break;
                    if (v instanceof android.widget.ScrollView) strayed.add(String.valueOf(now));
                }
            };
            scenario.onActivity(a -> a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener(watch));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            scenario.onActivity(a -> a.getWindow().getDecorView().getViewTreeObserver().removeOnGlobalFocusChangeListener(watch));
            assertEquals("the highlight went by way of the settings", "[]", strayed.toString());
            assertEquals("the settings scrolled", scrolled, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "settingsScroll")).getScrollY()));
        }
    }

    /**
     * While the channel list loads with Settings open (as after a change of language), the menu over it still leads
     * somewhere: Settings' own entry back into it, and any other closes it and opens once the list is there
     * (review, 2026-12-18: OK did nothing, and the choice was dropped).
     */
    @Test
    public void theMenuOverSettingsLeadsElsewhereWhileTheListLoads() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            scenario.onActivity(a -> {
                Reach.set(Reach.field(a, "tv"), "data", null);
                Reach.call(a, "startTvLoad", false);
                assertTrue((Boolean) Reach.field(a, "tvLoadingShown"));
                assertEquals("Settings' entry isn't lit while the list loads", entry(a, Group.SETTINGS), Reach.leftMenu(a).getCheckedItemPosition());
                assertEquals("the highlight left the sections", 0, ((List<?>) Reach.field(a, "settingsNavItems")).indexOf(a.getCurrentFocus()));

                Reach.call(a, "backToMenu");
                assertTrue("the menu never opened", Reach.leftMenu(a).hasFocus());
                Reach.leftMenu(a).performItemClick(null, entry(a, Group.SETTINGS), entry(a, Group.SETTINGS));
                assertTrue("Settings closed", (Boolean) Reach.call(a, "settingsShowing"));
                assertEquals("OK on Settings should go back into it", 0, ((List<?>) Reach.field(a, "settingsNavItems")).indexOf(a.getCurrentFocus()));

                Reach.call(a, "backToMenu");
                Reach.leftMenu(a).performItemClick(null, entry(a, Group.RECENT), entry(a, Group.RECENT));
                assertFalse("Settings stayed open over the choice", (Boolean) Reach.call(a, "settingsShowing"));
                assertEquals("recent", Reach.field(a, "chosenWhileLoading"));
                assertEquals("the entry chosen isn't lit", entry(a, Group.RECENT), Reach.leftMenu(a).getCheckedItemPosition());
            });
            assertTrue("the channel list never came", Reach.waitFor(scenario, a -> !(Boolean) Reach.field(a, "tvLoading") && Reach.call(Reach.field(a, "tv"), "data") != null, 60_000));
            assertEquals("what was chosen while it loaded isn't what opened", Group.RECENT,
                    (int) Reach.read(scenario, a -> ((Group) Reach.field(a, "currentGroup")).type));
        }
    }

    /**
     * Owner (2026-12-18): the Guide has the left menu beside it, as the lists do: folded to its icons with the Guide's
     * lit, opened over it by BACK, or by ◀ on the program on now (◀ goes to earlier programs before that). The preview
     * stays where it is on the browse screen, and the Guide's rows, filled again, never take the highlight from the menu.
     */
    @Test
    public void theGuideHasTheMenuBesideIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            android.graphics.Rect preview = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "previewSlot")));
            choose(scenario, Group.GUIDE);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2
                    && ((View) Reach.field(a, "guideList")).hasFocus(), 30_000));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "guidePage")));
            assertEquals("the icon lit", Group.GUIDE, lit(scenario));
            assertEquals("the preview moved", preview, Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "guideSlot"))));
            assertTrue("the keys: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").contains("◀ or BACK Show the menu"));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertTrue("over the Guide", showing(scenario, "guidePage"));
            assertEquals("the highlight in it", Group.GUIDE, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertEquals("the menu's keys", "OK Open Hold ▲ Navigate to the TV / Radio switch ▶ or BACK Close the menu", keys(scenario, "guideKeys"));
            assertTrue("the keys aren't under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "guideKeys"), 3_000));
            scenario.onActivity(a -> Reach.call(a, "fillGuide")); // the programs or the clock move on meanwhile
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue("the Guide took the highlight from the menu", on(scenario, "leftList"));
            // BACK before the rows first arrive: when they do, they don't take the highlight from the menu either.
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", on(scenario, "guideList"));
            scenario.onActivity(a -> Reach.set(a, "guideToList", true)); // as just opened, its rows still on the way
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT); // BACK would leave WorldTV now, the menu having been closed with it
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            scenario.onActivity(a -> Reach.call(a, "fillGuide"));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue("the Guide's first rows took the highlight from the menu", on(scenario, "leftList"));

            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should close the menu", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", on(scenario, "guideList"));
            assertTrue("the keys: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").contains("◀ Show the menu BACK Exit"));
            assertEquals("the keys still start where the open menu ended", 0, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getPaddingLeft()));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ from a later program should go back to the one on now, not to the menu", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ on the program on now should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back into the Guide", on(scenario, "guideList"));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        }
    }

    /**
     * Owner (2026-12-18): the globe has the left menu beside it too, but its arrows stay the globe's: only BACK opens the
     * menu. The card with the keys moves beside the open menu, which would cover it, and back when the menu folds.
     */
    @Test
    public void theGlobeHasTheMenuBesideItAndOnlyBackOpensIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "globeOverlay")));
            assertEquals("the icon lit", Group.GLOBE, lit(scenario));
            assertTrue("the keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").replace('\n', ' ').endsWith("OK Open Hold OK Zoom in BACK Show the menu"));
            Reach.waitFor(scenario, a -> !(boolean) Reach.call(Reach.field(a, "globe"), "turning"), 3_000);
            for (int key : new int[]{KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT}) {
                Reach.press(key);
                assertTrue("an arrow left the globe", Reach.read(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus()));
            }
            Reach.waitFor(scenario, a -> !(boolean) Reach.call(Reach.field(a, "globe"), "turning"), 3_000);
            android.graphics.Rect aimed = aim(scenario);

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertTrue("over the globe", showing(scenario, "globeOverlay"));
            assertEquals("the menu's keys", "OK Open Hold ▲ Navigate to the TV / Radio switch ▶ or BACK Close the menu", keys(scenario, "globeKeys").replace('\n', ' '));
            assertTrue("the card is under the open menu", Reach.waitFor(scenario, a -> {
                View card = (View) Reach.field(a, "globeCard"), menu = (View) Reach.field(a, "leftPane");
                int[] at = new int[2], pane = new int[2];
                card.getLocationOnScreen(at);
                menu.getLocationOnScreen(pane);
                return menu.getWidth() > 200 * a.getResources().getDisplayMetrics().density && !menu.isLayoutRequested() && at[0] >= pane[0] + menu.getWidth();
            }, 3_000));
            // The globe stays still meanwhile (owner, 2026-12-18: turning and zooming it away and back each time was clunky).
            assertEquals("the globe should stay where it was aimed", aimed, aim(scenario));
            assertFalse("nor start turning", Reach.read(scenario, a -> (boolean) Reach.call(Reach.field(a, "globe"), "turning")));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 5_000));
            assertEquals("the card is back in its place", 0f, Reach.read(scenario, a -> ((View) Reach.field(a, "globeCard")).getTranslationX()), 0f);
            assertTrue("the keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").replace('\n', ' ').endsWith("OK Open Hold OK Zoom in BACK Exit"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        }
    }

    /**
     * Owner (2026-12-18): a pill on the globe's filters clears them all, as ✕ in Search & browse does: there whenever a
     * filter is chosen (a country too), it goes back to All countries, any category and any language.
     */
    @Test
    public void theGlobesClearPillClearsEveryFilter() {
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory");
        Runnable lang = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            assertNotNull("a country to start on", Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected()));
            assertNotNull("✕ should be there with a country chosen",
                    Reach.read(scenario, a -> ((View) Reach.field(a, "globeFilterRow")).findViewWithTag("clear")));
            scenario.onActivity(a -> Reach.call(a, "setBroadcastLanguage", "en"));
            scenario.onActivity(a -> ((View) Reach.field(a, "globeFilterRow")).findViewWithTag("clear").requestFocus());
            int[] told = {0}; // how often the card and its chips are drawn again
            scenario.onActivity(a -> {
                GlobeView globe = (GlobeView) Reach.field(a, "globe");
                GlobeView.Listener card = (GlobeView.Listener) Reach.field(globe, "listener");
                globe.setListener(c -> {
                    told[0]++;
                    card.onSelectionChanged(c);
                });
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("✕ should go back to All countries", Reach.waitFor(scenario, a ->
                    ((GlobeView) Reach.field(a, "globe")).selected() == null, 3_000));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("✕ draws the card and its chips once (it turned back to the old country first: twice)", 1, told[0]);
            scenario.onActivity(a -> {
                assertNull("Search & browse's country", Reach.field(a, "browseCountry"));
                assertNull("the category", Reach.field(a, "browseCategory"));
                assertEquals("the language", "any", Reach.prefs("worldtv").getString("set_broadcastLang", "any"));
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                assertNull("nothing left to clear", row.findViewWithTag("clear"));
                assertTrue("the highlight goes to the first filter", row.getChildAt(0).hasFocus());
            });
            assertTrue("the card: " + keys(scenario, "globeName"), keys(scenario, "globeName").contains("All countries"));
        } finally {
            state.run();
            lang.run();
        }
    }

    /** ✕ in Search & browse clears every filter, TV and Radio alike: all countries, any category or genre, any language. */
    @Test
    public void searchAndBrowsesClearPillClearsEveryFilter() {
        // ✕ in Radio clears the genres kept for France and for every country too: the owner's are put back after.
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "radioCountry", "genre.FR", "genre.*");
        Runnable lang = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (boolean radio : new boolean[]{false, true}) {
                scenario.onActivity(a -> {
                    Reach.call(a, "closePage"); // WorldTV starts where the last one left it: maybe a page over Search & browse
                    Reach.call(a, "switchMode", radio);
                    Reach.prefs("worldtv").edit().putString("set_broadcastLang", "fr").commit();
                    if (radio) {
                        Reach.call(Reach.field(a, "radioBrowse"), "country", "FR");
                        Reach.call(a, "openBrowse", false);
                    } else {
                        Reach.call(a, "chooseBrowseCountry", "FR", false);
                    }
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                // TV's chips are in their own row, Radio's in the icon row beside 🔍: ✕ is looked for on the whole screen.
                boolean shown = Reach.waitFor(scenario, a -> ((View) Reach.field(a, "browse")).findViewWithTag("clear") != null, 30_000);
                assertTrue((radio ? "Radio" : "TV") + ": ✕ never showed: " + Reach.read(scenario, a -> {
                    ViewGroup row = (ViewGroup) Reach.call(a, "filterRow", false);
                    StringBuilder tags = new StringBuilder(row.isShown() + " " + Reach.field(a, "browseCountry") + ":");
                    for (int i = 0; i < row.getChildCount(); i++) tags.append(' ').append(row.getChildAt(i).getTag());
                    return tags.toString();
                }), shown);
                scenario.onActivity(a -> ((View) Reach.field(a, "browse")).findViewWithTag("clear").performClick());
                scenario.onActivity(a -> {
                    Object country = radio ? Reach.call(Reach.field(a, "radioBrowse"), "country") : Reach.field(a, "browseCountry");
                    assertNull((radio ? "radio" : "TV") + ": the country", country);
                    assertEquals("the language", "any", Reach.prefs("worldtv").getString("set_broadcastLang", "any"));
                });
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        } finally {
            state.run();
            lang.run();
        }
    }

    /**
     * Owner (2026-12-18, seen on the Google TV): after a country is chosen in the globe's country filter, ◀ ▶ move along
     * the filters; they never hop the globe to another country.
     */
    @Test
    public void afterChoosingACountryTheArrowsStayOnTheFilters() {
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "radioCountry");
        try {
            for (boolean radio : new boolean[]{false, true}) arrowsStayOnTheFilters(radio);
        } finally {
            state.run();
        }
    }

    private void arrowsStayOnTheFilters(boolean radio) {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", radio);
                Reach.call(a, "openBrowse", false); // Search & browse under the globe: it is searched again
            });
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            Reach.hold(KeyEvent.KEYCODE_DPAD_UP); // Hold ▲: the filters
            assertTrue("Hold ▲ should reach the filters", Reach.waitFor(scenario, a ->
                    ((ViewGroup) Reach.field(a, "globeFilterRow")).hasFocus(), 3_000));
            // From All countries first (every chip is drawn again when a country is chosen then), then from a country.
            scenario.onActivity(a -> Reach.call(a, "chooseGlobeCountry", "*"));
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).requestFocus());
            String mode = radio ? "Radio: " : "TV: ";
            for (int round = 0; round < 2; round++) {
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue(mode + "the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")
                        && ((ListView) Reach.field(a, "listPickerList")).getChildCount() > 0));
                for (int i = 0; i < 3 + round; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue(mode + "the countries never closed", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing"), 3_000));
                SystemClock.sleep(3_000); // whatever the choice started behind the globe (Search & browse searched again) is done
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                String chosen = Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code);
                assertTrue(mode + "after the choice the highlight should be on the country filter, not " + Reach.read(scenario, a ->
                        String.valueOf(a.getCurrentFocus())), Reach.read(scenario, a ->
                        ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).hasFocus()));
                Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
                assertEquals(mode + "▶ shouldn't change the country", chosen, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
                assertTrue(mode + "▶ should go to the next filter", Reach.read(scenario, a ->
                        ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(1).hasFocus()));
                Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                assertEquals(mode + "◀ shouldn't change the country", chosen, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
                assertTrue(mode + "◀ should come back to the country filter", Reach.read(scenario, a ->
                        ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).hasFocus()));
            }
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue(mode + "▼ should go back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** Owner (2026-12-18): ▶ on the globe's last filter (✕) and ▲ on any go back to the globe, as ▼ does; a held ▶ stops there. */
    @Test
    public void rightFromTheGlobesLastFilterGoesBackToTheGlobe() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            String country = Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code);
            scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters"));
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).requestFocus());
            // Held longer than the row is (Recently added is there only while something is new): it stops at its end.
            int pills = Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildCount());
            Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT, pills + 2);
            assertTrue("a held ▶ should stop on the last pill (Time zones)", Reach.read(scenario, a -> {
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                return row.getChildAt(row.getChildCount() - 1).hasFocus();
            }));
            assertEquals((Reach.prefs("worldtv_state").contains("globeZones") ? "OK Hide time zones" : "OK Show time zones") + " ◀ Navigate filters ▲ ▼ ▶ Navigate to the globe", keys(scenario, "globeKeys").replace('\n', ' '));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ on the last pill should go back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            assertEquals("the country stays", country, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
            // ▲ on a filter goes back to the globe too; holding ▲ on the globe to come up to the filters stays there.
            Reach.hold(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("Hold ▲ should reach the filters and stay", Reach.waitFor(scenario, a ->
                    ((ViewGroup) Reach.field(a, "globeFilterRow")).hasFocus(), 3_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT); // a filter in the middle
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ on a filter should go back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            assertEquals("▲ shouldn't change the country", country, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
        }
    }

    /**
     * Owner (2026-12-18): with a country and a language set, ✕ is seen at the end of the globe's filters even while the
     * country chip shows a long name: the name is cut short, not ✕ pushed past the card's edge.
     */
    @Test
    @SuppressWarnings("unchecked")
    public void theGlobesClearPillIsSeenWithALongCountryName() {
        Runnable state = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory");
        Runnable lang = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            scenario.onActivity(a -> Reach.call(a, "setBroadcastLanguage", "en"));
            String longest = Reach.read(scenario, a -> {
                String best = null;
                for (java.util.Map.Entry<String, Group> e : ((java.util.Map<String, Group>) Reach.field(a, "globeLit")).entrySet()) {
                    if (best == null || e.getValue().label.length() > ((java.util.Map<String, Group>) Reach.field(a, "globeLit")).get(best).label.length()) best = e.getKey();
                }
                return best;
            });
            scenario.onActivity(a -> {
                Reach.call(a, "chooseGlobeCountry", longest);
                ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).requestFocus(); // shows its name
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                TextView name = (TextView) row.getChildAt(0);
                View clear = row.findViewWithTag("clear");
                assertNotNull("✕ with a country and a language set", clear);
                assertTrue("the country chip should show its name: " + name.getText(), name.getText().length() > 4);
                int room = row.getWidth() - row.getPaddingRight();
                assertTrue("✕ should end inside the card: " + clear.getRight() + " > " + room, clear.getRight() <= room);
                clear.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                int whole = clear.getMeasuredWidth();
                row.requestLayout();
                assertTrue("✕ should be whole: " + clear.getWidth() + " of " + whole, clear.getWidth() >= whole);
                row.getChildAt(1).requestFocus(); // the category: "All categories", as wide
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                View clear = row.findViewWithTag("clear");
                assertTrue("the category chip should show its name", ((TextView) row.getChildAt(1)).getText().toString().contains("All categories"));
                int room = row.getWidth() - row.getPaddingRight();
                assertTrue("with All categories named, ✕ should end inside the card: " + clear.getRight() + " > " + room, clear.getRight() <= room);
            });
        } finally {
            state.run();
            lang.run();
        }
    }

    /** Owner (2026-12-18): ◀ on the globe's country filter, the first, opens the left menu; on the others it moves along. */
    @Test
    public void leftFromTheGlobesCountryFilterOpensTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters"));
            firstFilterLeadsToTheMenu(scenario, Group.GLOBE, "globeShowing", "globeFilterRow", false);
        }
    }

    /** Owner (2026-12-19): the same in the Guide, also while its filters leave no rows to go back to. */
    @Test
    public void leftFromTheGuidesSearchOpensTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GUIDE);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2
                    && ((View) Reach.field(a, "guideList")).hasFocus(), 30_000));
            firstFilterLeadsToTheMenu(scenario, Group.GUIDE, "guideShowing", "guideFilters", true);
            assertTrue("the keys: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").startsWith("OK Search ▶ Navigate to filters ▼ Navigate to results ◀ Show the menu"));
            // From the rows the menu still goes back to the rows.
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the rows", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back to the rows", on(scenario, "guideList"));
            // No rows: a country there is none from.
            scenario.onActivity(a -> {
                Reach.set(a, "guideCountry", "none");
                Reach.call(a, "listGuide");
                assertTrue("rows from no country", Reach.guideChannels(a).isEmpty());
            });
            firstFilterLeadsToTheMenu(scenario, Group.GUIDE, "guideShowing", "guideFilters", true);
        }
    }

    /**
     * ◀ on a page's second filter goes to the first, then to the search before it (the Guide's), and there opens the
     * menu; closed, the menu goes back to where it was opened from.
     */
    private static void firstFilterLeadsToTheMenu(ActivityScenario<MainActivity> scenario, int page, String showing, String row, boolean search) {
        java.util.function.Predicate<MainActivity> country = a -> ((ViewGroup) Reach.field(a, row)).getChildAt(0).hasFocus(),
                first = search ? a -> ((View) Reach.field(Reach.field(a, "guidePill"), "box")).hasFocus() : country;
        scenario.onActivity(a -> ((ViewGroup) Reach.field(a, row)).getChildAt(1).requestFocus()); // the category
        Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue("◀ on the category should go to the country", Reach.read(scenario, country::test));
        if (search) {
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ on the country should go to the search", Reach.read(scenario, first::test));
        }
        Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue("◀ on the first should open the menu", on(scenario, "leftList"));
        assertTrue("the page stays", Reach.read(scenario, a -> (boolean) Reach.call(a, showing)));
        assertEquals("its icon is lit", page, lit(scenario));
        // Closed again, BACK or ▶, the menu goes back to the one it was opened from.
        for (int key : new int[]{KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_RIGHT}) {
            Reach.press(key);
            assertTrue("closing the menu should go back to the first", Reach.waitFor(scenario, first::test, 3_000));
            if (key == KeyEvent.KEYCODE_BACK) {
                Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                assertTrue("◀ should open the menu again", on(scenario, "leftList"));
            }
        }
    }

    /**
     * The list OK opens on the globe is a page of its own: BACK goes to the menu there, even after the menu was
     * opened and closed over the globe (found in a run through the remote's keys, 2026-12-18: BACK left WorldTV).
     */
    @Test
    public void backInAListOpenedFromTheGlobeOpensTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK on the globe should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu, back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 5_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on the globe never opened the list", on(scenario, "channelList"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("◀ or BACK Show the menu"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK must not leave WorldTV", Lifecycle.State.RESUMED, scenario.getState());
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
        }
    }

    /**
     * Owner (2026-12-18): the globe's country filter starts with All countries, as everywhere else. Chosen, the globe
     * zooms out to the whole earth with no country picked, Search & browse's country is All countries too, an arrow
     * picks a country again, and OK opens Search & browse with every country.
     */
    @Test
    public void theGlobesCountryFilterHasAllCountries() {
        android.content.SharedPreferences state = Reach.prefs("worldtv_state");
        Runnable putBack = Reach.keep(state, "browseCountry", "browseCategory");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            for (int round = 0; round < 2; round++) {
                scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters"));
                scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).requestFocus()); // the country
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue("the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")
                        && ((ListView) Reach.field(a, "listPickerList")).getChildCount() > 0));
                scenario.onActivity(a -> ((ListView) Reach.field(a, "listPickerList")).setSelection(0));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                String first = Reach.read(scenario, a -> {
                    View row = ((ListView) Reach.field(a, "listPickerList")).getChildAt(0);
                    return row instanceof TextView ? ((TextView) row).getText().toString() : texts((ViewGroup) row);
                });
                assertTrue("the first choice: " + first, first.contains("All countries"));
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue("no country should be picked", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing")
                        && ((GlobeView) Reach.field(a, "globe")).selected() == null, 3_000));
                assertTrue("the card: " + keys(scenario, "globeName"), keys(scenario, "globeName").contains("All countries"));
                assertTrue("the country chip: " + Reach.read(scenario, a -> texts((ViewGroup) Reach.field(a, "globeFilterRow"))),
                        Reach.read(scenario, a -> texts((ViewGroup) Reach.field(a, "globeFilterRow"))).contains("All countries"));
                assertNull("Search & browse's country", Reach.read(scenario, a -> Reach.field(a, "browseCountry")));
                assertTrue("the globe should zoom out to the whole earth", Reach.waitFor(scenario, a -> {
                    GlobeView g = (GlobeView) Reach.field(a, "globe");
                    return !(boolean) Reach.call(g, "turning") && (double) Reach.field(g, "zoom") <= 1.0;
                }, 3_000));
                if (round == 1) break;
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN); // back to the globe
                Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
                assertNotNull("an arrow should pick a country again", Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected()));
            }
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("back on the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            String total = keys(scenario, "globeMeta").replaceAll("[^0-9]", "");
            assertFalse("the card's count: " + keys(scenario, "globeMeta"), total.isEmpty());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should open Search & browse with every country", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing")
                    && ((View) Reach.field(a, "browse")).isShown() && Reach.field(a, "browseCountry") == null, 5_000));
            assertTrue("All countries' count should be Search & browse's: " + total + " vs " + keys(scenario, "middleCount"),
                    Reach.waitFor(scenario, a -> total.equals(((TextView) Reach.field(a, "middleCount")).getText().toString().replaceAll("[^0-9]", "")), 5_000));
            // Search & browse shows every country: the globe opens again on All countries, not on a country.
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened again", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            assertNull("the globe should open on All countries", Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected()));
            assertTrue("the card: " + keys(scenario, "globeName"), keys(scenario, "globeName").contains("All countries"));
        } finally {
            putBack.run();
        }
    }

    /**
     * Owner (2026-12-18): Refresh channel list chosen in the menu over the Guide, the globe or Stats updates the list
     * where it is: the page stays showing (not Search & browse in its place) with its own icon lit, before and after
     * the new list has come.
     */
    @Test
    public void refreshFromTheMenuLeavesThePageShowing() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            for (int page : new int[]{Group.GUIDE, Group.GLOBE, Group.STATS}) {
                choose(scenario, page);
                assertTrue("never opened: " + page, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "pageShowing")
                        && !(boolean) Reach.call(a, "menuHasFocus"), 30_000));
                scenario.onActivity(a -> Reach.call(a, "backToMenu"));
                choose(scenario, Group.REFRESH);
                assertEquals("the page's icon stays lit: " + page, page, lit(scenario));
                assertTrue("the page should stay showing while the list updates: " + page,
                        Reach.read(scenario, a -> (boolean) Reach.call(a, "pageShowing")));
                assertTrue("the list never finished updating", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading"), 60_000));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue("the page should stay showing once the list has come: " + page, Reach.read(scenario, a -> (boolean) Reach.call(a,
                        page == Group.GUIDE ? "guideShowing" : page == Group.GLOBE ? "globeShowing" : "statsShowing")));
                assertFalse("Search & browse shouldn't be shown in its place", showing(scenario, "browse"));
                assertEquals("its icon still lit: " + page, page, lit(scenario));
            }
        }
    }

    /**
     * Owner (2026-12-18): the globe turns from one country to the next even on a TV whose animations are off in the
     * system settings (the TiVo's are), instead of jumping there: the turn is drawn over several frames.
     */
    @Test
    public void theGlobeTurnsWithTheTvsAnimationsOff() {
        android.app.UiAutomation ui = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        String was = shell(ui, "settings get global animator_duration_scale").trim();
        shell(ui, "settings put global animator_duration_scale 0");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            Reach.waitFor(scenario, a -> !(boolean) Reach.call(Reach.field(a, "globe"), "turning"), 3_000);
            // Where the globe is turned each time a frame is drawn.
            java.util.Set<Double> seen = java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());
            scenario.onActivity(a -> {
                View globe = (View) Reach.field(a, "globe");
                globe.getViewTreeObserver().addOnDrawListener(() -> seen.add((double) Reach.field(globe, "viewLon")));
            });
            seen.clear();
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("the globe should get there", Reach.waitFor(scenario, a -> !(boolean) Reach.call(Reach.field(a, "globe"), "turning"), 3_000));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue("the globe should pass through several places on its way, not jump: " + seen, seen.size() >= 4);
        } finally {
            shell(ui, "settings put global animator_duration_scale " + (was.isEmpty() || was.equals("null") ? "1" : was));
        }
    }

    private static String shell(android.app.UiAutomation ui, String command) {
        try (java.io.InputStream in = new android.os.ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command))) {
            return new String(Util.readAll(in, 64 * 1024), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * The map loads (a moment on a slow TV) once the Globe is highlighted in the menu, before OK is pressed on it,
     * so the globe opens straight away then. Loaded ahead like this it says nothing, and nothing else opens.
     */
    @Test
    public void theMapLoadsWhileTheGlobeIsHighlighted() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            assertFalse("the map is loaded only when asked for", Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).isLoaded(false)));
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(entry(a, Group.GLOBE) - 1));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertFalse("not for the entry above it", Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).isLoaded(false)));
            // Passing over it on the way down: nothing.
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            SystemClock.sleep(MainActivity.GLOBE_PRELOAD_REST_MS + 1_500);
            assertFalse("not while passing over the Globe", Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).isLoaded(false)
                    || (boolean) Reach.field(a, "globeLoading")));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP); // back to the Globe, where it rests
            assertTrue("the map should load while the Globe is highlighted", Reach.waitFor(scenario,
                    a -> ((GlobeView) Reach.field(a, "globe")).isLoaded(false) && !(boolean) Reach.field(a, "globeLoading"), 15_000));
            assertTrue("the highlight stays in the menu", Reach.read(scenario, a -> (boolean) Reach.call(a, "menuHasFocus")));
            assertFalse("the globe opens only on OK", Reach.read(scenario, a -> (boolean) Reach.call(a, "globeShowing")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK opens it at once", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 1_000));
        }
    }

    /**
     * On the globe's filters the keys are the filters' however a chip got the highlight: Hold ▲, ◀ ▶ along them, and back
     * from a drop-down after choosing (the chips are drawn again then). ▼ goes back to the globe and its keys.
     */
    @Test
    public void theGlobesFiltersShowTheirKeysAfterAChoice() {
        android.content.SharedPreferences state = Reach.prefs("worldtv_state");
        Runnable putBack = Reach.keep(state, "browseCountry", "browseCategory");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            Reach.waitFor(scenario, a -> !(boolean) Reach.call(Reach.field(a, "globe"), "turning"), 3_000);
            android.graphics.Rect aimed = aim(scenario);
            scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters")); // Hold ▲
            String filters = "OK Select ◀ ▶ Navigate filters ▲ ▼ Navigate to the globe";
            // On the country, the first, ◀ opens the menu (owner, 2026-12-18).
            assertEquals("OK Select ▶ Navigate filters ◀ Show the menu ▲ ▼ Navigate to the globe", keys(scenario, "globeKeys").replace('\n', ' '));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT); // the category
            assertEquals("after ▶", filters, keys(scenario, "globeKeys").replace('\n', ' '));
            // The card grew with the filter's name and other keys: the globe stays where it was, not turned again for it.
            assertEquals("the globe should stay where it was aimed", aimed, aim(scenario));
            // Nor for keys longer than any language's (Greek's are a fifth longer than English): the card wraps them.
            scenario.onActivity(a -> ((android.widget.TextView) Reach.field(a, "globeKeys")).setText(
                    "Κράτα ▲ · μετάβαση στον διακόπτη TV / Ραδιόφωνο, πολύ πολύ μεγαλύτερο κείμενο από κάθε γλώσσα"));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("long keys shouldn't move the globe", aimed, aim(scenario));
            assertTrue("the card stays within its room", Reach.read(scenario, a -> ((View) Reach.field(a, "globeCard")).getWidth()
                    <= Math.round(MainActivity.GLOBE_CARD_RESERVE_DP * a.getResources().getDisplayMetrics().density)));
            scenario.onActivity(a -> Reach.call(a, "showGlobeKeys", true));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the categories never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("a chip should have the highlight after the choice", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing")
                    && (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "globeFilterRow")), 5_000));
            assertEquals("after a choice", filters, keys(scenario, "globeKeys").replace('\n', ' '));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("after ◀, on the country", "OK Select ▶ Navigate filters ◀ Show the menu ▲ ▼ Navigate to the globe", keys(scenario, "globeKeys").replace('\n', ' '));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            assertTrue("the globe's keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").startsWith("◀ ▲ ▼ ▶ Next country"));
        } finally {
            putBack.run();
        }
    }

    /**
     * The Guide opened from the menu before there is anything to list (the channel list still loading): the menu folds
     * and the filters have the highlight meanwhile, not the menu left open over "Loading the guide…"; when the rows come,
     * the highlight goes to them.
     */
    @Test
    public void theGuideOpenedWhileItLoadsFoldsTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Object[] data = new Object[1];
            scenario.onActivity(a -> {
                Object tv = Reach.field(a, "tv");
                data[0] = Reach.field(tv, "data");
                Reach.set(tv, "data", null); // as before the channel list has arrived
            });
            try {
                choose(scenario, Group.GUIDE);
                assertTrue("the Guide never opened", showing(scenario, "guidePage"));
                assertTrue("the filters should have the highlight while it loads, not the menu", Reach.waitFor(scenario,
                        a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "guideFilters")), 3_000));
                assertTrue("the menu should fold", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "leftPane")).getWidth()
                        < 120 * a.getResources().getDisplayMetrics().density, 3_000));
            } finally {
                scenario.onActivity(a -> Reach.set(Reach.field(a, "tv"), "data", data[0]));
            }
            scenario.onActivity(a -> Reach.call(a, "fillGuide")); // the list has come
            assertTrue("the rows should have the highlight once they're there", Reach.waitFor(scenario,
                    a -> ((View) Reach.field(a, "guideList")).hasFocus(), 30_000));
            // Back from full screen (OK again on a row) after the menu was closed with BACK: BACK still leaves, as it did.
            scenario.onActivity(a -> {
                Reach.set(a, "listFromMenu", false);
                Reach.set(a, "guideReturn", true);
                Reach.call(a, "showGuide");
            });
            assertFalse("back from full screen, BACK should still leave WorldTV",
                    Reach.read(scenario, a -> (boolean) Reach.field(a, "listFromMenu")));
        }
    }

    /** A Guide with no rows (filters that match nothing): BACK opens the menu, closes it, then leaves WorldTV, as from a list. */
    @Test
    public void backInAGuideWithNoRowsLeadsToTheMenuThenOut() {
        android.content.SharedPreferences state = Reach.prefs("worldtv_state");
        Runnable putBack = Reach.keep(state, "guideCountry", "guideCategory");
        state.edit().putString("guideCountry", "AQ").commit(); // Antarctica: no channel has a guide there
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GUIDE);
            assertTrue("the filters should have the highlight in an empty Guide", Reach.waitFor(scenario,
                    a -> Reach.guideChannels(a).isEmpty() && (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "guideFilters")), 30_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", Reach.waitFor(scenario,
                    a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "guideFilters")), 3_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        } finally {
            putBack.run();
        }
    }

    /** From the menu open over one page, another takes its place; its own entry goes back into it; Stats' globe lights Stats. */
    @Test
    public void thePagesBesideTheMenuTakeEachOthersPlace() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GUIDE);
            assertTrue("the Guide never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guidePage")).hasFocus(), 30_000));
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2, 30_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT); // a later program: opened anew, the Guide would start from now
            assertTrue("▶ never moved to a later program", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") > System.currentTimeMillis()));
            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.GUIDE);
            assertTrue("OK on the Guide should go back into it", on(scenario, "guideList"));
            assertTrue("the Guide was made again", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") > System.currentTimeMillis()));

            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe should take the Guide's place", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            assertFalse("the Guide under it", Reach.read(scenario, a -> (boolean) Reach.call(a, "guideShowing")));
            assertEquals("the icon lit", Group.GLOBE, lit(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.STATS);
            assertTrue("Stats should take the globe's place", inStats(scenario));
            assertFalse("the globe under it", Reach.read(scenario, a -> (boolean) Reach.call(a, "globeShowing")));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.GUIDE);
            assertTrue("the Guide should take Stats' place", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guidePage")).hasFocus(), 30_000));
            assertFalse("Stats under it", showing(scenario, "statsOverlay"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings should take the Guide's place", in(scenario, "settingsOverlay"));
            assertFalse("the Guide under it", Reach.read(scenario, a -> (boolean) Reach.call(a, "guideShowing")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "midPane")).hasFocus()
                    && ((View) Reach.field(a, "browse")).isShown()));

            // The remote's Search key leads to the search box from the globe, as from Stats and Settings (the Guide has its own).
            for (int page : new int[]{Group.GLOBE}) {
                scenario.onActivity(a -> Reach.call(a, "backToMenu"));
                choose(scenario, page);
                assertTrue("never opened: " + page, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "pageShowing")
                        && !(boolean) Reach.call(a, "menuHasFocus"), 30_000));
                Reach.press(KeyEvent.KEYCODE_SEARCH);
                assertTrue("the Search key should lead to the search box from " + page, Reach.waitFor(scenario,
                        a -> !(boolean) Reach.call(a, "pageShowing") && ((View) Reach.field(a, "midPane")).hasFocus(), 3_000));
            }

            // Stats' own globe, of the countries explored, is Stats': its icon stays lit, and BACK goes back to Stats.
            scenario.onActivity(a -> {
                Stats stats = new Stats(ownStats());
                for (Channel c : Reach.channels(a, c -> "JP".equals(c.country), 2)) stats.add(c, null, null, 3_600_000L);
                Reach.set(a, "stats", stats);
            });
            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened", inStats(scenario));
            scenario.onActivity(a -> Reach.call(a, "showExploredGlobe"));
            assertTrue("Stats' globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus()
                    && (boolean) Reach.field(a, "globeFromStats"), 30_000));
            assertEquals("Stats' icon lit", Group.STATS, lit(scenario));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "globeOverlay")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should go back to Stats", inStats(scenario));
        } finally {
            dropOwnStats(ownStats());
        }
    }

    /** From the menu open over Settings: Stats, Settings itself again, a list, the Search key and the other mode. */
    @Test
    public void theMenuOverSettingsLeadsElsewhere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            choose(scenario, Group.SETTINGS);
            assertTrue("OK on Settings goes back into it", in(scenario, "settingsOverlay"));
            assertEquals("where it was left", 1, section(scenario));

            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.STATS);
            assertTrue("Stats should take its place", inStats(scenario));
            assertFalse("Settings under Stats", showing(scenario, "settingsOverlay"));
            assertEquals("the icon lit", Group.STATS, lit(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings should take Stats' place", in(scenario, "settingsOverlay"));
            assertFalse("Stats under Settings", showing(scenario, "statsOverlay"));
            assertEquals("the icon lit", Group.SETTINGS, lit(scenario));

            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus() && ((View) Reach.field(a, "browse")).isShown()));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));
            assertTrue("the list's keys: " + hints(scenario), hints(scenario).contains("Show the menu"));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened again", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("the Search key should lead to the search box", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus()));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened a third time", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the switch", on(scenario, "modeTv"));
            assertEquals("the switch's keys", "◀ ▶ TV or Radio OK Select ▼ Navigate to the menu BACK Close the menu", keys(scenario, "settingsKeys"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("Radio should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && (boolean) Reach.field(a, "radioMode") && Reach.leftMenu(a).hasFocus()));
        } finally {
            Reach.prefs("worldtv").edit().remove("radioMode").commit();
        }
    }

    /**
     * Owner (2026-12-17): BACK in a setting's choices only closes them, with the highlight on that setting again, in the
     * section that was open; and so do the website's page, and a choice made.
     */
    @Test
    public void backInASettingsChoicesGoesBackToThatSetting() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            int sections = Reach.read(scenario, a -> {
                Reach.call(a, "showSettings");
                return ((List<?>) Reach.field(a, "settingsSections")).size();
            });
            int opened = 0;
            for (int section = 0; section < sections; section++) {
                int at = section;
                scenario.onActivity(a -> ((View) ((List<?>) Reach.field(a, "settingsNavItems")).get(at)).requestFocus());
                int rows = Reach.read(scenario, a -> ((List<?>) Reach.call(a, "sectionRows")).size());
                for (int row = 0; row < rows; row++) {
                    int index = row;
                    // Only rows that open a list of choices: the others start something.
                    boolean list = Reach.read(scenario, a -> {
                        Reach.call(a, "focusSettingsRow", index);
                        return texts((ViewGroup) ((List<?>) Reach.call(a, "sectionRows")).get(index)).contains("›");
                    });
                    if (!list) continue;
                    Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                    boolean choices = Reach.read(scenario, a -> (boolean) Reach.call(a, "listPickerShowing"));
                    if (!choices && !(boolean) Reach.read(scenario, a -> (boolean) Reach.call(a, "backupShowing"))) continue;
                    opened++;
                    Reach.press(KeyEvent.KEYCODE_BACK);
                    String where = "section " + section + ", row " + row;
                    assertEquals(where + ": the section open after BACK", section, (int) Reach.read(scenario, a -> (int) Reach.field(a, "settingsSectionIndex")));
                    assertTrue(where + ": the highlight should be on it again", Reach.read(scenario,
                            a -> ((View) ((List<?>) Reach.call(a, "sectionRows")).get(index)).hasFocus()));
                }
            }
            assertTrue("settings with choices tried: " + opened, opened >= 5);
        }
    }

    /**
     * About & updates' sources and privacy notice are only to read (owner, 2026-12-26: "don't have entries
     * in sources and privacy selectable"): none takes the highlight, ▼ from the last setting scrolls through them
     * to the very end, with keys that say so, and ▲ scrolls back to that setting, which has the highlight again.
     */
    @Test
    public void aboutsSourcesAndPrivacyAreOnlyToRead() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            int last = Reach.read(scenario, a -> {
                Reach.call(a, "showSettings");
                List<?> sections = (List<?>) Reach.field(a, "settingsSections");
                ((View) ((List<?>) Reach.field(a, "settingsNavItems")).get(sections.size() - 1)).requestFocus();
                List<?> rows = (List<?>) Reach.call(a, "sectionRows");
                Reach.call(a, "focusSettingsRow", rows.size() - 2); // WorldTV on GitHub: Read the licenses comes after the notes
                return rows.size() - 2;
            });
            // The cards with the notes: there, with their texts, and none can have the highlight.
            String notes = Reach.read(scenario, a -> {
                ViewGroup section = (ViewGroup) ((View) ((List<?>) Reach.call(a, "sectionRows")).get(0)).getParent();
                List<?> settings = (List<?>) Reach.call(a, "sectionRows");
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < section.getChildCount(); i++) {
                    View card = section.getChildAt(i);
                    if (settings.contains(card) || !(card instanceof ViewGroup)) continue;
                    all.append(card.isFocusable() || card.isClickable() ? "CAN BE CHOSEN: " : "").append(texts((ViewGroup) card));
                }
                return all.toString();
            });
            for (String text : new String[]{"radio-browser.info", "WorldTV hosts no video or audio", "No accounts, ads or tracking", "Other TVs", "Open-source parts", "PolyForm Noncommercial License 1.0.0"}) {
                assertTrue(text + " in: " + notes, notes.contains(text));
            }
            assertFalse(notes, notes.contains("CAN BE CHOSEN"));
            assertEquals("OK Select ◀ or BACK Go back", keys(scenario, "settingsKeys"));

            // ▼ from the setting above them: the page goes on, no row has the highlight, the keys say what ▲ ▼ do.
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("no setting keeps the highlight while reading", Reach.waitFor(scenario,
                    a -> a.getCurrentFocus() == Reach.field(a, "settingsScroll")));
            assertEquals("▲ ▼ Scroll ◀ or BACK Go back", keys(scenario, "settingsKeys"));
            // OK does nothing there: nothing is chosen.
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertFalse(Reach.read(scenario, a -> (boolean) Reach.call(a, "listPickerShowing") || (boolean) Reach.call(a, "backupShowing")));
            // Read to the end, nothing is jumped over: the page moves by less than its height each time.
            int down = 1, at = settled(scenario), most = 0;
            while (down < 40 && !(boolean) Reach.read(scenario, a -> ((View) ((List<?>) Reach.call(a, "sectionRows")).get(last + 1)).hasFocus())) {
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                int now = settled(scenario);
                most = Math.max(most, now - at);
                at = now;
                down++;
            }
            assertTrue("it took " + down + " presses to read it all", down > 3 && down < 40);
            int page = Reach.read(scenario, a -> ((View) Reach.field(a, "settingsScroll")).getHeight());
            assertTrue("it moved by " + most + " of " + page, most < page);
            assertTrue("Read the licenses should be whole at the end", Reach.read(scenario, a -> {
                View scroll = (View) Reach.field(a, "settingsScroll");
                View licenses = (View) ((List<?>) Reach.call(a, "sectionRows")).get(last + 1);
                return Reach.place(licenses).bottom <= Reach.place(scroll).bottom;
            }));
            assertTrue("the setting is out of sight above by then", Reach.read(scenario, a -> {
                View setting = (View) ((List<?>) Reach.call(a, "sectionRows")).get(last);
                return !setting.getGlobalVisibleRect(new android.graphics.Rect());
            }));

            // OK opens a pop-up of the licenses: each opens whole, ▼ scrolls, BACK leads to the list and then the setting.
            for (int i = 0; i < Licenses.ALL.length; i++) {
                int which = i;
                if (i == 0) Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                else Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue("the list never stood on license " + i, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")
                        && ((android.widget.ListView) Reach.field(a, "listPickerList")).getSelectedItemPosition() == which));
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
                assertTrue("license " + i + " never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "licensesShowing")));
                scenario.onActivity(a -> {
                    TextView text = (TextView) Reach.field(a, "licenseText");
                    try {
                        assertEquals(Licenses.text(a.getAssets()::open, which), text.getText().toString());
                    } catch (java.io.IOException e) {
                        throw new AssertionError(e);
                    }
                    assertEquals(Licenses.ALL[which][0], ((TextView) Reach.field(a, "licenseName")).getText().toString());
                    assertEquals("from its start", 0, ((View) Reach.field(a, "licenseScroll")).getScrollY());
                });
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                if (i < 3) assertTrue("▼ never scrolled", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "licenseScroll")).getScrollY() > 0));
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertTrue("BACK never led to the list", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "backupShowing") && (boolean) Reach.call(a, "listPickerShowing")));
            }
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("back on Read the licenses", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "listPickerShowing")
                    && ((View) ((List<?>) Reach.call(a, "sectionRows")).get(last + 1)).hasFocus()));

            // ▲ all the way back: the same setting has the highlight again, in sight.
            int up = 0;
            while (up < 40 && !(boolean) Reach.read(scenario, a -> ((View) ((List<?>) Reach.call(a, "sectionRows")).get(last)).hasFocus())) {
                Reach.press(KeyEvent.KEYCODE_DPAD_UP);
                settled(scenario);
                up++;
            }
            assertTrue("▲ pressed " + up + " times, ▼ " + down, up > 1 && up <= down + 1);
            assertEquals("OK Select ◀ or BACK Go back", keys(scenario, "settingsKeys"));
            assertTrue("the setting is in sight", Reach.read(scenario, a -> {
                android.graphics.Rect seen = new android.graphics.Rect();
                View setting = (View) ((List<?>) Reach.call(a, "sectionRows")).get(last);
                return setting.getGlobalVisibleRect(seen) && seen.height() >= setting.getHeight(); // the highlighted row is drawn a little larger
            }));
        }
    }

    /** How far Settings' page is scrolled, once it has come to rest. */
    private static int settled(ActivityScenario<MainActivity> scenario) {
        int[] at = {-1};
        Reach.waitFor(scenario, a -> {
            int now = ((View) Reach.field(a, "settingsScroll")).getScrollY();
            boolean still = now == at[0];
            at[0] = now;
            return still;
        }, 3000);
        return at[0];
    }

    private static String texts(ViewGroup in) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < in.getChildCount(); i++) {
            View v = in.getChildAt(i);
            if (v instanceof TextView) out.append(((TextView) v).getText()).append('\n');
            else if (v instanceof ViewGroup) out.append(texts((ViewGroup) v));
        }
        return out.toString();
    }

    /** Another TV's question, answered over a setting: the highlight goes back to that setting, in its section. */
    @Test
    public void anotherTvsQuestionGoesBackToTheSettingItCameOver() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                ((View) ((List<?>) Reach.field(a, "settingsNavItems")).get(2)).requestFocus();
                Reach.call(a, "focusSettingsRow", 1);
                Reach.call(a, "showSyncQuestion", new TvSync.Question(false, "Test TV"));
            });
            assertEquals("OK Select ◀ or BACK Go back", keys(scenario, "settingsKeys")); // not changed behind the question
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // Decline has the highlight
            assertTrue("the question should close", Reach.waitFor(scenario, a -> Reach.field(a, "syncOverlay") == null));
            assertEquals("the section", 2, (int) Reach.read(scenario, a -> (int) Reach.field(a, "settingsSectionIndex")));
            assertTrue("the setting", Reach.read(scenario, a -> ((View) ((List<?>) Reach.call(a, "sectionRows")).get(1)).hasFocus()));
        }
    }

    /** A filter's choices closed with BACK, and full screen left, aren't coming from the menu: BACK still leaves from there. */
    @Test
    public void closingChoicesOrFullScreenDoesntCountAsComingFromTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_BACK); // closes the menu
            assertTrue(on(scenario, "channelList"));
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).requestFocus());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("the highlight should be on the filter again", Reach.read(scenario,
                    a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).hasFocus()));
            assertFalse("after a filter's choices", Reach.read(scenario, a -> (boolean) Reach.field(a, "listFromMenu")));

            // Choosing one changes the filter, which keeps the highlight. The menu stays folded meanwhile, and BACK still leaves.
            boolean[] opened = {false};
            scenario.onActivity(a -> {
                View menu = (View) Reach.field(a, "leftPane");
                menu.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> opened[0] |= r - l > or - ol);
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")));
            String before = Reach.read(scenario, OnScreenKeysTest::countryFilter);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the filter never had the new country and the highlight", Reach.waitFor(scenario, a -> !countryFilter(a).equals(before)
                    && ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).hasFocus()));
            assertFalse("after choosing a filter", Reach.read(scenario, a -> (boolean) Reach.field(a, "listFromMenu")));
            assertFalse("the menu opened for a moment", opened[0]);
            scenario.onActivity(a -> Reach.channelList(a).requestFocus());

            Reach.playFullScreen(scenario, 1);
            Reach.exitFullScreen(scenario);
            assertTrue("full screen should go back to the list", on(scenario, "channelList"));
            assertFalse("after full screen", Reach.read(scenario, a -> (boolean) Reach.field(a, "listFromMenu")));
        }
    }

    /** The pop-up's and the Guide's filters have keys of their own, in as much room, so nothing under them moves. */
    @Test
    public void theFiltersOfThePopUpAndTheGuideNameTheirKeys() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            scenario.onActivity(a -> Reach.call(a, "showGuide"));
            assertTrue("the Guide never listed channels", Reach.waitFor(scenario, a -> ((android.widget.ListView) Reach.field(a, "guideList")).getChildCount() > 1
                    && ((View) Reach.field(a, "guideList")).hasFocus()));
            int height = Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getHeight());
            assertTrue("the keys: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").contains("▲ at the top Navigate to filters"));
            scenario.onActivity(a -> ((android.widget.ListView) Reach.field(a, "guideList")).setSelection(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("the search's keys: " + keys(scenario, "guideKeys"), Reach.waitFor(scenario,
                    a -> text(a, "guideKeys").startsWith("OK Search ▶ Navigate to filters ▼ Navigate to results ◀ Show the menu\n")));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("the next filter's keys: " + keys(scenario, "guideKeys"), Reach.waitFor(scenario,
                    a -> text(a, "guideKeys").startsWith("OK Select ◀ ▶ Navigate filters ▼ Navigate to results\n")));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("the keys' height", height, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getHeight()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the list", Reach.waitFor(scenario, a -> text(a, "guideKeys").startsWith("Hold ▲ ▼ Jump by letter")));
        }
    }

    /** Paused in full screen, OK plays on, as the message says: many remotes have no Play key. */
    @SuppressWarnings("unchecked")
    @Test
    public void okPlaysOnAfterAPause() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                List<Channel> list = new ArrayList<>(Collections.singletonList(Customs.make(false, "Test pause", "https://example.invalid/pause", null)));
                Reach.call(a, "play", list, 0, true);
            });
            assertTrue("full screen never opened", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> {
                Reach.set(a, "paused", true);
                Reach.call(((Object[]) Reach.field(a, "panes"))[0], "halt", "Paused");
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should end the pause", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused")));
            assertTrue("in full screen still", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));

            // In the preview too, on the channel that is paused.
            Reach.exitFullScreen(scenario);
            scenario.onActivity(a -> {
                List<Channel> list = (List<Channel>) Reach.field(a, "shown");
                int several = 0; // one that would ask which stream to play
                while (list.get(several).streams(-1).size() < 2) several++;
                Reach.call(a, "play", list, several, false);
                Reach.set(a, "paused", true);
                Reach.call(((Object[]) Reach.field(a, "panes"))[0], "halt", "Paused");
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(several + ((List<?>) Reach.field(a, "shownCountries")).size());
            });
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on the paused channel should end the pause", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused")));
            assertFalse("without asking which stream, or full screen", Reach.read(scenario,
                    a -> (boolean) Reach.call(a, "listPickerShowing") || (boolean) Reach.field(a, "fullscreen")));
        }
    }

    /**
     * Coming back to a list leaves its rows where they were, from full screen and from the menu (found in a run
     * through the remote's keys, 2026-12-18: the highlighted row went to the top and the rows above it out of sight).
     */
    @Test
    public void aListComingBackKeepsItsRowsWhereTheyWere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ never went into the list", on(scenario, "channelList"));
            // A channel with one stream a few rows down, so OK plays it without asking which stream.
            int row = Reach.read(scenario, a -> {
                List<Channel> shown = Reach.shown(a);
                int countries = ((List<?>) Reach.field(a, "shownCountries")).size();
                for (int i = 3; i < 6 && i < shown.size(); i++) if (shown.get(i).sources.size() == 1) return i + countries;
                return -1;
            });
            assertTrue("no channel with one stream in rows 4 to 6", row >= 3);
            for (int i = 0; i < row; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            int[] was = rows(scenario);
            assertEquals("on the row pressed to", row, was[0]);
            assertEquals("the list hasn't moved yet", 0, was[1]);
            Channel ch = Reach.read(scenario, a -> (Channel) Reach.channelList(a).getSelectedItem());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK never played it in the preview", Reach.waitFor(scenario, a -> ch.equals(Reach.call(a, "current"))));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK again never opened full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            Reach.press(KeyEvent.KEYCODE_BACK); // the first hides the channel's info when it is up
            if (Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen"))) Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK never came back to the list", on(scenario, "channelList"));
            assertArrayEquals("back from full screen, the rows are where they were", was, rows(scenario));

            Object page = Reach.read(scenario, a -> Reach.field(a, "currentGroup"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ never opened the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // on the list's own entry, lit
            assertTrue("OK never went back into the list", on(scenario, "channelList"));
            assertEquals("the same list", page, Reach.read(scenario, a -> Reach.field(a, "currentGroup")));
            assertArrayEquals("back from the menu, the rows are where they were", was, rows(scenario));
        }
    }

    /** The highlighted row, the first row on screen and the highlighted row's place. */
    private static int[] rows(ActivityScenario<MainActivity> scenario) {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return Reach.read(scenario, a -> {
            ListView list = Reach.channelList(a);
            View sel = list.getSelectedView();
            return new int[] {list.getSelectedItemPosition(), list.getFirstVisiblePosition(), sel == null ? -1 : sel.getTop()};
        });
    }

    /** The menu open over the search page's list of TV channels. */
    private static void openMenu(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
        assertTrue("the list never filled", Reach.waitFor(scenario, a -> Reach.channelList(a).getChildCount() > 2));
        scenario.onActivity(a -> {
            Reach.channelList(a).setSelection(0);
            Reach.call(a, "focusLeft");
            Reach.leftMenu(a).setSelection(0);
        });
        assertTrue("the menu never opened", on(scenario, "leftList"));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** The part of the screen the globe last turned the chosen country into. */
    private static android.graphics.Rect aim(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> new android.graphics.Rect((android.graphics.Rect) Reach.field(Reach.field(a, "globe"), "aimedAt")));
    }

    private static boolean on(ActivityScenario<MainActivity> scenario, String view) {
        return Reach.waitFor(scenario, a -> a.getCurrentFocus() != null && a.getCurrentFocus() == Reach.field(a, view), 5_000);
    }

    private static String hints(ActivityScenario<MainActivity> scenario) {
        return keys(scenario, "hintsView");
    }

    private static String keys(ActivityScenario<MainActivity> scenario, String view) {
        return Reach.read(scenario, a -> text(a, view));
    }

    private static String text(MainActivity a, String view) {
        return ((TextView) Reach.field(a, view)).getText().toString().replaceAll("\\p{Zs}+", " ");
    }
}
