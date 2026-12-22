package app.worldtv;

import static org.junit.Assert.assertEquals;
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
    @Test
    public void theGuideSaysHowOftenAndHowLongTheChannelHighlightedWasWatched() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            int[] rows = {-1, -1}; // two channels never watched, so that what this test adds is all there is
            scenario.onActivity(a -> {
                Stats stats = (Stats) Reach.field(a, "stats");
                List<Channel> all = Reach.guideChannels(a);
                for (int i = 0; i < all.size() && rows[1] < 0; i++) {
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
