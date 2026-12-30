package app.worldtv;

import org.json.JSONException;
import org.junit.Test;

import static org.junit.Assert.*;

public class GroupBackupTest {
    @Test public void damagedGroupsDoNotReplaceExistingSetup() throws Exception {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        new ChannelGroups(prefs, "Favorites").add("Original", false);
        prefs.edit().putString("set_example", "keep").apply();
        BackupRestore restore = new BackupRestore(prefs, new Stats(prefs));
        for (String groups : new String[]{
                "[{}]", "[{'name':'News'}]", "[{'name':'  ','channels':[]}]",
                "[{'name':'News','channels':[]},{'name':' news ','channels':[]}]",
                "[{'name':'News','channels':[null]}]",
                "[{'name':'News','channels':[{'id':'a','name':'A','sources':[{}]}]}]"}) {
            String backup = "{'app':'WorldTV','settings':{},'groups':" + groups + "}";
            assertThrows(groups, JSONException.class, () -> restore.apply(backup));
            assertEquals("keep", prefs.getString("set_example", ""));
            assertEquals(java.util.Collections.singletonList("Original"),
                    new ChannelGroups(prefs, "Favorites").names(false));
        }
    }

    /**
     * A backup's own channels and its Recent are checked as its groups are: each with an id, a name and an address
     * for every stream, an own channel with a link. One that isn't refuses the whole backup, and what is on the TV
     * stays (found 2026-12-26: anything that was an object passed, and was dropped without a word afterwards).
     */
    @Test public void damagedOwnChannelsOrRecentDoNotReplaceExistingSetup() throws Exception {
        Fakes.MemoryPrefs prefs = new Fakes.MemoryPrefs();
        String mine = "[" + Fakes.channel("mine", "Mine", "https://tv.example/mine").toJson() + "]";
        prefs.edit().putString("set_example", "keep").putString("custom", mine).putString("recents", mine).apply();
        BackupRestore restore = new BackupRestore(prefs, new Stats(prefs));
        String good = "{'id':'a','name':'A','sources':[{'url':'https://tv.example/a'}]}";
        for (String list : new String[]{"[{}]", "[null]", "[{'id':'a'}]", "[{'id':'a','name':'A'}]", "[{'id':'a','name':' ','sources':[]}]",
                "[{'id':'a','name':'A','sources':{}}]", "[" + good + ",{'id':'b','name':'B','sources':[{}]}]"}) {
            for (String key : new String[]{"custom", "recents"}) {
                String backup = "{'app':'WorldTV','settings':{'set_example':'new'},'" + key + "':" + list + "}";
                assertThrows(key + " " + list, JSONException.class, () -> restore.apply(backup));
                assertEquals("keep", prefs.getString("set_example", ""));
                assertEquals(mine, prefs.getString(key, ""));
            }
        }
        // An own channel is its link; Recent may hold one whose streams are all gone (as a group may).
        String empty = "[{'id':'a','name':'A','sources':[]}]";
        assertThrows(JSONException.class, () -> restore.apply("{'app':'WorldTV','custom':" + empty + "}"));
        assertEquals(mine, prefs.getString("custom", ""));
        restore.apply("{'app':'WorldTV','settings':{'set_example':'new'},'custom':[" + good + "],'recents':" + empty + "}");
        assertEquals("new", prefs.getString("set_example", ""));
        assertEquals("A", new org.json.JSONArray(prefs.getString("custom", "")).getJSONObject(0).getString("name")); // its id becomes its link's
        String own = new org.json.JSONArray(prefs.getString("custom", "")).getJSONObject(0).getString("id");
        assertTrue(own, own.startsWith("custom:"));
        assertEquals("the same one in Recent", own, new org.json.JSONArray(prefs.getString("recents", "")).getJSONObject(0).getString("id"));
    }

    @Test public void emptyGroupsAndPlayableChannelsRoundTrip() throws Exception {
        Fakes.MemoryPrefs source = new Fakes.MemoryPrefs();
        ChannelGroups groups = new ChannelGroups(source, "Favorites");
        groups.add("Empty", false);
        groups.add("News", false);
        Channel c = new Channel(false, "a", "Demo");
        c.sources.add(new Channel.Source("https://example.org/live", null, null, null, null, false));
        groups.toggle("News", c, -1);
        Fakes.MemoryPrefs target = new Fakes.MemoryPrefs();
        new BackupRestore(target, new Stats(target)).apply(BackupServer.exportBackup(new Stores(source)));
        ChannelGroups loaded = new ChannelGroups(target, "Favorites");
        assertTrue(loaded.names(false).contains("Empty"));
        assertEquals("Demo", loaded.list("News", false).get(0).name);
    }
}
