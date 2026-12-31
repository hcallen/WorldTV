package app.worldtv;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What updates of the lists added, each with when it came, so that it stays new for the days chosen in Settings
 * (Mark as new for, owner, 2026-12-20) rather than until the next update: TV's streams and Radio's stations alike.
 * Kept for the longest choice, so a longer one shows what came before it was chosen.
 */
final class NewMarks {
    /** Mark as new for: the choices, in days, and the one at first. */
    static final int[] DAYS = {7, 14, 30, 60, 90};
    static final int DEFAULT_DAYS = 7; // owner, 2026-12-20 (14 before)
    /** How long anything is kept: the longest choice. */
    static final long KEPT_MS = DAYS[DAYS.length - 1] * Util.DAY_MS;
    /** Nothing added for this long: the clock may have jumped ahead (see {@link #prune}). */
    private static final long JUMP_MS = 30 * Util.DAY_MS;

    /** Each key, with when it was first added. */
    private final Map<String, Long> at = new ConcurrentHashMap<>();

    /** Notes a key as added at this time, unless it was earlier; true when that changed anything. */
    boolean add(String key, long time) {
        Long was = at.get(key);
        if (was != null && was <= time) return false;
        at.put(key, time);
        return true;
    }

    /**
     * Lets go of what was added longer ago than anything is kept; true when there was some. What is dated ahead of
     * the clock stays (a clock set wrong, now or then): it isn't new until the clock gets there, but isn't lost.
     * Nor is what came before a clock set wrong jumped far ahead: when nothing was added for {@link #JUMP_MS} after
     * the last of what is too old, that is kept as it was then, until what came after the jump is too old itself.
     */
    boolean prune(long now) {
        long lastOld = Long.MIN_VALUE, next = now; // the last that is too old, and what was added next after it
        for (long t : at.values()) {
            if (now - t >= KEPT_MS) lastOld = Math.max(lastOld, t);
            else next = Math.min(next, t);
        }
        if (lastOld == Long.MIN_VALUE) return false;
        long from = next - lastOld >= JUMP_MS ? lastOld : now;
        return at.values().removeIf(t -> from - t >= KEPT_MS);
    }

    /** The keys added within this time. */
    java.util.List<String> within(long now, long forMs) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        for (Map.Entry<String, Long> e : at.entrySet()) if (shows(e.getValue(), now, forMs)) keys.add(e.getKey());
        return keys;
    }

    /** Every key kept. */
    java.util.Set<String> keys() {
        return java.util.Collections.unmodifiableSet(at.keySet());
    }

    /** Lets go of a key: what it was is no more. */
    void remove(String key) {
        at.remove(key);
    }

    /** Lets go of the keys that are no more; true when there were some. */
    boolean removeIf(java.util.function.Predicate<String> gone) {
        return at.keySet().removeIf(gone);
    }

    /** When this key was added; 0 if it isn't here. */
    long at(String key) {
        Long t = at.get(key);
        return t == null ? 0 : t;
    }

    int size() {
        return at.size();
    }

    /** Whether something added at this time is still new, marked so for forMs: never what is dated ahead of the clock. */
    static boolean shows(long at, long now, long forMs) {
        return Util.fresh(at, now, forMs);
    }

    /**
     * When whether something added at this time is new next changes, marked so for forMs: when it becomes new if
     * dated ahead of the clock, when it stops being new if it is; never otherwise.
     */
    static long changesAt(long at, long now, long forMs) {
        return at > now ? at : shows(at, now, forMs) ? at + forMs : Long.MAX_VALUE;
    }

    /** The day a moment is on, by the TV's clock. */
    static long day(long time) {
        return day(time, java.util.TimeZone.getDefault());
    }

    private static long day(long time, java.util.TimeZone zone) {
        return Math.floorDiv(time + zone.getOffset(time), Util.DAY_MS);
    }

    /** When something was added, as a row tells it: today, yesterday, or the date as {@code dates} writes it; "" for never (0). */
    static String dayName(long at, long now, java.text.DateFormat dates) {
        if (at == 0) return "";
        long ago = day(now) - day(at);
        if (ago == 0 || ago == 1) return I18n.t(ago == 0 ? "Today" : "Yesterday");
        dates.setTimeZone(java.util.TimeZone.getDefault()); // the TV's may have been changed since
        return dates.format(new java.util.Date(at));
    }

    /**
     * Puts what Recently added lists in its order (owner, 2026-12-31: "most recent additions at top"): the day it was
     * added, the newest first, and within a day A to Z. There can be many: on 2026-12-30 someone added 11,000 stations to the
     * radio directory in one day. So they are only dealt out to their days, not sorted a second time.
     *
     * @param addedAt when a channel or station was added, asked once for each
     * @return those times, which its rows tell for as long as the list is there
     */
    static Map<Channel, Long> newestFirst(java.util.List<Channel> list, java.util.function.ToLongFunction<Channel> addedAt) {
        I18n.sortByName(list);
        Map<Channel, Long> times = new java.util.IdentityHashMap<>(list.size());
        Map<Long, java.util.List<Channel>> days = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        java.util.TimeZone zone = java.util.TimeZone.getDefault(); // makes a copy each time it is asked
        for (Channel c : list) {
            long at = addedAt.applyAsLong(c);
            times.put(c, at);
            days.computeIfAbsent(day(at, zone), d -> new java.util.ArrayList<>()).add(c); // a day's stay A to Z
        }
        int i = 0;
        for (java.util.List<Channel> day : days.values()) for (Channel c : day) list.set(i++, c);
        return times;
    }

    void write(DataOutputStream out) throws IOException {
        Map<String, Long> each = new java.util.HashMap<>(at); // as it is now, whatever comes in meanwhile
        out.writeInt(each.size());
        for (Map.Entry<String, Long> e : each.entrySet()) {
            out.writeUTF(e.getKey());
            out.writeLong(e.getValue());
        }
    }

    static NewMarks read(DataInputStream in) throws IOException {
        NewMarks m = new NewMarks();
        for (int n = in.readInt(); n > 0; n--) m.at.put(in.readUTF(), in.readLong());
        return m;
    }
}
