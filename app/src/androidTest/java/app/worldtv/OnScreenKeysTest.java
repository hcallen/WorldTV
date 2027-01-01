package app.worldtv;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The keys named on screen do what is said, wherever the highlight is (owner, 2026-12-17): each is read from the
 * screen, then pressed as the remote does.
 */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class OnScreenKeysTest {
    /** The keys of the Guide's rows (owner, 2026-12-29: without the obvious ones, the arrows' and BACK's). */
    private static final String GUIDE_KEYS = "Hold OK Add or remove from group Hold ◀ Jump to search & filters";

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

    /** Owner (2026-12-29): BACK goes one step back: from a list to the menu, and from the menu out of WorldTV. */
    @Test
    public void backInAListOpenedFromTheMenuGoesBackToTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK never went into the list", on(scenario, "channelList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            // Only what one wouldn't guess: not OK, BACK or the letters (owner, 2026-12-30, mock-up B of the quieter hints).
            assertEquals("the keys", GUIDE_KEYS, hints(scenario));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu again", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));

            assertTrue("the keys: " + hints(scenario), hints(scenario).endsWith("BACK Close menu"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", on(scenario, "channelList"));
            assertEquals("on the row it was", 1, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            assertEquals("the keys", GUIDE_KEYS, hints(scenario));
            assertEquals(Lifecycle.State.RESUMED, scenario.getState());

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            backTwiceLeaves(scenario);
        }
    }

    /** What ▼ is said to lead to, from the switch, and from the search box and the filters down to the list (owner, 2026-12-30: "add a hint to use down"). */
    @Test
    public void theArrowsLeadWhereTheKeysSay() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ never went to the switch", on(scenario, "modeTv"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).equals("BACK Close menu"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to Radio", on(scenario, "modeRadio"));
            assertTrue("▶ goes to the list from there: " + hints(scenario), hints(scenario).equals("BACK Close menu"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the menu", on(scenario, "leftList"));

            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // into the channel list
            assertTrue("OK should go to the list", on(scenario, "channelList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the leftmost, the search box, whichever filter is lit", on(scenario, "searchBox"));
            // Its keys alone: no remark about typing a name after OK (owner, 2026-12-26).
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "hintsView"))); // owner, 2026-12-30: ▼ to the list is obvious
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to the filters", Reach.waitFor(scenario, a -> a.getCurrentFocus() != null
                    && a.getCurrentFocus().getParent() == Reach.field(a, "browseCountryRow")));
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "hintsView"))); // owner, 2026-12-30: ▼ to the list is obvious
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the results", on(scenario, "channelList"));
            // With nothing listed there is nowhere to go.
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the filters", Reach.waitFor(scenario, a -> boxed(a, "hintsView").equals("no box")));
            scenario.onActivity(a -> Reach.call(a, "setResults", new java.util.ArrayList<Group>(), new java.util.ArrayList<Channel>(), ""));
            assertTrue("the keys of an empty list: " + hints(scenario), Reach.waitFor(scenario, a -> boxed(a, "hintsView").equals("no box")));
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
                assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> boxed(a, "hintsView").equals("no box")));
                assertFalse("the keys: " + hints(scenario), hints(scenario).contains("Hold OK"));
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> text(a, "hintsView").startsWith("Hold OK Add or remove from group")));
            } finally {
                scenario.onActivity(a -> Reach.call(Reach.field(a, "customs"), "remove", made));
            }
        }
    }

    /** Owner (2026-12-17): Stats has the left menu beside it, as the lists do: folded to its icons, opened by BACK. */
    @Test
    public void statsHasTheMenuBesideItAsTheListsDo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened", inStats(scenario));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "statsOverlay")));
            assertEquals("the icon lit", Group.STATS, lit(scenario));
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "statsKeys")));
            View row = Reach.read(scenario, MainActivity::getCurrentFocus);

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            assertTrue("over Stats", showing(scenario, "statsOverlay"));
            assertEquals("the highlight in it", Group.STATS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("BACK Close menu"));
            assertTrue("the keys start under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "statsKeys"), 3_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", inStats(scenario));
            assertEquals("where the highlight was", row, Reach.read(scenario, MainActivity::getCurrentFocus));
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "statsKeys")));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should go back into Stats", inStats(scenario));

            scenario.onActivity(a -> Reach.call(a, "showRecap"));
            assertEquals("the recap has no keys to tell of", "no box", Reach.read(scenario, a -> boxed(a, "statsKeys")));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ in the recap should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("the recap should still be open", inStats(scenario) && (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "statsRecap")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should go back to Stats", inStats(scenario) && !(boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "statsRecap")));

            Reach.press(KeyEvent.KEYCODE_BACK);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", inStats(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            backTwiceLeaves(scenario);
        }
    }

    /** From the menu open over Stats, a list or the other mode takes Stats' place. */
    @Test
    public void theMenuOverStatsLeadsElsewhere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened", inStats(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "statsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus() && ((View) Reach.field(a, "browse")).isShown()));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened again", inStats(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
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
            Reach.press(KeyEvent.KEYCODE_BACK);
            int last = Reach.read(scenario, a -> {
                Reach.leftMenu(a).setSelection(Reach.leftMenu(a).getCount() - 1);
                return Reach.leftMenu(a).getCount() - 1;
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ from the last entry left the menu", on(scenario, "leftList"));
            assertEquals(last, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()));
            choose(scenario, Group.STATS);
            assertTrue("OK on Stats should close the menu", inStats(scenario));

            // The globe of countries explored, with a list opened again under it meanwhile (the website can): Stats stays lit.
            scenario.onActivity(a -> {
                Reach.watchedInFrance(a);
                Reach.call(a, "showExploredGlobe");
            });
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
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("with an empty menu, the switch", on(scenario, "modeTv"));
            scenario.onActivity(a -> Reach.call(a, "setGroups", was, null, false));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the menu, filled again", on(scenario, "leftList"));
            choose(scenario, Group.STATS);
            assertTrue("OK on Stats should close the menu", inStats(scenario));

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
            Reach.press(KeyEvent.KEYCODE_BACK);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            Reach.press(KeyEvent.KEYCODE_BACK);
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
                assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "statsKeys")));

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
                    Reach.waitFor(scenario, a -> boxed(a, "settingsKeys").equals("no box") && (boolean) Reach.call(a, "settingsNavHasFocus")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("a section's keys: " + keys(scenario, "settingsKeys"),
                    Reach.waitFor(scenario, a -> boxed(a, "settingsKeys").equals("no box")));
            // On a switch OK does what one expects: it isn't told of, before or after (owner, 2026-12-29).
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            for (int i = 0; i < 2; i++) {
                assertTrue("a switch's keys: " + keys(scenario, "settingsKeys"), Reach.waitFor(scenario, a -> boxed(a, "settingsKeys").equals("no box")));
                Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // and back again the second time
            }
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should go back to the sections", Reach.waitFor(scenario, a -> boxed(a, "settingsKeys").equals("no box") && (boolean) Reach.call(a, "settingsNavHasFocus")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK in a section should go back to the sections, with Settings still open",
                    Reach.waitFor(scenario, a -> boxed(a, "settingsKeys").equals("no box") && (boolean) Reach.call(a, "settingsNavHasFocus")) && section(scenario) == 0);
        }
    }

    /**
     * Owner (2026-12-18): Settings has the left menu beside it, as Search &amp; browse and Stats do: folded to its icons
     * with Settings' own lit, opened in its place by BACK from the sections, and BACK leaves WorldTV only after that.
     */
    @Test
    public void settingsHasTheMenuBesideItAsTheListsDo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            assertEquals("the menu's icons beside it", "", Reach.read(scenario, a -> besideTheMenu(a, "settingsOverlay")));
            assertEquals("the icon lit", Group.SETTINGS, lit(scenario));
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "settingsKeys")));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("▼ ▼ in the sections", 2, section(scenario));

            // ▶ goes in and ◀ back out (owner, 2026-12-30).
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertEquals("▶ should go into the section", -1, section(scenario));
            assertTrue("▶ left Settings", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("◀ should go back to the sections", 2, section(scenario));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            // Nothing of Settings is left (owner, 2026-12-29: "it should just disappear"): the list is there, and its keys.
            assertFalse("Settings is still there", showing(scenario, "settingsOverlay"));
            assertTrue("the list isn't there", Reach.read(scenario, a -> ((View) Reach.field(a, "midPane")).isShown()));
            assertEquals("the highlight in it", Group.SETTINGS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));
            assertTrue("the menu's keys: " + hints(scenario), hints(scenario).endsWith("BACK Close menu"));

            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should open Settings again", in(scenario, "settingsOverlay"));
            assertEquals("from its top", 0, section(scenario));
            assertFalse("the sections are folded", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "settingsFolded")));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertEquals("▶ on a setting has nowhere to go", -1, section(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK in a section goes to the sections, not to the menu", 2, section(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            // Going back some other way than the key (by voice, say) from a section is to its sections too, not out.
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            scenario.onActivity(MainActivity::onBackPressed);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("going back from a section", 2, section(scenario));
            assertEquals("WorldTV was left from a section", Lifecycle.State.RESUMED, scenario.getState());
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            backTwiceLeaves(scenario);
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
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "settingsKeys")));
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
     * icons. A short one is a pop-up. BACK closes either, back on what opened it, and ◀ does nothing (owner, 2026-12-29).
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
                    assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "listPickerHint")));
                    Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
                    assertTrue("◀ left the list", in(scenario, "listPickerOverlay"));
                    assertFalse("◀ opened the menu", on(scenario, "leftList"));
                    Reach.press(KeyEvent.KEYCODE_BACK);
                    assertTrue("BACK should go back to the group", Reach.waitFor(scenario, a -> chipWithFocus(a, "browseCountryRow", "group"), 5_000));
                    if (n == 3) continue;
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
    public void openingTheMenuFromTheSectionsNeverHighlightsASetting() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            int playback = 2; // the longest section
            for (int i = 0; i < playback; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            for (int i = 0; i < 8; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK goes back to the sections", playback, section(scenario));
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
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            scenario.onActivity(a -> a.getWindow().getDecorView().getViewTreeObserver().removeOnGlobalFocusChangeListener(watch));
            assertEquals("the highlight went by way of the settings", "[]", strayed.toString());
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
     * lit, opened over it by BACK, never by ◀ (which goes to earlier programs). The preview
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
            assertTrue("only what one wouldn't guess: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").startsWith(GUIDE_KEYS));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertTrue("over the Guide", showing(scenario, "guidePage"));
            assertEquals("the highlight in it", Group.GUIDE, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertEquals("the menu's keys", "▲ at the top Go to TV/Radio switch BACK Close menu", keys(scenario, "guideKeys"));
            assertTrue("the keys aren't under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "guideKeys"), 3_000));
            scenario.onActivity(a -> Reach.call(a, "fillGuide")); // the programs or the clock move on meanwhile
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue("the Guide took the highlight from the menu", on(scenario, "leftList"));
            // BACK before the rows first arrive: when they do, they don't take the highlight from the menu either.
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", on(scenario, "guideList"));
            scenario.onActivity(a -> Reach.set(a, "guideToList", true)); // as just opened, its rows still on the way
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            scenario.onActivity(a -> Reach.call(a, "fillGuide"));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue("the Guide's first rows took the highlight from the menu", on(scenario, "leftList"));

            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", on(scenario, "guideList"));
            assertTrue("only what one wouldn't guess: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").startsWith(GUIDE_KEYS));
            assertTrue("the keys still start where the open menu ended", (boolean) Reach.read(scenario, a -> {
                View keys = (View) Reach.field(a, "guideKeys");
                return keys.getPaddingLeft() == keys.getPaddingRight(); // as far in from both sides of their outline
            }));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ from a later program should go back to the one on now", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ on the program on now should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should close the menu", on(scenario, "guideList"));
            assertTrue("▶ moved the time too", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") <= System.currentTimeMillis()));
            // Held, it goes to the filters from any row, as in the lists, and ▼ comes back to that row (owner, 2026-12-30). BACK
            // there opens the menu, as on every page's filters ("it's inconsistent"), and OK comes back to the filter.
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            String on = Reach.read(scenario, OnScreenKeysTest::guideRow); // by its channel: rows still come in above it while guides download
            assertFalse("▼ ▼ stayed on the first row", on.equals(Reach.read(scenario, a -> Reach.guideChannels(a).get(0).key())));
            Reach.hold(KeyEvent.KEYCODE_DPAD_LEFT, 12);
            assertTrue("Hold ◀ should go to the filters", Reach.read(scenario, a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(Reach.field(a, "guidePill"), "row"))));
            assertEquals("only how many there are, not which", Reach.read(scenario, a -> Reach.guideChannels(a).size() + " channels"), keys(scenario, "guideCount"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK on the filters should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should go back to the filter", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(Reach.field(a, "guidePill"), "row"))));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the rows", on(scenario, "guideList"));
            assertEquals("▼ should come back to the row", on, Reach.read(scenario, OnScreenKeysTest::guideRow));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK on the program on now should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should go back into the Guide", on(scenario, "guideList"));

            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            backTwiceLeaves(scenario);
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
            assertTrue("the keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").equals("◀ ▲ ▼ ▶ Change country Hold ◀ Jump to filters OK View channels Hold OK Zoom in"));
            // In a pane of their own in the corner under the card (owner, 2026-12-30: "so the other pane is smaller").
            android.graphics.Rect keysAt = place(scenario, "globeKeys"), cardAt = place(scenario, "globeCard"), page = place(scenario, "globeOverlay");
            assertEquals("not lined up with the card", cardAt.left, keysAt.left);
            assertEquals("not in the corner: as far from the bottom as the card is from the top", cardAt.top - page.top, page.bottom - keysAt.bottom);
            assertTrue("the card reaches the keys: " + cardAt + " " + keysAt, cardAt.bottom < keysAt.top);
            assertTrue("the card is still as tall as with the keys in it: " + cardAt + " " + keysAt, cardAt.height() < 2.2f * keysAt.height());
            assertTrue("the pane is wider than its keys need", keysAt.width() < cardAt.width());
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
            assertEquals("the menu's keys", "▲ at the top Go to TV/Radio switch BACK Close menu", keys(scenario, "globeKeys"));
            assertTrue("the card is under the open menu", Reach.waitFor(scenario, a -> {
                View card = (View) Reach.field(a, "globeCard"), menu = (View) Reach.field(a, "leftPane");
                int[] at = new int[2], pane = new int[2];
                card.getLocationOnScreen(at);
                menu.getLocationOnScreen(pane);
                return menu.getWidth() > 200 * a.getResources().getDisplayMetrics().density && !menu.isLayoutRequested() && at[0] >= pane[0] + menu.getWidth();
            }, 3_000));
            assertEquals("the keys go beside the menu with it", place(scenario, "globeCard").left, place(scenario, "globeKeys").left);
            // The globe stays still meanwhile (owner, 2026-12-18: turning and zooming it away and back each time was clunky).
            assertEquals("the globe should stay where it was aimed", aimed, aim(scenario));
            assertFalse("nor start turning", Reach.read(scenario, a -> (boolean) Reach.call(Reach.field(a, "globe"), "turning")));

            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 5_000));
            assertEquals("the keys are back in their place", keysAt, place(scenario, "globeKeys"));
            assertEquals("the card is back in its place", 0f, Reach.read(scenario, a -> ((View) Reach.field(a, "globeCard")).getTranslationX()), 0f);
            assertTrue("the keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").equals("◀ ▲ ▼ ▶ Change country Hold ◀ Jump to filters OK View channels Hold OK Zoom in"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            backTwiceLeaves(scenario);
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
            assertTrue("the card: " + keys(scenario, "globeName"), keys(scenario, "globeName").contains("Select a country"));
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
        // Every country: the one chosen the round before can have a single channel, too few to open the menu over (found 2026-12-31).
        Reach.prefs("worldtv_state").edit().remove("browseCountry").remove("browseCategory").remove("radioCountry").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            openMenu(scenario, radio); // over Search & browse: it is searched again under the globe
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            assertEquals("the globe's mode", radio, Reach.read(scenario, a -> Reach.field(a, "radioMode")));
            // Hold ◀, as in the lists (owner, 2026-12-30): the filters, no further along them, and no country on the way.
            assertTrue("the keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").contains("Hold ◀ Jump to filters")); // as in the lists; "◀ ▲" there read as two keys to hold at once (owner, 2026-12-30)
            String before = Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code);
            Reach.hold(KeyEvent.KEYCODE_DPAD_LEFT, 12);
            assertTrue("Hold ◀ should reach the filters", Reach.waitFor(scenario, a ->
                    ((ViewGroup) Reach.field(a, "globeFilterRow")).hasFocus(), 3_000));
            assertEquals("Hold ◀ changed the country", before, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
            View reached = Reach.read(scenario, a -> a.getCurrentFocus());
            scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters"));
            assertSame("Hold ◀ went on along the filters", Reach.read(scenario, a -> a.getCurrentFocus()), reached);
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

    /** On the globe's filters ▶ stops on the last one and ▲ stays; only ▼ goes back to the globe (owner, 2026-12-29). */
    @Test
    public void rightStopsOnTheGlobesLastFilterAndUpStaysOnIt() {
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
            assertEquals("▼ Go to globe", keys(scenario, "globeKeys"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ on the last pill left the filters", Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            assertEquals("the country stays", country, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
            // ▲ on a filter does nothing, as on every page (owner, 2026-12-29); holding ▲ on the globe to come up to the filters stays there.
            Reach.hold(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("Hold ▲ should reach the filters and stay", Reach.waitFor(scenario, a ->
                    ((ViewGroup) Reach.field(a, "globeFilterRow")).hasFocus(), 3_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT); // a filter in the middle
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ on a filter left it", Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).hasFocus()));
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

    /** ◀ on the globe's country filter, the first, stays there: only BACK opens the menu (owner, 2026-12-29); on the others it moves along. */
    @Test
    public void leftStaysOnTheGlobesCountryFilter() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            scenario.onActivity(a -> Reach.call(a, "focusGlobeFilters"));
            leftFromTheFirstOpensTheMenu(scenario, Group.GLOBE, "globeShowing", "globeFilterRow", false);
        }
    }

    /** Owner (2026-12-19): the same in the Guide; while its filters leave no rows, BACK there opens the menu. */
    @Test
    public void leftStopsOnTheGuidesSearch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GUIDE);
            assertTrue("the Guide never had its rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2
                    && ((View) Reach.field(a, "guideList")).hasFocus(), 30_000));
            leftFromTheFirstOpensTheMenu(scenario, Group.GUIDE, "guideShowing", "guideFilters", true);
            assertEquals("the keys", "", keys(scenario, "guideKeys"));
            // From the rows the menu still goes back to the rows.
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the rows", on(scenario, "guideList"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should go back to the rows", on(scenario, "guideList"));
            // No rows: a country there is none from.
            scenario.onActivity(a -> {
                Reach.set(a, "guideCountry", "none");
                Reach.call(a, "listGuide");
                assertTrue("rows from no country", Reach.guideChannels(a).isEmpty());
            });
            leftFromTheFirstOpensTheMenu(scenario, Group.GUIDE, "guideShowing", "guideFilters", true);
            assertEquals("the keys", "no box", Reach.read(scenario, a -> boxed(a, "guideKeys")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK without rows should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should go back to the search", Reach.waitFor(scenario, a -> ((View) Reach.field(Reach.field(a, "guidePill"), "box")).hasFocus(), 3_000));
        }
    }

    /**
     * ◀ on a page's second filter goes to the first, then to the search before it (the Guide's), where a held one stops; pressed
     * again it opens the menu over the page, and ▶ comes back to that same filter (owner, 2026-12-30).
     */
    private static void leftFromTheFirstOpensTheMenu(ActivityScenario<MainActivity> scenario, int page, String showing, String row, boolean search) {
        java.util.function.Predicate<MainActivity> country = a -> ((ViewGroup) Reach.field(a, row)).getChildAt(0).hasFocus(),
                first = search ? a -> ((View) Reach.field(Reach.field(a, "guidePill"), "box")).hasFocus() : country;
        scenario.onActivity(a -> ((ViewGroup) Reach.field(a, row)).getChildAt(1).requestFocus()); // the category
        Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue("◀ on the category should go to the country, not to " + Reach.lit(scenario), Reach.read(scenario, country::test));
        if (search) {
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ on the country should go to the search", Reach.read(scenario, first::test));
        }
        scenario.onActivity(a -> ((ViewGroup) Reach.field(a, row)).getChildAt(1).requestFocus());
        Reach.hold(KeyEvent.KEYCODE_DPAD_LEFT, 12);
        assertTrue("◀ held should stop on the first, not on " + Reach.lit(scenario), Reach.read(scenario, first::test));
        Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue("◀ on the first should open the menu", on(scenario, "leftList"));
        Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue("▶ should come back to the first, not to " + Reach.lit(scenario), Reach.read(scenario, first::test));
        assertTrue("the page stays", Reach.read(scenario, a -> (boolean) Reach.call(a, showing)));
        assertEquals("its icon is lit", page, lit(scenario));
    }

    /**
     * The list OK opens on the globe is a page of its own: BACK goes to the menu there, even after the menu was
     * opened and closed over the globe (found in a run through the remote's keys, 2026-12-18: BACK left WorldTV).
     */
    @Test
    public void backInAListOpenedFromTheGlobeGoesBackToIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK on the globe should open the menu", on(scenario, "leftList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu, back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 5_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on the globe never opened the list", on(scenario, "channelList"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).startsWith("Hold OK Add or remove from group"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).endsWith("BACK Go to globe"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK must not leave WorldTV", Lifecycle.State.RESUMED, scenario.getState());
            assertTrue("BACK should go back to the globe", on(scenario, "globe"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on the globe never opened the list again", on(scenario, "channelList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
        }
    }

    /**
     * Owner (2026-12-18): the globe's country filter starts with All countries, as everywhere else. Chosen, the globe
     * zooms out to the whole earth with no country picked, Search & browse's country is All countries too, an arrow
     * picks a country again, and OK opens the globe's page with every country.
     */
    @Test
    public void theGlobesCountryFilterHasAllCountries() {
        android.content.SharedPreferences state = Reach.prefs("worldtv_state");
        Runnable putBack = Reach.keep(state, "browseCountry", "browseCategory", "globeFilters", "ownFilters", "globeLang"), language = Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang");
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
                assertTrue("the card: " + keys(scenario, "globeName"), keys(scenario, "globeName").contains("Select a country"));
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
            // With none chosen it says how to choose one (owner, 2026-12-30: "it's confusing what to do when you start on all countries").
            assertEquals("◀ ▲ ▼ ▶ Select a country Hold ◀ Jump to filters OK View channels", keys(scenario, "globeKeys"));
            // What the number is, in words, under the name (owner, 2026-12-31: "it's not clear what the number is", mock-up 2).
            String says = keys(scenario, "globeMeta");
            assertTrue("the card's count: " + says, says.matches("[0-9]+ channels in all countries"));
            String total = says.substring(0, says.indexOf(' '));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should open the globe's page with every country", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "globeShowing")
                    && ((View) Reach.field(a, "browse")).isShown() && Reach.field(a, "browseCountry") == null, 5_000));
            // The list has the highlight there, on its first row: "1 of 12469".
            assertTrue("All countries' count should be its page's: " + total + " vs " + keys(scenario, "middleCount"),
                    Reach.waitFor(scenario, a -> ("1 of " + total + " channels").equals(((TextView) Reach.field(a, "middleCount")).getText().toString()), 5_000));
            // Left for another page and opened anew, the globe is on the country the TV is in (owner, 2026-12-30: "automatically just
            // select the country you are in"), and that chooses nothing in Search & browse. (Right from its page it is as it was left.)
            openMenu(scenario);
            choose(scenario, Group.SEARCH);
            openMenu(scenario);
            choose(scenario, Group.GLOBE);
            assertTrue("the globe never opened again", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            java.util.Locale home = InstrumentationRegistry.getInstrumentation().getTargetContext().getResources().getConfiguration().getLocales().get(0);
            assertTrue("the test needs a TV in a country with channels: " + home, Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selectable(home.getCountry())));
            assertEquals(home.getCountry(), Reach.read(scenario, a -> ((GlobeView) Reach.field(a, "globe")).selected().code));
            // With one chosen the card is about it, and as high without a number.
            scenario.onActivity(a -> {
                View card = (View) Reach.field(a, "globeCard");
                TextView name = (TextView) Reach.field(a, "globeName"), meta = (TextView) Reach.field(a, "globeMeta");
                Group here = (Group) Reach.call(a, "globeCountry");
                assertEquals("the name", here.label, name.getText().toString());
                assertTrue("its number: " + meta.getText(), meta.getText().toString().matches("[0-9,]+ channels?"));
                assertTrue("the line is under the name", Reach.place(meta).top >= Reach.place(name).bottom);
                int high = card.getHeight();
                meta.setText(""); // a number the radio directory can't tell
                card.measure(View.MeasureSpec.makeMeasureSpec(card.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                assertEquals("the card's height without a number", high, card.getMeasuredHeight());
            });
            assertNull("Search & browse's country", Reach.read(scenario, a -> Reach.field(a, "browseCountry")));
            // With nothing there for the filters: All countries, not another country (owner, the same day).
            scenario.onActivity(a -> {
                Reach.call(a, "closePage");
                String none = null;
                StringBuilder tried = new StringBuilder();
                Reach.set(a, "browseCategory", "news");
                for (String lang : new String[]{"tr", "el", "ro", "hu", "sq", "ka", "cs", "bg", "et", "is"}) {
                    Reach.prefs("worldtv").edit().putString("set_broadcastLang", lang).commit();
                    java.util.Map<?, ?> lit = (java.util.Map<?, ?>) Reach.call(a, "globeGroups");
                    tried.append(lang).append(' ').append(lit.keySet()).append("; ");
                    if (!lit.isEmpty() && !lit.containsKey(home.getCountry())) {
                        none = lang;
                        break;
                    }
                }
                assertNotNull("the test needs news in a language that is only broadcast elsewhere: " + tried, none);
                Reach.prefs("worldtv_state").edit().putString("globeFilters", "{\"browseCategory\":\"news\",\"lang\":\"" + none + "\"}").commit(); // the globe's own
                Reach.call(a, "showGlobe");
                assertNull("another country in place of the TV's", ((GlobeView) Reach.field(a, "globe")).selected());
            });
        } finally {
            language.run();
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
            String filters = "▼ Go to globe";
            assertEquals("▼ Go to globe", keys(scenario, "globeKeys"));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT); // the category
            assertEquals("after ▶", filters, keys(scenario, "globeKeys"));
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
            assertEquals("after a choice", filters, keys(scenario, "globeKeys"));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("after ◀, on the country", "▼ Go to globe", keys(scenario, "globeKeys"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the globe", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 3_000));
            assertTrue("the globe's keys: " + keys(scenario, "globeKeys"), keys(scenario, "globeKeys").startsWith("◀ ▲ ▼ ▶ Change country Hold ◀ Jump to filters"));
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
        }
    }

    /** A Guide with no rows (filters that match nothing): BACK opens the menu and then leaves WorldTV, as from a list. */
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
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK should close the menu", Reach.waitFor(scenario,
                    a -> (boolean) Reach.call(a, "isInside", a.getCurrentFocus(), Reach.field(a, "guideFilters")), 3_000));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            backTwiceLeaves(scenario);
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
            Reach.press(KeyEvent.KEYCODE_BACK);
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
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            choose(scenario, Group.SETTINGS);
            assertTrue("OK on Settings opens it again", in(scenario, "settingsOverlay"));
            assertEquals("from its top, not where it was left (owner, 2026-12-29)", 0, section(scenario));

            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.STATS);
            assertTrue("Stats should take its place", inStats(scenario));
            assertFalse("Settings under Stats", showing(scenario, "settingsOverlay"));
            assertEquals("the icon lit", Group.STATS, lit(scenario));
            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings should take Stats' place", in(scenario, "settingsOverlay"));
            assertFalse("Stats under Settings", showing(scenario, "statsOverlay"));
            assertEquals("the icon lit", Group.SETTINGS, lit(scenario));

            Reach.press(KeyEvent.KEYCODE_BACK);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus() && ((View) Reach.field(a, "browse")).isShown()));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));
            assertTrue("the list's keys: " + hints(scenario), hints(scenario).startsWith("Hold OK Add or remove from group"));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened again", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("the Search key should lead to the search box", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus()));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened a third time", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the switch", on(scenario, "modeTv"));
            assertEquals("the switch's keys", "BACK Close menu", hints(scenario));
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
                    scenario.onActivity(a -> assertTrue(where + ": the highlight should be on it again, not on " + a.getCurrentFocus()
                            + " (row " + Reach.field(a, "settingsFocusIndex") + ")",
                            ((View) ((List<?>) Reach.call(a, "sectionRows")).get(index)).hasFocus()));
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
            assertEquals("no box", Reach.read(scenario, a -> boxed(a, "settingsKeys")));

            // ▼ from the setting above them: the page goes on, no row has the highlight, the keys say what ▲ ▼ do.
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("no setting keeps the highlight while reading", Reach.waitFor(scenario,
                    a -> a.getCurrentFocus() == Reach.field(a, "settingsScroll")));
            assertEquals("no box", Reach.read(scenario, a -> boxed(a, "settingsKeys")));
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
            assertEquals("no box", Reach.read(scenario, a -> boxed(a, "settingsKeys")));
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

    /** Check for updates: its button says what OK does after a check too, the line under its name what came of it, and no hint is needed (owner, 2026-12-30). */
    @Test
    public void theUpdateButtonSaysWhatOkDoesAndTheLineWhatCameOfTheCheck() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !Reach.waitsToRun(a, "updateCheckAtStart"), 10_000)); // its own check would come between
            Reach.waitForUpdateCheck(scenario);
            View row = Keys.toSetting(scenario, "Check for updates");
            String version = Reach.read(scenario, a -> (String) Reach.call(a, "installedVersion"));
            Object was = Reach.read(scenario, a -> Reach.field(a, "updateState"));
            try {
                Object[][] states = {{MainActivity.UPDATE_CURRENT, "Version " + version + " is up to date", "Check"},
                        {MainActivity.UPDATE_CHECK_FAILED, "Version " + version + " is installed but the check for a newer one failed", "Check"},
                        {MainActivity.UPDATE_CHECKING, "Version " + version + " is installed", "Checking…"},
                        {MainActivity.UPDATE_IDLE, "Version " + version + " is installed", "Check"}};
                for (Object[] state : states) {
                    scenario.onActivity(a -> {
                        Reach.set(a, "updateState", state[0]);
                        Reach.call(a, "showUpdateState");
                    });
                    assertEquals("the row", Arrays.asList("Check for updates", state[1], state[2]), Reach.read(scenario, a -> Reach.texts(row)));
                    assertEquals("a hint for " + state[2], "no box", Reach.read(scenario, a -> boxed(a, "settingsKeys")));
                }
            } finally {
                scenario.onActivity(a -> {
                    Reach.set(a, "updateState", was);
                    Reach.call(a, "showUpdateState");
                });
            }
        }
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
            String says = keys(scenario, "settingsKeys");
            assertTrue("changed behind the question: " + says, says.isEmpty());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // Decline has the highlight
            assertTrue("the question should close", Reach.waitFor(scenario, a -> Reach.field(a, "syncOverlay") == null));
            assertEquals("the section", 2, (int) Reach.read(scenario, a -> (int) Reach.field(a, "settingsSectionIndex")));
            assertTrue("the setting", Reach.read(scenario, a -> ((View) ((List<?>) Reach.call(a, "sectionRows")).get(1)).hasFocus()));
        }
    }

    /** A filter's choices closed with BACK, one chosen, and full screen left: each goes back to where it was, with the menu folded all along. */
    @Test
    public void closingChoicesOrFullScreenNeverOpensTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // closes the menu
            assertTrue(on(scenario, "channelList"));
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).requestFocus());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("the highlight should be on the filter again", Reach.read(scenario,
                    a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).hasFocus()));

            // Choosing one changes the filter, which keeps the highlight. The menu stays folded meanwhile.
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
            assertFalse("the menu opened for a moment", opened[0]);
            scenario.onActivity(a -> Reach.channelList(a).requestFocus());

            Reach.playFullScreen(scenario, 1);
            Reach.exitFullScreen(scenario);
            assertTrue("full screen should go back to the list", on(scenario, "channelList"));
        }
    }

    /** Owner (2026-12-29): holding ▲ in the menu stops at its first entry; pressing it again there goes to the TV / Radio switch. */
    @Test
    public void holdingUpInTheMenuStopsAtItsTop() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(4));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // the row is there before the key
            String before = Reach.read(scenario, a -> "row " + Reach.leftMenu(a).getSelectedItemPosition() + " of " + Reach.leftMenu(a).getCount() + ", touch " + Reach.leftMenu(a).isInTouchMode());
            Reach.hold(KeyEvent.KEYCODE_DPAD_UP, 8);
            assertTrue("from " + before + " a held ▲ left the menu for " + Reach.read(scenario, a -> a.getCurrentFocus() == Reach.field(a, "modeTv") ? "TV" : String.valueOf(a.getCurrentFocus()) + ", row " + Reach.leftMenu(a).getSelectedItemPosition()), on(scenario, "leftList"));
            assertEquals("the top of the menu", 0, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ at the top should go to the switch", on(scenario, "modeTv"));
        }
    }

    /** Owner (2026-12-29): Settings opens at its first section, and a section at its first setting, wherever they were left. */
    @Test
    public void settingsAlwaysStartsAtItsTop() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("▼ in the section", 1, (int) Reach.read(scenario, a -> ((List<?>) Reach.call(a, "sectionRows")).indexOf(a.getCurrentFocus())));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK goes to the section it was in", 2, section(scenario));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("a section entered again", 0, (int) Reach.read(scenario, a -> ((List<?>) Reach.call(a, "sectionRows")).indexOf(a.getCurrentFocus())));
            Reach.press(KeyEvent.KEYCODE_BACK);
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            choose(scenario, Group.SEARCH);
            assertFalse("Settings is still open", showing(scenario, "settingsOverlay"));
            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened again", in(scenario, "settingsOverlay"));
            assertEquals("Settings opened again", 0, section(scenario));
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
            assertTrue("the keys: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").startsWith(GUIDE_KEYS));
            scenario.onActivity(a -> ((android.widget.ListView) Reach.field(a, "guideList")).setSelection(0));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("the search's keys: " + keys(scenario, "guideKeys"), Reach.waitFor(scenario,
                    a -> boxed(a, "guideKeys").equals("no box")));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("the next filter's keys: " + keys(scenario, "guideKeys"), Reach.waitFor(scenario,
                    a -> boxed(a, "guideKeys").equals("no box")));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("the keys' height", height, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getHeight()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the list", Reach.waitFor(scenario, a -> text(a, "guideKeys").startsWith(GUIDE_KEYS)));
        }
    }

    /** Puts this one in the Guide in place of a row with a program on now and one after it, with that row's programs, and the highlight on it. */
    private static void inTheGuide(ActivityScenario<MainActivity> scenario, Channel c) {
        openMenu(scenario);
        Reach.openGuide(scenario);
        againInTheGuide(scenario, c);
    }

    /** The same after full screen, from which the Guide comes back with its own rows alone. */
    private static void againInTheGuide(ActivityScenario<MainActivity> scenario, Channel c) {
        assertTrue("no row with a program on now and one after it", Reach.waitFor(scenario, a -> rowWithNext(a) >= 0, 60_000));
        scenario.onActivity(a -> {
            int row = rowWithNext(a);
            List<Channel> before = Reach.guideChannels(a), rows = new java.util.ArrayList<>(before);
            @SuppressWarnings("unchecked")
            java.util.Map<Channel, Object> refs = (java.util.Map<Channel, Object>) Reach.field(a, "guideRefs");
            refs.put(c, refs.get(before.get(row)));
            rows.set(row, c);
            Reach.set(a, "guideChannels", rows);
            android.widget.ListView list = (android.widget.ListView) Reach.field(a, "guideList");
            list.requestFocus();
            list.setSelection(row);
            Reach.call(a, "refreshVisibleGuideRows");
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** That one is being opened still: neither started nor given up. */
    private static void stillLoads(MainActivity a) {
        assertTrue("it doesn't load any more, so this checks nothing", (boolean) Reach.call(a, "loading"));
    }

    /**
     * Owner (2026-12-30): "add a hint to the guide that when you are on a program that is current playing in preview, you can
     * press ok to open in full screen": on that program alone, and only while OK does so. Paused it plays on.
     * Anywhere else Hold ▶ opens what plays (owner, 2026-12-31), told of only while something does.
     */
    @Test
    public void theGuideTellsOfFullScreenOnTheProgramThatPlays() throws Exception {
        String full = GUIDE_KEYS + " OK or Hold ▶ Show preview in full screen", other = GUIDE_KEYS + " Hold ▶ Show preview in full screen";
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel c = PanePlayers.channel(server, "guide-hint-test", "Plays in the Guide", "live.m3u8");
            inTheGuide(scenario, c);
            assertTrue("before anything plays: " + keys(scenario, "guideKeys"), guideSays(scenario, GUIDE_KEYS));
            int height = Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getHeight());
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("on the program that plays: " + keys(scenario, "guideKeys"), guideSays(scenario, full));
            assertTrue("told of before it played", Reach.read(scenario, PanePlayers::playing));
            assertEquals("the keys' height", height, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getHeight()));

            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("on a later program: " + keys(scenario, "guideKeys"), guideSays(scenario, other));
            Reach.press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("back on it: " + keys(scenario, "guideKeys"), guideSays(scenario, full));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("on another channel: " + keys(scenario, "guideKeys"), guideSays(scenario, other));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("back on its channel: " + keys(scenario, "guideKeys"), guideSays(scenario, full));

            Reach.press(KeyEvent.KEYCODE_MEDIA_PAUSE);
            assertTrue("paused, OK plays on: " + keys(scenario, "guideKeys"), guideSays(scenario, other));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("playing again: " + keys(scenario, "guideKeys"), guideSays(scenario, full));
            assertFalse("OK after a pause opened full screen", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK never opened full screen, as its hint says", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            Reach.press(KeyEvent.KEYCODE_BACK); // the channel's info first, if it is up
            if (Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen"))) Reach.press(KeyEvent.KEYCODE_BACK);
            againInTheGuide(scenario, c);
            assertTrue("back in the Guide: " + keys(scenario, "guideKeys"), guideSays(scenario, full));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
        }
    }

    /**
     * Owner (2026-12-31): "only show the "Show preview in full screen" if something is successfully playing", "for the guide, it instantly
     * shows when selecting a program too": not while it loads nor once it has failed, on its row or another; held, ▶ goes on through the time then.
     * What failed has no ▶ mark.
     */
    @Test
    public void theGuideDoesntTellOfFullScreenWhileItLoadsNorOnceItFailed() throws Exception {
        try (java.net.ServerSocket server = PanePlayers.silent(); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel c = PanePlayers.channel(server, "failed-guide-test", "Failed in the Guide", "x.m3u8");
            inTheGuide(scenario, c);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            scenario.onActivity(a -> {
                stillLoads(a);
                assertEquals("while it loads", GUIDE_KEYS, text(a, "guideKeys"));
                assertEquals("its circle doesn't turn while it loads", "1 turns", guideMark(a));
            });
            server.close();
            assertTrue("it never failed", Reach.waitFor(scenario, a -> (boolean) Reach.field(Reach.call(a, "active"), "failed"), 40_000));
            assertTrue("on its row: " + keys(scenario, "guideKeys"), guideSays(scenario, GUIDE_KEYS));
            assertEquals("▶ on a channel that failed", 0, (int) Reach.read(scenario, OnScreenKeysTest::guideMarks));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("on another row: " + keys(scenario, "guideKeys"), guideSays(scenario, GUIDE_KEYS));
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT, 12);
            assertFalse("▶ held opened what failed", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 1_000));
            assertTrue("▶ held didn't go on through the time", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") > System.currentTimeMillis()));
            scenario.onActivity(a -> {
                // Nor beside another stream, nor left alone by the sleep timer (review of 2026-12-31: its ▶ stayed).
                Channel other = new Channel(false, "failed-guide-test-2", "Another");
                other.sources.add(new Channel.Source("http://127.0.0.1:9/y.m3u8", null, null, null, null, false));
                Reach.call(a, "addMultiViewStream", Collections.singletonList(other), 0);
                Reach.call(a, "refreshVisibleGuideRows");
                assertEquals("beside another stream", 0, guideMarks(a));
                Reach.set(a, "sleepEndAt", android.os.SystemClock.elapsedRealtime() - 1);
                ((Runnable) Reach.field(a, "sleepTick")).run();
                assertEquals(1, (int) Reach.field(a, "splitCount"));
                assertEquals("▶ stayed", 0, guideMarks(a));
            });
        }
    }

    /** Paused before it started, nothing is on its way: ▶ held goes on through the Guide's time, as where nothing plays (review of 2026-12-31: it did nothing). */
    @Test
    public void heldRightGoesThroughTheTimeWhilePausedBeforeTheStart() throws Exception {
        try (java.net.ServerSocket server = PanePlayers.silent(); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            inTheGuide(scenario, PanePlayers.channel(server, "paused-guide-test", "Paused in the Guide", "x.m3u8"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            scenario.onActivity(a -> {
                stillLoads(a);
                Reach.call(a, "pause");
            });
            Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT, 12);
            scenario.onActivity(a -> {
                assertTrue("it isn't paused, so this checks nothing", (boolean) Reach.field(a, "paused"));
                assertFalse("full screen with nothing playing", (boolean) Reach.field(a, "fullscreen"));
                assertTrue("▶ held did nothing", (long) Reach.field(a, "guideCursor") > System.currentTimeMillis());
            });
        }
    }

    /**
     * A long list lies over the whole Guide: neither the circle of the channel that loads nor the preview's own spinner turns under it, where
     * nobody sees them (review of 2026-12-31); both are back once it closes.
     */
    @Test
    public void nothingTurnsUnderALongListOverTheGuide() throws Exception {
        try (java.net.ServerSocket server = PanePlayers.silent(); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            inTheGuide(scenario, PanePlayers.channel(server, "covered-guide-test", "Covered in the Guide", "x.m3u8"));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("nothing turns while it loads: " + turning(scenario), Reach.waitFor(scenario, a -> turning(a).equals("circle spinner "), 5_000));
            scenario.onActivity(a -> Reach.call(a, "showGuideCountries", Reach.field(a, "guideList")));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                stillLoads(a);
                assertTrue("not a long list, so this checks nothing", (boolean) Reach.call(a, "longListShowing"));
                assertEquals("under the list", "", turning(a));
                Reach.call(a, "hideListPicker");
                stillLoads(a);
                assertEquals("after the list", "circle spinner ", turning(a));
            });
        }
    }

    private static String turning(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> turning(a));
    }

    /** What turns on the Guide: its row's circle, the preview's spinner. */
    private static String turning(MainActivity a) {
        return (guideMark(a).endsWith("turns") ? "circle " : "") + (((View) Reach.field(Reach.call(a, "active"), "spinner")).isShown() ? "spinner " : "");
    }

    /**
     * Owner (2026-12-31): "if you click to start a stream and immediately press ok or right or hold right, it takes you to full screen
     * before the stream has finished loading": none of them does until it has started, in a list and in the Guide, nor does it open by
     * itself then; pressed after that it opens.
     */
    @Test
    public void fullScreenWaitsUntilTheStreamHasStarted() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        java.util.concurrent.CountDownLatch list = new java.util.concurrent.CountDownLatch(1), guide = new java.util.concurrent.CountDownLatch(1);
        try (java.net.ServerSocket first = PanePlayers.serveLive(workers, list); java.net.ServerSocket second = PanePlayers.serveLive(workers, guide);
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Channel station = new Channel(true, "waits-list-test", "Waits in the list");
            station.sources.add(PanePlayers.channel(first, "x", "x", "live.m3u8").sources.get(0));
            scenario.onActivity(a -> {
                Reach.call(a, "setChannels", new ArrayList<>(Collections.singletonList(station)), "");
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
            });
            waitsToOpen(scenario, station, list, () -> Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT));
            waitsNoMore(scenario, () -> Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT));
            waitsNoMore(scenario, () -> Reach.press(KeyEvent.KEYCODE_DPAD_CENTER));

            Channel c = PanePlayers.channel(second, "waits-guide-test", "Waits in the Guide", "live.m3u8");
            inTheGuide(scenario, c);
            waitsToOpen(scenario, c, guide, () -> { });
            waitsNoMore(scenario, () -> Reach.press(KeyEvent.KEYCODE_DPAD_CENTER));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
        }
    }

    /** OK on the highlighted row plays it in the preview; OK again, {@code more} and a held ▶ open nothing until {@code starts} lets it start, nor does that. */
    private static void waitsToOpen(ActivityScenario<MainActivity> scenario, Channel c, java.util.concurrent.CountDownLatch starts, Runnable more) {
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("OK never chose it", Reach.waitFor(scenario, a -> c.equals(Reach.call(a, "current")), 5_000));
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        more.run();
        Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT, 12);
        scenario.onActivity(a -> {
            stillLoads(a);
            assertFalse("full screen before it started", (boolean) Reach.field(a, "fullscreen"));
        });
        starts.countDown();
        assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
        assertFalse("it opened by itself", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 1_000));
    }

    private static void waitsNoMore(ActivityScenario<MainActivity> scenario, Runnable key) {
        key.run();
        assertTrue("it plays, and full screen didn't open", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
        Reach.exitFullScreen(scenario);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** How many of the Guide's rows have a mark, and whether it is the circle of what loads. */
    private static String guideMark(MainActivity a) {
        android.widget.ListView rows = (android.widget.ListView) Reach.field(a, "guideList");
        boolean turns = false;
        for (int i = 0; i < rows.getChildCount(); i++) turns |= PlayingMark.turns((TextView) Reach.field(rows.getChildAt(i).getTag(), "name"));
        return guideMarks(a) + (turns ? " turns" : " stands");
    }

    /** How many of the Guide's rows on screen have the ▶ of the one that plays. */
    private static int guideMarks(MainActivity a) {
        android.widget.ListView rows = (android.widget.ListView) Reach.field(a, "guideList");
        int marks = 0;
        for (int i = 0; i < rows.getChildCount(); i++) if (PlayingMark.on((TextView) Reach.field(rows.getChildAt(i).getTag(), "name"))) marks++;
        return marks;
    }

    /**
     * In a list too: OK is told of on the row that plays only while it opens full screen, not paused, when ▶ alone does. Neither is while a
     * station loads, when the box of the keys stays as high, nor once it has failed, when ▶ opens nothing (owner,
     * the same day: "if a stream fails to load in preview, i can still load it in full screen using right").
     */
    @Test
    public void aListTellsOfFullScreenOnlyWhileSomethingPlays() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); java.net.ServerSocket silent = PanePlayers.silent();
             ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            List<Channel> two = new java.util.ArrayList<>();
            for (boolean plays : new boolean[]{true, false}) {
                Channel c = new Channel(true, "row-test-" + plays, plays ? "A station that plays" : "B station that never answers"); // the list is A to Z
                c.sources.add(PanePlayers.channel(plays ? server : silent, "x", "x", "live.m3u8").sources.get(0));
                two.add(c);
            }
            openMenu(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "setChannels", new java.util.ArrayList<>(two), "");
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
                Reach.call(a, "play", Reach.shown(a), 0, false);
            });
            assertTrue("once it plays: " + keys(scenario, "hintsView"), listSays(scenario, "OK or ▶ Show preview in full screen"));
            scenario.onActivity(a -> {
                Reach.call(a, "pause");
                assertTrue("paused: " + text(a, "hintsView"), text(a, "hintsView").endsWith(" ▶ Show preview in full screen") && !text(a, "hintsView").contains("OK or"));
                Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PLAY);
            });
            assertTrue("played on: " + keys(scenario, "hintsView"), listSays(scenario, "OK or ▶ Show preview in full screen"));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            int high = Reach.read(scenario, a -> ((View) Reach.field(a, "hintsView")).getHeight());
            scenario.onActivity(a -> {
                Reach.channelList(a).setSelection(1);
                Reach.call(a, "play", Reach.shown(a), 1, false);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                stillLoads(a);
                assertFalse("while it loads: " + text(a, "hintsView"), text(a, "hintsView").contains("Show preview in full screen"));
                assertEquals("the keys' box jumps", high, ((View) Reach.field(a, "hintsView")).getHeight());
                Reach.call(a, "pause");
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                assertEquals("paused meanwhile, it jumps", high, ((View) Reach.field(a, "hintsView")).getHeight());
                Reach.call(a, "togglePause", KeyEvent.KEYCODE_MEDIA_PLAY);
            });
            silent.close();
            assertTrue("it never failed", Reach.waitFor(scenario, a -> (boolean) Reach.field(Reach.call(a, "active"), "failed"), 40_000));
            assertFalse("failed: " + keys(scenario, "hintsView"), keys(scenario, "hintsView").contains("Show preview in full screen"));
            assertTrue("room for a key that isn't there", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "hintsView")).getHeight() < high, 5_000));
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            Reach.hold(KeyEvent.KEYCODE_DPAD_RIGHT, 12);
            assertFalse("▶ opened what failed", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 1_000));
        } finally {
            workers.shutdownNow();
        }
    }

    /** A channel that starts while a filter's list is open leaves the keys of the page under it as they were: none, on a filter (review of 2026-12-31). */
    @Test
    public void aChannelThatStartsUnderAPopUpShowsNoKeysBehindIt() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            Channel c = PanePlayers.channel(server, "under-pop-up-test", "Plays", "live.m3u8");
            scenario.onActivity(a -> {
                View filter = ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(1);
                filter.requestFocus();
                Reach.call(a, "play", Collections.singletonList(c), 0, false);
                filter.performClick();
                assertTrue("no list opened", (boolean) Reach.call(a, "overlayOverPage"));
            });
            assertTrue("it never played", Reach.waitFor(scenario, PanePlayers::playing, 30_000));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("behind the list", "", keys(scenario, "hintsView"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertEquals("back on the filter", "", keys(scenario, "hintsView"));
            scenario.onActivity(a -> Reach.channelList(a).requestFocus());
            assertTrue("in the list: " + keys(scenario, "hintsView"), listSays(scenario, "▶ Show preview in full screen"));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
        }
    }

    private static boolean listSays(ActivityScenario<MainActivity> scenario, String end) {
        return Reach.waitFor(scenario, a -> text(a, "hintsView").endsWith(end), 30_000);
    }

    /** A group's row of another stream than the one playing: OK plays that stream in the preview, so only ▶ is told of (found by the review of 2026-12-30). */
    @Test
    public void okIsNotToldOfOnAnotherStreamOfTheChannelThatPlays() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        java.net.ServerSocket server = PanePlayers.serveLive(workers);
        List<Channel> rows = new java.util.ArrayList<>();
        for (int stream = 0; stream < 2; stream++) {
            Channel c = new Channel(true, "two-streams-test", "Two streams");
            for (int i = 0; i < 2; i++) c.sources.add(PanePlayers.channel(server, "x", "x", i + "-live.m3u8").sources.get(0));
            rows.add(c.withStream(c.sources.get(stream).url));
        }
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "setChannels", new java.util.ArrayList<>(rows), "");
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
                Reach.call(a, "play", Reach.shown(a), 0, false);
            });
            assertTrue("on the stream that plays: " + keys(scenario, "hintsView"), listSays(scenario, "OK or ▶ Show preview in full screen"));
            scenario.onActivity(a -> {
                Reach.channelList(a).setSelection(1);
                Reach.call(a, "updateHints", Reach.channelList(a));
                assertTrue("on the other: " + text(a, "hintsView"), text(a, "hintsView").endsWith(" ▶ Show preview in full screen") && !text(a, "hintsView").contains("OK or"));
                Reach.call(a, "onChannelClicked", 1);
                assertFalse("OK there opened full screen", (boolean) Reach.field(a, "fullscreen"));
            });
        } finally {
            server.close();
            workers.shutdownNow();
        }
    }

    private static boolean guideSays(ActivityScenario<MainActivity> scenario, String keys) {
        return Reach.waitFor(scenario, a -> text(a, "guideKeys").equals(keys), 30_000);
    }

    /** The first row of the Guide, but for the last, that has a program on now and one in view after it, and doesn't play yet; -1 for none yet. */
    private static int rowWithNext(MainActivity a) {
        long now = System.currentTimeMillis(), until = (long) Reach.field(a, "guideFrom") + GuideTimeline.SPAN;
        int rows = Math.min(((android.widget.ListView) Reach.field(a, "guideList")).getChildCount(), Reach.guideChannels(a).size() - 1);
        for (int i = 0; i < rows; i++) {
            Guide.Program[] all = (Guide.Program[]) Reach.call(a, "guidePrograms", i);
            Guide.Program on = Guide.now(all, now), next = on == null ? null : Guide.now(all, on.stop);
            if (next != null && !(boolean) Reach.call(a, "playingRow", Reach.guideChannels(a).get(i)) && next.start < until && on.stop - now > 120_000) return i;
        }
        return -1;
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
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK never went into the list", on(scenario, "channelList"));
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
            Reach.started(scenario);
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK again never opened full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen")));
            Reach.press(KeyEvent.KEYCODE_BACK); // the first hides the channel's info when it is up
            if (Reach.read(scenario, a -> (boolean) Reach.field(a, "fullscreen"))) Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK never came back to the list", on(scenario, "channelList"));
            assertArrayEquals("back from full screen, the rows are where they were", was, rows(scenario));

            Object page = Reach.read(scenario, a -> Reach.field(a, "currentGroup"));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK never opened the menu", on(scenario, "leftList"));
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

    /**
     * Owner (2026-12-30): "I want the main menu to collapse if I have it expanded and press return". It folds back to the page
     * and row it was opened from, from any of its entries, and the next BACK opens it on that page's entry.
     */
    @Test
    public void backInTheOpenMenuFoldsIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should fold the menu", on(scenario, "channelList"));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            int[] rows = rows(scenario);
            for (int away : new int[]{0, 3}) {
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertTrue("BACK should open the menu", on(scenario, "leftList"));
                assertEquals("on the entry of the page", Group.SEARCH, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
                for (int i = 0; i < away; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertTrue("BACK should fold the menu, " + away + " entries down", on(scenario, "channelList"));
                assertTrue("folded to its icons", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
                assertArrayEquals("on the row it was", rows, rows(scenario));
                // Going on with the list, BACK opens the menu again: it doesn't leave WorldTV.
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            }
            assertEquals(Lifecycle.State.RESUMED, scenario.getState());
        }
    }

    /** From the open menu: one BACK folds it, a second right after leaves WorldTV (owner, 2026-12-29: "set press back twice to leave"). */
    private static void backTwiceLeaves(ActivityScenario<MainActivity> scenario) {
        Reach.press(KeyEvent.KEYCODE_BACK);
        assertEquals("one BACK left WorldTV", Lifecycle.State.RESUMED, scenario.getState());
        assertTrue("one BACK should fold the menu", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "leftList")).hasFocus(), 1_000)); // the second counts for a few seconds
        Reach.press(KeyEvent.KEYCODE_BACK);
        assertTrue("BACK twice should leave WorldTV from the menu", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
    }

    /** The menu open over the search page's list of TV channels. */
    private static void openMenu(ActivityScenario<MainActivity> scenario) {
        openMenu(scenario, false);
    }

    /** The same, or over the list of radio stations. */
    private static void openMenu(ActivityScenario<MainActivity> scenario, boolean radio) {
        Reach.tv(scenario);
        if (radio) scenario.onActivity(a -> Reach.call(a, "switchMode", true));
        scenario.onActivity(a -> Reach.call(a, "openBrowse", false));
        boolean filled = Reach.waitFor(scenario, a -> Reach.channelList(a).getChildCount() > 2);
        assertTrue("the list never filled: " + Reach.read(scenario, a -> "Radio " + Reach.field(a, "radioMode") + ", "
                + Reach.shown(a).size() + " to list, " + Reach.channelList(a).getChildCount() + " rows, title \"" + ((TextView) Reach.field(a, "middleTitle")).getText()
                + "\", kept " + Reach.prefs("worldtv_state").getAll().keySet()), filled);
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

    /**
     * General, Key hints (owner, 2026-12-30: the quieter hints, C): off, no page tells of its keys and their boxes leave their room; a
     * channel being moved still tells how to place it; on again they are back at once, without another key.
     */
    @Test
    public void keyHintsCanBeTurnedOff() {
        Runnable set = Reach.keep(Reach.prefs("worldtv"), "set_keyHints");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> boxed(a, "hintsView").equals(GUIDE_KEYS)));
            hintsTo(scenario, "off");
            String[] views = {"hintsView", "guideKeys", "settingsKeys", "statsKeys", "globeKeys", "splitPickerKeys"};
            scenario.onActivity(a -> {
                Reach.call(a, "showSplitPickerKeys", Reach.field(a, "splitPickerList"));
                Reach.call(a, "showGlobeKeys", false);
                for (String view : views) {
                    assertEquals(view, "", text(a, view));
                    assertEquals(view + " keeps its room", View.GONE, ((View) Reach.field(a, view)).getVisibility());
                }
                // A channel being moved still tells how to place it.
                Reach.channelList(a).requestFocus();
                Reach.channelList(a).setSelection(0);
                Reach.call(a, "startMove", 0);
                assertTrue("while moving: " + boxed(a, "hintsView"), boxed(a, "hintsView").contains("Move channel") && boxed(a, "hintsView").contains("Cancel move"));
            });
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("after it: " + hints(scenario), Reach.waitFor(scenario, a -> text(a, "hintsView").isEmpty()));
            // A station in full screen has its keys alone: no bar without them, and none left when they are turned off.
            Channel station = new Channel(true, "hints-off-test", "Hints off");
            station.sources.add(new Channel.Source("http://127.0.0.1:9/x.mp3", null, null, null, null, false));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Collections.singletonList(station), 0, true);
                Reach.call(a, "showInfo");
                assertEquals("an empty bar", View.GONE, ((View) Reach.field(a, "infoBar")).getVisibility());
            });
            hintsTo(scenario, "on");
            scenario.onActivity(a -> {
                Reach.call(a, "showInfo");
                assertEquals("a station's keys", View.VISIBLE, ((View) Reach.field(a, "infoBar")).getVisibility());
            });
            hintsTo(scenario, "off");
            assertEquals("the bar stayed without its keys", View.GONE, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "infoBar")).getVisibility()));
            Reach.exitFullScreen(scenario);
            hintsTo(scenario, "on");
            assertEquals("back at once", GUIDE_KEYS, Reach.read(scenario, a -> boxed(a, "hintsView")));
            assertTrue("the Guide's too: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").startsWith(GUIDE_KEYS));
        } finally {
            set.run();
        }
    }

    private static android.graphics.Rect place(ActivityScenario<MainActivity> scenario, String view) {
        return Reach.read(scenario, a -> Reach.place((View) Reach.field(a, view)));
    }

    /** As its switch does, on the TV or the website. */
    private static void hintsTo(ActivityScenario<MainActivity> scenario, String to) {
        scenario.onActivity(a -> {
            Reach.prefs("worldtv").edit().putString("set_keyHints", to).commit();
            Reach.call(a, "keyHintsSet");
        });
    }

    /** The keys in their box; without any there is no empty box left (owner, 2026-12-29: the obvious ones went). */
    private static String boxed(MainActivity a, String view) {
        String says = text(a, view);
        boolean box = ((View) Reach.field(a, view)).isShown();
        return says.isEmpty() ? box ? "an empty box" : "no box" : box ? says : "out of sight: " + says;
    }

    private static String text(MainActivity a, String view) {
        return Reach.words(a, view);
    }

    /** The channel of the Guide's highlighted row. */
    private static String guideRow(MainActivity a) {
        return Reach.guideChannels(a).get(((ListView) Reach.field(a, "guideList")).getSelectedItemPosition()).key();
    }

    /** A filter's list says at its bottom, under its keys, what its first choice includes (owner, 2026-12-31): also with the hints off, and no other list has it. */
    @Test
    public void aFiltersListSaysWhatItsFirstChoiceIncludes() {
        Runnable hints = Reach.keep(Reach.prefs("worldtv"), "set_keyHints");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            String says = "All countries includes channels without a listed country";
            hintsTo(scenario, "on");
            scenario.onActivity(a -> Reach.call(a, "showBrowseCountries", Reach.field(a, "searchBox"), false));
            String told = Reach.read(scenario, a -> boxed(a, "listPickerHint"));
            assertTrue("under its keys: " + told, told.endsWith("Jump by letter " + says));
            hintsTo(scenario, "off");
            assertEquals("it is no key's hint", says, Reach.read(scenario, a -> boxed(a, "listPickerHint")));
            Reach.press(KeyEvent.KEYCODE_BACK);
            hintsTo(scenario, "on");
            scenario.onActivity(a -> Reach.call(a, "showSleepTimerList", Reach.field(a, "searchBox")));
            told = Reach.read(scenario, a -> boxed(a, "listPickerHint"));
            assertFalse("another list: " + told, told.contains("includes"));
        } finally {
            hints.run();
        }
    }
}
