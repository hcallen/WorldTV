package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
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
        Runnable plays = Reach.keepPlays(), filters = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory");
        // No filters left by whoever used the profile before: a category can leave one country, with no other to choose.
        Reach.prefs("worldtv_state").edit().remove("browseCountry").remove("browseCategory").commit();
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
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ never went into the list", on(scenario, "channelList"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("◀ or BACK show the menu"));
            assertFalse("the keys: " + hints(scenario), hints(scenario).contains("exit"));

            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu again", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));

            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("BACK close the menu"));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", on(scenario, "channelList"));
            assertEquals("on the row it was", 1, (int) Reach.read(scenario, a -> Reach.channelList(a).getSelectedItemPosition()));
            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("BACK exit"));
            assertEquals(Lifecycle.State.RESUMED, scenario.getState());

            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should leave WorldTV now", Reach.waitUntil(() -> scenario.getState() != Lifecycle.State.RESUMED, 5000));
        }
    }

    /** What ▼ is said to lead to, from the switch, Random and the search box, down to the list. */
    @Test
    public void theArrowsLeadWhereTheKeysSay() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ never went to the switch", on(scenario, "modeTv"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).startsWith("◀ ▶ TV or Radio\nOK choose\n▼ back to the menu"));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to Radio", on(scenario, "modeRadio"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the menu", on(scenario, "leftList"));

            press(KeyEvent.KEYCODE_DPAD_RIGHT); // into the channel list
            assertTrue("▶ should go to the list", on(scenario, "channelList"));
            press(KeyEvent.KEYCODE_DPAD_UP); // lands on the lit Country filter chip (or searchBox if none lit)
            boolean onFilter = Reach.read(scenario, a -> a.getCurrentFocus() != null
                    && a.getCurrentFocus().getParent() == Reach.field(a, "browseCountryRow"));
            if (onFilter) press(KeyEvent.KEYCODE_DPAD_LEFT); // expands 🔍 onto search box on the same row
            assertTrue("◀ from first filter should expand the search box", on(scenario, "searchBox"));
            assertTrue("the keys: " + hints(scenario), hints(scenario).contains("▶ filters"));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to the filters", Reach.waitFor(scenario, a -> a.getCurrentFocus() != null
                    && a.getCurrentFocus().getParent() == Reach.field(a, "browseCountryRow")));
            assertTrue("the keys: " + hints(scenario), hints(scenario).startsWith("OK choose\n◀ ▶ other filters\n▼ results"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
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
                assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> text(a, "hintsView").startsWith("OK open\n")));
                assertFalse("the keys: " + hints(scenario), hints(scenario).contains("Hold OK"));
                press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue("the keys: " + hints(scenario), Reach.waitFor(scenario, a -> text(a, "hintsView").startsWith("OK play in the preview\n")
                        && text(a, "hintsView").contains("Hold OK remove from this list")));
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
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").contains("◀ or BACK show the menu"));
            View row = Reach.read(scenario, MainActivity::getCurrentFocus);

            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            assertTrue("over Stats", showing(scenario, "statsOverlay"));
            assertEquals("the highlight in it", Group.STATS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("▶ or BACK close the menu"));
            assertTrue("the keys start under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "statsKeys"), 3_000));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));
            assertEquals("where the highlight was", row, Reach.read(scenario, MainActivity::getCurrentFocus));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("◀ show the menu BACK exit"));

            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back into Stats", inStats(scenario));

            scenario.onActivity(a -> Reach.call(a, "showRecap"));
            assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").endsWith("◀ show the menu BACK back to Stats"));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("the recap should still be open", inStats(scenario) && (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "statsRecap")));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should go back to Stats", inStats(scenario) && !(boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "statsRecap")));

            press(KeyEvent.KEYCODE_DPAD_LEFT);
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));
            press(KeyEvent.KEYCODE_BACK);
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
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "statsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus() && ((View) Reach.field(a, "browse")).isShown()));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.STATS);
            assertTrue("Stats never opened again", inStats(scenario));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(0));
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the switch", on(scenario, "modeTv"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the menu", on(scenario, "leftList"));
            press(KeyEvent.KEYCODE_DPAD_UP);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            press(KeyEvent.KEYCODE_DPAD_CENTER);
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
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            int last = Reach.read(scenario, a -> {
                Reach.leftMenu(a).setSelection(Reach.leftMenu(a).getCount() - 1);
                return Reach.leftMenu(a).getCount() - 1;
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ from the last entry left the menu", on(scenario, "leftList"));
            assertEquals(last, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()));
            press(KeyEvent.KEYCODE_BACK);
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
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("with an empty menu, the switch", on(scenario, "modeTv"));
            scenario.onActivity(a -> Reach.call(a, "setGroups", was, null, false));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the menu, filled again", on(scenario, "leftList"));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", inStats(scenario));

            press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("the Search key should lead to the search box", on(scenario, "searchBox"));
            assertFalse("with Stats closed", showing(scenario, "statsOverlay"));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));

            // Into the list that was open already, by way of Stats: the menu opens on that list again.
            scenario.onActivity(a -> {
                Reach.channelList(a).requestFocus();
                Reach.call(a, "backToMenu");
            });
            choose(scenario, Group.STATS);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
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
                    assertTrue("Stats: failing streams are listed (read-only)",
                            Reach.read(scenario, a -> texts((ViewGroup) Reach.field(a, "statsCol")).contains("Failed 1 of 1 tries")));
                }
                assertTrue("the keys: " + keys(scenario, "statsKeys"), keys(scenario, "statsKeys").contains("OK open"));

                // Down until a press changes nothing more: the first row may have the highlight from the start, the last only at the end.
                List<String> way = new ArrayList<>();
                way.add(Reach.read(scenario, OnScreenKeysTest::statsPlace));
                for (int i = 0; i < 40; i++) {
                    press(KeyEvent.KEYCODE_DPAD_DOWN);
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
        press(KeyEvent.KEYCODE_DPAD_CENTER);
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
                    Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK open ◀ or BACK show the menu")));
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("a section's keys: " + keys(scenario, "settingsKeys"),
                    Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK choose ◀ or BACK go back")));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should go back to the sections", Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK open ◀ or BACK show the menu")));
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK in a section should go back to the sections, with Settings still open",
                    Reach.waitFor(scenario, a -> text(a, "settingsKeys").equals("OK open ◀ or BACK show the menu")) && section(scenario) == 0);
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
            assertEquals("the keys", "OK open ◀ or BACK show the menu", keys(scenario, "settingsKeys"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertEquals("▼ ▼ in the sections", 2, section(scenario));

            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            assertFalse("opened out, with its names", (boolean) Reach.read(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            assertTrue("over Settings", showing(scenario, "settingsOverlay"));
            assertEquals("the highlight in it", Group.SETTINGS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertEquals("the menu's keys", "OK open Hold ▲ jump to the TV / Radio switch ▶ or BACK close the menu", keys(scenario, "settingsKeys"));
            assertTrue("the keys aren't under the menu", Reach.waitFor(scenario, a -> clearOfTheMenu(a, "settingsKeys"), 3_000));
            // The menu starts at the screen's edge and the sections beside its icons: the end of each section's row would show.
            assertFalse("the sections under the open menu are drawn", showing(scenario, "settingsSide"));
            android.graphics.Rect rows = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "settingsScroll")));

            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", in(scenario, "settingsOverlay"));
            assertEquals("where the highlight was", 2, section(scenario));
            assertTrue("the sections are back", showing(scenario, "settingsSide"));
            assertEquals("the settings never moved", rows, Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "settingsScroll"))));
            assertEquals("the keys", "OK open ◀ show the menu BACK exit", keys(scenario, "settingsKeys"));

            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back into Settings", in(scenario, "settingsOverlay"));
            assertEquals("where the highlight was", 2, section(scenario));
            assertEquals("the keys, come from the menu", "OK open ◀ or BACK show the menu", keys(scenario, "settingsKeys"));

            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            press(KeyEvent.KEYCODE_BACK);
            assertEquals("BACK in a section goes to the sections, not to the menu", 2, section(scenario));

            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", on(scenario, "leftList"));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should close the menu", in(scenario, "settingsOverlay"));
            // Going back some other way than the key (by voice, say) from a section is to its sections too, not out.
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertEquals("OK goes into the section", -1, section(scenario));
            scenario.onActivity(MainActivity::onBackPressed);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("going back from a section", 2, section(scenario));
            assertEquals("WorldTV was left from a section", Lifecycle.State.RESUMED, scenario.getState());
            press(KeyEvent.KEYCODE_BACK);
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
            assertEquals("the keys", "OK open ◀ or BACK show the menu", keys(scenario, "settingsKeys"));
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
     * Opening the menu from the sections takes the highlight straight to the menu: never by way of the section's first
     * setting, which scrolled the settings back to their top beside the opening menu (review, 2026-12-18).
     */
    @Test
    public void openingTheMenuFromTheSectionsLeavesTheSettingsWhereTheyAre() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            for (int i = 0; i < 3; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            for (int i = 0; i < 8; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertEquals("◀ goes back to the sections", 3, section(scenario));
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
            press(KeyEvent.KEYCODE_DPAD_LEFT);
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

    /** From the menu open over Settings: Stats, Settings itself again, a list, the Search key and the other mode. */
    @Test
    public void theMenuOverSettingsLeadsElsewhere() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", in(scenario, "settingsOverlay"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should open the menu", on(scenario, "leftList"));
            choose(scenario, Group.SETTINGS);
            assertTrue("OK on Settings goes back into it", in(scenario, "settingsOverlay"));
            assertEquals("where it was left", 1, section(scenario));

            press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.STATS);
            assertTrue("Stats should take its place", inStats(scenario));
            assertFalse("Settings under Stats", showing(scenario, "settingsOverlay"));
            assertEquals("the icon lit", Group.STATS, lit(scenario));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings should take Stats' place", in(scenario, "settingsOverlay"));
            assertFalse("Stats under Settings", showing(scenario, "statsOverlay"));
            assertEquals("the icon lit", Group.SETTINGS, lit(scenario));

            press(KeyEvent.KEYCODE_DPAD_LEFT);
            choose(scenario, Group.SEARCH);
            assertTrue("the list should take its place", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus() && ((View) Reach.field(a, "browse")).isShown()));
            assertEquals("the icon lit", Group.SEARCH, lit(scenario));
            assertTrue("the list's keys: " + hints(scenario), hints(scenario).contains("show the menu"));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened again", in(scenario, "settingsOverlay"));
            press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("the Search key should lead to the search box", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsShowing")
                    && ((View) Reach.field(a, "midPane")).hasFocus()));

            scenario.onActivity(a -> Reach.call(a, "backToMenu"));
            choose(scenario, Group.SETTINGS);
            assertTrue("Settings never opened a third time", in(scenario, "settingsOverlay"));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            scenario.onActivity(a -> Reach.leftMenu(a).setSelection(0));
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ should go to the switch", on(scenario, "modeTv"));
            assertEquals("the switch's keys", "◀ ▶ TV or Radio OK choose ▼ back to the menu BACK close the menu", keys(scenario, "settingsKeys"));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            press(KeyEvent.KEYCODE_DPAD_CENTER);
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
            for (int section = 1; section < sections; section++) {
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
                    press(KeyEvent.KEYCODE_DPAD_CENTER);
                    boolean choices = Reach.read(scenario, a -> (boolean) Reach.call(a, "listPickerShowing"));
                    if (!choices && !(boolean) Reach.read(scenario, a -> (boolean) Reach.call(a, "backupShowing"))) continue;
                    opened++;
                    press(KeyEvent.KEYCODE_BACK);
                    String where = "section " + section + ", row " + row;
                    assertEquals(where + ": the section open after BACK", section, (int) Reach.read(scenario, a -> (int) Reach.field(a, "settingsSectionIndex")));
                    assertTrue(where + ": the highlight should be on it again", Reach.read(scenario,
                            a -> ((View) ((List<?>) Reach.call(a, "sectionRows")).get(index)).hasFocus()));
                }
            }
            assertTrue("settings with choices tried: " + opened, opened >= 5);
        }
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
            assertEquals("OK choose ◀ or BACK go back", keys(scenario, "settingsKeys")); // not changed behind the question
            press(KeyEvent.KEYCODE_DPAD_CENTER); // Decline has the highlight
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
            press(KeyEvent.KEYCODE_BACK); // closes the menu
            assertTrue(on(scenario, "channelList"));
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).requestFocus());
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("the highlight should be on the filter again", Reach.read(scenario,
                    a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).hasFocus()));
            assertFalse("after a filter's choices", Reach.read(scenario, a -> (boolean) Reach.field(a, "listFromMenu")));

            // Choosing one changes the filter, which keeps the highlight. The menu stays folded meanwhile, and BACK still leaves.
            boolean[] opened = {false};
            scenario.onActivity(a -> {
                View menu = (View) Reach.field(a, "leftPane");
                menu.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> opened[0] |= r - l > or - ol);
            });
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("the countries never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "listPickerShowing")));
            String before = Reach.read(scenario, OnScreenKeysTest::countryFilter);
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            press(KeyEvent.KEYCODE_DPAD_CENTER);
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
            assertTrue("the keys: " + keys(scenario, "guideKeys"), keys(scenario, "guideKeys").contains("▲ at the top go to the filters"));
            scenario.onActivity(a -> ((android.widget.ListView) Reach.field(a, "guideList")).setSelection(0));
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("the filters' keys: " + keys(scenario, "guideKeys"), Reach.waitFor(scenario,
                    a -> text(a, "guideKeys").startsWith("OK choose ◀ ▶ other filters ▼ results\n")));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("the keys' height", height, (int) Reach.read(scenario, a -> ((View) Reach.field(a, "guideKeys")).getHeight()));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go back to the list", Reach.waitFor(scenario, a -> text(a, "guideKeys").startsWith("Hold ▲ ▼ jump by letter")));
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
            press(KeyEvent.KEYCODE_DPAD_CENTER);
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
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("OK on the paused channel should end the pause", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "paused")));
            assertFalse("without asking which stream, or full screen", Reach.read(scenario,
                    a -> (boolean) Reach.call(a, "listPickerShowing") || (boolean) Reach.field(a, "fullscreen")));
        }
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

    private static boolean on(ActivityScenario<MainActivity> scenario, String view) {
        return Reach.waitFor(scenario, a -> a.getCurrentFocus() != null && a.getCurrentFocus() == Reach.field(a, view), 5_000);
    }

    private static void press(int key) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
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
