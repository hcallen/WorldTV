package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * "Send this TV's setup" from Settings, Sync with another TV, sends its settings, groups and own channels. Found
 * 2026-12-26: since the own channels went to a file of their own (2026.12.5), what the TV sent from its Settings was
 * read from the main file alone, so it held no own channels, and the TV that took it lost its own. What was played
 * (Recent, the stats) is never sent (owner, 2026-12-26). The other TV is a web server on this device here; what it
 * is sent is what is checked.
 */
@RunWith(AndroidJUnit4.class)
public class SyncSetupDeviceTest {
    private static final String OWN = "[{\"id\":\"custom-sync-test\",\"name\":\"Sync test channel\",\"url\":\"http://127.0.0.1:9/a.m3u8\"}]";
    private Runnable putBack;
    private ServerSocket otherTv;
    private ExecutorService workers;
    private final AtomicReference<String> sent = new AtomicReference<>();
    private final java.util.List<String> asked = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    @Before
    public void otherTv() throws IOException {
        Runnable plays = Reach.keepPlays(), own = Reach.keep(Reach.prefs("worldtv_custom"), Stores.CUSTOM);
        putBack = () -> {
            plays.run();
            own.run();
        };
        Reach.startOnTheMenu();
        otherTv = TestServer.start(r -> {
            asked.add(r.path);
            if (r.path.equals(TvSync.OFFER)) sent.set(r.body);
            return TestServer.reply(200, "Content-Type: application/json\r\n", "{\"result\":\"done\"}");
        }, workers = Executors.newCachedThreadPool());
    }

    @After
    public void restore() throws IOException {
        otherTv.close();
        workers.shutdownNow();
        putBack.run();
    }

    @Test
    public void theSetupSentFromSettingsHoldsTheOwnChannelsAndNothingPlayed() throws Exception {
        // As a TV has them: in their own files, with nothing of them in the main one.
        SharedPreferences custom = Reach.prefs("worldtv_custom"), stats = Reach.statsPrefs();
        assertTrue(custom.edit().putString(Stores.CUSTOM, OWN).commit());
        Stats made = new Stats(stats);
        made.add(new Channel(false, "custom-sync-test", "Sync test channel"), null, null, 5 * Stats.MINUTE);
        made.save();
        assertTrue("the stats are in their own file", stats.contains(Stores.STATS));
        assertTrue("and nothing of either in the main one", !Reach.prefs("worldtv").contains(Stores.STATS) && !Reach.prefs("worldtv").contains(Stores.CUSTOM));
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            scenario.onActivity(a -> {
                TvSync.Peer peer = new TvSync.Peer();
                peer.ip = otherTv.getInetAddress().getHostAddress(); // the loopback address, whichever kind Android gives
                peer.port = otherTv.getLocalPort();
                peer.name = "Other TV";
                a.startSync(peer, true, new TextView(a));
            });
            assertTrue("nothing was sent to the other TV; it was asked " + asked, Reach.waitUntil(() -> sent.get() != null, 15_000));
            JSONObject setup = new JSONObject(sent.get()).getJSONObject("backup");
            JSONArray own = setup.getJSONArray("custom");
            assertEquals("the own channels: " + own, 1, own.length());
            assertEquals("Sync test channel", own.getJSONObject(0).getString("name"));
            assertTrue("its settings and groups", setup.has("settings"));
            // What was played stays on each TV (owner, 2026-12-26): neither Recent nor the stats are sent.
            assertTrue("no stats: " + setup.names(), !setup.has("stats"));
            assertTrue("no Recent: " + setup.names(), !setup.has("recents"));
        }
    }

    /** The line under the title of the list on screen. */
    private static String listSays(MainActivity a) {
        TextView hint = (TextView) Reach.field(a, "listPickerSays");
        return hint.isShown() ? hint.getText().toString() : "";
    }

    /** A VPN on this TV that stops a sync is named: in the list of TVs, and when a copy is started. */
    @Test
    public void aVpnInTheWayIsNamed() {
        java.util.function.Predicate<java.net.InetAddress> vpn = TvSync.ofVpn;
        java.util.function.BiPredicate<java.net.InetAddress, java.net.InetAddress> rule = TvSync.allowed;
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            TvSync.allowed = (from, own) -> false; // no TV is found, whichever are on
            TvSync.ofVpn = own -> true;
            scenario.onActivity(a -> Reach.call(a, "showSync", new TextView(a)));
            assertTrue("the list says: " + Reach.read(scenario, SyncSetupDeviceTest::listSays),
                    Reach.waitFor(scenario, a -> listSays(a).equals(TvSync.VPN_ON), 20_000));
            scenario.onActivity(a -> Reach.call(a, "hideListPicker"));
            java.util.List<String> said = Reach.messages(scenario, () -> {
                scenario.onActivity(a -> {
                TvSync.Peer peer = new TvSync.Peer();
                peer.ip = otherTv.getInetAddress().getHostAddress();
                peer.port = otherTv.getLocalPort();
                peer.name = "Other TV";
                a.startSync(peer, true, new TextView(a));
                });
                Reach.waitFor(scenario, a -> TvSync.VPN_ON.equals(Reach.field(Reach.field(a, "busy"), "said")), 10_000); // it comes from another thread
            });
            assertTrue(said.toString(), said.contains(TvSync.VPN_ON));
            assertTrue("nothing goes there: " + asked, asked.isEmpty());
        } finally {
            TvSync.ofVpn = vpn;
            TvSync.allowed = rule;
        }
    }

    /** What is counted between a setup coming in and WorldTV opening anew is still there afterwards. */
    @Test
    public void whatIsCountedWhileASetupComesInIsKept() throws Exception {
        Runnable setupBefore = Reach.keep(Reach.prefs("worldtv"), "set_lang", "groups");
        String key = new Channel(false, "sync-count-test", "Sync count test").key();
        String setup = new JSONObject().put("app", "WorldTV").put("groups", new JSONArray()
                .put(new JSONObject().put("name", "Sync count test").put("radio", false).put("channels", new JSONArray()))).toString();
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            Reach.tv(scenario);
            Stats[] old = new Stats[1];
            scenario.onActivity(a -> {
                old[0] = (Stats) Reach.field(a, "stats");
                Reach.call(a, "applySyncedBackup", setup, "Other TV");
                // Taken on another thread; WorldTV opens anew only after this.
                assertTrue("the setup never came in", Reach.waitUntil(() -> Reach.prefs("worldtv").getString("groups", "").contains("Sync count test"), 10_000));
                old[0].add(new Channel(false, "sync-count-test", "Sync count test"), null, null, Stats.MINUTE);
            });
            assertTrue("WorldTV didn't open anew", Reach.waitFor(scenario, a -> Reach.field(a, "stats") != old[0], 20_000));
            assertEquals(Stats.MINUTE, new Stats(Reach.statsPrefs()).msFor(key));
        } finally {
            setupBefore.run();
        }
    }
}
