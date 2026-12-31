package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

/**
 * The left pane: the TV / Radio switch is its top, with nothing above it to land on.
 * The left menu reads as easily as the rest of the browse screen: its entries are as large as Settings' section
 * list and no smaller than the channel names beside them, and every entry still fits on the screen without scrolling.
 */
@RunWith(AndroidJUnit4.class)
public class LeftMenuTest {

    /** Start on the browse screen: an earlier test may have left WorldTV in the Guide, which it would reopen over the menu. */
    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    @Test
    public void leftMenuEntriesAreAsLargeAsSettingsAndChannelNamesAndAllFit() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, "the TV menu and channels never loaded", a -> channelName(a) != null,
                    "the left menu never laid out", a -> Reach.leftMenu(a).isShown() && Reach.leftMenu(a).getChildCount() > 0 && Reach.leftMenu(a).getChildAt(0).getHeight() > 0);

            AtomicReference<Float> menuSize = new AtomicReference<>(), channelSize = new AtomicReference<>();
            AtomicReference<String> fit = new AtomicReference<>();
            scenario.onActivity(a -> {
                menuSize.set(label(Reach.leftMenu(a).getChildAt(0)).getTextSize());
                channelSize.set(channelName(a).getTextSize());
                fit.set(fits(Reach.leftMenu(a)));
            });
            assertEquals("every TV menu entry should show without scrolling", "fits", fit.get());
            // Radio has as many entries (Popular worldwide for the Guide): they fit too.
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the radio menu never loaded", Reach.waitFor(scenario, a -> {
                ListView m = Reach.leftMenu(a);
                return m.getCount() > 0 && ((Group) m.getItemAtPosition(1)).type == Group.POPULAR && m.getChildCount() > 0;
            }));
            SystemClock.sleep(500);
            scenario.onActivity(a -> fit.set(fits(Reach.leftMenu(a))));
            assertEquals("every radio menu entry should show without scrolling", "fits", fit.get());
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            assertTrue("menu entries (" + menuSize.get() + " px) are smaller than channel names (" + channelSize.get() + " px)",
                    menuSize.get() >= channelSize.get());

            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            AtomicReference<Float> settingsSize = new AtomicReference<>();
            scenario.onActivity(a -> settingsSize.set(nav(a).get(0).getTextSize()));
            assertEquals("the left menu and Settings' section list should use one text size",
                    settingsSize.get(), menuSize.get(), 0.01f);
        }
    }

    @Test
    public void theTvRadioSwitchIsTheTopOfTheLeftPane() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, "the TV menu never loaded", a -> true, "the left menu never took the highlight", a -> Reach.leftMenu(a).hasFocus());

            AtomicReference<String> above = new AtomicReference<>();
            scenario.onActivity(a -> {
                View tv = (View) Reach.field(a, "modeTv");
                int[] at = new int[2];
                tv.getLocationOnScreen(at);
                int switchTop = at[1];
                ArrayList<View> landing = new ArrayList<>();
                ((View) Reach.field(a, "leftPane")).addFocusables(landing, View.FOCUS_UP);
                StringBuilder found = new StringBuilder();
                for (View v : landing) {
                    v.getLocationOnScreen(at);
                    if (at[1] + v.getHeight() <= switchTop) found.append(v).append(' ');
                }
                above.set(found.toString());
                tv.requestFocus();
            });
            assertEquals("nothing above the TV / Radio switch should take the highlight", "", above.get());

            press(scenario, KeyEvent.KEYCODE_DPAD_UP);
            AtomicReference<String> focus = new AtomicReference<>();
            scenario.onActivity(a -> focus.set(a.getCurrentFocus() == Reach.field(a, "modeTv") ? "switch" : String.valueOf(a.getCurrentFocus())));
            assertEquals("▲ on the switch should stay on it", "switch", focus.get());

            press(scenario, KeyEvent.KEYCODE_DPAD_DOWN);
            scenario.onActivity(a -> focus.set(Reach.leftMenu(a).hasFocus() ? "menu" : String.valueOf(a.getCurrentFocus())));
            assertEquals("▼ on the switch should go back to the menu", "menu", focus.get());
        }
    }

    @Test
    public void theMenuNamesLineUpAfterTheirIcons() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, "the TV menu never loaded", a -> true, "the left menu never laid out",
                    a -> Reach.leftMenu(a).getChildCount() == Reach.leftMenu(a).getCount() && label(Reach.leftMenu(a).getChildAt(0)).getLayout() != null);
            AtomicReference<String> starts = new AtomicReference<>();
            scenario.onActivity(a -> {
                List<TextView> labels = new ArrayList<>();
                for (int i = 0; i < Reach.leftMenu(a).getChildCount(); i++) labels.add(label(Reach.leftMenu(a).getChildAt(i)));
                starts.set(lineUp(labels));
            });
            assertEquals("every menu name should start at the same place", "lined up", starts.get());
        }
    }

    @Test
    public void theSettingsSectionNamesLineUpAfterTheirIcons() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            waitForSettings(scenario, nav -> nav.get(nav.size() - 1).getLayout() != null);
            AtomicReference<String> starts = new AtomicReference<>();
            scenario.onActivity(a -> {
                starts.set(lineUp(nav(a)));
                Reach.closeSettings(a);
            });
            assertEquals("every Settings section name should start at the same place", "lined up", starts.get());
        }
    }

    /**
     * Owner (2026-12-26): "when going into settings, and then into one of the settings sections, can you collapse
     * the settings menu like the left pane does. make sure that the two panes don't overlap eachother and look weird.
     * Also, can the icons for the two menus line up". In a section's settings the sections are a rail of icons
     * and the settings get the room; BACK from them closes Settings, for the menu alone
     * (2026-12-29: "it should just disappear"). Open or folded, each section's icon is level with what
     * is beside it in the menu: General with the TV / Radio switch (owner, 2026-12-29), the others with an entry.
     */
    @Test
    public void settingsSectionsFoldToARailOfIconsLevelWithTheMenus() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, "the TV menu never loaded", a -> true, "the left menu never laid out",
                    a -> Reach.leftMenu(a).getChildCount() == Reach.leftMenu(a).getCount() && Reach.leftMenu(a).getChildAt(0).getHeight() > 0);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            waitForSettings(scenario, nav -> nav.get(nav.size() - 1).getLayout() != null && nav.get(0).hasFocus());
            String open = Reach.waitForQuiet(() -> Reach.read(scenario, LeftMenuTest::settingsPanes), 300, 5000);
            assertTrue("open, the sections say their names: " + open, open.contains("names") && !open.contains("icons only"));
            assertTrue("open: " + open, open.endsWith("in a row, level"));

            Rect settings = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "settingsScroll")));
            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // into the section's settings
            assertTrue("the highlight never went into the section", Reach.waitFor(scenario, a -> a.getCurrentFocus() != null && !nav(a).contains(a.getCurrentFocus())));
            String inside = Reach.waitForQuiet(() -> Reach.read(scenario, LeftMenuTest::settingsPanes), 300, 5000);
            assertTrue("in a section the sections show their icons alone: " + inside, inside.contains("icons only") && inside.endsWith("in a row, level"));
            Rect wider = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "settingsScroll")));
            assertTrue("the settings didn't get the room: " + wider + " after " + settings, wider.left < settings.left && wider.right == settings.right);

            Reach.press(KeyEvent.KEYCODE_BACK); // back to the sections
            assertTrue("the highlight never came back to the sections", Reach.waitFor(scenario, a -> nav(a).contains(a.getCurrentFocus())));
            assertEquals("open again as before", open, Reach.waitForQuiet(() -> Reach.read(scenario, LeftMenuTest::settingsPanes), 300, 5000));
            Reach.press(KeyEvent.KEYCODE_BACK); // to the menu
            assertTrue("BACK should open the menu", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "leftCollapsed")));
            assertFalse("Settings is still there", Reach.read(scenario, a -> ((View) Reach.field(a, "settingsOverlay")).isShown()));

            Reach.press(KeyEvent.KEYCODE_DPAD_CENTER); // into Settings again
            assertTrue("OK should close the menu", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
            assertEquals("open again as before", open, Reach.waitForQuiet(() -> Reach.read(scenario, LeftMenuTest::settingsPanes), 300, 5000));
            scenario.onActivity(a -> Reach.closeSettings(a));
        }
    }

    /**
     * Owner (2026-12-29): more room between the logo, the TV / Radio switch and Search & browse than between the
     * entries, which are all equally far apart; Settings' icons stand level with the menu's, one for one.
     */
    @Test
    public void theSwitchHasMoreRoomAndTheIconsOfBothPanesAreLevel() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            waitForSettings(scenario, nav -> nav.get(nav.size() - 1).getLayout() != null && nav.get(0).hasFocus());
            List<List<Integer>> at = Reach.waitForQuiet(() -> Reach.read(scenario, a -> {
                List<Integer> menu = new java.util.ArrayList<>(), sections = new java.util.ArrayList<>();
                menu.add(Reach.place(((ViewGroup) Reach.field(a, "menuHeader")).getChildAt(0)).centerY());
                menu.add(Reach.place((View) Reach.field(a, "modeTv")).centerY());
                ListView list = Reach.leftMenu(a);
                for (int i = 0; i < list.getChildCount(); i++) menu.add(Reach.place(list.getChildAt(i)).centerY());
                for (TextView item : nav(a)) sections.add(Reach.place(item).centerY());
                return java.util.Arrays.asList(menu, sections);
            }), 300, 5000);
            List<Integer> menu = at.get(0), sections = at.get(1);
            int entries = menu.get(3) - menu.get(2);
            for (int i = 3; i < menu.size(); i++) assertEquals("the entries: " + menu, entries, menu.get(i) - menu.get(i - 1), 1);
            assertTrue("the logo and the switch: " + menu, menu.get(1) - menu.get(0) > entries);
            assertEquals("the switch as far from the first entry as the entries are apart: " + menu, entries, menu.get(2) - menu.get(1), 1);
            for (int i = 0; i < sections.size(); i++) assertEquals("section " + i + " of " + sections + " beside " + menu, menu.get(i + 1), sections.get(i), 2);
        }
    }

    /**
     * How the menu's rail, Settings' sections and the settings stand: whether the sections show names or icons only,
     * then "in a row, level" when each pane starts where the one before ends and every section's icon is at the
     * height of what is beside it in the menu, the first one the TV / Radio switch (owner, 2026-12-29) and the others
     * an entry each, and in the middle of its rail when folded; else what is wrong.
     */
    private static String settingsPanes(MainActivity a) {
        Rect menu = Reach.place((View) Reach.field(a, "leftPane")), sections = Reach.place((View) Reach.field(a, "settingsSide"));
        Rect settings = Reach.place((View) Reach.field(a, "settingsScroll"));
        List<TextView> nav = nav(a);
        StringBuilder out = new StringBuilder();
        boolean iconsOnly = true, names = true;
        for (TextView item : nav) {
            boolean icon = !item.getText().toString().contains(" ");
            iconsOnly &= icon;
            names &= !icon && item.getText().toString().trim().length() > 4;
        }
        out.append(iconsOnly ? "icons only" : names ? "names" : "a mix of names and icons").append(", ");
        if (menu.right != sections.left) return out + "the sections start at " + sections.left + ", the menu ends at " + menu.right;
        if (settings.left < sections.right) return out + "the settings start at " + settings.left + ", under the sections, which end at " + sections.right;
        if (settings.left - sections.right > menu.width()) return out + "a gap of " + (settings.left - sections.right) + " before the settings";
        ListView list = Reach.leftMenu(a);
        if (list.getChildCount() < nav.size()) return out + "the menu has fewer rows than Settings has sections";
        for (int i = 0; i < nav.size(); i++) {
            TextView entry = i == 0 ? (TextView) Reach.field(a, "modeTv") : label(list.getChildAt(i - 1)), item = nav.get(i);
            int menuY = glyphMiddleY(entry), sectionY = glyphMiddleY(item);
            if (Math.abs(menuY - sectionY) > 1) return out + "section " + i + "'s icon is at " + sectionY + ", the menu's at " + menuY;
            if (iconsOnly) {
                // A name that can scroll is laid out on a very wide line, shown from where it is scrolled to.
                int x = Reach.place(item).left + item.getTotalPaddingLeft() - item.getScrollX()
                        + Math.round((item.getLayout().getLineLeft(0) + item.getLayout().getLineRight(0)) / 2);
                if (Math.abs(x - sections.centerX()) > 1) return out + "section " + i + "'s icon is at " + x + " across, its rail's middle at " + sections.centerX();
            }
        }
        return out + "in a row, level";
    }

    /** The height on screen of the middle of a text's first line, where its icon is. */
    private static int glyphMiddleY(TextView t) {
        return Reach.place(t).top + t.getTotalPaddingTop() + (t.getLayout().getLineTop(0) + t.getLayout().getLineBottom(0)) / 2;
    }

    /** The open menu lies over the page: it has the outline Android draws its shadow by; Settings lies beside it only while it is folded. */
    @Test
    public void theOpenMenuThrowsAShadowAndSettingsLiesBesideTheFoldedOne() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            scenario.onActivity(a -> {
                View menu = (View) Reach.field(a, "leftPane");
                android.graphics.Outline outline = new android.graphics.Outline();
                menu.getBackground().getOutline(outline);
                assertTrue("open, but not raised", menu.getElevation() > 0);
                assertEquals("no shadow is drawn", 1, outline.getAlpha(), 0);
                Reach.call(a, "showSettings");
            });
            waitForSettings(scenario, nav -> nav.get(0).hasFocus());
            scenario.onActivity(a -> {
                View sections = (View) Reach.field(a, "settingsSide"), shade = (View) Reach.field(a, "settingsShade");
                assertTrue("beside the folded menu", sections.isShown() && shade.isShown());
            });
            Reach.press(android.view.KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should open the menu", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "leftCollapsed")));
            assertFalse("Settings is still there", Reach.read(scenario, a -> ((View) Reach.field(a, "settingsOverlay")).isShown()));
        }
    }

    /**
     * With the left menu beside Settings, the two are told apart (owner, 2026-12-18): both are slate, the sections'
     * panel a step lighter than the menu (owner, 2026-12-29), with their names still easy to read.
     */
    @Test
    public void settingsSectionsAreOnALighterPanelBesideTheMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            waitForSettings(scenario, nav -> nav.get(0).getHeight() > 0);
            AtomicReference<int[]> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                View menu = (View) Reach.field(a, "leftPane"), sections = (View) Reach.field(a, "settingsSide");
                assertTrue("the menu and the sections should both be showing", menu.isShown() && sections.isShown());
                seen.set(new int[]{Reach.middle(Reach.drawn(menu.getBackground())), Reach.middle(Reach.drawn(sections.getBackground())),
                        nav(a).get(1).getCurrentTextColor()});
                Reach.closeSettings(a);
            });
            int menu = seen.get()[0], sections = seen.get()[1], name = seen.get()[2];
            String both = "menu " + Integer.toHexString(menu) + ", sections " + Integer.toHexString(sections);
            assertEquals("the panel is see-through: " + both, 255, Color.alpha(sections));
            assertTrue("both should be dark, the panel a step lighter: " + both, Reach.luma(sections) >= Reach.luma(menu) + 6 && Reach.luma(sections) < 40);
            assertTrue("a section's name " + Integer.toHexString(name) + " doesn't stand out on " + Integer.toHexString(sections),
                    Reach.luma(name) - Reach.luma(sections) >= 150);
        }
    }

    /**
     * Settings' section list looks like the left menu: the same text, weight, row height, padding and gap, and the
     * open entry, highlighted, is drawn alike (its shade inside the highlight's ring).
     */
    @Test
    public void theSettingsSectionListLooksLikeTheLeftMenu() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            openMenu(scenario, "the TV menu never loaded", a -> true, "the left menu never laid out",
                    a -> Reach.leftMenu(a).getChildCount() == Reach.leftMenu(a).getCount() && Reach.leftMenu(a).getChildAt(0).getHeight() > 0);
            AtomicReference<String> menuLook = new AtomicReference<>();
            AtomicReference<Bitmap> menuOpenLit = new AtomicReference<>();
            scenario.onActivity(a -> {
                View row = Reach.leftMenu(a).getChildAt(1);
                menuLook.set(look(label(row), row, Reach.leftMenu(a).getDividerHeight()));
                // The open entry while highlighted: the list's highlight behind it, the row's own shade over that.
                menuOpenLit.set(Reach.drawnOver(Reach.leftMenu(a), row.getBackground(), android.R.attr.state_selected, android.R.attr.state_activated));
                Reach.call(a, "showSettings");
            });
            waitForSettings(scenario, nav -> nav.get(1).getHeight() > 0);
            AtomicReference<String> settingsLook = new AtomicReference<>();
            AtomicReference<Bitmap> settingsOpenLit = new AtomicReference<>();
            scenario.onActivity(a -> {
                TextView item = nav(a).get(1);
                settingsLook.set(look(item, item, ((ViewGroup.MarginLayoutParams) item.getLayoutParams()).bottomMargin));
                // The open section while highlighted (a section is open while its entry is highlighted).
                settingsOpenLit.set(Reach.drawn(item.getBackground(),
                        new int[]{android.R.attr.state_focused, android.R.attr.state_activated}));
                Reach.closeSettings(a);
            });
            assertEquals(menuLook.get(), settingsLook.get());
            Bitmap m = menuOpenLit.get(), st = settingsOpenLit.get();
            assertTrue("the open, highlighted entry's middle: menu " + Integer.toHexString(Reach.middle(m))
                    + ", Settings " + Integer.toHexString(Reach.middle(st)), Reach.near(Reach.middle(m), Reach.middle(st)));
            assertTrue("the open, highlighted entry's ring: menu " + Integer.toHexString(Reach.ring(m))
                    + ", Settings " + Integer.toHexString(Reach.ring(st)), Reach.near(Reach.ring(m), Reach.ring(st)));
        }
    }

    private static String look(TextView text, View row, int gap) {
        return "text " + Reach.look(text)
                + ", row " + row.getHeight() + " px (min " + row.getMinimumHeight() + "), padding " + row.getPaddingLeft() + " px, gap " + gap + " px";
    }

    /** "fits" when every entry shows without scrolling and the menu fills its list (see fills), else what doesn't. */
    private static String fits(ListView m) {
        View last = m.getChildAt(m.getChildCount() - 1);
        return m.getLastVisiblePosition() == m.getCount() - 1 && last.getBottom() <= m.getHeight() ? fills(m)
                : "last visible " + m.getLastVisiblePosition() + " of " + (m.getCount() - 1) + ", bottom " + last.getBottom() + " of " + m.getHeight();
    }

    /**
     * "fits" when the menu fills its list: rows of one height reaching the bottom (less than a pixel a row to spare,
     * from sharing the height out in whole pixels, and room for Refresh's note while it doesn't show), each tall
     * enough for its whole name. Refresh's row is taller by its note while that shows.
     */
    private static String fills(ListView m) {
        int notePx = (int) Reach.field(m.getContext(), "menuNotePx"), grown = 0;
        int[] heights = new int[m.getChildCount()];
        for (int i = 0; i < heights.length; i++) {
            View row = m.getChildAt(i);
            TextView note = Reach.menuNote(row);
            int noted = note.getVisibility() == View.VISIBLE ? note.getHeight() : 0;
            grown += noted;
            heights[i] = row.getHeight() - noted;
        }
        View last = m.getChildAt(m.getChildCount() - 1);
        int spare = m.getHeight() - m.getPaddingBottom() - last.getBottom();
        if (notePx <= 0 || spare >= m.getCount() + notePx - grown) return spare + " px left empty below the menu (" + notePx + " kept for the note)";
        for (int i = 0; i < m.getChildCount(); i++) {
            View row = m.getChildAt(i);
            if (heights[i] != heights[heights.length - 1]) return "row " + i + " is " + heights[i] + " px, the last " + heights[heights.length - 1];
            TextView t = label(row);
            int needs = t.getLayout().getHeight() + t.getTotalPaddingTop() + t.getTotalPaddingBottom();
            if (needs > row.getHeight()) return t.getText() + " needs " + needs + " px in a " + row.getHeight() + " px row";
        }
        return "fits";
    }

    /**
     * Where each label's name starts, after its icon: "lined up" when all within 2 px, else each label and its x.
     * An icon the TV's font draws as a narrow text symbol instead of an emoji pulls its name to the left.
     */
    private static String lineUp(List<TextView> labels) {
        float min = Float.MAX_VALUE, max = -1;
        StringBuilder all = new StringBuilder();
        for (TextView t : labels) {
            // Each is the icon, spaces, then the name (an icon such as ℹ counts as a letter itself).
            CharSequence s = t.getText();
            int letter = Math.max(0, s.toString().indexOf(' '));
            while (letter < s.length() && s.charAt(letter) == ' ') letter++;
            float x = t.getLeft() + t.getLayout().getPrimaryHorizontal(letter);
            all.append(s).append(" @").append(x).append("; ");
            min = Math.min(min, x);
            max = Math.max(max, x);
        }
        return max - min <= 2 ? "lined up" : all.toString();
    }

    private static void press(ActivityScenario<MainActivity> scenario, int key) {
        scenario.onActivity(a -> {
            a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        });
    }

    /**
     * TV's left menu, loaded (and whatever else loaded says), then highlighted and laid out as laidOut says.
     * @param loaded more than the menu's entries to wait for; @param laidOut what to wait for once it has the highlight
     */
    private static void openMenu(ActivityScenario<MainActivity> scenario, String neverLoaded, Predicate<MainActivity> loaded,
                                 String neverLaidOut, Predicate<MainActivity> laidOut) {
        scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        assertTrue(neverLoaded, Reach.waitFor(scenario, a -> Reach.leftMenu(a).getCount() > 0 && loaded.test(a)));
        scenario.onActivity(a -> Reach.call(a, "focusLeft"));
        assertTrue(neverLaidOut, Reach.waitFor(scenario, laidOut));
    }

    /** Waits until Settings' section list has its entries, laid out as laidOut says. */
    private static void waitForSettings(ActivityScenario<MainActivity> scenario, Predicate<List<TextView>> laidOut) {
        assertTrue("Settings never laid out", Reach.waitFor(scenario, a -> !nav(a).isEmpty() && laidOut.test(nav(a))));
    }

    /** Settings' section list. */
    @SuppressWarnings("unchecked")
    private static List<TextView> nav(MainActivity a) {
        return (List<TextView>) Reach.field(a, "settingsNavItems");
    }

    /** A menu row is the label followed by its count. */
    private static TextView label(View row) {
        return Reach.menuLabel(row);
    }

    /** The name of the first channel row on screen (country rows can come first), or null before one shows. */
    private static TextView channelName(MainActivity a) {
        for (Object holder : Reach.channelHolders(a).values()) return (TextView) Reach.field(holder, "name");
        return null;
    }

    /**
     * Owner (2026-12-29): "going into a settings section and returning twice always takes you to my channels". BACK twice from
     * a setting opens the menu on Settings, from every section, with the page Settings was opened from under it: the Guide,
     * Stats and the globe too, not only the last list. All with the remote's keys.
     */
    @Test
    public void backTwiceFromASettingIsOnThePageItWasOpenedFrom() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the TV channels never loaded", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 100));
            scenario.onActivity(a -> Reach.call(a, "focusLeft"));
            List<String> wrong = new ArrayList<>();
            Keys.fromMenu(scenario, Group.CUSTOM); // the last list opened
            Reach.press(KeyEvent.KEYCODE_BACK);
            for (int page : new int[]{Group.CUSTOM, Group.GUIDE, Group.STATS, Group.GLOBE}) {
                Keys.fromMenu(scenario, page);
                assertTrue("page " + page + " never opened", Reach.waitFor(scenario, a -> under(a) == page && !Reach.leftMenu(a).hasFocus()));
                Reach.press(KeyEvent.KEYCODE_BACK);
                outOfASection(scenario, 0, page, wrong);
            }
            // After a change of language too, which builds the screen anew under Settings (found 2026-12-30: it forgot the page).
            for (int page : new int[]{Group.STATS, Group.GLOBE}) {
                Keys.fromMenu(scenario, page);
                assertTrue("page " + page + " never opened", Reach.waitFor(scenario, a -> under(a) == page && !Reach.leftMenu(a).hasFocus()));
                Reach.press(KeyEvent.KEYCODE_BACK);
                Keys.fromMenu(scenario, Group.SETTINGS);
                scenario.onActivity(a -> Reach.call(a, "keepSettingsOpen"));
                scenario.recreate();
                assertTrue("Settings never opened again", Reach.waitFor(scenario, a -> under(a) == Group.SETTINGS && (boolean) Reach.call(a, "settingsNavHasFocus")));
                // The new screen reads the channels again, seconds on a slow TV, and a globe without any can't open yet.
                assertTrue("the TV channels never came back", Reach.waitFor(scenario, a -> ((TvRepository) Reach.field(a, "tv")).data() != null));
                // The new screen's globe loads its map ahead for this: without it BACK went to the list.
                if (page == Group.GLOBE) assertTrue("the map isn't loaded", Reach.waitFor(scenario, a -> (boolean) Reach.call(Reach.field(a, "globe"), "isLoaded", (boolean) Reach.call(a, "globeHasTimes")))); // with its time zones, where they are on
                Reach.press(KeyEvent.KEYCODE_BACK);
                assertTrue("page " + page + " isn't under the menu", Reach.waitFor(scenario, a -> under(a) == page && Reach.leftMenu(a).hasFocus(), 5_000));
            }
            Keys.fromMenu(scenario, Group.GLOBE);
            assertTrue("the globe never opened", Reach.waitFor(scenario, a -> under(a) == Group.GLOBE && !Reach.leftMenu(a).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_BACK);
            int sections = Reach.read(scenario, a -> ((List<?>) Reach.field(a, "settingsNavItems")).size());
            for (int section = 1; section < sections; section++) outOfASection(scenario, section, Group.GLOBE, wrong);
            assertEquals("", String.join("; ", wrong));
        }
    }

    /**
     * The list that comes while the menu is open over a page leaves the menu's highlight where it is (found 2026-12-30, after a
     * change of language: it jumped to the list's own entry between two presses).
     */
    @Test
    public void aListThatComesLeavesTheHighlightInTheMenuOverAPage() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the TV channels never loaded", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 100));
            scenario.onActivity(a -> Reach.call(a, "focusLeft"));
            Keys.fromMenu(scenario, Group.STATS);
            assertTrue("Stats never opened", Reach.waitFor(scenario, a -> under(a) == Group.STATS && !Reach.leftMenu(a).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("the menu never opened", Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN); // to Settings
            scenario.onActivity(a -> Reach.call(a, "setGroups", new ArrayList<>((List<?>) Reach.field(a, "groups")), "search", true));
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("the highlight", Group.SETTINGS, (int) Reach.read(scenario, a -> ((Group) Reach.leftMenu(a).getSelectedItem()).type));
            assertEquals("the page", Group.STATS, (int) Reach.read(scenario, LeftMenuTest::under));
            // Nor does the row it was left on take it, in the list out of sight.
            scenario.onActivity(a -> {
                Reach.call(a, "reopenRow", new org.json.JSONObject(java.util.Collections.singletonMap("row", "none")));
                assertTrue("the highlight went to " + a.getCurrentFocus(), Reach.leftMenu(a).hasFocus());
            });
        }
    }

    /** The same with no page open, once a key has moved the highlight: OK opened another entry than the one it was put on. */
    @Test
    public void aListThatComesLeavesTheHighlightWhereAKeyPutIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the TV channels never loaded", Reach.waitFor(scenario, a -> Reach.channelList(a).getCount() > 100));
            scenario.onActivity(a -> {
                Reach.call(a, "focusLeft");
                Reach.leftMenu(a).setSelection(0);
            });
            assertTrue("the menu never opened", Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus() && Reach.leftMenu(a).getSelectedItemPosition() == 0));
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            int at = Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition());
            assertEquals("two down", 2, at);
            scenario.onActivity(a -> Reach.call(a, "setGroups", new ArrayList<>((List<?>) Reach.field(a, "groups")), "search", true));
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertEquals("the highlight", at, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()));
            assertEquals("the list", Group.SEARCH, (int) Reach.read(scenario, LeftMenuTest::under));
        }
    }

    /** From the open menu into this section of Settings and with BACK twice out of it, as fast as the keys go. */
    private static void outOfASection(ActivityScenario<MainActivity> scenario, int section, int page, List<String> wrong) {
        Keys.fromMenu(scenario, Group.SETTINGS);
        assertTrue("Settings never opened", Reach.waitFor(scenario, a -> under(a) == Group.SETTINGS));
        for (int i = 0; i < section; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("OK didn't go into section " + section, Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "settingsNavHasFocus")));
        Reach.press(KeyEvent.KEYCODE_BACK);
        Reach.press(KeyEvent.KEYCODE_BACK);
        SystemClock.sleep(400); // what comes late, such as the Guide's rows, must not take the highlight
        scenario.onActivity(a -> {
            ListView menu = Reach.leftMenu(a);
            Group at = (Group) menu.getSelectedItem();
            if (!menu.hasFocus() || at == null || at.type != Group.SETTINGS || under(a) != page) {
                wrong.add("section " + section + " from page " + page + ": on page " + under(a) + ", the menu on " + (at == null ? "nothing" : at.label)
                        + (menu.hasFocus() ? "" : " without the highlight"));
            }
        });
    }

    /** The kind of what is showing beside the menu: a page, or the list under them all. */
    private static int under(MainActivity a) {
        Group list = (Group) Reach.field(a, "currentGroup"); // none yet on a screen only just built
        return (boolean) Reach.call(a, "pageShowing") ? (int) Reach.call(a, "pageType") : list == null ? -1 : list.type;
    }

    /** BACK from Settings shows the Guide as it was left, on the same channel and time (review of 2026-12-30: it began anew, at now). */
    @Test
    public void theGuideIsWhereItWasAfterSettings() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "focusLeft"));
            Keys.fromMenu(scenario, Group.GUIDE);
            assertTrue("the Guide never listed channels", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "guideList")).getCount() > 12
                    && !(boolean) Reach.field(a, "checkingGuides") && ((View) Reach.field(a, "guideList")).hasFocus(), 90_000));
            for (int i = 0; i < 7; i++) Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
            for (int i = 0; i < 5; i++) Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            String was = Reach.read(scenario, LeftMenuTest::guidePlace);
            assertTrue("▶ never left now: " + was, Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor")) > System.currentTimeMillis());
            Reach.press(KeyEvent.KEYCODE_BACK);
            Keys.fromMenu(scenario, Group.SETTINGS);
            assertTrue("Settings never opened", Reach.waitFor(scenario, a -> under(a) == Group.SETTINGS));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("the Guide isn't under the menu", Reach.waitFor(scenario, a -> under(a) == Group.GUIDE && Reach.leftMenu(a).hasFocus()));
            Reach.press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK didn't go to the Guide", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideList")).hasFocus()));
            assertEquals(was, Reach.read(scenario, LeftMenuTest::guidePlace));
        }
    }

    private static String guidePlace(MainActivity a) {
        Channel c = (Channel) Reach.call(a, "guideChannel");
        ListView list = (ListView) Reach.field(a, "guideList");
        return (c == null ? "none" : c.key()) + ", row at " + (list.getSelectedView() == null ? "?" : list.getSelectedView().getTop())
                + ", from " + Reach.field(a, "guideFrom") + ", on " + Reach.field(a, "guideCursor");
    }
}
