package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.text.TextUtils;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;
import java.util.List;

/**
 * Under the preview (owner, 2026-12-18): what plays has a line saying how many times and for how long it was
 * watched, and its details are one line that scrolls by three times when it is too long, not several lines. The
 * Guide says the same of the channel highlighted.
 */
@RunWith(AndroidJUnit4.class)
public class PreviewInfoTest {
    private Runnable putBack;

    @Before
    public void keep() {
        putBack = Reach.keepPlays();
        Reach.startOnTheMenu(); // the browse screen, with the preview: not full screen, where a test before may have left it
    }

    @After
    public void restore() {
        putBack.run();
    }

    /** Where the lines under the preview are, and how high: what must not change when one of them has more to say. */
    private static String places(MainActivity a) {
        StringBuilder out = new StringBuilder();
        for (String name : new String[]{"nowName", "nowMeta", "nowWatched", "hintsView"}) {
            View v = (View) Reach.field(a, name);
            out.append(name).append(' ').append(v.getTop()).append('+').append(name.equals("hintsView") ? 0 : v.getHeight()).append(' ');
        }
        return out.toString();
    }

    private static boolean settled(MainActivity a) {
        return !((View) Reach.field(a, "hintsView")).isLayoutRequested() && ((View) Reach.field(a, "nowMeta")).getHeight() > 0;
    }

    @Test
    public void whatPlaysSaysHowOftenAndHowLongItWasWatched() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // A channel that never plays: nothing but this test counts for it.
            Channel never = new Channel(false, "preview-info-test", "Preview info test");
            never.sources.add(new Channel.Source("http://127.0.0.1:9/nothing.m3u8", null, null, null, null, false));
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(never), 0, false));
            assertTrue("the browse screen isn't showing", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen") && settled(a)));
            String[] before = new String[1];
            scenario.onActivity(a -> {
                TextView line = (TextView) Reach.field(a, "nowWatched");
                assertEquals("Preview info test", ((TextView) Reach.field(a, "nowName")).getText().toString());
                assertEquals("never watched, and it says something", "", line.getText().toString());
                assertEquals("its place isn't kept", View.INVISIBLE, line.getVisibility());
                // No program on now (no guide for it): no room kept for one either, unlike the watched line (owner, 2026-12-21).
                assertEquals("room kept for a program it hasn't", View.GONE, ((View) Reach.field(a, "nowProgram")).getVisibility());
                before[0] = places(a);

                Stats stats = (Stats) Reach.field(a, "stats");
                PlayCounter pane = new PlayCounter();
                pane.chosen();
                pane.record(stats, 1_000_000, never, null, null, false);
                pane.record(stats, 1_006_000, null, null, null, false); // six seconds of it: not yet a time watched
                Reach.call(a, "recordPlayTime"); // as every half minute, and whenever what plays changes
                assertEquals("six seconds counted as watched", "", line.getText().toString());
                pane.record(stats, 1_100_000, never, null, null, false);
                pane.record(stats, 1_124_000, null, null, null, false); // and 24 more: half a minute in all
                Reach.call(a, "recordPlayTime");
                assertEquals("🕘  Watched under a minute  ·  once", line.getText().toString());
                assertEquals(View.VISIBLE, line.getVisibility());

                for (int i = 0; i < 2; i++) {
                    pane.chosen();
                    pane.record(stats, 2_000_000 + i * 10_000_000L, never, null, null, false);
                    pane.record(stats, 2_000_000 + i * 10_000_000L + 65 * Stats.MINUTE, null, null, null, false);
                }
                Reach.call(a, "recordPlayTime");
                assertEquals("🕘  Watched 2 h 10 min  ·  3 times", line.getText().toString());
            });
            assertTrue(Reach.waitFor(scenario, PreviewInfoTest::settled));
            scenario.onActivity(a -> assertEquals("the lines under the preview moved when the line had something to say", before[0], places(a)));

            // Settings over the browse screen: the line, out of sight, is left alone until the screen shows again.
            scenario.onActivity(a -> Reach.call(a, "showSettings"));
            assertTrue("Settings never covered the browse screen", Reach.waitFor(scenario, a -> !((View) Reach.field(a, "nowName")).isShown()));
            scenario.onActivity(a -> {
                PlayCounter pane = new PlayCounter();
                pane.chosen();
                pane.record((Stats) Reach.field(a, "stats"), 50_000_000, never, null, null, false);
                pane.record((Stats) Reach.field(a, "stats"), 50_000_000 + 20 * Stats.MINUTE, null, null, null, false);
                Reach.call(a, "recordPlayTime");
                assertEquals("written to while it was out of sight", "🕘  Watched 2 h 10 min  ·  3 times", ((TextView) Reach.field(a, "nowWatched")).getText().toString());
                // At once, not with the next half-minute note.
                Reach.call(a, "hideSettings");
                assertTrue("the browse screen isn't back", ((View) Reach.field(a, "nowName")).isShown());
                assertEquals("the line wasn't brought up to date when the browse screen showed again",
                        "🕘  Watched 2 h 30 min  ·  4 times", ((TextView) Reach.field(a, "nowWatched")).getText().toString());
            });
        }
    }

    /** The Guide's line for the channel highlighted, once the highlight has settled on a row. */
    private static String guideLine(MainActivity a, int row) {
        TextView line = (TextView) Reach.field(a, "guideWatched");
        if (((ListView) Reach.field(a, "guideList")).getSelectedItemPosition() != row) return "not there yet";
        return line.getVisibility() == View.GONE ? "no line" : line.getVisibility() == View.VISIBLE ? line.getText().toString() : "a line kept empty";
    }

    /** The same line in the Guide, of the channel highlighted (owner, 2026-12-18); none for one never watched. */
    /** The keys under the preview, whole: every line of them inside their view, and that view inside the column. */
    private static String keysCut(MainActivity a) {
        TextView keys = (TextView) Reach.field(a, "hintsView");
        View column = (View) Reach.field(a, "rightPane");
        if (keys.getLayout() == null || keys.getText().length() == 0) return "no keys";
        int wanted = keys.getLayout().getHeight() + keys.getCompoundPaddingTop() + keys.getCompoundPaddingBottom();
        if (keys.getHeight() < wanted) return "the keys have " + keys.getHeight() + " of the " + wanted + " they need";
        return keys.getBottom() > column.getHeight() - column.getPaddingBottom() ? "the keys end below the column" : null;
    }

    /**
     * A program too long for the column keeps to the lines there are, so every key under it stays on the screen (found
     * 2026-12-23: the last keys were cut off), and moves up through those lines three times, then rests at its start
     * ending in "…" (owner, 2026-12-23). One that fits shows whole and never moves.
     */
    @Test
    public void aLongProgramScrollsThreeTimesAndNeverCutsTheKeysUnderIt() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel never = new Channel(false, "preview-info-test", "Preview info test");
            never.sources.add(new Channel.Source("http://127.0.0.1:9/nothing.m3u8", null, null, null, null, false));
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(never), 0, false));
            assertTrue("the browse screen isn't showing", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen") && settled(a)));
            scenario.onActivity(a -> assertNull("cut before there is any program", keysCut(a)));

            // Far too long: it takes the lines there are, with all its text still there to move to.
            assertTrue("the long program didn't settle", Reach.waitFor(scenario, a -> shows(a, lines(40)) && settled(a)));
            int[] window = new int[1];
            scenario.onActivity(a -> {
                TextView program = (TextView) Reach.field(a, "nowProgram");
                assertNull(keysCut(a));
                window[0] = program.getMaxLines();
                assertTrue("it has " + window[0] + " lines", window[0] >= 1 && window[0] < 40);
                assertEquals("lines of it are missing, or it is higher than its lines", 40, program.getLineCount());
                int high = program.getHeight() - program.getPaddingTop() - program.getPaddingBottom();
                assertTrue("it is " + high + " high, not its " + window[0] + " lines", high >= program.getLayout().getLineTop(window[0])
                        && high < program.getLayout().getLineTop(window[0] + 1));
                assertEquals("it set off before anyone could read its start", 0, program.getScrollY());
            });
            // Out of sight it stands still (nothing is drawn for a hidden screen), and back in sight it starts over.
            // The app may put its own (empty) program back meanwhile, for a channel that has none: then once more.
            boolean stoodStill = false;
            for (int attempt = 0; attempt < 3 && !stoodStill; attempt++) {
                assertTrue("it never moved", Reach.waitFor(scenario, a -> shows(a, lines(40)) && ((View) Reach.field(a, "nowProgram")).getScrollY() > 0, 12_000));
                int[] at = new int[1];
                scenario.onActivity(a -> {
                    ((View) Reach.field(a, "rightPane")).setVisibility(View.INVISIBLE);
                    at[0] = ((View) Reach.field(a, "nowProgram")).getScrollY();
                });
                boolean moved = Reach.waitFor(scenario, a -> ours(a, lines(40)) && ((View) Reach.field(a, "nowProgram")).getScrollY() != at[0], 4000);
                boolean[] undisturbed = new boolean[1];
                scenario.onActivity(a -> {
                    undisturbed[0] = ours(a, lines(40));
                    ((View) Reach.field(a, "rightPane")).setVisibility(View.VISIBLE);
                    if (undisturbed[0]) assertEquals("shown again, it didn't start over", 0, ((View) Reach.field(a, "nowProgram")).getScrollY());
                });
                if (!undisturbed[0]) continue;
                assertTrue("it went on moving while hidden, from " + at[0], !moved && at[0] > 0);
                stoodStill = true;
            }
            assertTrue("the app kept replacing the program: nothing could be told", stoodStill);
            assertTrue("shown again, it never moved", Reach.waitFor(scenario, a -> shows(a, lines(40)) && ((View) Reach.field(a, "nowProgram")).getScrollY() > 0, 12_000));

            // One line too many: three times up that line and back, then it rests at its start and says there is more.
            int[] starts = new int[1];
            boolean[] up = new boolean[1];
            assertTrue("it never came to rest", Reach.waitFor(scenario, a -> {
                TextView program = (TextView) Reach.field(a, "nowProgram");
                if (!shows(a, lines(window[0] + 1))) return false;
                assertTrue("past its last line: " + program.getScrollY(), program.getScrollY() <= program.getLineHeight());
                if (up[0] && program.getScrollY() == 0) starts[0]++;
                up[0] = program.getScrollY() > 0;
                return program.getEllipsize() == TextUtils.TruncateAt.END && program.getScrollY() == 0 && settled(a);
            }, 60_000)); // three times 11.5 s: 3 s at its start, 2.5 s up the line, 6 s at its end
            scenario.onActivity(a -> {
                TextView program = (TextView) Reach.field(a, "nowProgram");
                assertEquals("times it went by", 3, starts[0]);
                assertNull(keysCut(a));
                assertTrue("resting, it doesn't end in …", program.getLayout().getEllipsisCount(program.getLineCount() - 1) > 0);
            });
            assertTrue("it moved again after its three times", !Reach.waitFor(scenario, a -> ((View) Reach.field(a, "nowProgram")).getScrollY() > 0, 5000));

            // One that fits: whole, and still.
            assertTrue("the short program didn't settle", Reach.waitFor(scenario, a -> shows(a, lines(1)) && settled(a)
                    && ((TextView) Reach.field(a, "nowProgram")).getLineCount() == 1));
            assertTrue("a program that fits moved", !Reach.waitFor(scenario, a -> ((View) Reach.field(a, "nowProgram")).getScrollY() > 0, 5000));
            scenario.onActivity(a -> {
                TextView program = (TextView) Reach.field(a, "nowProgram");
                assertNull(keysCut(a));
                assertEquals("a program that fits is cut short", 0, program.getLayout().getEllipsisCount(0));
            });
        }
    }

    /** A made-up program of so many lines (a real one's length can't be chosen). */
    private static String lines(int count) {
        StringBuilder out = new StringBuilder("A program with a lot to say");
        for (int i = 2; i <= count; i++) out.append("\nand line ").append(i).append(" about it");
        return out.toString();
    }

    private static boolean ours(MainActivity a, String program) {
        TextView line = (TextView) Reach.field(a, "nowProgram");
        return line.getVisibility() == View.VISIBLE && program.contentEquals(line.getText());
    }

    /** Puts a program under the preview (the test's channel has none of its own), and says whether it is there. */
    private static boolean shows(MainActivity a, String program) {
        TextView line = (TextView) Reach.field(a, "nowProgram");
        if (ours(a, program)) return true;
        line.setText(program);
        line.setVisibility(View.VISIBLE);
        return false;
    }

    @Test
    public void theGuideSaysHowOftenAndHowLongTheChannelHighlightedWasWatched() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            int[] rows = {-1, -1}; // two channels never watched, so that what this test adds is all there is
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                List<Channel> all = Reach.guideChannels(a);
                // Not the channel WorldTV was left playing, which it starts again: what plays is counted by the stream
                // that plays, and this test's plays are the channel's (found 2026-12-27: no line, when it was that one).
                Channel playing = (Channel) Reach.field(Reach.call(a, "active"), "channel");
                for (int i = 0; i < all.size() && rows[1] < 0; i++) {
                    if (playing != null && playing.key().equals(all.get(i).key())) continue;
                    if (stats.watched(all.get(i), null)[0] == 0 && stats.watched(all.get(i), null)[1] == 0) rows[rows[0] < 0 ? 0 : 1] = i;
                }
                assertTrue("the Guide has no two channels that were never watched", rows[1] > 0);
                ListView list = (ListView) Reach.field(a, "guideList");
                list.requestFocus();
                list.setSelection(rows[0]);
            });
            try {
                assertTrue("a line for a channel never watched", Reach.waitFor(scenario, a -> guideLine(a, rows[0]).equals("no line")));
                scenario.onActivity(a -> {
                    Stats stats = (Stats) Reach.field(a, "stats");
                    Channel c = Reach.guideChannels(a).get(rows[0]);
                    PlayCounter pane = new PlayCounter();
                    long at = 1_000_000;
                    for (long ms : new long[]{30_000, 65 * Stats.MINUTE, 65 * Stats.MINUTE}) {
                        pane.chosen();
                        pane.record(stats, at, c, null, null, false);
                        pane.record(stats, at += ms, null, null, null, false);
                        at += 1_000_000;
                    }
                    Reach.call(a, "recordPlayTime"); // the half-minute note, with the Guide open
                    assertEquals("🕘  Watched 2 h 10 min  ·  3 times", guideLine(a, rows[0]));
                    ((ListView) Reach.field(a, "guideList")).setSelection(rows[1]);
                });
                // At once (within three seconds here), not with the next half-minute note.
                assertTrue("the line stayed for a channel never watched", Reach.waitFor(scenario, a -> guideLine(a, rows[1]).equals("no line"), 3_000));
                scenario.onActivity(a -> ((ListView) Reach.field(a, "guideList")).setSelection(rows[0]));
                assertTrue("back on the channel, its line isn't", Reach.waitFor(scenario, a -> guideLine(a, rows[0]).equals("🕘  Watched 2 h 10 min  ·  3 times"), 3_000));
            } finally {
                scenario.onActivity(a -> Reach.call(a, "hideGuide"));
            }
        }
    }

    @Test
    public void detailsTooLongForTheirLineScrollByThreeTimesAndTakeNoMoreLines() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the browse screen isn't showing", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen") && settled(a)));
            CharSequence[] was = new CharSequence[1];
            scenario.onActivity(a -> {
                TextView meta = (TextView) Reach.field(a, "nowMeta");
                was[0] = meta.getText();
                StringBuilder longer = new StringBuilder(meta.getText());
                while (meta.getPaint().measureText(longer.toString()) < 3 * meta.getWidth()) longer.append("  ·  News / Documentary / 1080p");
                meta.setText(longer);
            });
            assertTrue(Reach.waitFor(scenario, PreviewInfoTest::settled));
            scenario.onActivity(a -> {
                for (String name : new String[]{"nowMeta", "nowWatched"}) {
                    TextView line = (TextView) Reach.field(a, name);
                    assertEquals(name + " can take more than one line", 1, line.getMaxLines());
                    assertEquals(name + " doesn't scroll", TextUtils.TruncateAt.MARQUEE, line.getEllipsize());
                    assertEquals(name + " scrolls on and on", 3, line.getMarqueeRepeatLimit());
                }
                assertTrue("the details aren't scrolling", ((TextView) Reach.field(a, "nowMeta")).isSelected());
                TextView meta = (TextView) Reach.field(a, "nowMeta");
                assertEquals("the details went onto more lines", 1, meta.getLineCount());
                assertTrue("the details weren't too long for the test", meta.getLayout().getLineWidth(0) > meta.getWidth());
            });
            // Against the short details put back right away, not what was there at the start: the program on now can
            // arrive while this runs, and takes its own lines.
            String[] longOnes = new String[1];
            scenario.onActivity(a -> {
                longOnes[0] = places(a);
                ((TextView) Reach.field(a, "nowMeta")).setText(was[0]);
            });
            assertTrue(Reach.waitFor(scenario, PreviewInfoTest::settled));
            scenario.onActivity(a -> assertEquals("the lines under the preview moved for long details", places(a), longOnes[0]));
        }
    }
}
