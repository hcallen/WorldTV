package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The channel that plays has an ice blue ▶ at the right end of its name's line, before the badge, and nothing on its logo
 * (owner, 2026-12-31: "do the right end for both"). The Guide's rows: changeChannelAndTheGuideMarkWhatPlays and PerformanceDeviceTest.
 */
@RunWith(AndroidJUnit4.class)
public class PlayingMarkDeviceTest {
    private Runnable plays;

    @Before
    public void keep() {
        plays = Reach.keepPlays();
    }

    @After
    public void putBack() {
        plays.run();
    }

    /** Whatever the length of its name, the words end before the ▶, the ▶ before the badge, and the name is cut no shorter for it. */
    @Test
    public void theMarkIsAtTheEndOfTheNamesLine() throws Exception {
        Runnable details = Reach.badge("category");
        // It never answers: what it should play goes on loading, as one that fails has no mark.
        try (java.net.ServerSocket server = PanePlayers.silent(); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no channels to look at", Reach.waitFor(scenario, a -> !Reach.channelHolders(a).isEmpty())); // the list may still load
            String letters = "Nature and Wildlife of the North and the South and the East";
            for (int length = 6; length <= letters.length(); length += 4) {
                String name = letters.substring(0, length).trim();
                scenario.onActivity(a -> {
                    List<Channel> made = new ArrayList<>();
                    for (int i = 0; i < 2; i++) { // alike but for playing
                        Channel c = new Channel(false, "made" + name.length() + "-" + i, name); // another one each time: one alone is given up before the last
                        c.country = "CA";
                        c.countryName = "Canada";
                        c.tags = "Documentary / Entertainment / Education";
                        c.sources.add(source(server, 100 * name.length() + i));
                        made.add(c);
                    }
                    Reach.call(a, "setResults", new ArrayList<Group>(), made, "");
                });
                assertTrue(name + ": the rows never came", laidOut(scenario));
                scenario.onActivity(a -> {
                    Reach.call(a, "play", Reach.shown(a), 1, false);
                    // Not given up however long a picture takes: the emulator's graphics can stand still for 13 s and more (2026-12-31).
                    Reach.call(Reach.call(a, "active"), "cancelTimers");
                });
                assertTrue(name + ": the rows never settled", laidOut(scenario));
                scenario.onActivity(a -> {
                    float dp = a.getResources().getDisplayMetrics().density;
                    ViewGroup row = (ViewGroup) Reach.channelList(a).getChildAt(1);
                    TextView other = part(Reach.channelList(a).getChildAt(0), "name"), words = part(row, "name"), badge = part(row, "badge");
                    assertFalse("the other one is marked", PlayingMark.on(other));
                    assertEquals(0, PlayingMark.room(other));
                    assertTrue(name + ": not marked, " + (Reach.call(a, "playingPane") == null ? "its stream was given up" : "though its stream is loading"), PlayingMark.on(words));
                    assertNull("something is still on the logo", ((View) Reach.field(row.getTag(), "logo")).getForeground());
                    assertEquals("a playing row is as high as the others", Reach.channelList(a).getChildAt(0).getHeight(), row.getHeight());

                    Rect line = in(row, words), end = in(row, badge);
                    assertTrue(name + ": the badge is over the name's line", line.right <= end.left);
                    int from = line.right - PlayingMark.room(words); // where the words have to end
                    for (boolean loads : new boolean[]{true, false}) { // the circle, and the ▶ in its place
                        String mark = name + (loads ? ": the circle" : ": ▶");
                        assertFalse(mark + " changed the name's room", PlayingMark.show(words, true, loads));
                        assertFalse(mark + " laid the row out again", words.isLayoutRequested());
                        int[] seen = ice(row, new Rect(line.left, line.top, line.right, line.bottom));
                        assertTrue(mark + " isn't drawn", seen[2] > 20);
                        assertTrue(mark + " from " + seen[0] + ", the words may go to " + from, seen[0] >= from);
                        assertTrue(mark + " to " + seen[1] + ", the badge starts at " + end.left, seen[1] < end.left && end.left - seen[1] < 20 * dp);
                    }
                    // The badge gives up the room, not the name: as much of it can be read as beside the row that doesn't play.
                    float whole = Layout.getDesiredWidth(words.getText(), words.getPaint());
                    float had = Math.min(whole, other.getWidth()), has = Math.min(whole, words.getWidth() - PlayingMark.room(words));
                    boolean least = badge.getPaint().measureText(badge.getText().toString()) <= 73 * dp; // the badge has no more to give
                    assertTrue(name + ": " + has / dp + " dp of it left of " + had / dp + ", beside \"" + badge.getText() + "\"", has >= had - 1 || least);
                });
            }
        } finally {
            details.run();
        }
    }

    /**
     * Owner (2026-12-31): "can the blue play icon only show on the channel when a stream has successully loaded, during the loading phase
     * have a blue spinning refresh thing": the circle turns until the stream has started, then the ▶ stands still in its place. Paused before
     * that, it has neither.
     */
    @Test
    public void aCircleTurnsUntilTheStreamHasStarted() throws Exception {
        ExecutorService workers = Executors.newCachedThreadPool();
        CountDownLatch starts = new CountDownLatch(1);
        try (java.net.ServerSocket server = PanePlayers.serveLive(workers, starts); ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no channels to look at", Reach.waitFor(scenario, a -> !Reach.channelHolders(a).isEmpty())); // the list may still load
            List<Channel> two = new ArrayList<>();
            for (int i = 0; i < 2; i++) two.add(PanePlayers.channel(server, "circle" + i, "Circle " + i, "live.m3u8"));
            scenario.onActivity(a -> Reach.call(a, "setResults", new ArrayList<Group>(), two, ""));
            assertTrue("the rows never came", laidOut(scenario));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 1, false);
                assertTrue("no circle while it loads", PlayingMark.turns(part(Reach.channelList(a).getChildAt(1), "name")));
                Reach.call(a, "pause");
                assertFalse("paused before it started", PlayingMark.on(part(Reach.channelList(a).getChildAt(1), "name")));
                Reach.call(a, "togglePause", android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                assertTrue("no circle when it goes on", PlayingMark.turns(part(Reach.channelList(a).getChildAt(1), "name")));
            });
            assertTrue(laidOut(scenario));
            assertTrue("it stands still", asksForMore(scenario));
            starts.countDown();
            assertTrue("no ▶ once it plays", Reach.waitFor(scenario, a -> {
                TextView name = part(Reach.channelList(a).getChildAt(1), "name");
                return PanePlayers.playing(a) && PlayingMark.on(name) && !PlayingMark.turns(name);
            }, 30_000));
            assertFalse("the ▶ is drawn over and over", asksForMore(scenario));
            scenario.onActivity(PanePlayers::stop);
        } finally {
            workers.shutdownNow();
        }
    }

    /** On a TV that reads from right to left the name stands at the mark's right: the gap after the mark is at its left there, toward the badge. */
    @Test
    public void theGapIsOnTheBadgesSideInBothDirections() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                float dp = a.getResources().getDisplayMetrics().density;
                for (boolean loads : new boolean[]{true, false}) {
                    TextView name = new TextView(a);
                    PlayingMark.show(name, true, loads);
                    android.graphics.drawable.Drawable mark = name.getCompoundDrawablesRelative()[2];
                    for (int way : new int[]{View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL}) {
                        mark.setLayoutDirection(way);
                        Bitmap b = Bitmap.createBitmap(mark.getIntrinsicWidth(), mark.getIntrinsicHeight(), Bitmap.Config.ARGB_8888);
                        mark.draw(new Canvas(b));
                        int first = b.getWidth(), last = -1;
                        for (int x = 0; x < b.getWidth(); x++) for (int y = 0; y < b.getHeight(); y++) if (b.getPixel(x, y) != 0) {
                            first = Math.min(first, x);
                            last = Math.max(last, x);
                        }
                        int left = first, right = b.getWidth() - 1 - last;
                        boolean rtl = way == View.LAYOUT_DIRECTION_RTL;
                        assertTrue((loads ? "circle" : "▶") + (rtl ? " from right to left: " : ": ") + left + " left, " + right + " right", (rtl ? left - right : right - left) >= 2 * dp);
                    }
                }
            });
        }
    }

    /** Whether the mark of the second row, as it is drawn, asks to be drawn again a moment later. */
    private static boolean asksForMore(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            android.graphics.drawable.Drawable mark = part(Reach.channelList(a).getChildAt(1), "name").getCompoundDrawablesRelative()[2];
            android.graphics.drawable.Drawable.Callback row = mark.getCallback();
            boolean[] more = {false};
            mark.setCallback(new android.graphics.drawable.Drawable.Callback() {
                @Override public void invalidateDrawable(android.graphics.drawable.Drawable d) { more[0] = true; }
                @Override public void scheduleDrawable(android.graphics.drawable.Drawable d, Runnable what, long when) { more[0] = true; }
                @Override public void unscheduleDrawable(android.graphics.drawable.Drawable d, Runnable what) {}
            });
            mark.draw(new Canvas(Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)));
            mark.setCallback(row);
            return more[0];
        });
    }

    private static Channel.Source source(java.net.ServerSocket server, int i) {
        try {
            return PanePlayers.channel(server, "x", "x", i + ".m3u8").sources.get(0);
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    /** It goes with what plays, and a row that stays as it is isn't laid out again. */
    @Test
    public void theMarkMovesToTheChannelThatPlays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no channels to look at", Reach.waitFor(scenario, a -> Reach.channelHolders(a).size() > 3));
            scenario.onActivity(a -> Reach.call(a, "play", Reach.shown(a), 0, false));
            assertTrue("the rows never settled", Reach.waitFor(scenario, a -> !Reach.channelList(a).isLayoutRequested()));
            scenario.onActivity(a -> {
                Reach.call(a, "refreshVisibleChannelRows", Reach.channelList(a), Reach.field(a, "shownCountries"), Reach.shown(a), -1, null);
                for (Object row : Reach.channelHolders(a).values()) {
                    assertFalse("a row is laid out again with nothing new", ((TextView) Reach.field(row, "name")).isLayoutRequested());
                }
            });
            scenario.onActivity(a -> {
                ListView list = Reach.channelList(a);
                int first = Reach.channelHolders(a).keySet().iterator().next(), top = first - ((List<?>) Reach.field(a, "shownCountries")).size();
                TextView one = (TextView) Reach.field(Reach.channelHolders(a).get(first), "name"), two = (TextView) Reach.field(Reach.channelHolders(a).get(first + 1), "name");
                Reach.call(a, "play", Reach.shown(a), top, false);
                assertTrue(PlayingMark.on(one));
                assertFalse(PlayingMark.on(two));
                Object mark = one.getCompoundDrawablesRelative()[2];
                Reach.call(a, "refreshVisibleChannelRows", list, Reach.field(a, "shownCountries"), Reach.shown(a), -1, null);
                assertTrue("the same mark was put on again", mark == one.getCompoundDrawablesRelative()[2]);
                Reach.call(a, "play", Reach.shown(a), top + 1, false);
                assertFalse("still on the one before", PlayingMark.on(one));
                assertEquals("its room is still kept", one.getPaddingRight(), one.getCompoundPaddingRight());
                assertTrue(PlayingMark.on(two));
            });
        }
    }

    /** The Change channel pop-up, and the Guide: there at the end of the name's line in the channel's card. */
    @Test
    public void changeChannelAndTheGuideMarkWhatPlays() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.openGuide(scenario);
            assertTrue("the Guide never listed anything", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "guideList")).getChildCount() > 2));
            scenario.onActivity(a -> {
                ListView list = (ListView) Reach.field(a, "guideList");
                Reach.call(a, "play", Reach.guideChannels(a), list.getFirstVisiblePosition() + 1, false);
            });
            assertTrue("no ▶ in the Guide", Reach.waitFor(scenario, a -> {
                ViewGroup row = (ViewGroup) ((ListView) Reach.field(a, "guideList")).getChildAt(1);
                TextView name = part(row, "name");
                return PlayingMark.on(name) && !name.isLayoutRequested();
            }, 5_000));
            scenario.onActivity(a -> {
                ViewGroup row = (ViewGroup) ((ListView) Reach.field(a, "guideList")).getChildAt(1);
                TextView name = part(row, "name");
                Rect line = in(row, name), card = in(row, (View) ((View) name.getParent()).getParent());
                int[] seen = ice(row, line);
                assertTrue("no ▶ drawn", seen[2] > 20);
                assertTrue("▶ over the words", seen[0] >= line.right - PlayingMark.room(name));
                assertTrue("▶ on the card's outline", seen[1] < card.right - a.getResources().getDisplayMetrics().density * 3);
                assertNull(((View) Reach.field(row.getTag(), "logo")).getForeground());
                Reach.call(a, "hideGuide");
            });
            assertTrue("no channels", Reach.waitFor(scenario, a -> !Reach.channelHolders(a).isEmpty()));
            scenario.onActivity(a -> Reach.call(a, "play", new ArrayList<>(Reach.shown(a)), 0, true));
            assertTrue("full screen didn't open", Reach.waitFor(scenario, a -> (Boolean) Reach.field(a, "fullscreen")));
            scenario.onActivity(a -> Reach.call(a, "showSplitPicker", false));
            assertTrue("no ▶ in Change channel", Reach.waitFor(scenario, a -> {
                ListView list = (ListView) Reach.field(a, "splitPickerList");
                for (int i = 0; i < list.getChildCount(); i++) {
                    Object row = list.getChildAt(i).getTag();
                    if (row.getClass().getSimpleName().equals("ChannelHolder") && PlayingMark.on((TextView) Reach.field(row, "name"))) return true;
                }
                return false;
            }));
        }
    }

    private static TextView part(View row, String name) {
        return (TextView) Reach.field(row.getTag(), name);
    }

    private static boolean laidOut(ActivityScenario<MainActivity> scenario) {
        return Reach.waitFor(scenario, a -> {
            ListView list = Reach.channelList(a);
            return list.getChildCount() == 2 && !list.isLayoutRequested() && list.getChildAt(1).getWidth() > 0 && !part(list.getChildAt(1), "name").isLayoutRequested();
        });
    }

    private static Rect in(ViewGroup row, View v) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        row.offsetDescendantRectToMyCoords(v, r);
        return r;
    }

    /** Draws the row and looks there for ice blue: {first column, last column, how many pixels}. */
    private static int[] ice(ViewGroup row, Rect where) {
        Bitmap b = Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
        row.draw(new Canvas(b));
        int[] seen = {Integer.MAX_VALUE, -1, 0};
        for (int x = where.left; x < where.right; x++) {
            for (int y = where.top; y < where.bottom; y++) {
                if (b.getPixel(x, y) != 0xFF74BEFF) continue;
                seen[0] = Math.min(seen[0], x);
                seen[1] = Math.max(seen[1], x);
                seen[2]++;
            }
        }
        b.recycle();
        return seen;
    }
}
