package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * WorldTV looks like one app: the same kind of text, row, panel and field looks the same on every screen. Each
 * check measures the views the app really built, so a screen that drifts from the others fails here.
 */
@RunWith(AndroidJUnit4.class)
public class CohesiveLookTest {

    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    /** The title of a card row: the first text of the column at its left. */
    private static TextView rowTitle(View row) {
        View first = ((ViewGroup) row).getChildAt(0);
        return (TextView) (first instanceof TextView ? first : ((ViewGroup) first).getChildAt(0));
    }

    private static String padding(View v) {
        return v.getPaddingLeft() + "/" + v.getPaddingTop() + "/" + v.getPaddingRight() + "/" + v.getPaddingBottom();
    }

    /** A short list to choose from, a pop-up with two choices. */
    private static void showSortPicker(MainActivity a) {
        Reach.call(a, "showListPicker", "A choice", Arrays.asList(new String[]{"a", "A", "A"}, new String[]{"b", "B", "B"}),
                0, "a", (Consumer<String>) v -> { }, null);
    }

    /** Row titles in the options pop-up, Settings, Stats and a list to choose from are one size and weight. */
    @Test
    public void rowTitlesAreOneSizeInEveryList() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                Reach.showQuickChoices(a, "Quality", Arrays.asList("1080p", "720p"), 0);
                showSortPicker(a);
            });
            assertTrue("the lists never laid out", Reach.waitFor(scenario, a ->
                    ((ViewGroup) Reach.field(a, "quickMenuRows")).getChildCount() == 2
                            && ((ListView) Reach.field(a, "listPickerList")).getChildCount() > 0));
            AtomicReference<String> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                String quick = Reach.look(rowTitle(((ViewGroup) Reach.field(a, "quickMenuRows")).getChildAt(0)));
                String picker = Reach.look(rowTitle(((ListView) Reach.field(a, "listPickerList")).getChildAt(0)));
                Reach.call(a, "hideListPicker");
                Reach.hideQuickChoices(a);
                @SuppressWarnings("unchecked")
                String setting = Reach.look(rowTitle(((List<View>) Reach.field(a, "settingsFocusRows")).get(0)));
                Reach.call(a, "showStats");
                @SuppressWarnings("unchecked")
                String stats = Reach.look(rowTitle(((List<View>) Reach.field(a, "statsActions")).get(0)));
                Reach.call(a, "hideStats");
                seen.set("options " + quick + "; settings " + setting + "; stats " + stats + "; list " + picker);
            });
            String one = seen.get().split("; ")[1].substring("settings ".length());
            assertEquals("options " + one + "; settings " + one + "; stats " + one + "; list " + one, seen.get());
        }
    }

    /**
     * Pop-ups in the middle, the panels at the right and a short list's pop-up are drawn alike, with one room inside;
     * the short list's pop-up has the same room under its last row as the others under their content.
     */
    @Test
    public void popUpsAndSidePanelsShareOnePanelLook() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(CohesiveLookTest::showSortPicker);
            AtomicReference<String> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                View dialog = ((ViewGroup) Reach.field(a, "addCustomOverlay")).getChildAt(0);
                View side = ((ViewGroup) Reach.field(a, "quickMenuOverlay")).getChildAt(0);
                View list = (View) Reach.field(a, "listPickerPanel");
                View rows = (View) Reach.field(a, "listPickerList");
                Bitmap d = Reach.drawn(dialog.getBackground()), s = Reach.drawn(side.getBackground()), l = Reach.drawn(list.getBackground());
                int under = list.getPaddingBottom() + rows.getPaddingBottom();
                Reach.call(a, "hideListPicker");
                seen.set("side panel drawn like the pop-up: " + s.sameAs(d) + ", list pop-up drawn like it: " + l.sameAs(d)
                        + ", room under the list " + under + ", room inside " + padding(dialog) + " and " + padding(side));
            });
            String room = seen.get().substring(seen.get().lastIndexOf(' ') + 1);
            int bottom = Integer.parseInt(room.substring(room.lastIndexOf('/') + 1));
            assertEquals("side panel drawn like the pop-up: true, list pop-up drawn like it: true, room under the list " + bottom
                            + ", room inside " + room + " and " + room, seen.get());
        }
    }

    /**
     * A list's highlighted card row (a list to choose from) and a highlighted Settings row are the same lighter
     * surface in the same ring: drawn, they match pixel for pixel in the middle and at the ring.
     */
    @Test
    public void aListsHighlightLooksLikeAHighlightedSettingsRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(CohesiveLookTest::showSortPicker);
            assertTrue("the list never laid out", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "listPickerList")).getChildCount() > 0));
            AtomicReference<int[]> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                ListView list = (ListView) Reach.field(a, "listPickerList");
                // The highlighted row as the list draws it: its own highlighted card over the list's highlight, which
                // is see-through here (the cards are opaque), so what shows is the card's.
                Bitmap listRow = Reach.drawnOver(list, list.getChildAt(0).getBackground(), android.R.attr.state_selected);
                Reach.call(a, "hideListPicker");
                @SuppressWarnings("unchecked")
                View setting = ((List<View>) Reach.field(a, "settingsFocusRows")).get(0);
                Bitmap settingRow = Reach.drawn(setting.getBackground(), new int[]{android.R.attr.state_focused});
                seen.set(new int[]{Reach.middle(listRow), Reach.middle(settingRow), Reach.ring(listRow), Reach.ring(settingRow)});
            });
            int[] p = seen.get();
            assertTrue("middle: list " + Integer.toHexString(p[0]) + ", Settings " + Integer.toHexString(p[1]), Reach.near(p[0], p[1]));
            assertTrue("ring: list " + Integer.toHexString(p[2]) + ", Settings " + Integer.toHexString(p[3]), Reach.near(p[2], p[3]));
        }
    }

    /** Search & browse's search box and the Change channel pop-up's are the same box: text, room and background. */
    @Test
    public void bothSearchBoxesLookTheSame() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String[]> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                TextView browse = (TextView) Reach.field(a, "searchBox"), pop = (TextView) Reach.field(a, "splitPickerSearch");
                seen.set(new String[]{
                        browse.getTextSize() + " px, padding " + padding(browse),
                        pop.getTextSize() + " px, padding " + padding(pop),
                        String.valueOf(Reach.drawn(browse.getBackground()).sameAs(Reach.drawn(pop.getBackground())))});
            });
            assertEquals("the pop-up's search box", seen.get()[0], seen.get()[1]);
            assertEquals("the boxes' backgrounds are drawn alike", "true", seen.get()[2]);
        }
    }

    /** The pop-up's tabs (Search & browse, Groups, Recent, Random) are the same pills as the filter chips under them. */
    @Test
    public void tabsAreTheSamePillsAsTheFilterChips() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String[]> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                TextView tab = (TextView) ((ViewGroup) Reach.field(a, "splitPickerTabs")).getChildAt(0);
                LinearLayout row = new LinearLayout(a);
                TextView chip = (TextView) Reach.call(a, "browseChip", row, "test", "Test", false, (Runnable) () -> { });
                seen.set(new String[]{
                        Reach.look(tab) + ", padding " + padding(tab) + ", gap " + ((LinearLayout.LayoutParams) tab.getLayoutParams()).rightMargin,
                        Reach.look(chip) + ", padding " + padding(chip) + ", gap " + ((LinearLayout.LayoutParams) chip.getLayoutParams()).rightMargin});
            });
            assertEquals("a tab, beside a filter chip", seen.get()[1], seen.get()[0]);
        }
    }

    /** Settings, Stats and the companion website's page have titles of one size. */
    @Test
    public void pageTitlesAndHeadingsAreOneSize() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                TextView settings = (TextView) ((ViewGroup) ((View) Reach.field(a, "settingsNav")).getParent()).getChildAt(0);
                TextView companion = (TextView) ((ViewGroup) ((ViewGroup) Reach.field(a, "backupOverlay")).getChildAt(0)).getChildAt(0);
                Reach.call(a, "showStats");
                TextView stats = (TextView) ((ViewGroup) Reach.field(a, "statsCol")).getChildAt(0);
                String statsLook = Reach.look(stats);
                Reach.call(a, "hideStats");
                seen.set("settings " + Reach.look(settings) + "; stats " + statsLook + "; companion " + Reach.look(companion));
            });
            String title = seen.get().split("; ")[0].substring("settings ".length());
            assertEquals("settings " + title + "; stats " + title + "; companion " + title, seen.get());
        }
    }

    /** Owner (2026-12-29): "use the same fonts as sidestream on the menus", in the same sizes: Settings and the left menu. */
    @Test
    public void menusAndSettingsAreLetteredAsInSidestream() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            // As wide as its longest name needs: no name of the open menu is cut off.
            assertTrue("a menu entry is cut off", Reach.waitFor(scenario, a -> {
                ViewGroup menu = Reach.leftMenu(a);
                for (int i = 0; i < menu.getChildCount(); i++) {
                    TextView t = Reach.menuLabel(menu.getChildAt(i));
                    if (!t.getText().toString().contains("  ") || !fits(t)) return false;
                }
                return menu.getChildCount() > 8;
            }));
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                assertEquals("a left menu entry", sp(a, 17, "bold"), Reach.look(Reach.menuLabel(Reach.leftMenu(a).getChildAt(0))));
                @SuppressWarnings("unchecked")
                TextView entry = ((List<TextView>) Reach.field(a, "settingsNavItems")).get(0);
                assertEquals("a section's entry", sp(a, 17, "bold"), Reach.look(entry));
                Reach.call(a, "foldSettingsSide", false);
                int name = entry.getText().toString().indexOf("  ");
                assertEquals("its icon and the room after it", 32 * a.getResources().getDisplayMetrics().density,
                        android.text.Layout.getDesiredWidth(entry.getText(), 0, name, entry.getPaint()), 1.5f);
                @SuppressWarnings("unchecked")
                LinearLayout section = ((List<LinearLayout>) Reach.field(a, "settingsSections")).get(0);
                assertEquals("the section's title", sp(a, 26, "bold"), Reach.look((TextView) section.getChildAt(0)));
                @SuppressWarnings("unchecked")
                ViewGroup row = (ViewGroup) ((List<View>) Reach.field(a, "settingsFocusRows")).get(0);
                ViewGroup texts = (ViewGroup) row.getChildAt(0);
                assertEquals("a setting's name", sp(a, 17, "bold"), Reach.look((TextView) texts.getChildAt(0)));
                assertEquals("what it does", sp(a, 13, "regular"), Reach.look((TextView) texts.getChildAt(1)));
                assertEquals("its value", sp(a, 16, "bold"), Reach.look((TextView) row.getChildAt(row.getChildCount() - 1)));
            });
            assertTrue("a section's name is cut off", Reach.waitFor(scenario, a -> {
                for (Object item : (List<?>) Reach.field(a, "settingsNavItems")) {
                    if (!fits((TextView) item)) return false;
                }
                return true;
            }));
        }
    }

    /** Owner (2026-12-29): "try to make the left pane and setting sub-pane the same width": the panes, and the entries in them. */
    @Test
    public void theMenuAndTheSectionsAreAsWide() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            assertTrue("the menu isn't open", Reach.waitFor(scenario, a -> Reach.leftMenu(a).getChildCount() > 8 && !(boolean) Reach.field(a, "leftCollapsed")));
            String menu = Reach.waitForQuiet(() -> Reach.read(scenario, a -> place((View) Reach.field(a, "leftPane"), Reach.leftMenu(a).getChildAt(1))), 300, 5_000);
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            String sections = Reach.waitForQuiet(() -> Reach.read(scenario, a -> place((View) Reach.field(a, "settingsSide"), (View) ((List<?>) Reach.field(a, "settingsNavItems")).get(1))), 300, 5_000);
            assertEquals(menu, sections);
        }
    }

    /** A pane's width, and where in it an entry is. */
    private static String place(View pane, View entry) {
        int[] at = new int[2], in = new int[2];
        pane.getLocationOnScreen(at);
        entry.getLocationOnScreen(in);
        return pane.getWidth() + " wide, its entries " + entry.getWidth() + " at " + (in[0] - at[0]);
    }

    /** Owner (2026-12-29): folded, what is left of the TV / Radio switch is a circle, and the entries below stay level. */
    @Test
    public void theFoldedSwitchIsACircle() {
        Reach.startOnTheMenu();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.opened(scenario);
            int open = Reach.read(scenario, a -> Reach.leftMenu(a).getTop());
            for (boolean radio : new boolean[]{false, true}) {
                scenario.onActivity(a -> {
                    Reach.call(a, "switchMode", radio); // out of Settings again
                    Reach.call(a, "showSettings"); // beside the folded menu
                });
                assertTrue("the menu isn't folded", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "leftCollapsed")));
                String size = Reach.waitForQuiet(() -> Reach.read(scenario, a -> {
                    View b = (View) Reach.field(a, radio ? "modeRadio" : "modeTv"), tray = (View) b.getParent();
                    return b.getWidth() + "x" + b.getHeight() + " in " + tray.getWidth() + "x" + tray.getHeight();
                }), 300, 5_000);
                assertTrue(size, size.matches("(\\d+)x\\1 in (\\d+)x\\2") && !size.startsWith("0"));
                assertEquals("the entries moved", open, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getTop()));
            }
        }
    }

    /** Owner (2026-12-29): "make sure the new menus work fine with longer languages": all of every name is there. */
    @Test
    public void everyMenuNameFitsInEveryLanguage() {
        Runnable back = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        Reach.startOnTheMenu();
        List<String> cut = new java.util.ArrayList<>();
        try {
            for (String language : I18n.CODES) {
                if (language.equals("auto")) continue;
                Reach.prefs("worldtv").edit().putString("set_lang", language).commit();
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    Reach.opened(scenario);
                    for (boolean radio : new boolean[]{false, true}) {
                        scenario.onActivity(a -> Reach.call(a, "switchMode", radio));
                        String last = Reach.onMain(() -> Group.menu(radio).get(Group.menu(radio).size() - 1).label);
                        assertTrue(language + ": the menu isn't open", Reach.waitFor(scenario, a -> {
                            ListView menu = Reach.leftMenu(a);
                            View row = menu.getChildAt(menu.getChildCount() - 1);
                            return row != null && row.getWidth() > 0 && !row.isLayoutRequested() && Reach.menuLabel(row).getText().toString().equals(last);
                        }));
                        scenario.onActivity(a -> {
                            ListView menu = Reach.leftMenu(a);
                            for (int i = 0; i < menu.getChildCount(); i++) {
                                View row = menu.getChildAt(i);
                                for (TextView t : new TextView[]{Reach.menuLabel(row), Reach.menuNote(row)}) {
                                    if (t.getVisibility() == View.VISIBLE && !fits(t)) cut.add(language + ": " + t.getText());
                                }
                            }
                            for (String mode : new String[]{"modeTv", "modeRadio"}) {
                                TextView t = (TextView) Reach.field(a, mode);
                                if (!fits(t)) cut.add(language + ": " + t.getText());
                            }
                        });
                    }
                    scenario.onActivity(a -> {
                        Reach.call(a, "showSettings");
                        Reach.call(a, "foldSettingsSide", false);
                    });
                    assertTrue(language + ": Settings isn't laid out", Reach.waitFor(scenario, a -> {
                        TextView t = (TextView) ((List<?>) Reach.field(a, "settingsNavItems")).get(0);
                        return t.getWidth() > 0 && !t.isLayoutRequested() && t.getText().toString().contains("  ");
                    }));
                    scenario.onActivity(a -> {
                        for (Object o : (List<?>) Reach.field(a, "settingsNavItems")) if (!fits((TextView) o)) cut.add(language + ": " + ((TextView) o).getText());
                    });
                }
            }
        } finally {
            back.run();
        }
        assertEquals("names that are cut off", java.util.Collections.emptyList(), cut);
    }

    private static boolean fits(TextView t) {
        return android.text.Layout.getDesiredWidth(t.getText(), t.getPaint()) <= t.getWidth() - t.getPaddingLeft() - t.getPaddingRight();
    }

    private static String sp(MainActivity a, int size, String weight) {
        return android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, size, a.getResources().getDisplayMetrics()) + " px " + weight;
    }

    /** The small capitals over rows are one size and spacing in Settings, Stats and on the globe. */
    @Test
    public void smallHeadingsOverRowsLookTheSame() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                String settings = null, stats = null;
                @SuppressWarnings("unchecked")
                List<LinearLayout> sections = (List<LinearLayout>) Reach.field(a, "settingsSections");
                for (LinearLayout s : sections) {
                    for (int i = 0; i < s.getChildCount(); i++) {
                        View v = s.getChildAt(i);
                        if (v instanceof TextView && I18n.upper("Lists").contentEquals(((TextView) v).getText())) settings = overline((TextView) v);
                    }
                }
                Reach.call(a, "showStats");
                ViewGroup col = (ViewGroup) Reach.field(a, "statsCol");
                for (int i = 0; i < col.getChildCount(); i++) {
                    View v = col.getChildAt(i);
                    if (v instanceof TextView && I18n.upper("Habits").contentEquals(((TextView) v).getText())) stats = overline((TextView) v);
                }
                Reach.call(a, "hideStats");
                String globe = overline((TextView) ((ViewGroup) Reach.field(a, "globeCard")).getChildAt(1));
                seen.set("settings " + settings + "; stats " + stats + "; globe " + globe);
            });
            String one = seen.get().split("; ")[0].substring("settings ".length());
            assertTrue("no Settings heading found: " + seen.get(), !one.equals("null"));
            assertEquals("settings " + one + "; stats " + one + "; globe " + one, seen.get());
        }
    }

    private static String overline(TextView t) {
        return Reach.look(t) + " spacing " + t.getLetterSpacing();
    }

    /** The hints under titles are one size: Settings, the options, Change channel, a list to choose from, the browse screen's. */
    @Test
    public void hintsUnderTitlesAreOneSize() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            AtomicReference<String> seen = new AtomicReference<>();
            scenario.onActivity(a -> {
                TextView settings = (TextView) Reach.field(a, "settingsKeys");
                ViewGroup quickPanel = (ViewGroup) ((ViewGroup) Reach.field(a, "quickMenuOverlay")).getChildAt(0);
                ViewGroup splitPanel = (ViewGroup) ((ViewGroup) Reach.field(a, "splitPickerOverlay")).getChildAt(0);
                TextView quick = (TextView) quickPanel.getChildAt(1), split = (TextView) splitPanel.getChildAt(1);
                TextView picker = (TextView) Reach.field(a, "listPickerHint"), browse = (TextView) Reach.field(a, "hintsView");
                seen.set("settings " + settings.getTextSize() + "; options " + quick.getTextSize() + "; change channel " + split.getTextSize()
                        + "; list " + picker.getTextSize() + "; browse " + browse.getTextSize());
            });
            String one = seen.get().split("; ")[0].substring("settings ".length());
            assertEquals("settings " + one + "; options " + one + "; change channel " + one + "; list " + one + "; browse " + one,
                    seen.get());
        }
    }
}
