package app.worldtv;

import android.content.SharedPreferences;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** What the unit tests share: stand-ins for Android's parts, made-up channels, files and waiting. */
final class Fakes {
    private Fakes() {
    }

    /** What stats remembers as failed: a channel, or one stream of a channel whose other streams play. */
    static final class Failed {
        final Stats.Stream stream; // null for the whole channel
        final int fails, tries;

        Failed(Stats.Entry e, Stats.Stream s) {
            stream = s;
            fails = s == null ? e.fails : s.fails;
            tries = s == null ? e.tries : s.fails + s.works;
        }
    }

    static List<Failed> failed(Stats stats) {
        List<Failed> out = new ArrayList<>();
        for (Stats.Entry e : stats.entries.values()) {
            if (e.fails > 0) out.add(new Failed(e, null));
            for (Stats.Stream s : e.streams.values()) if (s.fails > 0) out.add(new Failed(e, s));
        }
        return out;
    }

    /** These, with the companion website turned on and no code asked for (at first it is off, and a code required). */
    static MemoryPrefs website(MemoryPrefs prefs) {
        WebAccess.turnSite(prefs, true);
        WebAccess.turnCode(prefs, false);
        return prefs;
    }

    /** SharedPreferences kept in memory, for pure JVM unit tests. */
    static class MemoryPrefs implements SharedPreferences {
        boolean failCommit;
        /** Written, then there is no memory left to go on with. */
        boolean noMemory;
        /** There is no memory left to read with. */
        boolean noMemoryToRead;
        int writes;
        private final Map<String, Object> data = new HashMap<>();

        @Override public Map<String, ?> getAll() { return new HashMap<>(data); }
        @Override public String getString(String key, String defValue) {
            if (noMemoryToRead) throw new OutOfMemoryError("made up");
            Object v = data.get(key);
            return v instanceof String ? (String) v : defValue;
        }
        @Override public Set<String> getStringSet(String key, Set<String> defValues) { return defValues; }
        @Override public int getInt(String key, int defValue) {
            Object v = data.get(key);
            return v instanceof Integer ? (Integer) v : defValue;
        }
        @Override public long getLong(String key, long defValue) {
            Object v = data.get(key);
            return v instanceof Long ? (Long) v : defValue;
        }
        @Override public float getFloat(String key, float defValue) {
            Object v = data.get(key);
            return v instanceof Float ? (Float) v : defValue;
        }
        @Override public boolean getBoolean(String key, boolean defValue) {
            Object v = data.get(key);
            return v instanceof Boolean ? (Boolean) v : defValue;
        }
        @Override public boolean contains(String key) { return data.containsKey(key); }
        @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

        @Override
        public Editor edit() {
            return new Editor() {
                private final Map<String, Object> pending = new HashMap<>();
                private final Set<String> removed = new HashSet<>();
                private boolean cleared;

                @Override public Editor putString(String k, String v) { pending.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { pending.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { pending.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { pending.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { pending.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
                @Override public Editor remove(String k) { removed.add(k); pending.remove(k); return this; }
                @Override public Editor clear() { cleared = true; pending.clear(); return this; }
                @Override public boolean commit() { apply(); if (noMemory) throw new OutOfMemoryError("made up"); return !failCommit; }
                @Override public void apply() {
                    writes++;
                    if (cleared) data.clear();
                    for (String r : removed) data.remove(r);
                    data.putAll(pending);
                }
            };
        }
    }

    /** A made-up TV channel with a stream at each url (no referrer, agent, quality or label; not geo-blocked). */
    static Channel channel(String id, String name, String... urls) {
        Channel c = new Channel(false, id, name);
        for (String url : urls) c.sources.add(new Channel.Source(url, null, null, null, null, false));
        return c;
    }

    /** A made-up radio station, "FM " and its id, with one stream. */
    static Channel station(String id) {
        Channel c = new Channel(true, id, "FM " + id);
        c.sources.add(new Channel.Source("https://radio.example/" + id, null, null, null, null, false));
        return c;
    }

    /** The channels' names, in their order. */
    static List<String> names(List<Channel> channels) {
        return Waits.names(channels);
    }

    /** A new, empty folder of its own. */
    static File tempDir() throws IOException {
        return Files.createTempDirectory("worldtv-test").toFile();
    }

    /** A file's text (UTF-8). */
    static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * Looks every 20 ms, up to ms, until it is there: for what another thread does. @return whether it got there
     * (looked at once more as time runs out)
     */
    static boolean waitUntil(BooleanSupplier there, long ms) throws InterruptedException {
        return Waits.until(there, ms, 20);
    }

    /** The same bytes gzipped, as guide files come. */
    static byte[] gzip(byte[] b) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(out)) {
            z.write(b);
        }
        return out.toByteArray();
    }
}
