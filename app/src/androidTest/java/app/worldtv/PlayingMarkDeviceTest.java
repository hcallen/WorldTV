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
    public void theMarkIsAtTheEndOfTheNamesLine() {
        Runnable details = Reach.badge("category");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no channels to look at", Reach.waitFor(scenario, a -> !Reach.channelHolders(a).isEmpty())); // the list may still load
            String letters = "Nature and Wildlife of the North and the South and the East";
            for (int length = 6; length <= letters.length(); length += 4) {
                String name = letters.substring(0, length).trim();
                scenario.onActivity(a -> {
                    List<Channel> made = new ArrayList<>();
                    for (int i = 0; i < 2; i++) { // alike but for playing
                        Channel c = new Channel(false, "made" + i, name);
                        c.country = "CA";
                        c.countryName = "Canada";
                        c.tags = "Documentary / Entertainment / Education";
                        c.sources.add(new Channel.Source("http://127.0.0.1:1/" + i + ".m3u8", null, null, null, null, false));
                        made.add(c);
                    }
                    Reach.call(a, "setResults", new ArrayList<Group>(), made, "");
                });
                assertTrue(name + ": the rows never came", laidOut(scenario));
                scenario.onActivity(a -> Reach.call(a, "play", Reach.shown(a), 1, false));
                assertTrue(name + ": the rows never settled", laidOut(scenario));
                scenario.onActivity(a -> {
                    float dp = a.getResources().getDisplayMetrics().density;
                    ViewGroup row = (ViewGroup) Reach.channelList(a).getChildAt(1);
                    TextView other = part(Reach.channelList(a).getChildAt(0), "name"), words = part(row, "name"), badge = part(row, "badge");
                    assertFalse("the other one is marked", PlayingMark.on(other));
                    assertEquals(0, PlayingMark.room(other));
                    assertTrue("not marked", PlayingMark.on(words));
                    assertNull("something is still on the logo", ((View) Reach.field(row.getTag(), "logo")).getForeground());
                    assertEquals("a playing row is as high as the others", Reach.channelList(a).getChildAt(0).getHeight(), row.getHeight());

                    Rect line = in(row, words), end = in(row, badge);
                    assertTrue(name + ": the badge is over the name's line", line.right <= end.left);
                    int from = line.right - PlayingMark.room(words); // where the words have to end
                    int[] seen = ice(row, new Rect(line.left, line.top, line.right, line.bottom));
                    assertTrue(name + ": no ▶ drawn", seen[2] > 20);
                    assertTrue(name + ": ▶ from " + seen[0] + ", the words may go to " + from, seen[0] >= from);
                    assertTrue(name + ": ▶ to " + seen[1] + ", the badge starts at " + end.left, seen[1] < end.left && end.left - seen[1] < 20 * dp);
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
