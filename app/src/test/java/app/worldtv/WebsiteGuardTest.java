package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import app.worldtv.Fakes.MemoryPrefs;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** What the companion website and syncing may do and where (the whole release review of 2026-12-29, findings 4, 17 and 22). */
public class WebsiteGuardTest {
    private final MemoryPrefs prefs = Fakes.website(new MemoryPrefs());
    private final List<Boolean> restored = Collections.synchronizedList(new ArrayList<>());

    private BackupServer server(BackupServer.SyncHost host) {
        prefs.edit().putString("set_theme", "here").commit();
        return new BackupServer(prefs, new BackupRestore(prefs, new Stats(prefs)), host, () -> restored.add(true));
    }

    /** Whether a worker of the server waits for the rest of a body: it has let the request in by then. */
    private static boolean readingBody(int port) {
        for (java.util.Map.Entry<Thread, StackTraceElement[]> t : Thread.getAllStackTraces().entrySet()) {
            if (!t.getKey().getName().equals(BackupServer.workerName(port))) continue;
            for (StackTraceElement at : t.getValue()) if (at.getMethodName().equals("readJson")) return true;
        }
        return false;
    }

    /** Sends a request that stops halfway through its body, does what happens meanwhile, and sends the rest. @return the answer */
    private static String paused(int port, String path, String headers, String body, Runnable meanwhile) throws Exception {
        try (Socket s = new Socket("127.0.0.1", port)) {
            s.setSoTimeout(5000);
            int half = body.length() / 2;
            s.getOutputStream().write(("POST " + path + " HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\n" + headers + "Content-Type: application/json\r\nContent-Length: "
                    + body.length() + "\r\n\r\n" + body.substring(0, half)).getBytes(StandardCharsets.UTF_8));
            assertTrue("the upload has begun", Fakes.waitUntil(() -> readingBody(port), 3000));
            meanwhile.run();
            s.getOutputStream().write(body.substring(half).getBytes(StandardCharsets.UTF_8));
            InputStream in = s.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int b; (b = in.read()) != -1; ) out.write(b);
            return out.toString("UTF-8");
        }
    }

    private static final String PAGE = "X-WorldTV-Page: 1\r\n";
    private static final String SETUP = "{\"app\":\"WorldTV\",\"version\":1,\"settings\":{\"set_theme\":\"sent\"}}";

    @Test
    public void aRestoreStillArrivingWhenAccessIsTakenAwayChangesNothing() throws Exception {
        Runnable off = () -> WebAccess.turnSite(prefs, false), on = () -> WebAccess.turnSite(prefs, true);
        Runnable code = () -> WebAccess.turnCode(prefs, true);
        Object[][] ways = {{"the website turned off", off, "404"}, {"off and on again", (Runnable) () -> { off.run(); on.run(); }, "401"}, {"a code required", code, "401"}};
        for (Object[] way : ways) {
            Fakes.website(prefs);
            BackupServer server = server(null);
            try {
                String answer = paused(server.start(0), "/worldtv/restore", PAGE, SETUP, (Runnable) way[1]);
                assertEquals(way[0] + ": " + answer, "HTTP/1.1 " + way[2], answer.substring(0, 12));
                assertEquals((String) way[0], "here", prefs.getString("set_theme", null));
                assertTrue("WorldTV isn't opened anew for it", restored.isEmpty());
            } finally {
                server.stop();
            }
        }
    }

    /** Nor is one that was being read when access went, or a channel whose link was being looked up. */
    @Test
    public void accessTakenAwayWhileItIsWorkedOnChangesNothingEither() throws Exception {
        boolean[] asked = {false};
        assertFalse(new BackupRestore(prefs, new Stats(prefs)).apply(SETUP, () -> {
            asked[0] = true;
            return false;
        }));
        assertTrue(asked[0]);
        assertEquals(null, prefs.getString("set_theme", null));

        List<String> done = Collections.synchronizedList(new ArrayList<>());
        try (java.net.ServerSocket playlist = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"))) {
            BackupServer server = server(null);
            server.site = (BackupServer.Site) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{BackupServer.Site.class}, (site, method, args) -> {
                done.add(method.getName());
                return method.getName().equals("add") ? args[1] : null;
            });
            try (Socket s = new Socket("127.0.0.1", server.start(0))) {
                s.setSoTimeout(15_000);
                String body = "{\"radio\":false,\"name\":\"\",\"link\":\"http://127.0.0.1:" + playlist.getLocalPort() + "/list.m3u\"}";
                s.getOutputStream().write(("POST /worldtv/channels/add HTTP/1.1\r\nHost: 127.0.0.1:" + s.getPort() + "\r\n" + PAGE
                        + "Content-Type: application/json\r\nContent-Length: " + body.length() + "\r\n\r\n" + body).getBytes(StandardCharsets.UTF_8));
                playlist.setSoTimeout(5000);
                try (Socket reads = playlist.accept()) { // the link is being looked up
                    WebAccess.turnCode(prefs, true);
                    reads.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: audio/x-mpegurl\r\nConnection: close\r\n\r\n#EXTM3U\n#EXTINF:-1,One\nhttps://one.example/1.m3u8\n"
                            .getBytes(StandardCharsets.UTF_8));
                }
                java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                assertEquals("HTTP/1.1 401", in.readLine().substring(0, 12));
                assertFalse("it was added", done.contains("add"));
            } finally {
                server.stop();
            }
        }
    }

    /** What gives access, or takes none away, stops no upload. */
    @Test
    public void aRestoreGoesInWhenNothingWasTakenAway() throws Exception {
        for (Runnable meanwhile : new Runnable[]{() -> { }, () -> WebAccess.turnCode(prefs, false), () -> WebAccess.turnSite(prefs, true)}) {
            Fakes.website(prefs);
            restored.clear();
            BackupServer server = server(null);
            try {
                String answer = paused(server.start(0), "/worldtv/restore", PAGE, SETUP, meanwhile);
                assertTrue(answer, answer.startsWith("HTTP/1.1 200"));
                assertEquals("sent", prefs.getString("set_theme", null));
                assertTrue(Fakes.waitUntil(() -> restored.size() == 1, 3000));
            } finally {
                server.stop();
            }
        }
    }

    /** The website's other requests that change something or ask another TV are held to the same. */
    @Test
    public void noOtherRequestOfTheWebsiteGoesOnEither() throws Exception {
        List<String> done = Collections.synchronizedList(new ArrayList<>());
        BackupServer server = server(host(() -> done.add("find"), null));
        server.site = (BackupServer.Site) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{BackupServer.Site.class}, (site, method, args) -> {
            done.add(method.getName());
            return method.getReturnType() == boolean.class ? (Object) true : null;
        });
        try {
            int port = server.start(0);
            for (String[] ask : new String[][]{{"/settings/set", "{\"id\":\"theme\",\"value\":\"x\"}"}, {"/channels/remove", "{\"key\":\"x\"}"}, {"/sync/find", "{\"any\":\"thing\"}"}}) {
                Fakes.website(prefs);
                String answer = paused(port, "/worldtv" + ask[0], PAGE, ask[1], () -> WebAccess.turnCode(prefs, true));
                assertTrue(ask[0] + ": " + answer, answer.startsWith("HTTP/1.1 401"));
            }
            assertEquals(Collections.emptyList(), done);
        } finally {
            server.stop();
        }
    }

    /** Another TV's setup is allowed on this TV's screen: the website's switches have nothing to do with it. */
    @Test
    public void anotherTvsSetupIsTakenWhateverHappensToTheWebsite() throws Exception {
        BackupServer server = server(host(null, true));
        try {
            String answer = paused(server.start(0), TvSync.OFFER, TvSync.HEADER + ": 1\r\n", "{\"from\":\"Den\",\"backup\":" + SETUP + "}", () -> {
                WebAccess.turnSite(prefs, false);
                WebAccess.turnCode(prefs, true);
            });
            assertTrue(answer, answer.startsWith("HTTP/1.1 200") && answer.contains("\"done\""));
            assertEquals("sent", prefs.getString("set_theme", null));
        } finally {
            server.stop();
        }
    }

    private static BackupServer.SyncHost host(Runnable onFind, Boolean answer) {
        return new BackupServer.SyncHost() {
            @Override public List<TvSync.Peer> findTvs() {
                onFind.run();
                return Collections.emptyList();
            }
            @Override public boolean prepareCopy() { return true; }
            @Override public String name() { return "This"; }
            @Override public String model() { return "Model"; }
            @Override public String version() { return "1.0"; }
            @Override public void ask(TvSync.Question q) { q.settle(answer); }
            @Override public void dismiss(TvSync.Question q) { }
        };
    }

    private static List<String> nearby(String self, int prefix, String... recent) {
        Set<String> all = TvSync.nearby(self, prefix, Arrays.asList(recent));
        return new ArrayList<>(all);
    }

    @Test
    public void onALargerHomeNetworkTvsAreLookedForInAllOfIt() {
        List<String> found = nearby("192.168.1.250", 23);
        assertEquals("all but this TV and the network's own two", 509, found.size());
        assertEquals("the nearest first", Arrays.asList("192.168.1.251", "192.168.1.249", "192.168.1.252", "192.168.1.248"), found.subList(0, 4));
        assertTrue("across the third number", found.contains("192.168.0.20") && found.contains("192.168.0.255") && found.contains("192.168.1.0"));
        for (String not : new String[]{"192.168.1.250", "192.168.0.0", "192.168.1.255", "192.168.2.1"}) assertFalse(not, found.contains(not));

        List<String> usual = nearby("192.168.1.20", 24);
        assertEquals(253, usual.size());
        for (int i = 1; i < 255; i++) assertEquals(i != 20, usual.contains("192.168.1." + i));
        assertEquals("a small network ends where it does", Arrays.asList("10.0.0.6"), nearby("10.0.0.5", 30));
        assertEquals("one of two addresses", Arrays.asList("10.0.0.4"), nearby("10.0.0.5", 31));
    }

    @Test
    public void onAVeryLargeNetworkOnlyTheNearestAreLookedAtAndThoseFoundBefore() {
        for (int prefix : new int[]{8, 16, 20, 22}) {
            List<String> found = nearby("10.20.5.250", prefix, "10.20.4.9", "192.168.1.9", "10.20.5.250", "not an address", "11.0.0.1");
            assertEquals(TvSync.MOST_ADDRESSES, found.size());
            assertEquals("found before, and in this network", Arrays.asList("10.20.4.9", "10.20.5.251"), found.subList(0, 2));
            assertFalse("found before, but elsewhere", found.contains("192.168.1.9") || found.contains("11.0.0.1") || found.contains("10.20.5.250"));
            for (int i = 1; i < 255; i++) if (i != 250) assertTrue("what was looked at before still is: " + i, found.contains("10.20.5." + i));
        }
        assertEquals("one far away that was found before", "10.200.0.7", nearby("10.20.5.250", 8, "10.200.0.7").get(0));
        assertEquals("beside the network's end it goes on at the other side", 512, nearby("172.16.0.3", 16).size());
        String[] many = new String[600];
        for (int i = 0; i < many.length; i++) many[i] = "10.20." + (100 + i / 200) + "." + (1 + i % 200);
        assertEquals(TvSync.MOST_ADDRESSES, nearby("10.20.5.250", 16, many).size());
    }

    @Test
    public void withoutAHomeNetworkNothingIsLookedAt() {
        for (int prefix : new int[]{0, -1, 32, 64}) assertEquals("prefix " + prefix, Collections.emptyList(), nearby("192.168.1.20", prefix, "192.168.1.21"));
        assertEquals(Collections.emptyList(), nearby(null, 24, "192.168.1.21"));
        assertTrue("an address that isn't this TV's", TvSync.scan("203.0.113.2", Arrays.asList("203.0.113.3"), 1).isEmpty());
    }

    /** The website's address was a VPN's when there was no other, where the TV answers nobody. */
    @Test
    public void theWebsiteHasNoAddressOnAVpnAlone() {
        String[] vpn = {"tun0", "10.8.0.2"}, home = {"wlan0", "10.0.0.7"}, usual = {"eth0", "192.168.1.20"};
        assertNull(BackupServer.homeAddress(Arrays.<String[]>asList(vpn)));
        assertEquals("10.0.0.7", BackupServer.homeAddress(Arrays.asList(vpn, home)));
        assertEquals("192.168.1.20", BackupServer.homeAddress(Arrays.<String[]>asList(usual)));
        BackupServer server = server(null);
        assertNull("so none is shown", server.address(BackupServer.homeAddress(Arrays.<String[]>asList(vpn))));
    }
}
