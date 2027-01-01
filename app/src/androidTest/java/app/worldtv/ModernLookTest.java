package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;

/**
 * The highlight reads from across the room and moves a little: a lighter surface than the row in a ring, a card that
 * grows while highlighted (also one highlighted before its first layout) and settles back; the Change channel
 * pop-up's tabs all show; the globe's keys never break mid-hint.
 * Each check measures what the app really built and drew.
 */
@RunWith(AndroidJUnit4.class)
public class ModernLookTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    /**
     * Owner (2026-12-29): the filters "twitch" as the highlight goes along them, and "look at all the filter navigation
     * places". From one to the next only those two move, gliding; the rest stay to the pixel, each icon is whole in its
     * chip, and nothing is left running.
     */
    @Test
    public void alongTheFiltersOnlyTheTwoThatChangeMove() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0));
            steady(scenario, "browseCountryRow", "Search & browse");
            Reach.openGuide(scenario);
            steady(scenario, "guideFilters", "the Guide");
            scenario.onActivity(a -> Reach.call(a, "hideGuide"));
            scenario.onActivity(a -> Reach.call(a, "showGlobe"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            steady(scenario, "globeFilterRow", "the globe");
        }
    }

    /**
     * The same with filters in use, which ✕ comes with, and with every one there can be: the globe's narrow card has the least room for them
     * (owner, 2026-12-30: "behave differently than the others").
     */
    @Test
    public void withFiltersInUseTheyMoveAsMuchAlike() {
        Runnable putBack = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory", "recentSearchesTv");
        Reach.prefs("worldtv_state").edit().putString("browseCountry", "US").putString("browseCategory", "documentary").putString("recentSearchesTv", "[\"nature\"]").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            everyFilter(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0));
            steady(scenario, "browseCountryRow", "Search & browse");
            scenario.onActivity(a -> Reach.call(a, "showGlobe"));
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "globe")).hasFocus(), 30_000));
            steady(scenario, "globeFilterRow", "the globe");
        } finally {
            putBack.run();
        }
    }

    /** Beside the open search box every filter is still whole, ✕ and Random too, and ▶ goes on to them, however quick it is. */
    @Test
    public void theOpenSearchBoxLeavesEveryFilterItsRoom() {
        Runnable putBack = Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "recentSearchesTv");
        Reach.prefs("worldtv_state").edit().putString("browseCountry", "US").putString("recentSearchesTv", "[\"nature\"]").commit(); // a filter in use: ✕ is there too
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            everyFilter(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 0));
            for (int round = 0; round < 3; round++) {
                scenario.onActivity(a -> Reach.call(Reach.field(a, "browsePill"), "focus"));
                if (round == 0) {
                    assertTrue("the box never opened", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "searchBox")).isShown() && settled(a, "browseCountryRow")));
                    scenario.onActivity(a -> {
                        ViewGroup row = (ViewGroup) Reach.field(a, "browseCountryRow");
                        assertTrue("not all of them: " + Reach.chipTags(row), Reach.chipTags(row).containsAll(java.util.Arrays.asList("clear", "quality", "added", "recent", "random")));
                        View seen = (View) row.getParent();
                        assertTrue("the last icon is cut: " + row.getWidth() + " in " + seen.getWidth(), row.getWidth() <= seen.getWidth());
                    });
                }
                Reach.press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT);
                assertTrue("never came to rest", Reach.waitFor(scenario, a -> settled(a, "browseCountryRow")));
                String lit = Reach.lit(scenario);
                assertTrue("▶ out of the box, time " + (round + 1) + ", went to " + lit, Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(0).hasFocus()));
            }
        } finally {
            putBack.run();
        }
    }

    /** Recently added is among TV's filters, as after any update that added something. */
    private static void everyFilter(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        scenario.onActivity(a -> Reach.set(((TvRepository) Reach.field(a, "tv")).data(), "anyAdded", true));
    }

    private static void steady(ActivityScenario<MainActivity> scenario, String field, String where) {
        scenario.onActivity(a -> assertTrue(where + ": no highlight", ((android.view.ViewGroup) Reach.field(a, field)).getChildAt(0).requestFocus()));
        assertTrue(where + ": the row never settled", Reach.waitFor(scenario, a -> settled(a, field), 5_000));
        int n = Reach.read(scenario, a -> ((android.view.ViewGroup) Reach.field(a, field)).getChildCount());
        assertTrue(where + ": only " + n + " filters", n >= 4);
        java.util.List<android.graphics.Rect> before = Reach.read(scenario, a -> chips(a, field));
        for (int i = 1; i < n; i++) {
            int to = i;
            scenario.onActivity(a -> ((android.view.ViewGroup) Reach.field(a, field)).getChildAt(to).requestFocus());
            assertTrue(where + ": it doesn't glide to " + i, Reach.waitFor(scenario, a -> gliding(a, field) || moved(before, chips(a, field), to), 1_000));
            assertTrue(where + ": still moving at " + i, Reach.waitFor(scenario, a -> settled(a, field), 5_000));
            java.util.List<android.graphics.Rect> after = Reach.read(scenario, a -> chips(a, field));
            for (int k = 0; k < n; k++) {
                if (k == i || k == i - 1) continue;
                assertEquals(where + ": filter " + k + " moved as the highlight went to " + i, before.get(k), after.get(k));
            }
            assertTrue(where + ": the highlighted one shows no name", after.get(i).width() > 1.5 * after.get(i - 1).width());
            scenario.onActivity(a -> {
                android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, field);
                for (int k = 0; k < row.getChildCount(); k++) {
                    TextView chip = (TextView) row.getChildAt(k);
                    int room = chip.getWidth() - chip.getPaddingLeft() - chip.getPaddingRight();
                    assertTrue(where + ": filter " + k + " is cut: " + room, chip.getLayout().getEllipsisCount(0) > 0 || chip.getLayout().getLineWidth(0) <= room + 1);
                    assertEquals(where + ": filter " + k + " is off its place", "0 0.0", chip.getScrollX() + " " + Reach.field(chip, "drift"));
                }
            });
            before.clear();
            before.addAll(after);
        }
    }

    private static boolean gliding(MainActivity a, String field) {
        android.animation.ValueAnimator glider = (android.animation.ValueAnimator) Reach.field(Reach.field(a, field), "glider");
        return glider != null && glider.isStarted();
    }

    private static boolean settled(MainActivity a, String field) {
        return !gliding(a, field) && !((View) Reach.field(a, field)).isLayoutRequested();
    }

    private static boolean moved(java.util.List<android.graphics.Rect> before, java.util.List<android.graphics.Rect> now, int i) {
        return !before.get(i).equals(now.get(i));
    }

    /** Where each filter is laid out in its row (the highlighted one is a little larger on screen). */
    private static java.util.List<android.graphics.Rect> chips(MainActivity a, String field) {
        android.view.ViewGroup row = (android.view.ViewGroup) Reach.field(a, field);
        java.util.List<android.graphics.Rect> out = new java.util.ArrayList<>();
        for (int i = 0; i < row.getChildCount(); i++) {
            View c = row.getChildAt(i);
            out.add(new android.graphics.Rect(c.getLeft(), c.getTop(), c.getRight(), c.getBottom()));
        }
        return out;
    }

    /**
     * Owner (2026-12-29), after an evening without titles: "the pages look weird without titles". Every page has one, all
     * alike: the menu's own name for it with its icon, level with the preview, the number listed at its right end, and the
     * filters, or a page's list without any, under it.
     */
    @Test
    public void everyPageHasItsMenuNameAsItsTitle() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            float dp = Reach.read(scenario, a -> a.getResources().getDisplayMetrics().density);
            String[] names = {"Search & browse", "Groups", "Recent", "My channels"};
            int[] types = {Group.SEARCH, Group.GROUPS, Group.RECENT, Group.CUSTOM};
            String[] looks = new String[types.length];
            for (int i = 0; i < types.length; i++) {
                int at = i, type = types[i];
                Keys.open(scenario, type);
                assertTrue("never laid out: " + type, Reach.waitFor(scenario, a -> !((View) Reach.field(a, "midPane")).isLayoutRequested()
                        && (type != Group.SEARCH || Reach.channelList(a).getCount() > 0)));
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    TextView title = (TextView) Reach.field(a, "middleTitle");
                    View row = (View) Reach.field(a, "browseBar"), count = (View) Reach.field(a, "middleCount");
                    android.graphics.Rect list = Reach.place((View) Reach.channelList(a).getParent()), preview = Reach.place((View) Reach.field(a, "previewSlot")), over = Reach.place(title);
                    assertTrue("the title of " + names[at] + ": " + title.getText(), title.isShown() && title.getText().toString().endsWith("  " + names[at]));
                    assertEquals("level with the preview: " + names[at], preview.top, over.top, dp);
                    looks[at] = Reach.look(title) + " at " + over.left;
                    if (type == Group.RECENT || type == Group.CUSTOM) {
                        assertEquals("its list is right under it: " + names[at], ((View) title.getParent()).getBottom() - title.getBottom() + over.bottom, list.top, dp);
                        return;
                    }
                    if (type != Group.SEARCH) return;
                    android.graphics.Rect tray = Reach.place(row), number = Reach.place(count);
                    assertEquals("the filters are right under it", ((View) title.getParent()).getBottom() - title.getBottom() + over.bottom, tray.top, dp);
                    assertEquals("as wide as the list", list.width(), tray.width(), dp);
                    assertTrue("the number is shown", count.isShown());
                    assertEquals("the number is at the list's right edge", list.right, number.right, dp);
                    assertEquals("its whole number", 0, ((TextView) count).getLayout().getEllipsisCount(0));
                });
            }
            for (String look : looks) assertEquals("one look for all", looks[0], look);
            Reach.openGuide(scenario);
            assertTrue("the Guide never laid out", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "guidePage")).isLayoutRequested()));
            scenario.onActivity(a -> {
                assertTrue("the Guide's title", Reach.texts((View) Reach.field(a, "guidePage")).contains("📅  Guide"));
                View guideCount = (View) Reach.field(a, "guideCount"), guideRow = (View) guideCount.getParent();
                assertTrue("the Guide's number is shown", guideCount.isShown());
                assertEquals("the Guide's number is at its title row's right end", guideRow.getWidth() - guideRow.getPaddingRight(), guideCount.getRight(), dp);
                Reach.call(a, "hideGuide");
                Reach.call(a, "showStats");
            });
            assertTrue("Stats never laid out", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "statsTitle")).getHeight() > 0));
            scenario.onActivity(a -> {
                TextView title = (TextView) Reach.field(a, "statsTitle");
                assertEquals("Stats' title", "📊  Stats", title.getText().toString());
                assertEquals("its look", looks[0].split(" at ")[0], Reach.look(title));
                for (Object section : (java.util.List<?>) Reach.field(a, "settingsSections")) {
                    TextView name = (TextView) ((ViewGroup) section).getChildAt(0);
                    int i = ((java.util.List<?>) Reach.field(a, "settingsSections")).indexOf(section);
                    TextView entry = (TextView) ((java.util.List<?>) Reach.field(a, "settingsNavItems")).get(i);
                    assertEquals("a section is titled as its entry", entry.getContentDescription().toString().replaceAll("\\s+", " "), name.getText().toString().replaceAll("\\s+", " "));
                    assertEquals("its look", looks[0].split(" at ")[0], Reach.look(name));
                }
            });
        }
    }

    /**
     * Owner (2026-12-29): "remove the numbers for all the list entries, instead have the selected entry show it's number
     * next to the count like "3 of 30002"". Only the number is drawn again on the way down, nothing laid out.
     */
    @Test
    public void theCountSaysWhichRowHasTheHighlight() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 100));
            Reach.focusTopChannel(scenario);
            int all = Reach.read(scenario, a -> Reach.channelList(a).getCount());
            assertTrue("the first: " + said(scenario, "middleCount"), Reach.waitFor(scenario, a -> ("1 of " + all + " channels").equals(((TextView) Reach.field(a, "middleCount")).getText().toString())));
            int[] laidOut = {0};
            scenario.onActivity(a -> {
                View first = Reach.channelList(a).getChildAt(0);
                assertFalse("a row still has its number: " + Reach.texts(first), Reach.texts(first).contains("1"));
                ((View) Reach.field(a, "middleCount")).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> laidOut[0]++);
            });
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("the third: " + said(scenario, "middleCount"), Reach.waitFor(scenario, a -> ("3 of " + all + " channels").equals(((TextView) Reach.field(a, "middleCount")).getText().toString())));
            assertEquals("laid out again for a number as wide", 0, laidOut[0]);
            Reach.press(android.view.KeyEvent.KEYCODE_BACK); // to the menu: no row has the highlight
            assertTrue("away from the list: " + said(scenario, "middleCount"), Reach.waitFor(scenario, a -> (all + " channels").equals(((TextView) Reach.field(a, "middleCount")).getText().toString())));
            // Countries over the channels are numbered by themselves (owner, 2026-12-31: each number says of what), a category among them isn't (found 2026-12-30: it shifted the countries' numbers).
            scenario.onActivity(a -> {
                List<Group> rows = new ArrayList<>();
                rows.add(new Group(Group.COUNTRY, "CA", "Canada", 3));
                rows.add(new Group(Group.COUNTRY, "FR", "France", 3));
                rows.add(new Group(Group.CATEGORY, "animation", "Animation", 3));
                Reach.call(a, "setResults", rows, new ArrayList<>(Reach.shown(a).subList(0, 4)), "");
                Reach.channelList(a).requestFocus();
            });
            StringBuilder told = new StringBuilder();
            for (int row = 0; row < 5; row++) {
                int at = row;
                scenario.onActivity(a -> Reach.channelList(a).setSelection(at));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                told.append(said(scenario, "middleCount")).append("; ");
            }
            assertEquals("1 of 2 countries; 2 of 2 countries; 2 countries·4 channels; 1 of 4 channels; 2 of 4 channels; ", told.toString().replace(" ·", "·").replace("· ", "·"));
            Reach.openGuide(scenario);
            assertTrue("the Guide's list never had the highlight", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideList")).hasFocus()));
            int guide = Reach.read(scenario, a -> ((android.widget.ListView) Reach.field(a, "guideList")).getCount());
            int at = Reach.read(scenario, a -> ((android.widget.ListView) Reach.field(a, "guideList")).getSelectedItemPosition());
            assertEquals("the Guide's", (at + 1) + " of " + guide + " channels", said(scenario, "guideCount"));
        }
    }

    private static String said(ActivityScenario<MainActivity> scenario, String count) {
        return Reach.read(scenario, a -> ((TextView) Reach.field(a, count)).getText().toString());
    }

    /** In Change channel the count stays at the right edge, even with a long title. */
    @Test
    public void theCountEndsThePopupsTitleRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            float dp = Reach.read(scenario, a -> a.getResources().getDisplayMetrics().density);
            scenario.onActivity(a -> {
                ViewGroup row = (ViewGroup) ((View) Reach.field(a, "splitPickerTitle")).getParent();
                android.widget.TextView title = (android.widget.TextView) row.getChildAt(0), count = (android.widget.TextView) row.getChildAt(1);
                assertEquals("the pop-up's own count", Reach.field(a, "splitPickerCount"), count);
                CharSequence was = title.getText(), counted = count.getText();
                for (boolean longTitle : new boolean[]{false, true}) {
                    title.setText(longTitle ? new String(new char[30]).replace("\0", "Long name ") : "Fiji");
                    Reach.call(a, "showCount", count, "228");
                    row.measure(View.MeasureSpec.makeMeasureSpec((int) (300 * dp), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
                    assertTrue("the count has room", count.getWidth() > 0 && title.getRight() <= count.getLeft());
                    assertEquals("at the right edge", row.getWidth() - row.getPaddingRight(), count.getRight());
                    assertEquals("its whole number", 0, count.getLayout().getEllipsisCount(0));
                }
                Reach.call(a, "showCount", count, "");
                assertEquals("no empty badge", View.GONE, count.getVisibility());
                title.setText(was);
                Reach.call(a, "showCount", count, counted.toString());
            });
        }
    }

    /**
     * Owner (2026-12-29: "make the filters not so shoved off to the side"): the filters share the whole row, as wide as
     * the list under them, with the same room around each, 🔍 too; also with one showing its name.
     */
    @Test
    public void theFiltersReachAcrossTheirRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the filters never laid out", Reach.waitFor(scenario, a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildCount() > 2
                    && ((View) Reach.field(a, "browseBar")).getWidth() > 0 && !((View) Reach.field(a, "browseBar")).isLayoutRequested()));
            reachesAcross(scenario, "with the highlight in the list");
            scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "browseCountryRow")).getChildAt(1).requestFocus());
            Reach.waitFor(scenario, a -> !((View) Reach.field(a, "browseBar")).isLayoutRequested());
            reachesAcross(scenario, "with a filter showing its name");
        }
    }

    private static void reachesAcross(ActivityScenario<MainActivity> scenario, String when) {
        scenario.onActivity(a -> Reach.reachesAcross((ViewGroup) Reach.field(a, "browseCountryRow"), (View) Reach.field(a, "searchChip"), when));
    }

    /** A highlighted Settings row is drawn clearly lighter than the same row without the highlight, inside a paler ring. */
    @Test
    public void theHighlightIsALighterSurfaceThanTheRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<int[]> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                @SuppressWarnings("unchecked")
                View row = ((List<View>) Reach.field(a, "settingsFocusRows")).get(0);
                Bitmap idle = Reach.drawn(row.getBackground());
                Bitmap lit = Reach.drawn(row.getBackground(), new int[]{android.R.attr.state_focused});
                seen.set(new int[]{Reach.middle(idle), Reach.middle(lit), Reach.ring(lit)});
            });
            int idle = seen.get()[0], lit = seen.get()[1], ring = seen.get()[2];
            assertTrue("highlighted " + Integer.toHexString(lit) + " should be well lighter than " + Integer.toHexString(idle),
                    Reach.luma(lit) - Reach.luma(idle) >= 20);
            assertTrue("the ring " + Integer.toHexString(ring) + " should be paler than what it is around", Reach.luma(ring) - Reach.luma(lit) >= 20);
        }
    }

    /** A Settings row grows a little once it has the highlight, and is back to its size once the highlight leaves it. */
    @Test
    public void aHighlightedRowLiftsAndSettlesBack() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            assertTrue("Settings never laid out", Reach.waitFor(scenario, a -> row(a).getWidth() > 0));
            scenario.onActivity(a -> Reach.call(a, "focusSettingsRow", 0));
            assertTrue("the highlighted row never grew", Reach.waitFor(scenario, a -> row(a).isFocused() && row(a).getScaleX() > 1.005f, 2_000));
            AtomicReference<String> grown = new AtomicReference<>();
            SystemClock.sleep(400); // well past the 120 ms it takes
            scenario.onActivity(a -> grown.set(row(a).getScaleX() + " x " + row(a).getScaleY()));
            assertTrue("it grows a little, no more than 3 %: " + grown.get(), Float.parseFloat(grown.get().split(" x ")[0]) <= 1.03f);
            assertEquals("it grows evenly", grown.get().split(" x ")[0], grown.get().split(" x ")[1]);
            scenario.onActivity(a -> Reach.call(a, "focusSettingsNav"));
            assertTrue("the row didn't settle back", Reach.waitFor(scenario, a -> !row(a).isFocused() && row(a).getScaleX() == 1f
                    && row(a).getScaleY() == 1f, 2_000));
            scenario.onActivity(a -> Reach.closeSettings(a));
        }
    }

    /**
     * A button highlighted the moment its pop-up opens, before it was ever laid out (the companion website's Close),
     * lifts too, once it is laid out: until then it can't tell how much room it has.
     */
    @Test
    public void aButtonHighlightedBeforeItsFirstLayoutLiftsOnceLaidOut() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String> before = new AtomicReference<>();
            scenario.onActivity(a -> {
                View close = (View) Reach.field(a, "backupCloseButton");
                before.set(close.getWidth() + " px wide");
                Reach.call(a, "showBackup");
            });
            assertEquals("Close was laid out before its pop-up first opened", "0 px wide", before.get());
            boolean lifted = Reach.waitFor(scenario, a -> {
                View close = (View) Reach.field(a, "backupCloseButton");
                return close.isFocused() && close.getWidth() > 0 && close.getScaleX() > 1.005f;
            }, 3_000);
            scenario.onActivity(a -> Reach.call(a, "hideBackup"));
            assertTrue("Close, highlighted as its pop-up opened, never grew", lifted);
        }
    }

    /** The first row of the Settings section that is showing. */
    @SuppressWarnings("unchecked")
    private static View row(MainActivity a) {
        return ((List<View>) Reach.call(a, "sectionRows")).get(0);
    }

    /**
     * All four tabs of the Change channel pop-up (Search & browse, Groups, Recent, Random) show whole within its
     * column, whichever is open, in English and in German and Greek (the longest names), as laid out on this screen.
     */
    @Test
    public void allFourTabsFitInTheColumn() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // Only laid out, not opened: the pop-up opens over a channel playing full screen.
            scenario.onActivity(a -> ((View) Reach.field(a, "splitPickerOverlay")).setVisibility(View.VISIBLE));
            assertTrue("the tabs never laid out", Reach.waitFor(scenario, a -> tabs(a).getChildAt(0).getWidth() > 0));
            int[] room = {0};
            int tabCount = Reach.read(scenario, a -> tabs(a).getChildCount());
            List<String> outside = new ArrayList<>();
            for (int open = -1; open < tabCount; open++) {
                final int chosen = open;
                scenario.onActivity(a -> {
                    for (int i = 0; i < tabCount; i++) Reach.call(a, "selectTab", tabs(a).getChildAt(i), i == chosen);
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    View scroll = (View) tabs(a).getParent();
                    room[0] = scroll.getWidth() - scroll.getPaddingLeft() - scroll.getPaddingRight();
                    for (int i = 0; i < tabCount; i++) {
                        View tab = tabs(a).getChildAt(i);
                        int right = tab.getRight() + ((ViewGroup.MarginLayoutParams) tab.getLayoutParams()).rightMargin;
                        if (right > room[0]) outside.add("English, tab " + chosen + " open: tab " + i + " ends at " + right + " of " + room[0]);
                    }
                });
            }
            scenario.onActivity(a -> {
                String lang = (String) Reach.call(a, "setting", "lang", "auto");
                try {
                    for (String longest : new String[]{"de", "el"}) {
                        I18n.set(longest);
                        LinearLayout parent = new LinearLayout(a);
                        LinearLayout row = (LinearLayout) Reach.call(a, "tabRow", parent, (IntConsumer) t -> { });
                        int n = row.getChildCount();
                        for (int open = -1; open < n; open++) {
                            for (int i = 0; i < n; i++) Reach.call(a, "selectTab", row.getChildAt(i), i == open);
                            row.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                            if (row.getMeasuredWidth() > room[0]) {
                                outside.add(longest + ", tab " + open + " open: the tabs take " + row.getMeasuredWidth() + " of " + room[0]);
                            }
                        }
                    }
                } finally {
                    I18n.set(lang);
                }
            });
            scenario.onActivity(a -> ((View) Reach.field(a, "splitPickerOverlay")).setVisibility(View.GONE));
            assertEquals("every tab shows whole", "[]", outside.toString());
        }
    }

    private static LinearLayout tabs(MainActivity a) {
        return (LinearLayout) Reach.field(a, "splitPickerTabs");
    }

    /**
     * Found 2026-12-31 on a Fire TV with Android 9: with four keys under the preview, the lines after the first began with the gap that
     * belongs between two keys on one line. However wide its box is, every line of keys begins with a key.
     */
    @Test
    public void noLineOfKeysBeginsWithAGap() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                CharSequence keys = KeyHints.row(I18n.t("Hold OK  ·  add or remove from group"), I18n.t("Hold ◀  ·  jump to search & filters"),
                        "OK or ▶  ·  Show preview in full screen", I18n.t("BACK  ·  go to globe"));
                for (String box : new String[]{"hintsView", "guideKeys", "infoHint", "splitHint"}) {
                    TextView view = (TextView) Reach.field(a, box);
                    if (view == null) {
                        assertEquals("only the Guide is made when it is opened", "guideKeys", box);
                        continue;
                    }
                    CharSequence before = view.getText();
                    view.setText(keys);
                    int wrapped = 0;
                    for (int dp = 260; dp <= 700; dp += 10) {
                        view.measure(View.MeasureSpec.makeMeasureSpec((int) (dp * a.getResources().getDisplayMetrics().density), View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                        Layout l = view.getLayout();
                        for (int i = 1; i < l.getLineCount(); i++) {
                            char first = keys.charAt(l.getLineStart(i));
                            assertFalse(box + ", " + dp + " dp wide: line " + (i + 1) + " begins with a gap", Character.isSpaceChar(first));
                            wrapped++;
                        }
                    }
                    assertTrue(box + " never had two lines", wrapped > 10);
                    view.setText(before);
                }
            });
        }
    }

    /**
     * The keys on the globe's list of countries you explored each get a line of their own and are never broken
     * inside: as laid out in the panel's width, every line starts with a key.
     */
    @Test
    public void theGlobesKeysNeverBreakMidHint() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                ViewGroup panel = (ViewGroup) Reach.field(a, "exploredPanel");
                TextView keys = (TextView) panel.getChildAt(panel.getChildCount() - 1);
                int width = panel.getLayoutParams().width - panel.getPaddingLeft() - panel.getPaddingRight();
                keys.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                Layout l = keys.getLayout();
                // What each line should start with: every key of the hints, in order (or a remark's words).
                List<String> starts = new ArrayList<>();
                for (String text : MainActivity.exploredKeys((String) Reach.call(a, "globeZoomKey"))) {
                    if (text == null) continue;
                    for (String[] item : KeyHints.parse(text)) starts.add(item[0] != null ? item[0] : item[1]);
                }
                StringBuilder lines = new StringBuilder();
                for (int i = 0; i < l.getLineCount(); i++) {
                    String line = keys.getText().subSequence(l.getLineStart(i), l.getLineEnd(i)).toString().trim();
                    lines.append(i < starts.size() && line.startsWith(starts.get(i)) ? "key" : "broken: " + line).append("; ");
                }
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < starts.size(); i++) all.append("key; ");
                assertTrue("too few keys: " + starts, starts.size() >= 2);
                seen.set(lines + "|" + all);
            });
            String[] got = seen.get().split("\\|");
            assertEquals(got[1], got[0]);
        }
    }

    /**
     * Owner (2026-12-29, "I like d3 best"): a row of the channels has where it is from under the name, and
     * at its right end a badge with its kind (since 2026-12-30) and its quality; the highlighted one lies on ice blue, and what it says can be read there.
     */
    @Test
    public void aRowHasItsQualityInABadgeAtTheEndAndTheHighlightIsIceBlue() {
        Runnable details = Reach.badge("category,quality");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no channel with a quality on screen", Reach.waitFor(scenario, a -> qualityRow(a) >= 0));
            Reach.focusTopChannel(scenario);
            int at = Reach.read(scenario, a -> qualityRow(a));
            scenario.onActivity(a -> Reach.channelList(a).setSelection(at));
            assertTrue("the row never got the highlight", Reach.waitFor(scenario, a -> Reach.channelList(a).getSelectedItemPosition() == at
                    && Reach.channelList(a).getSelectedView() != null && Reach.channelList(a).getSelectedView().isSelected()));
            scenario.onActivity(a -> {
                Channel c = Reach.shown(a).get(at);
                View row = Reach.channelList(a).getSelectedView();
                TextView name = (TextView) Reach.field(row.getTag(), "name"), meta = (TextView) Reach.field(row.getTag(), "meta"),
                        badge = (TextView) Reach.field(row.getTag(), "badge");
                assertTrue("the badge: " + badge.getText(), badge.isShown() && badge.getText().toString().endsWith(c.qualities()));
                assertFalse("the quality is told twice: " + meta.getText(), meta.getText().toString().contains(c.qualities()));
                assertTrue("the badge isn't at the end of the row", Reach.place(badge).right >= Reach.place(row).right - row.getPaddingRight() - 1);
                // Owner (2026-12-30): "move the badges slightly higher so the description under the title doesn't run into them".
                assertEquals("the badge isn't level with the title", Reach.place(name).exactCenterY(), Reach.place(badge).exactCenterY(), 2f);
                assertTrue("the badge comes down into the line under the title", Reach.place(badge).bottom <= Reach.place(meta).top + 1);
                assertEquals("the line under the title doesn't have the whole width", Reach.place(badge).right, Reach.place(meta).right);
                assertTrue("the badge covers the name", leftOnScreen(badge) >= leftOnScreen(name) + name.getWidth());
                android.graphics.Bitmap drawn = android.graphics.Bitmap.createBitmap(row.getWidth(), row.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.drawable.Drawable lit = Reach.channelList(a).getSelector().getCurrent();
                android.graphics.Rect was = lit.copyBounds();
                lit.setBounds(0, 0, row.getWidth(), row.getHeight());
                lit.draw(new android.graphics.Canvas(drawn));
                lit.setBounds(was);
                int left = drawn.getPixel(row.getWidth() / 6, row.getHeight() / 2), end = drawn.getPixel(row.getWidth() * 5 / 6, row.getHeight() / 2);
                assertTrue("not blue at the left: #" + Integer.toHexString(left), Color.blue(left) - Color.red(left) > 60);
                assertTrue("it doesn't fade to the right: #" + Integer.toHexString(end), Color.blue(end) < Color.blue(left) - 30);
                double reads = androidx.core.graphics.ColorUtils.calculateContrast(meta.getCurrentTextColor(), left);
                assertTrue("its second line is hard to read there: " + reads, reads >= 4.5);
            });
        } finally {
            details.run();
        }
    }

    /**
     * Owner (2026-12-30): a channel's kind is in the badge, not under its name, and since 2026-12-31 "have the badges
     * take precedence so they show over the channel name and aren't truncated": told whole beside a long title too, which has the rest.
     */
    @Test
    public void aLongNameLeavesTheBadgeWhole() {
        String kind = "Documentary / Entertainment", title = "The Great Outdoors and Wildlife Channel of the North";
        Runnable details = Reach.badge("category,streams,quality,group,-new,lock");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                List<Channel> made = new java.util.ArrayList<>();
                for (String[] one : new String[][]{{"Lake", kind}, {title, kind}, {title + " Coast", "News"}, {"Zoo", ""}}) {
                    Channel c = new Channel(false, "made" + made.size(), one[0]);
                    c.country = "CA";
                    c.countryName = "Canada";
                    c.tags = one[1];
                    c.sources.add(new Channel.Source("https://tv.example/" + made.size() + ".m3u8", null, null, "1080p", null, false));
                    made.add(c);
                }
                Reach.call(a, "setResults", new java.util.ArrayList<Group>(), made, "");
            });
            assertTrue("the rows never came", Reach.waitFor(scenario, a -> Reach.channelList(a).getChildCount() == 4 && Reach.channelList(a).getChildAt(3).getWidth() > 0
                    && !Reach.channelList(a).isLayoutRequested()));
            scenario.onActivity(a -> {
                String[] told = new String[4]; // from A to Z, as the list has them
                float dp = a.getResources().getDisplayMetrics().density;
                for (int i = 0; i < 4; i++) {
                    View row = Reach.channelList(a).getChildAt(i);
                    TextView name = (TextView) Reach.field(row.getTag(), "name"), meta = (TextView) Reach.field(row.getTag(), "meta"), badge = (TextView) Reach.field(row.getTag(), "badge");
                    told[i] = badge.getText().toString();
                    assertTrue("row " + i + " is " + name.getText(), name.getText().toString().contains(i == 0 ? "Lake" : i == 3 ? "Zoo" : title));
                    assertTrue("its kind is under the name: " + meta.getText(), meta.getText().toString().endsWith("Canada"));
                    assertEquals("the badge itself is cut: " + told[i], 0, badge.getLayout().getEllipsisCount(0));
                    assertTrue("too little room for the name: " + name.getWidth() / dp, name.getWidth() >= 99 * dp || name.getWidth() >= name.getLayout().getLineWidth(0));
                }
                assertEquals("beside a short title", kind + "  │  1080p", told[0]);
                // The badge goes before a long name (owner, 2026-12-31: "have the badges take precedence").
                assertEquals("beside a long one", kind + "  │  1080p", told[1]);
                assertEquals("a short kind stays whole", "News  │  1080p", told[2]);
                assertEquals("without a kind", "1080p", told[3]);
            });
        } finally {
            details.run();
        }
    }

    /** A badge is only cut where told whole it would leave the name less than its 100 dp: it was, for the width of a "…", a little before (review of 2026-12-31). */
    @Test
    public void aBadgeIsNotCutWhileTheNameHasItsRoom() {
        Runnable details = Reach.badge("category,quality");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                List<Channel> made = new ArrayList<>();
                for (String more : new String[]{"", "ii", "iiii", "iiiiii", "iiiiiiii", "iiiiiiiiii", "iiiiiiiiiiii"}) { // each a few dp wider
                    Channel c = new Channel(false, "made" + made.size(), "The Great Outdoors and Wildlife Channel of the North " + made.size());
                    c.tags = "Documentary / Entertainment" + more;
                    c.sources.add(new Channel.Source("https://tv.example/" + made.size() + ".m3u8", null, null, "1080p", null, false));
                    made.add(c);
                }
                Reach.call(a, "setResults", new ArrayList<Group>(), made, "");
            });
            assertTrue("the rows never came", Reach.waitFor(scenario, a -> Reach.channelList(a).getChildCount() >= 6 && Reach.channelList(a).getChildAt(5).getWidth() > 0
                    && !Reach.channelList(a).isLayoutRequested()));
            scenario.onActivity(a -> {
                float least = 100 * a.getResources().getDisplayMetrics().density;
                int whole = 0, cut = 0;
                for (int i = 0; i < 6; i++) {
                    Object row = Reach.channelList(a).getChildAt(i).getTag();
                    TextView name = (TextView) Reach.field(row, "name"), badge = (TextView) Reach.field(row, "badge");
                    String kind = Reach.shown(a).get(i).tags, told = badge.getText().toString().split("  │")[0];
                    if (told.equals(kind)) {
                        whole++;
                        continue;
                    }
                    cut++;
                    float left = name.getWidth() - (badge.getPaint().measureText(kind) - badge.getPaint().measureText(told));
                    assertTrue(told + " though whole it leaves the name " + left + " px of " + least, left < least + 2);
                }
                assertTrue("whole: " + whole + ", cut: " + cut, whole > 0 && cut > 0);
            });
        } finally {
            details.run();
        }
    }

    /** A channel in many qualities keeps its name (found 2026-12-30: five of them, 24 streams and the flag left "Bloomberg Television" one letter). */
    @Test
    public void manyQualitiesLeaveTheNameItsRoom() {
        Runnable details = Reach.badge("category,flag,streams,quality,group,-new,lock");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                List<Channel> made = new ArrayList<>();
                for (String[] one : new String[][]{{"The World Business Television", "2160p,1080p,720p,576p,270p"}, {"Zoo", "1080p,720p"}}) {
                    Channel c = new Channel(false, "made" + made.size(), one[0]);
                    c.country = "US";
                    c.countryName = "United States";
                    c.tags = "Business";
                    for (String quality : one[1].split(",")) c.sources.add(new Channel.Source("https://tv.example/" + made.size() + quality, null, null, quality, null, false));
                    made.add(c);
                }
                Reach.call(a, "setResults", new ArrayList<Group>(), made, "");
            });
            assertTrue("the rows never came", Reach.waitFor(scenario, a -> Reach.channelList(a).getChildCount() == 2 && Reach.channelList(a).getChildAt(1).getWidth() > 0
                    && !Reach.channelList(a).isLayoutRequested()));
            scenario.onActivity(a -> {
                Object many = Reach.channelList(a).getChildAt(0).getTag(), few = Reach.channelList(a).getChildAt(1).getTag();
                assertEquals("Business  │  🇺🇸  📡 5  │  2160p +4", ((TextView) Reach.field(many, "badge")).getText().toString());
                float dp = a.getResources().getDisplayMetrics().density;
                assertTrue("room for the name: " + ((TextView) Reach.field(many, "name")).getWidth() / dp, ((TextView) Reach.field(many, "name")).getWidth() >= 99 * dp);
                assertEquals("where there is room all are told", "Business  │  🇺🇸  📡 2  │  1080p / 720p", ((TextView) Reach.field(few, "badge")).getText().toString());
            });
        } finally {
            details.run();
        }
    }

    /**
     * Owner (2026-12-30): "are these small tags going to work with translations". In every menu language, with the kinds
     * that are widest there: one kind is told whole beside a long name (owner, 2026-12-31: "have the badges take precedence"),
     * two are whole or cut with "…" where one can still recognize them, never at the line between two, and with all else a
     * badge can hold the name has its room; no letters are cut at the top or bottom.
     */
    @Test
    public void theBadgeHasRoomForItsKindInEveryMenuLanguage() {
        Runnable details = Reach.badge("category,quality,group,lock");
        String title = "The Great Outdoors and Wildlife Channel of the North";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            StringBuilder wrong = new StringBuilder();
            for (String lang : I18n.CODES) {
                if (lang.equals("auto")) continue;
                assertTrue("no channels to look at", Reach.waitFor(scenario, a -> !Reach.channelHolders(a).isEmpty())); // the list may still load
                scenario.onActivity(a -> {
                    I18n.set(lang);
                    TextView any = (TextView) Reach.field(Reach.channelHolders(a).values().iterator().next(), "badge");
                    List<String> kinds = new ArrayList<>();
                    for (String kind : I18n.CATEGORIES) kinds.add(I18n.t(kind));
                    I18n.set("en"); // what is made below has the words of that language, as a list made in it has
                    java.util.Collections.sort(kinds, (x, y) -> Float.compare(any.getPaint().measureText(y), any.getPaint().measureText(x)));
                    String one = kinds.get(0), two = one + " / " + kinds.get(1);
                    List<Channel> made = new ArrayList<>();
                    for (String[] row : new String[][]{{"A Lake", two, "1080p"}, {"B " + title, one, "1080p"}, {"C " + title, two, "1080p"}, {"D " + title, two, "1080p,720p,480p"}}) {
                        Channel c = new Channel(false, "made" + made.size(), row[0]);
                        c.country = "CA";
                        c.countryName = "Canada";
                        c.tags = row[1];
                        for (String quality : row[2].split(",")) c.sources.add(new Channel.Source("https://tv.example/" + lang + made.size() + quality, null, null, quality, null, made.size() == 3));
                        made.add(c);
                    }
                    Reach.call(a, "setResults", new ArrayList<Group>(), made, "");
                });
                assertTrue(lang + ": the rows never came", Reach.waitFor(scenario, a -> Reach.channelList(a).getChildCount() == 4 && !Reach.channelList(a).isLayoutRequested()
                        && Reach.channelList(a).getChildAt(3).getWidth() > 0));
                scenario.onActivity(a -> {
                    float dp = a.getResources().getDisplayMetrics().density;
                    for (int i = 0; i < 4; i++) {
                        Object row = Reach.channelList(a).getChildAt(i).getTag();
                        TextView name = (TextView) Reach.field(row, "name"), badge = (TextView) Reach.field(row, "badge");
                        String kind = Reach.shown(a).get(i).tags, told = badge.getText().toString().split("  ")[0];
                        String what = "\n" + lang + " \"" + badge.getText() + "\" beside " + Math.round(name.getWidth() / dp) + " dp of name: ";
                        android.util.Log.i("BadgeRoom", what);
                        if (badge.getLayout().getEllipsisCount(0) > 0) wrong.append(what).append("the badge itself is cut");
                        if (badge.getHeight() - badge.getPaddingTop() - badge.getPaddingBottom() < badge.getLayout().getHeight()) wrong.append(what).append("cut at the top or bottom");
                        if (i == 0 && (!told.startsWith(kind.split(" / ")[0]) || name.getLayout().getLineWidth(0) > name.getWidth())) wrong.append(what).append("not whole beside a short name");
                        if (told.endsWith("/…") || told.endsWith(" …")) wrong.append(what).append("cut between two kinds");
                        if (i > 0 && !told.equals(kind) && (!told.endsWith("…") || told.length() < 4)) wrong.append(what).append("not to be recognized");
                        if (i == 1 && !told.equals(kind)) wrong.append(what).append("one kind cut short");
                        if (i > 0 && name.getWidth() < 99 * dp) wrong.append(what).append("too little room for the name");
                    }
                });
            }
            assertEquals("", wrong.toString());
        } finally {
            I18n.set("en");
            details.run();
        }
    }

    /** Settings has its icon and name over its sections, level with the open section's; in the rail its icon alone (owner, 2026-12-29). */
    @Test
    public void settingsHasItsTitleOverItsSections() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            assertTrue("Settings never laid out", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "settingsTitle")).getHeight() > 0
                    && ((View) Reach.field(a, "settingsNav")).hasFocus()));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                TextView title = (TextView) Reach.field(a, "settingsTitle");
                float dp = a.getResources().getDisplayMetrics().density;
                assertTrue("open: " + title.getText(), title.isShown() && title.getText().toString().endsWith("  Settings"));
                TextView section = (TextView) ((ViewGroup) ((List<?>) Reach.field(a, "settingsSections")).get(0)).getChildAt(0);
                assertEquals("as large as the section's", section.getTextSize(), title.getTextSize(), 0);
                assertEquals("level with the section's", baseline(section), baseline(title), 2 * dp);
                assertEquals("cut short", 0, title.getLayout().getEllipsisCount(0));
                View first = (View) ((List<?>) Reach.field(a, "settingsNavItems")).get(0);
                assertTrue("it lies on the sections", topOnScreen(title) + title.getHeight() <= topOnScreen(first));
            });
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_CENTER); // into the section: the list folds to its icons
            assertTrue("folded it should be its icon alone", Reach.waitFor(scenario, a -> !((TextView) Reach.field(a, "settingsTitle")).getText().toString().contains("Settings")));
        }
    }

    private static int topOnScreen(View v) {
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        return at[1];
    }

    /**
     * Owner (2026-12-30): "something around the preview box to make it not look so flat", "rounded",
     * and "remove the blue glow behind the preview frame too". The frame goes right around the preview, in the lists and in the Guide alike, and covers the picture's
     * square corners; it isn't there in full screen, under a page, or between multi-view's streams.
     */
    @Test
    public void thePreviewHasARoundedFrameWithNoGlowBehindIt() {
        Runnable plays = Reach.keepPlays();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no frame on the lists", Reach.waitFor(scenario, ModernLookTest::framed));
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                aroundThe(a, "previewSlot", dp);
                View frame = (View) Reach.field(a, "previewFrame"), root = (View) Reach.field(a, "root");
                Bitmap ring = Bitmap.createBitmap(frame.getWidth(), frame.getHeight(), Bitmap.Config.ARGB_8888);
                frame.draw(new android.graphics.Canvas(ring));
                int in = Math.round(7 * dp), mid = ring.getWidth() / 2, low = ring.getHeight();
                assertEquals("the picture's corner is covered", 255, Color.alpha(ring.getPixel(in, in)));
                assertEquals("and the one across", 255, Color.alpha(ring.getPixel(ring.getWidth() - in - 1, low - in - 1)));
                assertEquals("the picture isn't, at its edge", 0, Color.alpha(ring.getPixel(mid, in + 1)));
                assertEquals("nor in its middle", 0, Color.alpha(ring.getPixel(mid, low / 2)));
                assertEquals("the frame's own corners are round", 0, Color.alpha(ring.getPixel(1, 1)));
                assertTrue("light on its upper edge", Reach.luma(ring.getPixel(mid, 0)) > Reach.luma(ring.getPixel(mid, low - 1)) + 60);

                Bitmap page = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
                root.getBackground().draw(new android.graphics.Canvas(page));
                android.graphics.Rect at = Reach.place(frame);
                int near = Math.round(4 * dp);
                int[][] around = {{at.centerX(), at.bottom + near}, {at.centerX(), at.top - near}, {at.right + near, at.centerY()}, {at.left - near, at.centerY()}, {at.centerX(), at.centerY()}};
                for (int[] p : around) assertEquals("a glow around the frame", Palette.BG, page.getPixel(p[0], p[1])); // owner, 2026-12-30: "remove the blue glow behind the preview frame too"
                Reach.call(a, "showSettings");
            });
            assertTrue("a frame under Settings", Reach.waitFor(scenario, a -> !framed(a) && ((View) Reach.field(a, "settingsOverlay")).isShown()));
            scenario.onActivity(Reach::closeSettings);
            assertTrue("none after Settings", Reach.waitFor(scenario, ModernLookTest::framed));
            Reach.openGuide(scenario);
            assertTrue("no frame in the Guide", Reach.waitFor(scenario, a -> framed(a) && !((View) Reach.field(a, "guidePage")).isLayoutRequested()));
            scenario.onActivity(a -> {
                aroundThe(a, "guideSlot", a.getResources().getDisplayMetrics().density);
                Reach.call(a, "hideGuide");
            });
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            assertTrue("a frame in full screen", Reach.waitFor(scenario, a -> !framed(a)));
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", two, 1));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> {
                View root = (View) Reach.field(a, "root");
                Bitmap page = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
                root.getBackground().draw(new android.graphics.Canvas(page));
                assertEquals("a glow between the streams", Palette.BG, page.getPixel(root.getWidth() * 3 / 4, root.getHeight() / 3));
                assertFalse("a frame over the streams", framed(a));
                Reach.call(a, "exitSplitScreen", true);
            });
            Reach.exitFullScreen(scenario);
            assertTrue("none after full screen", Reach.waitFor(scenario, ModernLookTest::framed));
        } finally {
            plays.run();
        }
    }

    /** Owner (2026-12-30): "make the filter rows all the same height": wherever there is one, its tiles and an open search box included, in a language with tall letters too. */
    @Test
    public void everyRowOfFiltersAndTabsIsAsHigh() {
        Runnable plays = Reach.keepPlays(), language = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        try {
            for (String lang : new String[]{"en", "th"}) {
                Reach.prefs("worldtv").edit().putString("set_lang", lang).commit();
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    Reach.tv(scenario);
                    trays(scenario, lang + ", Search & browse", 1);
                    scenario.onActivity(a -> Reach.call(Reach.field(a, "browsePill"), "open", true));
                    trays(scenario, lang + ", its search box", 1);
                    scenario.onActivity(a -> Reach.call(a, "showGlobe"));
                    trays(scenario, lang + ", the globe", 1);
                    // Too wide for its card with ✕ in it and a name shown: its tiles went flat then (found 2026-12-30).
                    scenario.onActivity(a -> {
                        Reach.set(a, "browseCategory", "documentary");
                        Reach.call(a, "fillGlobeFilters");
                        Reach.call(a, "focusGlobeFilters");
                        assertTrue("a filter has the highlight", ((View) Reach.field(a, "globeFilterRow")).hasFocus());
                    });
                    int chips = Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildCount());
                    assertTrue("filters: " + chips, chips >= 5);
                    for (int i = 0; i < chips; i++) {
                        int at = i;
                        scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(at).requestFocus());
                        android.os.SystemClock.sleep(300); // laid out with its name
                        trays(scenario, lang + ", the globe's filters with one in use, highlight on " + i, 1);
                    }
                    scenario.onActivity(a -> Reach.set(a, "browseCategory", null));
                    Reach.openGuide(scenario);
                    trays(scenario, lang + ", the Guide", 1);
                    scenario.onActivity(a -> Reach.call(a, "hideGuide"));
                    Reach.playFullScreen(scenario, 1);
                    scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
                    trays(scenario, lang + ", Change channel", 2); // its tabs, and its search and filters
                    scenario.onActivity(a -> Reach.call(a, "hideSplitPicker"));
                    Reach.exitFullScreen(scenario);
                }
            }
        } finally {
            language.run();
            plays.run();
        }
    }

    private static void trays(ActivityScenario<MainActivity> scenario, String where, int least) {
        String[] found = {""};
        boolean good = Reach.waitFor(scenario, a -> {
            List<View> trays = new java.util.ArrayList<>();
            find((View) Reach.field(a, "root"), trays);
            StringBuilder wrong = new StringBuilder();
            float dp = a.getResources().getDisplayMetrics().density;
            int laid = 0;
            for (View tray : trays) {
                if (tray.isLayoutRequested()) continue;
                laid++;
                if (Math.abs(tray.getHeight() - 42 * dp) > 1) wrong.append(" a row of ").append(tray.getHeight() / dp);
                java.util.ArrayList<View> in = new java.util.ArrayList<>();
                tray.addFocusables(in, View.FOCUS_FORWARD);
                for (View chip : in) if (chip instanceof TextView && Math.abs(chip.getHeight() - 36 * dp) > 1) wrong.append(" a tile of ").append(chip.getHeight() / dp);
            }
            found[0] = laid + " rows," + wrong;
            return laid >= least && wrong.length() == 0;
        }, 30_000);
        assertTrue(where + ": " + found[0], good);
    }

    /** The rows of filters and tabs on screen. */
    private static void find(View v, List<View> trays) {
        if (!v.isShown() || !(v instanceof android.view.ViewGroup)) return;
        if (v.getClass().getSimpleName().equals("Tray") && ((android.view.ViewGroup) v).getChildCount() > 0) trays.add(v);
        for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) find(((android.view.ViewGroup) v).getChildAt(i), trays);
    }

    /** Owner (2026-12-30): "apply the same frame to the preview everywhere the preview is shown": each entry of the menu, in TV and Radio, and with two streams in it. */
    @Test
    public void thePreviewHasItsFrameOnEveryPage() {
        Runnable plays = Reach.keepPlays();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            for (boolean radio : new boolean[]{false, true}) {
                scenario.onActivity(a -> Reach.call(a, "switchMode", radio));
                assertTrue("the menu", Reach.waitFor(scenario, a -> !((List<?>) Reach.field(a, "groups")).isEmpty()));
                int entries = Reach.read(scenario, a -> ((List<?>) Reach.field(a, "groups")).size());
                assertTrue("entries: " + entries, entries >= 4);
                for (int i = 0; i < entries; i++) {
                    int at = i;
                    scenario.onActivity(a -> Reach.call(a, "openGroup", ((List<?>) Reach.field(a, "groups")).get(at)));
                    assertTrue((radio ? "Radio" : "TV") + ", entry " + i, Reach.waitFor(scenario, a -> framed(a) && ((View) Reach.field(a, "previewSlot")).isShown()));
                    scenario.onActivity(a -> aroundThe(a, "previewSlot", a.getResources().getDisplayMetrics().density));
                }
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", two, 1));
            assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2));
            Reach.exitFullScreen(scenario);
            assertTrue("two streams in the preview", Reach.waitFor(scenario, a -> framed(a) && (int) Reach.field(a, "splitCount") == 2));
            scenario.onActivity(a -> {
                aroundThe(a, "previewSlot", a.getResources().getDisplayMetrics().density);
                Reach.call(a, "exitSplitScreen", true);
            });
        } finally {
            plays.run();
        }
    }

    private static boolean framed(MainActivity a) {
        View frame = (View) Reach.field(a, "previewFrame");
        return frame.isShown() && frame.getWidth() > 0;
    }

    private static void aroundThe(MainActivity a, String slot, float dp) {
        android.graphics.Rect picture = Reach.place((View) Reach.field(a, slot)), frame = Reach.place((View) Reach.field(a, "previewFrame"));
        picture.inset(-Math.round(7 * dp), -Math.round(7 * dp));
        assertEquals("around the " + slot, picture, frame);
        android.view.ViewGroup root = (android.view.ViewGroup) Reach.field(a, "root");
        for (Object pane : (Object[]) Reach.field(a, "panes")) {
            assertTrue("over the picture", root.indexOfChild((View) Reach.field(pane, "box")) < root.indexOfChild((View) Reach.field(a, "previewFrame")));
        }
    }

    private static int baseline(TextView v) {
        return topOnScreen(v) + v.getBaseline();
    }

    private static int leftOnScreen(View v) {
        int[] at = new int[2];
        v.getLocationOnScreen(at);
        return at[0];
    }

    /** The first channel on screen whose streams have a quality, or -1. */
    private static int qualityRow(MainActivity a) {
        for (int at : Reach.channelHolders(a).keySet()) {
            if (at < Reach.shown(a).size() && !Reach.shown(a).get(at).qualities().isEmpty()) return at;
        }
        return -1;
    }

    /** Found 2026-12-31: with "stations" in the count, "loading more…" after it cut the title short in Greek, Portuguese and others. */
    @Test
    public void loadingMoreIsSaidOnlyWhereTheTitleKeepsItsRoom() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.open(scenario, Group.SEARCH);
            assertTrue("no channels", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 100));
            scenario.onActivity(a -> {
                TextView title = (TextView) Reach.field(a, "middleTitle"), count = (TextView) Reach.field(a, "middleCount");
                Reach.call(a, "showCountBeside", title, count, "300 stations", true);
                assertEquals("300 stations  ·  loading more…", count.getText().toString().replace('\u00A0', ' '));
                Reach.call(a, "showCountBeside", title, count, "300 stations", false);
                assertEquals("300 stations", count.getText().toString());
                String most = "69999 of 69999 stations in a language with long words";
                Reach.call(a, "showCountBeside", title, count, most, true);
                assertEquals(most, count.getText().toString());
                Reach.call(a, "updateCount");
            });
        }
    }

    /** In every menu language a page's title is whole beside the longest place in a list there is (owner, 2026-12-30). */
    @Test
    public void everyTitleIsWholeBesideItsCount() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                StringBuilder wide = new StringBuilder();
                int looked = 0;
                try {
                    for (String lang : I18n.CODES) {
                        I18n.set(lang);
                        for (String[] page : new String[][]{{"middleTitle", "middleCount", "Search & browse", "Popular worldwide", "Groups", "My channels", "My stations", "Recent"}}) {
                            TextView title = (TextView) Reach.field(a, page[0]), count = (TextView) Reach.field(a, page[1]);
                            int room = ((View) title.getParent()).getWidth();
                            assertTrue(page[0] + " isn't laid out", room > 200 * dp);
                            float badge = Math.max(count.getPaint().measureText(I18n.f("%1$d of %2$d channels", 14999, 14999)),
                                    count.getPaint().measureText(I18n.f("%1$d of %2$d stations", 89999, 89999))) + count.getPaddingLeft() + count.getPaddingRight();
                            for (int i = 2; i < page.length; i++) {
                                float words = title.getPaint().measureText("    " + I18n.t(page[i])) + 26 * dp; // its icon
                                looked++;
                                if (words + badge + 8 * dp > room) wide.append("\n").append(lang).append(": ").append(I18n.t(page[i])).append(" ").append(Math.round(words + badge)).append(" of ").append(room);
                            }
                        }
                    }
                } finally {
                    I18n.set(Reach.prefs("worldtv").getString("set_lang", "auto"));
                }
                assertTrue("languages", looked >= 14 * 6);
                assertEquals("", wide.toString());
            });
        }
    }

    /** A count stands on its title's line, on every page and in the pop-up (owner, 2026-12-30: "so it looks like they are on the same line as the title. they look higher"). */
    @Test
    public void everyCountStandsOnItsTitlesLine() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                for (String field : new String[]{"middleCount", "guideCount", "splitPickerCount"}) {
                    TextView count = (TextView) Reach.field(a, field);
                    ViewGroup row = (ViewGroup) count.getParent();
                    TextView title = (TextView) row.getChildAt(0);
                    CharSequence said = count.getText(), named = title.getText();
                    int seen = count.getVisibility();
                    count.setText("3 of 877 channels");
                    count.setVisibility(View.VISIBLE);
                    if (named.length() == 0) title.setText("🇫🇷  France");
                    row.measure(View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
                    assertTrue(field + " isn't the smaller one", count.getTextSize() < title.getTextSize());
                    assertEquals(field, title.getTop() + title.getBaseline(), count.getTop() + count.getBaseline());
                    assertTrue(field + " is cut off below", count.getBottom() <= row.getHeight() && count.getTop() >= 0);
                    count.setText(said);
                    count.setVisibility(seen);
                    title.setText(named);
                }
            });
        }
    }

    /**
     * A short message is said in the app's own blue note, never in Android's grey one (owner, 2026-12-30: "make its style mesh with
     * the app's"): clear of the keys on a page, in full screen too, without the spinner of what is being updated meanwhile,
     * which comes back after it; and it goes on in a screen built anew.
     */
    @Test
    public void aShortMessageIsSaidInTheAppsOwnNote() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            say(scenario, "The Travel, Nature, Animals and Cooking Channel of the Northern Islands  ·  Added to Everything I like to watch in the evening", "hintsView");
            say(scenario, "Food · Added to Cooking", "hintsView");
            scenario.onActivity(a -> {
                android.view.ViewGroup note = (android.view.ViewGroup) Reach.field(a, "busy");
                assertEquals("its colour", Palette.PILL_ON, ((android.graphics.drawable.GradientDrawable) note.getBackground()).getColor().getDefaultColor());
                ((BusyNote) (View) note).start("test", "Working…");
                assertEquals("the message stays", "Food · Added to Cooking", ((TextView) note.getChildAt(1)).getText().toString());
                assertEquals("with a spinner", View.GONE, note.getChildAt(0).getVisibility());
            });
            assertTrue("the work never came back", Reach.waitFor(scenario, a -> {
                android.view.ViewGroup note = (android.view.ViewGroup) Reach.field(a, "busy");
                return ((TextView) note.getChildAt(1)).getText().toString().equals("Working…") && note.getChildAt(0).getVisibility() == View.VISIBLE;
            }, BusyNote.SAY_MS + 3_000));
            scenario.onActivity(a -> ((BusyNote) Reach.field(a, "busy")).done("test"));
            assertTrue("it stayed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "busy")).getVisibility() == View.GONE, 3_000));

            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            assertTrue("no Settings", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "settingsShowing"), 5_000));
            say(scenario, "Recent searches cleared", "settingsKeys");
            scenario.onActivity(a -> Reach.call(a, "closePage"));

            scenario.onActivity(a -> Reach.call(a, "toast", "Backup restored"));
            // Looked at as the new screen comes up: a slow TV is done building it only when the message has had its time.
            List<Object> said = new java.util.concurrent.CopyOnWriteArrayList<>();
            androidx.test.runner.lifecycle.ActivityLifecycleCallback look = (activity, stage) -> {
                if (activity instanceof MainActivity && stage == androidx.test.runner.lifecycle.Stage.RESUMED) said.add(String.valueOf(Reach.field(Reach.field(activity, "busy"), "said")));
            };
            scenario.onActivity(a -> androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().addLifecycleCallback(look));
            scenario.recreate();
            scenario.onActivity(a -> androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance().removeLifecycleCallback(look));
            assertEquals("gone with the screen", java.util.Collections.singletonList("Backup restored"), said);
            assertTrue("it stayed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "busy")).getVisibility() == View.GONE, 6_000));

            Reach.playFullScreen(scenario, 1);
            scenario.onActivity(a -> ((BusyNote) Reach.field(a, "busy")).start("test", "Working…"));
            say(scenario, "Sleep timer: 30 min", null);
            // Work it doesn't tell of in full screen isn't told of either while the message goes.
            assertTrue("it told of work over full screen", Reach.waitFor(scenario, a -> {
                android.view.ViewGroup note = (android.view.ViewGroup) Reach.field(a, "busy");
                assertEquals("Sleep timer: 30 min", ((TextView) note.getChildAt(1)).getText().toString());
                assertEquals(View.GONE, note.getChildAt(0).getVisibility());
                return note.getVisibility() == View.GONE;
            }, 6_000));
            scenario.onActivity(a -> ((BusyNote) Reach.field(a, "busy")).done("test"));
            assertTrue("it stayed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "busy")).getVisibility() == View.GONE, 6_000));
            scenario.onActivity(PanePlayers::stop);
        }
    }

    /** Says it: up at once, whole on the screen, and not over the page's keys. */
    private static void say(ActivityScenario<MainActivity> scenario, String message, String keys) {
        scenario.onActivity(a -> Reach.call(a, "toast", message));
        assertTrue("it never showed: " + message, Reach.waitFor(scenario, a -> ((View) Reach.field(a, "busy")).isShown() && ((View) Reach.field(a, "busy")).getAlpha() == 1, 2_000));
        scenario.onActivity(a -> {
            android.view.ViewGroup note = (android.view.ViewGroup) Reach.field(a, "busy");
            assertEquals(message, ((TextView) note.getChildAt(1)).getText().toString());
            android.graphics.Rect at = new android.graphics.Rect(), all = new android.graphics.Rect(), hints = new android.graphics.Rect();
            assertTrue(note.getGlobalVisibleRect(at));
            ((View) Reach.field(a, "root")).getGlobalVisibleRect(all);
            assertEquals("cut off", note.getHeight(), at.height());
            assertTrue("at the screen's edge: " + at, at.bottom < all.bottom - 10 && at.left > 10);
            if (keys != null) {
                assertTrue(((View) Reach.field(a, keys)).getGlobalVisibleRect(hints));
                assertFalse(message + " lies on the keys: " + at + " " + hints, android.graphics.Rect.intersects(at, hints));
            }
        });
    }
}
