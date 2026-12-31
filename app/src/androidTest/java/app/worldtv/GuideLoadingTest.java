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
     * with its hours at the top right (owner, later the same day), its channel's country and category with how long is left under the hours, and what it is about. No empty card with nothing listed.
     */
    @Test
    public void theCardIsTheHighlightedProgramAlone() {
        try (ActivityScenario<MainActivity> scenario = openGuide()) {
            toAProgram(scenario);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ViewGroup panel = (ViewGroup) Reach.field(a, "guideDetails");
                View slot = (View) Reach.field(a, "guideSlot");
                TextView title = (TextView) Reach.field(a, "guideProgram"), when = (TextView) Reach.field(a, "guideWhen"), about = (TextView) Reach.field(a, "guideDescription");
                Guide.Program on = Guide.now((Guide.Program[]) Reach.call(a, "guidePrograms", ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition()), (long) Reach.field(a, "guideCursor"));
                assertEquals(on.title, title.getText().toString());
                assertEquals(on.description, about.getText().toString());
                assertEquals("more than the title, the quiet line, the watched line and what it is about", 4, panel.getChildCount());
                TextView from = (TextView) Reach.field(Reach.field(a, "guideLine"), "title"), left = (TextView) Reach.field(Reach.field(a, "guideLine"), "when");
                assertEquals(Reach.guideChannels(a).get(((ListView) Reach.field(a, "guideList")).getSelectedItemPosition())
                        .guideLine(Channel.Row.FLAG | Channel.Row.PLACE | Channel.Row.KIND), from.getText().toString());
                assertTrue("out of order", Reach.place(title).bottom <= Reach.place(from).top && Reach.place(from).bottom <= Reach.place(about).top);
                assertEquals("more than a title and its hours", 2, ((ViewGroup) when.getParent()).getChildCount());
                same("title", (TextView) Reach.field(a, "nowName"), title); // the largest letters of a card
                same("when", (TextView) Reach.field(a, "nowWhen"), when);
                assertTrue("what is to be read is no larger than the quiet line", about.getTextSize() > from.getTextSize());
                assertTrue("out of order", Reach.place(title).bottom < Reach.place(about).top);
                java.text.SimpleDateFormat hours = (java.text.SimpleDateFormat) Reach.field(a, "guideClock");
                String times = hours.format(new java.util.Date(on.start)) + "–" + hours.format(new java.util.Date(on.stop));
                assertEquals(times, when.getText().toString());
                assertTrue(left.getText().toString(), left.getText().toString().matches("(\\d+ h )?(\\d+ min )?left"));
                for (TextView time : new TextView[]{when, left}) assertTrue("cut: " + time.getText(), time.getPaint().measureText(time.getText().toString()) <= time.getWidth() + 1);
                assertTrue("over each other", title.getRight() < when.getLeft() && from.getRight() < left.getLeft());
                assertEquals("the hours aren't at the top right", Reach.place(when).right, Reach.place(left).right);
                assertTrue("the hours aren't beside the title", Reach.place(when).top >= Reach.place(title).top && Reach.place(when).bottom <= Reach.place(title).bottom + 2);
                View room = (View) about.getParent();
                assertTrue("out of the card", room.getBottom() <= panel.getHeight() - panel.getPaddingBottom());
                if (!((View) Reach.field(a, "guideWatched")).isShown()) assertTrue("no room for two lines: " + room.getHeight(), room.getHeight() >= 2 * about.getLineHeight());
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
                        Reach.call(a, "showGuideDetails");
                        assertEquals("→ " + first.title, title.getText().toString());
                        assertEquals(first.description, about.getText().toString());
                        boolean today = date.format(new java.util.Date(first.start - before)).equals(date.format(new java.util.Date(first.start)));
                        assertEquals((today ? "" : date.format(new java.util.Date(first.start)) + "  ") + clock.format(new java.util.Date(first.start))
                                + (today ? "–" + clock.format(new java.util.Date(first.stop)) : ""), when.getText().toString());
                        assertEquals(View.VISIBLE, when.getVisibility());
                    }
                } finally {
                    Reach.set(a, "guideCursor", cursor);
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
                        for (int state : new int[]{0, 2, 3, 4}) {
                            Reach.call(a, "showGuideKeys", state == 2 ? menu : state == 3 ? filters(a).getChildAt(0)
                                    : state == 4 ? Reach.field(Reach.field(a, "guidePill"), "box") : null);
                            if (state == 0 && !Reach.words(a, "guideKeys").contains(KeyHints.parse(I18n.t("OK  ·  open full screen")).get(0)[1])) tall.append(lang).append(": full screen isn't told of; ");
                            keys.setMinHeight(0);
                            keys.measure(View.MeasureSpec.makeMeasureSpec(keys.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
                            int lines = keys.getLineCount();
                            if (lines > most) {
                                tall.append(lang).append(" (").append(state == 0 ? "its rows" : state == 2 ? "menu open" : state == 3 ? "first filter" : "search")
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
        assertTrue("no program told of", Reach.waitFor(scenario, a -> {
            Guide.Program[] here = (Guide.Program[]) Reach.call(a, "guidePrograms", ((ListView) Reach.field(a, "guideList")).getSelectedItemPosition());
            Guide.Program on = here == null ? null : Guide.now(here, (long) Reach.field(a, "guideCursor"));
            if (on != null && on.title.contentEquals(((TextView) Reach.field(a, "guideProgram")).getText())) return true;
            for (int i = 0; i < Reach.guideChannels(a).size(); i++) {
                Guide.Program[] all = (Guide.Program[]) Reach.call(a, "guidePrograms", i);
                if (all == null || Guide.now(all, System.currentTimeMillis()) == null) continue;
                ((ListView) Reach.field(a, "guideList")).setSelection(i);
                return false;
            }
            return false;
        }, 60_000));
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
                assertEquals("what is on now", Palette.PANEL2, drawn.getPixel(300, 48));
                assertEquals("what comes later", Palette.PANEL, drawn.getPixel(600, 48));
                assertEquals("the time now: the palest ice (owner, 2026-12-30, mock-up 9)", 0xFFCDE6FF, drawn.getPixel(200, 48));
                assertEquals("no line along the bottom", Palette.PANEL2, drawn.getPixel(100, 94));
                row.setSelected(true);
                drawn.eraseColor(0);
                row.draw(new android.graphics.Canvas(drawn));
                assertEquals("the highlighted one: ice blue, as in the lists", Palette.GLOW, drawn.getPixel(300, 48));
                assertEquals("in a bright ring", Palette.ACCENT, drawn.getPixel(300, 1));
                assertEquals("the time on the highlight too", 0xFFCDE6FF, drawn.getPixel(200, 48));
                assertEquals("and only that one", Palette.PANEL, drawn.getPixel(600, 48));
            });
        }
    }
}
