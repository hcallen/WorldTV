package app.worldtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class Util {
    private Util() {}

    /** A country's ISO code, in capitals: GB for iptv-org's "UK". */
    static String isoCode(String code) {
        String c = code.toUpperCase(Locale.ROOT);
        return c.equals("UK") ? "GB" : c;
    }

    /** Emoji flag for a two-letter country code. */
    static String flag(String code) {
        if (code == null || code.length() != 2) return "🌐";
        String c = isoCode(code);
        char a = c.charAt(0), b = c.charAt(1);
        if (a < 'A' || a > 'Z' || b < 'A' || b > 'Z') return "🌐";
        return new String(Character.toChars(0x1F1E6 + (a - 'A'))) + new String(Character.toChars(0x1F1E6 + (b - 'A')));
    }

    /** JSON string value, "" when missing or null (org.json's optString turns null into "null"). */
    static String opt(JSONObject o, String key) {
        Object v = o.opt(key);
        return (v == null || v == JSONObject.NULL) ? "" : v.toString();
    }

    /** A saved list; empty when what was saved can't be read. */
    static JSONArray array(String json) {
        try {
            return new JSONArray(json);
        } catch (JSONException | RuntimeException e) {
            return new JSONArray();
        }
    }

    static String optNull(JSONObject o, String key) {
        String s = opt(o, key).trim();
        return s.isEmpty() ? null : s;
    }

    /** Something holds more than it may: it would the next time too. */
    static final class TooLarge extends IOException {
        TooLarge(long max) {
            super("Too large: more than " + max + " bytes");
        }
    }

    /**
     * Copies a stream to its end.
     *
     * @throws TooLarge when it holds more than {@code max} bytes
     */
    static long copy(InputStream in, OutputStream out, long max) throws IOException {
        byte[] buf = new byte[16384];
        long total = 0;
        for (int n; (n = in.read(buf)) != -1; ) {
            total += n;
            if (total > max) throw new TooLarge(max);
            out.write(buf, 0, n);
        }
        return total;
    }

    /**
     * Read in pieces put together once at the end: a buffer that grows copies all of itself at every doubling,
     * and once more to its size, several times what was read (a live playlist is read every few seconds).
     *
     * @throws TooLarge when the stream holds more than {@code max} bytes
     */
    static byte[] readAll(InputStream in, int max) throws IOException {
        List<byte[]> full = new ArrayList<>();
        byte[] piece = new byte[16384];
        int at = 0;
        long total = 0;
        for (int n; (n = in.read(piece, at, piece.length - at)) != -1; ) {
            total += n;
            if (total > max) throw new TooLarge(max);
            at += n;
            if (at == piece.length) {
                full.add(piece);
                piece = new byte[piece.length];
                at = 0;
            }
        }
        byte[] out = new byte[(int) total];
        int to = 0;
        for (byte[] p : full) {
            System.arraycopy(p, 0, out, to, p.length);
            to += p.length;
        }
        System.arraycopy(piece, 0, out, to, at);
        return out;
    }

    /** The first {@code max} bytes of a stream, or all of it when it is shorter. */
    static byte[] readStart(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
        byte[] buf = new byte[8192];
        for (int n; out.size() < max && (n = in.read(buf, 0, Math.min(buf.length, max - out.size()))) != -1; ) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /**
     * Whether a time is less than {@code maxMs} before now. One in the future (noted while the clock was ahead) isn't:
     * it would otherwise stay "recent" until the clock caught up.
     */
    static boolean fresh(long at, long now, long maxMs) {
        return at <= now && now - at < maxMs;
    }

    /** A link's server name in lower-case letters; null when it has none or isn't a link. */
    static String host(String url) {
        try {
            String host = new java.net.URL(url).getHost();
            return host == null || host.isEmpty() ? null : host.toLowerCase(Locale.ROOT);
        } catch (java.net.MalformedURLException e) {
            return null;
        }
    }

    /** Where a line's text starts: after the byte order marks and blank space before it. */
    static int textStart(String line) {
        return textStart(line, 0, line.length());
    }

    /** {@link #textStart(String)} of the part of {@code s} from {@code from} to {@code to}. */
    static int textStart(String s, int from, int to) {
        while (from < to && (s.charAt(from) == '\uFEFF' || Character.isWhitespace(s.charAt(from)))) from++;
        return from;
    }

    /** A thread, not started yet, by the name it is listed under; a daemon one doesn't keep WorldTV running. */
    static Thread thread(Runnable task, String name, int priority, boolean daemon) {
        Thread t = new Thread(task, name);
        t.setPriority(priority);
        t.setDaemon(daemon);
        return t;
    }

    /**
     * Has {@code work} done by another thread (the screen's own) and waits for what it gives. Given up on after
     * {@code startMs} only if it hasn't started by then, and then it never runs; once it runs it is waited for, up to
     * {@code runMs} more (found in the review of 2026-12-28: the website was told "That did not work" for a long list
     * of channels that was being added just then, and was).
     */
    static <T> T doneBy(java.util.concurrent.Executor thread, java.util.concurrent.Callable<T> work, long startMs, long runMs) throws IOException {
        boolean[] state = new boolean[2]; // started, given up
        java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(() -> {
            synchronized (state) {
                if (state[1]) throw new java.util.concurrent.CancellationException();
                state[0] = true;
            }
            return work.call();
        });
        thread.execute(task);
        try {
            try {
                return task.get(startMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.TimeoutException notYet) {
                synchronized (state) {
                    if (!state[0]) {
                        state[1] = true;
                        throw new IOException(notYet);
                    }
                }
                return task.get(runMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException | java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** A map that keeps the lists used most recently, {@code max} items in all; the newest list always stays. */
    static <V> Map<String, List<V>> recentLists(int max) {
        return Collections.synchronizedMap(new java.util.LinkedHashMap<String, List<V>>(16, 0.75f, true) {
            @Override
            public List<V> put(String key, List<V> list) {
                List<V> before = super.put(key, list);
                int total = 0;
                for (List<V> l : values()) total += l.size();
                // Oldest use first; the one just added is last.
                for (java.util.Iterator<Map.Entry<String, List<V>>> it = entrySet().iterator(); total > max && size() > 1; ) {
                    total -= it.next().getValue().size();
                    it.remove();
                }
                return before;
            }
        });
    }

    /** A map that keeps only the {@code max} entries used most recently. */
    static <V> Map<String, V> recent(int max) {
        return Collections.synchronizedMap(new java.util.LinkedHashMap<String, V>(max + 1, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > max;
            }
        });
    }

    /** Bytes as lowercase hex digits. */
    static String hex(byte[] bytes) {
        StringBuilder hex = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            hex.append(Character.forDigit((b & 255) >>> 4, 16));
            hex.append(Character.forDigit(b & 15, 16));
        }
        return hex.toString();
    }

    /** SHA-256 of a text, as 64 lowercase hex digits. */
    static String sha256Hex(String text) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible); // every Android has it
        }
    }

    interface Step {
        void run() throws Exception;
    }

    /**
     * Whether a step went through. Any exception is a failure, also one without a message, and a system service
     * that refuses (a SecurityException, for one) doesn't escape to close WorldTV.
     */
    static boolean succeeds(Step step) {
        try {
            step.run();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Ending of a file that is still being written. */
    static final String PART = ".part";

    interface Sink {
        void write(OutputStream out) throws IOException;
    }

    /**
     * Writes a file under another name first and renames it when it is complete, so a failed or interrupted
     * write never replaces a good copy. Each write has its own unfinished file: two can run at once.
     */
    static void writeAtomically(File dest, Sink sink) throws IOException {
        writeAtomically(dest, false, sink);
    }

    /**
     * @param sync written through to storage before it replaces the old file, so a power cut can't leave an empty
     *             file in its place: for lists that take long to make again, not for each logo (it takes time)
     */
    static void writeAtomically(File dest, boolean sync, Sink sink) throws IOException {
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) {
            throw new IOException("Can't save " + dest.getName());
        }
        File tmp = File.createTempFile(dest.getName() + ".", PART, parent);
        boolean ok = false;
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                sink.write(out);
                if (sync) out.getFD().sync();
            }
            // Renaming replaces the old file in one step; if it fails, the old one stays as it was.
            if (!tmp.renameTo(dest)) throw new IOException("Can't save " + dest.getName());
            ok = true;
        } finally {
            if (!ok) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
        }
    }

    /** Deletes what writes left unfinished in a folder (WorldTV was closed meanwhile); ones still growing stay. */
    static void deleteUnfinished(File folder, long now) {
        File[] parts = folder.listFiles((dir, name) -> name.endsWith(PART));
        if (parts == null) return;
        for (File f : parts) {
            if (now - f.lastModified() > UNFINISHED_MS) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    static final long UNFINISHED_MS = 10 * 60_000;

    /**
     * Keeps a folder of downloads within limits: deletes what writes left unfinished, then, once the files that
     * match are more than {@code maxFiles} or {@code maxBytes}, the ones used least recently (by their time) until
     * no more than {@code maxFiles} and {@code keepBytes} are left. The one used last always stays.
     *
     * @param which the files that count, or null for all
     * @param keepBytes at most maxBytes; less leaves room, so it isn't trimmed again at the next download
     */
    static void trim(File folder, java.io.FileFilter which, int maxFiles, long maxBytes, long keepBytes, long now) {
        deleteUnfinished(folder, now);
        File[] files = folder.listFiles(which);
        if (files == null) return;
        long[] used = new long[files.length]; // read once: a file may change while sorting
        Integer[] order = new Integer[files.length];
        long total = 0;
        for (int i = 0; i < files.length; i++) {
            used[i] = files[i].lastModified();
            order[i] = i;
            total += files[i].length();
        }
        if (files.length <= maxFiles && total <= maxBytes) return;
        java.util.Arrays.sort(order, (a, b) -> Long.compare(used[b], used[a])); // the last used first
        long bytes = 0;
        for (int k = 0; k < order.length; k++) {
            File f = files[order[k]];
            bytes += f.length();
            if (k > 0 && (k >= maxFiles || bytes > keepBytes)) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }
    }

    static final long MINUTE_MS = 60_000, HOUR_MS = 60 * MINUTE_MS, DAY_MS = 24 * HOUR_MS;

    /** Milliseconds until the clock starts its next step (a minute, a quarter of an hour); a second at least, so a timer that is early isn't late. */
    static long untilNext(long now, long step) {
        return Math.max(1000, step - Math.floorMod(now, step));
    }

    /** The TV's memory: how much it has, how much is free. All 0 where Android doesn't say. */
    static android.app.ActivityManager.MemoryInfo memory(android.content.Context c) {
        android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(android.content.Context.ACTIVITY_SERVICE);
        if (am != null) am.getMemoryInfo(info);
        return info;
    }
}
