package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** The Guide's search (owner, 2026-12-20), with the real channels and their real programs. */
@UnstableApi
@RunWith(AndroidJUnit4.class)
public class GuideSearchTest {
    private Runnable putBack;

    @Before
    public void noFilters() {
        Reach.startOnTheMenu();
        Runnable plays = Reach.keepPlays(), lang = Reach.keep(Reach.prefs("worldtv"), "set_lang", "set_hideGeo", "set_hideFailed"),
                filters = Reach.keep(Reach.prefs("worldtv_state"), "guideCountry", "guideCategory", "primeOnly", "addedOnly");
        Reach.prefs("worldtv").edit().putString("set_lang", "en").remove("set_hideGeo").remove("set_hideFailed").commit();
        Reach.prefs("worldtv_state").edit().remove("guideCountry").remove("guideCategory").remove("primeOnly").remove("addedOnly").commit();
        putBack = () -> {
            plays.run();
            lang.run();
            filters.run();
        };
    }

    @After
    public void filtersAsTheyWere() {
        putBack.run();
    }

    /** 🔍 is an icon like the others; highlighted it is a box, without the keyboard; left, it is an icon again. */
    @Test
    public void theIconOpensIntoABoxWhileItHasTheHighlight() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            assertEquals("among the rows", "icon", search(scenario));
            int rows = Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "guideList")).top);
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("▲ from the first row should go to the search", on(scenario));
            assertEquals("highlighted", "box", search(scenario));
            assertEquals("the rows moved", rows, (int) Reach.read(scenario, a -> Reach.place((View) Reach.field(a, "guideList")).top));
            assertTrue("a filter is out of sight beside the open box", Reach.read(scenario, a -> {
                View first = filters(a).getChildAt(0), scroll = (View) filters(a).getParent();
                return first.getWidth() > 0 && first.getRight() <= scroll.getWidth();
            }));
            if (Build.VERSION.SDK_INT >= 30) assertFalse("the keyboard mustn't open by itself", keyboard(scenario)); // older versions don't say
            String keys = keys(scenario);
            assertTrue("the keys: " + keys, keys.startsWith("OK search Type a name, then ✓ on the keyboard ▶ filters ▼ results ◀ show the menu"));

            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go to the country", onFilter(scenario, 0));
            assertEquals("the highlight beside it", "icon", search(scenario));
            assertTrue("the keys: " + keys(scenario), keys(scenario).startsWith("OK choose ◀ ▶ move along the row ▼ results"));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ should go back to the search", on(scenario));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to the rows", onRows(scenario));
            assertEquals("the highlight in the rows", "icon", search(scenario));

            // The menu opened from the box goes back to it; BACK from the box goes to the rows.
            press(KeyEvent.KEYCODE_DPAD_UP);
            assertTrue(on(scenario));
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertTrue("◀ in the empty box should open the menu", Reach.waitFor(scenario, a -> Reach.leftMenu(a).hasFocus(), 3_000));
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertTrue("▶ should go back to the search", on(scenario));
            assertEquals("back from the menu", "box", search(scenario));
            press(KeyEvent.KEYCODE_BACK);
            assertTrue("BACK should go to the rows", onRows(scenario));
        }
    }

    /**
     * A search lists every channel with that in its name or in the title of a program that isn't over, and no other;
     * its row's highlight is on the program found, hours ahead. ✕ lists everything again, from now.
     */
    @Test
    public void aSearchFindsProgramsAndChannels() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            // A real program that starts hours from now, and isn't on or coming sooner on its channel.
            String title = Reach.read(scenario, GuideSearchTest::laterTitle);
            assertNotNull("no program of hours from now with a title of its own", title);
            Log.i("GuideSearchTest", "searching for " + title);
            type(scenario, title.toUpperCase(Locale.ROOT)); // however it is typed
            TreeSet<String> want = Reach.read(scenario, a -> matches(a, title));
            assertTrue("found nothing to look for", !want.isEmpty() && want.size() < all);
            assertTrue("never listed", Reach.waitFor(scenario, a -> names(a).equals(want), 5_000));
            assertTrue("the highlight left the box while typing", on(scenario));
            scenario.onActivity(a -> {
                assertEquals("the number listed", String.valueOf(want.size()), ((TextView) Reach.field(a, "guideCount")).getText().toString());
                assertTrue("🔍 should be lit", ((View) Reach.field(pill(a), "chip")).isSelected());
                assertNotNull("no ✕", chip(a, "clear"));
                String countries = ((List<String[]>) Reach.call(a, "guideCountries")).get(0)[1];
                assertTrue("the country filter counts what the search leaves: " + countries, countries.endsWith(" " + want.size()));
            });

            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("▼ should go to what was found", onRows(scenario));
            int rows = Math.min(want.size(), 4);
            for (int i = 0; i < rows; i++) {
                final int row = i;
                scenario.onActivity(a -> {
                    assertEquals("the row", row, ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition());
                    Channel c = Reach.guideChannels(a).get(row);
                    // A channel of that name shows what's on now; any other the program found.
                    Guide.Program first = plain(c.name).contains(plain(title)) ? null : firstMatch(a, c, title);
                    String shown = ((TextView) Reach.field(a, "guideProgram")).getText().toString();
                    if (first != null) assertEquals(c.name + "'s program at the top", first.title, shown);
                    long cursor = (long) Reach.field(a, "guideCursor"), now = System.currentTimeMillis();
                    if (first != null && first.start > now) assertEquals("the time highlighted", first.start, cursor);
                    else assertTrue("on now", cursor <= now);
                });
                if (row + 1 < rows) press(KeyEvent.KEYCODE_DPAD_DOWN);
            }

            scenario.onActivity(a -> chip(a, "clear").performClick());
            assertTrue("✕ should list every channel again", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() >= all, 5_000));
            scenario.onActivity(a -> {
                assertEquals("", box(a).getText().toString());
                assertFalse("🔍 still lit", ((View) Reach.field(pill(a), "chip")).isSelected());
                assertTrue("from now again", (long) Reach.field(a, "guideCursor") <= System.currentTimeMillis());
            });
        }
    }

    /**
     * A channel is found by its name alone too. It starts from what's on now, also when a program of hours from now has
     * that name; ◀ ▶ then move along its programs as ever, also when the Guide lists its rows again.
     */
    @Test
    public void aChannelFoundByItsNameStartsFromNow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            String byNameAlone = Reach.read(scenario, a -> channelName(a, c -> firstMatch(a, c, c.name) == null));
            assertNotNull("every channel has a program of its own name", byNameAlone);
            String withProgramLater = Reach.read(scenario, a -> channelName(a, c -> {
                Guide.Program own = firstMatch(a, c, c.name);
                return own != null && own.start > System.currentTimeMillis();
            }));
            assertNotNull("no channel has a program of its own name later", withProgramLater);
            for (String name : new String[]{byNameAlone, withProgramLater}) {
                type(scenario, name);
                assertTrue("never listed: " + name, listed(scenario, name));
                int row = Reach.read(scenario, a -> {
                    for (int i = 0; i < Reach.guideChannels(a).size(); i++) if (Reach.guideChannels(a).get(i).name.equals(name)) return i;
                    return -1;
                });
                assertTrue(name + " isn't among what was found", row >= 0);
                press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue(onRows(scenario));
                for (int i = 0; i < row; i++) press(KeyEvent.KEYCODE_DPAD_DOWN);
                assertTrue(name + " should start from now", Reach.read(scenario, a -> (long) Reach.field(a, "guideCursor") <= System.currentTimeMillis()));
                press(KeyEvent.KEYCODE_DPAD_RIGHT);
                scenario.onActivity(a -> Reach.call(a, "listGuide")); // as a guide file that arrives can do
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue(name + ": ▶ should stay on the later program", Reach.read(scenario,
                        a -> (long) Reach.field(a, "guideCursor") > System.currentTimeMillis()));
            }
        }
    }

    /** The name of a channel like that, with programs to move along. */
    private static String channelName(MainActivity a, java.util.function.Predicate<Channel> like) {
        for (Channel c : Reach.guideChannels(a)) if (programs(a, c).length > 3 && like.test(c)) return c.name;
        return null;
    }

    /** The screen built anew (another menu language, a restored backup) keeps the search. */
    @Test
    public void theGuideComesBackWithItsSearch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            type(scenario, "news");
            assertTrue("never listed", listed(scenario, "news"));
            scenario.recreate();
            assertTrue("the Guide didn't come back as it was", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "guideShowing")
                    && box(a).getText().toString().equals("news") && !names(a).isEmpty() && !(boolean) Reach.field(a, "checkingGuides"), 120_000));
            assertTrue("its rows aren't those of the search", listed(scenario, "news"));
        }
    }

    /** The remote's Search key in the Guide goes to the Guide's own search, ready to type, with the last search gone. */
    @Test
    public void theSearchKeyOpensTheGuidesSearch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            type(scenario, "news");
            assertTrue("never listed", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() < all, 5_000));
            press(KeyEvent.KEYCODE_SEARCH);
            assertTrue("not in the Guide's box", on(scenario));
            scenario.onActivity(a -> {
                assertTrue("the Guide closed", (boolean) Reach.call(a, "guideShowing"));
                assertEquals("", box(a).getText().toString());
                assertTrue("everything is listed again", Reach.guideChannels(a).size() >= all);
                Reach.call(a, "hideKeyboard");
            });
        }
    }

    /**
     * ✓ on the keyboard goes to what was found; the same search isn't made again. With nothing found the highlight
     * stays in the box, and channels changed with CH+/- are those listed once the search is gone.
     */
    @Test
    public void theKeyboardsTickGoesToWhatWasFoundOnce() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            int all = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            scenario.onActivity(a -> { // plays from the Guide's rows
                Object pane = Reach.call(a, "active");
                Reach.set(pane, "playlist", Reach.guideChannels(a));
                Reach.set(pane, "channel", Reach.guideChannels(a).get(0));
            });
            type(scenario, "news");
            assertTrue("never listed", listed(scenario, "news"));
            List<Channel> listed = Reach.read(scenario, Reach::guideChannels);
            scenario.onActivity(a -> box(a).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH));
            assertTrue("✓ should go to what was found", onRows(scenario));
            scenario.onActivity(a -> box(a).setText("news ")); // a space changes nothing
            SystemClock.sleep(800);
            assertTrue("the same search was made again", Reach.read(scenario, a -> Reach.guideChannels(a) == listed));

            scenario.onActivity(a -> Reach.call(pill(a), "focus"));
            type(scenario, "qzxqzxqzx");
            assertTrue("rows for nothing", Reach.waitFor(scenario, a -> Reach.guideChannels(a).isEmpty(), 5_000));
            scenario.onActivity(a -> box(a).onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH));
            assertTrue("the highlight should stay in the box", on(scenario));
            assertEquals("No channels match these filters", Reach.read(scenario, a -> ((TextView) Reach.field(a, "guideEmpty")).getText().toString()));
            scenario.onActivity(a -> chip(a, "clear").performClick());
            assertTrue("every channel again", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() >= all, 5_000));
            assertTrue("✕ should leave the highlight on the filters", Reach.read(scenario, a -> (boolean) Reach.call(a, "isInside",
                    a.getCurrentFocus(), Reach.field(pill(a), "row"))));
            assertTrue("CH+/- still go through an old search", Reach.read(scenario,
                    a -> Reach.field(Reach.call(a, "active"), "playlist") == Reach.guideChannels(a)));
        }
    }

    /**
     * Guide files arriving while searching: one that changes nothing leaves the list alone, one with a program that is
     * searched for lists its channel, and the highlight stays in the box.
     */
    @Test
    public void programsThatArriveWhileSearchingAreFound() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            type(scenario, "qzxqzxqzx");
            assertTrue("rows for nothing", Reach.waitFor(scenario, a -> Reach.guideChannels(a).isEmpty(), 5_000));
            scenario.onActivity(a -> {
                Channel c = ((Map<String, Channel>) Reach.field(a, "guideAll")).values().iterator().next();
                Guide.Ref ref = ((Map<Channel, Guide.Ref>) Reach.field(a, "guideRefs")).get(c);
                Object guide = Reach.field(a, "guide");
                Map<String, Map<String, Guide.Program[]>> files = (Map<String, Map<String, Guide.Program[]>>) Reach.field(guide, "schedules");
                Map<String, Guide.Program[]> real = files.get(ref.file);
                java.util.Set<String> arrived = (java.util.Set<String>) Reach.field(guide, "arrivedFiles");
                try {
                    List<Channel> before = Reach.guideChannels(a);
                    arrived.add(ref.file);
                    Reach.call(a, "onGuideDataArrived");
                    assertTrue("listed again for a file with nothing new", before == Reach.guideChannels(a));

                    Map<String, Guide.Program[]> with = new java.util.HashMap<>(real);
                    long now = System.currentTimeMillis();
                    with.put(ref.id, new Guide.Program[]{new Guide.Program(now - 60_000, now + 3_600_000, "The Qzxqzxqzx Show")});
                    files.put(ref.file, with);
                    arrived.add(ref.file);
                    Reach.call(a, "onGuideDataArrived");
                    assertTrue("its channel isn't listed", names(a).contains(c.key()));
                    assertTrue("the highlight left the box", box(a).hasFocus());
                } finally {
                    files.put(ref.file, real);
                }
            });
        }
    }

    /** Full screen and back: the same search, on the same row and the same program. */
    @Test
    public void fullScreenComesBackToTheSearch() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            open(scenario);
            type(scenario, "news");
            assertTrue("never listed", listed(scenario, "news"));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue(onRows(scenario));
            press(KeyEvent.KEYCODE_DPAD_DOWN);
            String was = Reach.read(scenario, GuideSearchTest::place);
            int listed = Reach.read(scenario, a -> Reach.guideChannels(a).size());
            press(KeyEvent.KEYCODE_DPAD_CENTER); // plays in the corner
            assertTrue("never played", Reach.waitFor(scenario, a -> Reach.call(a, "current") != null, 5_000));
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            assertTrue("never full screen", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "fullscreen"), 5_000));
            Reach.exitFullScreen(scenario);
            assertTrue("not back in the rows", onRows(scenario));
            assertEquals(was, Reach.read(scenario, GuideSearchTest::place));
            assertEquals("the search", "news", Reach.read(scenario, a -> box(a).getText().toString()));
            assertEquals("its rows", listed, (int) Reach.read(scenario, a -> Reach.guideChannels(a).size()));
            assertEquals("icon", search(scenario));
        }
    }

    /** The row highlighted, and its program at the top. */
    private static String place(MainActivity a) {
        ListView list = (ListView) Reach.field(a, "guideList");
        return Reach.guideChannels(a).get(list.getSelectedItemPosition()).key() + " " + ((TextView) Reach.field(a, "guideProgram")).getText();
    }

    // ------------------------------------------------------------------ what is expected, worked out apart from the app

    private static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replace('ς', 'σ');
    }

    private static Guide.Program[] programs(MainActivity a, Channel c) {
        Guide.Ref ref = ((Map<Channel, Guide.Ref>) Reach.field(a, "guideRefs")).get(c);
        Map<String, Map<String, Guide.Program[]>> files = (Map<String, Map<String, Guide.Program[]>>) Reach.field(Reach.field(a, "guide"), "schedules");
        return files.get(ref.file).get(ref.id);
    }

    private static Guide.Program firstMatch(MainActivity a, Channel c, String typed) {
        for (Guide.Program p : programs(a, c)) {
            if (p.stop > System.currentTimeMillis() && plain(p.title).contains(plain(typed))) return p;
        }
        return null;
    }

    private static TreeSet<String> matches(MainActivity a, String typed) {
        TreeSet<String> out = new TreeSet<>();
        for (Channel c : ((Map<String, Channel>) Reach.field(a, "guideAll")).values()) {
            if (plain(c.name).contains(plain(typed)) || firstMatch(a, c, typed) != null) out.add(c.key());
        }
        return out;
    }

    private static TreeSet<String> names(MainActivity a) {
        TreeSet<String> out = new TreeSet<>();
        for (Channel c : Reach.guideChannels(a)) out.add(c.key());
        return out;
    }

    /** Waits until exactly what a search should find is listed; worked out once, as it takes a TV a second or two. */
    private static boolean listed(ActivityScenario<MainActivity> scenario, String typed) {
        TreeSet<String> want = Reach.read(scenario, a -> matches(a, typed));
        return !want.isEmpty() && Reach.waitFor(scenario, a -> names(a).equals(want), 5_000);
    }

    private static String laterTitle(MainActivity a) {
        long soon = System.currentTimeMillis() + 2 * 60 * 60_000L;
        for (Channel c : Reach.guideChannels(a)) {
            for (Guide.Program p : programs(a, c)) {
                if (p.start > soon && p.title.length() >= 6 && firstMatch(a, c, p.title) == p) return p.title;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the screen

    private static void open(ActivityScenario<MainActivity> scenario) {
        Reach.tv(scenario);
        Reach.openGuide(scenario);
        assertTrue("the rows never had the highlight", onRows(scenario));
        scenario.onActivity(a -> ((ListView) Reach.field(a, "guideList")).setSelection(0));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /** As the keyboard does, with the box highlighted. */
    private static void type(ActivityScenario<MainActivity> scenario, String text) {
        scenario.onActivity(a -> {
            Reach.call(pill(a), "focus");
            long at = SystemClock.uptimeMillis();
            Reach.call(a, "forEachGuideMatching", null, null, "any", (java.util.function.Consumer<Channel>) c -> { });
            long every = SystemClock.uptimeMillis() - at;
            box(a).setText(text);
            at = SystemClock.uptimeMillis();
            Reach.call(a, "forEachGuideMatching", null, null, "any", (java.util.function.Consumer<Channel>) c -> { });
            int programs = 0;
            for (Channel c : ((Map<String, Channel>) Reach.field(a, "guideAll")).values()) programs += programs(a, c).length;
            Log.i("GuideSearchTest", "one search of " + programs + " programs: " + (SystemClock.uptimeMillis() - at) + " ms with the count, "
                    + every + " ms with nothing typed");
        });
    }

    private static Object pill(MainActivity a) {
        return Reach.field(a, "guidePill");
    }

    private static EditText box(MainActivity a) {
        return (EditText) Reach.field(pill(a), "box");
    }

    private static LinearLayout filters(MainActivity a) {
        return (LinearLayout) Reach.field(a, "guideFilters");
    }

    private static View chip(MainActivity a, String tag) {
        return filters(a).findViewWithTag(tag);
    }

    /** What shows of the search: "icon" or "box"; anything else is both or neither. */
    private static String search(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> (((View) Reach.field(pill(a), "chip")).isShown() ? "icon" : "") + (box(a).isShown() ? "box" : ""));
    }

    private static boolean on(ActivityScenario<MainActivity> scenario) {
        return Reach.waitFor(scenario, a -> box(a).hasFocus(), 5_000);
    }

    private static boolean onRows(ActivityScenario<MainActivity> scenario) {
        return Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideList")).hasFocus(), 30_000);
    }

    private static boolean onFilter(ActivityScenario<MainActivity> scenario, int at) {
        return Reach.waitFor(scenario, a -> filters(a).getChildAt(at).hasFocus(), 5_000);
    }

    private static boolean keyboard(ActivityScenario<MainActivity> scenario) {
        SystemClock.sleep(600); // it comes up a moment after it is asked for
        return Reach.read(scenario, a -> a.getWindow().getDecorView().getRootWindowInsets().isVisible(WindowInsets.Type.ime()));
    }

    private static String keys(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((TextView) Reach.field(a, "guideKeys")).getText().toString().replaceAll("[\\p{Zs}·]+", " "));
    }

    private static void press(int key) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
}
