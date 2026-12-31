package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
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

import java.util.List;

/**
 * Settings, Browsing: Channel details, Channel badge and Guide details (owner, 2026-12-30): what each row tells, each place
 * chosen and put in order in a pop-up of its own.
 */
@RunWith(AndroidJUnit4.class)
public class ChannelDetailsDeviceTest {
    private static final String[] KEYS = {"flag", "country", "language", "category", "streams", "quality", "group", "new", "lock"};
    private final SharedPreferences prefs = Reach.prefs("worldtv");
    private Runnable settings, plays;

    @Before
    public void asNew() {
        String[] keys = {"set_rowDetails", "set_rowBadge", "set_stationDetails", "set_stationBadge", "set_guideDetails", "radioMode"};
        settings = Reach.keep(prefs, keys);
        plays = Reach.keepPlays();
        SharedPreferences.Editor e = prefs.edit();
        for (String key : keys) e.remove(key);
        e.commit();
        Reach.startOnTheMenu();
    }

    @After
    public void putBack() {
        settings.run();
        plays.run();
    }

    /** Owner: "a new popup to set them": OK turns one on or off, the pop-up stays, the example over it shows what that does, and BACK closes it. */
    @Test
    public void eachPlaceHasASwitchForEveryDetail() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            String[][] places = {{"Channel details", "set_rowDetails", "2"}, {"Channel badge", "set_rowBadge", "2"},
                    {"Guide details", "set_guideDetails", "5"}, {"Station details", "set_stationDetails", "2"}, {"Station badge", "set_stationBadge", "1"}};
            assertEquals("not in the order asked for (owner, 2026-12-30: Guide details under Channel badge)", java.util.Arrays.asList("Channel details", "Channel badge", "Guide details", "Station details", "Station badge"),
                    Reach.read(scenario, ChannelDetailsDeviceTest::rowsInOrder));
            List<String> usual = java.util.Arrays.asList("flag country", "category lock", "flag country category streams lock", "flag country", "category");
            for (int p = 0; p < places.length; p++) {
                String pref = places[p][1];
                String[] has = places[p][0].startsWith("Station") ? java.util.Arrays.copyOf(KEYS, KEYS.length - 1) : KEYS; // no region lock
                String of = " / " + has.length;
                View row = Keys.toSetting(scenario, places[p][0]);
                assertTrue(Keys.settingValue(scenario, row), Keys.settingValue(scenario, row).startsWith(places[p][2] + of));
                Keys.ok();
                assertTrue("no pop-up", Reach.waitFor(scenario, Keys::choicesOpen, 5_000));
                assertEquals(java.util.Arrays.asList(has), keys(scenario));
                allInSight(scenario);
                String first = sample(scenario);
                for (String key : has) {
                    boolean on = java.util.Arrays.asList(usual.get(p).split(" ")).contains(key);
                    Keys.goTo(scenario, key);
                    assertEquals(places[p][0] + ", " + key + " at first", on ? "On" : "Off", word(scenario));
                    Keys.ok();
                    assertTrue(key + " still says " + word(scenario) + ", being moved: " + Reach.read(scenario, a -> Reach.field(a, "movingDetail")) + ", kept: " + prefs.getString(pref, null),
                            Reach.waitFor(scenario, a -> wordNow(a).equals(on ? "Off" : "On")));
                    assertEquals(key, !on, java.util.Arrays.asList(prefs.getString(pref, "").split(",")).contains(key));
                    assertFalse(key + " changes nothing of the example", first.equals(sample(scenario)));
                    assertTrue(key + " closed the pop-up", Reach.read(scenario, Keys::choicesOpen));
                    Keys.ok();
                    assertTrue(Reach.waitFor(scenario, a -> wordNow(a).equals(on ? "On" : "Off")));
                    assertEquals(key + " back", first, sample(scenario));
                }
                String turned = has == KEYS ? "lock" : "new";
                Keys.choose(scenario, turned);
                Keys.back();
                assertTrue("BACK left it open", Reach.waitFor(scenario, a -> !Keys.choicesOpen(a), 5_000));
                assertTrue("the highlight isn't back on the setting", Reach.read(scenario, a -> row.isFocused()));
                int left = Integer.parseInt(places[p][2]) + (usual.get(p).contains(turned) ? -1 : 1);
                assertTrue(Keys.settingValue(scenario, row), Keys.settingValue(scenario, row).startsWith(left + of));
            }
            // Another list of choices is one again, not switches.
            View other = Keys.toSetting(scenario, "Recently played");
            Keys.ok();
            assertTrue(Reach.waitFor(scenario, Keys::choicesOpen, 5_000));
            assertFalse("a choice shows as a switch", Reach.read(scenario, a -> wordNow(a).equals("On") || wordNow(a).equals("Off")));
            Keys.back();
            assertTrue(Reach.waitFor(scenario, a -> other.isFocused(), 5_000));
        }
    }

    /**
     * Owner (2026-12-30): "allow you to change their order": Hold OK picks one up, ▲ ▼ take it along and the example follows, OK
     * leaves it there, BACK puts it back and leaves the pop-up open; the keys say so, and OK is a switch again after it.
     */
    @Test
    public void holdOkMovesADetail() {
        String chosen = "-flag,-country,-language,category,-streams,quality,group,-new,lock";
        prefs.edit().putString("set_rowBadge", chosen).commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.toSetting(scenario, "Channel badge");
            Keys.ok();
            Keys.goTo(scenario, "quality");
            String keys = keysSaid(scenario), before = sample(scenario);
            assertTrue(keys, keys.contains("Hold OK") && keys.contains("Move up or down"));
            pickUp(scenario);
            String moving = keysSaid(scenario);
            assertTrue(moving, moving.contains("Move detail") && moving.contains("Place here") && moving.contains("Cancel move"));
            for (int i = 0; i < 6; i++) Reach.press(android.view.KeyEvent.KEYCODE_DPAD_UP); // one more than there are places over it
            assertEquals("quality,flag,country,language,category,streams,group,new,lock", String.join(",", keys(scenario)));
            assertEquals("the highlight stayed behind", 0, (int) Reach.read(scenario, a -> ((ListView) Reach.field(a, "listPickerList")).getSelectedItemPosition()));
            assertTrue("the example doesn't follow: " + sample(scenario), sample(scenario).contains("1080p / 720p  │  News"));
            assertEquals("kept before it has its place", chosen, prefs.getString("set_rowBadge", null));
            Keys.back();
            assertTrue("BACK closed the pop-up", Reach.read(scenario, Keys::choicesOpen));
            assertEquals("not back", java.util.Arrays.asList(KEYS), keys(scenario));
            assertEquals(before, sample(scenario));
            assertEquals("the highlight isn't on it", "quality", at(scenario));
            assertEquals(keys, keysSaid(scenario));

            pickUp(scenario);
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_UP);
            Reach.press(android.view.KeyEvent.KEYCODE_DPAD_UP);
            Keys.ok();
            assertEquals("-flag,-country,-language,quality,category,-streams,group,-new,lock", prefs.getString("set_rowBadge", null));
            assertEquals("OK turned it off", "On", word(scenario));
            assertEquals("quality", at(scenario));
            Keys.ok();
            assertTrue("OK is no switch after a move", Reach.waitFor(scenario, a -> wordNow(a).equals("Off")));
            Keys.ok();
            // The website moves them too, and the open pop-up follows.
            scenario.onActivity(a -> assertTrue(website(a).set("rowBadge.lock", "up")));
            assertEquals("flag,country,language,quality,category,streams,group,lock,new", String.join(",", keys(scenario)));
            // Another list has neither: Hold OK does nothing in it.
            Keys.back();
            Keys.toSetting(scenario, "Recently played");
            Keys.ok();
            assertTrue(Reach.waitFor(scenario, Keys::choicesOpen, 5_000));
            assertFalse(keysSaid(scenario), keysSaid(scenario).contains("Hold OK"));
        }
    }

    /** The rows on screen follow, as chosen on the TV or the website, one detail in both places too; without the country a row has no empty line under its name. */
    @Test
    public void theRowsOnScreenTellWhatIsChosen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no row with a country and a quality", Reach.waitFor(scenario, a -> rowWithAll(a) != null, 30_000));
            scenario.onActivity(a -> {
                View row = rowWithAll(a);
                Channel.Row tells = channel(a, row).row();
                assertEquals("the flag and the country", tells.place, part(row, "meta").getText().toString());
                assertFalse("the flag in both places", part(row, "badge").getText().toString().contains(tells.flag()));
                // Owner (2026-12-30): "don't limit it so only one piece of info can exist in either under the title or as a badge".
                assertTrue("the website's setting", website(a).set("rowBadge.flag", "on"));
                assertTrue(part(row, "badge").getText().toString().contains(tells.flag()));
                assertEquals("it left the other place", tells.place, part(row, "meta").getText().toString());
                assertTrue(website(a).set("rowDetails.flag", "off"));
                assertEquals("the country alone", tells.country(), part(row, "meta").getText().toString());
                assertTrue(website(a).set("rowDetails.country", "off"));
                assertEquals("an empty line", View.GONE, part(row, "meta").getVisibility());
                assertFalse("a place there isn't", website(a).set("rowBadge.flag", "title"));
                for (String key : KEYS) website(a).set("rowBadge." + key, "off");
                assertEquals("an empty badge", View.GONE, part(row, "badge").getVisibility());
                website(a).set("rowBadge.quality", "on");
                assertEquals(tells.badge("", "", "", Channel.Row.QUALITY), part(row, "badge").getText().toString());
                website(a).set("rowDetails.quality", "on");
                website(a).set("rowDetails.country", "on");
                assertEquals(tells.line(Channel.Row.PLACE | Channel.Row.QUALITY), part(row, "meta").getText().toString());
                for (int i = 0; i < 4; i++) assertTrue(website(a).set("rowDetails.quality", "up"));
                assertEquals("not in its order", tells.line(new int[]{Channel.Row.QUALITY, Channel.Row.PLACE}), part(row, "meta").getText().toString());
            });
        }
    }

    /**
     * Owner (2026-12-30): "can it be separated": a station's row goes by the stations' own two settings, its genre alone in the
     * badge at first, and a channel's by its own: neither changes the other's.
     */
    @Test
    public void stationsHaveSettingsOfTheirOwn() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no station with a country, a genre and a quality", Reach.waitFor(scenario, a -> (boolean) Reach.field(a, "radioMode")
                    && rowWithAll(a) != null && channel(a, rowWithAll(a)).radio, 60_000));
            scenario.onActivity(a -> {
                View row = rowWithAll(a);
                Channel.Row tells = channel(a, row).row();
                String genre = part(row, "badge").getText().toString(), under = part(row, "meta").getText().toString();
                assertFalse("no genre", genre.isEmpty());
                assertTrue(genre + " isn't the start of " + tells.kind, tells.kind.startsWith(genre.replace("…", "").trim()));
                assertEquals("the flag and the country", tells.place, under);
                for (String key : KEYS) {
                    website(a).set("rowBadge." + key, "off");
                    website(a).set("rowDetails." + key, "off");
                }
                assertEquals("the channels' setting changed a station's badge", genre, part(row, "badge").getText().toString());
                assertEquals("the channels' setting changed a station's line", under, part(row, "meta").getText().toString());
                assertTrue(website(a).set("stationBadge.category", "off"));
                assertEquals("an empty badge", View.GONE, part(row, "badge").getVisibility());
                assertTrue(website(a).set("stationBadge.quality", "on"));
                assertEquals(tells.badge("", "", "", Channel.Row.QUALITY), part(row, "badge").getText().toString());
                assertTrue(website(a).set("stationDetails.flag", "off"));
                assertEquals("the country alone", tells.country(), part(row, "meta").getText().toString());
                assertFalse("a region lock, which no station has", website(a).set("stationBadge.lock", "on"));
            });
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
            assertTrue("TV never came back", Reach.waitFor(scenario, a -> !(boolean) Reach.field(a, "radioMode") && Reach.channelList(a).getChildCount() > 3
                    && Reach.shown(a).size() > 100 && !Reach.shown(a).get(0).radio, 60_000));
            scenario.onActivity(a -> {
                View row = Reach.channelList(a).getChildAt(Reach.channelList(a).getChildCount() - 2);
                assertEquals("the stations' setting changed a channel's badge", View.GONE, part(row, "badge").getVisibility());
                assertEquals("the stations' setting changed a channel's line", View.GONE, part(row, "meta").getVisibility());
            });
        }
    }

    /** Owner: "add settings to change what appears in the guide rows too": the rows follow, and a name alone stands in the middle. */
    @Test
    public void theGuidesRowsTellWhatIsChosen() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("not as usual", Reach.waitFor(scenario, a -> guideSays(a, Channel.Row.usual(Channel.Row.USUAL_IN_GUIDE)), 10_000));
            scenario.onActivity(a -> {
                assertTrue(website(a).set("guideDetails.country", "off"));
                assertTrue(website(a).set("guideDetails.category", "up")); // over the languages, which are off
                assertTrue(website(a).set("guideDetails.category", "up"));
                assertTrue(website(a).set("guideDetails.category", "up"));
            });
            int[] moved = {Channel.Row.KIND, Channel.Row.FLAG, Channel.Row.STREAMS, Channel.Row.LOCK};
            assertTrue("not as chosen", Reach.waitFor(scenario, a -> guideSays(a, moved), 10_000));
            scenario.onActivity(a -> {
                for (String key : KEYS) website(a).set("guideDetails." + key, "off");
            });
            assertTrue("an empty line", Reach.waitFor(scenario, a -> guideSays(a, new int[0]), 10_000));
        }
    }

    /** Whether every row of the Guide on screen has this under its name, and no empty line. */
    private static boolean guideSays(MainActivity a, int[] tells) {
        ListView list = (ListView) Reach.field(a, "guideList");
        for (int i = 0; i < list.getChildCount(); i++) {
            TextView line = part(list.getChildAt(i), "meta");
            String want = Reach.guideChannels(a).get(list.getFirstVisiblePosition() + i).guideLine(tells);
            if (!want.contentEquals(line.getText()) || line.getVisibility() != (want.isEmpty() ? View.GONE : View.VISIBLE)) return false;
        }
        return list.getChildCount() > 0 && !list.isLayoutRequested();
    }

    /** Settings' rows about what a row tells, from top to bottom; the website's are made from the same list. */
    private static List<String> rowsInOrder(MainActivity a) {
        List<String> rows = new java.util.ArrayList<>();
        for (Object r : (List<?>) Reach.field(a, "settingsFocusRows")) {
            String title = Reach.texts((View) r).get(0);
            if (title.endsWith(" details") || title.endsWith(" badge")) rows.add(title);
        }
        return rows;
    }

    private static SettingsModel website(MainActivity a) {
        return (SettingsModel) Reach.field(a, "settingsModel");
    }

    private static TextView part(View row, String name) {
        return (TextView) Reach.field(row.getTag(), name);
    }

    private static Channel channel(MainActivity a, View row) {
        ListView list = (ListView) Reach.field(a, "channelList");
        return (Channel) ((List<?>) Reach.field(a, "shown")).get(list.getPositionForView(row) - ((List<?>) Reach.field(a, "shownCountries")).size());
    }

    private static View rowWithAll(MainActivity a) {
        ListView list = (ListView) Reach.field(a, "channelList");
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row.getTag() == null || !row.getTag().getClass().getSimpleName().equals("ChannelHolder")) continue;
            Channel.Row tells = channel(a, row).row();
            if (!tells.place.isEmpty() && !tells.kind.isEmpty() && !tells.badge("", "", "", Channel.Row.QUALITY).isEmpty()) return row;
        }
        return null;
    }

    /** All rows of the pop-up are whole, none below its edge, and the pop-up is clear of the screen's edges. */
    private static void allInSight(ActivityScenario<MainActivity> scenario) {
        assertTrue("some rows are out of sight", Reach.waitFor(scenario, a -> {
            ListView list = (ListView) Reach.field(a, "listPickerList");
            View panel = (View) Reach.field(a, "listPickerPanel");
            int n = list.getChildCount();
            return n > 0 && !list.isLayoutRequested() && n == list.getAdapter().getCount() && list.getChildAt(n - 1).getBottom() <= list.getHeight()
                    && panel.getTop() > 0 && panel.getBottom() < ((View) panel.getParent()).getHeight();
        }, 5_000));
    }

    /** The example over the switches: a row's line, or its badge. */
    private static String sample(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            TextView badge = (TextView) Reach.field(a, "sampleBadge"), line = (TextView) Reach.field(a, "sampleLine");
            assertFalse("both of them", badge.isShown() && line.isShown());
            return (badge.isShown() ? badge : line).getText().toString();
        });
    }

    private static List<String> keys(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> {
            List<String> keys = new java.util.ArrayList<>();
            for (String[] item : Reach.choices(a)) keys.add(item[0]);
            return keys;
        });
    }

    private static String at(ActivityScenario<MainActivity> scenario) {
        return keys(scenario).get(Reach.read(scenario, a -> ((ListView) Reach.field(a, "listPickerList")).getSelectedItemPosition()));
    }

    private static String keysSaid(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, a -> ((TextView) Reach.field(a, "listPickerHint")).getText().toString().replace('\u00a0', ' '));
    }

    /** Found 2026-12-30: the second of two quick presses of OK picked the switch up as if held, and the setting stayed as it was. */
    @Test
    public void twoQuickPressesOfOkAreTwoPresses() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Keys.toSetting(scenario, "Channel badge");
            Keys.ok();
            Keys.goTo(scenario, "language");
            for (int i = 0; i < 3; i++) {
                int[] turned = {0};
                android.content.SharedPreferences.OnSharedPreferenceChangeListener each = (p, key) -> { if ("set_rowBadge".equals(key)) turned[0]++; };
                prefs.registerOnSharedPreferenceChangeListener(each);
                Keys.okTwiceQuickly();
                prefs.unregisterOnSharedPreferenceChangeListener(each);
                assertEquals("both presses turn it", 2, turned[0]);
                assertEquals("picked up", -1, (int) Reach.read(scenario, a -> (int) Reach.field(a, "movingDetail")));
                assertEquals("on, then off again", "Off", word(scenario));
                assertTrue("not turned at all", prefs.getString("set_rowBadge", "").contains("-language"));
                android.os.SystemClock.sleep(700); // on its own, without the next two
            }
        }
    }

    private static void pickUp(ActivityScenario<MainActivity> scenario) {
        Keys.holdOkUntil(scenario, "the detail was never picked up", a -> (int) Reach.field(a, "movingDetail") >= 0);
        assertTrue("letting go of OK ended it", Reach.read(scenario, a -> (int) Reach.field(a, "movingDetail") >= 0));
    }

    /**
     * Owner (2026-12-30): "render what the badge would actually look like", "have some sort of separation", "prefix the examples
     * … to indicate they're examples": "Example", a thin line, then a row's own badge with its outline; empty it has no outline
     * and the rows under it stay; and it is gone from every other list of choices.
     */
    @Test
    public void theExampleOverTheSwitchesLooksAsInARow() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            assertTrue("no row with a badge", Reach.waitFor(scenario, a -> rowWithAll(a) != null, 30_000));
            float[] real = Reach.read(scenario, a -> {
                TextView b = part(rowWithAll(a), "badge");
                return new float[]{b.getTextSize(), b.getPaddingLeft(), b.getPaddingTop(), b.getHeight()};
            });
            Keys.toSetting(scenario, "Channel badge");
            Keys.ok();
            allInSight(scenario);
            int top = Reach.read(scenario, a -> {
                TextView b = (TextView) Reach.field(a, "sampleBadge");
                org.junit.Assert.assertArrayEquals(real, new float[]{b.getTextSize(), b.getPaddingLeft(), b.getPaddingTop(), b.getHeight()}, 1f);
                assertTrue("no outline", b.getBackground() != null && b.isShown());
                ViewGroup row = (ViewGroup) b.getParent();
                View says = row.getChildAt(0), line = row.getChildAt(1);
                assertEquals("Example", ((TextView) says).getText().toString());
                assertTrue("not before it", says.getRight() < line.getLeft() && line.getRight() < b.getLeft() && line.getWidth() > 0 && line.getHeight() > 0);
                return Reach.place((View) Reach.field(a, "listPickerList")).top;
            });
            scenario.onActivity(a -> {
                for (String key : KEYS) website(a).set("rowBadge." + key, "off");
            });
            assertTrue(Reach.waitFor(scenario, a -> !((View) Reach.field(a, "sampleBadge")).isLayoutRequested()));
            scenario.onActivity(a -> {
                assertEquals("an empty outline", null, ((View) Reach.field(a, "sampleBadge")).getBackground());
                assertEquals("the switches moved", top, Reach.place((View) Reach.field(a, "listPickerList")).top);
                assertTrue(website(a).set("rowBadge.quality", "on"));
                assertTrue("no outline again", ((View) Reach.field(a, "sampleBadge")).getBackground() != null);
            });
            for (String lines : new String[]{"Channel details", "Station details", "Guide details"}) {
                Keys.back();
                Keys.toSetting(scenario, lines);
                Keys.ok();
                allInSight(scenario);
                scenario.onActivity(a -> {
                    assertTrue("no line", ((View) Reach.field(a, "sampleLine")).isShown());
                    assertFalse("a line has no badge", ((View) Reach.field(a, "sampleBadge")).isShown());
                });
            }
            Keys.back();
            Keys.toSetting(scenario, "Recently played");
            Keys.ok();
            assertTrue(Reach.waitFor(scenario, Keys::choicesOpen, 5_000));
            assertFalse("it stayed for another list", Reach.read(scenario, a -> ((View) Reach.field(a, "sample")).isShown()));
        }
    }

    private static String word(ActivityScenario<MainActivity> scenario) {
        return Reach.read(scenario, ChannelDetailsDeviceTest::wordNow);
    }

    /** What the highlighted row of the pop-up has at its end. */
    private static String wordNow(MainActivity a) {
        ViewGroup row = (ViewGroup) ((ListView) Reach.field(a, "listPickerList")).getSelectedView();
        return row == null ? "" : ((TextView) row.getChildAt(1)).getText().toString();
    }

    /**
     * Owner (2026-12-30): "show the stream number on just those rows": two streams of one channel in a group looked the same with
     * the usual details. Not the rows beside them, not a channel's only stream in a group, and never in both places.
     */
    @Test
    public void twoStreamsOfAChannelInAGroupAreToldApart() {
        String both = "Stream number test", one = "Stream number test, one";
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups"), open = Reach.keep(Reach.prefs("worldtv_state"), "group");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Channel ch = Reach.read(scenario, a -> Reach.channels(a, c -> c.streams(-1).size() >= 3 && !c.row().place.isEmpty(), 1).get(0));
            Channel other = Reach.read(scenario, a -> Reach.channels(a, c -> c.streams(-1).size() >= 3 && !c.row().place.isEmpty() && !c.key().equals(ch.key()), 1).get(0));
            int first = ch.streams(-1).get(0), third = ch.streams(-1).get(2);
            scenario.onActivity(a -> {
                ChannelGroups all = (ChannelGroups) Reach.field(a, "channelGroups");
                all.add(both, false);
                all.add(one, false);
                all.toggle(both, ch, third);
                all.toggle(both, other, other.streams(-1).get(0));
                all.toggle(both, ch, first);
                all.toggle(one, ch, third);
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
                Reach.call(a, "chooseGroup", both, false);
            });
            String place = ch.row().place, alone = other.row().place;
            linesAre(scenario, starts(place, ch, third), alone, starts(place, ch, first));
            // Chosen for the badge, the number is there on every row that is one of several streams, and not under the name as well.
            scenario.onActivity(a -> assertTrue(website(a).set("rowBadge.streams", "on")));
            linesAre(scenario, place, alone, place);
            scenario.onActivity(a -> {
                View row = ((ListView) Reach.field(a, "channelList")).getChildAt(0);
                assertTrue("not in the badge", part(row, "badge").getText().toString().contains(ch.streamPlace(third)));
                assertTrue(website(a).set("rowBadge.streams", "off"));
            });
            linesAre(scenario, starts(place, ch, third), alone, starts(place, ch, first));
            scenario.onActivity(a -> Reach.call(a, "chooseGroup", one, false));
            linesAre(scenario, place);
            // Add stream leaves out the one that plays: the other still says which it is (found by the review of 2026-12-30).
            Reach.playFullScreen(scenario, java.util.Collections.singletonList(ch.withStream(ch.sources.get(third).url)));
            scenario.onActivity(a -> {
                Object pane = Reach.call(a, "active");
                Reach.set(pane, "sourceIndex", ((Channel) Reach.field(pane, "channel")).sources.indexOf(ch.sources.get(third)));
                Reach.call(a, "showSplitPicker", true);
                Reach.call(a, "selectSplitPickerTab", 1); // Groups
                Reach.call(a, "chooseGroup", both, true);
            });
            linesIn(scenario, "splitPickerList", alone, starts(place, ch, first));
            scenario.onActivity(a -> Reach.call(a, "hideSplitPicker"));
            Reach.exitFullScreen(scenario);
        } finally {
            groups.run();
            open.run();
        }
    }

    /** What a row says that tells which stream it is; what the stream is called may come after it ("…"). */
    private static String starts(String place, Channel ch, int stream) {
        return place + "  ·  " + ch.streamNumber(stream) + "…";
    }

    /** What is under the names in the list, row by row; one that ends in "…" may go on. */
    private static void linesAre(ActivityScenario<MainActivity> scenario, String... want) {
        linesIn(scenario, "channelList", want);
    }

    private static void linesIn(ActivityScenario<MainActivity> scenario, String of, String... want) {
        String[] had = {""};
        boolean ok = Reach.waitFor(scenario, a -> {
            ListView list = (ListView) Reach.field(a, of);
            StringBuilder now = new StringBuilder();
            boolean same = list.getChildCount() == want.length && !list.isLayoutRequested();
            for (int i = 0; i < list.getChildCount(); i++) {
                if (list.getChildAt(i).getTag() == null || !list.getChildAt(i).getTag().getClass().getSimpleName().equals("ChannelHolder")) return false;
                String line = part(list.getChildAt(i), "meta").getText().toString();
                now.append(line).append(" | ");
                if (i < want.length) same &= want[i].endsWith("…") ? line.startsWith(want[i].substring(0, want[i].length() - 1)) : line.equals(want[i]);
            }
            had[0] = now.toString();
            return same;
        }, 10_000);
        assertTrue(java.util.Arrays.toString(want) + ", not " + had[0], ok);
    }

    /** A channel put in a group changes its Guide row's line alone, with no other row or program drawn anew (review of 2026-12-30). */
    @Test
    public void aGroupChangesOneLineOfTheGuide() {
        String group = "Guide details test";
        Runnable groups = Reach.keep(Reach.prefs("worldtv"), "groups");
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.openGuide(scenario);
            assertTrue("the Guide never listed channels", Reach.waitFor(scenario, a -> ((ListView) Reach.field(a, "guideList")).getChildCount() > 2
                    && !(boolean) Reach.field(a, "checkingGuides"), 90_000));
            int[] bound = {0};
            scenario.onActivity(a -> {
                Object details = Reach.field(a, "guideRowDetails");
                if (!(boolean) Reach.call(details, "tell", Channel.Row.GROUP)) assertTrue(website(a).set("guideDetails.group", "on"));
                ((android.widget.BaseAdapter) Reach.field(a, "guideAdapter")).registerDataSetObserver(new android.database.DataSetObserver() {
                    @Override public void onChanged() {
                        bound[0]++;
                    }
                });
                String before = secondLine(a);
                Channel c = Reach.guideChannels(a).get(((ListView) Reach.field(a, "guideList")).getFirstVisiblePosition() + 1);
                ChannelGroups all = (ChannelGroups) Reach.field(a, "channelGroups");
                all.add(group, false);
                all.toggle(group, c, c.groupStream());
                Reach.call(a, "groupsChanged", c.key());
                org.junit.Assert.assertNotEquals("its row doesn't tell of the group", before, secondLine(a));
                assertEquals("every row was made anew", 0, bound[0]);
            });
        } finally {
            groups.run();
        }
    }

    /** What the second row of the Guide in sight tells of its channel. */
    private static String secondLine(MainActivity a) {
        return part(((ListView) Reach.field(a, "guideList")).getChildAt(1), "meta").getText().toString();
    }

    /** A row that takes its stream when it is played counts at once among the group's others of that channel ("Stream 2 of 5"). */
    @Test
    public void aRowThatTakesItsStreamCountsWithTheOthersOfItsChannel() {
        String name = "Two of one channel";
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            try {
                scenario.onActivity(a -> {
                    ChannelGroups groups = (ChannelGroups) Reach.field(a, "channelGroups");
                    Channel c = Reach.channels(a, one -> one.sources.size() > 2, 1).get(0);
                    groups.add(name, false);
                    groups.toggle(name, c, 2);
                    groups.toggle(name, c, -1); // as one added while the channel had one stream only
                    for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.GROUPS) Reach.call(a, "openGroup", g);
                    Reach.call(a, "chooseGroup", name, false);
                });
                assertTrue("the group's two rows never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() == 2));
                scenario.onActivity(a -> {
                    Object rows = Reach.call(a, "rowsOf", false);
                    Object before = Reach.call(rows, "severalStreams");
                    int without = Reach.shown(a).get(0).groupStream() < 0 ? 0 : 1;
                    assertTrue("both have a stream", Reach.shown(a).get(without).groupStream() < 0);
                    Reach.call(a, "tieToGroup", Reach.shown(a), without, false);
                    Object now = Channel.severalStreams(((ChannelGroups) Reach.field(a, "channelGroups")).list(name, false));
                    assertNotEquals("nothing changed", before, now);
                    assertEquals(now, Reach.call(rows, "severalStreams"));
                });
            } finally {
                scenario.onActivity(a -> ((ChannelGroups) Reach.field(a, "channelGroups")).delete(name, false));
            }
        }
    }
}
