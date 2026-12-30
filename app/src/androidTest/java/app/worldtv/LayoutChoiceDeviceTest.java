package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Two real channels in multi-view: Layout lists Side by side, Vertical and Focus, each after its icon, and the
 * streams go where the choice says. Stream health's corners have their icons too, in the pop-up and in Settings.
 */
@RunWith(AndroidJUnit4.class)
public class LayoutChoiceDeviceTest {
    private static final String SIDE = "◫  Side by side", VERTICAL = "⬒  Vertical", FOCUS = "◧  Focus";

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

    /** Where a stream is in the window: left, top, right, bottom. */
    private static int[] place(MainActivity a, int pane) {
        View box = (View) Reach.field(Array.get(Reach.field(a, "panes"), pane), "box");
        int[] at = new int[2];
        box.getLocationInWindow(at);
        return new int[]{at[0], at[1], at[0] + box.getWidth(), at[1] + box.getHeight()};
    }

    private static boolean showing(MainActivity a) {
        return (boolean) Reach.call(a, "quickMenuShowing");
    }

    /** Opens the options on the Layout row and returns what it says. */
    private static String layoutRow(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            Reach.call(a, "showQuickMenu");
            View row = Reach.optionRow(a, "🔲  Layout");
            row.requestFocus();
            return Reach.optionText(row, 1);
        });
    }

    /** Opens Layout's list and returns its rows. */
    private static List<String> layoutList(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            Reach.call(a, "chooseLayout");
            assertEquals("the list is Layout's", "🔲  Layout", ((TextView) Reach.field(a, "quickMenuTitle")).getText().toString());
            return Reach.optionTitles(a);
        });
    }

    private static void choose(ActivityScenario<MainActivity> scenario, String layout) {
        scenario.onActivity(a -> {
            Reach.optionRow(a, layout).performClick();
            assertFalse("the pop-up stayed over the new layout", showing(a));
        });
    }

    @Test
    public void twoStreamsChooseBetweenThreeLayoutsEachAfterItsIcon() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            AtomicReference<Runnable> restore = new AtomicReference<>();
            scenario.onActivity(a -> {
                SharedPreferences prefs = (SharedPreferences) Reach.field(a, "prefs");
                restore.set(Reach.keep(prefs, "set_multiFocus", "set_multiVertical"));
                prefs.edit().putString("set_multiFocus", "off").remove("set_multiVertical").commit();
            });
            try {
                List<Channel> two = Reach.playFullScreen(scenario, 2); // one stream each, so nothing asks which to play
                scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", two, 1));
                assertTrue("multi-view didn't start", Reach.waitFor(scenario, a -> (int) Reach.field(a, "splitCount") == 2
                        && place(a, 1)[2] > place(a, 1)[0]));
                int[] screen = Reach.read(scenario, a -> {
                    View root = (View) Reach.field(a, "root");
                    return new int[]{root.getWidth(), root.getHeight()};
                });

                // As it starts: side by side, and the row says so after its icon.
                int[] sideCaptions = new int[1];
                scenario.onActivity(a -> {
                    sideCaptions[0] = (int) Reach.field(Array.get(Reach.field(a, "panes"), 0), "baseCaptionSize");
                    assertTrue("captions smaller than a whole screen's: " + sideCaptions[0], sideCaptions[0] > 0 && sideCaptions[0] < 26);
                    assertEquals("the second stream is right of the first", place(a, 0)[2], place(a, 1)[0]);
                    assertEquals(place(a, 0)[1], place(a, 1)[1]);
                });
                assertEquals(SIDE, layoutRow(scenario));
                assertEquals(Arrays.asList(SIDE, VERTICAL, FOCUS), layoutList(scenario));
                scenario.onActivity(a -> assertSame("the list starts on the layout in use", Reach.optionRow(a, SIDE), a.getCurrentFocus()));

                // Vertical: one above the other, each across the whole screen.
                choose(scenario, VERTICAL);
                assertTrue("the streams never went one above the other", Reach.waitFor(scenario, a ->
                        place(a, 1)[1] == place(a, 0)[3] && place(a, 1)[1] > 0));
                scenario.onActivity(a -> {
                    for (int pane = 0; pane < 2; pane++) {
                        assertEquals("stream " + pane + " starts at the left edge", 0, place(a, pane)[0]);
                        assertEquals("stream " + pane + " goes across the screen", screen[0], place(a, pane)[2]);
                    }
                    assertEquals("the two fill the screen's height", screen[1], place(a, 1)[3]);
                    assertEquals("captions as large as side by side, for a picture as wide", sideCaptions[0],
                            (int) Reach.field(Array.get(Reach.field(a, "panes"), 0), "baseCaptionSize"));
                    SharedPreferences prefs = (SharedPreferences) Reach.field(a, "prefs");
                    assertEquals("on", prefs.getString("set_multiVertical", ""));
                    assertEquals("off", prefs.getString("set_multiFocus", ""));

                    // ▼ and ▲ go from one to the other now, ▶ and ◀ nowhere.
                    Object panes = Reach.field(a, "panes");
                    Reach.call(a, "showSplitBar");
                    int start = (int) Reach.field(a, "splitActive"), other = 1 - start;
                    Reach.call(a, "moveSplitFocus", 1);
                    Reach.call(a, "moveSplitFocus", 3);
                    assertEquals("▶ or ◀ moved the highlight", start, (int) Reach.field(a, "splitActive"));
                    Reach.call(a, "moveSplitFocus", start == 0 ? 2 : 0);
                    assertEquals(start == 0 ? "▼ didn't go down" : "▲ didn't go up", other, (int) Reach.field(a, "splitActive"));
                    assertSame(Array.get(panes, other), Reach.call(a, "active"));
                });
                assertEquals(VERTICAL, layoutRow(scenario));
                layoutList(scenario);
                scenario.onActivity(a -> assertSame("the list starts on the layout in use", Reach.optionRow(a, VERTICAL), a.getCurrentFocus()));

                // Focus: the highlighted stream large, the other beside it.
                int large = Reach.read(scenario, a -> (int) Reach.field(a, "splitActive"));
                choose(scenario, FOCUS);
                assertTrue("the highlighted stream never grew", Reach.waitFor(scenario, a ->
                        place(a, large)[3] - place(a, large)[1] == screen[1] && place(a, large)[2] - place(a, large)[0] > screen[0] / 2));
                assertEquals(FOCUS, layoutRow(scenario));
                scenario.onActivity(a -> assertEquals("on", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_multiFocus", "")));

                // Back from Focus: one above the other again, as it was left.
                layoutList(scenario);
                choose(scenario, VERTICAL);
                assertTrue("the streams never went back one above the other", Reach.waitFor(scenario, a ->
                        place(a, 1)[1] == place(a, 0)[3] && place(a, 0)[2] == screen[0]));

                // And side by side again.
                layoutRow(scenario);
                layoutList(scenario);
                choose(scenario, SIDE);
                assertTrue("the streams never went side by side again", Reach.waitFor(scenario, a ->
                        place(a, 1)[0] == place(a, 0)[2] && place(a, 1)[1] == place(a, 0)[1] && place(a, 0)[3] == screen[1]));
                scenario.onActivity(a -> assertEquals("off", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_multiVertical", "")));
            } finally {
                scenario.onActivity(a -> restore.get().run());
            }
        }
    }

    /** Two streams left one above the other are that way again the next time multi-view starts. */
    @Test
    public void multiViewStartsInTheLayoutItWasLeftIn() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            AtomicReference<Runnable> restore = new AtomicReference<>();
            scenario.onActivity(a -> {
                SharedPreferences prefs = (SharedPreferences) Reach.field(a, "prefs");
                restore.set(Reach.keep(prefs, "set_multiFocus", "set_multiVertical"));
                prefs.edit().putString("set_multiFocus", "off").putString("set_multiVertical", "on").commit();
            });
            try {
                List<Channel> two = Reach.playFullScreen(scenario, 2);
                scenario.onActivity(a -> Reach.call(a, "addMultiViewStream", two, 1));
                assertTrue("multi-view didn't start one above the other", Reach.waitFor(scenario, a ->
                        (int) Reach.field(a, "splitCount") == 2 && place(a, 1)[1] == place(a, 0)[3] && place(a, 1)[1] > 0
                                && place(a, 0)[0] == place(a, 1)[0]));
                assertEquals(VERTICAL, layoutRow(scenario));
            } finally {
                scenario.onActivity(a -> restore.get().run());
            }
        }
    }

    /**
     * Where captions go is a position too (owner, 2026-12-28: "all of the options that have to do with positions
     * have icons in front of the options"): Top, Middle and Bottom each have their icon in the options pop-up's
     * Closed captions rows and list, and in Settings; a size has none. The website's list keeps the names alone.
     */
    @Test
    public void whereCaptionsGoHasItsIcons() throws Exception {
        Runnable restore = Reach.keep(Reach.prefs("worldtv"), "set_captionPosition", "set_captions");
        Reach.prefs("worldtv").edit().putString("set_captionPosition", "bottom").putString("set_captions", "off").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.playFullScreen(scenario, 1);
            scenario.onActivity(a -> {
                Reach.call(a, "showQuickMenu");
                Reach.call(a, "showCaptionMenu", 0);
                assertEquals("no looks while captions are off (owner, 2026-12-29)", java.util.Collections.singletonList("Show captions"), Reach.optionTitles(a));
                Reach.optionRow(a, "Show captions").performClick();
                assertEquals(Arrays.asList("Show captions", "Size", "Placement"), Reach.optionTitles(a));
                assertEquals("▄  Bottom", Reach.optionText(Reach.optionRow(a, "Placement"), 1));
                assertEquals("a size has no icon", "100%", Reach.optionText(Reach.optionRow(a, "Size"), 1));
                Reach.optionRow(a, "Placement").requestFocus();
                Reach.optionRow(a, "Placement").performClick();
                assertEquals(Arrays.asList("▀  Top", "▬  Middle", "▄  Bottom"), Reach.optionTitles(a));
                assertSame("the list starts on the place in use", Reach.optionRow(a, "▄  Bottom"), a.getCurrentFocus());
                Reach.optionRow(a, "▀  Top").performClick();
                assertEquals("back in the captions' rows, with the new place", "▀  Top", Reach.optionText(Reach.optionRow(a, "Placement"), 1));
                assertEquals("top", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_captionPosition", ""));
                Reach.call(a, "hideQuickMenu");
            });
            Reach.exitFullScreen(scenario);
            scenario.onActivity(a -> {
                Reach.call(a, "showSettings");
                List<String> texts = Reach.texts((View) Reach.field(a, "root"));
                assertTrue("Settings' row doesn't say the place after its icon: " + texts, texts.contains("▀  Top  ›"));
                assertFalse("the row says it without the icon", texts.contains("Top  ›"));
            });
            String site = Reach.read(scenario, a -> String.valueOf(Reach.call(Reach.field(a, "settingsModel"), "json")));
            assertTrue(site, site.contains("[\"top\",\"Top\"]") && site.contains("[\"center\",\"Middle\"]") && site.contains("[\"bottom\",\"Bottom\"]"));
            for (String icon : new String[]{"▀", "▬", "▄"}) assertFalse("an icon the website can't draw: " + icon, site.contains(icon));
        } finally {
            restore.run();
        }
    }

    /** Each corner stream health can go in has its icon in front: in the options pop-up, its list, and Settings. */
    @Test
    public void theCornersOfStreamHealthHaveTheirIcons() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            AtomicReference<Runnable> restore = new AtomicReference<>();
            scenario.onActivity(a -> {
                SharedPreferences prefs = (SharedPreferences) Reach.field(a, "prefs");
                restore.set(Reach.keep(prefs, "set_health", "set_healthCorner", "set_captions", "set_skipBrokenZap"));
                prefs.edit().putString("set_health", "on").putString("set_healthCorner", "top-right").commit();
            });
            try {
                Reach.playFullScreen(scenario, 1);
                scenario.onActivity(a -> {
                    Reach.call(a, "showQuickMenu");
                    Reach.call(a, "showHealthMenu", 0);
                    assertEquals("◳  Top right", Reach.optionText(Reach.optionRow(a, "Stream health position"), 1));
                    Reach.optionRow(a, "Stream health position").requestFocus();
                    Reach.call(a, "chooseHealthCorner");
                    assertEquals(Arrays.asList("◰  Top left", "◳  Top right", "◱  Bottom left", "◲  Bottom right"), Reach.optionTitles(a));
                    assertSame("the list starts on the corner in use", Reach.optionRow(a, "◳  Top right"), a.getCurrentFocus());
                    Reach.optionRow(a, "◱  Bottom left").performClick();
                    assertEquals("back in stream health's rows, with the new corner", "◱  Bottom left", Reach.optionText(Reach.optionRow(a, "Stream health position"), 1));
                    assertEquals("bottom-left", ((SharedPreferences) Reach.field(a, "prefs")).getString("set_healthCorner", ""));
                    // Turned off and on again on the website, with these rows open.
                    SettingsModel site = (SettingsModel) Reach.field(a, "settingsModel");
                    site.set("health", "off");
                    assertEquals(java.util.Collections.singletonList("Stream health"), Reach.optionTitles(a));
                    assertEquals("Hidden", Reach.optionText(Reach.optionRow(a, "Stream health"), 1));
                    assertSame("the highlight is lost", Reach.optionRow(a, "Stream health"), a.getCurrentFocus());
                    site.set("health", "on");
                    assertEquals(Arrays.asList("Stream health", "Stream health position"), Reach.optionTitles(a));
                    // Another setting changed there leaves these rows alone (audit of 2026-12-29).
                    View row = Reach.optionRow(a, "Stream health position");
                    String zap = ((SharedPreferences) Reach.field(a, "prefs")).getString("set_skipBrokenZap", "on");
                    site.set("skipBrokenZap", zap.equals("on") ? "off" : "on");
                    site.set("skipBrokenZap", zap);
                    assertSame("made again for a setting they don't show", row, Reach.optionRow(a, "Stream health position"));
                    // The list of corners is open when the tile is hidden there: back to its rows (the same audit).
                    row.requestFocus();
                    row.performClick();
                    assertEquals(4, Reach.optionTitles(a).size());
                    site.set("health", "off");
                    assertEquals(java.util.Collections.singletonList("Stream health"), Reach.optionTitles(a));
                    assertSame(Reach.optionRow(a, "Stream health"), a.getCurrentFocus());
                    // And the options' own row says what was changed there.
                    Reach.call(a, "backFromQuickMenu");
                    assertEquals("Hidden", Reach.optionText(Reach.optionRow(a, "📊  Stream health"), 1));
                    site.set("health", "on");
                    assertEquals("Shown", Reach.optionText(Reach.optionRow(a, "📊  Stream health"), 1));
                    // Placement has the highlight when captions are turned off there: it goes to Show captions.
                    site.set("captions", "on");
                    Reach.call(a, "showCaptionMenu", 2);
                    assertSame(Reach.optionRow(a, "Placement"), a.getCurrentFocus());
                    site.set("captions", "off");
                    assertEquals(java.util.Collections.singletonList("Show captions"), Reach.optionTitles(a));
                    assertSame(Reach.optionRow(a, "Show captions"), a.getCurrentFocus());
                    // Changed under an update's offer with another TV's question over that: each keeps the highlight
                    // until it closes, and then the rows say it (review of the same day).
                    Reach.set(a, "updateRelease", Reach.release("2999.1.1", "Test"));
                    Reach.call(a, "showUpdatePopup");
                    View offer = a.getCurrentFocus();
                    assertTrue((boolean) Reach.call(a, "isInside", offer, Reach.field(a, "updatePopup")));
                    Reach.call(a, "showSyncQuestion", new TvSync.Question(false, "Test TV"));
                    View question = a.getCurrentFocus();
                    site.set("captions", "on");
                    assertSame("the question lost the highlight", question, a.getCurrentFocus());
                    Reach.call(a, "hideSyncQuestion", (Object) null);
                    assertSame("the offer lost the highlight", offer, a.getCurrentFocus());
                    Reach.call(a, "hideUpdatePopup");
                    assertEquals(Arrays.asList("Show captions", "Size", "Placement"), Reach.optionTitles(a));
                    assertSame(Reach.optionRow(a, "Show captions"), a.getCurrentFocus());
                    Reach.call(a, "hideQuickMenu");
                });
                Reach.exitFullScreen(scenario);
                scenario.onActivity(a -> {
                    Reach.call(a, "showSettings");
                    List<String> texts = Reach.texts((View) Reach.field(a, "root"));
                    assertTrue("Settings' row doesn't say its corner after its icon: " + texts, texts.contains("◱  Bottom left  ›"));
                    assertFalse("the row says it without the icon", texts.contains("Bottom left  ›"));
                });
                // The website's list of choices is the browser's own: names alone, which it can show.
                String site = Reach.read(scenario, a -> String.valueOf(Reach.call(Reach.field(a, "settingsModel"), "json")));
                assertTrue(site, site.contains("[\"bottom-left\",\"Bottom left\"]") && site.contains("[\"top-right\",\"Top right\"]"));
                for (String icon : new String[]{"◰", "◳", "◱", "◲"}) assertFalse("an icon the website can't draw: " + icon, site.contains(icon));
            } finally {
                scenario.onActivity(a -> restore.get().run());
            }
        }
    }
}
