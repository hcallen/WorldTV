package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A setup that moves between versions and TVs (release review of 2026-12-29): own channels saved under two ids come
 * together without leaving anything twice, a sync leaves what is being watched counted, and a playlist added again
 * changes nothing.
 */
public class SetupTransferTest {
    private static final String LINK = "https://own.example/live", OTHER = "https://own.example/other";

    private final Fakes.MemoryPrefs main = new Fakes.MemoryPrefs(), stats = new Fakes.MemoryPrefs(), custom = new Fakes.MemoryPrefs();
    private final Stores stores = new Stores(main, stats, custom);

    // ---- own channels saved under two ids

    /** The same link as a backup of another make named it, and as WorldTV does. */
    private static Channel odd(boolean radio) {
        Channel c = new Channel(radio, "old-id", "Harbour");
        c.sources.add(new Channel.Source(LINK, null, null, null, null, false));
        return c;
    }

    private static Channel usual(boolean radio) {
        return Customs.make(radio, "Harbour", LINK, null);
    }

    private static JSONArray stored(Channel... channels) throws Exception {
        JSONArray a = new JSONArray();
        for (Channel c : channels) a.put(c.toJsonWithStream());
        return new JSONArray(a.toString());
    }

    /** What 2026.12.14 stored: the own channel under both ids, alone and in groups of one name in TV and Radio. */
    private static JSONObject older() throws Exception {
        Channel two = Fakes.channel("two", "Two streams", "https://tv.example/1", "https://tv.example/2");
        JSONArray groups = new JSONArray();
        for (boolean radio : new boolean[]{false, true}) {
            JSONArray in = radio ? stored(usual(true), Fakes.station("s"), odd(true))
                    : stored(odd(false), two.withStream("https://tv.example/1"), usual(false), two.withStream("https://tv.example/2"), Customs.make(false, "Pier", OTHER, null));
            groups.put(new JSONObject().put("name", "Mine").put("radio", radio).put("channels", in));
        }
        return new JSONObject().put("app", "WorldTV").put("version", 1).put("settings", new JSONObject())
                .put("groups", groups)
                .put("custom", stored(odd(false), usual(false), odd(true), usual(true), Customs.make(false, "Pier", OTHER, null)))
                .put("recents", stored(usual(false), two, odd(false), odd(true), usual(true)));
    }

    /** Radio or TV, name and tied stream of each entry, in order: what a list on disk holds. */
    private static List<String> entries(JSONArray list) throws Exception {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.getJSONObject(i);
            out.add((o.getBoolean("radio") ? "radio " : "tv ") + o.getString("name") + (o.has("stream") ? " " + o.getString("stream") : ""));
        }
        return out;
    }

    private static final List<String> TV_GROUP = Arrays.asList("tv Harbour", "tv Two streams https://tv.example/1", "tv Two streams https://tv.example/2", "tv Pier");
    private static final List<String> RADIO_GROUP = Arrays.asList("radio Harbour", "radio FM s");
    private static final List<String> OWN = Arrays.asList("tv Harbour", "radio Harbour", "tv Pier");
    private static final List<String> RECENT = Arrays.asList("tv Harbour", "tv Two streams", "radio Harbour");

    /** Each entry is there once, in its place, and what is exported goes in elsewhere, twice over. */
    private static void holdsEachOnce(Stores on, boolean played) throws Exception {
        String before = null;
        for (int time = 0; time < 3; time++) {
            JSONArray groups = new JSONArray(on.main.getString("groups", ""));
            assertEquals(TV_GROUP, entries(groups.getJSONObject(0).getJSONArray("channels")));
            assertEquals(RADIO_GROUP, entries(groups.getJSONObject(1).getJSONArray("channels")));
            assertEquals(OWN, entries(new JSONArray(on.custom.getString("custom", ""))));
            if (played) assertEquals(RECENT, entries(new JSONArray(on.main.getString("recents", ""))));
            assertEquals(4, new ChannelGroups(on.main, "Favorites").list("Mine", false).size());
            assertEquals(2, new Customs(on.custom).list(false).size());

            String sent = played ? BackupServer.exportBackup(on) : BackupServer.exportSetup(on);
            if (before != null) assertEquals("it changed on the way", before, sent);
            before = sent;
            Stores next = new Stores(new Fakes.MemoryPrefs(), new Fakes.MemoryPrefs(), new Fakes.MemoryPrefs());
            BackupRestore restore = new BackupRestore(next, new Stats(next.stats));
            if (played) restore.apply(sent);
            else restore.applySetup(sent);
            on = next;
        }
    }

    @Test
    public void anUpgradeLeavesAnOwnChannelOfTwoIdsOnce() throws Exception {
        JSONObject older = older();
        main.edit().putString("groups", older.get("groups").toString()).putString("recents", older.get("recents").toString()).apply();
        custom.edit().putString("custom", older.get("custom").toString()).apply();
        Customs.fixStored(custom, main, new Fakes.MemoryPrefs(), stats);
        holdsEachOnce(stores, true);
    }

    @Test
    public void aRestoredBackupLeavesAnOwnChannelOfTwoIdsOnce() throws Exception {
        new BackupRestore(stores, new Stats(stats)).apply(older().toString());
        holdsEachOnce(stores, true);
    }

    @Test
    public void aSyncLeavesAnOwnChannelOfTwoIdsOnce() throws Exception {
        new BackupRestore(stores, new Stats(stats)).applySetup(older().toString());
        assertFalse("Recent isn't synced", main.contains("recents"));
        holdsEachOnce(stores, false);
    }

    /** A backup that holds the same entry twice already (made after such an upgrade) is taken, and cleaned. */
    @Test
    public void aBackupThatHoldsAnEntryTwiceIsCleaned() throws Exception {
        String twice = older().toString().replace("\"old-id\"", "\"" + Customs.streamId(LINK) + "\"");
        assertFalse(twice.contains("old-id"));
        new BackupRestore(stores, new Stats(stats)).apply(twice);
        holdsEachOnce(stores, true);
    }

    // ---- their stats

    private static final String A = "https://own.example/a", B = "https://own.example/b";

    /** 60 s on its first stream, watched {@code views} times; {@code failed} says whether that failed the last time, just now. */
    private static JSONObject times(String id, int views, boolean failed, long lastFail) throws Exception {
        Channel c = Fakes.channel(id, "Harbour", A, B);
        JSONObject stream = new JSONObject().put("u", A).put("n", "Harbour").put("ms", 60_000).put("y", new JSONObject().put("2026", 60_000))
                .put("o", 2).put("v", views).put("f", 3).put("x", failed).put("lf", lastFail);
        return new JSONObject().put("k", c.key()).put("n", "Harbour").put("c", "GR").put("r", false).put("ms", 60_000)
                .put("j", c.toJson().toString()).put("y", new JSONObject().put("2026", 60_000)).put("s", new JSONArray().put(stream))
                .put("t", 5).put("v", views).put("f", 1).put("fs", failed ? 1 : 0).put("lf", lastFail);
    }

    private static void addedUpOnce(Stats read, boolean failing, long lastFail) {
        assertEquals(1, read.entries.size());
        Stats.Entry e = read.entries.values().iterator().next();
        Stats.Stream s = e.streams.get(A);
        assertEquals("the channel's times watched", 3, e.views);
        assertEquals("the stream's", 3, s.views);
        assertEquals("how often it played", 4, s.works);
        assertEquals("how often it didn't", 6, s.fails);
        assertEquals("the stream failed the last time", failing, s.failing);
        assertEquals(lastFail, s.lastFail);
        assertEquals("the channel failed the last time", failing ? 1 : 0, e.failStreak);
        assertEquals(lastFail, e.lastFail);
        assertEquals(120_000, s.ms);
        assertEquals(120_000, e.ms);
        assertEquals("on the globe", 120_000L, read.topCountries(5).get(0).getValue().longValue());
        assertEquals("time tuned in", 120_000, read.total(false));
    }

    @Test
    public void countsAndFailuresOfTwoIdsComeTogetherInEitherOrder() throws Exception {
        long now = System.currentTimeMillis(), earlier = now - Stats.DAY;
        for (boolean failedLast : new boolean[]{true, false}) {
            JSONObject last = times("old-id", 1, failedLast, now), first = times(Customs.streamId(A), 2, !failedLast, earlier);
            for (boolean lastAhead : new boolean[]{true, false}) {
                for (boolean totals : new boolean[]{true, false}) { // the oldest saves had none
                    JSONObject saved = new JSONObject().put("ch", lastAhead ? new JSONArray().put(last).put(first) : new JSONArray().put(first).put(last));
                    if (totals) saved.put("lifetime", new JSONArray().put(120_000).put(0));
                    JSONArray own = stored(Fakes.channel("old-id", "Harbour", A, B));
                    for (boolean upgrade : new boolean[]{true, false}) {
                        Stores on = new Stores(new Fakes.MemoryPrefs());
                        if (upgrade) {
                            on.main.edit().putString("custom", own.toString()).putString("stats", saved.toString()).apply();
                            Customs.fixStored(on.custom, on.main);
                        } else {
                            new BackupRestore(on, new Stats(on.stats)).apply(new JSONObject().put("app", "WorldTV").put("custom", own).put("stats", saved).toString());
                            PrefWrites.readAnew(on.stats);
                        }
                        Stats read = new Stats(on.stats);
                        addedUpOnce(read, failedLast, now);
                        read.countView(Fakes.channel(Customs.streamId(A), "Harbour", A, B), null, 0); // something to save
                        read.save();
                        assertEquals(1, new JSONObject(on.stats.getString("stats", "")).getJSONArray("ch").length());
                        addedUpOnce(new Stats(on.stats), failedLast, now);
                    }
                }
            }
        }
    }

    /** One that failed under its old id, and under the one it has now failed before that and has played since, works. */
    @Test
    public void whatPlayedLastUnderEitherIdWorks() throws Exception {
        long now = System.currentTimeMillis();
        for (boolean oldFirst : new boolean[]{true, false}) {
            for (boolean oldPlayedLast : new boolean[]{true, false}) {
                JSONObject old = times("old-id", 1, true, now - 2 * Stats.DAY).put("p", oldPlayedLast ? 9 : 4),
                        current = times(Customs.streamId(A), 2, false, now - 3 * Stats.DAY).put("p", 7);
                Stores on = new Stores(new Fakes.MemoryPrefs());
                on.main.edit().putString("custom", stored(Fakes.channel("old-id", "Harbour", A, B)).toString())
                        .putString("stats", new JSONObject().put("ch", oldFirst ? new JSONArray().put(old).put(current) : new JSONArray().put(current).put(old)).toString()).apply();
                Customs.fixStored(on.custom, on.main);
                addedUpOnce(new Stats(on.stats), oldPlayedLast, now - 2 * Stats.DAY);
            }
        }
    }

    // ---- a sync while something plays

    private static final Channel PLAYING = Fakes.channel("a", "A", "https://tv.example/a");

    private static String setup() throws Exception {
        return new JSONObject().put("app", "WorldTV").put("settings", new JSONObject().put("set_lang", "fr"))
                .put("groups", new JSONArray()).put("custom", new JSONArray()).toString();
    }

    private interface Taking {
        void take(BackupRestore restore) throws Exception;
    }

    /** What was watched since the last note, over a setup that comes in, is there when WorldTV opens anew. */
    private void keepsWhatPlays(Taking taking) throws Exception {
        Fakes.MemoryPrefs on = Fakes.website(new Fakes.MemoryPrefs());
        Stats before = new Stats(on);
        before.add(PLAYING, null, null, 5 * Stats.MINUTE);
        before.save();
        Stats held = new Stats(on);
        PlayCounter pane = new PlayCounter();
        pane.record(held, 1_000, PLAYING, null, null, true);
        taking.take(new BackupRestore(on, held));
        assertEquals("the setup is in", "fr", on.getString("set_lang", ""));
        // As WorldTV closes: what played until now, and what came over the network.
        pane.record(held, 21_000, null, null, null, true);
        held.addBytes(false, 7_000);
        held.save();

        Stats anew = new Stats(on);
        assertEquals(5 * Stats.MINUTE + 20_000, anew.msFor(PLAYING.key()));
        assertEquals(5 * Stats.MINUTE + 20_000, anew.total(false));
        assertEquals(1, anew.timesWatched(PLAYING));
        assertEquals(7_000, anew.totalBytes(false));
    }

    @Test
    public void aSyncChosenOnTheTvKeepsWhatPlays() throws Exception {
        keepsWhatPlays(restore -> assertTrue(restore.appliedSetup(setup())));
    }

    /** A TV on which Allow is chosen at once. */
    private static final BackupServer.SyncHost ALLOWS = new BackupServer.SyncHost() {
        @Override public List<TvSync.Peer> findTvs() { return Collections.emptyList(); }
        @Override public boolean prepareCopy() { return true; }
        @Override public String name() { return "Den"; }
        @Override public String model() { return "Model"; }
        @Override public String version() { return "1.0"; }
        @Override public void ask(TvSync.Question q) { q.settle(true); }
        @Override public void dismiss(TvSync.Question q) { }
    };

    @Test
    public void aSetupAnotherTvSendsKeepsWhatPlays() throws Exception {
        keepsWhatPlays(restore -> {
            BackupServer server = new BackupServer(new Fakes.MemoryPrefs(), restore, ALLOWS, null);
            TvSync.Peer peer = new TvSync.Peer();
            peer.name = "Den";
            peer.ip = "127.0.0.1";
            peer.port = server.start(0);
            try {
                assertEquals(TvSync.Result.DONE, new TvSync.Call().send(peer, "Me", new JSONObject(setup())));
            } finally {
                server.stop();
            }
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    public void aCopyStartedOnTheWebsiteKeepsWhatPlays() throws Exception {
        keepsWhatPlays(restore -> {
            BackupServer server = new BackupServer(new Fakes.MemoryPrefs(), restore, ALLOWS, null);
            java.lang.reflect.Field copying = BackupServer.class.getDeclaredField("copying");
            copying.setAccessible(true);
            server.start(0);
            try {
                TvSync.Call call = new TvSync.Call();
                call.backup = setup();
                ((AtomicReference<TvSync.Call>) copying.get(server)).set(call); // as while the other TV is asked
                assertEquals("done", server.copied(call, false, TvSync.Result.DONE));
            } finally {
                server.stop();
            }
        });
    }

    /** The setup comes in on another thread than the one that counts, which goes on meanwhile. */
    @Test
    public void channelsCountedWhileASetupComesInNeitherStopItNorAreLost() throws Exception {
        for (int round = 0; round < 40; round++) {
            Fakes.MemoryPrefs on = new Fakes.MemoryPrefs();
            Stats held = new Stats(on);
            int added = 0;
            for (; added < 300; added++) held.add(Fakes.channel("c" + added, "C", "https://tv.example/" + added), null, null, 1_000);
            BackupRestore restore = new BackupRestore(on, held);
            AtomicReference<Throwable> wrong = new AtomicReference<>();
            AtomicBoolean done = new AtomicBoolean();
            String setup = setup();
            Thread receiving = new Thread(() -> {
                try {
                    restore.applySetup(setup);
                } catch (Throwable e) {
                    wrong.set(e);
                }
                done.set(true);
            });
            receiving.start();
            while (!done.get() && added < 100_000) {
                held.add(Fakes.channel("c" + added, "C", "https://tv.example/" + added), null, null, 1_000);
                added++;
            }
            receiving.join(30_000);
            assertNull("round " + round + ": " + wrong.get(), wrong.get());
            assertEquals("fr", on.getString("set_lang", ""));
            held.save();
            assertEquals("round " + round, added * 1_000L, new Stats(on).total(false));
        }
    }

    /** A backup holds stats of its own: what was counted here before never goes over them, and no sync comes between. */
    @Test
    public void aBackupsStatsStayAndNothingElseComesInUntilWorldTvOpensAnew() throws Exception {
        Stats held = new Stats(stats);
        held.add(PLAYING, null, null, Stats.MINUTE);
        BackupRestore restore = new BackupRestore(stores, held);
        restore.apply("{\"app\":\"WorldTV\",\"settings\":{\"set_lang\":\"de\"},\"stats\":{\"lifetime\":[7000,0]}}");
        held.add(PLAYING, null, null, Stats.MINUTE);
        held.save();
        assertEquals(7_000, new Stats(stats).total(false));
        assertFalse("a sync came in over it", restore.appliedSetup(setup()));
        assertEquals("de", main.getString("set_lang", ""));
    }

    // ---- a playlist added again

    private static List<Channel> playlist(int many, String firstName) {
        StringBuilder text = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < many; i++) {
            text.append("#EXTINF:-1 tvg-logo=\"https://tv.example/").append(i).append(".png\" group-title=\"News;Talk\",")
                    .append(i == 0 ? firstName : "Channel " + i).append("\nhttps://tv.example/").append(i).append('\n');
        }
        return Customs.parsePlaylist(false, "", "", text.toString());
    }

    @Test
    public void aPlaylistAddedAgainSavesNothingAndARenameCountsAsOne() {
        assertEquals(200, new Customs(custom).addAll(playlist(200, "One")).size());
        Customs own = new Customs(custom); // as read from the disk
        int writes = custom.writes;
        for (int i = 0; i < 10; i++) assertEquals(0, own.addAll(playlist(200, "One")).size());
        assertEquals("saved though nothing changed", writes, custom.writes);

        assertEquals(Collections.singletonList("Renamed"), Fakes.names(own.addAll(playlist(200, "Renamed"))));
        assertEquals(writes + 1, custom.writes);
        assertEquals(200, new Customs(custom).list(false).size());
        assertTrue(Fakes.names(new Customs(custom).list(false)).contains("Renamed"));
    }

    /** One link under two names: the last counts, and adding the same again is no change either. */
    @Test
    public void aLinkListedTwiceIsOneChannel() {
        Customs own = new Customs(custom);
        List<Channel> twice = Arrays.asList(Customs.make(false, "First", LINK, null), Customs.make(false, "Second", LINK, null));
        assertEquals(Collections.singletonList("Second"), Fakes.names(own.addAll(twice)));
        assertEquals(0, own.addAll(twice).size());
        assertEquals(Collections.singletonList("Second"), Fakes.names(new Customs(custom).list(false)));
    }

    /** What the website is told: how many changed, and the name of the one that did, not of the playlist's first. */
    @Test
    @SuppressWarnings("unchecked")
    public void theWebsiteIsToldWhatChanged() throws Exception {
        Fakes.MemoryPrefs on = Fakes.website(new Fakes.MemoryPrefs());
        Customs own = new Customs(custom);
        BackupServer server = new BackupServer(on, new BackupRestore(on, new Stats(on)), null, null);
        server.site = (BackupServer.Site) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{BackupServer.Site.class},
                (proxy, method, args) -> method.getName().equals("add") ? own.addAll((List<Channel>) args[1])
                        : method.getName().equals("revisions") ? new BackupServer.Revisions(1) : null);
        int port = server.start(0);
        try {
            String list = "#EXTM3U\n#EXTINF:-1,One\nhttps://tv.example/1\n#EXTINF:-1,Two\nhttps://tv.example/2\n";
            assertEquals(2, add(port, list).getInt("added"));
            JSONObject again = add(port, list);
            assertTrue(again.getBoolean("ok"));
            assertEquals(0, again.getInt("added"));
            JSONObject renamed = add(port, list.replace("Two", "Second"));
            assertEquals(1, renamed.getInt("added"));
            assertEquals("Second", renamed.getString("name"));
        } finally {
            server.stop();
        }
    }

    private static JSONObject add(int port, String playlist) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + "/worldtv/channels/add").openConnection();
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("X-WorldTV-Page", "1");
        try (OutputStream out = c.getOutputStream()) {
            out.write(new JSONObject().put("playlist", playlist).toString().getBytes(StandardCharsets.UTF_8));
        }
        assertEquals(200, c.getResponseCode());
        return new JSONObject(new String(Util.readStart(c.getInputStream(), 100_000), StandardCharsets.UTF_8));
    }
}
