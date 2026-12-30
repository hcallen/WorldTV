package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Build;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import java.util.List;
import java.util.function.Predicate;

/** Goes through WorldTV's pop-ups, lists of choices and settings with the remote's keys, as a viewer does. */
final class Keys {
    private Keys() {}

    static void ok() {
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
    }

    static void down() {
        Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
    }

    static void back() {
        Reach.press(KeyEvent.KEYCODE_BACK);
    }

    /** A key that Android itself may do something with first, or that not every remote has: straight to WorldTV's screen. */
    static void give(ActivityScenario<MainActivity> scenario, int key) {
        scenario.onActivity(a -> {
            long at = SystemClock.uptimeMillis();
            a.dispatchKeyEvent(new KeyEvent(at, at, KeyEvent.ACTION_DOWN, key, 0));
            a.dispatchKeyEvent(new KeyEvent(at, at, KeyEvent.ACTION_UP, key, 0));
        });
    }

    /** Keeps OK down until this is there (a list tells a hold by the time it lasts), then lets go. */
    static void holdOkUntil(ActivityScenario<MainActivity> scenario, String what, Predicate<MainActivity> there) {
        long at = SystemClock.uptimeMillis();
        send(at, KeyEvent.ACTION_DOWN);
        boolean came = false;
        SystemClock.sleep(400);
        for (int repeat = 1; repeat <= 60 && !came; repeat++) { // as a remote's held key repeats, until it did what it does
            send(at, KeyEvent.ACTION_DOWN, repeat);
            came = Reach.waitFor(scenario, there, 50);
        }
        send(at, KeyEvent.ACTION_UP);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertTrue("Hold OK: " + what + "; in front: " + Reach.read(scenario, a -> (choicesOpen(a) ? "choices from " + Reach.choices(a).get(0)[1] : "no choices")
                + ", highlight on " + a.getCurrentFocus()), came);
    }

    /** Two presses of OK, the second down as the first one's half second ends (Android's lists took that one for a hold); neither is held. */
    static void okTwiceQuickly() {
        long first = SystemClock.uptimeMillis();
        send(first, KeyEvent.ACTION_DOWN);
        send(first, KeyEvent.ACTION_UP);
        SystemClock.sleep(Math.max(0, first + 350 - SystemClock.uptimeMillis()));
        long second = SystemClock.uptimeMillis();
        send(second, KeyEvent.ACTION_DOWN);
        SystemClock.sleep(Math.max(0, first + 650 - SystemClock.uptimeMillis()));
        send(second, KeyEvent.ACTION_UP);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static void send(long downAt, int action) {
        send(downAt, action, 0);
    }

    private static void send(long downAt, int action, int repeat) {
        assertTrue("OK wasn't taken", InstrumentationRegistry.getInstrumentation().getUiAutomation().injectInputEvent(
                new KeyEvent(downAt, SystemClock.uptimeMillis(), action, KeyEvent.KEYCODE_DPAD_CENTER, repeat, 0, KeyCharacterMap.VIRTUAL_KEYBOARD,
                        0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD), true));
    }

    static Channel playing(MainActivity a) {
        return (Channel) Reach.call(a, "current");
    }

    // ------------------------------------------------------------------ lists of choices

    static boolean choicesOpen(MainActivity a) {
        return (boolean) Reach.call(a, "listPickerShowing");
    }

    /** Goes to the row with this value in the list of choices that is open and presses OK on it. */
    static void choose(ActivityScenario<MainActivity> scenario, String value) {
        goTo(scenario, value);
        ok();
    }

    /** Goes to the row with this value in the list of choices, with ▲ ▼; to one far away in a long list, all but the last step at once. */
    static void goTo(ActivityScenario<MainActivity> scenario, String value) {
        assertTrue("no list of choices opened", Reach.waitFor(scenario, a -> choicesOpen(a) && list(a).hasFocus() && laidOut(a)));
        int to = Reach.read(scenario, a -> indexOf(a, value));
        assertTrue("no choice " + value, to >= 0);
        if (Math.abs(to - at(scenario)) > 10) {
            scenario.onActivity(a -> list(a).setSelection(to - 1));
            assertTrue("the list never moved", Reach.waitFor(scenario, a -> list(a).getSelectedItemPosition() == to - 1 && laidOut(a)));
        }
        for (int n = Math.abs(to - at(scenario)); n > 0; n--) Reach.press(to > at(scenario) ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        assertEquals("▲ ▼ never got to " + value, to, at(scenario));
    }

    /** Whether the open list is drawn as it says it is: until then ▲ ▼ go from the row before (a row short on the emulator, 2026-12-29). */
    private static boolean laidOut(MainActivity a) {
        return !list(a).isLayoutRequested() && list(a).getSelectedView() != null;
    }

    private static int at(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> list(a).getSelectedItemPosition());
    }

    private static ListView list(MainActivity a) {
        return (ListView) Reach.field(a, "listPickerList");
    }

    private static int indexOf(MainActivity a, String value) {
        List<String[]> items = Reach.choices(a);
        for (int i = 0; i < items.size(); i++) if (items.get(i)[0].equals(value)) return i;
        return -1;
    }

    // ------------------------------------------------------------------ full screen's options

    static boolean optionsOpen(MainActivity a) {
        return (boolean) Reach.call(a, "quickMenuShowing");
    }

    /** Opens the options with Hold OK. */
    static void openOptions(ActivityScenario<MainActivity> scenario) {
        Reach.hold(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("Hold OK didn't open the options", Reach.waitFor(scenario, Keys::optionsOpen, 5_000));
    }

    /** The options row of this name (its title without the icon), as it is shown; null when there is none. */
    static View option(MainActivity a, String name) {
        String title = (String) Reach.call(a, "option", name);
        for (View row : Reach.optionRows(a)) if (Reach.optionText(row, 0).equals(title)) return row;
        return null;
    }

    /** What the options row of this name says under it. */
    static String optionValue(ActivityScenario<MainActivity> scenario, String name) {
        return Reach.read(scenario, a -> {
            View row = option(a, name);
            assertNotNull("no " + name + " in " + Reach.optionTitles(a), row);
            return Reach.optionText(row, 1);
        });
    }

    /** Goes to the options row of this name with ▲ ▼ and presses OK on it. */
    static void chooseOption(ActivityScenario<MainActivity> scenario, String name) {
        assertTrue("no " + name + " in " + Reach.read(scenario, Reach::optionTitles), Reach.waitFor(scenario, a -> option(a, name) != null));
        okOnRow(scenario, Reach.read(scenario, a -> Reach.optionRows(a).indexOf(option(a, name))));
    }

    /** Goes to this row of what is open in the options (its own rows, a submenu's or a list's) with ▲ ▼ and presses OK on it. */
    static void okOnRow(ActivityScenario<MainActivity> scenario, int row) {
        for (int step = 0; step < 30; step++) {
            int at = Reach.read(scenario, a -> Reach.optionRows(a).indexOf(a.getCurrentFocus()));
            if (at == row) {
                ok();
                return;
            }
            Reach.press(at < row ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        }
        throw new AssertionError("▲ ▼ never got to row " + row + " of " + Reach.read(scenario, Reach::optionTitles));
    }

    /** In the pop-up that Change channel and Add stream open: ▲ to its tabs, ▶ to Recent, then OK on this channel. */
    static void chooseFromRecent(ActivityScenario<MainActivity> scenario, Channel c) {
        assertTrue("the channel pop-up never opened", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "splitPickerShowing")
                && ((List<?>) Reach.field(a, "splitPickerChannels")).size() > 0 && ((View) Reach.field(a, "splitPickerList")).hasFocus()));
        for (int step = 0; step < 6 && !Reach.read(scenario, a -> ((View) Reach.field(a, "splitPickerTabs")).hasFocus()); step++) { // from the list ▶ goes to a letter
            Reach.press(KeyEvent.KEYCODE_DPAD_UP);
        }
        for (int tab = 1; tab <= 2; tab++) { // Groups, then Recent
            int now = tab;
            Reach.press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ didn't go to tab " + tab, Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitPickerTab") == now, 5_000));
        }
        int row = Reach.read(scenario, a -> {
            List<?> listed = (List<?>) Reach.field(a, "splitPickerChannels");
            for (int i = 0; i < listed.size(); i++) if (((Channel) listed.get(i)).key().equals(c.key())) return i;
            return -1;
        });
        assertTrue(c.name + " isn't under Recent", row >= 0);
        // With no groups the highlight is still on the tabs: ▼ goes to the channels.
        for (int step = 0; step < 3 && !Reach.read(scenario, a -> ((View) Reach.field(a, "splitPickerList")).hasFocus()); step++) down();
        for (int step = 0; step < 20; step++) {
            int at = Reach.read(scenario, a -> ((ListView) Reach.field(a, "splitPickerList")).getSelectedItemPosition());
            if (at == row) break;
            Reach.press(at < row ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        }
        assertEquals("▲ ▼ never got to " + c.name, row, (int) Reach.read(scenario, a -> ((ListView) Reach.field(a, "splitPickerList")).getSelectedItemPosition()));
        ok();
        assertTrue("OK didn't close the channel pop-up", Reach.waitFor(scenario, a -> !(boolean) Reach.call(a, "splitPickerShowing"), 5_000));
    }

    // ------------------------------------------------------------------ Settings

    /** Opens Settings and goes to the setting with this title, in whichever section it is, with ▼ and ▶. */
    static View toSetting(ActivityScenario<MainActivity> scenario, String title) {
        scenario.onActivity(a -> {
            if (!(boolean) Reach.call(a, "settingsShowing")) Reach.call(a, "showSettings");
            Reach.call(a, "focusSettingsNav");
        });
        View row = Reach.read(scenario, a -> {
            for (Object r : (List<?>) Reach.field(a, "settingsFocusRows")) if (Reach.texts((View) r).get(0).equals(I18n.t(title))) return (View) r;
            throw new AssertionError("no setting " + title);
        });
        int section = Reach.read(scenario, a -> ((List<?>) Reach.field(a, "settingsSections")).indexOf(row.getParent()));
        for (int step = 0; step < 20; step++) {
            int at = Reach.read(scenario, a -> (int) Reach.field(a, "settingsSectionIndex"));
            if (at == section) break;
            Reach.press(at < section ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        }
        Reach.press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertTrue("OK didn't go into the section of " + title, Reach.waitFor(scenario, a -> ((List<?>) Reach.call(a, "sectionRows")).contains(a.getCurrentFocus()), 5_000));
        for (int step = 0; step < 40 && !Reach.read(scenario, a -> row.isFocused()); step++) {
            boolean above = Reach.read(scenario, a -> {
                List<?> rows = (List<?>) Reach.call(a, "sectionRows");
                return rows.indexOf(a.getCurrentFocus()) > rows.indexOf(row);
            });
            Reach.press(above ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
        }
        String on = Reach.read(scenario, a -> row.isFocused() ? null : a.getCurrentFocus() == null ? "nothing" : Reach.texts(a.getCurrentFocus())
                + (choicesOpen(a) ? ", in an open list of choices" : ""));
        assertNull("▲ ▼ never got to " + title + ": the highlight is on " + on, on);
        return row;
    }

    /** What a setting shows it is set to. */
    static String settingValue(ActivityScenario<MainActivity> scenario, View row) {
        return Reach.read(scenario, a -> {
            List<String> texts = Reach.texts(row);
            return texts.get(texts.size() - 1);
        });
    }

    // ------------------------------------------------------------------ forms

    /** Types into a box as the TV's keyboard does, and presses its Next, Done or Search. */
    static void type(ActivityScenario<MainActivity> scenario, String box, String text, int action) {
        scenario.onActivity(a -> {
            TextView t = (TextView) Reach.field(a, box);
            assertTrue("the highlight isn't in " + box, t.hasFocus());
            t.setText(text);
            t.onEditorAction(action);
        });
    }

    /** Waits until the TV's keyboard is gone, and stays gone for a second: one asked for just before can still come, and it takes the arrows and OK. */
    static void keyboardGone(ActivityScenario<MainActivity> scenario) {
        if (Build.VERSION.SDK_INT < 30) { // older versions don't say
            SystemClock.sleep(1_000);
            return;
        }
        long[] goneSince = {0};
        assertTrue("the keyboard stayed", Reach.waitFor(scenario, a -> {
            boolean gone = a.hasWindowFocus() && !a.getWindow().getDecorView().getRootWindowInsets().isVisible(WindowInsets.Type.ime());
            long now = SystemClock.uptimeMillis();
            if (!gone) goneSince[0] = 0;
            else if (goneSince[0] == 0) goneSince[0] = now;
            return gone && now - goneSince[0] >= 1_000;
        }, 8_000));
    }

    /** Opens the menu's entry of this kind. */
    static void open(ActivityScenario<MainActivity> scenario, int type) {
        scenario.onActivity(a -> {
            for (Object g : (List<?>) Reach.field(a, "groups")) {
                if (((Group) g).type != type) continue;
                Reach.call(a, "openGroup", g);
                Reach.channelList(a).requestFocus();
                return;
            }
            throw new AssertionError("no entry of kind " + type);
        });
    }

    /** With the menu open: goes to this kind of entry with ▲ ▼ and presses OK on it. */
    static void fromMenu(ActivityScenario<MainActivity> scenario, int type) {
        assertTrue("the menu isn't open", Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus()));
        int to = Reach.read(scenario, a -> {
            List<?> all = (List<?>) Reach.field(a, "groups");
            for (int i = 0; i < all.size(); i++) if (((Group) all.get(i)).type == type) return i;
            return -1;
        });
        assertTrue("no entry of kind " + type, to >= 0);
        for (int n = Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()); n != to; n += n < to ? 1 : -1) {
            Reach.press(n < to ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP);
        }
        assertEquals("the menu's entry", to, (int) Reach.read(scenario, a -> Reach.leftMenu(a).getSelectedItemPosition()));
        ok();
    }
}
