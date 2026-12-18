package app.worldtv;

import java.util.Map;

/**
 * Logos that didn't load. One that can't be shown at all (no such file, not a picture) isn't asked for again;
 * one that failed for now (no network yet, a timeout) is tried again a little later. A server that doesn't answer
 * at all is left alone for a while, longer each time it still doesn't while others do, so a page of its logos
 * doesn't hold up the downloads every minute.
 */
final class FailedImages {
    static final long RETRY_MS = 60_000;
    /**
     * How long a server that didn't answer is left alone: the first time (as long as a logo that failed for now),
     * the second time, and from then on.
     */
    static final long[] PAUSES_MS = {RETRY_MS, 5 * 60_000, 30 * 60_000};
    static final int MAX = 500, MAX_HOSTS = 100;
    /** When each may be tried again; Long.MAX_VALUE for never. Once full, the one looked at least recently goes. */
    private final Map<String, Long> retryAt = Util.recent(MAX);
    private final Map<String, Host> hosts = Util.recent(MAX_HOSTS);
    /** When a server last sent a picture: the network itself was working then. */
    private long reachedAt = Long.MIN_VALUE;

    private static final class Host {
        long failedAt, retryAt;
        int times; // the pause in PAUSES_MS
    }

    synchronized void add(String url, boolean forGood, long now) {
        retryAt.put(url, forGood ? Long.MAX_VALUE : now + RETRY_MS);
    }

    /** Not worth asking for right now. */
    synchronized boolean skip(String url, long now) {
        Long at = retryAt.get(url);
        if (at == null) return false;
        if (now < at) return true;
        retryAt.remove(url);
        return false;
    }

    /**
     * The server didn't answer at all (no such name, no connection, a timeout): it is left alone for a while. The
     * pause grows only when another server sent a picture since its last failure; otherwise the network itself may
     * have been down, and the server isn't blamed for that.
     */
    synchronized void unreachable(String url, long now) {
        String host = Util.host(url);
        if (host == null) return;
        Host h = hosts.get(host);
        if (h == null) hosts.put(host, h = new Host());
        else if (now < h.retryAt) return; // asked for before the pause began: already counted
        else if (reachedAt > h.failedAt) h.times = Math.min(h.times + 1, PAUSES_MS.length - 1);
        h.failedAt = now;
        h.retryAt = now + PAUSES_MS[h.times];
    }

    /** A picture came from this server: it answers again, and the network works. */
    synchronized void reached(String url, long now) {
        reachedAt = now;
        String host = Util.host(url);
        if (host != null) hosts.remove(host);
    }

    /** The server didn't answer lately: none of its pictures is asked for until its pause is over. */
    synchronized boolean paused(String url, long now) {
        String host = Util.host(url);
        Host h = host != null ? hosts.get(host) : null;
        return h != null && now < h.retryAt;
    }
}
