package app.worldtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Time spent playing each channel and station, kept only on this device: a total per channel or
 * station, and per-day totals for TV and for radio (the last 60 days).
 */
final class Stats {
    static final class Entry {
        final String key, name, country;
        final boolean radio;
        long ms;

        Entry(String key, String name, String country, boolean radio, long ms) {
            this.key = key;
            this.name = name;
            this.country = country;
            this.radio = radio;
            this.ms = ms;
        }
    }

    private static final int MAX_ENTRIES = 300;
    private static final int KEEP_DAYS = 60;

    private final SharedPreferences prefs;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    /** "yyyy-MM-dd" → {TV ms, radio ms}. */
    private final Map<String, long[]> days = new HashMap<>();
    private boolean dirty;

    Stats(SharedPreferences prefs) {
        this.prefs = prefs;
        try {
            JSONObject o = new JSONObject(prefs.getString("stats", "{}"));
            JSONArray a = o.optJSONArray("ch");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.getJSONObject(i);
                    Entry en = new Entry(e.getString("k"), e.optString("n"), e.optString("c"),
                            e.optBoolean("r"), e.optLong("ms"));
                    entries.put(en.key, en);
                }
            }
            JSONObject d = o.optJSONObject("days");
            if (d != null) {
                for (Iterator<String> it = d.keys(); it.hasNext(); ) {
                    String day = it.next();
                    JSONArray v = d.getJSONArray(day);
                    days.put(day, new long[]{v.optLong(0), v.optLong(1)});
                }
            }
        } catch (JSONException ignored) {
        }
    }

    private static String day(Date d) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(d);
    }

    void add(Channel c, long ms) {
        if (c == null || ms <= 0) return;
        Entry e = entries.get(c.key());
        if (e == null) {
            e = new Entry(c.key(), c.name, c.country, c.radio, 0);
            entries.put(e.key, e);
        }
        e.ms += ms;
        long[] t = days.get(day(new Date()));
        if (t == null) days.put(day(new Date()), t = new long[2]);
        t[c.radio ? 1 : 0] += ms;
        dirty = true;
    }

    long msFor(String key) {
        Entry e = entries.get(key);
        return e == null ? 0 : e.ms;
    }

    boolean isEmpty() {
        return entries.isEmpty();
    }

    long total(boolean radio) {
        long sum = 0;
        for (Entry e : entries.values()) if (e.radio == radio) sum += e.ms;
        return sum;
    }

    /** Time over the last {@code n} days, today included. */
    long lastDays(int n, boolean radio) {
        Calendar cal = Calendar.getInstance();
        long sum = 0;
        for (int i = 0; i < n; i++) {
            long[] t = days.get(day(cal.getTime()));
            if (t != null) sum += t[radio ? 1 : 0];
            cal.add(Calendar.DAY_OF_YEAR, -1);
        }
        return sum;
    }

    int count(boolean radio) {
        int n = 0;
        for (Entry e : entries.values()) if (e.radio == radio && e.ms >= 60_000) n++;
        return n;
    }

    List<Entry> top(boolean radio, int n) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : entries.values()) if (e.radio == radio && e.ms >= 60_000) out.add(e);
        Collections.sort(out, (a, b) -> Long.compare(b.ms, a.ms));
        return out.size() > n ? out.subList(0, n) : out;
    }

    /** Country code → time, TV and radio together, largest first. */
    List<Map.Entry<String, Long>> topCountries(int n) {
        Map<String, Long> m = new HashMap<>();
        for (Entry e : entries.values()) {
            if (e.country == null || e.country.length() != 2) continue;
            Long v = m.get(e.country);
            m.put(e.country, (v == null ? 0 : v) + e.ms);
        }
        List<Map.Entry<String, Long>> out = new ArrayList<>();
        for (Map.Entry<String, Long> x : m.entrySet()) if (x.getValue() >= 60_000) out.add(x);
        Collections.sort(out, (a, b) -> Long.compare(b.getValue(), a.getValue()));
        return out.size() > n ? out.subList(0, n) : out;
    }

    void clear() {
        entries.clear();
        days.clear();
        dirty = true;
        save();
    }

    void save() {
        if (!dirty) return;
        dirty = false;
        // Keep the busiest channels and recent days so the stored data stays small.
        List<Entry> all = new ArrayList<>(entries.values());
        Collections.sort(all, (a, b) -> Long.compare(b.ms, a.ms));
        if (all.size() > MAX_ENTRIES) {
            for (Entry e : all.subList(MAX_ENTRIES, all.size())) entries.remove(e.key);
        }
        Calendar cutoff = Calendar.getInstance();
        cutoff.add(Calendar.DAY_OF_YEAR, -KEEP_DAYS);
        String oldest = day(cutoff.getTime());
        days.keySet().removeIf(d -> d.compareTo(oldest) < 0);
        try {
            JSONObject o = new JSONObject();
            JSONArray a = new JSONArray();
            for (Entry e : entries.values()) {
                a.put(new JSONObject().put("k", e.key).put("n", e.name).put("c", e.country)
                        .put("r", e.radio).put("ms", e.ms));
            }
            o.put("ch", a);
            JSONObject d = new JSONObject();
            for (Map.Entry<String, long[]> x : days.entrySet()) {
                d.put(x.getKey(), new JSONArray().put(x.getValue()[0]).put(x.getValue()[1]));
            }
            o.put("days", d);
            prefs.edit().putString("stats", o.toString()).apply();
        } catch (JSONException ignored) {
        }
    }
}
