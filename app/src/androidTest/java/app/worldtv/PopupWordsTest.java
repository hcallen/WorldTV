package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.Layout;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Words that say a thing once and read whole: the Change channel pop-up's title doesn't name the channel playing
 * (the options pop-up it opens from does, owner, 2026-12-16), its highlighted tab is named as on the main page, and
 * the Guide's note under its keys never breaks mid-sentence.
 */
@RunWith(AndroidJUnit4.class)
public class PopupWordsTest {
    /** Puts back what playing real channels changed (Recent, Stats, the last channel), once the activity has closed. */
    private Runnable putBack;

    @Before
    public void keepPlays() {
        putBack = Reach.keepPlays();
    }

    @After
    public void putBackPlays() {
        putBack.run();
    }


    @Before
    public void startOnTheMenu() {
        Reach.startOnTheMenu();
    }

    @Test
    public void changeChannelsTitleDoesntRepeatTheChannelsName() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            List<Channel> two = Reach.playFullScreen(scenario, 2);
            AtomicReference<String> title = new AtomicReference<>(), adding = new AtomicReference<>();
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    title.set(((TextView) Reach.field(a, "splitPickerTitle")).getText().toString());
                    Reach.call(a, "hideSplitPicker");
                    Reach.call(a, "showSplitPicker", true); // Add stream opens the same pop-up
                    adding.set(((TextView) Reach.field(a, "splitPickerTitle")).getText().toString());
                    Reach.call(a, "hideSplitPicker");
                });
            } finally {
                Reach.exitFullScreen(scenario);
            }
            assertTrue("the pop-up should say what it is for: " + title.get(), title.get().contains("Change channel"));
            assertFalse("the title repeats the channel playing: " + title.get(), title.get().contains(two.get(0).name));
            // Adding a stream, it is titled as the options row that opens it, with that row's icon.
            String icon = null;
            for (String[] row : MainActivity.OPTION_ICONS) if (row[0].equals("Add stream")) icon = row[1];
            assertTrue("Add stream has no icon in the options", icon != null && !icon.isEmpty());
            assertTrue("adding a stream, the title should start with " + icon + ": " + adding.get(), adding.get().startsWith(icon));
            assertTrue("and say so: " + adding.get(), adding.get().contains("Add stream"));
        }
    }

    /**
     * Owner (2026-12-29): the pop-up's open tab names itself, so its hints don't repeat the name, and they tell how to
     * get to the tabs, to the search and filters and back to the list. Followed with the keys they name.
     */
    @Test
    public void changeChannelsHintsLeadToItsTabsAndFilters() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 2);
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showSplitPicker", false);
                    ((ViewGroup) Reach.field(a, "splitPickerList")).requestFocus();
                    ((ListView) Reach.field(a, "splitPickerList")).setSelection(0);
                });
                assertTrue("the pop-up's list never laid out", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "splitPickerList")).getChildCount() > 0
                        && keys(a).getHeight() > 0 && !keys(a).isLayoutRequested()));
                int[] was = new int[2];
                scenario.onActivity(a -> {
                    was[0] = keys(a).getHeight();
                    was[1] = Reach.place((View) Reach.field(a, "splitPickerTabs")).top;
                    says(a, "Hold ◀  ·  jump to search & filters");
                    // ◀ and ▶ by the tab each goes to, from the one that is open (owner, 2026-12-31).
                    String[][] sides = {{"Recent", "Groups"}, {"Search & browse", "Recent"}, {"Groups", "Search & browse"}};
                    for (int tab : new int[]{1, 2, 0}) {
                        Reach.call(a, "selectSplitPickerTab", tab);
                        Reach.call(a, "showSplitPickerKeys", Reach.field(a, "splitPickerList"));
                        String says = keys(a).getText().toString().replace('\u00A0', ' ').replace('\u2003', ' ');
                        assertTrue("tab " + tab + ": " + says, says.startsWith("◀  Go to " + sides[tab][0] + "  ▶  Go to " + sides[tab][1] + "  "));
                    }
                    ((ListView) Reach.field(a, "splitPickerList")).requestFocus();
                    press(a, KeyEvent.KEYCODE_DPAD_UP);
                    assertTrue("▲ should go to the search and filters", ((View) Reach.field(a, "splitPickerSearchRow")).hasFocus());
                    saysNothing(a);
                    press(a, KeyEvent.KEYCODE_DPAD_UP);
                    onOpenTab(a, 0);
                    saysNothing(a);
                    press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
                    onOpenTab(a, 1);
                    saysNothing(a);
                    press(a, KeyEvent.KEYCODE_DPAD_RIGHT);
                    onOpenTab(a, 2);
                });
                assertTrue("the keys never laid out on the tabs", Reach.waitFor(scenario, a -> !keys(a).isLayoutRequested()));
                scenario.onActivity(a -> {
                    assertEquals("the keys' room changed", was[0], keys(a).getHeight());
                    assertEquals("the tabs moved", was[1], Reach.place((View) Reach.field(a, "splitPickerTabs")).top);
                });
            } finally {
                scenario.onActivity(a -> Reach.call(a, "hideSplitPicker"));
                Reach.exitFullScreen(scenario);
            }
        }
    }

    /** BACK from what a row of the options opens goes back to them, and from them closes the pop-up; no hint says what one expects (owner, 2026-12-29). */
    @Test
    public void backGoesFromAChoiceToTheOptionsAndOut() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showQuickMenu");
                    String options = optionsTitle(a);
                    Reach.call(a, "chooseSleepTimer");
                    assertFalse("the choices have the options' title: " + options, options.equals(optionsTitle(a)));
                    Reach.call(a, "backFromQuickMenu");
                    assertTrue("it closed", (boolean) Reach.call(a, "quickMenuShowing"));
                    assertEquals("back to the options", options, optionsTitle(a));
                    Reach.call(a, "backFromQuickMenu");
                    assertFalse("it should have closed", (boolean) Reach.call(a, "quickMenuShowing"));
                });
            } finally {
                Reach.exitFullScreen(scenario);
            }
        }
    }

    private static String optionsTitle(MainActivity a) {
        return ((TextView) Reach.field(a, "quickMenuTitle")).getText().toString();
    }

    private static void press(MainActivity a, int code) {
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** Where the arrows go where one expects there is no hint, and no empty box (owner, 2026-12-29). */
    private static void saysNothing(MainActivity a) {
        assertEquals("", keys(a).getText().toString());
        assertEquals("an empty box", View.INVISIBLE, keys(a).getVisibility());
    }

    private static void says(MainActivity a, String hint) {
        assertTrue("\"" + hint + "\" isn't in: " + keys(a).getText(), keys(a).getText().toString().contains(KeyHints.row(I18n.t(hint)).toString()));
    }

    /** The tab with the highlight is the open one and names itself; the hints leave the name out. */
    private static void onOpenTab(MainActivity a, int tab) {
        TextView v = (TextView) ((ViewGroup) Reach.field(a, "splitPickerTabs")).getChildAt(tab);
        String name = v.getContentDescription().toString();
        assertTrue("tab " + tab + " should have the highlight and be open", v.isFocused() && v.isSelected());
        assertEquals("the open tab should name itself", name, v.getText().toString());
        assertFalse("OK has nothing to do on the open tab (owner, 2026-12-29): " + keys(a).getText(), keys(a).getText().toString().contains(KeyHints.row("OK  select").toString()));
        name = name.substring(name.indexOf(' ')).trim().replace('\u00A0', ' ');
        assertFalse("the hints repeat " + name + ": " + keys(a).getText(), keys(a).getText().toString().replace('\u00A0', ' ').contains(name));
    }

    /**
     * Every pop-up opened from the options pop-up (and the same lists opened from Settings) starts its title with the
     * icon of the row that opens it, from the one table of option icons; one with no icon of its own takes its part's
     * (a caption setting, Closed captions'; Menu language, its Settings section's). Quality, Stream health and Menu
     * language used to have none.
     */
    @Test
    public void everyOptionsPopUpTitleStartsWithItsIcon() throws Exception {
        Runnable captions = Reach.keep(Reach.prefs("worldtv"), "set_captions", "set_health", "set_device");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // A real channel with two streams or more whose stream comes in two qualities or more, so Quality and
            // Switch stream have choices to list.
            List<Channel> candidates = Reach.read(scenario, a -> Reach.channels(a, c -> c.sources.size() >= 2 && Reach.unblocked(c), 25));
            Channel ch = null;
            for (Channel c : candidates) {
                scenario.onActivity(a -> Reach.call(a, "play", java.util.Collections.singletonList(c), 0, true));
                if (Reach.waitFor(scenario, a -> {
                    Object levels = Reach.call(a, "videoTracks", Reach.field(Reach.call(a, "active"), "player"));
                    return ((java.util.Map<?, ?>) Reach.call(levels, "choices")).size() >= 2;
                }, 15_000)) {
                    ch = c;
                    break;
                }
            }
            assertTrue("none of " + candidates.size() + " channels with several streams played in several qualities", ch != null);
            try {
                String[][] opened = {
                        {"showQualityMenu", "Quality"}, {"chooseStreamSource", "Switch stream"}, {"chooseSleepTimer", "Sleep timer"},
                        {null, "Stream health position"}, {null, "Device status position"}, {null, "Caption placement"},
                        {null, "Caption size"}, // no icon of its own: Closed captions'
                };
                Reach.prefs("worldtv").edit().putString("set_captions", "on").putString("set_health", "on").putString("set_device", "on").commit();
                for (String[] o : opened) {
                    String title = Reach.read(scenario, a -> {
                        Reach.set(Reach.call(a, "active"), "cuesSeen", true); // the channel may have none
                        Reach.call(a, "showQuickMenu");
                        if (o[0] != null) Reach.call(a, o[0]);
                        else for (View row : Reach.optionRows(a)) if (Reach.optionText(row, 0).endsWith("  " + o[1])) {
                            row.requestFocus();
                            row.performClick();
                            break;
                        }
                        return ((TextView) Reach.field(a, "quickMenuTitle")).getText().toString();
                    });
                    assertStartsWithIcon(o[1], o[1].equals("Caption size") ? "Closed captions" : o[1], o[1], title);
                }
                scenario.onActivity(a -> Reach.call(a, "hideQuickMenu"));
            } finally {
                Reach.exitFullScreen(scenario);
                scenario.onActivity(a -> Reach.call(Reach.call(a, "active"), "release"));
            }

            // The same lists in Settings: Sleep timer as in the options; Menu language with its section's icon.
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            String sleep = Reach.read(scenario, a -> {
                Reach.call(a, "showSleepTimerList", Reach.field(a, "settingsScroll"));
                String t = ((TextView) Reach.field(a, "listPickerTitle")).getText().toString();
                Reach.call(a, "hideListPicker");
                return t;
            });
            assertStartsWithIcon("Settings → Sleep timer", "Sleep timer", "Sleep timer", sleep);
            AtomicReference<View> row = new AtomicReference<>();
            scenario.onActivity(a -> {
                @SuppressWarnings("unchecked")
                List<ViewGroup> sections = (List<ViewGroup>) Reach.field(a, "settingsSections");
                for (int i = 0; i < sections.size() && row.get() == null; i++) {
                    row.set(settingsRow(sections.get(i), I18n.t("Menu language")));
                    if (row.get() != null) Reach.call(a, "selectSettingsSection", i);
                }
            });
            assertTrue("no Menu language row in Settings", row.get() != null);
            assertTrue("the Menu language row never showed", Reach.waitFor(scenario, a -> row.get().isShown() && row.get().getWidth() > 0));
            String language = Reach.read(scenario, a -> {
                assertTrue("the Menu language row can't take the highlight", row.get().requestFocus());
                // OK on it, as the remote's: its list opens.
                row.get().dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER));
                String t = ((TextView) Reach.field(a, "listPickerTitle")).getText().toString();
                Reach.call(a, "hideListPicker");
                return t;
            });
            String section = MainActivity.icon(MainActivity.SETTINGS_ICONS, I18n.GENERAL_SETTINGS);
            assertTrue("Menu language's list should start with its section's icon " + section + ": " + language,
                    language.startsWith(section + "  ") && language.endsWith(I18n.t("Menu language")));
        } finally {
            captions.run();
        }
    }

    /**
     * In a list of choices from the options pop-up (Quality, Audio track, Sleep timer, Stream health position, caption
     * size…), choosing the ticked one again changes nothing, so nothing is done: no track chosen again, no restyle.
     */
    @Test
    public void choosingTheTickedChoiceAgainDoesNothing() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            List<Integer> picked = new java.util.ArrayList<>();
            java.util.function.IntConsumer pick = picked::add;
            List<String> labels = java.util.Arrays.asList("One", "Two", "Three");
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "showQuickMenu");
                    Reach.call(a, "showQuickChoices", "Test", labels, 1, pick);
                    ((ViewGroup) Reach.field(a, "quickMenuRows")).getChildAt(1).performClick(); // the ticked one
                    Reach.call(a, "showQuickChoices", "Test", labels, 1, pick);
                    ((ViewGroup) Reach.field(a, "quickMenuRows")).getChildAt(2).performClick(); // another
                    Reach.call(a, "hideQuickMenu");
                });
            } finally {
                Reach.exitFullScreen(scenario);
            }
            assertEquals("only the other choice is acted on", java.util.Collections.singletonList(2), picked);
        }
    }

    /** What is left of the sleep timer is told in hours from an hour on, in full screen as in the options (found in review, 2026-12-30: "🌙 90 min"). */
    @Test
    public void theSleepBadgeCountsInHoursToo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                long was = (long) Reach.field(a, "sleepEndAt");
                try {
                    Reach.set(a, "sleepEndAt", android.os.SystemClock.elapsedRealtime() + 90 * 60_000L);
                    assertEquals("🌙 " + I18n.f("%d h %d min", 1, 30), Reach.call(a, "sleepBadge"));
                    Reach.set(a, "sleepEndAt", android.os.SystemClock.elapsedRealtime() + 45 * 60_000L);
                    assertEquals("🌙 " + I18n.f("%d min", 45), Reach.call(a, "sleepBadge"));
                } finally {
                    Reach.set(a, "sleepEndAt", was);
                }
            });
        }
    }

    /** The sleep timer is the exception: its ticked time chosen again starts the time left over, as Settings' list does. */
    @Test
    public void choosingTheRunningSleepTimeAgainStartsItOver() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            long[] shortened = {0}, after = {0};
            try {
                scenario.onActivity(a -> {
                    Reach.call(a, "setSleepTimer", 30);
                    // 10 minutes have gone by: 20 are left, and 30 min is still the ticked choice.
                    shortened[0] = (long) Reach.field(a, "sleepEndAt") - 10 * 60_000L;
                    Reach.set(a, "sleepEndAt", shortened[0]);
                    Reach.call(a, "showQuickMenu");
                    Reach.call(a, "chooseSleepTimer");
                    ViewGroup rows = (ViewGroup) Reach.field(a, "quickMenuRows");
                    View ticked = rows.getFocusedChild();
                    assertTrue("30 min should be the ticked, highlighted choice", ticked != null && holds(ticked, I18n.f("%d min", 30)));
                    ticked.performClick();
                    after[0] = (long) Reach.field(a, "sleepEndAt");
                    Reach.call(a, "hideQuickMenu");
                    Reach.call(a, "setSleepTimer", 0);
                });
            } finally {
                Reach.exitFullScreen(scenario);
            }
            assertTrue("choosing the running 30 min again should give 30 minutes again, not leave 20",
                    after[0] - shortened[0] > 9 * 60_000L);
        }
    }

    /** title starts with the options icon of iconOf, then names label. */
    private static void assertStartsWithIcon(String opener, String iconOf, String label, String title) {
        String icon = MainActivity.icon(MainActivity.OPTION_ICONS, iconOf);
        assertFalse(iconOf + " has no icon in the options", icon.equals("•"));
        assertTrue(opener + ": the title should start with " + icon + ": " + title, title.startsWith(icon + "  "));
        assertTrue(opener + ": and say what it is: " + title, title.endsWith(I18n.t(label)));
    }

    /** The Settings row whose title is title (a focusable row holding that text), or null. */
    private static View settingsRow(ViewGroup in, String title) {
        for (int i = 0; i < in.getChildCount(); i++) {
            View v = in.getChildAt(i);
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                if (g.isFocusable()) {
                    for (int k = 0; k < g.getChildCount(); k++) {
                        if (holds(g.getChildAt(k), title)) return g;
                    }
                }
                View found = settingsRow(g, title);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean holds(View v, String text) {
        if (v instanceof TextView) return text.contentEquals(((TextView) v).getText());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (holds(((ViewGroup) v).getChildAt(i), text)) return true;
        return false;
    }

    private static TextView keys(MainActivity a) {
        return (TextView) Reach.field(a, "splitPickerKeys");
    }

    /** The Guide's five rows are whole over its keys, in a language with short words and in one with long ones (owner, 2026-12-29: "make more room"). */
    @Test
    public void fiveWholeRowsFitInTheGuide() {
        Runnable language = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        try {
            for (String lang : new String[]{"en", "de", "zh"}) {
                Reach.prefs("worldtv").edit().putString("set_lang", lang).commit();
                try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                    Reach.tv(scenario);
                    scenario.onActivity(a -> Reach.call(a, "showGuide"));
                    assertTrue(lang + ": the Guide's rows never came", Reach.waitFor(scenario, a -> ((ViewGroup) Reach.field(a, "guideList")).getChildCount() >= 5, 60_000));
                    androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    scenario.onActivity(a -> {
                        android.widget.ListView list = (android.widget.ListView) Reach.field(a, "guideList");
                        View fifth = list.getChildAt(4);
                        assertTrue(lang + ": the fifth row ends at " + fifth.getBottom() + " of " + list.getHeight(), fifth.getBottom() <= list.getHeight());
                        TextView keys = (TextView) Reach.field(a, "guideKeys");
                        assertTrue(lang + ": its keys are cut off: " + keys.getText(), keys.getLineCount() <= keys.getMaxLines());
                        // One line in most languages, where the rows have the room of the second; German's keys for full screen need two (owner, 2026-12-31).
                        boolean two = lang.equals("de");
                        assertEquals(lang + ": room for lines of keys", two ? 2 : 1, keys.getMaxLines());
                        assertEquals(lang + ": a row's height", (int) Reach.call(a, "dp", two ? 45f : 48f), fifth.getHeight());
                    });
                    scenario.onActivity(a -> Reach.call(a, "hideGuide"));
                }
            }
        } finally {
            language.run();
        }
    }
}
