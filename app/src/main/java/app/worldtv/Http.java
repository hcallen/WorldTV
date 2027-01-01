package app.worldtv;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

final class Http {
    static final String UA = "WorldTV/1.0 (Android TV)";
    private static final long DEFAULT_MAX_DOWNLOAD_BYTES = 100L * 1024 * 1024;
    /** The most of a text reply (a list from the radio directory, a release's details) that is read. */
    private static final int MAX_TEXT_BYTES = 20 * 1024 * 1024;
    /** How long a download waits to connect, and for each part of the reply, unless it says otherwise. */
    static int CONNECT_MS = 15000, READ_MS = 30000;

    /**
     * How long a whole download may take, unless it comes at STEADY bytes a second or more: a server that sends a
     * little now and then would keep it going without end (audit, 2026-12-31).
     */
    static int WHOLE_MS = 60_000, STEADY = 4_000;

    private Http() {}

    /** Opens a GET connection, following redirects (http to https too; https to http never). */
    static HttpURLConnection open(String url) throws IOException {
        return open(url, true, null);
    }

    /** As {@link #open(String)}, for a server that is given only this long to be reached and to answer. */
    static HttpURLConnection open(String url, int connectMs, int readMs) throws IOException {
        return open(url, true, null, connectMs, readMs);
    }

    /** Opens an HTTPS-only GET connection, rejecting cleartext URLs and https-to-http downgrades. */
    static HttpURLConnection openHttps(String url) throws IOException {
        return open(url, false, null);
    }

    // ------------------------------------------------------------------ conditional downloads

    private static final String ETAG = "ETag", MODIFIED = "Last-Modified";

    /**
     * Beside a downloaded file: what the server said identifies its content (ETag, Last-Modified), to ask next
     * time only for something newer. Its time says when the server was last asked (see {@link #checkedAt}).
     */
    private static File metaFile(File f) {
        return new File(f.getPath() + ".etag");
    }

    /**
     * The validators kept for a file: ETag and Last-Modified, each null when the server sent none; null when
     * there is no such file (a "not modified" would leave nothing) or none were kept.
     */
    private static String[] kept(File f) {
        if (f == null || !f.exists()) return null;
        try (InputStream in = new java.io.FileInputStream(metaFile(f))) {
            String[] lines = new String(Util.readAll(in, 16 * 1024), StandardCharsets.UTF_8).split("\n", -1);
            if (lines.length >= 2) return new String[]{empty(lines[0]), empty(lines[1])};
        } catch (IOException | RuntimeException none) {
            // a plain download, then
        }
        return null;
    }

    private static String empty(String s) {
        return s.isEmpty() ? null : s;
    }

    /** The validators a reply came with. */
    private static String[] validators(HttpURLConnection c) {
        return new String[]{c.getHeaderField(ETAG), c.getHeaderField(MODIFIED)};
    }

    /**
     * Keeps the validators of a file that was just written (once it is complete, never before), or forgets them
     * when the server sent none. Ones that can't be kept are forgotten: the next time, it is downloaded again.
     */
    static void keep(File f, String[] v) {
        File meta = metaFile(f);
        if (v != null && (v[0] != null || v[1] != null)) {
            String text = (v[0] != null ? v[0] : "") + "\n" + (v[1] != null ? v[1] : "") + "\n";
            if (Util.succeeds(() -> Util.writeAtomically(meta, out -> out.write(text.getBytes(StandardCharsets.UTF_8))))) {
                return;
            }
        }
        //noinspection ResultOfMethodCallIgnored
        meta.delete();
    }

    /**
     * Whether the server said {@code have} is still current (304 Not Modified). Then the file stays exactly as
     * it is, and only the time of the check is noted (see {@link #checkedAt}): what identifies it is written
     * again only when the server changed that.
     *
     * @param sent the validators the request was sent with
     */
    private static boolean unchanged(HttpURLConnection c, File have, String[] sent) throws IOException {
        if (c.getResponseCode() != HttpURLConnection.HTTP_NOT_MODIFIED) return false;
        String[] now = validators(c);
        if (now[0] == null) now[0] = sent[0]; // a 304 need not repeat them
        if (now[1] == null) now[1] = sent[1];
        if (!java.util.Arrays.equals(now, sent) || !metaFile(have).setLastModified(System.currentTimeMillis())) {
            keep(have, now);
        }
        return true;
    }

    /**
     * When the server was last asked for a file's content: when it was downloaded, or last found unchanged since;
     * 0 when there is no such file. The file itself keeps the time of its content. A time in the future (the clock
     * was ahead then) says nothing of when it was asked.
     */
    static long checkedAt(File f) {
        if (!f.exists()) return 0;
        long now = System.currentTimeMillis(), file = f.lastModified(), meta = metaFile(f).lastModified();
        return Math.max(file <= now ? file : 0, meta <= now ? meta : 0); // 0 for a file that isn't there
    }

    /** Whether the server says there is no such file, without downloading it. */
    static boolean isMissing(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod("HEAD");
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", UA);
            int code = c.getResponseCode();
            return code == HttpURLConnection.HTTP_NOT_FOUND || code == HttpURLConnection.HTTP_GONE;
        } finally {
            c.disconnect();
        }
    }

    /** The server answered with an error. */
    static final class Status extends IOException {
        final int code;

        Status(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }

    /**
     * Whether asking again later is pointless: the address itself is wrong, the server says the file isn't
     * there, or it is larger than may be downloaded. No network, a timeout, a busy server (408, 429, 5xx) may all be
     * over in a minute.
     */
    static boolean isGone(IOException e) {
        if (e instanceof java.net.MalformedURLException || e instanceof Util.TooLarge || e instanceof TooLong) return true;
        if (!(e instanceof Status)) return false;
        int code = ((Status) e).code;
        return code >= 400 && code < 500 && code != 408 && code != 429;
    }

    /** Whether the server didn't answer at all: no such name, no connection, or no reply in time. */
    static boolean isUnreachable(IOException e) {
        return e instanceof java.net.UnknownHostException || e instanceof java.net.SocketTimeoutException
                || e instanceof java.net.ConnectException || e instanceof java.net.NoRouteToHostException;
    }

    /** Whether a server takes a connection now; nothing is sent to it. Its name's lookup can take half a minute and more without an answer. */
    static boolean answers(String host, int port) {
        java.net.InetAddress[] all;
        try {
            all = java.net.InetAddress.getAllByName(host);
        } catch (java.net.UnknownHostException | RuntimeException e) {
            return false;
        }
        // One of each kind: a network can offer IPv6 that leads nowhere, or have nothing else.
        for (boolean six : new boolean[]{false, true}) {
            for (java.net.InetAddress a : all) {
                if (a instanceof java.net.Inet6Address != six) continue;
                try (java.net.Socket socket = new java.net.Socket()) {
                    socket.connect(new java.net.InetSocketAddress(a, port), 1_500);
                    return true;
                } catch (IOException | RuntimeException e) {
                    break;
                }
            }
        }
        return false;
    }

    /**
     * Whether a server is within the home network, which is reached without the internet.
     *
     * @param lookUp whether a name may be looked up, which can take long; else only an address in numbers is at home
     */
    static boolean isAtHome(String host, boolean lookUp) {
        if (!lookUp && host.indexOf(':') < 0 && !host.matches("[0-9]+(\\.[0-9]+){3}") || host.isEmpty()) return false;
        try {
            java.net.InetAddress a = java.net.InetAddress.getByName(host);
            return a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                    || a instanceof java.net.Inet6Address && (a.getAddress()[0] & 0xFE) == 0xFC; // a home's own IPv6
        } catch (java.net.UnknownHostException | RuntimeException e) {
            return false;
        }
    }

    /** Whether it is a link to the web: http:// or https://, in any case. */
    static boolean isWebLink(String s) {
        return begins(s, "http://") || begins(s, "https://");
    }

    private static boolean begins(String s, String prefix) {
        return s.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /** @param validators an earlier download's ETag and Last-Modified, to be told when nothing changed; or null */
    private static HttpURLConnection open(String url, boolean allowHttp, String[] validators) throws IOException {
        return open(url, allowHttp, validators, CONNECT_MS, READ_MS);
    }

    private static HttpURLConnection open(String url, boolean allowHttp, String[] validators, int connectMs, int readMs)
            throws IOException {
        // Whatever is fetched (a list, a playlist, a logo): asked for over https, it is never taken over http, not
        // where the server sends it on either. Only what was asked for over http may come that way, and only until it
        // is sent on to https: from there it stays on https too.
        String u = url;
        for (int i = 0; i < 6; i++) {
            URL parsed = new URL(u);
            String proto = parsed.getProtocol();
            if ("https".equalsIgnoreCase(proto)) allowHttp = false;
            if (allowHttp) {
                if (!"http".equalsIgnoreCase(proto) && !"https".equalsIgnoreCase(proto)) {
                    throw new IOException("Unsupported URL scheme: " + proto);
                }
            } else if (!"https".equalsIgnoreCase(proto)) {
                throw new IOException("HTTPS required");
            }
            java.net.URLConnection conn = parsed.openConnection();
            if (!(conn instanceof HttpURLConnection)) {
                throw new IOException("Not an HTTP connection");
            }
            HttpURLConnection c = (HttpURLConnection) conn;
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", UA);
            if (validators != null) {
                if (validators[0] != null) c.setRequestProperty("If-None-Match", validators[0]);
                if (validators[1] != null) c.setRequestProperty("If-Modified-Since", validators[1]);
            }
            int code = c.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && validators != null) return c;
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("Redirect without location");
                URL next = new URL(parsed, loc);
                if (!allowHttp && !"https".equalsIgnoreCase(next.getProtocol())) {
                    throw new IOException("Refusing redirect downgrade to " + next.getProtocol());
                }
                u = next.toString();
                continue;
            }
            if (code >= 400) {
                c.disconnect();
                throw new Status(code);
            }
            return c;
        }
        throw new IOException("Too many redirects");
    }

    static byte[] getBytes(String url, int maxBytes) throws IOException {
        return getBytes(url, maxBytes, true, CONNECT_MS, READ_MS, 0, 0);
    }

    /** @param timeoutMs how long to wait to connect, and for each part of the reply */
    static byte[] getBytes(String url, int maxBytes, int timeoutMs) throws IOException {
        return getBytes(url, maxBytes, timeoutMs, 0);
    }

    /** @param totalMs how long the whole download may take, looked at as each part arrives; 0 for as long as it takes */
    static byte[] getBytes(String url, int maxBytes, int timeoutMs, int totalMs) throws IOException {
        return getBytes(url, maxBytes, true, timeoutMs, timeoutMs, totalMs, 0);
    }

    static byte[] getBytesHttps(String url, int maxBytes) throws IOException {
        return getBytes(url, maxBytes, false, CONNECT_MS, READ_MS, 0, 0);
    }

    private static byte[] getBytes(String url, int maxBytes, boolean allowHttp, int connectMs, int readMs,
                                   int totalMs, int steady) throws IOException {
        long start = System.nanoTime();
        HttpURLConnection c = open(url, allowHttp, null, connectMs, readMs);
        try (InputStream in = totalMs > 0 ? within(c.getInputStream(), start, totalMs, steady) : c.getInputStream()) {
            return Util.readAll(in, maxBytes);
        } finally {
            c.disconnect();
        }
    }

    /**
     * A download that was still arriving when its time was up: it would be the next time too (a live stream given as
     * a picture's address). Its server answered, so it is no timeout: nothing else of that server's waits for it.
     */
    static final class TooLong extends IOException {
        TooLong(int totalMs) {
            super("Still downloading after " + totalMs + " ms");
        }
    }

    /**
     * The same reply, given up on ({@link TooLong}) when more of it still arrives after totalMs from start (nanoTime).
     *
     * @param steady bytes a second: a reply that has come at least that fast over all is waited for however long it
     *               takes (a big list on a slow connection); 0 when none is, whatever its pace
     */
    private static InputStream within(InputStream reply, long start, int totalMs, int steady) {
        return new java.io.FilterInputStream(reply) {
            private long came;

            @Override
            public int read() throws IOException {
                int b = super.read();
                inTime(b, 1);
                return b;
            }

            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                int n = super.read(b, off, len);
                inTime(n, n);
                return n;
            }

            /** @param read what a read gave: -1 at the end, which is never too late */
            private void inTime(int read, int bytes) throws IOException {
                if (read == -1) return;
                came += bytes;
                if (tooLong(System.nanoTime() - start, came, totalMs, steady)) throw new TooLong(totalMs);
            }
        };
    }

    /** Whether a reply still arriving after so long (nanoseconds), with so much of it there, is given up on. */
    static boolean tooLong(long tookNanos, long came, int totalMs, int steady) {
        return tookNanos > totalMs * 1_000_000L && (steady <= 0 || came * 1_000_000_000L < steady * tookNanos);
    }

    static String getString(String url) throws IOException {
        return new String(getBytes(url, MAX_TEXT_BYTES), StandardCharsets.UTF_8);
    }

    /** @param timeoutMs to be reached, and between the parts of the answer; totalMs for all of it, unless it comes at a steady pace ({@link #within}) */
    static String getString(String url, int timeoutMs, int totalMs, int steady) throws IOException {
        return new String(getBytes(url, MAX_TEXT_BYTES, true, timeoutMs, timeoutMs, totalMs, steady), StandardCharsets.UTF_8);
    }

    static String getStringHttps(String url) throws IOException {
        return new String(getBytesHttps(url, MAX_TEXT_BYTES), StandardCharsets.UTF_8);
    }

    /**
     * Downloads to a unique temp file first, so a failed download never replaces a good cached copy. When an
     * earlier download is there and {@code ifChanged}, the server is asked only for something newer: if it has
     * nothing, the file is left exactly as it is (see {@link #unchanged}). Otherwise (Refresh channel list, which
     * also repairs a damaged copy) it is downloaded in full. Servers that don't say what identifies their files
     * are simply downloaded from each time.
     *
     * @return whether the file was replaced
     */
    static boolean download(String url, File dest, boolean ifChanged) throws IOException {
        return download(url, dest, true, DEFAULT_MAX_DOWNLOAD_BYTES, ifChanged, true);
    }

    /** HTTPS-only download with a maximum size cap, in any case. */
    static void downloadHttps(String url, File dest, long maxBytes) throws IOException {
        download(url, dest, false, maxBytes, false, false);
    }

    private static boolean download(String url, File dest, boolean allowHttp, long maxBytes, boolean ifChanged,
                                    boolean remember) throws IOException {
        long start = System.nanoTime();
        return get(url, allowHttp, dest, ifChanged, remember, reply -> {
            InputStream in = within(reply, start, WHOLE_MS, STEADY);
            Util.writeAtomically(dest, out -> Util.copy(in, out, maxBytes));
            return Boolean.TRUE;
        }) != null;
    }

    /** Makes a file from what a download brings. */
    interface Save<T> {
        /** @return what was made of it, never null */
        T save(InputStream in) throws IOException;
    }

    /**
     * Downloads {@code dest}'s content, asking only for something newer when {@code ifChanged} and an earlier
     * download is there: if the server has nothing newer, the file is left exactly as it is (see
     * {@link #unchanged}). Otherwise save makes the file from what arrives, and once it is complete (never
     * before), what the server said identifies that content is kept, to ask with it next time.
     *
     * @return what save made, or null when the server said the file is still current
     */
    static <T> T getIfChanged(String url, boolean allowHttp, File dest, boolean ifChanged, Save<T> save) throws IOException {
        return get(url, allowHttp, dest, ifChanged, true, save);
    }

    /** @param remember whether to keep what the server said identifies the content, to ask with it next time */
    private static <T> T get(String url, boolean allowHttp, File dest, boolean ifChanged, boolean remember,
                             Save<T> save) throws IOException {
        String[] sent = ifChanged ? kept(dest) : null;
        HttpURLConnection c = open(url, allowHttp, sent);
        try {
            if (sent != null && unchanged(c, dest, sent)) return null;
            String[] v = validators(c);
            T made;
            try (InputStream in = c.getInputStream()) {
                made = save.save(in);
            }
            if (remember) keep(dest, v);
            return made;
        } finally {
            c.disconnect();
        }
    }

    /**
     * A downloaded file turned out unreadable: what the server said about it is forgotten and it is due at
     * once, so the next time it is downloaded in full rather than found "not modified".
     */
    static void forget(File f) {
        keep(f, null);
        //noinspection ResultOfMethodCallIgnored: then it is due after the Refresh lists interval, still in full
        f.setLastModified(0);
    }
}
