package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GitHub issue 3 and the owner (2026-12-18): every group can be listed in its own order (which can be changed by
 * hand), A to Z, or by how often or how long its channels were watched. The order is chosen for one group, not
 * for all of them. A time watched is one that really played: starts that fail don't count, however many.
 */
public class GroupSortTest {
    private static final long MIN = 60_000;

    private static Channel tv(String name) {
        return Fakes.channel(name.toLowerCase(java.util.Locale.ROOT), name, "https://tv.example/" + name);
    }

    /** Somebody chooses the channel and it plays for that long. */
    private static long watch(Stats st, PlayCounter pane, long at, Channel c, String stream, long ms) {
        st.tried(c);
        pane.chosen();
        pane.record(st, at, c, stream, stream, true);
        pane.record(st, at + ms, null, null, null, true);
        return at + ms + 1000;
    }

    @Test
    public void aGroupIsListedInItsOwnOrderFromAToZOrByWhatWasWatched() {
        Channel oro = tv("Oro"), arte = tv("arte"), nube = tv("_Nube"), zeta = tv("Zeta");
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        long at = 1_000_000;
        for (int i = 0; i < 3; i++) at = watch(st, pane, at, oro, null, 2 * MIN); // three times, six minutes
        at = watch(st, pane, at, arte, null, 30 * MIN);                           // once, half an hour
        List<Channel> group = Arrays.asList(oro, zeta, arte, nube); // as they were added

        assertEquals(Arrays.asList("Oro", "Zeta", "arte", "_Nube"), Fakes.names(GroupSort.sorted(group, GroupSort.OWN, st)));
        // Case, and what is in front of the first letter, don't count.
        assertEquals(Arrays.asList("arte", "_Nube", "Oro", "Zeta"), Fakes.names(GroupSort.sorted(group, GroupSort.A_TO_Z, st)));
        // The two never watched come last, A to Z among themselves, not in the order they were added.
        assertEquals(Arrays.asList("Oro", "arte", "_Nube", "Zeta"), Fakes.names(GroupSort.sorted(group, GroupSort.OFTEN, st)));
        assertEquals(Arrays.asList("arte", "Oro", "_Nube", "Zeta"), Fakes.names(GroupSort.sorted(group, GroupSort.LONGEST, st)));
        assertEquals("the group's own list is left as it is", Arrays.asList("Oro", "Zeta", "arte", "_Nube"), Fakes.names(group));

        // Watched as often as another: the one watched longer comes first.
        watch(st, pane, at, zeta, null, 45 * MIN);
        assertEquals(Arrays.asList("Oro", "Zeta", "arte", "_Nube"), Fakes.names(GroupSort.sorted(group, GroupSort.OFTEN, st)));
        assertEquals(Arrays.asList("Zeta", "arte", "Oro", "_Nube"), Fakes.names(GroupSort.sorted(group, GroupSort.LONGEST, st)));
    }

    /** A group holds streams: two streams of one channel are two entries, each with its own times. */
    /** The time watched has the same threshold, ten seconds (owner, 2026-12-18): what adds up to less is no time watched. */
    @Test
    public void timeUnderTenSecondsInAllIsNoTimeWatched() {
        String one = "https://tv.example/m-1", two = "https://tv.example/m-2";
        Channel alfa = tv("Alfa"), beta = tv("Beta"), gamma = tv("Gamma"), multi = Fakes.channel("multi", "Multi", one, two);
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        long at = 1_000_000;
        at = watch(st, pane, at, beta, null, 8_000);
        at = watch(st, pane, at, gamma, null, 6_000);
        List<Channel> group = Arrays.asList(gamma, beta, alfa);
        assertEquals(0, st.timeWatched(beta));
        assertEquals("level, so A to Z: seconds don't put one in front", Arrays.asList("Alfa", "Beta", "Gamma"), Fakes.names(GroupSort.sorted(group, GroupSort.LONGEST, st)));
        assertEquals(Arrays.asList("Alfa", "Beta", "Gamma"), Fakes.names(GroupSort.sorted(group, GroupSort.OFTEN, st)));

        // Four seconds more make ten of it in all: that is its time, though no visit was a time watched.
        at = watch(st, pane, at, gamma, null, 4_000);
        assertEquals(10_000, st.timeWatched(gamma));
        assertEquals(0, st.timesWatched(gamma));
        assertEquals(Arrays.asList("Gamma", "Alfa", "Beta"), Fakes.names(GroupSort.sorted(group, GroupSort.LONGEST, st)));
        assertEquals("as often as the others, and longer", Arrays.asList("Gamma", "Alfa", "Beta"), Fakes.names(GroupSort.sorted(group, GroupSort.OFTEN, st)));

        // Each stream by itself: 7 seconds of one and 3 minutes of the other.
        at = watch(st, pane, at, multi, one, 7_000);
        watch(st, pane, at, multi, two, 3 * MIN);
        assertEquals(0, st.timeWatched(multi.withStream(one)));
        assertEquals(3 * MIN, st.timeWatched(multi.withStream(two)));
        assertEquals(3 * MIN + 7_000, st.timeWatched(multi));
    }

    @Test
    public void eachStreamOfAChannelIsCountedByItself() {
        String one = "https://tv.example/news-1", two = "https://tv.example/news-2";
        Channel news = Fakes.channel("news", "News", one, two), other = tv("Other");
        Channel first = news.withStream(one), second = news.withStream(two);
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        long at = 1_000_000;
        at = watch(st, pane, at, news, one, 20 * MIN);
        at = watch(st, pane, at, news, two, 2 * MIN);
        at = watch(st, pane, at, news, two, 2 * MIN);
        watch(st, pane, at, other, null, 10 * MIN);

        assertEquals(1, st.timesWatched(first));
        assertEquals(2, st.timesWatched(second));
        assertEquals(20 * MIN, st.timeWatched(first));
        assertEquals(4 * MIN, st.timeWatched(second));
        assertEquals("the channel, where no stream is said", 3, st.timesWatched(news));
        assertEquals(24 * MIN, st.timeWatched(news));

        List<Channel> group = Arrays.asList(first, other, second);
        assertEquals(Arrays.asList(second, first, other), GroupSort.sorted(group, GroupSort.OFTEN, st)); // 2, 1 (20 min), 1 (10 min)
        assertEquals(Arrays.asList(first, other, second), GroupSort.sorted(group, GroupSort.LONGEST, st));
    }

    /**
     * Watched one more time: chosen, and played for ten seconds (owner, 2026-12-18). Not each start, and not each
     * time it is loaded again.
     */
    @Test
    public void startsThatNeverPlayAndLoadingAgainDontCountAsWatched() {
        Channel c = tv("Flaky");
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        long at = 1_000_000;
        // Chosen five times over, and it never played.
        for (int i = 0; i < 5; i++) {
            st.tried(c);
            pane.chosen();
            pane.record(st, at += 20_000, null, null, null, true);
        }
        assertEquals(0, st.timesWatched(c));

        // Chosen and left again before ten seconds were up.
        at = watch(st, pane, at, c, null, 9_000);
        assertEquals("under ten seconds", 0, st.timesWatched(c));
        // Ten seconds of it: once.
        at = watch(st, pane, at, c, null, 10_000);
        assertEquals("ten seconds", 1, st.timesWatched(c));

        // Chosen once; it plays, stalls and is loaded again several times, and plays on: watched once.
        st.tried(c);
        pane.chosen();
        for (int i = 0; i < 4; i++) {
            pane.record(st, at, c, null, null, true);         // plays
            pane.record(st, at += 4_000, null, null, null, true); // stalls; loaded again
            at += 15_000;
        }
        assertEquals("four pieces of 4 seconds between stalls are one time at it, counted once", 2, st.timesWatched(c));
        pane.record(st, at, c, null, null, true);
        pane.record(st, at += 40 * MIN, c, null, null, true);  // the half-minute notes while it plays on
        pane.record(st, at += 40 * MIN, null, null, null, true);
        assertEquals("however long it then plays", 2, st.timesWatched(c));

        // Chosen again: another time. Nine starts in all, three of them times it was watched.
        at = watch(st, pane, at, c, null, 3 * MIN);
        assertEquals(3, st.timesWatched(c));

        // The same channel chosen again while it plays (OK on its row once more): from then on, another time.
        pane.chosen();
        pane.record(st, at, c, null, null, true);
        pane.record(st, at += 2 * MIN, c, null, null, true);
        assertEquals(4, st.timesWatched(c));
        pane.record(st, at += 10_000, c, null, null, true); // as a pane does when it is chosen: what played so far, then
        pane.chosen();
        pane.record(st, at += 5_000, c, null, null, true);
        assertEquals("five seconds since", 4, st.timesWatched(c));
        pane.record(st, at + 5_000, null, null, null, true);
        assertEquals(5, st.timesWatched(c));
    }

    /** Played past midnight on New Year's Eve and then given up: taken back from each year what was added to it. */
    @Test
    public void aStreamThatFailsAfterMidnightAtNewYearIsTakenBackFromBothYears() {
        java.util.function.LongSupplier was = Stats.clock;
        java.util.Calendar midnight = java.util.Calendar.getInstance();
        midnight.clear();
        midnight.set(2026, java.util.Calendar.JANUARY, 1);
        long[] at = {midnight.getTimeInMillis() - 60_000};
        try {
            Stats.clock = () -> at[0];
            Channel c = tv("Off the air");
            c.country = "US";
            Stats st = new Stats(new Fakes.MemoryPrefs());
            PlayCounter pane = new PlayCounter();
            pane.chosen();
            pane.record(st, 1_000_000, c, null, null, true);
            pane.record(st, 1_020_000, c, null, null, true); // 20 s in 2025
            at[0] = midnight.getTimeInMillis() + 10_000;
            pane.record(st, 1_035_000, null, null, null, true); // 15 s in 2026
            assertEquals(20_000, (long) st.countriesBy(2025, 1).get(0).getValue());
            assertEquals(15_000, (long) st.countriesBy(2026, 1).get(0).getValue());
            assertTrue(pane.failed(st, c, null));
            assertEquals(0, st.timeWatched(c));
            assertEquals("the year before", 0, st.countriesBy(2025, 1).size());
            assertEquals(0, st.countriesBy(2026, 1).size());
        } finally {
            Stats.clock = was;
        }
    }

    /**
     * A stream given up as not working wasn't watched, though it "played" for more than ten seconds: a short clip in
     * place of a channel that is off the air, a picture that stood still (owner, 2026-12-28). One that played for a
     * minute was watched, whatever became of it, and so was the channel by its other streams.
     */
    @Test
    public void aStreamGivenUpAsNotWorkingIsNoTimeWatched() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        Channel c = tv("Off the air");
        long at = watch(st, pane, 1_000_000, c, null, 5 * MIN);
        assertFalse("five minutes of it were watched", pane.failed(st, c, null));
        assertEquals(1, st.timesWatched(c));
        at = watch(st, pane, at, c, null, 30_000);
        assertEquals(2, st.timesWatched(c));
        assertTrue(pane.failed(st, c, null));
        assertEquals("a clip of 30 seconds", 1, st.timesWatched(c));
        assertEquals(5 * MIN, st.timeWatched(c));
        assertFalse("taken back once", pane.failed(st, c, null));
        assertEquals(1, st.timesWatched(c));
        at = watch(st, pane, at, c, null, 5_000);
        assertTrue("five seconds, no time watched yet", pane.failed(st, c, null));
        assertEquals(1, st.timesWatched(c));
        assertEquals("nor any time", 5 * MIN, st.timeWatched(c));

        String one = "https://tv.example/s-1", two = "https://tv.example/s-2";
        Channel both = Fakes.channel("s", "Two streams", one, two);
        st.tried(both);
        pane.chosen();
        pane.record(st, at, both, one, "1", true);
        pane.record(st, at += 20_000, null, null, null, true);
        assertEquals(1, st.timesWatched(both.withStream(one)));
        assertTrue(pane.failed(st, both, one));
        assertEquals(0, st.timesWatched(both.withStream(one)));
        assertEquals("only the stream that failed had played", 0, st.timesWatched(both));
        pane.record(st, at, both, two, "2", true);
        pane.record(st, at += 12_000, null, null, null, true);
        assertEquals("its second stream works", 1, st.timesWatched(both));
        assertEquals(1, st.timesWatched(both.withStream(two)));
        pane.record(st, at, both, one, "1", true);
        pane.record(st, at + 15_000, null, null, null, true);
        assertTrue(pane.failed(st, both, one));
        assertEquals("watched by its second stream all the same", 1, st.timesWatched(both));
        assertEquals(12_000, st.timeWatched(both));
        assertEquals(0, st.timeWatched(both.withStream(one)));
        assertEquals(0, st.timesWatched(both.withStream(one)));
        Channel other = tv("Another one");
        at = watch(st, pane, at + 20_000, other, null, 20_000);
        assertFalse("another channel's failure", pane.failed(st, c, null));
        assertEquals(1, st.timesWatched(other));
    }

    /** Groups sorted by times and by time watched leave out what failed (owner, 2026-12-28). */
    @Test
    public void whatFailedDoesntMoveAChannelUpInAGroup() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        Channel works = tv("Works"), fails = tv("Fails");
        long at = watch(st, pane, 1_000_000, works, null, 45_000);
        for (int i = 0; i < 3; i++) { // more often, and longer in all, than the one that works
            at = watch(st, pane, at, fails, null, 30_000);
            pane.failed(st, fails, null);
        }
        for (String sort : new String[]{GroupSort.OFTEN, GroupSort.LONGEST}) {
            assertEquals(sort, Arrays.asList(works, fails), GroupSort.sorted(Arrays.asList(fails, works), sort, st));
        }
    }

    /** Watched for 40 seconds and paused, or the network went: gone when it is started again, it was watched all the same. */
    @Test
    public void whatWasWatchedBeforeAPauseStaysWatchedWhenTheStreamIsGoneAfterIt() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        Channel c = tv("Paused");
        long at = watch(st, pane, 1_000_000, c, null, 40_000);
        pane.settle();
        assertFalse(pane.failed(st, c, null));
        assertEquals("gone at once", 1, st.timesWatched(c));
        pane.record(st, at, c, null, null, true);
        pane.record(st, at += 12_000, null, null, null, true);
        assertTrue(pane.failed(st, c, null));
        assertEquals("a clip in its place now", 1, st.timesWatched(c));
        assertEquals(40_000, st.timeWatched(c));

        // Seven seconds of one stream and seven of the other are one time the channel was watched.
        String one = "https://tv.example/p-1", two = "https://tv.example/p-2";
        Channel both = Fakes.channel("p", "Two paused", one, two);
        st.tried(both);
        pane.chosen();
        pane.record(st, at, both, one, "1", true);
        pane.record(st, at += 7_000, both, two, "2", true);
        pane.record(st, at += 7_000, null, null, null, true);
        pane.settle();
        assertFalse(pane.failed(st, both, two));
        assertEquals(1, st.timesWatched(both));
        assertEquals(14_000, st.timeWatched(both));

        at = watch(st, pane, at, c, null, 20_000);
        assertTrue("chosen again: what was settled before is another visit's", pane.failed(st, c, null));
        assertEquals(1, st.timesWatched(c));
    }

    /**
     * A stream that fails makes WorldTV fall back to another one, and come back: none of that is choosing. However
     * often it goes to and fro, the channel was watched once, and each stream that played for ten seconds once.
     */
    @Test
    public void fallingBackToAnotherStreamAndComingBackIsStillOneTimeWatched() {
        String one = "https://tv.example/f-1", two = "https://tv.example/f-2", three = "https://tv.example/f-3";
        Channel c = Fakes.channel("f", "Flaky streams", one, two, three);
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        long at = 1_000_000;
        st.tried(c);
        pane.chosen();
        pane.record(st, at, c, one, "1", true);
        // Seven seconds of each in turn, the third one only once for four: the channel has played for ten seconds
        // before any of its streams has.
        pane.record(st, at += 7_000, c, two, "2", true);
        assertEquals(0, st.timesWatched(c));
        pane.record(st, at += 7_000, c, three, "3", true);
        assertEquals("14 seconds of it by now", 1, st.timesWatched(c));
        assertEquals(0, st.timesWatched(c.withStream(one)));
        assertEquals(0, st.timesWatched(c.withStream(two)));
        pane.record(st, at += 4_000, c, one, "1", true);
        pane.record(st, at += 5_000, c, one, "1", true); // noted while it plays on
        assertEquals("seven seconds before, and five more now", 1, st.timesWatched(c.withStream(one)));
        assertEquals("seven seconds", 0, st.timesWatched(c.withStream(two)));
        for (int i = 0; i < 5; i++) {
            pane.record(st, at += 2 * MIN, c, two, "2", true);
            pane.record(st, at += 2 * MIN, c, one, "1", true);
        }
        pane.record(st, at + 2 * MIN, null, null, null, true);
        assertEquals("to and fro between its streams, chosen once", 1, st.timesWatched(c));
        assertEquals(1, st.timesWatched(c.withStream(one)));
        assertEquals(1, st.timesWatched(c.withStream(two)));
        assertEquals("four seconds of the third", 0, st.timesWatched(c.withStream(three)));
        assertEquals(12_000 + 12 * MIN, st.timeWatched(c.withStream(one)));
    }

    /** In multi-view each pane counts what it plays itself: the same channel in two panes is watched in both. */
    @Test
    public void eachPaneCountsItsOwnVisit() {
        Channel c = tv("Both");
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter first = new PlayCounter(), second = new PlayCounter();
        first.chosen();
        second.chosen();
        first.record(st, 1_000_000, c, null, null, true);
        second.record(st, 1_000_000, c, null, null, false);
        first.record(st, 1_000_000 + 6_000, null, null, null, true);
        second.record(st, 1_000_000 + 6_000, null, null, null, false);
        assertEquals("six seconds in each isn't ten in either", 0, st.timesWatched(c));
        first.record(st, 2_000_000, c, null, null, true);
        first.record(st, 2_000_000 + 5_000, null, null, null, true);
        assertEquals(1, st.timesWatched(c));
    }

    /** Switch stream: another stream chosen by hand is another thing watched, without choosing the channel again. */
    @Test
    public void switchingToAnotherStreamIsAnotherTimeWatched() {
        String one = "https://tv.example/s-1", two = "https://tv.example/s-2";
        Channel c = Fakes.channel("s", "Streams", one, two);
        Stats st = new Stats(new Fakes.MemoryPrefs());
        PlayCounter pane = new PlayCounter();
        pane.chosen();
        pane.record(st, 1_000_000, c, one, "1", true);
        pane.record(st, 1_000_000 + 5 * MIN, c, one, "1", true); // Switch stream: what played so far, then
        pane.chosen();
        pane.record(st, 1_000_000 + 5 * MIN, c, two, "2", true);
        pane.record(st, 1_000_000 + 5 * MIN + 5_000, c, two, "2", true);
        assertEquals(1, st.timesWatched(c.withStream(one)));
        assertEquals("five seconds so far", 0, st.timesWatched(c.withStream(two)));
        pane.record(st, 1_000_000 + 7 * MIN, null, null, null, true);
        assertEquals(1, st.timesWatched(c.withStream(two)));
        assertEquals(2, st.timesWatched(c));
    }

    @Test
    public void timesWatchedAreKeptWithTheStats() {
        String one = "https://tv.example/k-1", two = "https://tv.example/k-2";
        Channel c = Fakes.channel("k", "Kept", one, two);
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        Stats st = new Stats(prefs);
        PlayCounter pane = new PlayCounter();
        long at = watch(st, pane, 1_000_000, c, two, 2 * MIN);
        watch(st, pane, at, c, two, 2 * MIN);
        st.save();

        Stats again = new Stats(prefs);
        assertEquals(2, again.timesWatched(c));
        assertEquals(2, again.timesWatched(c.withStream(two)));
        assertEquals(0, again.timesWatched(c.withStream(one)));
        assertEquals(4 * MIN, again.timeWatched(c.withStream(two)));
    }

    /**
     * Owner (2026-12-18): a group's own order is called Custom, for TV and for Radio alike. Every order's name is in
     * every language: the names are looked up when the list of orders is shown, so nothing else would miss one.
     */
    @Test
    public void theGroupsOwnOrderIsCalledCustom() {
        assertEquals("Custom", GroupSort.label(GroupSort.OWN, false));
        assertEquals("Custom", GroupSort.label(GroupSort.OWN, true));
        assertEquals("an order nobody knows is the group's own", "Custom", GroupSort.label(GroupSort.of("newest"), false));
        List<String> missing = new ArrayList<>();
        for (String sort : GroupSort.ALL) {
            for (boolean radio : new boolean[]{false, true}) {
                String name = GroupSort.label(sort, radio);
                String[] said = I18n.T.get(name);
                for (int i = 0; i < I18n.COLUMNS.length; i++) {
                    if (said == null || i >= said.length || said[i] == null || said[i].trim().isEmpty()) missing.add(name + " in " + I18n.COLUMNS[i]);
                }
            }
        }
        assertEquals("orders with no name in a language", "[]", missing.toString());
        assertEquals("Benutzerdefiniert", I18n.T.get("Custom")[Arrays.asList(I18n.COLUMNS).indexOf("de")]);
        assertEquals("the old name is still among the texts", null, I18n.T.get("Your own order"));
    }

    @Test
    public void theOrderIsChosenForOneGroupAndSavedWithIt() throws Exception {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        ChannelGroups groups = new ChannelGroups(prefs, "Favorites");
        assertTrue(groups.add("News", false));
        assertTrue(groups.add("Sports", false));
        assertTrue(groups.add("News", true)); // Radio's group of the same name
        for (String name : new String[]{"Oro", "Arte"}) {
            groups.toggle("News", tv(name), -1);
            groups.toggle("Sports", tv(name), -1);
        }
        assertEquals(GroupSort.OWN, groups.sort("News", false));

        assertTrue(groups.setSort("News", false, GroupSort.A_TO_Z));
        assertEquals(GroupSort.A_TO_Z, groups.sort("News", false));
        assertEquals("another group keeps its own", GroupSort.OWN, groups.sort("Sports", false));
        assertEquals("Radio's group of that name too", GroupSort.OWN, groups.sort("News", true));

        // Chosen again: nothing changed, nothing saved.
        int writes = prefs.writes;
        assertFalse(groups.setSort("News", false, GroupSort.A_TO_Z));
        assertEquals(writes, prefs.writes);

        // Saved with the group, and only where it isn't the group's own order.
        JSONArray saved = new JSONArray(prefs.getString("groups", ""));
        assertEquals("az", saved.getJSONObject(0).getString("sort"));
        assertFalse(saved.getJSONObject(1).has("sort"));
        ChannelGroups.validateBackup(saved); // a backup with it is taken
        ChannelGroups again = new ChannelGroups(prefs, "Favorites");
        assertEquals(GroupSort.A_TO_Z, again.sort("News", false));
        assertEquals(GroupSort.OWN, again.sort("Sports", false));

        // It stays with the group under another name, and the group's own order is still there underneath.
        assertTrue(again.rename("News", "World", false));
        assertEquals(GroupSort.A_TO_Z, again.sort("World", false));
        assertEquals(Arrays.asList("Oro", "Arte"), Fakes.names(again.list("World", false)));

        // An order a newer version saved, which this one doesn't know: the group's own.
        saved.getJSONObject(1).put("sort", "by-colour");
        prefs.edit().putString("groups", saved.toString()).commit();
        assertEquals(GroupSort.OWN, new ChannelGroups(prefs, "Favorites").sort("Sports", false));
        assertEquals("no group of that name", GroupSort.OWN, groups.sort("Nothing", false));
    }

    @Test
    public void movingAnEntryChangesTheGroupsOwnOrder() throws Exception {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        ChannelGroups groups = new ChannelGroups(prefs, "Favorites");
        groups.add("News", false);
        String one = "https://tv.example/two-1", two = "https://tv.example/two-2";
        Channel streams = Fakes.channel("two", "Two", one, two);
        groups.toggle("News", tv("Oro"), -1);
        groups.toggle("News", streams, 0);
        groups.toggle("News", tv("Arte"), -1);
        groups.toggle("News", streams, 1);
        List<Channel> list = groups.list("News", false);
        assertEquals(Arrays.asList("Oro", "Two", "Arte", "Two"), Fakes.names(list));

        // The last one (the channel's second stream) goes to the top.
        List<Channel> moved = new ArrayList<>(list);
        moved.add(0, moved.remove(3));
        assertTrue(groups.reorder("News", false, moved));
        List<Channel> now = new ChannelGroups(prefs, "Favorites").list("News", false);
        assertEquals(Arrays.asList("Two", "Oro", "Two", "Arte"), Fakes.names(now));
        assertEquals("each entry is still tied to its stream", two, now.get(0).groupStreamUrl());
        assertEquals(one, now.get(2).groupStreamUrl());

        // The same order again: nothing changed, nothing saved.
        int writes = prefs.writes;
        assertFalse(groups.reorder("News", false, moved));
        assertEquals(writes, prefs.writes);

        // A list that leaves some out (or names one that isn't in the group) loses nothing.
        assertTrue(groups.reorder("News", false, Arrays.asList(tv("Arte"), tv("Stranger"))));
        assertEquals(Arrays.asList("Arte", "Two", "Oro", "Two"), Fakes.names(groups.list("News", false)));
        assertFalse(groups.reorder("Nothing", false, moved));
    }

    /** Owner, 2026-12-18: a group opens in multi-view only when all of it fits, four at most. */
    @Test
    public void aGroupOpensInMultiViewOnlyWhenAllOfItFits() {
        List<Channel> group = new ArrayList<>();
        group.add(tv("One"));
        assertFalse("nothing in it", MainActivity.fitsMultiView(new ArrayList<>()));
        assertFalse("one stream is no multi-view", MainActivity.fitsMultiView(group));
        Channel twice = Fakes.channel("one", "One", "https://tv.example/One", "https://tv.example/One-2");
        assertTrue("two streams of one channel each have a pane (owner, 2026-12-19)", MainActivity.fitsMultiView(
                Arrays.asList(twice.withStream("https://tv.example/One"), twice.withStream("https://tv.example/One-2"))));
        group.add(tv("Two"));
        assertTrue(MainActivity.fitsMultiView(group));
        group.add(tv("Three"));
        group.add(tv("Four"));
        assertTrue("four panes", MainActivity.fitsMultiView(group));
        group.add(twice.withStream("https://tv.example/One-2"));
        assertFalse("five streams, also of four channels", MainActivity.fitsMultiView(group));
    }
}
