package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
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

    @After
    public void restore() {
        for (Runnable r : putBack) r.run();
    }

    /** Dates a file, and puts its own time back afterward (it says when the list is due again). */
    private void dated(File f, long at) {
        long was = f.lastModified();
        putBack.add(() -> f.setLastModified(was));
        assertTrue(f.getName(), f.setLastModified(at));
    }

    private static String hints(MainActivity a) {
        return ((TextView) Reach.field(a, "hintsView")).getText().toString();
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
    public void refreshAndSettingsSayWhenTheChannelListWasLastUpdated() {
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
            int[] before = Reach.read(scenario, a -> new int[]{Reach.menuLabel(refreshRow(a)).getTop() + ((View) Reach.menuLabel(refreshRow(a)).getParent()).getTop(), refreshRow(a).getHeight()});
            assertEquals("no note off Refresh", View.GONE, Reach.menuNote(Reach.read(scenario, RefreshTimeDeviceTest::refreshRow)).getVisibility());

            selectMenuRow(scenario, Group.REFRESH);
            scenario.onActivity(a -> {
                View row = refreshRow(a);
                TextView name = Reach.menuLabel(row), note = Reach.menuNote(row);
                assertEquals("Refresh's note", View.VISIBLE, note.getVisibility());
                String text = note.getText().toString();
                assertTrue("Refresh's note: " + text, text.startsWith("Last updated: ") && text.contains("9:05"));
                // Not an entry of its own: smaller, not bold, no background, under the name past its icon.
                assertTrue("smaller than the entries: " + note.getTextSize() + " " + name.getTextSize(), note.getTextSize() < name.getTextSize() * 0.8f);
                assertFalse("bold like an entry", note.getTypeface() != null && note.getTypeface().isBold());
                assertNull("a background of its own", note.getBackground());
                assertTrue("under the icon, not the name: " + note.getPaddingLeft(), note.getPaddingLeft() > name.getPaddingLeft() + name.getTextSize() * 0.8f);
                assertTrue("past the name's start", note.getPaddingLeft() < name.getPaddingLeft() + name.getTextSize() * 3);
                // Grown down: the name where it was, the row taller by the note, and all of the menu still in it.
                int nameTop = name.getTop() + ((View) name.getParent()).getTop();
                assertEquals("the name moved", before[0], nameTop, 1);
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

            String row = Reach.read(scenario, a -> (String) Reach.call(a, "listsUpdated"));
            assertTrue("Settings' Refresh lists now: " + row, row.startsWith("Last updated: TV ") && row.contains("9:05"));

            // Radio's, also with nothing in memory: as at a new start, or once Refresh lists now has made them due.
            long radioAt = Reach.read(scenario, a -> {
                RadioRepository radio = (RadioRepository) Reach.field(a, "radio");
                Reach.set(radio, "updatedAt", new java.util.concurrent.atomic.AtomicLong());
                radio.fetched.clear();
                radio.readUpdatedAt(); // as at a start, away from the UI thread there
                return radio.updatedAt();
            });
            assertTrue("Radio's from the saved countries: " + radioAt, radioAt > 0 && radioAt <= System.currentTimeMillis());
            row = Reach.read(scenario, a -> (String) Reach.call(a, "listsUpdated"));
            assertTrue("Settings has Radio's too: " + row, row.contains(I18n.t("Radio") + " "));

            // Found unchanged on the server a minute ago: that is an update too.
            if (!checked.exists()) return;
            assertTrue(checked.setLastModified(System.currentTimeMillis() - 60_000));
            row = Reach.read(scenario, a -> (String) Reach.call(a, "listsUpdated"));
            assertFalse("still the older time: " + row, row.contains("9:05"));
        }
    }
}
