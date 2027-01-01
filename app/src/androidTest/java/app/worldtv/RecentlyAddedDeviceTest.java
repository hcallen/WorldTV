package app.worldtv;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * The Recently added pill (owner, 2026-12-20) in Search & browse, the pop-up, the Guide and on the globe. The channels
 * and stations are real; for TV, every tenth channel of the list is noted as what the last update added.
 */
@RunWith(AndroidJUnit4.class)
public class RecentlyAddedDeviceTest {
    private static final String NOTE = "Only streams added in the last 7 days"; // as at first
    private final List<Runnable> putBack = new ArrayList<>();

    /**
     * How long Radio's new stations may take when none are kept yet, as in a test: all are downloaded before the first is listed. Some 160 come
     * on a day, but the directory took in nearly 30,000 on 2026-12-30 and 31, which took a minute on the emulator and over two on the TiVo.
     */
    private static final int NEW_STATIONS_MS = 300_000;
    private final File noted = new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getFilesDir(), "added.bin"),
            kept = new File(noted.getPath() + ".kept");

    @Before
    public void keep() {
        PrimeClock.reset();
        putBack.add(Reach.keepPlays());
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_broadcastLang", "set_hideFailed", "set_hideGeo", "set_refreshHours", "set_primeTime", "set_newDays", "set_rowBadge", "set_stationBadge"));
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "last", "primeOnly", "addedOnly", "browseCountry", "browseCategory",
                "guideCountry", "guideCategory", "radioCountry", "radioGenre"));
        Reach.startOnTheMenu();
        Reach.prefs("worldtv").edit().putString("set_broadcastLang", "any").remove("set_hideFailed").remove("set_hideGeo").remove("set_refreshHours").remove("set_primeTime").remove("set_newDays").commit();
        Reach.prefs("worldtv_state").edit().remove("last").remove("primeOnly").remove("addedOnly").putString("browseCountry", "")
                .putString("browseCategory", "-").remove("guideCountry").remove("guideCategory").putString("radioCountry", "").remove("radioGenre").commit();
        if (noted.exists()) assertTrue(noted.renameTo(kept));
    }

    @After
    public void restore() {
        noted.delete();
        if (kept.exists()) assertTrue(kept.renameTo(noted));
        for (Runnable r : putBack) r.run();
    }

    private static ActivityScenario<MainActivity> launch() {
        ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class);
        Reach.tv(scenario);
        Reach.focusTopChannel(scenario);
        assertTrue("the list never came", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100));
        return scenario;
    }

    /**
     * Notes every tenth channel as added by an update a day ago, as an update does: its stream, or its last of
     * several; tells how many channels that is.
     */
    private int noteSome() throws IOException {
        return noteSome(1);
    }

    /** As noteSome(), the update daysAgo; the channels in between (the fifth of each ten) by one 20 days ago. */
    private int noteSome(int daysAgo) throws IOException {
        Set<String> ids = new HashSet<>(), streams = new HashSet<>();
        NewMarks marks = new NewMarks();
        long now = System.currentTimeMillis();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            List<Channel> all = Reach.read(scenario, a -> ((TvRepository) Reach.field(a, "tv")).data().all);
            for (int i = 0; i < all.size(); i += 10) {
                Channel c = all.get(i);
                ids.add(c.id);
                Channel.Source s = c.sources.get(c.sources.size() - 1);
                if (c.sources.size() > 1) streams.add(s.url);
                marks.add(TvRepository.markKey(c, s), now - daysAgo * Util.DAY_MS);
                if (i + 5 >= all.size()) continue;
                Channel older = all.get(i + 5);
                olderIds.add(older.id);
                marks.add(TvRepository.markKey(older, older.sources.get(0)), now - 20 * Util.DAY_MS);
            }
        }
        newStreams = streams;
        DataFile.write(noted, TvRepository.ADDED_FORMAT, "", marks::write);
        return ids.size();
    }

    /** The channels {@link #noteSome} noted as added 20 days ago. */
    private final Set<String> olderIds = new HashSet<>();

    /**
     * Mark as new for (Settings, owner, 2026-12-20): 7 days at first, so what an update added 20 days ago isn't new;
     * chosen longer, it is, at once, and Recently added's note says how long.
     */
    @Test
    public void whatIsNewGoesByTheDaysChosenInSettings() throws IOException {
        int recent = noteSome(5);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            Set<String> added = Reach.read(scenario, a -> ((TvRepository) Reach.field(a, "tv")).data().addedIds);
            assertEquals("5 days ago, not 20", recent, added.size());
            for (String id : olderIds) assertFalse(id, added.contains(id));
            assertEquals(NOTE, Reach.read(scenario, a -> (String) Reach.call(a, "addedNote")));

            scenario.onActivity(a -> {
                Reach.prefs("worldtv").edit().putString("set_newDays", "30").commit();
                Reach.call(a, "newForChanged");
            });
            assertTrue("20 days ago, for 30 days", Reach.waitFor(scenario, a ->
                    ((TvRepository) Reach.field(a, "tv")).data().addedIds.containsAll(olderIds), 10_000));
            assertEquals(recent + olderIds.size(), (int) Reach.read(scenario, a -> ((TvRepository) Reach.field(a, "tv")).data().addedIds.size()));
            assertEquals("Only streams added in the last 30 days", Reach.read(scenario, a -> (String) Reach.call(a, "addedNote")));
            // The list with Recently added on shows them too.
            scenario.onActivity(a -> {
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "filtersChanged");
            });
            assertTrue("the older ones in the list", Reach.waitFor(scenario, a -> {
                for (Channel c : Reach.shown(a)) if (olderIds.contains(c.id)) return true;
                return false;
            }, 10_000));
        }
    }

    /**
     * A longer Mark as new for, chosen while the Change channel pop-up is open with Recently added on: the pop-up lists
     * those now new too, without the highlight in its list (Codex, 2026-12-20: only the page under it was).
     */
    @Test
    public void moreDaysListThePopUpAgain() throws IOException {
        noteSome(5);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "filtersChanged");
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
            });
            assertTrue("the pop-up never listed what is new", Reach.waitFor(scenario, a -> !picks(a).isEmpty() && !anyOlder(picks(a))));
            scenario.onActivity(a -> {
                Reach.chip(a, "splitPickerFilterRow", "added").requestFocus(); // not in its list
                Reach.prefs("worldtv").edit().putString("set_newDays", "30").commit();
                Reach.call(a, "newForChanged");
            });
            assertTrue("the pop-up doesn't list those new for 30 days", Reach.waitFor(scenario, a -> anyOlder(picks(a)), 10_000));
            scenario.onActivity(a -> {
                assertTrue("the highlight stayed", Reach.chip(a, "splitPickerFilterRow", "added").isFocused());
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
        }
    }

    /**
     * With Recently added on, the last new channel running out (the clock moved on) lists every channel again, and the
     * pill, with nothing new left, is gone (Opus review, 2026-12-20: the list used to stay as it was).
     */
    @Test
    public void whenTheLastNewChannelRunsOutAllAreListedAgain() throws IOException {
        noteSome();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "filtersChanged");
            });
            assertTrue("only the new ones", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && allAdded(Reach.shown(a))));
            scenario.onActivity(a -> Reach.chip(a, "browseCountryRow", "country").requestFocus()); // not in the list
            java.util.function.LongSupplier was = TvRepository.clock;
            long later = System.currentTimeMillis() + 60 * Util.DAY_MS;
            TvRepository tv = Reach.read(scenario, a -> (TvRepository) Reach.field(a, "tv"));
            TvRepository.clock = () -> later;
            try {
                assertTrue("nothing ran out", tv.markAgain());
                scenario.onActivity(a -> Reach.call(a, "newMarksMoved", true, false));
                assertTrue("not every channel listed again", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100
                        && !Reach.chipTags((ViewGroup) Reach.field(a, "browseCountryRow")).contains("added"), 10_000));
            } finally {
                TvRepository.clock = was;
                tv.markAgain();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Channel> picks(MainActivity a) {
        return (List<Channel>) Reach.field(a, "splitPickerChannels");
    }

    private boolean anyOlder(List<Channel> list) {
        for (Channel c : list) if (olderIds.contains(c.id)) return true;
        return false;
    }

    /** The streams {@link #noteSome} noted. */
    private Set<String> newStreams;


    private static void press(MainActivity a, String row, String tag) {
        Reach.chip(a, row, tag).requestFocus();
        Reach.chip(a, row, tag).performClick();
    }

    private static boolean fail(String why) {
        throw new AssertionError(why);
    }

    private static boolean allAdded(List<Channel> channels) {
        for (Channel c : channels) if (!c.added) return false;
        return !channels.isEmpty();
    }

    private static String text(MainActivity a, String field) {
        return ((TextView) Reach.field(a, field)).getText().toString().replace('\u00A0', ' ');
    }

    @Test
    public void thereIsNoPillForTvUntilAnUpdateHasAddedSomething() {
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit(); // as left on in Radio
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertNull(Reach.chip(a, "browseCountryRow", "added"));
                assertFalse("filtered by a pill that isn't there", allAdded(Reach.shown(a)));
            });
        }
    }

    @Test
    public void thePillAfterPrimeTimeLeavesOnlyWhatWasAdded() throws IOException {
        int added = noteSome();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertEquals(Arrays.asList("country", "category", "lang", "quality", "added", "prime"), Reach.chipTags((ViewGroup) Reach.field(a, "browseCountryRow")).subList(0, 6));
                assertFalse(Reach.chip(a, "browseCountryRow", "added").isSelected());
                press(a, "browseCountryRow", "added");
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                assertTrue(allAdded(Reach.shown(a)));
                assertEquals("every one of them", added, Reach.shown(a).size());
                assertTrue("lit", Reach.chip(a, "browseCountryRow", "added").isSelected());
                assertTrue("the highlight stays on it", Reach.chip(a, "browseCountryRow", "added").isFocused());
                assertFalse("no note in the hints (owner, 2026-12-29): " + Reach.words(a, "hintsView"), Reach.words(a, "hintsView").contains(NOTE));
                Reach.chip(a, "browseCountryRow", "prime").requestFocus();
                assertFalse("only with the highlight on it", Reach.words(a, "hintsView").contains(NOTE));
            });
            // The pop-up starts with it, and turning it off there turns it off here.
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
                @SuppressWarnings("unchecked")
                List<Channel> picks = (List<Channel>) Reach.field(a, "splitPickerChannels");
                assertTrue(allAdded(picks));
                assertEquals(Arrays.asList("country", "category", "lang", "quality", "added", "prime"), Reach.chipTags((ViewGroup) Reach.field(a, "splitPickerFilterRow")).subList(0, 6));
                Reach.chip(a, "splitPickerFilterRow", "added").requestFocus();
                assertFalse("no note in the pop-up (owner, 2026-12-29): " + text(a, "splitPickerKeys"), text(a, "splitPickerKeys").contains(NOTE));
                press(a, "splitPickerFilterRow", "added");
                assertFalse(allAdded(picks));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
            assertTrue("Search & browse kept the filter", Reach.waitFor(scenario, a -> !allAdded(Reach.shown(a))));
            // ✕ takes it off with the others.
            scenario.onActivity(a -> {
                press(a, "browseCountryRow", "added");
                assertTrue(allAdded(Reach.shown(a)));
                press(a, "browseCountryRow", "clear");
                assertFalse(allAdded(Reach.shown(a)));
                assertFalse(Reach.chip(a, "browseCountryRow", "added").isSelected());
            });
        }
    }

    /** Whether a list is from A to Z. */
    private static boolean fromAToZ(List<Channel> list) {
        for (int i = 1; i < list.size(); i++) if (I18n.compareNames(list.get(i - 1), list.get(i)) > 0) return false;
        return true;
    }

    /** Whether each day's channels are together, the newest day first, and A to Z within it; there has to be more than one day. */
    private static boolean newestFirst(MainActivity a, List<Channel> list) {
        TvRepository.Data d = ((TvRepository) Reach.field(a, "tv")).data();
        RadioRepository radio = (RadioRepository) Reach.field(a, "radio");
        Set<Long> days = new HashSet<>();
        long before = Long.MAX_VALUE;
        for (int i = 0; i < list.size(); i++) {
            Channel c = list.get(i);
            long day = NewMarks.day(c.radio ? radio.addedAt(c.id) : d.addedAt(c));
            if (day > before || day == before && I18n.compareNames(list.get(i - 1), c) > 0) return false;
            days.add(before = day);
        }
        return days.size() > 1;
    }

    /**
     * With Recently added on, Search & browse and the pop-up list the newest first (owner, 2026-12-31), and a held key goes
     * row by row; with it off again both are A to Z and jump by letter. The Guide keeps its order.
     */
    @Test
    public void theNewestAreListedFirstInBothLists() throws IOException {
        noteSome(1);
        Reach.prefs("worldtv").edit().putString("set_newDays", "30").commit(); // those of 20 days ago too
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                assertTrue(fromAToZ(Reach.shown(a)));
                assertTrue((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "channelList")));
                press(a, "browseCountryRow", "added");
                assertTrue("the list", newestFirst(a, Reach.shown(a)));
                assertFalse("no jump by letter", (boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "channelList")));
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
                assertTrue("the pop-up", newestFirst(a, picks(a)));
                assertFalse("nor there", (boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "splitPickerList")));
                press(a, "splitPickerFilterRow", "added");
                assertTrue("the pop-up without it", fromAToZ(picks(a)));
                assertTrue((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "splitPickerList")));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
            assertTrue("the list without it", Reach.waitFor(scenario, a -> !allAdded(Reach.shown(a)) && fromAToZ(Reach.shown(a))));
            scenario.onActivity(a -> assertTrue((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "channelList"))));
            scenario.onActivity(a -> Reach.call(a, "setAddedOnly", true));
            Reach.openGuide(scenario);
            assertTrue("the Guide stays A to Z", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 5 && allAdded(Reach.guideChannels(a))
                    && fromAToZ(Reach.guideChannels(a)), 60_000));
            scenario.onActivity(a -> Reach.call(a, "closePage"));
        }
    }

    /** The dates the rows in sight tell, in a list; "" for one that has none. */
    private static List<String> dates(MainActivity a, String list) {
        android.widget.ListView rows = (android.widget.ListView) Reach.field(a, list);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rows.getChildCount(); i++) {
            Object holder = rows.getChildAt(i).getTag();
            if (holder instanceof TextView[]) continue; // a country found
            TextView added = (TextView) Reach.field(holder, "added");
            out.add(added.getVisibility() == View.VISIBLE ? added.getText().toString() : "");
        }
        return out;
    }

    /**
     * Each row tells when it was added, under its badge and ending where the badge's words do (owner, 2026-12-31, mock-up 1), only while
     * the newest come first; the row is as high as without. Past midnight it goes on to the next day by itself.
     */
    @Test
    public void rowsTellWhenTheyWereAddedUnderTheirBadge() throws IOException {
        noteSome(1);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            int[] high = {0};
            scenario.onActivity(a -> {
                for (String date : dates(a, "channelList")) assertEquals("without the filter", "", date);
                high[0] = ((android.widget.ListView) Reach.field(a, "channelList")).getChildAt(1).getHeight();
                press(a, "browseCountryRow", "added");
            });
            assertTrue("not on every row", Reach.waitFor(scenario, a -> dates(a, "channelList").size() > 3
                    && new HashSet<>(dates(a, "channelList")).equals(java.util.Collections.singleton("Yesterday"))));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                View row = ((android.widget.ListView) Reach.field(a, "channelList")).getChildAt(1);
                TextView badge = (TextView) Reach.field(row.getTag(), "badge"), added = (TextView) Reach.field(row.getTag(), "added");
                assertEquals("the row's height", high[0], row.getHeight());
                int[] b = new int[2], d = new int[2];
                badge.getLocationInWindow(b);
                added.getLocationInWindow(d);
                assertTrue("not under the badge", d[1] >= b[1] + badge.getHeight() - badge.getPaddingBottom());
                assertEquals("not where the badge's words end", b[0] + badge.getWidth() - badge.getPaddingRight(), d[0] + added.getWidth() - added.getPaddingRight());
                // As high in every language: some letters are another font's, with taller lines (review of 2026-12-31).
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    StringBuilder higher = new StringBuilder();
                    int english = 0;
                    for (String lang : I18n.CODES) {
                        I18n.set(lang);
                        for (String day : new String[]{I18n.t("Today"), I18n.t("Yesterday")}) {
                            added.setText(day);
                            added.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                            if (english == 0) english = added.getMeasuredHeight();
                            if (added.getMeasuredHeight() != english) higher.append(lang).append(' ').append(day).append(' ').append(added.getMeasuredHeight()).append("; ");
                        }
                    }
                    I18n.set("en");
                    assertEquals("other than English's " + english, "", higher.toString());
                }
                // As if these rows had been drawn before midnight.
                added.setText("Today");
                ((long[]) Reach.field(a, "addedDay"))[0]--;
                ((Runnable) Reach.field(a, "primeTick")).run(); // as every 15 minutes, midnight among them
                assertEquals("Yesterday", added.getText().toString());
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
            });
            assertTrue("the pop-up's", Reach.waitFor(scenario, a -> dates(a, "splitPickerList").size() > 3
                    && new HashSet<>(dates(a, "splitPickerList")).equals(java.util.Collections.singleton("Yesterday"))));
            scenario.onActivity(a -> {
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
                press(a, "browseCountryRow", "added");
            });
            assertTrue("the closed pop-up keeps the channels it listed", Reach.waitFor(scenario, a -> ((Object[]) Reach.field(a, "addedIn"))[1] == null));
            assertTrue("still there without the filter", Reach.waitFor(scenario, a -> dates(a, "channelList").size() > 3
                    && new HashSet<>(dates(a, "channelList")).equals(java.util.Collections.singleton(""))));
        }
    }

    /**
     * Channels that stop being new while the highlight is among them stay as they are listed, dates and all, and there is no jump by
     * letter through them; once it has left the list, that is A to Z again, without dates (review of 2026-12-31).
     */
    @Test
    public void thoseThatStopBeingNewUnderTheHighlightKeepTheirDates() throws IOException {
        noteSome(1);
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> {
                press(a, "browseCountryRow", "added");
                Reach.channelList(a).requestFocus();
            });
            assertTrue("the highlight never came", Reach.waitFor(scenario, a -> Reach.channelList(a).hasFocus() && dates(a, "channelList").contains("Yesterday")));
            java.util.function.LongSupplier was = TvRepository.clock;
            long later = System.currentTimeMillis() + 60 * Util.DAY_MS;
            TvRepository tv = Reach.read(scenario, a -> (TvRepository) Reach.field(a, "tv"));
            TvRepository.clock = () -> later;
            try {
                assertTrue("nothing ran out", tv.markAgain());
                scenario.onActivity(a -> {
                    Reach.call(a, "newMarksMoved", true, false);
                    ((android.widget.BaseAdapter) Reach.field(a, "channelAdapter")).notifyDataSetChanged(); // every row bound again
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> {
                    assertEquals(java.util.Collections.singleton("Yesterday"), new HashSet<>(dates(a, "channelList")));
                    assertFalse((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "channelList")));
                    Reach.chip(a, "browseCountryRow", "country").requestFocus();
                });
                assertTrue("not listed again", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100 && fromAToZ(Reach.shown(a))
                        && new HashSet<>(dates(a, "channelList")).equals(java.util.Collections.singleton(""))));
            } finally {
                TvRepository.clock = was;
                tv.markAgain();
            }
        }
    }

    /**
     * In another time zone the days are others, and so is the order (review of 2026-12-31): channels added at 10:00 and at 20:00
     * in Greenwich came on one day there, on two in Tokyo.
     */
    @Test
    public void anotherTimeZoneListsTheDaysAnew() throws IOException {
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
        try {
            long yesterday = (System.currentTimeMillis() / Util.DAY_MS - 1) * Util.DAY_MS;
            NewMarks marks = new NewMarks();
            try (ActivityScenario<MainActivity> scenario = launch()) {
                List<Channel> all = Reach.read(scenario, a -> ((TvRepository) Reach.field(a, "tv")).data().all);
                for (int i = 0; i < 400; i += 10) {
                    Channel c = all.get(i);
                    marks.add(TvRepository.markKey(c, c.sources.get(0)), yesterday + (i % 20 == 0 ? 10 : 20) * Util.HOUR_MS);
                }
            }
            DataFile.write(noted, TvRepository.ADDED_FORMAT, "", marks::write);
            try (ActivityScenario<MainActivity> scenario = launch()) {
                scenario.onActivity(a -> press(a, "browseCountryRow", "added"));
                assertTrue("one day in Greenwich", Reach.waitFor(scenario, a -> allAdded(Reach.shown(a)) && fromAToZ(Reach.shown(a))
                        && new HashSet<>(dates(a, "channelList")).equals(java.util.Collections.singleton("Yesterday"))));
                scenario.onActivity(a -> {
                    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Tokyo"));
                    // A row that comes into sight before anything notices doesn't hide it.
                    ((android.widget.BaseAdapter) Reach.field(a, "channelAdapter")).notifyDataSetChanged();
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> ((Runnable) Reach.field(a, "primeTick")).run());
                assertTrue("two days in Tokyo", Reach.waitFor(scenario, a -> newestFirst(a, Reach.shown(a)) && !fromAToZ(Reach.shown(a))));
            }
        } finally {
            java.util.TimeZone.setDefault(zone);
        }
    }

    /** Radio's the same, by the days the directory tells; once its stations have come. */
    @Test
    public void radiosNewestAreListedFirstInBothLists() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.chip(a, "recentSearchRow", "added") != null, 60_000));
            scenario.onActivity(a -> press(a, "recentSearchRow", "added"));
            assertTrue("the list", Reach.waitFor(scenario, a -> allAdded(Reach.shown(a)) && newestFirst(a, Reach.shown(a)), NEW_STATIONS_MS));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, true);
                Reach.call(a, "showSplitPicker", false);
            });
            assertTrue("the pop-up", Reach.waitFor(scenario, a -> allAdded(picks(a)) && newestFirst(a, picks(a)), 60_000));
            scenario.onActivity(a -> {
                assertFalse((boolean) Reach.call(a, "jumpsByLetter", Reach.field(a, "splitPickerList")));
                Reach.call(a, "hideSplitPicker");
                Reach.call(a, "exitFullscreen");
            });
            // Popular worldwide has its own order, and no dates, with the filter still on.
            scenario.onActivity(a -> {
                for (Object g : (List<?>) Reach.field(a, "groups")) if (((Group) g).type == Group.POPULAR) Reach.call(a, "openGroup", g);
            });
            assertTrue("dates in Popular worldwide", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 100 && dates(a, "channelList").size() > 3
                    && new HashSet<>(dates(a, "channelList")).equals(java.util.Collections.singleton("")), 60_000));
        }
    }

    @Test
    public void theGuideAndTheGlobeHaveItToo() throws IOException {
        noteSome();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            Reach.openGuide(scenario);
            assertTrue("no guide with enough channels", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 60, 60_000));
            scenario.onActivity(a -> {
                assertEquals(Arrays.asList("country", "category", "lang", "quality", "added", "prime"), Reach.chipTags((ViewGroup) Reach.field(a, "guideFilters")).subList(0, 6));
                press(a, "guideFilters", "added");
                assertTrue(allAdded(Reach.guideChannels(a)));
                assertFalse(text(a, "guideKeys"), text(a, "guideKeys").contains(NOTE));
                Reach.call(a, "closePage");
                Reach.call(a, "showGlobe", "US");
            });
            assertTrue("the globe never came", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 60_000));
            scenario.onActivity(a -> {
                assertFalse("the globe's filters are its own (owner, 2026-12-31)", Reach.chip(a, "globeFilterRow", "added").isSelected());
                press(a, "globeFilterRow", "added");
                assertTrue("its number is of new ones: " + text(a, "globeMeta"), text(a, "globeMeta").matches("[0-9]+ new channels?"));
                Map<String, Integer> expected = new java.util.HashMap<>();
                for (Channel c : ((TvRepository) Reach.field(a, "tv")).data().all) if (c.added) expected.merge(c.country, 1, Integer::sum);
                assertEquals(expected, Reach.field(a, "globeCounts"));
                Reach.chip(a, "globeFilterRow", "added").requestFocus();
                assertFalse(text(a, "globeKeys"), text(a, "globeKeys").contains(NOTE));
                press(a, "globeFilterRow", "added");
                assertFalse(expected.equals(Reach.field(a, "globeCounts")));
                Reach.call(a, "hideGlobe");
            });
        }
    }

    /** With Prime time on too, turning Recently added off leaves what plays from its list with prime time's alone. */
    @Test
    public void channelUpAndDownLeaveOnlyTheFilterThatWasTurnedOff() throws IOException {
        noteSome();
        // Prime time all day (from = to): what it leaves doesn't go by the hour the test runs at.
        putBack.add(Reach.keep(Reach.prefs("worldtv"), "set_primeFrom", "set_primeTo"));
        Reach.prefs("worldtv").edit().putString("set_primeFrom", "1200").putString("set_primeTo", "1200").commit();
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").putString("primeOnly", "on").commit();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Reach.focusTopChannel(scenario);
            assertTrue(Reach.waitFor(scenario, a -> Reach.shown(a).size() > 2 && allAdded(Reach.shown(a))));
            scenario.onActivity(a -> {
                Reach.call(a, "play", Reach.shown(a), 0, false);
                Reach.call(a, "openGroup", new Group(Group.RECENT, "recent", "Recent", 0));
                assertTrue(allAdded(playlist(a)));
                Reach.call(a, "setAddedOnly", false);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                assertFalse("still only what was added", allAdded(playlist(a)));
                for (Channel c : playlist(a)) assertTrue(c.name + " isn't in prime time", PrimeTime.now(c.country));
                Reach.call(a, "setPrimeOnly", false);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> assertFalse("still only prime time", playlist(a).stream().allMatch(c -> PrimeTime.now(c.country))));
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Channel> playlist(MainActivity a) {
        return (List<Channel>) Reach.field(Reach.call(a, "active"), "playlist");
    }

    /** Radio Browser's own new stations, with the number in each country, on the globe too. */
    @Test
    public void radiosNewStationsComeFromTheDirectory() {
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "globeFilters"));
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.chip(a, "recentSearchRow", "added") != null, 60_000));
            scenario.onActivity(a -> {
                assertEquals(Arrays.asList("country", "category", "lang", "added", "prime"), Reach.chipTags((ViewGroup) Reach.field(a, "recentSearchRow")).subList(0, 5));
                press(a, "recentSearchRow", "added");
            });
            assertTrue("no new stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && allAdded(Reach.shown(a)), NEW_STATIONS_MS));
            // Their rows say so where the stations' own badge has it, whatever the channels' has (owner, 2026-12-30: "can it be separated").
            scenario.onActivity(a -> {
                SettingsModel details = (SettingsModel) Reach.field(a, "settingsModel");
                assertTrue(details.set("rowBadge.new", "on"));
                Collection<Object> rows = Reach.channelHolders(a).values();
                assertTrue("no rows in sight", rows.size() > 3);
                for (Object row : rows) assertFalse(Reach.rowLine(row), Reach.rowLine(row).contains("🆕"));
                assertTrue(details.set("stationBadge.new", "on"));
                for (Object row : rows) assertTrue(Reach.rowLine(row), Reach.rowLine(row).contains("🆕"));
                assertTrue(details.set("stationBadge.new", "off"));
                assertTrue(details.set("rowBadge.new", "off"));
            });
            String country = Reach.read(scenario, a -> {
                @SuppressWarnings("unchecked")
                Map<String, Integer> counts = (Map<String, Integer>) Reach.call(a, "addedCounts", "");
                int total = 0;
                String most = null;
                for (Map.Entry<String, Integer> e : counts.entrySet()) {
                    if (e.getKey().equals("*")) continue;
                    total += e.getValue();
                    if (!e.getKey().isEmpty() && (most == null || e.getValue() > counts.get(most))) most = e.getKey();
                }
                assertEquals("the countries' numbers add up to the list", Reach.shown(a).size(), total);
                assertEquals("and so does All countries", total, (int) counts.get("*"));
                ((RadioBrowse) Reach.field(a, "radioBrowse")).country(most);
                Reach.call(a, "changeRadioFilter", false);
                return most;
            });
            assertTrue("only " + country, Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty()
                    && Reach.shown(a).stream().allMatch(c -> country.equals(c.country) && c.added)));
            scenario.onActivity(a -> {
                @SuppressWarnings("unchecked")
                Map<String, Integer> counts = (Map<String, Integer>) Reach.call(a, "addedCounts", "");
                assertEquals("the number in the country filter", (int) counts.get(country), Reach.shown(a).size());
                // The globe's filters are its own (owner, 2026-12-31): Recently added on there too.
                Reach.prefs("worldtv_state").edit().putString("globeFilters", "{\"addedOnly\":\"on\"}").commit();
                Reach.call(a, "showGlobe", country);
            });
            assertTrue("the globe never came", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing"), 60_000));
            scenario.onActivity(a -> {
                @SuppressWarnings("unchecked")
                Map<String, Integer> counts = (Map<String, Integer>) Reach.call(a, "addedCounts", "");
                assertFalse("no country is lit", ((Map<String, Group>) Reach.field(a, "globeLit")).isEmpty());
                for (Group g : ((Map<String, Group>) Reach.field(a, "globeLit")).values()) assertTrue(g.label, counts.containsKey(g.id));
                Reach.call(a, "hideGlobe");
                Reach.call(a, "switchMode", false);
            });
        }
    }

    /** A search in Radio listed every country that matches, with new stations or not, and kept doing so once they had come. */
    @Test
    public void aRadioSearchListsOnlyCountriesWithNewStations() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.chip(a, "recentSearchRow", "added") != null, 60_000));
            int all = Reach.read(scenario, a -> ((List<?>) Reach.call(a, "matchCountries", "an")).size());
            scenario.onActivity(a -> {
                assertNull("there already: the test can't tell", ((RadioRepository) Reach.field(a, "radio")).addedNow());
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "runSearch", "an"); // in the names of many countries
                assertEquals("countries before it is known which have any", 0, countryRows(a).size());
            });
            assertTrue("no new stations", Reach.waitFor(scenario, a -> !countryRows(a).isEmpty(), NEW_STATIONS_MS));
            scenario.onActivity(a -> {
                @SuppressWarnings("unchecked")
                Map<String, Integer> counts = (Map<String, Integer>) Reach.call(a, "addedCounts", "");
                for (Group g : countryRows(a)) assertTrue(g.label, counts.containsKey(g.id));
                assertTrue("some have none", countryRows(a).size() < all);
                Reach.call(a, "switchMode", false);
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Group> countryRows(MainActivity a) {
        return (List<Group>) Reach.field(a, "shownCountries");
    }

    /** Without the pill in TV, turning it off in Radio leaves the Guide's whole list to what plays from it. */
    @Test
    public void theGuidesWholeListIsntTakenForAFilteredOne() {
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            Reach.openGuide(scenario);
            assertTrue("no guide", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 2, 60_000));
            List<Channel> guide = Reach.read(scenario, a -> {
                Reach.call(a, "playFromGuide", 0);
                Reach.call(a, "closeGuide");
                Reach.call(a, "setAddedOnly", false);
                return playlist(a);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> assertSame(guide, playlist(a)));
        }
    }

    /** Prime time's filter, left on while the setting of 1.4.10 hid it, doesn't come back with the pill; one in use stays. */
    @Test
    public void aFilterThatWasHiddenStaysOffAfterTheUpdate() {
        for (String was : new String[]{"off", "on"}) {
            Reach.prefs("worldtv").edit().putString("set_primeTime", was).commit();
            Reach.prefs("worldtv_state").edit().putString("primeOnly", "on").commit();
            try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
                scenario.onActivity(a -> {
                    assertEquals(was, was.equals("on"), Reach.call(a, "primeOnly"));
                    assertFalse("the old setting is gone", Reach.prefs("worldtv").contains("set_primeTime"));
                });
            }
        }
    }

    // ------------------------------------------------------------------ the filters follow each other (owner, 2026-12-20)

    /** The number an entry of a filter's list shows, or -1 for none. */
    private static int number(String[] item) {
        return item.length > 3 && !item[3].isEmpty() ? Integer.parseInt(item[3]) : -1;
    }


    /**
     * Opens this filter, checks that every choice has something with the other filters as they are, chooses one
     * (the last but one, so not the same as the first row says) and checks that the list then has as many as it said.
     */
    private static String follows(ActivityScenario<MainActivity> scenario, String row, String tag) {
        String[] chosen = new String[1];
        int[] said = new int[1];
        scenario.onActivity(a -> {
            press(a, row, tag);
            int all = number(Reach.choices(a).get(0)), choices = 0;
            assertEquals(tag + ": everything is what is listed now", Reach.shown(a).size(), all);
            for (String[] item : Reach.choices(a)) {
                if (item[0].equals("*") || item[0].equals("any") || item[0].equals("device") || item[0].equals("menu")) continue;
                assertTrue(tag + " offers " + item[1] + " of " + all, number(item) > 0 && number(item) <= all);
                if (chosen[0] == null || number(item) < all) {
                    chosen[0] = item[0];
                    said[0] = number(item);
                }
                choices++;
            }
            if (choices == 0) { // only right when nothing listed has any
                assertNotEquals("country", tag);
                for (Channel c : Reach.shown(a)) assertEquals(c.name + " has one", 0, tag.equals("lang") ? c.languages.length : c.genreMask);
                assertTrue("only radio's can have none", Reach.shown(a).get(0).radio);
                chosen[0] = Reach.choices(a).get(0)[0];
                said[0] = all;
            }
            Reach.choose(a, chosen[0]);
        });
        assertTrue(tag + " " + chosen[0] + " said " + said[0] + ", shows " + Reach.read(scenario, a -> Reach.shown(a).size()),
                Reach.waitFor(scenario, a -> Reach.shown(a).size() == said[0] && !(boolean) Reach.field(a, "loadingMore"), 60_000));
        return chosen[0];
    }

    /** In every order two filters can be chosen in, with neither, either or both of the pills on. */
    private static void followEachOther(ActivityScenario<MainActivity> scenario, String row, boolean[][] pills) {
        String[][] orders = {{"country", "category", "lang"}, {"category", "lang", "country"}, {"lang", "country", "category"}};
        for (boolean[] on : pills) {
            for (String[] order : orders) {
                scenario.onActivity(a -> {
                    Reach.call(a, "clearBrowseFilters", Reach.field(a, "radioMode"));
                    Reach.call(a, "setPrimeOnly", on[0]);
                    Reach.call(a, "setAddedOnly", on[1]);
                    Reach.call(a, "filtersChanged");
                });
                assertTrue("nothing to filter", Reach.waitFor(scenario, a -> !Reach.shown(a).isEmpty() && !(boolean) Reach.field(a, "loadingMore")
                        && allAdded(Reach.shown(a)) == on[1], NEW_STATIONS_MS));
                for (String tag : order) follows(scenario, row, tag);
                // With every filter chosen, the country's own row says what is listed, with its category and language.
                scenario.onActivity(a -> {
                    press(a, row, "country");
                    int listed = Reach.shown(a).size(), own = -2;
                    String country = Reach.shown(a).isEmpty() ? null : Reach.shown(a).get(0).country;
                    for (String[] item : Reach.choices(a)) if (item[0].equals(country)) own = number(item);
                    assertEquals(country + " with all three", listed, own);
                    Reach.call(a, "hideListPicker");
                });
            }
        }
    }

    @Test
    public void tvsFiltersFollowEachOther() throws IOException {
        noteSome();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            followEachOther(scenario, "browseCountryRow", new boolean[][]{{false, false}, {false, true}, {true, false}, {true, true}});
        }
    }

    @Test
    public void radiosFiltersFollowEachOtherAmongTheNewStations() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.chip(a, "recentSearchRow", "added") != null, 60_000));
            followEachOther(scenario, "recentSearchRow", new boolean[][]{{false, true}});
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /**
     * Radio's category is one for every country, as TV's is (owner, 2026-12-20): each country's number goes by the one
     * chosen, and choosing the country keeps it. Each country used to keep its own, so the numbers went by another.
     */
    @Test
    public void aRadioCountryChosenKeepsTheCategory() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.chip(a, "recentSearchRow", "added") != null, 60_000));
            scenario.onActivity(a -> {
                Reach.call(a, "clearBrowseFilters", true);
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "filtersChanged");
            });
            assertTrue("no new stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && allAdded(Reach.shown(a))
                    && !(boolean) Reach.field(a, "loadingMore"), NEW_STATIONS_MS));
            String[] country = new String[1], genre = new String[1];
            int[] most = {0}, fewer = {0};
            scenario.onActivity(a -> {
                press(a, "recentSearchRow", "country");
                for (String[] item : Reach.choices(a)) {
                    if (!item[0].equals("*") && number(item) > most[0]) {
                        country[0] = item[0];
                        most[0] = number(item);
                    }
                }
                Reach.choose(a, country[0]);
            });
            assertTrue(country[0], Reach.waitFor(scenario, a -> Reach.shown(a).size() == most[0] && !(boolean) Reach.field(a, "loadingMore"), 60_000));
            scenario.onActivity(a -> {
                press(a, "recentSearchRow", "category");
                for (String[] item : Reach.choices(a)) {
                    if (!item[0].equals("*") && number(item) < most[0] && number(item) > fewer[0]) {
                        genre[0] = item[0];
                        fewer[0] = number(item);
                    }
                }
                assertNotNull(country[0] + "'s new stations are all in one category", genre[0]);
                Reach.choose(a, genre[0]);
            });
            assertTrue(Reach.waitFor(scenario, a -> Reach.shown(a).size() == fewer[0] && !(boolean) Reach.field(a, "loadingMore"), 60_000));
            int[] all = {0};
            scenario.onActivity(a -> {
                press(a, "recentSearchRow", "country");
                all[0] = number(Reach.choices(a).get(0));
                for (String[] item : Reach.choices(a)) if (item[0].equals(country[0])) assertEquals(item[1], fewer[0], number(item));
                Reach.choose(a, "*");
            });
            assertTrue("All countries with " + genre[0] + " said " + all[0], Reach.waitFor(scenario, a -> Reach.shown(a).size() == all[0]
                    && !(boolean) Reach.field(a, "loadingMore"), 60_000));
            scenario.onActivity(a -> {
                assertEquals("the category stays with All countries", genre[0], ((RadioBrowse) Reach.field(a, "radioBrowse")).genre());
                press(a, "recentSearchRow", "country");
                for (String[] item : Reach.choices(a)) if (item[0].equals(country[0])) assertEquals(item[1], fewer[0], number(item));
                Reach.choose(a, country[0]);
            });
            assertTrue("and again with " + country[0], Reach.waitFor(scenario, a -> Reach.shown(a).size() == fewer[0]
                    && !(boolean) Reach.field(a, "loadingMore"), 60_000));
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** A country's stations are all there once it is open: its categories and languages can be counted without the pill too. */
    @Test
    public void aRadioCountrysLanguagesAndCategoriesFollowEachOther() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && Reach.chip(a, "recentSearchRow", "added") != null, 60_000));
            scenario.onActivity(a -> {
                ((RadioBrowse) Reach.field(a, "radioBrowse")).country("CH"); // four languages of its own
                Reach.call(a, "changeRadioFilter", false);
            });
            assertTrue("no Swiss stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 50 && "CH".equals(Reach.shown(a).get(0).country)
                    && !(boolean) Reach.field(a, "loadingMore"), NEW_STATIONS_MS));
            follows(scenario, "recentSearchRow", "lang");
            follows(scenario, "recentSearchRow", "category");
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** With only stations without a country new, which have no place on it, the globe lights every country as with nothing new: it went dark, or said the list still loaded (review of 2026-12-31). */
    @Test
    public void newStationsWithoutACountryDontDarkenTheGlobe() {
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("the directory's new stations never came", Reach.waitFor(scenario, a -> ((List<?>) Reach.field(a, "radioCountries")).size() > 100
                    && Reach.call(a, "addedCounts", "") != null, NEW_STATIONS_MS));
            scenario.onActivity(a -> {
                int some = ((java.util.Map<?, ?>) Reach.call(a, "globeGroups")).size(), countries = ((List<?>) Reach.field(a, "radioCountries")).size();
                java.util.Map<String, Integer> none = new java.util.HashMap<>();
                none.put("*", 3);
                none.put(TvRepository.UNSORTED, 3);
                Reach.set(a, "addedCounts", none); // kept until something else is counted
                java.util.Map<?, ?> lit = (java.util.Map<?, ?>) Reach.call(a, "globeGroups");
                assertTrue("lit: " + lit.keySet(), lit.size() > some && lit.size() > countries / 2);
            });
        }
    }

    /**
     * The globe's card is narrow: with Recently added there too, the country's chip was squeezed to a blue blob
     * without its flag. Every chip is seen whole while none shows its name, TV and Radio.
     */
    @Test
    public void everyChipOnTheGlobeIsSeenWhole() throws IOException {
        noteSome();
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit(); // ✕ too (not prime time: how much is left of it goes by the hour)
        try (ActivityScenario<MainActivity> scenario = launch()) {
            for (boolean radio : new boolean[]{false, true}) {
                if (radio) {
                    scenario.onActivity(a -> Reach.call(a, "switchMode", true));
                    assertTrue("the radio countries never came", Reach.waitFor(scenario,
                            a -> !((List<?>) Reach.field(a, "radioCountries")).isEmpty(), 60_000));
                }
                scenario.onActivity(a -> Reach.call(a, "showGlobe", "SE"));
                assertTrue("the globe never opened, radio " + radio, Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                        && ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildCount() >= (radio ? 7 : 8)
                        && ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(0).getWidth() > 0, 60_000)
                        || fail(Reach.read(scenario, a -> "radio " + radio + " fullscreen " + Reach.field(a, "fullscreen") + " over " + Reach.call(a, "overlayOverPage")
                        + " page " + Reach.call(a, "pageShowing") + " " + Reach.call(a, "globeShowing") + " "
                        + Reach.chipTags((ViewGroup) Reach.field(a, "globeFilterRow")))));
                scenario.onActivity(a -> {
                    ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                    assertEquals("country, category, language, quality (TV only), Recently added, Prime time, ✕, Time zones", radio ? 7 : 8, row.getChildCount());
                    for (int i = 0; i < row.getChildCount(); i++) {
                        TextView chip = (TextView) row.getChildAt(i);
                        int whole = (int) Math.ceil(chip.getPaint().measureText(chip.getText().toString())) + chip.getPaddingLeft() + chip.getPaddingRight();
                        assertTrue(chip.getTag() + " (radio " + radio + ") is " + chip.getWidth() + " px of " + whole, chip.getWidth() >= whole);
                        assertTrue(chip.getTag() + " is out of the card", chip.getRight() <= row.getWidth());
                    }
                });
                // Highlighted, a chip shows its name: as much of it as fits, the others still showing their icons.
                int chips = Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildCount());
                for (int i = 0; i < chips; i++) {
                    int at = i;
                    scenario.onActivity(a -> ((ViewGroup) Reach.field(a, "globeFilterRow")).getChildAt(at).requestFocus());
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    assertTrue("the row never came to rest", Reach.waitFor(scenario, a -> Reach.atRest((ViewGroup) Reach.field(a, "globeFilterRow"))));
                    scenario.onActivity(a -> {
                        ViewGroup row = (ViewGroup) Reach.field(a, "globeFilterRow");
                        float least = 100 * a.getResources().getDisplayMetrics().density; // "Recently added" is about that wide
                        for (int j = 0; j < row.getChildCount(); j++) {
                            TextView chip = (TextView) row.getChildAt(j);
                            float text = chip.getPaint().measureText(chip.getText().toString());
                            int shown = chip.getWidth() - chip.getPaddingLeft() - chip.getPaddingRight();
                            StringBuilder all = new StringBuilder();
                            for (int k = 0; k < row.getChildCount(); k++) {
                                View o = row.getChildAt(k);
                                all.append(' ').append(o.getTag()).append('=').append(o.getWidth()).append('/').append(o.getPaddingLeft());
                            }
                            String what = chip.getTag() + " with " + row.getChildAt(at).getTag() + " highlighted (radio " + radio + "): "
                                    + shown + " px of " + text + " in " + row.getWidth() + ":" + all;
                            assertTrue(what, shown >= (j == at ? Math.min(text, least) : text));
                            assertTrue(what + " is out of the card", chip.getRight() <= row.getWidth());
                        }
                    });
                }
                // Closed with a chip highlighted (the last, ✕): back to its icon, not showing its name the next time.
                scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a -> assertEquals("✕ after the globe closed", "✕",
                        ((TextView) Reach.chip(a, "globeFilterRow", "clear")).getText().toString()));
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /**
     * What a refresh brought is told by the blue note that said it was updating (owner, 2026-12-20): in its place, its
     * two rows each centered, without the spinner, for a few seconds; work that starts meanwhile comes first.
     */
    @Test
    public void theRefreshResultIsToldInTheBlueNoteThatSaidItWasUpdating() {
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "switchMode", true));
            assertTrue("no stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20, 60_000));
            // "Updating the stations…" first, only if it takes a while (BusyNote.SHOW_AFTER): the stations may come at once.
            scenario.onActivity(a -> Reach.call(a, "refresh"));
            assertTrue("it never told what came", Reach.waitFor(scenario, a -> label(a).startsWith(I18n.t("Stations updated") + "\n"), 90_000));
            scenario.onActivity(a -> {
                assertEquals(View.VISIBLE, note(a).getVisibility());
                assertEquals("no spinner", View.GONE, note(a).getChildAt(0).getVisibility());
                TextView text = (TextView) note(a).getChildAt(1);
                assertEquals("two rows: " + text.getText(), 2, text.getLineCount());
                android.text.Layout l = text.getLayout();
                for (int row = 0; row < 2; row++) {
                    // Its middle in the middle (getLineMax leaves out the newline that ends the first row).
                    assertEquals("row " + row + " centered", l.getWidth() / 2f, l.getLineLeft(row) + l.getLineMax(row) / 2, 2);
                }
                // Work that starts meanwhile comes first, with its spinner; then what was told, while there is time.
                ((BusyNote) note(a)).start("test", "Loading…");
                assertEquals("Loading…", label(a));
                assertEquals(View.VISIBLE, note(a).getChildAt(0).getVisibility());
                ((BusyNote) note(a)).done("test");
                assertTrue(label(a).startsWith(I18n.t("Stations updated")));
            });
            assertTrue("it stayed", Reach.waitFor(scenario, a -> note(a).getVisibility() == View.GONE, BusyNote.TELL_MS + 3_000));

            // Work that is over keeps its spinner while its note goes; what is told as a note fades carries on from there.
            scenario.onActivity(a -> ((BusyNote) note(a)).start("test", "Loading…"));
            assertTrue("the work's note never came", Reach.waitFor(scenario, a -> note(a).getVisibility() == View.VISIBLE, 3_000));
            scenario.onActivity(a -> {
                BusyNote n = (BusyNote) note(a);
                n.done("test");
                assertEquals("the spinner went before its note", View.VISIBLE, n.getChildAt(0).getVisibility());
                // As a fade out leaves it halfway (the TiVo's animations are off: it can't be caught there).
                Reach.set(n, "up", false);
                n.setAlpha(0.5f);
                n.tell("Told\nnow");
                assertEquals("it blinked out", 0.5f, n.getAlpha(), 0.01f);
            });
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    private static ViewGroup note(MainActivity a) {
        return (ViewGroup) Reach.field(a, "busy");
    }

    private static String label(MainActivity a) {
        return ((TextView) note(a).getChildAt(1)).getText().toString();
    }

    /** A line with 🆕 at its end, before prime time's icon if it has that too. */
    /** Whether a row's line has an icon at its end: none has, in the lists or the Guide (owner, 2026-12-20 and 2026-12-21). */
    private static boolean marked(String line) {
        return line.contains("🆕") || line.contains("🌇");
    }

    /**
     * What the last update added has 🆕 at the end of its line (owner, 2026-12-20) only in a channel's list of streams,
     * at the stream that came with it, and only while Channel details tell of it, whatever the filter (owner, 2026-12-30: "always controlled by the channel / guide details"). The lists of channels and stations have neither icon (owner's choice the same
     * day, after trying them there), nor has the Guide's channel column (owner, 2026-12-21).
     */
    /** New in the Guide: a row tied to one of its channel's streams goes by that stream, by what the test added. */
    private boolean newInGuide(Channel r) {
        return r.groupStream() >= 0 ? newStreams.contains(r.sources.get(r.groupStream()).url) : r.added;
    }

    /** The Guide's first row tied to an older stream of a channel the update gave another one; -1 for none. */
    private int olderInGuide(MainActivity a) {
        List<Channel> rows = Reach.guideChannels(a);
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).added && !newInGuide(rows.get(i))) return i;
        return -1;
    }

    @Test
    public void whatTheUpdateAddedHasItsIconAtTheEndOfItsLine() throws IOException {
        noteSome();
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> { // to a new channel, with others around it
                List<Channel> shown = Reach.shown(a);
                for (int i = 3; i < shown.size(); i++) if (shown.get(i).added) {
                    Reach.channelList(a).setSelection(i - 3);
                    break;
                }
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                List<Channel> shown = Reach.shown(a);
                int yes = 0, no = 0;
                for (Map.Entry<Integer, Object> e : Reach.channelHolders(a).entrySet()) {
                    Channel c = shown.get(e.getKey());
                    String line = Reach.rowLine(e.getValue());
                    assertFalse("no icon in the lists: " + c.name + ": " + line, marked(line));
                    if (c.added) yes++;
                    else no++;
                }
                assertTrue("new and other channels on screen: " + yes + " " + no, yes > 0 && no > 0);

                // Its list of streams: only the stream that came with the update.
                Channel several = null;
                for (Channel c : shown) if (c.added && c.sources.size() > 1 && newStreams.contains(c.sources.get(c.sources.size() - 1).url)) {
                    several = c;
                    break;
                }
                assertNotNull("a new channel with several streams", several);
                SettingsModel details = (SettingsModel) Reach.field(a, "settingsModel");
                for (boolean filter : new boolean[]{true, false}) {
                    Reach.call(a, "setAddedOnly", filter);
                    for (int i = 0; i < several.sources.size(); i++) assertFalse("not chosen, filter " + filter, streamRow(a, several, i).contains("🆕"));
                }
                assertTrue(details.set("rowBadge.new", "on"));
                for (int i = 0; i < several.sources.size(); i++) {
                    String row = streamRow(a, several, i);
                    assertEquals(row, newStreams.contains(several.sources.get(i).url), row.endsWith("  ·  🆕"));
                }
                Channel old = null;
                for (Channel c : shown) if (!c.added && c.sources.size() > 1) old = c;
                if (old != null) for (int i = 0; i < old.sources.size(); i++) assertFalse(streamRow(a, old, i), streamRow(a, old, i).contains("🆕"));
                assertTrue(details.set("rowBadge.new", "off"));
            });

            // The Guide: no icon, on new channels as on the others.
            scenario.onActivity(a -> Reach.call(a, "showGuide"));
            assertTrue("the Guide's rows", Reach.waitFor(scenario, a -> Reach.guideChannels(a).size() > 20, 90_000));
            // To the first new channel, again until it stays in view: the Guide can put its highlight back on what
            // plays while its programs come in.
            assertTrue("no new channel came into view in the Guide", Reach.waitFor(scenario, a -> {
                List<Channel> rows = Reach.guideChannels(a);
                android.widget.ListView list = (android.widget.ListView) Reach.field(a, "guideList");
                for (int i = 0; i < rows.size(); i++) if (newInGuide(rows.get(i))) {
                    if (i >= list.getFirstVisiblePosition() && i <= list.getLastVisiblePosition() && list.getChildCount() > 0) return true;
                    list.setSelection(Math.max(0, i - 2));
                    return false;
                }
                return false;
            }, 20_000));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                android.widget.ListView list = (android.widget.ListView) Reach.field(a, "guideList");
                List<Channel> rows = Reach.guideChannels(a);
                int yes = 0, no = 0;
                for (int i = 0; i < list.getChildCount(); i++) {
                    Object h = list.getChildAt(i).getTag();
                    int at = list.getFirstVisiblePosition() + i;
                    if (h == null || !h.getClass().getSimpleName().equals("GuideHolder") || at >= rows.size()) continue;
                    boolean added = newInGuide(rows.get(at));
                    assertFalse(rows.get(at).name + ", new or not: " + Reach.rowLine(h), marked(Reach.rowLine(h)));
                    if (added) yes++;
                    else no++;
                }
                assertTrue("new and other channels in the Guide: " + yes + " " + no, yes > 0 && no > 0);
            });
            // A channel the update gave a stream, on a row tied to one of its older ones: that row isn't new.
            int[] older = {Reach.read(scenario, this::olderInGuide)};
            // Found and read at once, and looked for anew each time: more programs coming in lay the Guide out again, and can move its rows.
            String[] read = {null};
            if (older[0] >= 0) assertTrue("the row with an older stream never showed", Reach.waitFor(scenario, a -> {
                older[0] = olderInGuide(a);
                if (older[0] < 0) return false;
                android.widget.ListView list = (android.widget.ListView) Reach.field(a, "guideList");
                View row = list.getChildAt(older[0] - list.getFirstVisiblePosition());
                if (row == null || row.getTag() == null || !row.getTag().getClass().getSimpleName().equals("GuideHolder")) {
                    list.setSelection(older[0]); // again: the Guide can put its own back while its programs come in
                    return false;
                }
                read[0] = Reach.guideChannels(a).get(older[0]).name + ": " + Reach.rowLine(row.getTag());
                return true;
            }, 20_000));
            if (read[0] != null) assertFalse(read[0] + ", by its older stream", marked(read[0]));
            // Recently added on in the Guide goes by the same: such a row isn't listed (Codex, 2026-12-20).
            Channel olderRow = older[0] < 0 ? null : Reach.read(scenario, a -> Reach.guideChannels(a).get(older[0]));
            scenario.onActivity(a -> {
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "listGuide");
            });
            assertTrue("the Guide never listed what is new", Reach.waitFor(scenario, a -> !Reach.guideChannels(a).isEmpty(), 30_000));
            scenario.onActivity(a -> {
                for (Channel r : Reach.guideChannels(a)) {
                    assertTrue(r.name + " is listed new by an older stream", newInGuide(r));
                    // The rows are made anew: the same channel, tied to the same stream.
                    if (olderRow != null && olderRow.id.equals(r.id) && r.groupStream() >= 0) assertNotEquals(olderRow.name + ", tied to its older stream",
                            olderRow.sources.get(olderRow.groupStream()).url, r.sources.get(r.groupStream()).url);
                }
                Reach.call(a, "setAddedOnly", false);
            });
            scenario.onActivity(a -> Reach.call(a, "closePage"));

            // Radio: no icon on stations either, new ones included.
            scenario.onActivity(a -> {
                Reach.call(a, "switchMode", true);
                Reach.call(a, "setAddedOnly", true);
                Reach.call(a, "filtersChanged");
            });
            // Its rows laid out too: the list can have them a frame after it has the stations.
            assertTrue("no new stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 5 && allAdded(Reach.shown(a))
                    && !(boolean) Reach.field(a, "loadingMore") && !Reach.channelHolders(a).isEmpty(), NEW_STATIONS_MS));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                for (Map.Entry<Integer, Object> e : Reach.channelHolders(a).entrySet()) {
                    String line = Reach.rowLine(e.getValue());
                    assertFalse("a new station: " + line, marked(line));
                }
                Reach.call(a, "setAddedOnly", false);
                Reach.call(a, "switchMode", false);
            });
        }
    }

    /**
     * A row short of room works out each chip's room before setting it: measured again, as it is at every layout, it
     * leaves the chips as they are. It used to set them all back and close them in again, laying them out anew.
     */
    @Test
    public void aRowShortOfRoomIsMeasuredWithoutLayingItsChipsOutAgain() throws IOException {
        noteSome();
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit(); // ✕ too (not prime time: how much is left of it goes by the hour)
        try (ActivityScenario<MainActivity> scenario = launch()) {
            scenario.onActivity(a -> Reach.call(a, "showGuide"));
            assertTrue("the Guide never showed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, "guideFilters")).isShown()
                    && Reach.chip(a, "guideFilters", "added") != null, 60_000));
            scenario.onActivity(a -> Reach.chip(a, "guideFilters", "added").requestFocus()); // its name shown: short of room
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a -> {
                ViewGroup chips = (ViewGroup) Reach.field(a, "guideFilters");
                View scroll = (View) chips.getParent();
                int full = Math.round(14 * a.getResources().getDisplayMetrics().density);
                boolean closer = false;
                for (int i = 0; i < chips.getChildCount(); i++) closer |= chips.getChildAt(i).getPaddingLeft() < full;
                assertTrue("the row isn't short of room: nothing to check", closer);
                for (int i = 0; i < chips.getChildCount(); i++) assertFalse("laid out already", chips.getChildAt(i).isLayoutRequested());
                scroll.forceLayout(); // measured again, as at the next layout (else a measure with nothing changed is skipped)
                chips.forceLayout();
                scroll.measure(View.MeasureSpec.makeMeasureSpec(scroll.getWidth(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(scroll.getHeight(), View.MeasureSpec.EXACTLY));
                for (int i = 0; i < chips.getChildCount(); i++)
                    assertFalse(chips.getChildAt(i).getTag() + " was laid out again", chips.getChildAt(i).isLayoutRequested());
            });
        }
    }

    /**
     * The rows that scroll (Search & browse, the Guide) had too little room for Recently added too: the chip with the
     * highlight was scrolled into view before it grew to show its name, and was cut at the edge. Now the others close
     * in first, and the one highlighted is always seen whole.
     */
    @Test
    public void theChipWithTheHighlightIsSeenWholeInRowsThatScroll() throws IOException {
        noteSome();
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit(); // ✕ too (not prime time: how much is left of it goes by the hour)
        try (ActivityScenario<MainActivity> scenario = launch()) {
            for (String row : new String[]{"guideFilters", "browseCountryRow"}) {
                scenario.onActivity(a -> {
                    if (row.equals("guideFilters")) Reach.call(a, "showGuide");
                    else {
                        Reach.call(a, "closePage"); // the Guide
                        Reach.call(a, "openBrowse", false);
                    }
                });
                assertTrue(row + " never showed", Reach.waitFor(scenario, a -> ((View) Reach.field(a, row)).isShown()
                        && Reach.chip(a, row, "added") != null && Reach.chip(a, row, "added").getWidth() > 0, 60_000));
                int count = Reach.read(scenario, a -> ((ViewGroup) Reach.field(a, row)).getChildCount());
                for (int i = 0; i < count; i++) {
                    int at = i;
                    scenario.onActivity(a -> ((ViewGroup) Reach.field(a, row)).getChildAt(at).requestFocus());
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    assertTrue("the row never came to rest", Reach.waitFor(scenario, a -> Reach.atRest((ViewGroup) Reach.field(a, row))));
                    scenario.onActivity(a -> {
                        ViewGroup chips = (ViewGroup) Reach.field(a, row);
                        View scroll = (View) chips.getParent();
                        View chip = chips.getChildAt(at);
                        if (!(chip instanceof TextView)) return; // recent searches' drop-down
                        TextView t = (TextView) chip;
                        float text = t.getPaint().measureText(t.getText().toString());
                        int shown = t.getWidth() - t.getPaddingLeft() - t.getPaddingRight();
                        String what = row + " " + chip.getTag() + ": " + shown + " px of " + text + ", at " + chip.getLeft() + "–" + chip.getRight()
                                + " with " + scroll.getScrollX() + "–" + (scroll.getScrollX() + scroll.getWidth()) + " seen";
                        assertTrue(what, shown >= text);
                        assertTrue(what, chip.getLeft() >= scroll.getScrollX() && chip.getRight() <= scroll.getScrollX() + scroll.getWidth());
                    });
                }
            }
        }
    }

    /** The globe listed every language, and radio's every category, whatever its country had. */
    @Test
    public void theGlobesFiltersFollowTheCountry() throws IOException {
        noteSome();
        Reach.prefs("worldtv_state").edit().putString("addedOnly", "on").commit();
        putBack.add(Reach.keep(Reach.prefs("worldtv_state"), "globeFilters"));
        try (ActivityScenario<MainActivity> scenario = launch()) {
            for (boolean radio : new boolean[]{false, true}) {
                if (radio) {
                    scenario.onActivity(a -> {
                        Reach.call(a, "clearBrowseFilters", false);
                        Reach.call(a, "setAddedOnly", true);
                        Reach.call(a, "switchMode", true);
                    });
                    assertTrue("no new stations", Reach.waitFor(scenario, a -> Reach.shown(a).size() > 20 && allAdded(Reach.shown(a)), NEW_STATIONS_MS));
                }
                Reach.prefs("worldtv_state").edit().putString("globeFilters", "{\"addedOnly\":\"on\"}").commit(); // the globe has its own
                scenario.onActivity(a -> Reach.call(a, "showGlobe", "US"));
                assertTrue("the globe never showed the US", Reach.waitFor(scenario, a -> (boolean) Reach.call(a, "globeShowing")
                        && Reach.call(a, "globeCountry") != null && ((Group) Reach.call(a, "globeCountry")).id.equals("US"), 60_000));
                for (String tag : new String[]{"lang", "category"}) {
                    scenario.onActivity(a -> {
                        int there = (int) Reach.call(a, "globeCount", Reach.call(a, "globeCountry"));
                        press(a, "globeFilterRow", tag);
                        assertEquals(tag + ", radio " + radio, there, number(Reach.choices(a).get(0)));
                        String[] last = Reach.choices(a).get(Reach.choices(a).size() - 1);
                        int said = number(last);
                        assertTrue(last[1], said > 0);
                        Reach.choose(a, last[0]);
                        assertEquals("the US with " + last[1] + ", radio " + radio, said, (int) Reach.call(a, "globeCount", Reach.call(a, "globeCountry")));
                    });
                }
                scenario.onActivity(a -> Reach.call(a, "hideGlobe"));
            }
            scenario.onActivity(a -> Reach.call(a, "switchMode", false));
        }
    }

    /** A stream's row in the channel's list of all its streams. */
    private static String streamRow(MainActivity a, Channel c, int stream) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < c.sources.size(); i++) all.add(i);
        return (String) Reach.call(a, "streamRow", c, stream, c.streamsNumbered(all));
    }
}
