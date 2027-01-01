package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;

/**
 * The stats and the own channels are each kept in a file of their own (2026-12-21 audit): in one file with the
 * settings, Recent and the groups, every channel played and every setting changed wrote them all out again. And what
 * WorldTV held before a backup was restored is never saved over it.
 */
public class StoresTest {
    private static final String STATS = "{\"days\":{\"2026-12-01\":[60000,0]}}";

    private final Fakes.MemoryPrefs main = new Fakes.MemoryPrefs(), stats = new Fakes.MemoryPrefs(), custom = new Fakes.MemoryPrefs();
    private final Stores stores = new Stores(main, stats, custom);

    private static String list(String... ids) throws Exception {
        JSONArray a = new JSONArray();
        for (String id : ids) a.put(new JSONObject(Fakes.channel(id, id.toUpperCase(), "https://tv.example/" + id).toJson().toString()));
        return a.toString();
    }

    @Test
    public void whatAnOlderVersionKeptInTheMainFileMovesToFilesOfItsOwn() throws Exception {
        String own = list("mine");
        main.edit().putString("stats", STATS).putString("custom", own).putString("set_lang", "fr").putString("recents", "[]").apply();

        stores.moveOut();

        assertEquals(STATS, stats.getString("stats", null));
        assertEquals(own, custom.getString("custom", null));
        assertFalse("the stats are still in the main file", main.contains("stats"));
        assertFalse("the own channels are still in the main file", main.contains("custom"));
        assertEquals("fr", main.getString("set_lang", null));
        assertTrue(main.contains("recents"));
        assertFalse(stats.contains("custom"));
        assertFalse(custom.contains("stats"));
        // What reads them finds them there.
        assertEquals(1, new Customs(stores.custom).list(false).size());
        assertEquals(60_000L, new Stats(stores.stats).dayTotal("2026-12-01"));

        // And the next start finds nothing to move, and writes nothing.
        int[] writes = {main.writes, stats.writes, custom.writes};
        stores.moveOut();
        assertEquals(writes[0], main.writes);
        assertEquals(writes[1], stats.writes);
        assertEquals(writes[2], custom.writes);
    }

    @Test
    public void whatCouldNotBeWrittenToItsOwnFileStaysInTheMainOne() throws Exception {
        main.edit().putString("stats", STATS).putString("custom", list("mine")).apply();
        stats.failCommit = true; // storage is full, say

        stores.moveOut();

        assertEquals("the stats were taken out though they aren't safe elsewhere", STATS, main.getString("stats", null));
        assertFalse("the own channels, which were written, stayed too", main.contains("custom"));
    }

    @Test
    public void aFileOfItsOwnIsNewerThanWhatTheMainFileStillHas() {
        String newer = "{\"days\":{\"2026-12-20\":[120000,0]}}";
        stats.edit().putString("stats", newer).apply();
        main.edit().putString("stats", STATS).apply(); // left behind, as after a move cut short

        stores.moveOut();

        assertEquals(newer, stats.getString("stats", null));
        assertFalse(main.contains("stats"));
    }

    /** All in one file, as the tests keep it, there is nothing to move: nothing is taken out. */
    @Test
    public void oneFileForAllKeepsEverythingInIt() {
        Fakes.MemoryPrefs all = new Fakes.MemoryPrefs();
        all.edit().putString("stats", STATS).apply();
        new Stores(all).moveOut();
        assertEquals(STATS, all.getString("stats", null));
    }

    @Test
    public void aChannelPlayedOrASettingChangedLeavesTheLargeFilesAlone() throws Exception {
        custom.edit().putString("custom", list("mine")).apply();
        Stats st = new Stats(stores.stats);
        Recents recents = new Recents(stores.main);
        int ownWrites = custom.writes, statWrites = stats.writes;

        recents.add(Fakes.channel("a", "A", "https://tv.example/a"));
        main.edit().putString("set_lang", "de").apply();
        assertEquals("the own channels were written again", ownWrites, custom.writes);
        assertEquals("the stats were written again", statWrites, stats.writes);

        int mainWrites = main.writes;
        st.tried(Fakes.channel("a", "A", "https://tv.example/a"));
        st.save();
        assertTrue("the stats weren't saved", stats.contains("stats"));
        assertEquals("saving the stats wrote the settings again", mainWrites, main.writes);
        assertFalse(main.contains("stats"));
    }

    @Test
    public void aBackupHasEveryFilesPartAndARestorePutsEachBackInItsOwn() throws Exception {
        Fakes.MemoryPrefs otherMain = new Fakes.MemoryPrefs(), otherStats = new Fakes.MemoryPrefs(), otherCustom = new Fakes.MemoryPrefs();
        otherMain.edit().putString("set_lang", "fr").putString("recents", list("r")).putString("groups", "[]").apply();
        otherStats.edit().putString("stats", STATS).apply();
        otherCustom.edit().putString("custom", list("mine", "yours")).apply();
        String backup = BackupServer.exportBackup(new Stores(otherMain, otherStats, otherCustom));
        JSONObject read = new JSONObject(backup);
        assertEquals(2, read.getJSONArray("custom").length());
        assertEquals(60_000, read.getJSONObject("stats").getJSONObject("days").getJSONArray("2026-12-01").getInt(0));

        custom.edit().putString("custom", list("old")).apply();
        new BackupRestore(stores, new Stats(stores.stats)).apply(backup);

        assertEquals("fr", main.getString("set_lang", null));
        assertEquals(2, new Customs(custom).list(false).size());
        assertEquals(new JSONObject(STATS).toString(), new JSONObject(stats.getString("stats", "{}")).toString());
        assertFalse("the stats went into the main file", main.contains("stats"));
        assertFalse("the own channels went into the main file", main.contains("custom"));
        assertEquals(1, new Recents(main).list(false, 50).size());
    }

    /**
     * A sync leaves this TV's stats as they are, and WorldTV opens anew after it with what is stored: so what was
     * counted and not yet written is still saved then, or the last minutes watched were lost with every sync.
     */
    @Test
    public void whatWasCountedAndNotYetSavedIsKeptThroughASync() throws Exception {
        Stats held = new Stats(stores.stats);
        held.add(Fakes.channel("a", "A", "https://tv.example/a"), null, null, 5 * Stats.MINUTE);
        assertFalse("saved already: nothing to check", stats.contains("stats"));
        new BackupRestore(stores, held).applySetup(new JSONObject().put("app", "WorldTV")
                .put("settings", new JSONObject().put("set_lang", "fr")).toString());
        held.save(); // as when WorldTV closes to open anew
        assertEquals("fr", main.getString("set_lang", null));
        assertEquals(1, new JSONObject(stats.getString("stats", "{}")).getJSONArray("ch").length());
    }

    @Test
    public void aRestoreThatOneFileRefusesLeavesEveryFileAsItWas() throws Exception {
        main.edit().putString("set_lang", "fr").putString("recents", list("before")).apply();
        stats.edit().putString("stats", STATS).apply();
        custom.edit().putString("custom", list("old")).apply();
        String ownBefore = custom.getString("custom", null), recentBefore = main.getString("recents", null);
        JSONObject backup = new JSONObject().put("app", "WorldTV").put("settings", new JSONObject().put("set_lang", "de"))
                .put("groups", new JSONArray()).put("recents", new JSONArray(list("after"))).put("custom", new JSONArray(list("new", "newer")))
                .put("stats", new JSONObject("{\"days\":{}}"));

        for (Fakes.MemoryPrefs refuses : new Fakes.MemoryPrefs[]{main, stats, custom}) {
            refuses.failCommit = true;
            Recents held = new Recents(main);
            try {
                new BackupRestore(stores, new Stats(stores.stats)).apply(backup.toString());
                fail("the restore went through");
            } catch (IOException expected) {
                // as it should
            }
            refuses.failCommit = false;
            assertEquals("fr", main.getString("set_lang", null));
            assertEquals(recentBefore, main.getString("recents", null));
            assertEquals(STATS, stats.getString("stats", null));
            assertEquals(ownBefore, custom.getString("custom", null));
            // And WorldTV goes on saving what it holds: nothing was restored.
            held.add(Fakes.channel("played", "Played", "https://tv.example/played"));
            assertEquals(2, new Recents(main).list(false, 50).size());
            main.edit().putString("recents", recentBefore).apply();
        }
    }

    /** One that runs out of memory halfway (a setup from another TV, taken on a small one) is undone like one that couldn't be written, and saving goes on. */
    @Test
    public void aRestoreThatRunsOutOfMemoryLeavesEverythingAsItWas() throws Exception {
        main.edit().putString("set_lang", "fr").putString("recents", list("before")).apply();
        custom.edit().putString("custom", list("old")).apply();
        String ownBefore = custom.getString("custom", null), recentBefore = main.getString("recents", null);
        JSONObject backup = new JSONObject().put("app", "WorldTV").put("settings", new JSONObject().put("set_lang", "de"))
                .put("groups", new JSONArray()).put("recents", new JSONArray(list("after"))).put("custom", new JSONArray(list("new", "newer")));
        for (int run = 0; run < 3; run++) {
            Fakes.MemoryPrefs runsOut = run == 0 ? main : custom;
            Recents held = new Recents(main);
            Stats counted = new Stats(stores.stats);
            runsOut.noMemory = run < 2;
            runsOut.noMemoryToRead = run == 2; // while it notes what was there, before anything is written (review of 2026-12-31)
            assertFalse("the restore went through", new BackupRestore(stores, counted).applied(backup.toString()));
            runsOut.noMemory = runsOut.noMemoryToRead = false;
            assertEquals("fr", main.getString("set_lang", null));
            assertEquals(recentBefore, main.getString("recents", null));
            assertEquals(ownBefore, custom.getString("custom", null));
            held.add(Fakes.channel("played", "Played", "https://tv.example/played"));
            assertEquals("what is played is no longer saved", 2, new Recents(main).list(false, 50).size());
            main.edit().putString("recents", recentBefore).apply();
            assertTrue("another restore is taken for one already under way", new BackupRestore(stores, counted).applied(backup.toString()));
            main.edit().putString("set_lang", "fr").putString("recents", recentBefore).remove("groups").apply();
            custom.edit().putString("custom", ownBefore).apply();
            for (android.content.SharedPreferences file : stores.files()) PrefWrites.readAnew(file);
        }
    }

    /**
     * A backup is in, and WorldTV opens anew a moment later. Until it has, a channel that starts, a group that
     * changes or an own channel that is added saved the lists held from before, over the ones just restored.
     */
    @Test
    public void whatWasHeldBeforeARestoreIsNeverSavedOverIt() throws Exception {
        main.edit().putString("recents", list("before")).apply();
        custom.edit().putString("custom", list("old")).apply();
        Recents recents = new Recents(main);
        ChannelGroups groups = new ChannelGroups(main, "Favorites");
        Customs customs = new Customs(custom);
        JSONObject backup = new JSONObject().put("app", "WorldTV").put("settings", new JSONObject())
                .put("groups", new JSONArray()).put("recents", new JSONArray(list("restored"))).put("custom", new JSONArray(list("new", "newer")));

        new BackupRestore(stores, new Stats(stores.stats)).apply(backup.toString());
        String recentRestored = main.getString("recents", null), groupsRestored = main.getString("groups", null), ownRestored = custom.getString("custom", null);
        Channel played = Fakes.channel("played", "Played", "https://tv.example/played");
        recents.add(played);
        groups.add("Evening", false);
        customs.addAll(Collections.singletonList(Fakes.channel("added", "Added", "https://tv.example/added")));

        assertEquals("Recent from before the restore was saved over it", recentRestored, main.getString("recents", null));
        assertEquals("the groups from before the restore were saved over it", groupsRestored, main.getString("groups", null));
        assertEquals("the own channels from before the restore were saved over it", ownRestored, custom.getString("custom", null));

        // WorldTV opens anew, reads what was restored, and saves again.
        for (android.content.SharedPreferences file : stores.files()) PrefWrites.readAnew(file);
        Recents anew = new Recents(main);
        anew.add(played);
        assertEquals(2, new Recents(main).list(false, 50).size());
        Customs ownAnew = new Customs(custom);
        ownAnew.addAll(Collections.singletonList(Fakes.channel("added", "Added", "https://tv.example/added")));
        assertEquals(3, new Customs(custom).list(false).size());
    }

    /** A backup of the settings alone restores nothing else: Recent, held as it is, goes on being saved. */
    @Test
    public void aRestoreOfSettingsAloneLeavesTheRestBeingSaved() throws Exception {
        Recents recents = new Recents(main);
        new BackupRestore(stores, new Stats(stores.stats)).apply("{\"app\":\"WorldTV\",\"settings\":{\"set_lang\":\"de\"}}");
        recents.add(Fakes.channel("played", "Played", "https://tv.example/played"));
        assertEquals(1, new Recents(main).list(false, 50).size());
    }
}
