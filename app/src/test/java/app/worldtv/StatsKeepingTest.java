package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Calendar;
import java.util.List;

/** What Stats keeps between starts stays true (found in the code audit of 2026-12-17). */
public class StatsKeepingTest {
    private static final long HOUR = 60 * Stats.MINUTE;

    /** Stats keeps the 300 busiest channels: a channel that failed and never played has no time at all. */
    @Test
    public void whatFailedIsKeptHoweverManyChannelsWerePlayed() {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        Stats st = new Stats(prefs);
        Channel broken = Fakes.channel("broken", "Broken", "https://b.example/1");
        st.tried(broken);
        st.failed(broken);
        // Flicked past, a few seconds each: more channels than Stats keeps.
        for (int i = 0; i < 320; i++) st.add(Fakes.channel("c" + i, "Channel " + i, "https://c.example/" + i), null, null, 3000 + i);
        st.save();
        assertTrue("still skipped after the save", st.recentlyFailed(broken));
        assertTrue("and after a restart", new Stats(prefs).recentlyFailed(broken));

        // The busiest channels are still the ones kept: the 300 with most time, not the 20 with least.
        Stats again = new Stats(prefs);
        for (int i = 0; i < 320; i++) {
            long kept = again.msFor(Fakes.channel("c" + i, "Channel " + i, "https://c.example/" + i).key());
            assertEquals("channel " + i, i < 20 ? 0 : 3000 + i, kept);
        }
    }

    /**
     * With 300 channels of three minutes each, a new one had the least time of all at the next save, was left out,
     * and started from nothing again: it never got into Stats, however long it was watched.
     */
    @Test
    public void aNewChannelAddsUpItsTimeBesideThe300Busiest() {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        Stats st = new Stats(prefs);
        for (int i = 0; i < 300; i++) st.add(Fakes.channel("c" + i, "Channel " + i, "https://c.example/" + i), null, null, 3 * Stats.MINUTE);
        st.save();
        Channel added = Fakes.channel("new", "New", "https://n.example/1");
        for (int half = 1; half <= 120; half++) { // an hour, in half minutes
            st.add(added, null, null, 30_000);
            if (half % 4 == 0) st.save();
            if (half == 4) st = new Stats(prefs); // WorldTV was closed and opened again after two minutes
        }
        assertEquals(HOUR, st.msFor(added.key()));
        assertEquals("and after a restart", HOUR, new Stats(prefs).msFor(added.key()));
    }

    /** Besides the 300 busiest only the 50 played last are kept, in the order they were played in also after a restart. */
    @Test
    public void onlyThe50PlayedLastAreKeptBesideThe300Busiest() throws Exception {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        // A save from before that order was kept: 300 busy channels and nothing that says when they were played.
        JSONArray saved = new JSONArray();
        for (int i = 0; i < 300; i++) {
            saved.put(new JSONObject().put("k", Fakes.channel("c" + i, "Channel " + i, "https://c.example/" + i).key())
                    .put("n", "Channel " + i).put("c", "").put("r", false).put("ms", HOUR));
        }
        prefs.edit().putString("stats", new JSONObject().put("ch", saved).toString()).apply();
        for (int i = 0; i < 80; i++) { // a restart after each one
            Stats st = new Stats(prefs);
            st.add(Fakes.channel("n" + i, "New " + i, "https://n.example/" + i), null, null, 20_000);
            st.save();
        }
        Stats again = new Stats(prefs);
        assertEquals("300 and 50", 350, again.count(false));
        for (int i = 0; i < 80; i++) {
            assertEquals("new " + i, i < 30 ? 0 : 20_000, again.msFor(Fakes.channel("n" + i, "New " + i, "https://n.example/" + i).key()));
        }
        assertEquals(HOUR, again.msFor(Fakes.channel("c0", "Channel 0", "https://c.example/0").key()));
    }

    /** A stream last played years ago keeps its time, but it isn't this year's. */
    @Test
    public void aStreamPlayedYearsAgoIsntCountedAsThisYears() throws Exception {
        int year = Calendar.getInstance().get(Calendar.YEAR);
        Channel two = Fakes.channel("two", "Two", "https://x.example/1", "https://x.example/2");
        JSONObject old = new JSONObject().put(String.valueOf(year - 3), 5 * HOUR);
        JSONObject stream = new JSONObject().put("u", "https://x.example/1").put("n", "First").put("ms", 5 * HOUR).put("y", old);
        JSONObject channel = new JSONObject().put("k", two.key()).put("n", "Two").put("c", "").put("r", false).put("ms", 5 * HOUR)
                .put("y", old).put("s", new JSONArray().put(stream));
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        prefs.edit().putString("stats", new JSONObject().put("ch", new JSONArray().put(channel))
                .put("lifetime", new JSONArray().put(5 * HOUR).put(0)).toString()).apply();

        Stats st = new Stats(prefs);
        assertTrue("nothing this year", st.plays(false, year, 5).isEmpty());
        st.tried(Fakes.channel("other", "Other", "https://o.example/1")); // something to save
        st.save();
        Stats again = new Stats(prefs);
        assertTrue("nor after a save and a restart", again.plays(false, year, 5).isEmpty());
        List<Stats.Play> ever = again.plays(false, 0, 5);
        assertEquals("its time is kept", 1, ever.size());
        assertEquals(5 * HOUR, ever.get(0).ms);
    }

    /** A save from before streams had years: their time is put in this year, as it always was. */
    @Test
    public void aStreamFromASaveWithoutYearsCountsForThisYear() throws Exception {
        int year = Calendar.getInstance().get(Calendar.YEAR);
        Channel two = Fakes.channel("two", "Two", "https://x.example/1", "https://x.example/2");
        JSONObject stream = new JSONObject().put("u", "https://x.example/1").put("n", "First").put("ms", 2 * HOUR);
        JSONObject channel = new JSONObject().put("k", two.key()).put("n", "Two").put("c", "").put("r", false).put("ms", 2 * HOUR)
                .put("y", new JSONObject().put(String.valueOf(year), 2 * HOUR)).put("s", new JSONArray().put(stream));
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        prefs.edit().putString("stats", new JSONObject().put("ch", new JSONArray().put(channel)).toString()).apply();
        List<Stats.Play> plays = new Stats(prefs).plays(false, year, 5);
        assertEquals(1, plays.size());
        assertEquals(2 * HOUR, plays.get(0).ms);
        // The stream's own time, not the channel's with no stream to go with it.
        assertEquals("https://x.example/1", plays.get(0).url);
    }

    /** In multi-view every pane's time is its channel's, but only one pane's is time tuned in. */
    @Test
    public void multiViewDoesntAddToTheTotalAfterARestart() {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        Stats st = new Stats(prefs);
        st.add(Fakes.channel("a", "A", "https://a.example/1"), null, null, HOUR, true);
        for (String other : new String[]{"b", "c", "d"}) {
            st.add(Fakes.channel(other, other, "https://" + other + ".example/1"), null, null, HOUR, false);
        }
        assertEquals(HOUR, st.total(false));
        st.save();
        assertEquals("the same hour after a restart", HOUR, new Stats(prefs).total(false));
    }

    /** A save from before totals were kept: the channels' times are all there is to go by. */
    @Test
    public void aSaveWithoutATotalTakesItFromItsChannels() throws Exception {
        JSONObject channel = new JSONObject().put("k", Fakes.channel("a", "A", "https://a.example/1").key()).put("n", "A")
                .put("c", "").put("r", false).put("ms", 3 * HOUR);
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        prefs.edit().putString("stats", new JSONObject().put("ch", new JSONArray().put(channel)).toString()).apply();
        assertEquals(3 * HOUR, new Stats(prefs).total(false));
    }

    /**
     * A failure noted while the TV's clock was ahead (dated in the future now) kept its channel skipped and hidden
     * until the clock caught up with it. It no longer counts; one from an hour ago still does.
     */
    @Test
    public void aFailureDatedInTheFutureIsntSkippedForEver() throws Exception {
        long now = System.currentTimeMillis();
        Channel ahead = Fakes.channel("ahead", "Ahead", "https://x.example/a"), lately = Fakes.channel("lately", "Lately", "https://x.example/l");
        JSONArray saved = new JSONArray();
        long[] failedAt = {now + 400L * 24 * HOUR, now - HOUR};
        Channel[] channels = {ahead, lately};
        for (int i = 0; i < channels.length; i++) {
            saved.put(new JSONObject().put("k", channels[i].key()).put("n", channels[i].name).put("c", "").put("r", false)
                    .put("ms", HOUR).put("fs", 1).put("lf", failedAt[i]));
        }
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        prefs.edit().putString("stats", new JSONObject().put("ch", saved).toString()).apply();
        Stats st = new Stats(prefs);
        assertTrue("one that failed an hour ago", st.recentlyFailed(lately));
        assertFalse("one that failed a year from now", st.recentlyFailed(ahead));
    }

    /** "Failed 1 of 2 tries": the play before the failure counts, also when it was the stream's first. */
    @Test
    public void aStreamsFirstPlayCountsAsATry() {
        Stats st = new Stats(new Fakes.MemoryPrefs());
        Channel two = Fakes.channel("two", "Two", "https://x.example/1", "https://x.example/2");
        st.tried(two);
        st.worked(two, 0);
        st.tried(two);
        st.streamFailed(two, 0, "First");
        Fakes.Failed f = null;
        for (Fakes.Failed x : Fakes.failed(st)) if (x.stream != null) f = x;
        assertNotNull("the stream isn't listed as failing", f);
        assertEquals(1, f.fails);
        assertEquals(2, f.tries);
    }
}
