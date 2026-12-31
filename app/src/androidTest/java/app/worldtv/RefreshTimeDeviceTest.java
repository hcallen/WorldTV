package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * When the lists were last updated, in a note under Refresh in the menu while it has the highlight, and in Settings
 * (owner, 2026-12-20).
 */
@RunWith(AndroidJUnit4.class)
public class RefreshTimeDeviceTest {
    private final List<Runnable> putBack = new ArrayList<>();

    @Before
    public void startOnTheMenu() {
        boolean radio = Reach.prefs("worldtv").getBoolean("radioMode", false);
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "browseCountry", "browseCategory"));
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang"));
        putBack.add(() -> Reach.prefs("worldtv").edit().putBoolean("radioMode", radio).commit());
        Reach.prefs("worldtv").edit().putBoolean("radioMode", false).commit();
        Reach.startOnTheMenu();
    }

    @After
    public void restore() {
        for (Runnable r : putBack) r.run();
    }

    /** Nothing is refreshing any more, and no note of one is left. */
    private static boolean quiet(MainActivity a) {
        return !(boolean) Reach.field(a, "tvLoading") && !(boolean) Reach.field(a, "radioRefreshing") && Reach.field(Reach.field(a, "busy"), "told") == null;
    }

    private static String told(MainActivity a) {
        return (String) Reach.field(Reach.field(a, "busy"), "told");
    }

    /** Dates a file, and puts its own time back afterward (it says when the list is due again). */
    private void dated(File f, long at) {
        long was = f.lastModified();
        putBack.add(() -> f.setLastModified(was));
        assertTrue(f.getName(), f.setLastModified(at));
    }

    private static String hints(MainActivity a) {
        return Reach.words(a, "hintsView");
    }

    /** The menu's Refresh row. */
    private static View refreshRow(MainActivity a) {
        ListView menu = Reach.leftMenu(a);
        for (int i = 0; i < menu.getChildCount(); i++) {
            if (((Group) menu.getItemAtPosition(menu.getFirstVisiblePosition() + i)).type == Group.REFRESH) return menu.getChildAt(i);
        }
        throw new AssertionError("Refresh isn't on screen");
    }

    /** Selects the menu's row of this type, with the highlight in the menu. */
    private static void selectMenuRow(ActivityScenario<MainActivity> scenario, int type) {
        scenario.onActivity(a -> {
            @SuppressWarnings("unchecked")
            List<Group> groups = (List<Group>) Reach.field(a, "groups");
            ListView menu = Reach.leftMenu(a);
            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).type == type) {
                    menu.requestFocus();
                    menu.setSelection(i);
                    return;
                }
            }
            throw new AssertionError("no such row in the menu: " + type);
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    @Test
    public void refreshSaysWhenTheChannelListWasLastUpdated() {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // 9:05 this morning, or yesterday's when it isn't that late yet: a time the menu writes with "9:05" in it.
        Calendar when = Calendar.getInstance();
        if (when.get(Calendar.HOUR_OF_DAY) < 10) when.add(Calendar.DAY_OF_YEAR, -1);
        when.set(Calendar.HOUR_OF_DAY, 9);
        when.set(Calendar.MINUTE, 5);
        when.set(Calendar.SECOND, 0);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            // Radio's countries once, so that they are saved.
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20, 60_000));
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", false);
                // WorldTV opens where it was left: the menu's keys show under the preview only with no page open.
                if ((boolean) Reach.call(a, "pageShowing")) Reach.call(a, "closePage");
            });
            Reach.tv(scenario);
            assertTrue("the list never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100));
            File streams = new File(c.getFilesDir(), "streams.json"), checked = new File(c.getFilesDir(), "streams.json.etag");
            assertTrue("no channel list downloaded", streams.exists());
            dated(streams, when.getTimeInMillis()); // after the list was read: nothing downloads it now
            if (checked.exists()) dated(checked, when.getTimeInMillis());

            // Before: where the name sits in its row.
            selectMenuRow(scenario, Group.SETTINGS);
            int[] before = Reach.read(scenario, a -> new int[]{nameTop(refreshRow(a)), refreshRow(a).getHeight()});
            assertEquals("no note off Refresh", View.GONE, Reach.menuNote(Reach.read(scenario, RefreshTimeDeviceTest::refreshRow)).getVisibility());

            selectMenuRow(scenario, Group.REFRESH);
            scenario.onActivity(a -> {
                View row = refreshRow(a);
                TextView name = Reach.menuLabel(row), note = Reach.menuNote(row);
                assertEquals("Refresh's note", View.VISIBLE, note.getVisibility());
                String text = note.getText().toString();
                // Before 10 it is yesterday's, with its date: that has a line of its own where the menu is too narrow (owner, 2026-12-30).
                assertTrue("Refresh's note: " + text, text.matches("Last updated:[ \n](.*, )?9:05.*"));
                // Not an entry of its own: smaller, not bold, no background, under the name past its icon.
                assertTrue("smaller than the entries: " + note.getTextSize() + " " + name.getTextSize(), note.getTextSize() < name.getTextSize() * 0.8f);
                assertFalse("bold like an entry", note.getTypeface() != null && note.getTypeface().isBold());
                assertNull("a background of its own", note.getBackground());
                assertTrue("under the icon, not the name: " + note.getPaddingLeft(), note.getPaddingLeft() > name.getPaddingLeft() + name.getTextSize() * 0.8f);
                assertTrue("past the name's start", note.getPaddingLeft() < name.getPaddingLeft() + name.getTextSize() * 3);
                // Grown down: the name where it was, the row taller by the note, and all of the menu still in it.
                assertEquals("the name moved", before[0], nameTop(row), 1);
                assertTrue("not grown: " + row.getHeight() + " " + before[1], row.getHeight() >= before[1] + note.getHeight());
                assertTrue("the note is under the name", note.getTop() >= ((View) name.getParent()).getBottom());
                ListView menu = Reach.leftMenu(a);
                View last = menu.getChildAt(menu.getChildCount() - 1);
                assertEquals("every entry still shows", menu.getCount(), menu.getChildCount());
                assertTrue("cut off at the bottom: " + last.getBottom() + " of " + (menu.getHeight() - menu.getPaddingBottom()),
                        last.getBottom() <= menu.getHeight() - menu.getPaddingBottom());
                assertFalse("still in the keys", hints(a).contains("Last updated"));
            });

            selectMenuRow(scenario, Group.SETTINGS); // folds back
            scenario.onActivity(a -> {
                assertEquals("still there on another entry", View.GONE, Reach.menuNote(refreshRow(a)).getVisibility());
                assertEquals("its row is as tall as before, not grown", before[1], refreshRow(a).getHeight());
            });
            selectMenuRow(scenario, Group.REFRESH);
            scenario.onActivity(a -> ((View) Reach.field(a, "modeTv")).requestFocus()); // to the TV / Radio switch: the menu stays open
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                assertFalse("the menu folded", (boolean) Reach.field(a, "leftCollapsed"));
                assertEquals("still there with the highlight on the TV / Radio switch", View.GONE, Reach.menuNote(refreshRow(a)).getVisibility());
            });
            selectMenuRow(scenario, Group.REFRESH);
            scenario.onActivity(a -> Reach.channelList(a).requestFocus()); // out of the menu
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> assertEquals("still there out of the menu", View.GONE, Reach.menuNote(refreshRow(a)).getVisibility()));

            // Radio's, also with nothing in memory: as at a new start, or once Refresh lists now has made them due.
            long radioAt = Reach.read(scenario, a -> {
                RadioRepository radio = (RadioRepository) Reach.field(a, "radio");
                Reach.set(radio, "updatedAt", new java.util.concurrent.atomic.AtomicLong());
                radio.fetched.clear();
                radio.readUpdatedAt(); // as at a start, away from the UI thread there
                return radio.updatedAt();
            });
            assertTrue("Radio's from the saved countries: " + radioAt, radioAt > 0 && radioAt <= System.currentTimeMillis());
            // Found unchanged on the server a minute ago: that is an update too.
            if (!checked.exists()) return;
            assertTrue(checked.setLastModified(System.currentTimeMillis() - 60_000));
            String line = Reach.read(scenario, a -> (String) Reach.call(a, "updatedLine", false, false));
            assertFalse("still the older time: " + line, line.contains("9:05"));
        }
    }

    /**
     * With its date too the note is read whole, in every menu language with the menu as wide as it is there (owner,
     * 2026-12-30: "gets cut off if it includes a date"): the date and time are never broken in the middle, the name stays
     * where it is, and every entry still shows. A day of each of the last ten months, for dates of any length, and one
     * 400 days ago, which has its year and no time.
     */
    @Test
    public void theNoteIsWholeWithItsDateInEveryMenuLanguage() {
        File files = InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir();
        File streams = new File(files, "streams.json"), checked = new File(files, "streams.json.etag");
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_lang"));
        StringBuilder wrong = new StringBuilder();
        java.util.Set<Integer> lineCounts = new java.util.TreeSet<>();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the list never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100));
            dated(streams, streams.lastModified()); // puts its own time back afterward
            if (checked.exists()) dated(checked, checked.lastModified());
            long own = streams.lastModified();
            for (String lang : I18n.CODES) {
                if (lang.equals("auto")) continue;
                assertTrue(streams.setLastModified(own)); // so that it isn't downloaded again as old
                if (checked.exists()) assertTrue(checked.setLastModified(own));
                Reach.prefs("worldtv").edit().putString("set_lang", lang).commit();
                scenario.recreate();
                assertTrue(lang + ": the list never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100 && Reach.leftMenu(a).getChildCount() == Reach.leftMenu(a).getCount()));
                scenario.onActivity(a -> assertEquals(lang, I18n.locale().getLanguage().replace("in", "id"))); // Android still says "in" for Indonesian
                selectMenuRow(scenario, Group.SETTINGS);
                int[] before = Reach.read(scenario, a -> new int[]{nameTop(refreshRow(a)), refreshRow(a).getHeight()});
                selectMenuRow(scenario, Group.REFRESH);
                for (int back = 0; back <= 10; back++) {
                    Calendar when = Calendar.getInstance();
                    when.add(Calendar.DAY_OF_YEAR, back == 10 ? -400 : -1 - 29 * back);
                    when.set(Calendar.HOUR_OF_DAY, 22);
                    when.set(Calendar.MINUTE, 58);
                    if (checked.exists()) assertTrue(checked.setLastModified(when.getTimeInMillis()));
                    assertTrue(streams.setLastModified(when.getTimeInMillis()));
                    scenario.onActivity(a -> Reach.call(a, "showRefreshNote"));
                    assertTrue(lang + ": the note never came", Reach.waitFor(scenario, a -> {
                        TextView note = Reach.menuNote(refreshRow(a));
                        return note.getVisibility() == View.VISIBLE && !Reach.leftMenu(a).isLayoutRequested() && !note.isLayoutRequested() && note.getHeight() > 0;
                    }));
                    boolean old = back == 10;
                    lineCounts.add(Reach.read(scenario, a -> {
                        View row = refreshRow(a);
                        TextView note = Reach.menuNote(row);
                        android.text.Layout lines = note.getLayout();
                        String says = note.getText().toString(), date = (String) Reach.call(a, "when", when.getTimeInMillis());
                        int last = lines.getLineCount() - 1;
                        String what = "\n" + lang + " \"" + says.replace("\n", " / ") + "\" on " + (last + 1) + ": ";
                        android.util.Log.i("RefreshNote", what.trim());
                        if (says.contains("58") == old) wrong.append(what).append(old ? "a time so long after" : "not the time");
                        if (old && !says.contains(String.valueOf(when.get(Calendar.YEAR)))) wrong.append(what).append("not its year");
                        if (last > 1 || lines.getLineEnd(last) != says.length()) wrong.append(what).append("cut short");
                        if (last > 0 && !says.substring(lines.getLineStart(last)).equals(date)) wrong.append(what).append("broken within the date");
                        for (int i = 0; i <= last; i++) if (lines.getLineWidth(i) > note.getWidth() - note.getPaddingLeft()) wrong.append(what).append("wider than its room");
                        if (note.getHeight() < lines.getHeight()) wrong.append(what).append("cut at the bottom");
                        if (Math.abs(nameTop(row) - before[0]) > 1) wrong.append(what).append("the name moved from " + before[0] + " to " + nameTop(row));
                        if (row.getHeight() < before[1] + note.getHeight()) wrong.append(what).append("its row hasn't grown by it");
                        ListView menu = Reach.leftMenu(a);
                        View end = menu.getChildAt(menu.getChildCount() - 1);
                        if (menu.getChildCount() != menu.getCount() || end.getBottom() > menu.getHeight() - menu.getPaddingBottom()) wrong.append(what).append("the menu's last entry is pushed out");
                        return last + 1;
                    }));
                }
            }
        }
        assertEquals("", wrong.toString());
        assertEquals("one line and two should both have been tried", "[1, 2]", lineCounts.toString());
    }

    /** Where an entry's name is in its row. */
    private static int nameTop(View row) {
        TextView name = Reach.menuLabel(row);
        return name.getTop() + ((View) name.getParent()).getTop();
    }

    /**
     * Refresh lists now refreshes TV and Radio at once, from either (owner, 2026-12-29: only the one on screen was), and
     * tells of both together; the one on screen stays there.
     */
    @Test
    public void refreshListsNowRefreshesTvAndRadioFromEither() {
        File files = InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            for (boolean radio : new boolean[]{false, true}) {
                scenario.onActivity(a -> Reach.call(a, "switchMode", radio));
                assertTrue("no lists", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && !(boolean) Reach.field(a, "tvLoading"), 120_000));
                assertTrue("the last note never went", Reach.waitFor(scenario, a -> Reach.field(Reach.field(a, "busy"), "told") == null));
                long before = System.currentTimeMillis();
                scenario.onActivity(a -> {
                    Reach.call(a, "refreshAllNow");
                    Reach.call(a, "refreshAllNow"); // pressed twice: once is enough
                });
                assertTrue("never told of both", Reach.waitFor(scenario, a -> {
                    String told = (String) Reach.field(Reach.field(a, "busy"), "told");
                    return told != null && told.startsWith("Channel list updated · ") && told.contains("\nStations updated · ");
                }, 240_000));
                scenario.onActivity(a -> {
                    assertTrue("TV's list is the old one", TvRepository.updatedAt(files) >= before - 2_000); // a file's time is in whole seconds
                    assertTrue("Radio's is the old one", ((RadioRepository) Reach.field(a, "radio")).updatedAt() >= before);
                    assertEquals("the other one came on screen", radio, (boolean) Reach.field(a, "radioMode"));
                    assertEquals(radio, Reach.shown(a).get(0).radio);
                    assertNull(Reach.field(a, "bothRefreshed"));
                });
            }
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "radioRefreshing")));
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** Pressed in Settings, it leaves Settings open with the highlight on its row, which says what it does and not when the lists were updated (owner, 2026-12-29). */
    @Test
    public void refreshListsNowLeavesSettingsOpen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("still loading", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && !(boolean) Reach.field(a, "tvLoading"), 120_000));
            assertTrue(Reach.waitFor(scenario, RefreshTimeDeviceTest::quiet, 120_000));
            View[] row = new View[1];
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                ArrayList<View> found = new ArrayList<>();
                for (Object section : (List<?>) Reach.field(a, "settingsNavItems")) { // each is made when it opens
                    ((View) section).requestFocus();
                    a.getWindow().getDecorView().findViewsWithText(found, "Refresh lists now", View.FIND_VIEWS_WITH_TEXT);
                    if (!found.isEmpty()) break;
                }
                assertEquals(1, found.size());
                for (row[0] = found.get(0); !row[0].isFocusable(); ) row[0] = (View) row[0].getParent();
                assertTrue("its section never opened", row[0].isShown());
                row[0].requestFocus();
                assertSame(row[0], a.getCurrentFocus());
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // laid out: it takes no key before
            scenario.onActivity(a -> {
                for (int act : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
                    row[0].dispatchKeyEvent(new android.view.KeyEvent(act, android.view.KeyEvent.KEYCODE_DPAD_CENTER));
                }
                assertEquals("one text for the two, whichever is still on its way", "Updating channels and stations lists…",
                        ((TextView) Reach.field(Reach.field(a, "busy"), "label")).getText().toString());
            });
            boolean[] left = {false};
            assertTrue("never told of", Reach.waitFor(scenario, a -> {
                left[0] |= !(boolean) Reach.call(a, "settingsShowing") || a.getCurrentFocus() != row[0];
                return Reach.field(Reach.field(a, "busy"), "told") != null;
            }, 240_000));
            scenario.onActivity(a -> {
                assertFalse("Settings closed, or the highlight left the row", left[0] || a.getCurrentFocus() != row[0]);
                ArrayList<View> says = new ArrayList<>();
                row[0].findViewsWithText(says, "Downloads the latest TV channels and radio stations", View.FIND_VIEWS_WITH_TEXT);
                assertEquals("the row doesn't say what it does: " + Reach.texts(row[0]), 1, says.size());
                assertEquals("the note isn't seen", View.VISIBLE, ((View) Reach.field(a, "busy")).getVisibility());
            });
        }
    }

    /** One that fails is said so in the same note, with what the other brought; and Radio is refreshed once at a time. */
    @Test
    public void theOneThatFailedIsToldWithWhatTheOtherBrought() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading") && Reach.field(Reach.field(a, "busy"), "told") == null));
            scenario.onActivity(a -> {
                for (boolean radioFails : new boolean[]{true, false}) {
                    Reach.set(a, "bothRefreshed", new BothRefreshed());
                    Reach.call(a, "tellRefreshed", !radioFails, "It came");
                    Reach.call(a, "tellRefreshed", radioFails, null);
                    assertEquals(radioFails ? "It came\nCouldn't update the stations" : "Couldn't update the channel list\nIt came",
                            Reach.field(Reach.field(a, "busy"), "told"));
                    assertNull(Reach.field(a, "bothRefreshed"));
                }
                Reach.set(a, "radioRefreshing", true); // as from the left menu
                Reach.call(a, "refreshAllNow");
                assertNull("waits for a refresh that tells for itself", Reach.field(a, "bothRefreshed"));
                Reach.set(a, "radioRefreshing", false);
            });
            assertTrue(Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "tvLoading"), 240_000));
        }
    }

    /** Radio's stations never came, and Settings covers the screen that says so: the refresh tells of them too (review, 2026-12-29). */
    @Test
    public void stationsThatWereNeverThereAreToldOfToo() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no lists", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && !(boolean) Reach.field(a, "tvLoading")
                    && Reach.field(Reach.field(a, "busy"), "told") == null, 120_000));
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                Reach.set(a, "radioCountries", new ArrayList<Group>());
                Reach.call(a, "refreshAllNow");
            });
            assertTrue("never told of both", Reach.waitFor(scenario, a -> {
                String told = (String) Reach.field(Reach.field(a, "busy"), "told");
                return told != null && told.startsWith("Channel list updated · ") && told.contains("\nStations updated · ");
            }, 240_000));
            scenario.onActivity(a -> {
                assertTrue("Settings closed", (boolean) Reach.call(a, "settingsShowing"));
                assertFalse((boolean) Reach.field(a, "radioRefreshing"));
                Reach.closeSettings(a);
                Reach.call(a, "switchMode", false);
            });
        }
    }

    /** What was left playing, or the row the highlight was on, doesn't open or take it over Settings when a first list comes (review, 2026-12-29). */
    @Test
    public void nothingThatWasLeftOpensOverSettings() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue(Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && !(boolean) Reach.field(a, "tvLoading"), 120_000));
            for (boolean played : new boolean[]{true, false}) {
                scenario.onActivity(a -> {
                    Channel last = Reach.channels(a, c -> true, 1).get(0);
                    Reach.call(a, "showSettings");
                    try {
                        if (played) Reach.prefs("worldtv_state").edit().putString("last", last.toJsonWithStream().toString()).commit();
                        else Reach.prefs("worldtv_state").edit().remove("last").commit();
                        Reach.set(a, "leftOff", played ? new org.json.JSONObject().put("guide", true).put("full", true).put("playing", true)
                                : new org.json.JSONObject().put("row", last.key()));
                    } catch (org.json.JSONException e) {
                        throw new AssertionError(e);
                    }
                    Reach.set(a, "resumedLast", false);
                    View focus = a.getCurrentFocus();
                    Reach.call(a, "buildTvGroups");
                    assertTrue("Settings closed", (boolean) Reach.call(a, "settingsShowing"));
                    assertFalse("the Guide opened", (boolean) Reach.call(a, "guideShowing"));
                    assertFalse("full screen opened", (boolean) Reach.field(a, "fullscreen"));
                    assertSame("the highlight left Settings", focus, a.getCurrentFocus());
                });
            }
        }
    }

    /** TV's lists are read, or checked in the background, when Refresh lists now is chosen: they are downloaded after that (review, 2026-12-29). */
    @Test
    public void aRefreshWhileTheListsAreReadIsNotLost() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("still loading", Reach.waitFor(scenario, RefreshTimeDeviceTest::quiet, 120_000));
            long before = System.currentTimeMillis();
            scenario.onActivity(a -> {
                Reach.call(a, "startTvLoad", false);
                assertTrue((boolean) Reach.field(a, "tvLoading"));
                Reach.call(a, "refreshAllNow");
            });
            assertTrue("never told of both", Reach.waitFor(scenario, a -> told(a) != null && told(a).startsWith("Channel list updated · ")
                    && told(a).contains("\nStations updated · "), 240_000));
            assertTrue("TV's lists are the old ones", TvRepository.updatedAt(InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir()) >= before - 2_000);
        }
    }

    /** Switched to Radio while TV's first lists download, and TV's Refresh pressed for: TV's loading screen came over Radio (review, 2026-12-29). */
    @Test
    public void tvStillLoadingStaysOffRadiosScreen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.shown(a).get(0).radio && quiet(a), 120_000));
            scenario.onActivity(a -> {
                Object tv = Reach.field(a, "tv");
                Reach.set(a, "tv", new TvRepository()); // its lists aren't there yet
                Reach.set(a, "tvLoading", true);
                Reach.set(a, "tvLoadingShown", false);
                try {
                    Reach.call(a, "startTvLoad", true);
                    assertFalse("TV's loading screen came", (boolean) Reach.field(a, "tvLoadingShown"));
                    assertTrue("Radio's stations went", Reach.shown(a).size() > 20 && Reach.shown(a).get(0).radio);
                } finally {
                    Reach.set(a, "tv", tv);
                    Reach.set(a, "tvLoading", false);
                    Reach.set(a, "tvAgain", false);
                }
            });
        }
    }

    /** The lists being updated changes no setting: the website isn't told to load its settings again (review, 2026-12-29). */
    @Test
    public void anUpdateDoesntHaveTheWebsiteLoadItsSettingsAgain() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("still loading", Reach.waitFor(scenario, RefreshTimeDeviceTest::quiet, 120_000));
            scenario.onActivity(a -> {
                java.util.concurrent.atomic.AtomicBoolean told = (java.util.concurrent.atomic.AtomicBoolean)
                        Reach.field(Reach.field(Reach.field(a, "site"), "revisions"), "settingsDirty");
                told.set(false);
                Reach.call(a, "tellRefreshed", false, "It came");
                assertFalse("the page fetches settings that are the same", told.get());
            });
        }
    }
}
