package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.text.TextUtils;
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

import java.util.Collections;
import java.util.List;

/**
 * Under the preview (owner, 2026-12-18): what plays has a line saying how many times and for how long it was
 * watched, and its details are one line that scrolls by three times when it is too long, not several lines. The
 * Guide says the same of the channel highlighted.
 */
@RunWith(AndroidJUnit4.class)
public class PreviewInfoTest {
    private Runnable putBack, setting;
    private java.net.ServerSocket silent;
    /** Where the channels made up here play from: they go on loading, as the panel tells nothing of one that failed. */
    private String quiet;

    @Before
    public void keep() throws Exception {
        silent = PanePlayers.silent();
        quiet = "http://127.0.0.1:" + silent.getLocalPort() + "/";
        putBack = Reach.keepPlays();
        setting = Reach.keep(Reach.prefs("worldtv"), "set_showWatched");
        Reach.prefs("worldtv").edit().putString("set_showWatched", "on").commit(); // off until chosen
        Reach.startOnTheMenu(); // the browse screen, with the preview: not full screen, where a test before may have left it
    }

    @After
    public void restore() throws Exception {
        setting.run();
        putBack.run();
        silent.close();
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
        return !((View) Reach.field(a, "hintsView")).isLayoutRequested() && !((View) Reach.field(a, "rightPane")).isLayoutRequested() && ((View) Reach.field(a, "nowName")).getHeight() > 0;
    }

    @Test
    public void whatPlaysSaysHowOftenAndHowLongItWasWatched() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // A channel that never plays: nothing but this test counts for it.
            Channel never = new Channel(false, "preview-info-test", "Preview info test");
            never.sources.add(new Channel.Source(quiet + "nothing.m3u8", null, null, null, null, false));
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

            // Time watched off, as it is until chosen (owner, 2026-12-29: "have it off by default"): no line and no place kept, here and in full screen; on again brings it back.
            scenario.onActivity(a -> {
                TextView line = (TextView) Reach.field(a, "nowWatched"), over = (TextView) Reach.field(a, "infoWatched");
                Reach.call(a, "showInfoProgram", null, System.currentTimeMillis());
                assertEquals("🕘  Watched 2 h 10 min  ·  3 times", over.getText().toString());
                assertEquals(View.VISIBLE, over.getVisibility());
                Reach.prefs("worldtv").edit().remove("set_showWatched").commit();
                Reach.call(a, "showWatched");
                Reach.call(a, "showInfoProgram", null, System.currentTimeMillis());
                assertEquals("still under the preview", View.GONE, line.getVisibility());
                assertEquals("still in full screen's info", View.GONE, over.getVisibility());
                Reach.prefs("worldtv").edit().putString("set_showWatched", "on").commit();
                Reach.call(a, "showWatched");
                assertEquals("not back under the preview", View.VISIBLE, line.getVisibility());
                assertEquals("🕘  Watched 2 h 10 min  ·  3 times", line.getText().toString());
            });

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
                Reach.closeSettings(a);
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
        TextView program = (TextView) Reach.field(a, "nowProgram");
        int end = column.getHeight() - column.getPaddingBottom();
        return keys.getBottom() > end ? "the keys end " + (keys.getBottom() - end) + " px below the column, under a program of " + program.getHeight()
                + " px for " + program.getMaxLines() + " lines of " + program.getLineHeight() : null;
    }

    /**
     * A program too long for the column keeps to the lines there are, so every key under it stays on the screen (found
     * 2026-12-23: the last keys were cut off), and moves up through those lines three times, then rests at its start
     * ending in "…" (owner, 2026-12-23). One that fits shows whole and never moves.
     */
    @Test
    public void aLongProgramScrollsThreeTimesAndNeverCutsTheKeysUnderIt() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newCachedThreadPool();
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            // It plays all along: once a channel has failed the panel says "Nothing playing" and has no program.
            Channel plays = PanePlayers.channel(server, "preview-info-test", "Preview info test", "live.m3u8");
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(plays), 0, false));
            assertTrue("it never played, its keys all there", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen")
                    && (boolean) Reach.call(a, "previewSeen") && settled(a), 30_000));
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
                PanePlayers.stop(a);
            });
        } finally {
            workers.shutdownNow();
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

    /** A channel's name, country and a badge with its quality, not its category (owner, 2026-12-30); what it hasn't takes no room. */
    @Test
    public void whatPlaysHasItsNameAndWhatItIsAndNothingEmpty() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel all = new Channel(false, "preview-info-test", "Preview info test");
            all.country = "US";
            all.countryName = "United States";
            all.tags = "News, Nature";
            all.sources.add(new Channel.Source(quiet + "one.m3u8", null, null, "1080p", "West", true));
            Channel bare = new Channel(false, "preview-info-bare", "A name alone");
            bare.sources.add(new Channel.Source(quiet + "three.m3u8", null, null, null, null, false));
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(all), 0, false));
            assertTrue("it never showed", Reach.waitFor(scenario, a -> "Preview info test".contentEquals(((TextView) Reach.field(a, "nowName")).getText()) && settled(a)));
            int[] high = new int[1];
            scenario.onActivity(a -> {
                // Owner (2026-12-30): "show the quality badge instead": the category is in the rows' badges.
                assertTrue(tag(a, "nowMeta"), tag(a, "nowMeta").endsWith("United States"));
                TextView badge = (TextView) Reach.field(Reach.field(a, "nowHead"), "badge");
                assertEquals("1080p", badge.getText().toString());
                assertTrue("the badge is cut", badge.getLayout().getEllipsisCount(0) == 0);
                TextView name = (TextView) Reach.field(a, "nowName");
                assertTrue("the badge is beside the name, whose line is its own", Reach.place(badge).top >= Reach.place(name).bottom);
                assertEquals("not beside the country", Reach.place((View) Reach.field(a, "nowMeta")).centerY(), Reach.place(badge).centerY(), 2);
                assertEquals("a channel's name is in the middle", android.view.Gravity.START, ((TextView) Reach.field(a, "nowName")).getGravity() & android.view.Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK);
                high[0] = ((View) Reach.field(a, "nowPanel")).getHeight();
                Reach.call(a, "play", Collections.singletonList(bare), 0, false);
            });
            assertTrue("the next one never showed", Reach.waitFor(scenario, a -> "A name alone".contentEquals(((TextView) Reach.field(a, "nowName")).getText()) && settled(a)));
            scenario.onActivity(a -> {
                for (String name : new String[]{"nowMeta", "nowRule", "nowTitle", "nowWhen", "nowProgram", "nowTrack", "nowArtist"}) assertEquals(name, "none", tag(a, name));
                assertTrue("an empty badge", !((View) Reach.field(Reach.field(a, "nowHead"), "badge")).isShown());
                assertTrue("as high as with all of it", ((View) Reach.field(a, "nowPanel")).getHeight() < high[0]);
            });
        }
    }

    /**
     * Owner (2026-12-30): "think of some stuff to add to the badge", then "do your recommendation": which of its
     * streams is on, and whether it is in a group, as each comes or goes; its country is told by its flag alone
     * where the name has no room, and nothing is cut.
     */
    @Test
    public void theBadgeTellsWhatTheStreamHas() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel c = new Channel(false, "preview-badge-test", "Preview badge test");
            c.country = "US";
            c.countryName = "United States";
            c.tags = "Documentary, Nature";
            for (String quality : new String[]{"1080p", "720p"}) c.sources.add(new Channel.Source(quiet + quality + ".m3u8", null, null, quality, null, false));
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(c), 0, false));
            assertTrue("it never showed", Reach.waitFor(scenario, a -> "Preview badge test".contentEquals(((TextView) Reach.field(a, "nowName")).getText()) && settled(a)));
            ChannelGroups groups = Reach.read(scenario, a -> (ChannelGroups) Reach.field(a, "channelGroups"));
            try {
                scenario.onActivity(a -> {
                    String said = badge(a), on = (int) Reach.field(Reach.call(a, "active"), "sourceIndex") + 1 + " / 2";
                    assertTrue("which stream is on: " + said, said.matches("\\d+p  │  📡 " + on));
                    Reach.set(Reach.call(a, "active"), "cuesSeen", true);
                    Reach.call(a, "tracksChanged");
                    assertEquals("captions are told of (owner, the same day: \"remove cc and speaker icon\")", said, badge(a));
                    groups.add("Badge test", false);
                    groups.toggle("Badge test", c, 0);
                    Reach.call(a, "groupsChanged");
                    assertTrue(badge(a), badge(a).endsWith("p  │  📡 " + on + "  📁"));
                });
                assertTrue(Reach.waitFor(scenario, a -> !((View) Reach.field(a, "nowPanel")).isLayoutRequested()));
                scenario.onActivity(a -> {
                    TextView badge = (TextView) Reach.field(Reach.field(a, "nowHead"), "badge"), meta = (TextView) Reach.field(a, "nowMeta");
                    assertEquals("the badge is cut", 0, badge.getLayout().getEllipsisCount(0));
                    assertTrue("the country is cut: " + meta.getText(), meta.getLayout().getLineWidth(0) <= meta.getWidth());
                    assertTrue("no flag: " + meta.getText(), meta.getText().toString().startsWith(Util.flag("US")));
                });
            } finally {
                scenario.onActivity(a -> {
                    groups.delete("Badge test", false);
                    Reach.call(a, "groupsChanged");
                });
            }
            scenario.onActivity(a -> assertFalse(badge(a), badge(a).contains("📁")));
        }
    }

    /** A station's panel has its quality in the badge too and the folder of one in a group, not its genre nor which of its streams is on (owner, 2026-12-30). */
    @Test
    public void aStationsBadgeHasItsQualityAndItsFolder() {
        Runnable mode = Reach.keep(Reach.prefs("worldtv"), "radioMode");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Channel station = new Channel(true, "preview-station-test", "Preview station test");
            station.country = "US";
            station.countryName = "United States";
            station.tags = "jazz";
            for (int i = 1; i < 3; i++) station.sources.add(new Channel.Source(quiet + i + ".mp3", null, null, "MP3 128 kbps", null, false));
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", true);
                Reach.call(a, "play", Collections.singletonList(station), 0, false);
            });
            assertTrue("it never showed", Reach.waitFor(scenario, a -> "Preview station test".contentEquals(((TextView) Reach.field(a, "nowName")).getText()) && settled(a)));
            assertEquals("MP3 128 kbps", Reach.read(scenario, PreviewInfoTest::badge));
            ChannelGroups groups = Reach.read(scenario, a -> (ChannelGroups) Reach.field(a, "channelGroups"));
            try {
                scenario.onActivity(a -> {
                    groups.add("Badge test", true);
                    groups.toggle("Badge test", station, 0);
                    Reach.call(a, "groupsChanged");
                    assertEquals("MP3 128 kbps  │  📁", badge(a));
                });
            } finally {
                scenario.onActivity(a -> {
                    groups.delete("Badge test", true);
                    Reach.call(a, "groupsChanged");
                });
            }
        } finally {
            mode.run();
        }
    }

    /** The panel's country keeps its name as long as it fits beside the badge, and the fullest badge there can be is whole. */
    @Test
    public void theCountryGivesWayOnlyWhereItMust() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no panel", Reach.waitFor(scenario, a -> ((View) Reach.field(Reach.field(a, "nowHead"), "box")).getWidth() > 0, 30_000));
            scenario.onActivity(a -> {
                Object head = Reach.field(a, "nowHead");
                TextView badge = (TextView) Reach.field(head, "badge"), meta = (TextView) Reach.field(a, "nowMeta");
                float dp = a.getResources().getDisplayMetrics().density, box = ((View) Reach.field(head, "box")).getWidth();
                int whole = 0, flag = 0;
                StringBuilder name = new StringBuilder("I");
                for (int i = 0; i < 90; i++) {
                    Channel c = new Channel(false, "fit-test", "Fit test");
                    c.country = "QZ"; // no country's, so that it goes by the name given here
                    c.countryName = name.append('i').toString();
                    c.sources.add(new Channel.Source(quiet + "a.m3u8", null, null, "1080p", null, false));
                    Reach.call(head, "show", c, 0, "");
                    String place = Util.flag("QZ") + " " + name;
                    float needs = meta.getPaint().measureText(place) + 12 * dp
                            + badge.getPaint().measureText(badge.getText().toString()) + badge.getPaddingLeft() + badge.getPaddingRight();
                    boolean named = meta.getText().toString().contains(name);
                    if (named) whole++; else flag++;
                    if (needs + 3 * dp < box) assertTrue(needs + " of " + box + " and only the flag, for " + name.length() + " letters", named);
                    if (needs - 3 * dp > box) assertFalse("no room for " + name.length() + " letters", named);
                }
                assertTrue("both were seen: " + whole + ", " + flag, whole > 0 && flag > 0);
                Channel full = new Channel(false, "full-test", "Full test");
                full.country = "GB";
                full.countryName = "United Kingdom";
                full.tags = "Documentary, Entertainment";
                full.sources.add(new Channel.Source(quiet + "a.m3u8", null, null, "1080p", null, false));
                Reach.call(head, "show", full, 0, "📡 12 / 24  📁");
                badge.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED); // as drawn, with its icons: the emoji they are written as are wider
                float wide = badge.getMeasuredWidth()
                        + meta.getPaint().measureText(meta.getText().toString()) + 12 * dp;
                assertTrue("the fullest badge is " + wide + " wide with its flag, of " + box + ": " + badge.getText(), wide <= box);
                Reach.call(a, "showHead");
            });
        }
    }

    /**
     * Owner (2026-12-30), going between a channel with a badge and one without: "the panels size just
     * twitches". The panel is as high without a badge, and no empty outline shows.
     */
    @Test
    public void thePanelIsAsHighWithoutABadge() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            int[] high = new int[2];
            for (int i = 0; i < 2; i++) {
                Channel c = new Channel(false, "preview-info-badge-" + i, "Badge " + i);
                c.country = "JP";
                c.countryName = "Japan";
                c.tags = "Shop"; // told in neither
                c.sources.add(new Channel.Source(quiet + "nothing.m3u8", null, null, i == 1 ? "720p" : null, null, false));
                scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(c), 0, false));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue(Reach.waitFor(scenario, PreviewInfoTest::settled, 5_000));
                String says = Reach.read(scenario, PreviewInfoTest::badge);
                assertEquals("its badge: " + says, i == 1, !says.isEmpty());
                assertEquals("an empty badge's outline shows", i == 1, Reach.read(scenario, a -> ((View) Reach.field(Reach.field(a, "nowHead"), "badge")).isShown()));
                high[i] = Reach.read(scenario, a -> ((View) Reach.field(a, "nowPanel")).getHeight());
            }
            assertEquals("the panel's height", high[1], high[0]);
        }
    }

    /**
     * A name in Japanese, or in any other letters, leaves everything where it is (owner, 2026-12-30: "when you select a channel that
     * has japanese characters, the channel info pane moves"), and none of its letters is cut off. The same for a program's title.
     */
    @Test
    public void namesInOtherLettersMoveNothing() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            String latin = placesNamed(scenario, "Nature Égypte");
            StringBuilder cuts = new StringBuilder();
            for (String name : new String[]{"日本の自然", "動物の世界チャンネル", "자연 다큐멘터리", "自然頻道", "ธรรมชาติและสัตว์ป่า", "प्रकृति और वन्यजीव", "الطبيعة والحيوانات", "Природа Й", "Thiên nhiên Ễ"}) {
                assertEquals(name, latin, placesNamed(scenario, name));
                for (String line : new String[]{"nowName", "nowTitle", "nowMeta"}) {
                    String cut = Reach.read(scenario, a -> {
                        TextView t = (TextView) Reach.field(a, line);
                        android.graphics.Rect ink = new android.graphics.Rect();
                        t.getPaint().getTextBounds(name, 0, name.length(), ink);
                        int top = t.getBaseline() + ink.top, bottom = t.getBaseline() + ink.bottom;
                        return top >= 0 && bottom <= t.getHeight() ? "" : top + " to " + bottom + " of " + t.getHeight();
                    });
                    if (!cut.isEmpty()) cuts.append(name).append(" in ").append(line).append(": ").append(cut).append("; ");
                }
            }
            assertEquals("cut off", "", cuts.toString());
        }
    }

    /** Where the lines are, and their letters, once the panel has this for the channel, its country and its program. */
    private static String placesNamed(ActivityScenario<MainActivity> scenario, String name) {
        scenario.onActivity(a -> {
            for (String line : new String[]{"nowName", "nowTitle", "nowMeta"}) ((TextView) Reach.field(a, line)).setText(name);
            ((View) ((View) Reach.field(a, "nowMeta")).getParent()).setVisibility(View.VISIBLE);
            ((View) ((View) Reach.field(a, "nowTitle")).getParent()).setVisibility(View.VISIBLE);
        });
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertTrue(Reach.waitFor(scenario, PreviewInfoTest::settled, 5_000));
        return Reach.read(scenario, a -> {
            StringBuilder out = new StringBuilder();
            for (String line : new String[]{"nowName", "nowMeta", "nowTitle", "nowPanel"}) {
                View v = (View) Reach.field(a, line);
                int[] at = new int[2];
                v.getLocationInWindow(at);
                out.append(line).append(' ').append(at[1]).append('+').append(v.getHeight()).append(" letters at ").append(v.getBaseline()).append("; ");
            }
            return out.toString();
        });
    }

    private static String badge(MainActivity a) {
        return ((TextView) Reach.field(Reach.field(a, "nowHead"), "badge")).getText().toString();
    }

    private static String tag(MainActivity a, String view) {
        View v = (View) Reach.field(a, view);
        return !v.isShown() ? "none" : v instanceof TextView ? ((TextView) v).getText().toString() : "shown";
    }

    /** Every key's words fit on one line of the keys' box, in every menu language: a row breaks only between keys. */
    @Test
    public void everyKeyFitsOnALineOfItsBoxInEveryLanguage() {
        Runnable language = Reach.keep(Reach.prefs("worldtv"), "set_lang");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            assertTrue(Reach.waitFor(scenario, PreviewInfoTest::settled));
            scenario.onActivity(a -> {
                TextView keys = (TextView) Reach.field(a, "hintsView");
                int room = keys.getWidth() - keys.getPaddingLeft() - keys.getPaddingRight();
                StringBuilder wide = new StringBuilder();
                try {
                    for (String lang : I18n.CODES) {
                        if (lang.equals("auto")) continue;
                        I18n.set(lang);
                        for (String key : new String[]{"Hold OK  ·  add or remove from group",
                                "◀ ▶ or Hold ▲ ▼  jump by letter", "Hold ◀  ·  jump to search & filters", "Hold ◀  ·  jump to group menu", "▶  ·  show preview in full screen", "OK or ▶  ·  show preview in full screen", "▲ at the top  ·  go to TV/Radio switch",
                                "BACK  ·  close menu"}) {
                            String said = I18n.t(key);
                            if (!lang.equals("en") && said.equals(key)) wide.append("\n").append(lang).append(" has no words for ").append(key);
                            float is = android.text.Layout.getDesiredWidth(KeyHints.row(said), keys.getPaint());
                            // After another key, in a line that has no room for all of it: whole on the next one, not cut at "TV/".
                            String filler = "OK  ·  X";
                            while (android.text.Layout.getDesiredWidth(KeyHints.row(filler), keys.getPaint()) <= room - is) filler += "x";
                            CharSequence two = KeyHints.row(filler, said);
                            android.text.Layout lines = new android.text.StaticLayout(two, keys.getPaint(), room, android.text.Layout.Alignment.ALIGN_NORMAL, 1, 0, false);
                            String last = two.subSequence(lines.getLineStart(lines.getLineCount() - 1), two.length()).toString().trim();
                            if (lines.getLineCount() != 2 || !last.equals(KeyHints.row(said).toString().trim())) wide.append("\n").append(lang).append(" isn't whole on a line: ").append(last);
                            if (is > room) wide.append("\n").append(lang).append(" ").append(Math.round(is)).append(" of ").append(room).append(": ").append(said);
                        }
                    }
                } finally {
                    I18n.set("en");
                }
                assertEquals("too wide for one line", "", wide.toString());
            });
        } finally {
            language.run();
        }
    }

    @Test
    public void detailsTooLongForTheirLineScrollByThreeTimesAndTakeNoMoreLines() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("the browse screen isn't showing", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "fullscreen") && settled(a)));
            Channel from = new Channel(false, "preview-info-test", "Preview info test");
            from.country = "US";
            from.countryName = "United States";
            from.sources.add(new Channel.Source(quiet + "nothing.m3u8", null, null, null, null, false));
            scenario.onActivity(a -> Reach.call(a, "play", Collections.singletonList(from), 0, false));
            assertTrue("where it is from never showed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "nowMeta")).getWidth() > 0 && settled(a)
                    && ((TextView) Reach.field(a, "nowMeta")).getText().toString().endsWith("United States")));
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
