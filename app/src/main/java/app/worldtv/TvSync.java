package app.worldtv;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Finds other TVs running WorldTV on the home network and copies the setup between them. The other TV
 * always asks on screen first; see BackupServer for the side that answers.
 */
final class TvSync {
    static final String HELLO = "/worldtv/hello", OFFER = "/worldtv/offer", REQUEST = "/worldtv/request";
    /** Sent with every call. A web page can't add it without the server's permission, which is never given. */
    static final String HEADER = "X-WorldTV-Sync";
    /** How long the question stays on the other TV's screen. */
    static final int ANSWER_SECONDS = 45;
    /** How long a TV that was declined twice in a row isn't asked about again. */
    static final int QUIET_SECONDS = 60;
    /**
     * How long the TV that asks waits for the other one: the question's time, the turn the other one may have to wait
     * for behind a large upload, and the time it takes to put a setup in place (15 s in all was the turn alone: an
     * Allow in the last seconds said "Couldn't sync" here while the other TV took the setup).
     */
    static final int WAIT_MS = (ANSWER_SECONDS + 45) * 1000;
    /** Tells this TV apart from the others when it is on Ethernet and Wi-Fi at once and finds itself. */
    static final String SELF_ID = UUID.randomUUID().toString();

    /**
     * A reply holds at most one setup and a few words around it. WorldTV 1.2.12 and older send that setup indented,
     * about twice its size, so this is roomier than what a TV accepts.
     */
    static final int MAX_REPLY_BYTES = 20 * 1024 * 1024;

    private TvSync() {}

    static final class Peer {
        String id, name, model, version, ip;
        int port, groups;
    }

    /** What the other TV said. */
    enum Result { DONE, DECLINED, NO_ANSWER, BUSY, FAILED, VPN }

    /** Said when a VPN on this TV is what stops a sync, in the owner's words (2026-12-29). */
    static final String VPN_ON = "VPN detected. Turn off your VPN before attempting to sync.";

    /** A question from another TV, waiting for someone to answer it on this one. */
    static final class Question {
        /** True when the other TV sends its setup here, false when it asks for this TV's setup. */
        final boolean offer;
        final String from;
        private final CountDownLatch done = new CountDownLatch(1);
        private Boolean answer;

        Question(boolean offer, String from) {
            this.offer = offer;
            this.from = from;
        }

        /** The first answer counts; false when the question was already settled. */
        synchronized boolean settle(boolean yes) {
            if (done.getCount() == 0) return false;
            answer = yes;
            done.countDown();
            return true;
        }

        /** Closes the question without an answer. Returns the answer when one was given first, else null. */
        synchronized Boolean close() {
            done.countDown();
            return answer;
        }

        boolean settled() {
            return done.getCount() == 0;
        }
    }

    /** One call to another TV that waits for its answer. Cancelling closes the question over there too. */
    static final class Call {
        private volatile HttpURLConnection conn;
        private volatile boolean cancelled;
        /** The other TV's backup, when its setup was asked for and allowed. */
        String backup;

        /** Blocks for up to ANSWER_SECONDS and a little more; never call it on the UI thread. */
        Result send(Peer peer, String myName, JSONObject backupToSend) {
            HttpURLConnection c = null;
            try {
                if (!mayReach(peer.ip, peer.port)) return overVpn(peer.ip) ? Result.VPN : Result.FAILED; // switched on since it was found
                JSONObject body = new JSONObject().put("from", myName);
                if (backupToSend != null) body.put("backup", backupToSend);
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                c = open(peer.ip, peer.port, backupToSend != null ? OFFER : REQUEST, 4000, WAIT_MS);
                conn = c;
                if (cancelled) return Result.FAILED;
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(payload);
                }
                int code = c.getResponseCode();
                // A question already on screen there, or another large setup being taken right now.
                if (code == 409 || code == 503) return Result.BUSY;
                if (code != 200) return Result.FAILED;
                JSONObject reply = new JSONObject(read(c.getInputStream(), MAX_REPLY_BYTES));
                switch (reply.optString("result")) {
                    case "declined":
                        return Result.DECLINED;
                    case "timeout":
                        return Result.NO_ANSWER;
                    case "done":
                        if (backupToSend == null) {
                            String setup = reply.getJSONObject("backup").toString();
                            // One that could no longer be downloaded or sent on from this TV isn't taken.
                            if (BackupServer.tooLarge(setup)) return Result.FAILED;
                            backup = setup;
                        }
                        return Result.DONE;
                    default:
                        return Result.FAILED;
                }
            } catch (Exception | StackOverflowError | OutOfMemoryError e) {
                // A reply nested thousands deep overflows the parser; one too large to make room for fails too.
                return Result.FAILED;
            } finally {
                if (c != null) c.disconnect();
            }
        }

        void cancel() {
            cancelled = true;
            HttpURLConnection c = conn;
            if (c != null) c.disconnect();
        }
    }

    private static HttpURLConnection open(String ip, int port, String path, int connectMs, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http", ip, port, path).openConnection(java.net.Proxy.NO_PROXY);
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setRequestProperty("User-Agent", Http.UA);
        c.setRequestProperty(HEADER, "1");
        return c;
    }

    /** The most addresses looked at: on a larger network, the nearest ones. */
    static final int MOST_ADDRESSES = 512;

    /**
     * The addresses to look for other TVs at: those of this TV's own network, the nearest to it first, without the
     * network's own two (its first and its last).
     *
     * @param prefix how many bits of the address are the network's
     * @param recent addresses where TVs were found before, tried first
     */
    static Set<String> nearby(String self, int prefix, List<String> recent) {
        Set<String> order = new LinkedHashSet<>();
        if (!isIpv4(self) || prefix <= 0 || prefix > 31) return order;
        long own = number(self), size = 1L << (32 - prefix), first = own / size * size, last = first + size - 1;
        if (prefix < 31) { // of two addresses, both are a device's
            first++;
            last--;
        }
        for (String ip : recent) {
            if (order.size() < MOST_ADDRESSES && isIpv4(ip) && number(ip) >= first && number(ip) <= last && number(ip) != own) order.add(address(number(ip)));
        }
        for (long away = 1; order.size() < MOST_ADDRESSES && (own - away >= first || own + away <= last); away++) {
            if (own + away <= last) order.add(address(own + away));
            if (own - away >= first && order.size() < MOST_ADDRESSES) order.add(address(own - away));
        }
        return order;
    }

    private static long number(String ip) {
        long n = 0;
        for (String part : ip.split("\\.")) n = n << 8 | Integer.parseInt(part);
        return n;
    }

    private static String address(long number) {
        return (number >> 24) + "." + (number >> 16 & 255) + "." + (number >> 8 & 255) + "." + (number & 255);
    }

    /**
     * Looks at the addresses next to this TV's, up to 64 at a time (about 2 seconds, 4 on a larger network).
     *
     * @param recent addresses where TVs were found before, tried first
     */
    static List<Peer> scan(String self, List<String> recent, int port) {
        List<Peer> found = new ArrayList<>();
        Set<String> order = nearby(self, prefix(self), recent);
        if (order.isEmpty()) return found;
        ExecutorService pool = Executors.newFixedThreadPool(64);
        List<Future<Peer>> tasks = new ArrayList<>(order.size());
        for (String ip : order) tasks.add(pool.submit(() -> probe(ip, port)));
        pool.shutdown();
        try {
            pool.awaitTermination(6, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        pool.shutdownNow();
        Set<String> ids = new HashSet<>(); // a TV on Ethernet and Wi-Fi at once answers at two addresses
        for (Future<Peer> f : tasks) {
            if (!f.isDone() || f.isCancelled()) continue;
            try {
                Peer p = f.get();
                if (p != null && ids.add(p.id)) found.add(p);
            } catch (Exception ignored) {
            }
        }
        Collections.sort(found, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return found;
    }

    /** The WorldTV at this address, or null. */
    static Peer probe(String ip, int port) {
        if (!mayReach(ip, port)) return null; // first: not even a connection is made over a VPN
        try (Socket s = new Socket(java.net.Proxy.NO_PROXY)) {
            s.connect(new InetSocketAddress(ip, port), 400);
        } catch (Exception e) {
            return null;
        }
        HttpURLConnection c = null;
        try {
            c = open(ip, port, HELLO, 1000, 2000);
            if (c.getResponseCode() != 200) return null;
            JSONObject o = new JSONObject(read(c.getInputStream(), 16 * 1024));
            if (!"WorldTV".equals(o.optString("app")) || SELF_ID.equals(o.optString("id"))) return null;
            Peer p = new Peer();
            p.id = o.optString("id", ip);
            p.name = cleanName(o.optString("name"), ip);
            p.model = cleanName(o.optString("model"), "");
            p.version = cleanName(o.optString("version"), "");
            p.groups = Math.max(0, o.optInt("groups"));
            p.ip = ip;
            p.port = port;
            return p;
        } catch (Exception | StackOverflowError e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** A name from another device, made safe to show: one line, no control characters, not too long. */
    static String cleanName(String name, String fallback) {
        if (name == null) return fallback;
        String n = name.replaceAll("[\\p{C}\\p{Z}]+", " ").trim();
        if (n.isEmpty()) return fallback;
        return n.codePointCount(0, n.length()) > 40 ? n.substring(0, n.offsetByCodePoints(0, 40)).trim() + "…" : n;
    }

    static boolean isIpv4(String ip) {
        if (ip == null || !ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false;
        for (String part : ip.split("\\.")) if (Integer.parseInt(part) > 255) return false;
        return true;
    }

    /**
     * Whether another TV may sync with this one, and a browser use the companion website: only from the network this TV
     * itself is on, never over a VPN (owner,
     * 2026-12-29: "No vpns"), be it on this TV or on the router. A router that gives its VPN's devices addresses of
     * the home network itself can't be told from having them at home.
     *
     * @param own this TV's address that the two are connected by
     */
    static boolean maySync(InetAddress from, InetAddress own) {
        if (from == null || own == null) return false;
        if (from.isLoopbackAddress()) return true;
        try {
            NetworkInterface at = NetworkInterface.getByInetAddress(own);
            if (at == null) return false;
            return maySync(from, own, at.getName(), prefix(at, own));
        } catch (IOException notTold) {
            return false; // can't be told: not taken
        }
    }

    /** How many bits of an address of this TV's are its network's; 0: not told. */
    private static int prefix(NetworkInterface at, InetAddress own) {
        for (InterfaceAddress a : at.getInterfaceAddresses()) if (own.equals(a.getAddress())) return a.getNetworkPrefixLength();
        return 0;
    }

    /** The same, for an address as text. */
    private static int prefix(String self) {
        if (!isIpv4(self)) return 0;
        try {
            InetAddress own = InetAddress.getByName(self);
            NetworkInterface at = NetworkInterface.getByInetAddress(own);
            return at == null ? 0 : prefix(at, own);
        } catch (IOException notTold) {
            return 0;
        }
    }

    /** The same, with the name of the network interface that has {@code own}, and the size of its network. */
    static boolean maySync(InetAddress from, InetAddress own, String at, int prefix) {
        return !BackupServer.isVpn(at) && inNetwork(from, own, prefix);
    }

    /** {@link #maySync}, for what comes in and what goes out; tests put another in its place. */
    static java.util.function.BiPredicate<InetAddress, InetAddress> allowed = TvSync::maySync;

    /** Whether this TV would reach an address by the network it is on: asked of the system, nothing is sent. */
    private static boolean mayReach(String ip, int port) {
        InetAddress own = ownAddressTo(ip, port);
        try {
            return own != null && allowed.test(InetAddress.getByName(ip), own);
        } catch (IOException notAnAddress) {
            return false;
        }
    }

    /** This TV's address that the system would use to reach another one, or null: nothing is sent. */
    private static InetAddress ownAddressTo(String ip, int port) {
        try (java.net.DatagramSocket way = new java.net.DatagramSocket()) {
            way.connect(InetAddress.getByName(ip), port);
            return way.getLocalAddress();
        } catch (IOException | RuntimeException noWay) {
            return null;
        }
    }

    /** Whether an address of this TV's is a VPN's; tests put another in its place. */
    static java.util.function.Predicate<InetAddress> ofVpn = own -> {
        try {
            NetworkInterface at = NetworkInterface.getByInetAddress(own);
            return at != null && BackupServer.isVpn(at.getName());
        } catch (IOException notTold) {
            return false;
        }
    };

    /** Whether this TV would reach an address through a VPN. */
    private static boolean overVpn(String ip) {
        InetAddress own = ownAddressTo(ip, BackupServer.DEFAULT_PORT);
        return own != null && ofVpn.test(own);
    }

    /**
     * Whether a VPN on this TV is what keeps other TVs from being found: the home network is reached through it. One
     * that leaves the home network alone stops nothing, and without a home network turning it off wouldn't help.
     */
    static boolean vpnInTheWay() {
        return vpnInTheWay(BackupServer.syncIp());
    }

    /** @param self this TV's address at home, or null */
    static boolean vpnInTheWay(String self) {
        return isIpv4(self) && overVpn(neighbour(self));
    }

    /**
     * An address next to this TV's, in its network however small that is, whether or not anything has it. Not one that
     * is often the router's: a VPN that only blocks ads may take what is sent there, and nothing else.
     */
    static String neighbour(String self) {
        int dot = self.lastIndexOf('.') + 1, own = Integer.parseInt(self.substring(dot));
        for (int other = 1; other < 4; other++) {
            int at = own ^ other;
            if (at > 1 && at < 254) return self.substring(0, dot) + at;
        }
        return self; // never: of four in a row, two at most are left out
    }

    /** Whether an address is in the same network as another one, whose first {@code prefix} bits are the network's. */
    static boolean inNetwork(InetAddress a, InetAddress of, int prefix) {
        byte[] x = a.getAddress(), y = of.getAddress();
        if (x.length != y.length || prefix <= 0 || prefix > x.length * 8) return false;
        for (int bit = 0; bit < prefix; bit++) if (((x[bit / 8] ^ y[bit / 8]) >> (7 - bit % 8) & 1) != 0) return false;
        return true;
    }

    private static String read(InputStream in, int max) throws IOException {
        try (InputStream src = in) {
            return new String(Util.readAll(src, max), StandardCharsets.UTF_8);
        }
    }
}
