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
import java.util.TreeSet;
import java.util.function.LongSupplier;

/**
 * Time spent playing each channel and station, kept only on this device: a total per channel or
 * station (and per year, for the yearly recap), per-day totals for TV and for radio (about a year),
 * and how often each stream was tried and failed.
 */
final class Stats {
    /** One of a channel's streams. */
    static final class Stream {
        String name;
        long ms;
        int works, fails;   // how often it played and how often it didn't, while other streams did
        int views;          // how many times it was watched: see Entry.views
        boolean failing;    // it didn't play the last time
        long lastFail;
        final Map<Integer, Long> years = new HashMap<>(); // year → ms
    }

    /** Time on a channel, or on one of its streams when it has several. */
    static final class Play {
        final Entry entry;
        final Stream stream; // null when it isn't known which (or there is only one)
        final String url;    // the stream's address, or null
        final long ms;

        Play(Entry entry, String url, Stream stream, long ms) {
            this.entry = entry;
            this.url = url;
            this.stream = stream;
            this.ms = ms;
        }
    }

    static final class Entry {
        final String key, name, country;
        final boolean radio;
        long ms;
        String json;                                      // the channel itself, so Stats can play it
        final Map<Integer, Long> years = new HashMap<>(); // year → ms
        int tries, fails, failStreak;                     // plays started, gave up, gave up in a row
        /**
         * How many times it was watched or listened to: chosen, and then played for ten seconds ({@link #countView}).
         * Not {@link #tries}: those count every start, also the ones that never played.
         */
        int views;
        long lastFail;                                    // when it last gave up (wall clock)
        /** Its place in the order they were last played in, the latest the highest; 0 when that isn't known (an older save). */
        long played;

        Entry(String key, String name, String country, boolean radio, long ms) {
            this.key = key;
            this.name = name;
            this.country = country;
            this.radio = radio;
            this.ms = ms;
        }

        /** For channels with several streams: address → time. */
        final Map<String, Stream> streams = new HashMap<>();

        long yearMs(int year) {
            Long v = years.get(year);
            return v == null ? 0 : v;
        }
    }

    static final long MINUTE = Util.MINUTE_MS;
    /**
     * What adds up to less is no time watched or listened: it is left out of the lists here, a day with less isn't
     * a day watched, and {@link #watched} says none. The same ten seconds that make a visit one more time watched
     * (owner, 2026-12-18: one threshold everywhere, Stats too; it was a minute here).
     */
    static final long WATCHED = PlayCounter.COUNTS_AFTER_MS;
    static final long DAY = Util.DAY_MS;
    /** How long a stream that failed is skipped by default (Settings, Skip failed streams for). */
    static final int DEFAULT_SKIP_DAYS = 7;
    /**
     * A stream that failed the last time it was tried is skipped (and hidden, when that's turned on) for this
     * long; {@link Long#MAX_VALUE} until it is restored.
     */
    private volatile long skipFailedFor = DEFAULT_SKIP_DAYS * DAY;

    private static final int MAX_ENTRIES = 300;
    private static final int LATEST = 50; // of all, those played last: kept too
    private static final int MAX_STREAMS = 10; // kept per channel, besides as many that failed
    private static final int KEEP_DAYS = 400; // a full year for the recap, plus a little
    /** So many days with something stored must follow a day before anything is dropped as too old for it. */
    private static final int SURE_DAYS = 7;

    private final SharedPreferences prefs;
    final Map<String, Entry> entries = new LinkedHashMap<>();
    /** "yyyy-MM-dd" → {TV ms, radio ms, TV bytes, radio bytes}. */
    private final Map<String, long[]> days = new HashMap<>();
    // Independent of the bounded channel and day histories. TV first, radio second.
    private final long[] lifetime = new long[2];
    private final long[] lifetimeBytes = new long[2];
    /** The highest {@link Entry#played} so far. */
    private long lastPlayed;
    private boolean dirty;
    /** Changes to what counts as failing since WorldTV started; see {@link #hiddenChanges}. */
    private final java.util.concurrent.atomic.AtomicInteger hiddenChanges = new java.util.concurrent.atomic.AtomicInteger();

    Stats(SharedPreferences prefs) {
        this.prefs = prefs;
        try {
            JSONObject o = new JSONObject(prefs.getString(Stores.STATS, "{}"));
            JSONArray totals = o.optJSONArray("lifetime");
            JSONArray byteTotals = o.optJSONArray("lifetimeBytes");
            JSONArray a = o.optJSONArray("ch");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    try {
                        JSONObject e = a.getJSONObject(i);
                        String key = e.getString("k");
                        if ((key.startsWith("tv:custom:") || key.startsWith("radio:custom:")) && e.has("j")) {
                            try {
                                key = Channel.fromJson(new JSONObject(e.getString("j"))).key();
                            } catch (JSONException ignored) {
                                // Keep historical totals even when the stream snapshot is unreadable.
                            }
                        }
                        Entry en = new Entry(key, e.optString("n"), e.optString("c"),
                                e.optBoolean("r"), e.optLong("ms"));
                        en.json = e.optString("j", null);
                        readYears(e.optJSONObject("y"), en.years);
                        JSONArray streams = e.optJSONArray("s");
                        for (int k = 0; streams != null && k < streams.length(); k++) {
                            JSONObject x = streams.getJSONObject(k);
                            Stream st = new Stream();
                            st.name = x.optString("n");
                            st.ms = x.optLong("ms");
                            readYears(x.optJSONObject("y"), st.years);
                            // A save from before streams had years. (One with years, all of them too old to be
                            // kept, says so with an empty "y": its time isn't this year's.)
                            if (!x.has("y") && st.ms > 0) st.years.put(thisYear(), st.ms);
                            st.works = x.optInt("o");
                            st.views = x.optInt("v");
                            st.fails = x.optInt("f");
                            st.failing = x.optBoolean("x");
                            st.lastFail = x.optLong("lf");
                            en.streams.put(x.getString("u"), st);
                        }
                        en.tries = e.optInt("t");
                        en.views = e.optInt("v");
                        en.fails = e.optInt("f");
                        en.failStreak = e.optInt("fs");
                        en.lastFail = e.optLong("lf");
                        en.played = e.optLong("p");
                        lastPlayed = Math.max(lastPlayed, en.played);
                        Entry same = entries.put(en.key, en);
                        if (same != null) addTo(en, same); // an own channel that was stored under two ids
                    } catch (JSONException ignored) {
                    }
                }
            }
            JSONObject d = o.optJSONObject("days");
            if (d != null) {
                for (Iterator<String> it = d.keys(); it.hasNext(); ) {
                    try {
                        String day = it.next();
                        JSONArray v = d.getJSONArray(day);
                        days.put(day, new long[]{v.optLong(0), v.optLong(1), v.optLong(2), v.optLong(3)});
                    } catch (JSONException ignored) {
                    }
                }
            }
            // Older saves kept no totals and may have dropped channels or days. The two histories overlap,
            // so use the larger surviving total for each mode, never their sum. With a total kept, the channels'
            // times don't count: in multi-view every pane's time is its channel's, but only one's is time tuned in.
            if (totals == null) for (Entry e : entries.values()) lifetime[e.radio ? 1 : 0] += e.ms;
            for (int i = 0; i < lifetime.length; i++) {
                long recent = 0, recentBytes = 0;
                for (long[] times : days.values()) {
                    recent += times[i];
                    recentBytes += times[2 + i];
                }
                lifetime[i] = Math.max(lifetime[i], Math.max(recent, totals == null ? 0 : totals.optLong(i)));
                lifetimeBytes[i] = Math.max(recentBytes, byteTotals == null ? 0 : byteTotals.optLong(i));
            }
        } catch (JSONException ignored) {
        }
    }

    /**
     * Adds the times and counts of an entry for the same channel. How it and its streams do is as the one that failed
     * last has it, but what works in the one played last works: a success has no time of its own.
     */
    private static void addTo(Entry e, Entry other) {
        Entry playedLast = other.played > e.played ? other : e.played > other.played ? e : null;
        int failStreak = playedLast != null && playedLast.failStreak == 0 ? 0 : (other.lastFail > e.lastFail ? other : e).failStreak;
        e.ms += other.ms;
        for (Map.Entry<Integer, Long> y : other.years.entrySet()) e.years.merge(y.getKey(), y.getValue(), Long::sum);
        for (Map.Entry<String, Stream> s : other.streams.entrySet()) {
            Stream mine = e.streams.get(s.getKey());
            if (mine == null) {
                e.streams.put(s.getKey(), s.getValue());
                continue;
            }
            Stream last = playedLast == null ? null : playedLast == e ? mine : s.getValue();
            boolean works = last != null && last.works > 0 && !last.failing;
            mine.ms += s.getValue().ms;
            for (Map.Entry<Integer, Long> y : s.getValue().years.entrySet()) mine.years.merge(y.getKey(), y.getValue(), Long::sum);
            mine.works += s.getValue().works;
            mine.fails += s.getValue().fails;
            mine.views += s.getValue().views;
            if (s.getValue().lastFail > mine.lastFail) {
                mine.failing = s.getValue().failing;
                mine.lastFail = s.getValue().lastFail;
            }
            if (works) mine.failing = false;
        }
        e.tries += other.tries;
        e.views += other.views;
        e.fails += other.fails;
        e.failStreak = failStreak;
        e.lastFail = Math.max(e.lastFail, other.lastFail);
        e.played = Math.max(e.played, other.played);
    }

    private static void readYears(JSONObject y, Map<Integer, Long> into) {
        if (y == null) return;
        for (Iterator<String> it = y.keys(); it.hasNext(); ) {
            String yr = it.next();
            try {
                into.put(Integer.parseInt(yr), y.optLong(yr));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    /**
     * This year and last (as {@link #keptUpTo} has it).
     *
     * @param lastYear the year before this one: worked out once for a whole save, not for every channel and stream
     * @param always   written even when there is none (a stream's: see where they're read)
     */
    private static void writeYears(Map<Integer, Long> years, int lastYear, JSONObject into, boolean always) throws JSONException {
        JSONObject yrs = new JSONObject();
        for (Map.Entry<Integer, Long> x : years.entrySet()) {
            if (x.getKey() >= lastYear) yrs.put(String.valueOf(x.getKey()), x.getValue());
        }
        if (always || yrs.length() > 0) into.put("y", yrs);
    }

    private static final ThreadLocal<SimpleDateFormat> DAY_FMT = new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
            return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        }
    };

    private static SimpleDateFormat dayFormat() {
        SimpleDateFormat format = DAY_FMT.get();
        format.setTimeZone(java.util.TimeZone.getDefault());
        return format;
    }

    static String day(Date d) {
        return dayFormat().format(d);
    }

    /** The time it is, for the days and years; a test sets its own. */
    static LongSupplier clock = System::currentTimeMillis;

    private static Calendar now() {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(clock.getAsLong());
        return cal;
    }

    private static String today() {
        return day(now().getTime());
    }

    /**
     * The day the days and years kept are counted back from: not today, which the clock may have wrong (years ahead,
     * everything would be too old, and gone for good), but the last day stored that {@link #SURE_DAYS} days up to
     * yesterday bear out. With fewer days than that, the last one stored before today; with none, today.
     */
    private Calendar keptUpTo() {
        Calendar cal = now();
        java.util.NavigableSet<String> before = new TreeSet<>(days.keySet()).headSet(day(cal.getTime()), false).descendingSet();
        if (before.isEmpty()) return cal;
        // With fewer, the oldest: a clock that jumped ahead has put the newer ones there itself, and they bear
        // nothing out until there are enough of them.
        String last = before.last();
        if (before.size() >= SURE_DAYS) {
            Iterator<String> it = before.iterator();
            for (int i = 0; i < SURE_DAYS; i++) last = it.next();
        }
        try {
            Date parsed = dayFormat().parse(last);
            if (parsed != null) cal.setTime(parsed);
        } catch (java.text.ParseException ignored) {
            // today, then
        }
        return cal;
    }

    private static int thisYear() {
        return now().get(Calendar.YEAR);
    }

    private Entry entry(Channel c) {
        Entry e = entries.get(c.key());
        if (e == null) {
            e = new Entry(c.key(), c.name, c.country, c.radio, 0);
            entries.put(e.key, e);
        }
        if (e.json == null) {
            try {
                e.json = c.toJson().toString();
            } catch (JSONException ignored) {
            }
        }
        return e;
    }

    /** @param stream the address of the stream played and how it's shown, or null when the channel has only one */
    void add(Channel c, String stream, String streamName, long ms) {
        add(c, stream, streamName, ms, true);
    }

    /**
     * @param total whether it also counts as time tuned in (in multi-view only one pane's time does)
     * @return the year it was added to
     */
    int add(Channel c, String stream, String streamName, long ms, boolean total) {
        int y = thisYear();
        if (c == null || ms <= 0) return y;
        Entry e = entry(c);
        e.ms += ms;
        e.played = ++lastPlayed;
        if (total) lifetime[c.radio ? 1 : 0] += ms;
        if (stream != null) {
            Stream s = e.streams.get(stream);
            if (s == null) e.streams.put(stream, s = new Stream());
            s.name = streamName;
            s.ms += ms;
            s.years.merge(y, ms, Long::sum);
        }
        e.years.put(y, e.yearMs(y) + ms);
        if (total) {
            String today = today();
            long[] t = days.get(today);
            if (t == null) days.put(today, t = new long[4]);
            t[c.radio ? 1 : 0] += ms;
        }
        dirty = true;
        return y;
    }

    /**
     * What a channel, and its stream, played just now wasn't watched after all ({@link PlayCounter#failed}). The time
     * tuned in stays: the TV was on.
     *
     * @param y the year it was added to ({@link #add})
     */
    void takeBack(Channel c, String stream, long ms, int y) {
        Entry e = entries.get(c.key());
        if (e == null || ms <= 0) return;
        e.ms = Math.max(0, e.ms - ms);
        e.years.computeIfPresent(y, (year, t) -> Math.max(0, t - ms));
        Stream s = stream == null ? null : e.streams.get(stream);
        if (s != null) {
            s.ms = Math.max(0, s.ms - ms);
            s.years.computeIfPresent(y, (year, t) -> Math.max(0, t - ms));
        }
        dirty = true;
    }

    /** Adds real network bytes streamed for TV or radio playback. */
    synchronized void addBytes(boolean radio, long bytes) {
        if (bytes <= 0) return;
        int idx = radio ? 1 : 0;
        lifetimeBytes[idx] += bytes;
        String today = today();
        long[] t = days.get(today);
        if (t == null) days.put(today, t = new long[4]);
        t[2 + idx] += bytes;
        dirty = true;
    }

    /**
     * One more time watched: counted by {@link PlayCounter} once a visit has played for ten seconds ({@link PlayCounter#COUNTS_AFTER_MS}).
     *
     * @param stream the address of the stream that is counted, or null to count the channel itself
     * @param by     1, or -1 to take one back ({@link PlayCounter#failed})
     */
    void countView(Channel c, String stream, int by) {
        Entry e = c == null ? null : entries.get(c.key());
        if (e == null) return;
        if (stream == null) {
            e.views = Math.max(0, e.views + by);
        } else {
            Stream s = e.streams.get(stream);
            if (s == null) return;
            s.views = Math.max(0, s.views + by);
        }
        dirty = true;
    }

    /** How many times a group's entry was watched: its own stream when it is tied to one of several, else the channel. */
    int timesWatched(Channel c) {
        return (int) watched(c)[0];
    }

    /** For how long a group's entry was watched, counted as {@link #timesWatched} is. */
    long timeWatched(Channel c) {
        return watched(c)[1];
    }

    /** The times and the time {times, ms} a group's entry was watched. */
    private long[] watched(Channel c) {
        return watched(c, c.groupStream() < 0 ? null : c.groupStreamUrl());
    }

    /**
     * The times and the time {times, ms} a channel was watched. The time has the same threshold as a time watched
     * (owner, 2026-12-18): what adds up to less than {@link #WATCHED} is no time watched.
     *
     * @param stream the address of one of its streams, for that stream alone; null for the channel
     */
    long[] watched(Channel c, String stream) {
        Entry e = entries.get(c.key());
        if (e == null) return new long[2];
        Stream s = stream == null ? null : e.streams.get(stream);
        if (stream != null && s == null) return new long[2];
        long ms = s != null ? s.ms : e.ms;
        return new long[]{s != null ? s.views : e.views, ms >= WATCHED ? ms : 0};
    }

    /** A play was started. */
    void tried(Channel c) {
        if (c == null) return;
        Entry e = entry(c);
        e.tries++;
        try { // kept as it is now: its streams' addresses change over time
            e.json = c.toJson().toString();
        } catch (JSONException ignored) {
        }
        dirty = true;
    }

    /** The stream started playing: it's working again, and so is the channel. */
    void worked(Channel c, int stream) {
        Entry e = c == null ? null : entries.get(c.key());
        if (e == null) return;
        if (e.failStreak > 0) {
            e.failStreak = 0;
            dirty = true;
            hiddenChanges.incrementAndGet();
        }
        if (stream < 0 || stream >= c.sources.size()) return;
        String url = c.sources.get(stream).url;
        Stream s = e.streams.get(url);
        if (s == null) {
            if (c.sources.size() < 2) return; // streams count by themselves only when there are several, as in streamFailed
            e.streams.put(url, s = new Stream()); // its first play counts too: "failed 1 of 2", not "1 of 1"
        }
        s.works++;
        if (s.failing) hiddenChanges.incrementAndGet();
        s.failing = false;
        dirty = true;
    }

    /** Only this stream failed so far; nothing is noted for a channel without others. */
    void streamFailed(Channel c, int stream, String name) {
        if (c == null || c.sources.size() < 2 || stream < 0 || stream >= c.sources.size()) return;
        Entry e = entry(c);
        String url = c.sources.get(stream).url;
        Stream s = e.streams.get(url);
        if (s == null) e.streams.put(url, s = new Stream());
        s.name = name;
        s.fails++;
        s.failing = true;
        s.lastFail = System.currentTimeMillis();
        dirty = true;
        hiddenChanges.incrementAndGet();
    }

    /** Every stream for the channel failed: that counts for the channel, not for each stream. */
    void failed(Channel c) {
        if (c == null) return;
        Entry e = entry(c);
        for (Channel.Source source : c.sources) {
            Stream s = e.streams.get(source.url);
            if (s == null || !s.failing) continue;
            s.fails = Math.max(0, s.fails - 1); // the mark stays, for when another one works again
        }
        e.fails++;
        e.failStreak++;
        e.lastFail = System.currentTimeMillis();
        dirty = true;
        hiddenChanges.incrementAndGet();
    }

    /**
     * Changes whenever something is noted as failing or as working again (it only ever grows), so a list worked
     * out from what is failing need not be worked out again while it stays the same.
     */
    int hiddenChanges() {
        return hiddenChanges.get();
    }

    private java.util.Set<String> failedInCountries = java.util.Collections.emptySet();
    private int failedInCountriesFor = -1;

    /**
     * The countries with a radio station that has ever failed, which Hide failed may leave out: the directory's
     * number of their stations can't be the one shown then. Worked out again only when what fails changes.
     */
    java.util.Set<String> radioFailedIn() {
        int now = hiddenChanges.get();
        if (now == failedInCountriesFor) return failedInCountries;
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Entry e : entries.values()) {
            if (!e.radio || e.country == null) continue;
            boolean failed = e.failStreak > 0 || e.lastFail > 0;
            for (Stream st : e.streams.values()) failed |= st.failing;
            if (failed) out.add(e.country);
        }
        failedInCountries = out;
        failedInCountriesFor = now;
        return out;
    }

    /**
     * @param days how long what failed is skipped; 0 for until it is restored
     * @return whether that changed
     */
    boolean skipFailedFor(int days) {
        long ms = days <= 0 ? Long.MAX_VALUE : days * DAY;
        if (ms == skipFailedFor) return false;
        skipFailedFor = ms;
        hiddenChanges.incrementAndGet(); // what counts as failing changed
        return true;
    }

    /** The stream failed the last time it was tried, within the time it is skipped for. */
    boolean streamFailing(Channel c, int stream) {
        Entry e = entries.get(c.key());
        Stream s = e == null ? null : e.streams.get(c.sources.get(stream).url);
        return s != null && s.failing && stillSkipped(s.lastFail, System.currentTimeMillis());
    }

    /**
     * Whether a failure at that time is within the time failed streams are skipped for. One dated in the future (the
     * TV's clock was ahead then) isn't: it would count until the clock caught up, which may be never.
     */
    private boolean stillSkipped(long failedAt, long now) {
        return Util.fresh(failedAt, now, skipFailedFor);
    }

    /**
     * The stream failed while its channel has others, so it counts by itself (the Guide shows the channel with
     * another one). A channel's only stream failing is the channel failing: recentlyFailed().
     */
    boolean oneOfSeveralFailing(Channel c, int stream) {
        return c.sources.size() > 1 && streamFailing(c, stream);
    }

    /**
     * Didn't play the last time, within the time it is skipped for: every stream in one go, or one by one over several
     * visits (nobody waits for a long list of broken streams to be tried to the end).
     */
    boolean recentlyFailed(Channel c) {
        Entry e = entries.get(c.key());
        if (e == null) return false;
        if (e.failStreak > 0 && stillSkipped(e.lastFail, System.currentTimeMillis())) return true;
        if (c.sources.size() < 2 || e.streams.size() < c.sources.size()) return false;
        for (int i = 0; i < c.sources.size(); i++) if (!streamFailing(c, i)) return false;
        return true;
    }

    /** Whether anything counts as not working now. */
    boolean hasFailing() {
        long now = System.currentTimeMillis();
        for (Entry e : entries.values()) {
            if (e.failStreak > 0 && stillSkipped(e.lastFail, now)) return true;
            for (Stream s : e.streams.values()) if (s.failing && stillSkipped(s.lastFail, now)) return true;
        }
        return false;
    }

    /** Everything counts as working again until it fails the next time; the totals stay. */
    void forgetFailing() {
        boolean any = false;
        for (Entry e : entries.values()) {
            any |= markedFailing(e);
            e.failStreak = 0;
            for (Stream s : e.streams.values()) s.failing = false;
        }
        if (any) hiddenChanges.incrementAndGet();
        dirty = true;
        save();
    }

    /** The channel or station as it was last played, or null for entries recorded before this was kept. */
    Channel channel(Entry e) {
        if (e.json == null) return null;
        try {
            return Channel.fromJson(new JSONObject(e.json));
        } catch (JSONException ex) {
            return null;
        }
    }

    long msFor(String key) {
        Entry e = entries.get(key);
        return e == null ? 0 : e.ms;
    }

    long total(boolean radio) {
        return lifetime[radio ? 1 : 0];
    }

    long totalBytes(boolean radio) {
        return lifetimeBytes[radio ? 1 : 0];
    }

    long totalBytes() {
        return lifetimeBytes[0] + lifetimeBytes[1];
    }

    private long[] dayTotals(Calendar cal) {
        long[] t = days.get(day(cal.getTime()));
        return t == null ? new long[4] : t;
    }

    /** What the given slots of each day add up to over the last {@code n} days, today included. */
    private synchronized long recent(int n, int... slots) {
        Calendar cal = now();
        long sum = 0;
        for (int i = 0; i < n; i++) {
            long[] t = dayTotals(cal);
            for (int slot : slots) sum += t[slot];
            cal.add(Calendar.DAY_OF_YEAR, -1);
        }
        return sum;
    }

    /** What the given slots add up to over the days whose "yyyy-MM-dd" starts with {@code prefix} (a year or a month). */
    private synchronized long within(String prefix, int... slots) {
        long sum = 0;
        for (Map.Entry<String, long[]> d : days.entrySet()) {
            if (d.getKey().startsWith(prefix)) for (int slot : slots) sum += d.getValue()[slot];
        }
        return sum;
    }

    private static final int TV_MS = 0, RADIO_MS = 1, TV_BYTES = 2, RADIO_BYTES = 3;

    /** Time over the last {@code n} days, today included. */
    long lastDays(int n, boolean radio) {
        return recent(n, radio ? RADIO_MS : TV_MS);
    }

    /** Streamed bytes over the last {@code n} days, today included. */
    long lastDaysBytes(int n, boolean radio) {
        return recent(n, radio ? RADIO_BYTES : TV_BYTES);
    }

    long lastDaysBytes(int n) {
        return recent(n, TV_BYTES, RADIO_BYTES);
    }

    /** Streamed bytes in the given calendar month (1 = January). */
    long monthBytes(int year, int month) {
        return within(String.format(Locale.ROOT, "%04d-%02d-", year, month), TV_BYTES, RADIO_BYTES);
    }

    /** Streamed bytes this calendar month. */
    long thisMonthBytes() {
        Calendar now = now();
        return monthBytes(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1);
    }

    long yearBytes(int year, boolean radio) {
        return within(year + "-", radio ? RADIO_BYTES : TV_BYTES);
    }

    long yearBytes(int year) {
        return within(year + "-", TV_BYTES, RADIO_BYTES);
    }

    /** The steps a chart's time scale can go up by, in minutes: round amounts of time. */
    private static final int[] CHART_STEPS = {1, 2, 5, 10, 15, 20, 30, 60, 120, 180, 240, 300, 360, 600, 720, 1200, 1500,
            3000, 6000, 12000, 15000, 30000, 60000};

    /**
     * How far apart a chart's time scale marks are, in ms: a round amount of time, as few marks as the tallest bar
     * needs, at most {@value #CHART_MARKS}. The app's and the website's Stats charts both use it.
     *
     * @param series pairs of times (TV, radio), each bar the two together
     */
    static long chartStep(List<long[]> series) {
        long tallest = 0;
        for (long[] v : series) tallest = Math.max(tallest, v[0] + v[1]);
        for (int minutes : CHART_STEPS) {
            long step = minutes * 60_000L;
            if (tallest <= step * CHART_MARKS) return step;
        }
        long step = CHART_STEPS[CHART_STEPS.length - 1] * 60_000L;
        while (tallest > step * CHART_MARKS) step *= 10;
        return step;
    }

    /** The most marks a chart's time scale has, above 0. */
    static final int CHART_MARKS = 4;

    /** Formats a byte count cleanly using decimal units (KB / MB / GB), matching StreamHealth's Mbps/kbps units. */
    static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 MB";
        if (bytes < 1_000_000L) return Math.max(1, Math.round(bytes / 1_000.0)) + " KB";
        if (bytes < 100_000_000L) return String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0);
        if (bytes < 1_000_000_000L) return Math.round(bytes / 1_000_000.0) + " MB";
        return String.format(Locale.ROOT, "%.2f GB", bytes / 1_000_000_000.0);
    }

    /** {TV, radio} for each of the last {@code n} days, oldest first, ending today. */
    List<long[]> dailySeries(int n) {
        List<long[]> out = new ArrayList<>();
        Calendar cal = now();
        cal.add(Calendar.DAY_OF_YEAR, -(n - 1));
        for (int i = 0; i < n; i++) {
            long[] t = dayTotals(cal);
            out.add(new long[]{t[0], t[1]});
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return out;
    }

    private boolean active(Calendar cal) {
        long[] t = dayTotals(cal);
        return t[0] + t[1] >= WATCHED;
    }

    /** Days in a row with something watched ({@link #WATCHED}), ending today (or yesterday, if today hasn't started yet). */
    int currentStreak() {
        Calendar cal = now();
        if (!active(cal)) cal.add(Calendar.DAY_OF_YEAR, -1);
        int n = 0;
        while (n < KEEP_DAYS && active(cal)) {
            n++;
            cal.add(Calendar.DAY_OF_YEAR, -1);
        }
        return n;
    }

    /** Longest run of active days kept, or within one year when {@code year} > 0. */
    int longestStreak(int year) {
        TreeSet<String> active = new TreeSet<>();
        for (Map.Entry<String, long[]> d : days.entrySet()) {
            if (d.getValue()[0] + d.getValue()[1] < WATCHED) continue;
            if (year > 0 && !d.getKey().startsWith(year + "-")) continue;
            active.add(d.getKey());
        }
        int best = 0, run = 0;
        String prev = null;
        Calendar cal = Calendar.getInstance();
        for (String d : active) {
            boolean follows = false;
            if (prev != null) {
                try {
                    Date parsed = dayFormat().parse(prev);
                    if (parsed != null) {
                        cal.setTime(parsed);
                        cal.add(Calendar.DAY_OF_YEAR, 1);
                        follows = day(cal.getTime()).equals(d);
                    }
                } catch (java.text.ParseException ignored) {
                }
            }
            run = follows ? run + 1 : 1;
            best = Math.max(best, run);
            prev = d;
        }
        return best;
    }

    /** Average time on active days over the last {@code n} days. */
    long averagePerActiveDay(int n) {
        Calendar cal = now();
        long sum = 0;
        int active = 0;
        for (int i = 0; i < n; i++) {
            long[] t = dayTotals(cal);
            if (t[0] + t[1] >= WATCHED) {
                sum += t[0] + t[1];
                active++;
            }
            cal.add(Calendar.DAY_OF_YEAR, -1);
        }
        return active == 0 ? 0 : sum / active;
    }

    int count(boolean radio) {
        int n = 0;
        for (Entry e : entries.values()) if (e.radio == radio && e.ms >= WATCHED) n++;
        return n;
    }

    /**
     * What was played longest, in one year or (with 0) ever. Streams can show different things, so each one counts by
     * itself; time from before streams were told apart is listed for the channel.
     */
    List<Play> plays(boolean radio, int year, int n) {
        return plays(e -> e.radio == radio, year, n);
    }

    /** Every channel's and station's streams played in a country (ISO code, GB for UK), longest first. */
    List<Play> playsIn(String country, int year, Boolean radio) {
        return plays(e -> (radio == null || e.radio == radio) && country.equals(countryCode(e)), year, Integer.MAX_VALUE);
    }

    private static String countryCode(Entry e) {
        if (e.country == null || e.country.length() != 2 || e.country.equals(TvRepository.UNSORTED)) return null;
        return Util.isoCode(e.country);
    }

    private List<Play> plays(java.util.function.Predicate<Entry> which, int year, int n) {
        List<Play> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (!which.test(e)) continue;
            long rest = year > 0 ? e.yearMs(year) : e.ms;
            for (Map.Entry<String, Stream> x : e.streams.entrySet()) {
                Stream s = x.getValue();
                Long inYear = year > 0 ? s.years.get(year) : Long.valueOf(s.ms);
                long ms = inYear == null ? 0 : inYear;
                rest -= ms;
                if (ms >= WATCHED) out.add(new Play(e, x.getKey(), s, ms));
            }
            if (rest >= WATCHED) out.add(new Play(e, null, null, rest));
        }
        Collections.sort(out, (a, b) -> Long.compare(b.ms, a.ms));
        return out.size() > n ? out.subList(0, n) : out;
    }

    /** How many a list of the most watched holds: channels, stations and countries. */
    static final int TOP = 5;

    /** Country code → time, TV and radio together, largest first. */
    List<Map.Entry<String, Long>> topCountries(int n) {
        return countriesBy(0, n);
    }

    /** Country codes with something watched ({@link #WATCHED}), largest first; {@code year} > 0 counts only that year. */
    List<Map.Entry<String, Long>> countriesBy(int year, int n) {
        return countriesBy(year, n, null);
    }

    /** @param radio only radio (true) or only TV (false); null for both together */
    List<Map.Entry<String, Long>> countriesBy(int year, int n, Boolean radio) {
        Map<String, Long> m = new HashMap<>();
        for (Entry e : entries.values()) {
            if (radio != null && e.radio != radio) continue;
            String code = countryCode(e);
            if (code == null) continue;
            m.merge(code, year > 0 ? e.yearMs(year) : e.ms, Long::sum);
        }
        List<Map.Entry<String, Long>> out = new ArrayList<>();
        for (Map.Entry<String, Long> x : m.entrySet()) if (x.getValue() >= WATCHED) out.add(x);
        Collections.sort(out, (a, b) -> {
            int byTime = Long.compare(b.getValue(), a.getValue());
            return byTime != 0 ? byTime : a.getKey().compareTo(b.getKey());
        });
        return n > 0 && out.size() > n ? out.subList(0, n) : out;
    }

    /** A chart for the website: its bars, and its time scale's step as in the app's (see {@link #chartStep}). */
    private static JSONObject chart(List<long[]> series) throws JSONException {
        return new JSONObject().put("bars", new JSONArray(series)).put("step", chartStep(series));
    }

    /** Companion data is requested only when Stats is opened. Never serialize channel snapshots or keys. */
    synchronized JSONObject summary(int year) throws JSONException { // the website asks through the UI thread
        JSONObject result = new JSONObject().put("year", year).put("streak", currentStreak())
                .put("best", longestStreak(0)).put("average", averagePerActiveDay(30))
                .put("days", chart(dailySeries(14)).put("last", day(now().getTime()))) // the last bar's date, by the TV's clock
                .put("months", chart(monthlySeries(year)))
                .put("active", activeDays(year)).put("yearBest", longestStreak(year));
        String busiest = busiestDay(year);
        if (busiest != null) result.put("busiest", busiest).put("peak", dayTotal(busiest));
        for (boolean radio : new boolean[]{false, true}) {
            result.put(radio ? "radio" : "tv", new JSONObject().put("total", total(radio))
                    .put("week", lastDays(7, radio)).put("count", count(radio)).put("year", yearTotal(year, radio))
                    .put("top", topRows(radio, 0)).put("yearTop", topRows(radio, year)));
        }
        JSONArray countries = new JSONArray();
        // The top countries, as the app's Stats lists them: each written out with its flag before its name, so the
        // website needs no copy of either (owner, 2026-12-26: they replace its list of every country explored).
        for (Map.Entry<String, Long> e : topCountries(TOP)) {
            String code = e.getKey(), name = I18n.countryInEnglish(code); // as the app's own lists name it
            countries.put(new JSONArray().put(code).put(e.getValue()).put(Util.flag(code) + "  " + (name.isEmpty() ? code : name)));
        }
        // Written out here, as the app shows them, so the website needs no copy of formatBytes.
        long tvBytes = totalBytes(false), radioBytes = totalBytes(true);
        JSONObject data = new JSONObject()
                .put("today", formatBytes(lastDaysBytes(1)))
                .put("week", formatBytes(lastDaysBytes(7)))
                .put("month", formatBytes(thisMonthBytes()))
                .put("total", formatBytes(totalBytes()))
                .put("year", formatBytes(yearBytes(year)))
                .put("split", tvBytes > 0 && radioBytes > 0 ? formatBytes(tvBytes) + " · " + formatBytes(radioBytes) : "");
        return result.put("countries", countries).put("data", data);
    }

    private JSONArray topRows(boolean radio, int year) {
        JSONArray rows = new JSONArray();
        for (Play p : plays(radio, year, TOP)) rows.put(new JSONArray().put(displayName(p.entry, p.stream)).put(p.ms));
        return rows;
    }

    private static String displayName(Entry e, Stream s) {
        if (s == null || s.name == null || s.name.isEmpty()) return e.name;
        // A stream's name can be the channel's, also with its quality behind it: said once.
        boolean named = s.name.startsWith(e.name) && (s.name.length() == e.name.length() || s.name.startsWith(Channel.KINDS, e.name.length())
                || s.name.startsWith(Channel.KINDS_TIGHT, e.name.length()));
        return named ? s.name : e.name + Channel.KINDS_TIGHT + s.name;
    }

    // ---- the year ----

    long yearTotal(int year, boolean radio) {
        return within(year + "-", radio ? RADIO_MS : TV_MS);
    }

    int activeDays(int year) {
        int n = 0;
        for (Map.Entry<String, long[]> d : days.entrySet()) {
            if (d.getKey().startsWith(year + "-") && d.getValue()[0] + d.getValue()[1] >= WATCHED) n++;
        }
        return n;
    }

    /** {TV, radio} for each month of the year. */
    List<long[]> monthlySeries(int year) {
        List<long[]> out = new ArrayList<>();
        for (int m = 0; m < 12; m++) out.add(new long[2]);
        for (Map.Entry<String, long[]> d : days.entrySet()) {
            String k = d.getKey();
            if (!k.startsWith(year + "-")) continue;
            try {
                int m = Integer.parseInt(k.substring(5, 7)) - 1;
                out.get(m)[0] += d.getValue()[0];
                out.get(m)[1] += d.getValue()[1];
            } catch (RuntimeException ignored) {
            }
        }
        return out;
    }

    /** The busiest day of the year as "yyyy-MM-dd", or null when no day was a day watched ({@link #WATCHED}). */
    String busiestDay(int year) {
        String best = null;
        long bestMs = 0;
        for (Map.Entry<String, long[]> d : days.entrySet()) {
            long t = d.getValue()[0] + d.getValue()[1];
            if (d.getKey().startsWith(year + "-") && t >= WATCHED && t > bestMs) {
                best = d.getKey();
                bestMs = t;
            }
        }
        return best;
    }

    long dayTotal(String day) {
        long[] t = days.get(day);
        return t == null ? 0 : t[0] + t[1];
    }

    /** When the channel, or a stream of it that is marked as failing, last failed. */
    private static long lastFailure(Entry e) {
        long last = e.failStreak > 0 ? e.lastFail : 0;
        for (Stream s : e.streams.values()) if (s.failing) last = Math.max(last, s.lastFail);
        return last;
    }

    /** Marked as failing, the channel or any of its streams (however long ago). */
    private static boolean markedFailing(Entry e) {
        if (e.failStreak > 0) return true;
        for (Stream s : e.streams.values()) if (s.failing) return true;
        return false;
    }

    /** @return whether anything was marked as failing: the lists that skip or hide those show them again */
    boolean clear() {
        boolean hadFailing = false;
        synchronized (this) {
            for (Entry e : entries.values()) hadFailing |= markedFailing(e);
            if (hadFailing) hiddenChanges.incrementAndGet(); // with nothing failing, no list has anything to show again
            entries.clear();
            days.clear();
            lifetime[0] = lifetime[1] = 0;
            lifetimeBytes[0] = lifetimeBytes[1] = 0;
            dirty = true;
        }
        save(); // outside the lock: write() takes "writing" before this, so holding this here could deadlock
        return hadFailing;
    }

    /** A backup or another TV's setup goes in, or is in and WorldTV hasn't opened anew yet: no other one meanwhile. */
    private boolean restoring;
    /** Of these, a backup with stats of its own: what is counted here is no longer saved. */
    private boolean replaced;

    /** @param replaces whether it replaces the stats; after a sync they stay, and what plays until WorldTV opens anew is saved */
    boolean beginRestore(boolean replaces) {
        synchronized (writing) { // a save that is being written finishes first; one still waiting is dropped
            synchronized (this) {
                if (restoring) return false;
                restoring = true;
                if (!replaces) return true;
                replaced = true;
                if (unwritten != null) dirty = true; // written after all if the restore fails
                unwritten = null;
                return true;
            }
        }
    }

    synchronized void resumeSaving() { restoring = replaced = false; }

    private final Object writing = new Object();
    /** What the latest save holds, until it is written. */
    private JSONObject unwritten;

    private static final class Writer {
        static final java.util.concurrent.ExecutorService THREAD = java.util.concurrent.Executors.newSingleThreadExecutor(
                r -> Util.thread(r, "wtv-stats", Thread.currentThread().getPriority(), true));
    }

    /** The thread that {@link #saveSoon} writes on. */
    static java.util.concurrent.ExecutorService writer() {
        return Writer.THREAD;
    }

    /** Saved when this returns: for leaving WorldTV, and before a backup or a sync reads what is stored. */
    void save() {
        stage();
        write();
    }

    /**
     * Saves without holding up the caller: turning everything into text takes a moment on a slow TV, too long for
     * the thread that draws the screen while something plays.
     */
    void saveSoon() {
        if (stage()) writer().execute(this::write);
    }

    /** Writes the latest save that isn't written yet; an older one never replaces a newer one. */
    private void write() {
        synchronized (writing) {
            JSONObject o;
            synchronized (this) {
                o = unwritten;
                unwritten = null;
            }
            if (o != null) prefs.edit().putString(Stores.STATS, o.toString()).apply();
        }
    }

    /** Notes everything as it is now; returns whether there is something new to write. */
    private synchronized boolean stage() {
        if (replaced || !dirty) return false;
        dirty = false;
        // Keep the busiest channels and about a year of days so the stored data stays small. Those played last are kept
        // too: a new one starts with the least time of all, and would never get to add it up. What is marked as
        // failing is kept besides them (as many again, the latest failures first): a channel that never played has
        // no time at all, and skipping and hiding failed streams must go on working however much was watched.
        if (entries.size() > MAX_ENTRIES) {
            List<Entry> all = new ArrayList<>(entries.values());
            Collections.sort(all, (a, b) -> Long.compare(b.ms, a.ms));
            List<Entry> latest = new ArrayList<>(all);
            Collections.sort(latest, (a, b) -> Long.compare(b.played, a.played));
            long since = Math.max(1, latest.get(LATEST - 1).played);
            List<Entry> failing = new ArrayList<>();
            for (Entry e : all.subList(MAX_ENTRIES, all.size())) {
                if (e.played >= since) continue;
                if (markedFailing(e)) failing.add(e);
                else entries.remove(e.key);
            }
            if (failing.size() > MAX_ENTRIES) {
                Collections.sort(failing, (a, b) -> Long.compare(lastFailure(b), lastFailure(a)));
                for (Entry e : failing.subList(MAX_ENTRIES, failing.size())) {
                    entries.remove(e.key);
                    hiddenChanges.incrementAndGet(); // no longer hidden
                }
            }
        }
        Calendar cutoff = keptUpTo();
        int lastYear = cutoff.get(Calendar.YEAR) - 1;
        cutoff.add(Calendar.DAY_OF_YEAR, -KEEP_DAYS);
        String oldest = day(cutoff.getTime());
        days.keySet().removeIf(d -> d.compareTo(oldest) < 0);
        try {
            JSONObject o = new JSONObject();
            JSONArray a = new JSONArray();
            for (Entry e : entries.values()) {
                JSONObject j = new JSONObject().put("k", e.key).put("n", e.name).put("c", e.country)
                        .put("r", e.radio).put("ms", e.ms);
                if (e.json != null) j.put("j", e.json);
                writeYears(e.years, lastYear, j, false);
                if (!e.streams.isEmpty()) {
                    List<Map.Entry<String, Stream>> most = new ArrayList<>(e.streams.entrySet());
                    Collections.sort(most, (p, q) -> Long.compare(q.getValue().ms, p.getValue().ms));
                    JSONArray s = new JSONArray();
                    int kept = 0, keptFailed = 0;
                    for (Map.Entry<String, Stream> x : most) {
                        Stream v = x.getValue();
                        if (v.ms > 0 && kept < MAX_STREAMS) kept++;
                        else if ((v.fails > 0 || v.failing) && keptFailed < MAX_STREAMS) keptFailed++;
                        else continue;
                        JSONObject w = new JSONObject().put("u", x.getKey()).put("n", v.name).put("ms", v.ms);
                        writeYears(v.years, lastYear, w, true);
                        if (v.works > 0) w.put("o", v.works);
                        if (v.views > 0) w.put("v", v.views);
                        if (v.fails > 0 || v.failing) w.put("f", v.fails).put("x", v.failing).put("lf", v.lastFail);
                        s.put(w);
                    }
                    j.put("s", s);
                }
                if (e.played > 0) j.put("p", e.played);
                if (e.tries > 0) j.put("t", e.tries);
                if (e.views > 0) j.put("v", e.views);
                if (e.fails > 0) j.put("f", e.fails).put("fs", e.failStreak).put("lf", e.lastFail);
                a.put(j);
            }
            o.put("ch", a);
            o.put("lifetime", new JSONArray().put(lifetime[0]).put(lifetime[1]));
            if (lifetimeBytes[0] > 0 || lifetimeBytes[1] > 0) {
                o.put("lifetimeBytes", new JSONArray().put(lifetimeBytes[0]).put(lifetimeBytes[1]));
            }
            JSONObject d = new JSONObject();
            for (Map.Entry<String, long[]> x : days.entrySet()) {
                long[] v = x.getValue();
                JSONArray row = new JSONArray().put(v[0]).put(v[1]);
                if (v[2] > 0 || v[3] > 0) row.put(v[2]).put(v[3]);
                d.put(x.getKey(), row);
            }
            o.put("days", d);
            unwritten = o;
            return true;
        } catch (JSONException ignored) {
            return false;
        }
    }
}
