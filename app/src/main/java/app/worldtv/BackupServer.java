package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Locale;
import java.util.List;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight HTTP server for the home network, running while WorldTV is on screen.
 *
 * Another TV can find this one and ask to send or receive a setup (see TvSync): nothing is sent or replaced
 * until someone chooses Allow on this TV. The companion website (settings, own channels, backup and
 * diagnostics) answers only devices on the network the TV itself is on, once it
 * is turned on on the TV, and, where the TV asks for a code, only
 * browsers it was entered in (see WebAccess).
 */
final class BackupServer {
    static final int DEFAULT_PORT = 8765;
    private static final int MAX_LINE_BYTES = 8192;
    private static final int MAX_HEADERS = 64;
    /** The largest setup taken or sent: by the website, and between TVs in both directions. */
    static final int MAX_BODY_BYTES = 8 * 1024 * 1024;
    /** Bodies larger than this are taken one at a time: each takes several times its size in memory while it is used. */
    private static final int LARGE_BODY_BYTES = 64 * 1024;
    /** The longest wait for each read while no time limit is set. */
    private static final int READ_MS = 10_000;
    private static final int WORKERS = 4;
    /** Connections waiting for a free worker; more are closed at once. */
    private static final int WAITING = 16;
    private static final long ACCEPT_RETRY_MS = 250;
    /** The companion website's address; its requests are below it. */
    static final String PAGE = "/worldtv";
    static final String LICENSES = PAGE + "/licenses";

    private final Stores stores;
    private final SharedPreferences prefs;
    private final Runnable onRestored;
    private volatile ServerSocket server;
    private volatile ExecutorService workers;
    /** Hangs up on a device that doesn't take its reply in time: one thread for all connections, only while needed. */
    private volatile ScheduledExecutorService deadlines;
    /** The devices connected now, answered or waiting for a worker: stop() hangs up on them all. */
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private volatile boolean running;
    private int port = DEFAULT_PORT;
    /**
     * How long the request line and headers, and then a body, may take to arrive in all. Tests make them shorter. A
     * reply has as long as a body to be taken (a backup is as large as the largest upload), and what is left of a body
     * that was answered before it was read has as long as a head to arrive.
     */
    int headMs = 5_000, bodyMs = 30_000;
    /** How long a setup that was allowed on screen waits for another large upload to be done with, before it is taken. */
    static final int RESTORE_TURN_MS = 15_000;
    int restoreTurnMs = RESTORE_TURN_MS;

    /** Whether a device is near enough to be answered; a test puts another in its place. */
    java.util.function.BiPredicate<java.net.InetAddress, java.net.InetAddress> near = (from, own) -> TvSync.allowed.test(from, own);
    /** The website's code. */
    final WebAccess webAccess;

    private final BackupRestore restore;
    private final SyncHost host;
    private final AtomicBoolean asking = new AtomicBoolean();
    /** How long a TV declined twice in a row isn't asked about; a test makes it short. */
    long quietMs = TvSync.QUIET_SECONDS * 1000L;
    /** Which TV was declined last, how many times in a row, and when. Only used while {@link #asking}. */
    private java.net.InetAddress declined;
    private int declines;
    private long declinedAt;
    private final AtomicBoolean finding = new AtomicBoolean();
    private final Semaphore largeBody = new Semaphore(1);
    private final AtomicReference<TvSync.Call> copying = new AtomicReference<>();
    private volatile List<TvSync.Peer> peers = Collections.emptyList();

    /** Calls off a copy the website started, if one is under way. */
    void cancelCopy() {
        TvSync.Call call = copying.getAndSet(null);
        if (call != null) new Thread(call::cancel, "wtv-cancel").start();
    }

    boolean copying() {
        return copying.get() != null;
    }

    /** The screen of this TV, as another TV sees it. Called on the server's threads. */
    interface SyncHost {
        String name();

        String model();

        String version();

        List<TvSync.Peer> findTvs();

        boolean prepareCopy() throws IOException;

        /** Shows the question; whoever answers calls settle(). */
        void ask(TvSync.Question q);

        /** The question went away without an answer. */
        void dismiss(TvSync.Question q);
    }

    /** Everything in one file, as the tests keep it. */
    BackupServer(SharedPreferences prefs, BackupRestore restore, SyncHost host, Runnable onRestored) {
        this(new Stores(prefs), restore, host, onRestored);
    }

    BackupServer(Stores stores, BackupRestore restore, SyncHost host, Runnable onRestored) {
        this.host = host;
        this.restore = restore;
        this.stores = stores;
        this.prefs = stores.main;
        this.webAccess = new WebAccess(prefs, System::nanoTime);
        this.onRestored = onRestored;
    }

    /** Settings and own channels, for the companion website; null while not set. Called on the server's threads. */
    volatile Site site;

    interface Site {
        /** Change whenever the website should ask again, for each part it shows. */
        Revisions revisions();

        String settings() throws IOException;
        String stats() throws IOException;

        /** Saves stats with what played until now: before a backup reads what is stored. */
        void saveStats() throws IOException;

        boolean set(String id, String value) throws IOException;

        boolean run(String id) throws IOException;

        String channels() throws IOException;

        /** @return those that weren't there yet as they are */
        java.util.List<Channel> add(boolean radio, java.util.List<Channel> found) throws IOException;

        boolean remove(String key) throws IOException;
    }

    /**
     * Where the website's two parts are at: Settings and My channels. The page asks again only for a part whose
     * revision moved. Settings show Recent and the groups only as two counts, so those count only when a count does.
     */
    static final class Revisions {
        private final java.util.concurrent.atomic.AtomicLong settings, channels;
        /**
         * Changed since the page last asked: the revision moves once when it's next read, so however many changes come
         * between two looks (a setting and its row, "Checking…" then what came of it), the page fetches once.
         */
        private final AtomicBoolean settingsDirty = new AtomicBoolean(), channelsDirty = new AtomicBoolean();
        /** The counts of Recent and of groups the settings last showed; -1: not known yet. */
        private int recents = -1, groups = -1;
        /** The recent searches the settings last counted (-1: not known yet), and whether they had failed streams to restore. */
        private int searches = -1;
        private boolean failing;

        Revisions(long start) {
            settings = new java.util.concurrent.atomic.AtomicLong(start);
            channels = new java.util.concurrent.atomic.AtomicLong(start);
        }

        void settingsChanged() {
            settingsDirty.set(true);
        }

        void channelsChanged() {
            channelsDirty.set(true);
        }

        long settings() {
            return read(settings, settingsDirty);
        }

        long channels() {
            return read(channels, channelsDirty);
        }

        private static long read(java.util.concurrent.atomic.AtomicLong revision, AtomicBoolean dirty) {
            return dirty.getAndSet(false) ? revision.incrementAndGet() : revision.get();
        }

        /** Notes the counts Settings show now; returns whether they differ from the ones before. */
        synchronized boolean counts(int recentCount, int groupCount) {
            boolean changed = recentCount != recents || groupCount != groups;
            recents = recentCount;
            groups = groupCount;
            return changed;
        }

        /** Notes what Settings say of recent searches and failed streams now; returns whether that differs from before. */
        synchronized boolean clearable(int searchCount, boolean anyFailing) {
            boolean changed = searchCount != searches || anyFailing != failing;
            searches = searchCount;
            failing = anyFailing;
            return changed;
        }

        /** So many recent searches are kept now. */
        synchronized void searches(int count) {
            if (clearable(count, failing)) settingsChanged();
        }

        /** A stream failed or works again: news only when it is the first that fails, or the last that did. */
        synchronized void failing(boolean any) {
            if (clearable(searches, any)) settingsChanged();
        }

        /** Kept like the settings but chosen elsewhere on the TV: the filters' language, and multi-view's layout. */
        private static final java.util.Set<String> NOT_ON_THE_WEBSITE = new java.util.HashSet<>(
                java.util.Arrays.asList("set_broadcastLang", "set_multiFocus", "set_multiVertical"));

        /**
         * A stored preference changed (key null: all of them were cleared). For "recents" and "groups", the counts
         * Settings show for them now.
         */
        void stored(String key, int recentCount, int groupCount) {
            if (key == null) {
                settingsChanged();
                channelsChanged();
            } else if (key.startsWith("set_")) {
                if (!NOT_ON_THE_WEBSITE.contains(key)) settingsChanged();
            } else if (key.equals("custom")) {
                channelsChanged();
            } else if ((key.equals("recents") || key.equals("groups")) && counts(recentCount, groupCount)) {
                settingsChanged();
            }
        }

        /** What /status answers: both revisions, settings first. */
        String status() {
            return settings() + " " + channels();
        }
    }

    /** Opens the app's own icon, for the page; null while not set. */
    volatile java.util.function.Supplier<InputStream> icon;

    /** The app's files, for the licenses' page. */
    volatile Licenses.Files files;

    private byte[] iconBytes() {
        java.util.function.Supplier<InputStream> source = icon;
        if (source == null) return null;
        try (InputStream in = source.get()) {
            return Util.readAll(in, MAX_BODY_BYTES);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    int start() throws IOException {
        return start(DEFAULT_PORT);
    }

    /** @param preferred the port to listen on, if it is free (0: any free one) */
    int start(int preferred) throws IOException {
        stop();
        ServerSocket ss;
        try {
            ss = new ServerSocket(preferred);
        } catch (IOException e) {
            ss = new ServerSocket(0);
        }
        final ServerSocket bound = ss;
        port = bound.getLocalPort();
        final String name = workerName(port);
        final ExecutorService pool = new ThreadPoolExecutor(WORKERS, WORKERS, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(WAITING), r -> Util.thread(r, name, Thread.NORM_PRIORITY, false));
        ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
                r -> Util.thread(r, name + "-deadline", Thread.NORM_PRIORITY, true));
        timer.setRemoveOnCancelPolicy(true); // a reply taken in time leaves nothing behind
        timer.setKeepAliveTime(READ_MS, TimeUnit.MILLISECONDS);
        timer.allowCoreThreadTimeOut(true); // no thread while nothing is being answered
        server = bound;
        workers = pool;
        deadlines = timer;
        running = true;
        Thread t = new Thread(() -> {
            // Its own socket decides: a later start() sets `running` again for another one.
            while (running && !bound.isClosed()) {
                try {
                    Socket sock = bound.accept();
                    clients.add(sock);
                    try {
                        pool.execute(() -> handle(sock));
                    } catch (RejectedExecutionException e) {
                        hangUp(sock);
                    }
                } catch (IOException e) {
                    if (!running || bound.isClosed()) break;
                    try {
                        Thread.sleep(ACCEPT_RETRY_MS); // out of sockets, for one: no busy loop meanwhile
                    } catch (InterruptedException interrupted) {
                        break;
                    }
                }
            }
        }, "wtv-backup");
        t.setDaemon(true);
        t.start();
        return port;
    }

    /** The name of the threads that answer requests on this port. */
    static String workerName(int port) {
        return "wtv-web-" + port;
    }

    /** The companion website's address on the home network, or null while it can't be reached. */
    String address() {
        return address(syncIp());
    }

    /** The same, for this TV's address already looked up (syncIp()): the network isn't listed again. */
    String address(String ip) {
        return ip != null && running() ? "http://" + ip + ":" + port() + PAGE : null;
    }

    boolean running() {
        return running;
    }

    void stop() {
        running = false;
        peers = Collections.emptyList();
        cancelCopy();
        ServerSocket ss = server;
        server = null;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
            }
        }
        ExecutorService pool = workers;
        workers = null;
        if (pool != null) pool.shutdownNow();
        ScheduledExecutorService timer = deadlines;
        deadlines = null;
        if (timer != null) timer.shutdownNow();
        // A worker that waits for a device, reading or writing, only stops when its connection does; those still
        // waiting for a worker are never answered now.
        for (Socket s : clients) hangUp(s);
    }

    /** Closes a connection, whatever is reading or writing on it. */
    private void hangUp(Socket s) {
        clients.remove(s);
        close(s);
    }

    /** Closes a connection; one that is closed already, or won't close, is as good as closed. */
    private static void close(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
        }
    }

    int port() {
        return port;
    }

    /**
     * The TV's address has to be used as a number: a site elsewhere could otherwise point its own name at
     * this TV and read the answers.
     */
    private static boolean isTvAddress(String host) {
        if (host == null) return false;
        int colon = host.indexOf(':');
        String name = (colon < 0 ? host : host.substring(0, colon)).trim();
        return name.equalsIgnoreCase("localhost") || TvSync.isIpv4(name);
    }

    private static boolean isSameOrigin(String origin, String host) {
        if (origin == null || origin.isEmpty()) return true;
        if (host == null || host.isEmpty()) return false;
        try {
            URL u = new URL(origin);
            String originHost = u.getHost();
            if (u.getPort() != -1) originHost += ":" + u.getPort();
            return originHost.equalsIgnoreCase(host.trim());
        } catch (Exception e) {
            return false;
        }
    }

    private void handle(Socket sock) {
        Output out = null;
        try (Socket s = sock) {
            s.setSoTimeout(READ_MS);
            Input in = new Input(s, largeBody);
            out = new Output(s, deadlines, bodyMs);
            try {
                serve(s, in, out);
            } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
                // A request this TV can't make sense of (JSON nested thousands deep, for one), or can't make room
                // for, is refused: it must never close WorldTV.
                Diagnostics.log("A request from the home network was refused: " + e.getClass().getSimpleName());
                boolean full = e instanceof OutOfMemoryError;
                writeResponse(out, full ? "503 Service Unavailable" : "400 Bad Request", "text/plain", "",
                        (full ? "Busy" : "Bad request").getBytes(StandardCharsets.UTF_8));
            } finally {
                in.endLargeTurn();
            }
            in.skipBody(headMs);
        } catch (IOException ignored) {
        } finally {
            if (out != null) out.taken();
            clients.remove(sock);
        }
    }

    private void serve(Socket s, Input in, OutputStream out) throws IOException {
        {
            in.limit(headMs); // a device that sends its request a byte at a time can't hold a worker for long
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                writeResponse(out, "400 Bad Request", "text/plain", "", "Bad request".getBytes(StandardCharsets.UTF_8));
                return;
            }
            String method = parts[0];
            String rawTarget = parts[1];
            int qIdx = rawTarget.indexOf('?');
            String path = qIdx >= 0 ? rawTarget.substring(0, qIdx) : rawTarget;
            int contentLength = 0;
            boolean fromPage = false;
            String origin = null;
            String hostHeader = null;
            String contentType = null, cookies = null;
            boolean fromTv = false;
            String line;
            int headerCount = 0;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (++headerCount > MAX_HEADERS) {
                    writeResponse(out, "431 Request Header Fields Too Large", "text/plain", "",
                            "Too many headers".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String name = line.substring(0, colon).trim();
                    String val = line.substring(colon + 1).trim();
                    if (name.equalsIgnoreCase("Content-Length")) {
                        try {
                            contentLength = Integer.parseInt(val);
                        } catch (NumberFormatException ignored) {
                            contentLength = -1;
                        }
                    } else if (name.equalsIgnoreCase("X-WorldTV-Page")) {
                        fromPage = true;
                    } else if (name.equalsIgnoreCase(TvSync.HEADER)) {
                        fromTv = true;
                    } else if (name.equalsIgnoreCase("Origin")) {
                        origin = val;
                    } else if (name.equalsIgnoreCase("Host")) {
                        hostHeader = val;
                    } else if (name.equalsIgnoreCase("Content-Type")) {
                        contentType = val;
                    } else if (name.equalsIgnoreCase("Cookie")) {
                        cookies = val;
                    }
                }
            }
            in.limit(0);
            in.body(contentLength);
            // Another TV and the website alike (owner, 2026-12-29): only from the network this TV itself is on.
            boolean near = this.near.test(s.getInetAddress(), s.getLocalAddress());
            if (TvSync.HELLO.equals(path) || TvSync.OFFER.equals(path) || TvSync.REQUEST.equals(path)) {
                // Browsers send Origin with every POST, and can't add the header to a request of their own. Another
                // TV calls this one by its number, as the website does: a page whose name was pointed at this TV
                // can add the header, but not that.
                if (host == null || !fromTv || origin != null || !near || !isTvAddress(hostHeader)) {
                    writeJson(out, "403 Forbidden", "{\"ok\":false}");
                } else {
                    handleSync(s, in, out, method, path, contentType, contentLength);
                }
                return;
            }
            boolean get = "GET".equals(method), post = "POST".equals(method);
            if (!near || !isTvAddress(hostHeader) || !isSameOrigin(origin, hostHeader)) {
                writeJson(out, "403 Forbidden", "{\"ok\":false}");
                return;
            }
            int access = WebAccess.revoked(); // before the two looks at who may
            boolean siteOn = WebAccess.siteOn(prefs);
            if (get && "/".equals(path)) {
                writeResponse(out, "302 Found", "text/plain", "Location: " + PAGE + "\r\n", new byte[0]);
                return;
            }
            if (get && (PAGE.equals(path) || (PAGE + "/").equals(path))) {
                // Like Rewind's, it works whenever the app is on screen, for devices on the home network.
                writeResponse(out, "200 OK", "text/html; charset=utf-8", "X-Frame-Options: DENY\r\n",
                        (siteOn ? CompanionPage.html() : CompanionPage.offHtml()).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (get && ((PAGE + "/icon.png").equals(path) || "/favicon.ico".equals(path))) {
                byte[] png = iconBytes();
                if (png != null) writeResponse(out, "200 OK", "image/png", "", png);
                else writeResponse(out, "404 Not Found", "text/plain", "", new byte[0]);
                return;
            }
            if (!siteOn) { // only the page that says so; syncing with another TV, above, goes on without it
                writeResponse(out, "404 Not Found", "text/plain", "", "Not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (get && LICENSES.equals(path) && files != null) { // public texts, nothing of this TV: no code needed
                writeResponse(out, "200 OK", "text/plain; charset=utf-8", "", Licenses.all(files).getBytes(StandardCharsets.UTF_8));
                return;
            }
            if (post && (PAGE + "/unlock").equals(path) && fromPage) {
                String body = readJson(in, out, contentType, contentLength, 100);
                if (body != null) unlock(out, body);
                return;
            }
            if (!webAccess.lets(cookies)) { // the page itself holds nothing of this TV, and asks for the code
                writeJson(out, "401 Unauthorized", "{\"ok\":false}");
                return;
            }
            if (get && (PAGE + "/status").equals(path)) { // the page asks every few seconds whether the TV is still there
                Site now = site;
                writeResponse(out, "200 OK", "text/plain", "",
                        (now == null ? "" : now.revisions().status()).getBytes(StandardCharsets.UTF_8));
                return;
            }
            String route = path.startsWith(PAGE + "/") ? path.substring(PAGE.length()) : "";
            boolean backup = get && "/backup.json".equals(route), restoring = post && "/restore".equals(route);
            boolean report = get && "/diagnostics.txt".equals(route), summary = get && "/diagnostics.json".equals(route);
            boolean clear = post && (route.equals("/diagnostics/clear/sessions") || route.equals("/diagnostics/clear/crashes"));
            Site web = site;
            boolean sync = post && host != null && (route.equals("/sync/find")
                    || route.equals("/sync/copy") || route.equals("/sync/cancel"));
            boolean data = web != null && (get ? route.equals("/stats.json")
                    || route.equals("/settings.json") || route.equals("/channels.json")
                    : post && (route.equals("/settings/set") || route.equals("/settings/run")
                            || route.equals("/channels/add") || route.equals("/channels/remove")));
            if (!backup && !restoring && !report && !summary && !clear && !data && !sync) {
                writeResponse(out, "404 Not Found", "text/plain", "", "Not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            // Another site can't add this header to a request without asking first, which is never allowed.
            if (!fromPage) {
                writeJson(out, "403 Forbidden", "{\"ok\":false}");
                return;
            }
            if (sync) {
                String body = readJson(in, out, contentType, contentLength);
                if (body != null && stillLet(out, access)) handleWebsiteSync(out, route, body);
            } else if (data) {
                String body = null;
                if (post && ((body = readJson(in, out, contentType, contentLength)) == null || !stillLet(out, access))) return;
                handleSite(web, out, route, body, access);
            } else if (backup) {
                try {
                    if (web != null) web.saveStats(); // so the backup has what played until now
                } catch (IOException e) { // the screen didn't answer in time
                    writeJson(out, "500 Internal Server Error", "{\"ok\":false}");
                    return;
                }
                writeBackup(out, exportBackup(stores).getBytes(StandardCharsets.UTF_8));
            } else if (report) {
                writeResponse(out, "200 OK", "text/plain; charset=utf-8",
                        "Content-Disposition: attachment; filename=\"worldtv-diagnostics.txt\"\r\n",
                        Diagnostics.report().getBytes(StandardCharsets.UTF_8));
            } else if (summary) {
                String json;
                try {
                    json = Diagnostics.summary().toString();
                } catch (JSONException e) {
                    writeJson(out, "500 Internal Server Error", "{\"ok\":false}");
                    return;
                }
                writeJson(out, "200 OK", json);
            } else if (clear) {
                boolean gone = Diagnostics.clear(route.endsWith("/sessions"));
                if (web != null) web.revisions().settingsChanged(); // they say how many there are
                writeJson(out, gone ? "200 OK" : "500 Internal Server Error", "{\"ok\":" + gone + "}");
            } else {
                String json = readJson(in, out, contentType, contentLength);
                if (json == null || !stillLet(out, access)) return;
                try {
                    if (!restore.apply(json, () -> access == WebAccess.revoked())) {
                        stillLet(out, access); // says why not
                        return;
                    }
                } catch (IOException e) {
                    writeResponse(out, "500 Internal Server Error", "application/json", "",
                            "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                    return;
                } catch (JSONException e) {
                    writeResponse(out, "400 Bad Request", "application/json", "",
                            "{\"ok\":false,\"error\":\"Invalid backup file\"}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                try {
                    writeResponse(out, "200 OK", "application/json", "", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                } finally {
                    if (onRestored != null) onRestored.run();
                }
            }
        }
    }

    /** The browser chooses a TV discovered by this app. The two TVs exchange the setup directly. */
    private void handleWebsiteSync(OutputStream out, String route, String body) throws IOException {
        boolean restored = false;
        try {
            JSONObject request = new JSONObject(body);
            if (route.equals("/sync/find")) {
                if (!finding.compareAndSet(false, true)) {
                    syncResult(out, "busy");
                    return;
                }
                String reply;
                try {
                    List<TvSync.Peer> found = host.findTvs();
                    JSONArray rows = new JSONArray();
                    for (TvSync.Peer peer : found) {
                        rows.put(new JSONObject().put("id", peer.id).put("name", peer.name)
                                .put("model", peer.model).put("groups", peer.groups).put("address", peer.ip));
                    }
                    if (!running || Thread.currentThread().isInterrupted()) return;
                    peers = found;
                    reply = new JSONObject().put("name", host.name()).put("peers", rows)
                            .put("vpn", found.isEmpty() && TvSync.vpnInTheWay()).toString();
                } finally {
                    finding.set(false); // over before the reply goes out: the page may look again the moment it has it
                }
                writeJson(out, "200 OK", reply);
                return;
            }
            if (route.equals("/sync/cancel")) {
                TvSync.Call call = copying.getAndSet(null);
                if (call != null) call.cancel();
                syncResult(out, call == null ? "finished" : "cancelled");
                return;
            }
            String id = request.getString("id"), direction = request.getString("direction");
            boolean send = direction.equals("send");
            if (!send && !direction.equals("copy")) throw new JSONException("Unknown direction");
            TvSync.Peer target = null;
            for (TvSync.Peer p : peers) if (id.equals(p.id)) target = p;
            if (target == null) {
                syncResult(out, "missing");
                return;
            }
            if (!asking.compareAndSet(false, true)) {
                syncResult(out, "busy");
                return;
            }
            TvSync.Call call = new TvSync.Call();
            copying.set(call);
            String status;
            try {
                status = copyWith(call, target, send);
                restored = !send && "done".equals(status);
            } finally {
                // Over before the reply goes out: the page may start another copy the moment it has it.
                copying.compareAndSet(call, null);
                asking.set(false);
            }
            try {
                syncResult(out, status);
            } finally {
                if (restored && onRestored != null) onRestored.run();
            }
        } catch (JSONException invalid) {
            writeJson(out, "400 Bad Request", ok(false));
        }
    }

    /** Copies to or from another TV for the website: the result to answer with (done, busy, cancelled, failed…). */
    private String copyWith(TvSync.Call call, TvSync.Peer target, boolean send) throws IOException, JSONException {
        if (!running || !host.prepareCopy()) return "busy";
        return copied(call, send, call.send(target, host.name(), send ? new JSONObject(exportSetup(stores)) : null));
    }

    /** What the website is told of a copy the other TV answered with this result; a setup it sent is taken here. */
    String copied(TvSync.Call call, boolean send, TvSync.Result result) {
        boolean calledOff = !copying.compareAndSet(call, null) || !running;
        // A setup the other TV has taken is there now, whatever was asked here meanwhile: Cancel came too late for it.
        if (send && result == TvSync.Result.DONE) return "done";
        // One that came from the other TV isn't taken once Cancel was chosen, or WorldTV stopped.
        if (calledOff) return "cancelled";
        // Its settings, groups and own channels: Recent and the stats here stay, even when an older WorldTV sent its own.
        if (!send && result == TvSync.Result.DONE && !restore.appliedSetup(call.backup)) result = TvSync.Result.FAILED;
        return result.name().toLowerCase(Locale.ROOT);
    }

    private static void syncResult(OutputStream out, String status) throws IOException {
        writeJson(out, "200 OK", result(status));
    }

    /** What another TV is told of its call: {"result": status}. */
    private static String result(String status) {
        return "{\"result\":\"" + status + "\"}";
    }

    /** Whether a JSON body of an allowed size is coming; answers the request itself when not. */
    private static boolean jsonComing(OutputStream out, String contentType, int contentLength, int max) throws IOException {
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/json")) {
            writeJson(out, "415 Unsupported Media Type", "{\"ok\":false,\"error\":\"JSON content type required\"}");
            return false;
        }
        if (contentLength <= 0 || contentLength > max) {
            writeJson(out, "400 Bad Request", "{\"ok\":false,\"error\":\"Invalid size\"}");
            return false;
        }
        return true;
    }

    private String readJson(Input in, OutputStream out, String contentType, int contentLength) throws IOException {
        return readJson(in, out, contentType, contentLength, MAX_BODY_BYTES);
    }

    /** @param max the largest body taken */
    private String readJson(Input in, OutputStream out, String contentType, int contentLength, int max) throws IOException {
        if (!jsonComing(out, contentType, contentLength, max)) return null;
        if (contentLength > LARGE_BODY_BYTES && !in.takeLargeTurn()) {
            writeJson(out, "503 Service Unavailable", "{\"ok\":false,\"error\":\"Busy\"}");
            return null;
        }
        in.limit(bodyMs);
        // Kept as it arrives: a large size announced by a request that sends little takes no room.
        byte[] buf = Util.readStart(in, contentLength);
        in.limit(0);
        if (buf.length != contentLength) {
            writeJson(out, "400 Bad Request", "{\"ok\":false,\"error\":\"Incomplete upload\"}");
            return null;
        }
        return new String(buf, StandardCharsets.UTF_8);
    }

    /**
     * Whether a request let in at this count of WebAccess.revoked() still is, now that its body is here (an upload can
     * take half a minute); answers it when not.
     */
    private boolean stillLet(OutputStream out, int access) throws IOException {
        if (access == WebAccess.revoked()) return true;
        writeJson(out, WebAccess.siteOn(prefs) ? "401 Unauthorized" : "404 Not Found", ok(false));
        return false;
    }

    /** The code entered in a browser: the right one makes it a known one. */
    private void unlock(OutputStream out, String body) throws IOException {
        if (!WebAccess.codeOn(prefs)) { // turned off since the page asked for it
            writeJson(out, "200 OK", "{\"ok\":true}");
            return;
        }
        String cookie;
        try {
            cookie = webAccess.enter(new JSONObject(body).optString("code"));
        } catch (JSONException e) {
            writeJson(out, "400 Bad Request", "{\"ok\":false}");
            return;
        }
        String status = cookie != null ? "200 OK" : webAccess.waiting() ? "429 Too Many Requests" : "401 Unauthorized";
        writeResponse(out, status, "application/json", cookie != null ? cookie : "",
                ("{\"ok\":" + (cookie != null) + "}").getBytes(StandardCharsets.UTF_8));
    }

    /** Settings and own channels. */
    private void handleSite(Site web, OutputStream out, String route, String body, int access) throws IOException {
        String answer;
        try {
            JSONObject o = body == null ? null : new JSONObject(body);
            switch (route) {
                case "/stats.json":
                    answer = web.stats();
                    break;
                case "/settings.json":
                    answer = web.settings();
                    break;
                case "/channels.json":
                    answer = web.channels();
                    break;
                case "/settings/set":
                    answer = ok(web.set(o.getString("id"), o.getString("value")));
                    break;
                case "/settings/run":
                    answer = ok(web.run(o.getString("id")));
                    break;
                case "/channels/remove":
                    answer = ok(web.remove(o.getString("key")));
                    break;
                default:
                    answer = addChannels(web, o, access);
                    if (answer == null) {
                        stillLet(out, access);
                        return;
                    }
                    break;
            }
        } catch (JSONException e) {
            writeJson(out, "400 Bad Request", "{\"ok\":false}");
            return;
        } catch (IOException e) { // the screen didn't answer in time
            writeJson(out, "500 Internal Server Error", "{\"ok\":false}");
            return;
        }
        writeJson(out, "200 OK", answer);
    }

    private static String ok(boolean done) {
        return "{\"ok\":" + done + "}";
    }

    /** From a link, or from the text of a playlist file. Null when access was taken away while the link was read. */
    private static String addChannels(Site web, JSONObject o, int access) throws JSONException, IOException {
        boolean radio = o.optBoolean("radio");
        String name = o.optString("name").trim(), link = o.optString("link").trim();
        if (name.length() > 120) name = name.substring(0, 120);
        java.util.List<Channel> found = null;
        if (o.has("playlist")) {
            String text = o.getString("playlist");
            if (o.optBoolean("bytes")) text = Customs.fileText(text); // a file's bytes, not read as text by the page
            // A stream's own list of pieces has no channels in it.
            if (!text.contains("#EXT-X-")) found = Customs.parsePlaylist(radio, name, "", text);
        } else {
            if (!Customs.isLink(link)) return "{\"ok\":false,\"error\":\"link\"}";
            try {
                found = Customs.resolve(radio, name, link);
            } catch (IOException | RuntimeException e) {
                found = null;
            }
        }
        if (found == null || found.isEmpty()) return "{\"ok\":false,\"error\":\"" + (o.has("playlist") ? "file" : "read") + "\"}";
        if (access != WebAccess.revoked()) return null;
        java.util.List<Channel> added = web.add(radio, found);
        return new JSONObject().put("ok", true).put("added", added.size()).put("name", (added.isEmpty() ? found : added).get(0).name).toString();
    }

    private static void writeJson(OutputStream out, String status, String json) throws IOException {
        writeResponse(out, status, "application/json; charset=utf-8", "", json.getBytes(StandardCharsets.UTF_8));
    }

    /** Another TV: says who this TV is, or asks on screen and then takes or hands over the setup. */
    private void handleSync(Socket s, Input in, OutputStream out, String method, String path,
                            String contentType, int contentLength) throws IOException {
        if ("GET".equals(method) && TvSync.HELLO.equals(path)) {
            try {
                writeJson(out, "200 OK", new JSONObject()
                        .put("app", "WorldTV")
                        .put("id", TvSync.SELF_ID)
                        .put("name", host.name())
                        .put("model", host.model())
                        .put("version", host.version())
                        .put("groups", Util.array(prefs.getString("groups", "[]")).length())
                        .toString());
            } catch (JSONException e) {
                writeJson(out, "500 Internal Server Error", "{\"ok\":false}");
            }
            return;
        }
        boolean offer = TvSync.OFFER.equals(path);
        if (!"POST".equals(method) || (!offer && !TvSync.REQUEST.equals(path))) {
            writeJson(out, "404 Not Found", "{\"ok\":false}");
            return;
        }
        // Read before taking the turn to ask: another TV that sends slowly mustn't keep the others waiting.
        Asked asked = readAsked(s, in, out, contentType, contentLength, offer);
        // Read and taken apart, which is what takes several times its size. The question may now stay on screen for
        // a while, and the website's uploads mustn't wait for it.
        in.endLargeTurn();
        if (asked == null) return;
        if (!asking.compareAndSet(false, true)) { // one question at a time
            writeJson(out, "409 Conflict", "{\"ok\":false}");
            return;
        }
        SyncReply reply;
        try {
            reply = askOnScreen(s, in, asked);
        } finally {
            // Over before the reply goes out: the other TV may ask again the moment it has it.
            asking.set(false);
        }
        if (reply == null) return; // the other TV hung up
        try {
            writeJson(out, reply.status, reply.json);
        } finally {
            if (reply.restored && onRestored != null) onRestored.run();
        }
    }

    /** What to tell another TV, and whether its setup was taken. */
    private static final class SyncReply {
        final String status, json;
        final boolean restored;

        SyncReply(String status, String json, boolean restored) {
            this.status = status;
            this.json = json;
            this.restored = restored;
        }

        static SyncReply ok(String json) {
            return new SyncReply("200 OK", json, false);
        }
    }

    /** What another TV asks, taken from what it sent: the question for the screen, and the setup it offers (or null). */
    private static final class Asked {
        final TvSync.Question question;
        final String backup;

        Asked(TvSync.Question question, String backup) {
            this.question = question;
            this.backup = backup;
        }
    }

    /**
     * Reads what another TV sent and takes it apart; null once it was refused (and told so). All that is kept of a
     * large offer afterwards is the setup itself: what it arrived in and what it was read into end here.
     */
    private Asked readAsked(Socket s, Input in, OutputStream out, String contentType, int contentLength, boolean offer) throws IOException {
        String body = readJson(in, out, contentType, contentLength, offer ? MAX_BODY_BYTES : MAX_LINE_BYTES);
        if (body == null) return null;
        try {
            JSONObject o = new JSONObject(body);
            String backup = null;
            if (offer) {
                JSONObject b = o.getJSONObject("backup");
                if (!"WorldTV".equals(b.optString("app"))) throw new JSONException("Not a WorldTV backup");
                backup = b.toString();
            }
            return new Asked(new TvSync.Question(offer, TvSync.cleanName(o.optString("from"), s.getInetAddress().getHostAddress())), backup);
        } catch (JSONException e) {
            writeJson(out, "400 Bad Request", "{\"ok\":false}");
            return null;
        }
    }

    /**
     * Whether a TV declined twice in a row is asking again within a minute: then nobody is asked, or it could keep the
     * question on screen for good (review of 2026-12-31). Once isn't enough: Decline has the highlight, and is easily pressed.
     */
    private boolean declinedAgain(java.net.InetAddress from) {
        if (declined != null && System.nanoTime() - declinedAt > quietMs * 1_000_000L) declined = null;
        return declines >= 2 && from.equals(declined);
    }

    private void noteAnswer(java.net.InetAddress from, boolean allowed) {
        declines = allowed ? 0 : from.equals(declined) ? declines + 1 : 1;
        declined = allowed ? null : from;
        declinedAt = System.nanoTime();
    }

    /** Asks on screen and acts on the answer; null when the other TV hung up meanwhile. */
    private SyncReply askOnScreen(Socket s, Input in, Asked asked) throws IOException {
        if (declinedAgain(s.getInetAddress())) return SyncReply.ok(result("declined"));
        boolean offer = asked.question.offer;
        TvSync.Question q = asked.question;
        host.ask(q);
        boolean gone = false;
        long until = System.nanoTime() + TvSync.ANSWER_SECONDS * 1_000_000_000L;
        s.setSoTimeout(300);
        while (running && !gone && !q.settled() && System.nanoTime() < until) {
            try {
                gone = in.read() == -1; // cancelled on the other TV
            } catch (SocketTimeoutException stillWaiting) {
                // the other TV is waiting for the answer
            } catch (IOException e) {
                gone = true;
            }
        }
        Boolean answer = q.close();
        if (answer == null) {
            host.dismiss(q);
            return gone ? null : SyncReply.ok(result("timeout"));
        }
        noteAnswer(s.getInetAddress(), answer);
        if (!answer) return SyncReply.ok(result("declined"));
        if (!offer) return SyncReply.ok("{\"result\":\"done\",\"backup\":" + exportSetup(stores) + "}");
        // Taking the setup means taking it apart once more: one large piece of work at a time, as when it arrived.
        // The website's upload that is being read meanwhile is soon done; if not, the other TV hears this one is busy.
        if (!in.takeLargeTurn(restoreTurnMs)) return new SyncReply("503 Service Unavailable", "{\"ok\":false}", false);
        try {
            restore.applySetup(asked.backup);
        } catch (IOException | JSONException e) {
            return new SyncReply("500 Internal Server Error", "{\"ok\":false}", false);
        }
        return new SyncReply("200 OK", result("done"), true);
    }

    /** A line of a request's head, without its line end; null at the end of the stream. (The tests' server uses it too.) */
    static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
            if (buf.size() > MAX_LINE_BYTES) throw new IOException("Header line too long");
        }
        return b == -1 && buf.size() == 0 ? null : buf.toString("UTF-8");
    }

    /**
     * A request's input, which can be given a time by which what is read must have arrived: the socket's own
     * timeout only limits each read, which a device sending a byte at a time never reaches.
     */
    private static final class Input extends BufferedInputStream {
        private final Socket socket;
        private final Semaphore large;
        private boolean largeTurn;
        /** System.nanoTime() by which reading must be done; 0: no limit. */
        private long until;
        /** How much of the body the request said it has is still to be read. */
        private long unread;
        /** The socket's timeout as last set here. */
        private int timeout = READ_MS;

        Input(Socket socket, Semaphore large) throws IOException {
            super(socket.getInputStream());
            this.socket = socket;
            this.large = large;
        }

        /** What is read from now must arrive within ms; 0: each read waits up to READ_MS, as before. */
        void limit(long ms) {
            until = ms > 0 ? System.nanoTime() + ms * 1_000_000L : 0;
        }

        /** The request's head is read: a body of this length (as the request says) comes next. */
        void body(int contentLength) {
            unread = Math.max(0, contentLength);
        }

        /**
         * Reads what is left of the body and lets it go, within ms and no more than the largest body taken. A reply
         * sent before the body was read (busy, refused) would otherwise be followed by a reset as the connection
         * closes, and browsers report that as a network error instead of showing the reply.
         */
        void skipBody(long ms) throws IOException {
            long left = Math.min(unread, MAX_BODY_BYTES);
            if (left <= 0) return;
            socket.shutdownOutput(); // the reply is whole: the device may stop sending
            limit(ms);
            byte[] buf = new byte[(int) Math.min(left, 8192)];
            for (int n; left > 0 && (n = read(buf, 0, (int) Math.min(buf.length, left))) != -1; ) left -= n;
        }

        /** Takes this server's turn for a large body, kept until the request ends or it is let go; false while another has it. */
        boolean takeLargeTurn() {
            return takeLargeTurn(0);
        }

        /** The same, waiting up to ms for whoever has it. */
        boolean takeLargeTurn(long ms) {
            try {
                if (!largeTurn) largeTurn = large.tryAcquire(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return largeTurn;
        }

        /** Lets go of the turn, if this request has it: once is enough. */
        void endLargeTurn() {
            if (!largeTurn) return;
            largeTurn = false;
            large.release();
        }

        private void inTime() throws IOException {
            if (until == 0) return;
            long left = (until - System.nanoTime()) / 1_000_000L;
            if (left <= 0) throw new SocketTimeoutException("Request too slow");
            int wait = (int) Math.min(left, READ_MS);
            if (wait != timeout) { // only when it changes: it is the same for most of the time
                socket.setSoTimeout(wait);
                timeout = wait;
            }
        }

        @Override
        public synchronized int read() throws IOException {
            inTime();
            int b = super.read();
            if (b != -1 && unread > 0) unread--;
            return b;
        }

        @Override
        public synchronized int read(byte[] b, int off, int len) throws IOException {
            inTime();
            int n = super.read(b, off, len);
            if (n > 0) unread = Math.max(0, unread - n);
            return n;
        }
    }

    /**
     * A reply's output, which must be taken within a time from its first byte: the socket's timeout only limits reads,
     * and a device that stops reading a large reply (a backup, the diagnostics) would otherwise keep a worker writing
     * for many minutes. When the time is up the connection is closed, which ends the write.
     */
    private static final class Output extends FilterOutputStream {
        private final Socket socket;
        private final ScheduledExecutorService timer;
        private final long ms;
        /** Set by the first byte; null until then. */
        private ScheduledFuture<?> deadline;

        Output(Socket socket, ScheduledExecutorService timer, long ms) throws IOException {
            super(socket.getOutputStream());
            this.socket = socket;
            this.timer = timer;
            this.ms = ms;
        }

        private void started() {
            if (deadline != null || timer == null) return;
            try {
                deadline = timer.schedule(() -> BackupServer.close(socket), ms, TimeUnit.MILLISECONDS);
            } catch (RejectedExecutionException stopped) {
                // the server stopped, and closes the connection itself
            }
        }

        /** The reply is out (or the connection over): no deadline for it any more. */
        void taken() {
            if (deadline != null) deadline.cancel(false);
        }

        @Override
        public void write(int b) throws IOException {
            started();
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException { // all at once, not a byte at a time
            started();
            out.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            out.flush();
            taken(); // each reply is flushed once, when it is whole
        }
    }

    private static void writeResponse(OutputStream out, String status, String contentType, String extraHeaders, byte[] body)
            throws IOException {
        String header = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "X-Content-Type-Options: nosniff\r\n"
                + extraHeaders
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    /** Whether a setup this many bytes long as UTF-8 is more than a TV takes, downloads or sends on. */
    static boolean tooLarge(long utf8Bytes) {
        return utf8Bytes > MAX_BODY_BYTES;
    }

    /**
     * The same for a setup as text. Its length first: each character is at least a byte, and no copy is made of one
     * that is too long as it stands.
     */
    static boolean tooLarge(String setup) {
        return tooLarge(setup.length()) || tooLarge(setup.getBytes(StandardCharsets.UTF_8).length);
    }

    static void writeBackup(OutputStream out, byte[] body) throws IOException {
        if (tooLarge(body.length)) {
            writeJson(out, "413 Payload Too Large", ok(false));
            return;
        }
        writeResponse(out, "200 OK", "application/json; charset=utf-8",
                "Content-Disposition: attachment; filename=\"worldtv-backup.json\"\r\n", body);
    }

    /** Exports settings, groups, custom channels/stations, recents and stats as JSON: a backup, all of it. */
    static String exportBackup(Stores stores) {
        return export(stores, true);
    }

    /**
     * What a sync with another TV sends: settings, groups and the own channels and stations, nothing else (owner,
     * 2026-12-26). What was played (Recent, the stats) is each TV's own and stays there.
     */
    static String exportSetup(Stores stores) {
        return export(stores, false);
    }

    private static String export(Stores stores, boolean played) {
        SharedPreferences prefs = stores.main;
        JSONObject root = new JSONObject();
        try {
            root.put("app", "WorldTV");
            root.put("version", 1);
            JSONObject settings = new JSONObject();
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                String k = e.getKey();
                if (k != null && BackupRestore.isCopied(k) && e.getValue() instanceof String) {
                    settings.put(k, e.getValue());
                }
            }
            root.put("settings", settings);
            if (prefs.contains("groups")) root.put("groups", Util.array(prefs.getString("groups", "[]")));
            else root.put("favorites", Util.array(prefs.getString("favorites", "[]"))); // of older versions
            root.put("custom", Util.array(stores.custom.getString(Stores.CUSTOM, "[]")));
            if (!played) return root.toString();
            root.put("recents", Util.array(prefs.getString("recents", "[]")));
            String st = stores.stats.getString(Stores.STATS, null);
            if (st != null && !st.isEmpty()) {
                try {
                    root.put("stats", new JSONObject(st));
                } catch (JSONException ignored) {
                }
            }
            return root.toString(); // compact: the same setup stays under the size limit for longer
        } catch (JSONException e) {
            return root.toString();
        }
    }

    /** Every address this TV has on a network that is up, with its interface's name. */
    private static void eachAddress(java.util.function.BiConsumer<String, InetAddress> each) throws java.net.SocketException {
        Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
        while (ifs != null && ifs.hasMoreElements()) {
            NetworkInterface ni = ifs.nextElement();
            if (!ni.isUp() || ni.isLoopback()) continue;
            Enumeration<InetAddress> addrs = ni.getInetAddresses();
            while (addrs.hasMoreElements()) each.accept(ni.getName(), addrs.nextElement());
        }
    }

    /**
     * This TV's IPv4 address on the home network (e.g. 192.168.1.20), or null if it has none: other TVs are looked for
     * next to it, and the website is opened at it. Never a VPN's, where neither is answered ({@link TvSync#maySync}).
     */
    static String syncIp() {
        try {
            java.util.List<String[]> found = new java.util.ArrayList<>();
            eachAddress((name, addr) -> {
                if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.getHostAddress() != null) {
                    found.add(new String[]{name, addr.getHostAddress()});
                }
            });
            return homeAddress(found);
        } catch (Exception e) {
            return null;
        }
    }

    /** Whether a network interface is a VPN's, by its name. */
    static boolean isVpn(String name) {
        for (String vpn : new String[]{"tun", "tap", "ppp", "wg", "ipsec"}) if (name.startsWith(vpn)) return true;
        return false;
    }

    /**
     * Whether this TV is on a network at all: by an IPv4 address as {@link #syncIp} finds one, or by an IPv6 one on
     * a network that has only those (found by the review of 2026-12-28: there every stream that failed was told as
     * "no network", and nothing else was tried).
     */
    static boolean hasNetwork() {
        try {
            boolean[] any = {false};
            eachAddress((name, addr) -> any[0] |= reaches(addr));
            return any[0];
        } catch (Exception e) {
            return false;
        }
    }

    /** Whether an address is one of a network: not the TV's own loopback, nor the IPv6 one every interface gives itself. */
    static boolean reaches(InetAddress addr) {
        return !addr.isLoopbackAddress() && (addr instanceof Inet4Address || !addr.isLinkLocalAddress());
    }

    /**
     * The address on the home network among a TV's {interface, address} pairs: a 192.168 one first, then any other,
     * and only then one of a network the TV makes itself (Wi-Fi Direct, a hotspot), which a phone at home
     * can't reach (found in the review of 2026-12-28: with the home network on 10.0.0.x, a Wi-Fi Direct group's
     * 192.168.49.1 was the address shown, and TVs were looked for there). A VPN's never.
     */
    static String homeAddress(java.util.List<String[]> found) {
        String other = null, own = null;
        for (String[] f : found) {
            String name = f[0] == null ? "" : f[0];
            if (isVpn(name)) continue;
            if (name.startsWith("p2p") || name.startsWith("ap") || name.startsWith("dummy")) {
                if (own == null) own = f[1];
            } else if (f[1].startsWith("192.168.")) {
                return f[1];
            } else if (other == null) other = f[1];
        }
        return other != null ? other : own;
    }
}
