package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Guide with the real catalog and guides, while they load: the rows say so themselves, so no
 * pop-up does, there or after it, and each file that arrives doesn't build the filters again.
 */
@RunWith(AndroidJUnit4.class)
public class GuideLoadingTest {

    /**
     * Owner (2026-12-17): closing the Guide while its files are still being downloaded says nothing about it. The
     * files kept on the TV go first, so that real ones are on their way when it closes.
     */
    @Test
    public void closingTheGuideWhileItDownloadsShowsNoPopUp() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            List<String> said = new ArrayList<>();
            scenario.onActivity(a -> {
                for (File f : new File(a.getFilesDir(), "guide").listFiles()) if (!f.getName().startsWith("guides.txt")) f.delete();
                Object guide = Reach.field(a, "guide");
                Reach.call(guide, "clearSchedules");
                Reach.call(a, "fillGuide");
                assertTrue("no guide file is being downloaded", !((Collection<?>) Reach.field(guide, "pending")).isEmpty());
                Reach.call(a, "hideGuide");
            });
            long end = SystemClock.uptimeMillis() + 4_000; // the pop-up comes up after 0.4 s
            while (SystemClock.uptimeMillis() < end) {
                said.addAll(Reach.read(scenario, a -> {
                    View busy = (View) Reach.field(a, "busy");
                    List<String> now = new ArrayList<>(((Map<?, String>) Reach.field(busy, "jobs")).values());
                    if (busy.getVisibility() == View.VISIBLE) now.add("shown: " + ((TextView) Reach.field(busy, "label")).getText());
                    return now;
                }));
                SystemClock.sleep(30);
            }
            assertEquals("what the pop-up said", new LinkedHashSet<String>(), new LinkedHashSet<>(said));
        }
    }

    /** Opened with no network, the Guide went on saying that it couldn't be loaded with the network back (audit of 2026-12-29). */
    @Test
    public void aGuideThatCouldntBeLoadedAsksAgainByItself() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            scenario.onActivity(a -> {
                Reach.set(Reach.field(a, "guide"), "index", null);
                ((Map<?, ?>) Reach.field(a, "guideRefs")).clear();
                Reach.set(a, "retryGuideIndex", SystemClock.elapsedRealtime() + 60_000); // it just failed
                ((Runnable) Reach.field(a, "guideTick")).run();
            });
            SystemClock.sleep(1_500);
            scenario.onActivity(a -> {
                assertEquals("asked again at once", false, Reach.call(Reach.field(a, "guide"), "hasIndex"));
                Reach.set(a, "retryGuideIndex", SystemClock.elapsedRealtime());
                ((Runnable) Reach.field(a, "guideTick")).run();
            });
            assertTrue("it never came back", Reach.waitFor(scenario, a -> !((Map<?, ?>) Reach.field(a, "guideRefs")).isEmpty(), 30_000));
        }
    }

    @Test
    public void anArrivingGuideKeepsTheFiltersButANewFilterRebuildsThem() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            AtomicReference<View> first = new AtomicReference<>(), after = new AtomicReference<>();
            scenario.onActivity(a -> {
                first.set(filters(a).getChildAt(0));
                Reach.call(a, "fillGuide"); // what each arriving file does
                after.set(filters(a).getChildAt(0));
            });
            assertSame("the filters were built again for a guide file", first.get(), after.get());

            AtomicReference<String> country = new AtomicReference<>(), category = new AtomicReference<>();
            try {
                scenario.onActivity(a -> {
                    country.set((String) Reach.field(a, "guideCountry"));
                    category.set((String) Reach.field(a, "guideCategory"));
                    Reach.call(a, "setGuideFilters", "US".equals(country.get()) ? "GB" : "US", category.get());
                    Reach.call(a, "listGuide");
                    after.set(filters(a).getChildAt(0));
                });
                assertNotSame("a new country should show on its filter", first.get(), after.get());
            } finally {
                scenario.onActivity(a -> {
                    Reach.call(a, "setGuideFilters", country.get(), category.get());
                    Reach.call(a, "hideGuide");
                });
            }
        }
    }

    /**
     * Each guide file that arrives fills the Guide again. The rows' channel names and details scroll when they
     * are too long, and setting the same text again starts that over: it must be left as it is.
     */
    @Test
    public void anArrivingGuideLeavesTheRowsScrollingTextAlone() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            List<String> setAgain = new ArrayList<>();
            List<TextView> watched = new ArrayList<>();
            TextWatcher watcher = new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { setAgain.add(s.toString()); }
                @Override public void afterTextChanged(Editable s) { }
            };
            try {
                scenario.onActivity(a -> {
                    rowTexts(a, watched);
                    for (TextView t : watched) t.addTextChangedListener(watcher);
                    Reach.call(a, "fillGuide"); // what each arriving file does
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // the rows are bound again
                scenario.onActivity(a -> {
                    List<TextView> now = new ArrayList<>();
                    rowTexts(a, now);
                    assertEquals("the same rows should still be on screen", watched, now);
                });
                assertTrue("no rows to look at", watched.size() >= 4);
                assertEquals("rows whose text was set again", new ArrayList<String>(), setAgain);
            } finally {
                scenario.onActivity(a -> {
                    for (TextView t : watched) t.removeTextChangedListener(watcher);
                    Reach.call(a, "hideGuide");
                });
            }
        }
    }

    /** The channel name and details of every row on screen. */
    private static void rowTexts(MainActivity a, List<TextView> out) {
        ListView list = (ListView) Reach.field(a, "guideList");
        for (int i = 0; i < list.getChildCount(); i++) {
            Object h = list.getChildAt(i).getTag();
            out.add((TextView) Reach.field(h, "name"));
            out.add((TextView) Reach.field(h, "meta"));
        }
    }

    /**
     * Whole lines only (owner, 2026-12-17), two at least; one with more of them moves up through them as under the preview, for the
     * card is as that one is (owner, 2026-12-30), with all its text there to move to and nothing in "…" before it has.
     */
    @Test
    public void aDescriptionTooLongForTheCardMovesUpThroughItsLines() {
        StringBuilder words = new StringBuilder();
        while (words.length() < 420) words.append("A family moves to the country, ");
        String real = words.substring(0, 420), thai = new String(new char[20]).replace("\0", "ครอบครัวย้ายไปอยู่ที่ ชนบท ");
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            for (String text : new String[]{"A short one.", thai, real}) {
                List<String> cut = new ArrayList<>();
                describe(scenario, text, cut);
                assertEquals("cut", "[]", cut.toString());
                int[] lines = Reach.read(scenario, a -> {
                    TextView d = (TextView) Reach.field(a, "guideDescription");
                    return new int[]{d.getLineCount(), d.getMaxLines()};
                });
                if (text.equals(real)) assertTrue("room for " + lines[1] + " lines", lines[1] >= 2 && lines[0] > lines[1]);
                if (text.length() < 20) assertEquals(1, lines[0]);
            }
            assertTrue("it never moved", Reach.waitFor(scenario, a -> {
                TextView d = (TextView) Reach.field(a, "guideDescription");
                if (real.contentEquals(d.getText())) {
                    if (d.getScrollY() == 0) assertEquals("dimmed while it stands still", 0f, (float) Reach.call(d, "getBottomFadingEdgeStrength"), 0);
                    return d.getScrollY() > 0;
                }
                d.setText(real); // the app put its own back
                return false;
            }, 20_000));
            assertTrue("its last lines are dimmed", Reach.waitFor(scenario, a -> {
                TextView d = (TextView) Reach.field(a, "guideDescription");
                return d.getScrollY() + d.getHeight() >= d.getLayout().getHeight() - 1 && (float) Reach.call(d, "getTopFadingEdgeStrength") == 0;
            }, 20_000));
        }
    }

    /** Owner (2026-12-17): Discovery's and Destination America's descriptions seemed cut off: none in their real guides has a line cut. */
    @Test
    public void discoveryDescriptionsHaveNoLineCut() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            List<String> cut = new ArrayList<>(), all = discoveryDescriptions(scenario);
            for (String text : all) describe(scenario, text, cut);
            assertTrue("cut off " + cut.size() + " of " + all.size() + ": " + cut, cut.isEmpty());
        }
    }

    /** The text put in the Guide's card as the app does; into cut goes one with a line cut by its edge, or with some of it left out. */
    private static void describe(ActivityScenario<MainActivity> scenario, String text, List<String> cut) {
        scenario.onActivity(a -> {
            ((TextView) Reach.field(a, "guideDescription")).setText(text);
            Reach.call(a, "fitGuideDescription"); // as showGuideDetails does for each new one
        });
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        scenario.onActivity(a -> {
            TextView d = (TextView) Reach.field(a, "guideDescription");
            android.text.Layout shown = d.getLayout();
            int seen = Math.min(shown.getLineCount(), d.getMaxLines());
            if (shown.getEllipsisCount(shown.getLineCount() - 1) > 0 || shown.getLineTop(seen) > d.getHeight() || d.getBottom() > ((View) d.getParent()).getHeight()) {
                cut.add(text.length() + ": " + text);
            }
        });
    }

    /** The 40 longest descriptions in the real guides of the Guide's Discovery and Destination America channels. */
    private static List<String> discoveryDescriptions(ActivityScenario<MainActivity> scenario) {
        List<Object> refs = Reach.read(scenario, a -> {
            List<Object> out = new ArrayList<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) Reach.field(a, "guideRefs")).entrySet()) {
                String name = ((Channel) e.getKey()).name.toLowerCase(java.util.Locale.ROOT);
                if (name.contains("discovery") || name.contains("destination america")) out.add(e.getValue());
            }
            return out;
        });
        assertTrue("no Discovery channel with a guide", !refs.isEmpty());
        assertTrue("their guides never loaded", Reach.waitFor(scenario, a -> {
            Object guide = Reach.field(a, "guide");
            for (Object r : refs) if (Reach.call(guide, "programs", r, (Runnable) () -> { }) == null) return false;
            return true;
        }, 60_000));
        java.util.Set<String> longest = new java.util.TreeSet<>((x, y) -> y.length() != x.length() ? y.length() - x.length() : x.compareTo(y));
        scenario.onActivity(a -> {
            Object guide = Reach.field(a, "guide");
            for (Object r : refs) {
                for (Guide.Program p : (Guide.Program[]) Reach.call(guide, "programs", r, (Runnable) () -> { })) {
                    if (!p.description.isEmpty()) longest.add(p.description);
                }
            }
        });
        assertTrue("no program has a description", !longest.isEmpty());
        List<String> out = new ArrayList<>(longest);
        return out.subList(0, Math.min(40, out.size()));
    }

    /**
     * Owner (2026-12-17): the Guide's preview is the browse screen's size and in the same
     * place, 16:9, with nothing but its card beside it, and the list under it shows one more channel than it did (four), every row whole.
     */
    @Test
    public void thePreviewIsWhereTheBrowseScreensIsAndFiveRowsShowWhole() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            AtomicReference<String> sizes = new AtomicReference<>(), bars = new AtomicReference<>();
            AtomicReference<Integer> rows = new AtomicReference<>();
            scenario.onActivity(a -> {
                View slot = (View) Reach.field(a, "guideSlot"), browse = (View) Reach.field(a, "previewSlot");
                int[] at = new int[2], browseAt = new int[2];
                slot.getLocationOnScreen(at);
                browse.getLocationOnScreen(browseAt);
                sizes.set(slot.getWidth() + "x" + slot.getHeight() + " at " + at[0] + "," + at[1]
                        + " / " + browse.getWidth() + "x" + browse.getHeight() + " at " + browseAt[0] + "," + browseAt[1]);
                ListView list = (ListView) Reach.field(a, "guideList");
                int whole = 0;
                for (int i = 0; i < list.getChildCount(); i++) {
                    View row = list.getChildAt(i);
                    if (row.getTop() >= 0 && row.getBottom() <= list.getHeight() && row.getHeight() > 0) whole++;
                }
                rows.set(whole);
                List<View> plain = new ArrayList<>();
                collectPlainViews((View) slot.getParent(), slot, plain);
                bars.set(plain.size() + " " + plain);
            });
            String[] both = sizes.get().split(" / ");
            assertEquals("the Guide's preview / the browse screen's", both[1], both[0]);
            String[] wh = both[0].split(" at ")[0].split("x");
            assertEquals("the preview should stay 16:9: " + both[0], Integer.parseInt(wh[0]) * 9 / 16f, Integer.parseInt(wh[1]), 2);
            assertTrue("nothing but text should sit beside the preview: " + bars.get(), bars.get().startsWith("0 "));
            assertEquals("whole channel rows under the preview", 5, rows.get().intValue());
        }
    }

    /**
     * Under the preview, right below the stream's info: what is on now in what plays, its title and description, whole
     * and never scrolling (owner, 2026-12-20); cut short only where the keys under it would leave the screen. The same
     * program the Guide has for that row now.
     */
    @Test
    public void thePreviewSaysWhatIsOnNow() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            AtomicReference<String> expected = new AtomicReference<>();
            assertTrue("no row of the Guide has a description for now", Reach.waitFor(scenario, a -> {
                List<Channel> rows = Reach.guideChannels(a);
                for (int i = 0; i < rows.size(); i++) {
                    Guide.Program[] all = (Guide.Program[]) Reach.call(a, "guidePrograms", i);
                    Guide.Program now = all == null ? null : Guide.now(all, System.currentTimeMillis());
                    if (now == null || now.description.isEmpty() || now.stop - System.currentTimeMillis() < 120_000) continue;
                    expected.set(now.title + "\n" + now.description);
                    Reach.previewFromGuide(a, i);
                    return true;
                }
                return false;
            }, 120_000));
            scenario.onActivity(a -> Reach.call(a, "hideGuide"));
            assertTrue("the preview never said what is on: " + expected.get(), Reach.waitFor(scenario,
                    a -> expected.get().equals(((TextView) Reach.field(a, "nowTitle")).getText() + "\n" + ((TextView) Reach.field(a, "nowProgram")).getText()), 60_000));
            scenario.onActivity(a -> {
                TextView title = (TextView) Reach.field(a, "nowTitle"), line = (TextView) Reach.field(a, "nowProgram"), when = (TextView) Reach.field(a, "nowWhen");
                assertTrue("shown", line.isShown() && title.isShown() && when.isShown());
                // Under the channel and a line (owner, 2026-12-30), the title with its hours at the right, then the description.
                int[] tops = {top(a, "nowName"), top(a, "nowMeta"), top(a, "nowRule"), top(a, "nowTitle"), top(a, "nowProgram"), top(a, "hintsView")};
                for (int i = 1; i < tops.length; i++) assertTrue("out of order: " + java.util.Arrays.toString(tops), tops[i] > tops[i - 1]);
                assertTrue("never scrolls sideways", line.getEllipsize() != android.text.TextUtils.TruncateAt.MARQUEE && !line.isSelected());
                // Its hours alone (owner, 2026-12-30: "remove the timer part from the program cards").
                assertEquals(Reach.call(a, "programHours", Reach.call(a, "programNow", Reach.call(a, "active"))), when.getText().toString());
                assertTrue("over each other", title.getRight() < when.getLeft());
                View keys = (View) Reach.field(a, "hintsView"), column = (View) Reach.field(a, "rightPane");
                assertTrue("the keys under it stay on screen", keys.getBottom() <= column.getHeight());
                // Cut short only when one more line would push the keys off the screen.
                android.text.Layout text = line.getLayout();
                View room = (View) Reach.field(a, "previewRoom");
                assertTrue("cut short with room for more: " + text.getLineCount() + " lines, room " + room.getHeight(),
                        text.getHeight() <= line.getHeight() - line.getPaddingTop() || room.getHeight() < line.getLineHeight());
            });
            // Shown, it is left alone: nothing laid out again while the screen is idle (owner, 2026-12-17: audit the UI).
            // Once the picture shows: that is a real update.
            assertTrue("the preview never played", Reach.waitFor(scenario, a -> {
                Object pane = Reach.call(a, "active");
                return !((View) Reach.field(pane, "spinner")).isShown() && (boolean) Reach.call(pane, "running");
            }, 60_000));
            scenario.onActivity(a -> Reach.call(a, "finishSettings")); // its last step lays out once, some seconds after a start
            SystemClock.sleep(1_000);
            int[] layouts = {0};
            java.util.Map<View, String> seen = new java.util.HashMap<>();
            List<String> changed = new ArrayList<>();
            View[] root = {null};
            scenario.onActivity(a -> snap(root[0] = a.getWindow().getDecorView(), seen, null));
            android.view.ViewTreeObserver.OnGlobalLayoutListener count = () -> {
                layouts[0]++;
                snap(root[0], seen, changed);
            };
            scenario.onActivity(a -> a.getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(count));
            SystemClock.sleep(5_000);
            scenario.onActivity(a -> {
                a.getWindow().getDecorView().getViewTreeObserver().removeOnGlobalLayoutListener(count);
                assertEquals("laid out again while idle: " + changed, 0, layouts[0]);
            });
        }
    }

    /**
     * On the picture in the Guide, "Now playing" with the channel's name while the highlight is elsewhere (owner,
     * 2026-12-31); not on its own row, paused, nor beside a list, whose panel says it.
     */
    @Test
    public void thePictureNamesWhatPlaysWhileTheHighlightIsElsewhere() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            AtomicReference<String> plays = new AtomicReference<>();
            scenario.onActivity(a -> {
                plays.set(Reach.guideChannels(a).get(0).name);
                android.widget.ListView rows = (android.widget.ListView) Reach.field(a, "guideList");
                rows.requestFocus();
                rows.setSelection(0);
                Reach.previewFromGuide(a, 0);
            });
            assertTrue("on its own row", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideList")).hasFocus() && noted(a).isEmpty()));
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_DOWN);
            assertTrue("on another row", Reach.waitFor(scenario, a -> noted(a).equals(plays.get())));
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_UP);
            assertTrue("back on its row", Reach.waitFor(scenario, a -> noted(a).isEmpty()));
            Reach.press(android.view.KeyEvent.KEYCODE_BACK);
            assertTrue("in the menu", Reach.waitFor(scenario, a -> noted(a).equals(plays.get())));
            scenario.onActivity(a -> {
                Reach.call(a, "pause");
                assertEquals("paused", "", noted(a));
                Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                assertEquals("played on", plays.get(), noted(a));
                Reach.call(a, "hideGuide");
                assertEquals("beside a list", "", noted(a));
            });
        }
    }

    /** What the note on the picture names; nothing while it isn't there. */
    private static String noted(MainActivity a) {
        return ((View) Reach.field(a, "previewNote")).getVisibility() == View.VISIBLE ? ((TextView) Reach.field(a, "previewNoteName")).getText().toString() : "";
    }

    private static int top(MainActivity a, String view) {
        return Reach.place((View) Reach.field(a, view)).top;
    }

    /** Where each view is and what it says, or that it is hidden; with {@code changed}, notes what differs from before. */
    private static void snap(View v, java.util.Map<View, String> seen, List<String> changed) {
        int[] at = new int[2];
        v.getLocationInWindow(at);
        String now = v.getVisibility() != View.VISIBLE ? "hidden" : at[0] + "," + at[1] + " " + v.getWidth() + "x" + v.getHeight()
                + (v instanceof TextView ? " " + ((TextView) v).getText() : "");
        String was = seen.put(v, now);
        if (changed != null && !now.equals(was)) changed.add(v.getClass().getSimpleName() + ": " + was + " -> " + now);
        if (v.getVisibility() != View.VISIBLE || !(v instanceof ViewGroup)) return;
        for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) snap(((ViewGroup) v).getChildAt(i), seen, changed);
    }

    /**
     * The line for now stays under the times over the Guide: shortly after a half hour it would go through one. Every time is
     * there, wherever the line is, with nothing among them ("remove the now flag", owner, 2026-12-30).
     */
    @Test
    public void theLineForNowDoesntCrossTheTimes() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                int w = (int) (600 * dp), h = ((View) Reach.field(a, "guideTimes")).getLayoutParams().height, quarter = w / 4, x = w * 5 / 120;
                assertTrue("the times' height: " + h, h > 0);
                long from = 1_700_001_000_000L; // on a half hour, as the Guide's: the line stands at whole minutes
                android.graphics.Bitmap five = header(a, w, h, from, from + 5 * 60_000), off = header(a, w, h, from, from - 60_000);
                int line = -1, lowest = -1;
                for (int y = 0; y < h; y++) {
                    if (line < 0 && five.getPixel(x, y) == Palette.NOW) line = y;
                    for (int i = 0; i < w; i++) if (five.getPixel(i, y) == Palette.MUTED) lowest = y;
                }
                assertTrue("the times end at " + lowest + ", the line starts at " + line, lowest > 0 && line > lowest);
                assertEquals("the line goes on down", Palette.NOW, five.getPixel(x, h - 1));
                for (int i = 0; i < 4; i++) {
                    int plain = words(off, i * quarter, (i + 1) * quarter);
                    assertTrue("time " + i, plain > 0);
                    assertEquals("time " + i + " beside the line", plain, words(five, i * quarter, (i + 1) * quarter));
                }
                assertEquals("no line with now off the time line", 0, off.getPixel(x, h - 1));
            });
        }
    }

    /** Right at a half hour the line stands at the rows' very start: whole, and as wide and as far in between the rows as in them (found 2026-12-30: half of it was cut off). */
    @Test
    public void theLineForNowIsWholeAtTheRowsStart() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                int w = (int) (600 * dp), h = ((View) Reach.field(a, "guideTimes")).getLayoutParams().height, left = 40;
                long from = 1_700_001_000_000L;
                android.graphics.Bitmap in = header(a, w, h, from, from), between = android.graphics.Bitmap.createBitmap(w, 4, android.graphics.Bitmap.Config.ARGB_8888);
                GuideTimeline row = new GuideTimeline(a, true, java.text.DateFormat.getTimeInstance());
                row.layout(0, 0, w, h);
                row.times(from, from, from);
                row.drawNowBetween(new android.graphics.Canvas(between), left, 0, 4);
                for (int x = 0; x < 10 * dp; x++) {
                    boolean line = x < Math.round(2 * dp);
                    assertEquals("in a row, pixel " + x, line, in.getPixel(x, h - 1) == Palette.NOW);
                    assertEquals("between two, pixel " + x, line, between.getPixel(left + x, 1) == Palette.NOW);
                }
                assertEquals("before the rows' start", 0, between.getPixel(left - 1, 1));
            });
        }
    }

    private static android.graphics.Bitmap header(MainActivity a, int w, int h, long from, long now) {
        GuideTimeline times = new GuideTimeline(a, true, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, java.util.Locale.US));
        times.layout(0, 0, w, h);
        times.times(from, now, from);
        android.graphics.Bitmap drawn = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        times.draw(new android.graphics.Canvas(drawn));
        return drawn;
    }

    /** How many pixels between two places are in a time's own colour. */
    private static int words(android.graphics.Bitmap drawn, int left, int right) {
        int n = 0;
        for (int x = left; x < right; x++) for (int y = 0; y < drawn.getHeight(); y++) if (drawn.getPixel(x, y) == Palette.MUTED) n++;
        return n;
    }

    /**
     * Owner (2026-12-30), of the channels' names "in a sea of black": each is a card, its logo filling the start, black with "a light grey
     * outline", the highlighted program's own too ("make the guide channel not highlighted when you are on one of it's programs").
     */
    @Test
    public void everyChannelIsABlackCardAlsoOfTheHighlightedProgram() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            assertTrue("no second row", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "guideList")).getChildCount() > 1));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ListView list = (ListView) Reach.field(a, "guideList");
                assertTrue("the highlight isn't in the rows", list.hasFocus());
                for (int i = 0; i < list.getChildCount(); i++) {
                    View row = list.getChildAt(i), logo = (View) Reach.field(row.getTag(), "logo"), name = (View) Reach.field(row.getTag(), "name");
                    View names = (View) name.getParent();
                    android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(row.getWidth(), row.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                    row.draw(new android.graphics.Canvas(b));
                    int fill = b.getPixel(logo.getRight() + 3, row.getHeight() / 2);
                    assertEquals("row " + i + ": nothing is drawn where the page is black already", "0", Integer.toHexString(fill));
                    int middle = row.getWidth() / 8; // over the logo or the name, away from the round corners
                    for (int y : new int[]{0, row.getHeight() - 1}) assertEquals("its outline, row " + i, Integer.toHexString(Palette.GUIDE_EDGE), Integer.toHexString(b.getPixel(middle, y)));
                    assertEquals("its outline over the logo, row " + i, Integer.toHexString(Palette.GUIDE_EDGE), Integer.toHexString(b.getPixel(0, row.getHeight() / 2)));
                    assertEquals("a gap beside the logo", logo.getRight(), names.getLeft());
                    assertEquals("the logo doesn't fill the start", 0, logo.getLeft());
                    assertTrue("not as high as its row", logo.getHeight() == row.getHeight() && names.getHeight() == row.getHeight());
                    assertEquals("its corners aren't round", 0, b.getPixel(0, 0));
                    assertEquals("something is drawn under it", null, ((View) logo.getParent()).getBackground());
                }
            });
        }
    }

    /**
     * Owner (2026-12-30): "not a bunch of junk jammed in a box": the Guide's card is the highlighted program alone: its title, large,
     * with its channel's country and category in a badge at the top right, and what it is about over three lines (owner, 2026-12-31). Its
     * time is in its block, and in the badge's place only where that has no room for it. No empty card with nothing listed.
     */
    @Test
    public void theCardIsTheHighlightedProgramAlone() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ViewGroup panel = (ViewGroup) Reach.field(a, "guideDetails");
                View slot = (View) Reach.field(a, "guideSlot");
                TextView title = (TextView) Reach.field(a, "guideProgram"), badge = (TextView) Reach.field(Reach.field(a, "guideTop"), "when"), about = (TextView) Reach.field(a, "guideDescription");
                Guide.Program on = Guide.now((Guide.Program[]) Reach.call(a, "guidePrograms", ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition()), (long) Reach.field(a, "guideCursor"));
                assertEquals(on.title, title.getText().toString());
                assertEquals(on.description, about.getText().toString());
                assertEquals("more than the title, the watched line and what it is about", 3, panel.getChildCount());
                Channel c = Reach.guideChannels(a).get(((ListView) Reach.field(a, "guideList")).getSelectedItemPosition());
                GuideTimeline times = (GuideTimeline) Reach.field(a, "guideTimes");
                long from = (long) Reach.field(times, "from");
                assertEquals("more than a title and a badge", 2, ((ViewGroup) badge.getParent()).getChildCount());
                same("title", (TextView) Reach.field(a, "nowName"), title); // the largest letters of a card
                assertTrue("what is to be read is no larger than the badge", about.getTextSize() > badge.getTextSize());
                assertEquals("not as bright as in a list's highlighted row", Palette.TEXT, badge.getCurrentTextColor());
                assertTrue("out of order", Reach.place(title).bottom < Reach.place(about).top);
                // With all of the program in view its block tells the time; with its last seconds alone it has no room to.
                String kind = c.row().kind, flag = c.row().flag();
                try {
                    Reach.set(times, "from", Math.min(on.start, on.stop - 3_600_000));
                    Reach.call(a, "showGuideDetails");
                    String told = badge.getText().toString();
                    // Shortened only where the title would have too little room: theBadgeIsWholeBesideALongTitle.
                    assertEquals(Reach.call(a, "guideBadge", c), told);
                    assertTrue(told + " of " + flag + " " + kind, told.startsWith(flag) && (kind.isEmpty() || told.contains(kind.split(" / ")[0])));
                    Reach.set(times, "from", on.stop - 30_000);
                    Reach.call(a, "showGuideDetails");
                    assertEquals("nowhere to be found when it is on", times.time(on), badge.getText().toString());
                    assertTrue(badge.getText().toString(), badge.getText().toString().matches("\\S+.*–.+  ·  (\\d+ h )?(\\d+ min )?left"));
                } finally {
                    Reach.set(times, "from", from);
                    Reach.call(a, "showGuideDetails");
                }
                assertTrue("over each other", title.getRight() < badge.getLeft());
                assertEquals("the badge isn't at the right edge", ((View) badge.getParent()).getWidth(), badge.getRight());
                assertEquals("the badge isn't level with the title", Reach.place(title).exactCenterY(), Reach.place(badge).exactCenterY(), 3 * a.getResources().getDisplayMetrics().density);
                View room = (View) about.getParent();
                assertTrue("out of the card", room.getBottom() <= panel.getHeight() - panel.getPaddingBottom());
                if (!((View) Reach.field(a, "guideWatched")).isShown()) assertTrue("no room for three lines: " + room.getHeight(), room.getHeight() >= 3 * about.getLineHeight());
                int[] at = new int[2], preview = new int[2];
                panel.getLocationOnScreen(at);
                slot.getLocationOnScreen(preview);
                float dp = a.getResources().getDisplayMetrics().density;
                assertTrue("no room around the words", Math.min(panel.getPaddingTop(), panel.getPaddingBottom()) >= 8 * dp && Math.min(panel.getPaddingLeft(), panel.getPaddingRight()) >= 12 * dp);
                float past = (at[1] + panel.getHeight() - preview[1] - slot.getHeight()) / dp;
                assertTrue("it ends " + past + " dp past the preview, whose frame is 7 wide", past >= 0 && past <= 7);
                assertEquals(View.VISIBLE, panel.getVisibility());
                // Where nothing is listed, the next program has its place, laid out the same way: with an arrow, and its date on another day.
                Guide.Program first = ((Guide.Program[]) Reach.call(a, "guidePrograms", ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition()))[0];
                long cursor = (long) Reach.field(a, "guideCursor");
                java.text.SimpleDateFormat date = (java.text.SimpleDateFormat) Reach.field(a, "guideDate"), clock = (java.text.SimpleDateFormat) Reach.field(a, "guideClock");
                try {
                    for (long before : new long[]{1, 3 * 24 * 3_600_000L}) {
                        Reach.set(a, "guideCursor", first.start - before);
                        Reach.set(times, "from", first.start - before - 1); // its hours in view, or not, as the Guide's window goes with the highlight
                        Reach.call(a, "showGuideDetails");
                        assertEquals("→ " + first.title, title.getText().toString());
                        assertEquals(first.description, about.getText().toString());
                        boolean today = date.format(new java.util.Date(first.start - before)).equals(date.format(new java.util.Date(first.start)));
                        String start = date.format(new java.util.Date(first.start)) + "  " + clock.format(new java.util.Date(first.start));
                        if (before > 1) assertEquals("days away", start, badge.getText().toString());
                        else if (!times.tellsTime(first)) assertEquals(today ? times.time(first) : start, badge.getText().toString());
                        else assertTrue(badge.getText().toString(), badge.getText().toString().startsWith(flag));
                    }
                } finally {
                    Reach.set(a, "guideCursor", cursor);
                    Reach.set(times, "from", from);
                    Reach.call(a, "showGuideDetails");
                }
                Object channels = Reach.field(a, "guideChannels");
                try {
                    Reach.set(a, "guideChannels", new ArrayList<Channel>());
                    Reach.call(a, "showGuideDetails");
                    assertEquals("an empty panel", View.INVISIBLE, panel.getVisibility());
                } finally {
                    Reach.set(a, "guideChannels", channels);
                    Reach.call(a, "showGuideDetails");
                }
                assertEquals(View.VISIBLE, panel.getVisibility());
            });
        }
    }

    /** The line for now runs down through the rows and between them, without a gap (owner, 2026-12-30, mock-up 9). */
    @Test
    public void theLineForNowHasNoGapsBetweenTheRows() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            scenario.onActivity(a -> {
                ListView list = (ListView) Reach.field(a, "guideList");
                GuideTimeline times = (GuideTimeline) Reach.field(a, "guideTimes");
                android.graphics.Bitmap drawn = android.graphics.Bitmap.createBitmap(list.getWidth(), list.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                list.draw(new android.graphics.Canvas(drawn));
                assertTrue(list.getChildCount() > 1);
                int gap = (list.getChildAt(0).getBottom() + list.getChildAt(1).getTop()) / 2, found = -1;
                for (int x = 0; x < drawn.getWidth(); x++) if (drawn.getPixel(x, gap) == Palette.NOW) found = x;
                long now = (long) Reach.field(times, "now");
                float at = times.getLeft() + GuideDrawing.x((long) Reach.field(times, "from"), GuideTimeline.SPAN, times.getWidth(), now - now % 60_000); // at the minute
                assertEquals("no line between the rows", at, found, 3 * a.getResources().getDisplayMetrics().density);
                assertEquals("not in line with the row under it", Palette.NOW, drawn.getPixel(found, list.getChildAt(1).getTop() + 1));
                assertEquals("a gap between the times and the first row", Reach.place(list).top + list.getChildAt(0).getTop(), Reach.place(times).bottom);
            });
        }
    }

    /**
     * The Guide opened before the channel list has come ("Loading the guide…"): its time line and day are today's
     * from now on, not 1970's (4:00 PM onward on a TV in California), and they stay so once the rows come.
     */
    @Test
    public void theTimeLineShowsNowWhileTheGuideLoads() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                Object tv = Reach.field(a, "tv"), data = Reach.field(tv, "data");
                Reach.set(tv, "data", null); // as before the channel list has arrived
                try {
                    Reach.call(a, "showGuide");
                    assertEquals("Loading the guide…", ((TextView) Reach.field(a, "guideEmpty")).getText().toString());
                    long from = (long) Reach.field(Reach.field(a, "guideTimes"), "from"), now = System.currentTimeMillis();
                    assertTrue("the time line starts " + (now - from) / 60_000 + " min ago", from <= now && now - from < 60 * 60_000);
                    String today = new java.text.SimpleDateFormat("MMM d", java.util.Locale.US).format(new java.util.Date(now));
                    String day = ((TextView) Reach.field(a, "guideDay")).getText().toString();
                    assertTrue("the day: " + day, day.endsWith(today));
                } finally {
                    Reach.set(tv, "data", data);
                }
            });
        }
    }

    /** The keys at the bottom take the Guide's rows no room in any language: two lines at most, with which five show. */
    @Test
    public void theKeysLeaveRoomForFiveRowsInEveryLanguage() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            // On the program that plays, whose keys are the longest: they have full screen's too (owner, 2026-12-30). The Guide may
            // have to come back from full screen first, when that channel was left playing.
            scenario.onActivity(a -> {
                ((View) Reach.field(a, "guideList")).requestFocus();
                ((ListView) Reach.field(a, "guideList")).setSelection(0);
                Reach.previewFromGuide(a, 0);
            });
            assertTrue("the first row never played", Reach.waitFor(scenario, a -> !Reach.guideChannels(a).isEmpty() && (boolean) Reach.call(a, "onPlayingProgram"), 30_000));
            scenario.onActivity(a -> {
                Reach.set(Reach.call(a, "active"), "logPlayed", true); // full screen is told of once it plays, whether this channel does today or not
                Reach.set(Reach.call(a, "active"), "failed", false);
                TextView keys = (TextView) Reach.field(a, "guideKeys");
                StringBuilder tall = new StringBuilder();
                View menu = (View) Reach.field(a, "leftList");
                try {
                    for (String lang : I18n.CODES) {
                        if (lang.equals("auto")) continue;
                        I18n.set(lang);
                        Reach.set(a, "guideRowDp", 0); // the room is worked out for each language
                        Reach.call(a, "fitGuide");
                        int most = keys.getMaxLines();
                        if (most > 2) tall.append(lang).append(": room for ").append(most).append(" lines; ");
                        android.widget.EditText box = (android.widget.EditText) Reach.field(Reach.field(a, "guidePill"), "box");
                        float hint = box.getPaint().measureText(I18n.t("Program or channel…")), room = box.getLayoutParams().width
                                - box.getCompoundPaddingLeft() - box.getCompoundPaddingRight();
                        if (hint > room) tall.append(lang).append(": the search box's hint, ").append((int) hint).append(" of ").append((int) room).append("; ");
                        // The ways they show: its rows', the menu's own keys while it is open over the Guide, starting
                        // beside it, and the first filter's and the search's.
                        for (int state : new int[]{0, 1, 2, 3, 4}) {
                            Reach.call(a, "showGuideKeys", state == 2 ? menu : state == 3 ? filters(a).getChildAt(0)
                                    : state == 4 ? Reach.field(Reach.field(a, "guidePill"), "box") : null);
                            if (state == 0 && !Reach.words(a, "guideKeys").contains(KeyHints.parse(I18n.t("OK or Hold ▶  ·  show preview in full screen")).get(0)[1])) tall.append(lang).append(": full screen isn't told of; ");
                            if (state == 1) keys.setText(KeyHints.row((String[]) Reach.call(a, "guideRowKeys", "Hold ▶  ·  show preview in full screen"))); // on another channel
                            keys.setMinHeight(0);
                            keys.measure(View.MeasureSpec.makeMeasureSpec(keys.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
                            int lines = keys.getLineCount();
                            if (lines > most) {
                                tall.append(lang).append(" (").append(state == 0 ? "its rows" : state == 1 ? "another channel" : state == 2 ? "menu open" : state == 3 ? "first filter" : "search")
                                        .append(") ").append(lines).append(": ");
                                for (int i = 0; i < lines; i++) tall.append((int) keys.getLayout().getLineWidth(i)).append(' ');
                                tall.append("of ").append(keys.getWidth()).append("; ");
                            }
                        }
                    }
                } finally {
                    I18n.set("en");
                    Reach.call(a, "showGuideKeys", (Object) null);
                }
                assertEquals("languages whose keys take more lines than they have room for", "", tall.toString());
                keys.setLines(2); // their box at its highest, over the lower rows
                Reach.set(a, "guideRowDp", MainActivity.GUIDE_ROW_LOW);
            });
            assertTrue("five whole rows don't fit over two lines of keys", Reach.waitFor(scenario, a -> {
                View list = (View) Reach.field(a, "guideList");
                return !list.isLayoutRequested() && list.getHeight() >= 5 * (int) Reach.call(a, "guideRowStep") - ((android.widget.ListView) list).getDividerHeight();
            }, 5_000));
        }
    }

    /** How many the Guide lists, without which of them has the highlight ("3 of 877 channels"). */
    private static String total(TextView count) {
        String all = count.getText().toString().replaceAll("^\\d+ of ", "");
        assertTrue("it doesn't say of what: " + all, all.matches("\\d+ channels?"));
        return all.substring(0, all.indexOf(' '));
    }

    /** The Guide's count stays at the right edge of its title row and follows its filters. */
    @Test
    public void theNumberOfChannelsListedEndsTheTitleRow() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            scenario.onActivity(a -> {
                Object country = Reach.field(a, "guideCountry");
                TextView count = (TextView) Reach.field(a, "guideCount");
                assertEquals("all it lists", String.valueOf(((ListView) Reach.field(a, "guideList")).getCount()), total(count));
                @SuppressWarnings("unchecked")
                Collection<Channel> all = new ArrayList<>(((Map<String, Channel>) Reach.field(a, "guideAll")).values());
                String one = all.iterator().next().country;
                int from = 0;
                for (Channel c : all) if (c.country.equals(one)) from++;
                assertTrue("other countries too, to tell them apart", from < all.size());
                try {
                    Reach.set(a, "guideCountry", one);
                    Reach.call(a, "listGuide");
                    assertEquals("those from " + one, String.valueOf(from), total(count));
                    Reach.set(a, "guideCountry", "none");
                    Reach.call(a, "listGuide");
                    assertEquals("none listed", "", count.getText().toString());
                } finally {
                    Reach.set(a, "guideCountry", country);
                    Reach.call(a, "listGuide");
                }
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                android.graphics.Rect count = Reach.place((View) Reach.field(a, "guideCount")), preview = Reach.place((View) Reach.field(a, "guideSlot")),
                        chips = Reach.place((View) filters(a).getParent());
                assertTrue("it shows", count.width() > 0);
                View row = (View) ((View) Reach.field(a, "guideCount")).getParent();
                assertEquals("at the title row's right edge", Reach.place(row).right - row.getPaddingRight(), count.right, 1);
                assertTrue("over the filters: " + count + " " + chips, count.bottom <= chips.top);
                assertTrue("it ends before the preview: " + count + " " + preview, count.right <= preview.left);
                assertEquals("the filters start where the rows do", Reach.place((View) Reach.field(a, "guideList")).left,
                        Reach.place((View) Reach.field(Reach.field(a, "guidePill"), "row")).left, 1);
            });
        }
    }

    /** The filters are as wide as the panel under them, also beside a program with a long description (found 2026-12-30: 50 px short, 🔍 crowded). */
    @Test
    public void theFiltersReachAcrossWhateverTheProgramTells() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            scenario.onActivity(a -> guide(a).requestFocus());
            StringBuilder told = new StringBuilder();
            while (told.length() < 700) told.append("The inhabitants of the valley rely on the herbs around them. ");
            for (String about : new String[]{"Short.", told.toString()}) {
                scenario.onActivity(a -> ((android.widget.TextView) Reach.field(a, "guideDescription")).setText(about));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue("never laid out", Reach.waitFor(scenario, a -> !filters(a).isLayoutRequested() && filters(a).getWidth() > 0));
                scenario.onActivity(a -> Reach.reachesAcross((ViewGroup) filters(a), searchIcon(a), about.length() + " letters told"));
            }
            // And whatever width the row was tried in before.
            scenario.onActivity(a -> {
                View tray = (View) Reach.field(Reach.field(a, "guidePill"), "row");
                int high = View.MeasureSpec.makeMeasureSpec(tray.getHeight(), View.MeasureSpec.EXACTLY), wide = tray.getWidth();
                for (int first : new int[]{8 * wide, 0, wide}) {
                    tray.measure(View.MeasureSpec.makeMeasureSpec(first, View.MeasureSpec.EXACTLY), high);
                    tray.measure(View.MeasureSpec.makeMeasureSpec(wide, View.MeasureSpec.EXACTLY), high);
                    tray.layout(tray.getLeft(), tray.getTop(), tray.getRight(), tray.getBottom());
                    Reach.reachesAcross((ViewGroup) filters(a), searchIcon(a), "tried " + first + " px wide");
                }
            });
        }
    }

    private static View searchIcon(MainActivity a) {
        return (View) Reach.field(Reach.field(a, "guidePill"), "chip");
    }

    /** Owner (2026-12-16): no Guide row is cut off at the bottom (or top), at the start or after moving down. */
    @Test
    public void everyGuideRowShowsWhole() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            scenario.onActivity(a -> guide(a).requestFocus());
            SystemClock.sleep(500);
            assertEquals("", cutRows(scenario));
            // Each ▼ goes to the channel right below, whatever the list does meanwhile (a row can come in above).
            for (int i = 0; i < 20; i++) {
                String below = Reach.read(scenario, a -> Reach.guideChannels(a).get(guide(a).getSelectedItemPosition() + 1).key());
                Reach.press(KeyEvent.KEYCODE_DPAD_DOWN);
                String on = Reach.read(scenario, a -> Reach.guideChannels(a).get(guide(a).getSelectedItemPosition()).key());
                assertEquals("▼ number " + (i + 1) + " should move one row, to the channel below", below, on);
            }
            SystemClock.sleep(500);
            assertTrue("20 times ▼ should be 20 rows down", Reach.read(scenario, a -> guide(a).getSelectedItemPosition()) >= 20);
            assertEquals("", cutRows(scenario));
            for (int i = 0; i < 3; i++) Reach.press(KeyEvent.KEYCODE_DPAD_UP);
            SystemClock.sleep(300);
            assertEquals("", cutRows(scenario));
            // Jumping by letter lands on whole rows too.
            Reach.hold(scenario, KeyEvent.KEYCODE_DPAD_DOWN, 1500, GuideLoadingTest::guide);
            SystemClock.sleep(300);
            assertEquals("", cutRows(scenario));
        }
    }

    /** The rows only partly on screen, as "row: top..bottom of height". */
    private static String cutRows(ActivityScenario<MainActivity> scenario) {
        AtomicReference<String> cut = new AtomicReference<>();
        scenario.onActivity(a -> {
            ListView list = guide(a);
            StringBuilder b = new StringBuilder();
            if (list.getChildCount() < 3) b.append("only ").append(list.getChildCount()).append(" rows");
            for (int i = 0; i < list.getChildCount(); i++) {
                View row = list.getChildAt(i);
                if (row.getTop() < 0 || row.getBottom() > list.getHeight()) {
                    b.append(list.getFirstVisiblePosition() + i).append(": ").append(row.getTop()).append("..")
                            .append(row.getBottom()).append(" of ").append(list.getHeight()).append("; ");
                }
            }
            cut.set(b.toString());
        });
        return cut.get();
    }

    private static ListView guide(MainActivity a) {
        return (ListView) Reach.field(a, "guideList");
    }

    /** Views that are neither text nor a group of views (a bar), other than the preview's own slot. */
    private static void collectPlainViews(View v, View slot, List<View> out) {
        if (v == slot || v instanceof TextView) return;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) collectPlainViews(g.getChildAt(i), slot, out);
        } else if (v.getVisibility() == View.VISIBLE) {
            out.add(v);
        }
    }

    private static void same(String what, TextView under, TextView in) {
        assertEquals(what + "'s size", under.getTextSize(), in.getTextSize(), 0);
        assertEquals(what + "'s colour", under.getCurrentTextColor(), in.getCurrentTextColor());
        assertEquals(what + "'s letters", under.getTypeface(), in.getTypeface());
    }

    /** TV, with the catalog read, the Guide open and its files checked. */
    private static ActivityScenario<MainActivity> openGuide() {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        try {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            return scenario;
        } catch (Throwable failed) {
            scenario.close(); // the test's try-with-resources never gets it
            throw failed;
        }
    }

    /** To a channel with a program on now: in a gap the card has the next one's time with an arrow, a higher line, and no description. */
    private static void toAProgram(ActivityScenario<MainActivity> scenario) {
        long least = 30 * 60_000; // with room in its block for its time, which a bulletin of five minutes hasn't
        assertTrue("no program told of", Reach.waitFor(scenario, a -> {
            int row = ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition();
            Guide.Program[] here = row < 0 || Reach.guideChannels(a).get(row).row().flag().isEmpty() ? null : (Guide.Program[]) Reach.call(a, "guidePrograms", row);
            Guide.Program on = here == null ? null : Guide.now(here, (long) Reach.field(a, "guideCursor"));
            if (on != null && on.stop - on.start >= least && on.title.contentEquals(((TextView) Reach.field(a, "guideProgram")).getText())) return true;
            for (int i = 0; i < Reach.guideChannels(a).size(); i++) {
                Guide.Program[] all = (Guide.Program[]) Reach.call(a, "guidePrograms", i);
                Guide.Program now = all == null ? null : Guide.now(all, System.currentTimeMillis());
                if (now == null || now.stop - now.start < least || Reach.guideChannels(a).get(i).row().flag().isEmpty()) continue;
                ((ListView) Reach.field(a, "guideList")).setSelection(i);
                return false;
            }
            return false;
        }, 60_000));
    }

    /**
     * Owner (2026-12-31): "make the badge take precedence over the program title so it doesn't get cut off due to a long category": it is whole
     * beside a long title, which has the rest. Only a title left with less than 60 dp has the
     * country's name go, then the category cut.
     */
    @Test
    public void theBadgeIsWholeBesideALongTitle() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            String[][] channels = {{"US", "Series", "United States", "whole"}, {"US", "Entertainment, Series, Outdoor", "United States", "whole"},
                    {"CD", "Entertainment, Documentary, Education, Religious, Outdoor", "Democratic Republic of the Congo", "cut"}};
            for (String[] of : channels) {
                String badge = Reach.read(scenario, a -> {
                    Channel c = new Channel(false, "badges.us", "Badges");
                    c.country = of[0];
                    c.tags = of[1];
                    c.countryName = of[2];
                    TextView title = (TextView) Reach.field(a, "guideProgram");
                    title.setText("Andrew Zimmern's Wild Game Kitchen: Hawaiian Plate Lunch");
                    String says = (String) Reach.call(a, "guideBadge", c);
                    assertTrue(says, says.startsWith(c.row().flag()));
                    if (of[3].equals("whole")) assertEquals("not whole", c.row().badge(of[2], "", c.row().kind, Channel.Row.FLAG | Channel.Row.PLACE | Channel.Row.KIND), says);
                    else assertTrue("no room left for the title: " + says, says.endsWith("…") && !says.contains(c.row().country()));
                    Reach.call(Reach.field(a, "guideTop"), "show", title.getText().toString(), says);
                    return says;
                });
                assertTrue("never laid out", Reach.waitFor(scenario, a -> !((View) Reach.field(Reach.field(a, "guideTop"), "box")).isLayoutRequested()));
                scenario.onActivity(a -> {
                    TextView shown = (TextView) Reach.field(Reach.field(a, "guideTop"), "when"), title = (TextView) Reach.field(a, "guideProgram");
                    assertEquals("cut on screen: " + badge, 0, shown.getLayout().getEllipsisCount(0));
                    assertTrue("the title has " + title.getWidth() + " px beside " + badge, title.getWidth() >= 59 * a.getResources().getDisplayMetrics().density);
                });
            }
        }
    }

    /** From one program to the next the badge goes by the new title's width, not by the one that stood there before (independent review of 2026-12-31). */
    @Test
    public void theBadgeGoesByTheTitleThatIsShownNow() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync(); // the panel has its width
            scenario.onActivity(a -> {
                int at = ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition();
                Guide.Program[] programs = (Guide.Program[]) Reach.call(a, "guidePrograms", at);
                Guide.Program on = Guide.now(programs, (long) Reach.field(a, "guideCursor"));
                int i = java.util.Arrays.asList(programs).indexOf(on);
                TextView title = (TextView) Reach.field(a, "guideProgram"), badge = (TextView) Reach.field(Reach.field(a, "guideTop"), "when");
                String longOne = "Andrew Zimmern's Wild Game Kitchen: Hawaiian Plate Lunch", shortOne = "It";
                // A channel whose badge is whole beside the short title only.
                Channel c = null;
                String whole = "", cut = "";
                for (StringBuilder kind = new StringBuilder("Series"); whole.equals(cut) && kind.length() < 300; kind.append('i')) {
                    c = new Channel(false, "badges.us", "Badges");
                    c.country = "US";
                    c.countryName = "United States";
                    c.tags = kind.toString();
                    title.setText(shortOne);
                    whole = (String) Reach.call(a, "guideBadge", c);
                    title.setText(longOne);
                    cut = (String) Reach.call(a, "guideBadge", c);
                }
                assertTrue("no badge that only just fits: " + whole, !whole.equals(cut) && whole.contains("United States") && whole.endsWith("i"));
                List<Channel> before = Reach.guideChannels(a), with = new ArrayList<>(before);
                with.set(at, c);
                @SuppressWarnings("unchecked")
                Map<Channel, Object> refs = (Map<Channel, Object>) Reach.field(a, "guideRefs");
                GuideTimeline times = (GuideTimeline) Reach.field(a, "guideTimes");
                long from = (long) Reach.field(times, "from");
                try {
                    refs.put(c, refs.get(before.get(at)));
                    Reach.set(a, "guideChannels", with);
                    Reach.set(times, "from", Math.min(on.start, on.stop - 3_600_000)); // its block has room for its time
                    for (String says : new String[]{longOne, shortOne, longOne}) {
                        programs[i] = new Guide.Program(on.start, on.stop, says);
                        Reach.call(a, "showGuideDetails");
                        assertEquals(says, title.getText().toString());
                        assertEquals("beside " + says, says.equals(shortOne) ? whole : cut, badge.getText().toString());
                    }
                } finally {
                    programs[i] = on;
                    refs.remove(c);
                    Reach.set(a, "guideChannels", before);
                    Reach.set(times, "from", from);
                    Reach.call(a, "showGuideDetails");
                }
            });
        }
    }

    /** Owner (2026-12-31): "wait a little longer before it starts so someone can actually read the beginning": 3 s for the title, 5 s for the description. */
    @Test
    public void theTitleAndTheDescriptionStandStillFirst() throws InterruptedException {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            String title = "Andrew Zimmern's Wild Game Kitchen: Hawaiian Plate Lunch and more, then a second long part that no panel has room for", about = new String(new char[14]).replace("\0", "A family moves to the country, ");
            long[] at = new long[3]; // set, the title off, the description off
            String[] seen = {"nothing"};
            java.util.concurrent.CountDownLatch over = new java.util.concurrent.CountDownLatch(1);
            // Looked at from the screen's own thread: a look through the scenario waits until nothing is drawn any more, which on a slow
            // screen never comes while a text moves (found 2026-12-31: on the emulator the description "never moved").
            android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
            scenario.onActivity(a -> new Runnable() {
                private final TextView name = (TextView) Reach.field(a, "guideProgram"), words = (TextView) Reach.field(a, "guideDescription");
                private int starts;

                @Override
                public void run() {
                    long now = android.os.SystemClock.uptimeMillis();
                    if (!title.contentEquals(name.getText()) || !about.contentEquals(words.getText())) {
                        // The app may put its own program back meanwhile (another minute, a list that came): then from the start again.
                        seen[0] = "the app put its own back " + starts++ + " times";
                        name.setText(title);
                        words.setText(about);
                        Reach.call(a, "fitGuideDescription");
                        at[0] = now;
                        at[1] = at[2] = 0;
                        if (name.isSelected()) seen[0] = "the title moves at once";
                    }
                    if (at[1] == 0 && name.isSelected()) at[1] = now;
                    if (at[2] == 0 && words.getScrollY() > 0) at[2] = now;
                    if (at[1] > 0 && at[2] > 0 || now - at[0] > 15_000) {
                        // One that fits is never set off: nothing of it is drawn again.
                        name.setText("News");
                        words.setText("");
                        over.countDown();
                    } else {
                        ui.postDelayed(this, 20);
                    }
                }
            }.run());
            assertTrue("the app never left them alone: " + seen[0], over.await(60, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue("never moved: title off " + at[1] + ", description off " + at[2] + ", " + seen[0], at[1] > 0 && at[2] > 0);
            // Android waits 1.2 s more once a title may move.
            assertTrue("the title after " + (at[1] - at[0]) + " ms", at[1] - at[0] >= 1750 && at[1] - at[0] < 3000);
            assertTrue("the description after " + (at[2] - at[0]) + " ms", at[2] - at[0] >= 4950 && at[2] - at[0] < 7000);
            android.os.SystemClock.sleep(2500);
            assertTrue("a title that fits was set off", !Reach.read(scenario, a -> ((View) Reach.field(a, "guideProgram")).isSelected()));
        }
    }

    /** The panel's first line is as high without a badge, so what is under it stays where it is from program to program. */
    @Test
    public void theDescriptionStaysWithoutABadge() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            String[] badges = {"", "Series", "新闻", "ニュース", "ข่าว", "뉴스", "19:22–19:51"}; // letters of other fonts are taller
            int[] high = new int[badges.length];
            for (int i = 0; i < high.length; i++) {
                String says = badges[i];
                scenario.onActivity(a -> Reach.call(Reach.field(a, "guideTop"), "show", "A title", says));
                assertTrue("never laid out", Reach.waitFor(scenario, a -> !((View) Reach.field(Reach.field(a, "guideTop"), "box")).isLayoutRequested()));
                int at = i;
                scenario.onActivity(a -> {
                    high[at] = ((View) Reach.field(Reach.field(a, "guideTop"), "box")).getHeight();
                    assertEquals(at > 0 ? View.VISIBLE : View.GONE, ((View) Reach.field(Reach.field(a, "guideTop"), "when")).getVisibility());
                });
            }
            for (int i = 1; i < high.length; i++) assertEquals("with " + badges[i], high[0], high[i]);
        }
    }

    /**
     * Owner (2026-12-31, mock-up 443): every program says when it is on, under its title: the one on now its hours and how long is left, or
     * that alone where both don't fit, a later one its hours, and one with no room for it nothing.
     */
    @Test
    public void everyProgramSaysWhenItIsOnAsFarAsItFits() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                long minute = 60_000, from = 1_800_000_000_000L; // 8:00 AM UTC
                java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US);
                clock.setTimeZone(TimeZone.getTimeZone("UTC"));
                int[][] lasts = {{-10, 60}, {60, 90}, {90, 95}, {95, 120}};
                Guide.Program[] programs = new Guide.Program[lasts.length];
                for (int i = 0; i < lasts.length; i++) programs[i] = new Guide.Program(from + lasts[i][0] * minute, from + lasts[i][1] * minute, "A film");
                GuideTimeline row = new GuideTimeline(a, false, clock);
                row.programs(programs, "");
                row.layout(0, 0, (int) (566 * dp), (int) (45 * dp)); // as wide as the Guide's rows, and as low as they get
                row.times(from, from + 5 * minute, from);
                String[] says = {"7:50–9:00 AM  ·  55 min left", "9:00–9:30 AM", "", "9:35–10:00 AM"};
                for (int i = 0; i < says.length; i++) {
                    assertEquals("program " + i, says[i], Reach.call(row, "timeShown", i));
                    assertEquals("the panel is told otherwise, program " + i, !says[i].isEmpty(), row.tellsTime(programs[i]));
                }
                assertEquals("what the panel says for it", "9:30–9:35 AM", row.time(programs[2]));
                assertTrue("not drawn again a minute later", row.times(from, from + 6 * minute, from));
                assertEquals("7:50–9:00 AM  ·  54 min left", Reach.call(row, "timeShown", 0));
                row.times(from + 30 * minute, from + 30 * minute, from + 30 * minute); // its last half hour in view: no room for both
                assertEquals("30 min left", Reach.call(row, "timeShown", 0));
                row.times(from + 30 * minute, from + 60 * minute, from + 60 * minute);
                assertEquals("over: its hours again, where they fit", "7:50–9:00 AM", Reach.call(row, "timeShown", 0));
                assertEquals("the next one is on", "30 min left", Reach.call(row, "timeShown", 1));
            });
        }
    }

    /** What a row has worked out is said anew when the TV's clock is set another way, and for another channel's programs in the same row. */
    @Test
    public void theTimesFollowTheClockAndTheRowsPrograms() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                long minute = 60_000, from = 1_800_000_000_000L; // 8:00 AM UTC
                java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US);
                clock.setTimeZone(TimeZone.getTimeZone("UTC"));
                Guide.Program[] one = {new Guide.Program(from, from + 60 * minute, "One"), new Guide.Program(from + 60 * minute, from + 120 * minute, "Two")},
                        other = {new Guide.Program(from + 15 * minute - 30 * minute, from + 45 * minute, "Three"), new Guide.Program(from + 60 * minute, from + 105 * minute, "Four")};
                GuideTimeline row = new GuideTimeline(a, false, clock);
                assertTrue("not known yet, so the panel mustn't have the time for a moment", row.tellsTime(one[0]));
                row.programs(one, "");
                row.layout(0, 0, (int) (566 * dp), (int) (45 * dp));
                row.times(from, from + 5 * minute, from);
                assertTimes(row, "8:00–9:00 AM  ·  55 min left", "9:00–10:00 AM");
                clock.applyPattern("HH:mm");
                clock.setTimeZone(TimeZone.getTimeZone("GMT+1"));
                GuideTimeline.clockChanged();
                assertTimes(row, "09:00–10:00  ·  55 min left", "10:00–11:00");
                row.programs(other, "");
                assertTimes(row, "08:45–09:45  ·  40 min left", "10:00–10:45");
            });
        }
    }

    /** What a row's two programs say of their time once it is drawn. */
    private static void assertTimes(GuideTimeline row, String... says) {
        row.draw(new android.graphics.Canvas(android.graphics.Bitmap.createBitmap(row.getWidth(), row.getHeight(), android.graphics.Bitmap.Config.ARGB_8888)));
        for (int i = 0; i < says.length; i++) assertEquals("program " + i, says[i], Reach.call(row, "timeShown", i));
    }

    /** Both lines are whole inside the lowest rows, and the line for now is only a trace of itself through them, not beside them. */
    @Test
    public void theTimeStandsUnderTheTitleWithTheLineForNowFaintThroughBoth() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                long hour = 3_600_000L, from = 1_800_000_000_000L;
                int w = (int) (566 * dp), h = (int) (45 * dp);
                GuideTimeline row = new GuideTimeline(a, false, new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US));
                row.programs(new Guide.Program[]{new Guide.Program(from, from + 2 * hour, "Er")}, "");
                row.layout(0, 0, w, h);
                android.graphics.Bitmap drawn = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
                row.times(from, from + hour, from); // the line in the middle, past both
                row.draw(new android.graphics.Canvas(drawn));
                int[] title = lines(drawn, Palette.TEXT, w), time = lines(drawn, Palette.MUTED, w);
                assertTrue("the title: " + title[0] + " to " + title[1], title[0] > 2 * dp && title[1] > title[0]);
                assertTrue("the time isn't under the title: " + title[1] + ", " + time[0], time[0] > title[1]);
                assertTrue("the time ends at " + time[1] + " of " + h, time[1] < h - 2 * dp);
                assertEquals("not in the middle", h / 2f, (title[0] + time[1]) / 2f, 3 * dp);
                int line = GuideDrawing.nowLeft(from, GuideTimeline.SPAN, w, from + hour, dp);
                for (int y = 0; y < h; y++) assertEquals("beside the words, at " + y, Palette.NOW, drawn.getPixel(line, y));
                row.times(from, from + 15 * 60_000, from); // past the short title, through the time
                drawn.eraseColor(0);
                row.draw(new android.graphics.Canvas(drawn));
                line = GuideDrawing.nowLeft(from, GuideTimeline.SPAN, w, from + 15 * 60_000, dp);
                assertEquals("beside the title", Palette.NOW, drawn.getPixel(line, (title[0] + title[1]) / 2));
                for (int y = time[0]; y <= time[1]; y++) assertTrue("like a stroke through the time, at " + y, drawn.getPixel(line, y) != Palette.NOW);
                assertEquals("under it", Palette.NOW, drawn.getPixel(line, h - 1));
            });
        }
    }

    /** The first and last row of pixels with something in this very colour. */
    private static int[] lines(android.graphics.Bitmap drawn, int colour, int wide) {
        int[] at = {-1, -1};
        for (int y = 0; y < drawn.getHeight(); y++) for (int x = 0; x < wide; x++) if (drawn.getPixel(x, y) == colour) {
            if (at[0] < 0) at[0] = y;
            at[1] = y;
            break;
        }
        return at;
    }

    /** In every menu language a half-hour program has room for its time, on now or later, with AM and PM too. */
    @Test
    public void aHalfHourHasRoomForItsTimeInEveryLanguage() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                long minute = 60_000, day = 24 * 60 * minute, from = 1_800_000_000_000L / day * day + 22 * 60 * minute; // 10 PM UTC, four digits each
                StringBuilder none = new StringBuilder();
                try {
                    for (String lang : I18n.CODES) {
                        if (lang.equals("auto")) continue;
                        I18n.set(lang);
                        java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale(), "hm"), I18n.locale());
                        clock.setTimeZone(TimeZone.getTimeZone("UTC"));
                        Guide.Program on = new Guide.Program(from, from + 30 * minute, "On"), next = new Guide.Program(from + 30 * minute, from + 60 * minute, "Next");
                        GuideTimeline row = new GuideTimeline(a, false, clock);
                        row.programs(new Guide.Program[]{on, next}, "");
                        row.layout(0, 0, (int) (566 * dp), (int) (45 * dp));
                        row.times(from, from + minute, from);
                        for (Guide.Program p : new Guide.Program[]{on, next}) if (!row.tellsTime(p)) none.append(lang).append(": ").append(row.time(p)).append("; ");
                        String hours = row.time(next);
                        for (String half : clock.getDateFormatSymbols().getAmPmStrings()) {
                            assertTrue(lang + " says it twice: " + hours, half.isEmpty() || hours.indexOf(half) == hours.lastIndexOf(half));
                        }
                    }
                } finally {
                    I18n.set("en");
                }
                assertEquals("", none.toString());
            });
        }
    }

    private static LinearLayout filters(MainActivity a) {
        return (LinearLayout) Reach.field(a, "guideFilters");
    }

    /** Slate blocks, what is on now a step lighter, with the line of the time now through the row (owner, 2026-12-29, after trying it in blue: "it was better before"). */
    @Test
    public void whatIsOnNowIsAStepLighterWithTheTimeRunningThroughTheRow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                long from = 1_800_000_000_000L, hour = 3_600_000L;
                GuideTimeline row = new GuideTimeline(a, false, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT));
                row.programs(new Guide.Program[]{new Guide.Program(from, from + hour, "", ""), new Guide.Program(from + hour, from + 2 * hour, "", "")}, "");
                row.times(from, from + hour / 2, from + hour / 2);
                row.layout(0, 0, 800, 96); // two hours: a quarter of an hour is 100 pixels
                android.graphics.Bitmap drawn = android.graphics.Bitmap.createBitmap(800, 96, android.graphics.Bitmap.Config.ARGB_8888);
                row.draw(new android.graphics.Canvas(drawn));
                int y = 8; // over the words, which it is faint behind
                assertEquals("what is on now", Palette.PANEL2, drawn.getPixel(300, y));
                assertEquals("what comes later", Palette.PANEL, drawn.getPixel(600, y));
                assertEquals("the time now: the palest ice (owner, 2026-12-30, mock-up 9)", 0xFFCDE6FF, drawn.getPixel(200, y));
                assertEquals("no line along the bottom", Palette.PANEL2, drawn.getPixel(100, 94));
                row.setSelected(true);
                drawn.eraseColor(0);
                row.draw(new android.graphics.Canvas(drawn));
                assertEquals("the highlighted one: ice blue, as in the lists", Palette.GLOW, drawn.getPixel(300, y));
                assertEquals("in a bright ring", Palette.ACCENT, drawn.getPixel(300, 1));
                assertEquals("the time on the highlight too", 0xFFCDE6FF, drawn.getPixel(200, y));
                assertEquals("and only that one", Palette.PANEL, drawn.getPixel(600, y));
            });
        }
    }
}
