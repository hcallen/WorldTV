package app.worldtv;

import java.util.HashMap;
import java.util.Map;

/**
 * The play time of one pane, added to the stats in pieces: every half minute and whenever what plays changes.
 * In multi-view every pane counts for its own channel and stream; the time tuned in counts once, from one pane.
 */
final class PlayCounter {
    private Channel channel; // what is being counted, or null
    private String stream, streamName;
    private boolean total;
    private long since;
    /**
     * How long something has to play to count as watched one more time, and how much play adds up to a time watched
     * at all ({@link Stats#watched}): ten seconds for both (owner, 2026-12-18), so going to and fro between two
     * channels counts; a start that fails, or a channel passed on the way, doesn't.
     */
    static final long COUNTS_AFTER_MS = 10_000;
    /**
     * The visit being counted: from when somebody chose the channel (or one of its streams) until they choose
     * again. It is one more time the channel was watched once it has played for {@link #COUNTS_AFTER_MS} in all,
     * and one more time for each of its streams that played for as long. Whatever WorldTV does by itself along the way (loading
     * again, falling back to another stream and coming back) adds no more.
     */
    private String visit; // the channel's key
    private long visitMs;
    private boolean viewed;
    /** How long each stream has played in this visit; one of a channel with only one is under null. */
    private final Map<String, Long> streamMs = new HashMap<>();
    /** Of that, what each played since it was last started by somebody, or after a stop, by year: see {@link #settle}. */
    private final Map<String, Map<Integer, Long>> startedMs = new HashMap<>();
    /** And how much of that nothing moved in: see {@link #stoodStill}. */
    private final Map<String, Long> stillMs = new HashMap<>();

    /**
     * Adds the time since the last call to what was playing, then counts what plays now.
     *
     * @param playing what plays now, or null
     * @param stream  the address of the stream and how it's shown, or null when the channel has only one
     * @param total   whether this pane's time also counts as time tuned in
     */
    void record(Stats stats, long now, Channel playing, String stream, String streamName, boolean total) {
        if (since > 0 && channel != null) {
            long ms = now - since;
            int year = stats.add(channel, this.stream, this.streamName, ms, this.total);
            if (ms > 0) watched(stats, ms, year);
        }
        if (playing != null && !playing.key().equals(visit)) { // another channel, however it came to play
            visit = playing.key();
            chosen();
        }
        channel = playing;
        this.stream = playing != null ? stream : null;
        this.streamName = playing != null ? streamName : null;
        this.total = total;
        since = playing != null ? now : 0;
    }

    /** What just played counts towards the visit: a start that never plays adds nothing. */
    private void watched(Stats stats, long ms, int year) {
        visitMs += ms;
        if (!viewed && visitMs >= COUNTS_AFTER_MS) {
            viewed = true;
            stats.countView(channel, null, 1);
        }
        startedMs.computeIfAbsent(stream, s -> new HashMap<>()).merge(year, ms, Long::sum);
        long played = streamMs.merge(stream, ms, Long::sum);
        if (stream != null && played >= COUNTS_AFTER_MS && played - ms < COUNTS_AFTER_MS) stats.countView(channel, stream, 1);
    }

    /**
     * For this long the stream had stood still altogether while the player said that it played. It stays in the times
     * people see, but doesn't help to make up the minute that shows that a stream works ({@link #failed}).
     */
    void stoodStill(String stream, long ms) {
        stillMs.merge(stream, ms, Long::sum);
    }

    /**
     * The stream was given up as not working. Unless it had played for a while, it wasn't watched: a short clip in
     * place of a channel that is off the air, or a picture that stood still through every try, "plays" for more than
     * ten seconds too (owner, 2026-12-28: failed streams mustn't add to the times watched, nor to the time a group is
     * sorted by). What it added since it was started is taken back; what the channel's other streams played stays.
     *
     * @param failed the channel, whose time up to now is recorded
     * @param stream the address of the stream, or null when the channel has only one
     * @return whether anything was taken back
     */
    boolean failed(Stats stats, Channel failed, String stream) {
        Map<Integer, Long> years = failed.key().equals(visit) ? startedMs.remove(stream) : null;
        Long still = stillMs.remove(stream);
        if (years == null) return false;
        long ms = 0;
        for (long inYear : years.values()) ms += inYear;
        if (ms - (still == null ? 0 : still) >= StallWatch.PLAYED_A_WHILE_MS) return false;
        years.forEach((year, inYear) -> stats.takeBack(failed, stream, inYear, year)); // it may have played past midnight on New Year's Eve
        long before = streamMs.merge(stream, -ms, Long::sum) + ms;
        if (stream != null && before >= COUNTS_AFTER_MS && before - ms < COUNTS_AFTER_MS) stats.countView(failed, stream, -1);
        visitMs -= ms;
        if (viewed && visitMs < COUNTS_AFTER_MS) {
            viewed = false;
            stats.countView(failed, null, -1);
        }
        return true;
    }

    /**
     * It is started again after it stopped for a reason of its own (a pause, WorldTV left, no network): what was
     * watched until then stays watched, also when the stream turns out to be gone now.
     */
    void settle() {
        startedMs.clear();
        stillMs.clear();
    }

    /**
     * Somebody chose a channel, the same one again too, or another of its streams (they can show different
     * things): what plays from now on is another time it is watched.
     */
    void chosen() {
        visitMs = 0;
        viewed = false;
        streamMs.clear();
        settle();
    }

    /** Nothing more to count until the next {@link #record}. */
    void stop() {
        since = 0;
    }

    /** The stats were cleared: what plays counts from zero, as another visit. */
    void startOver() {
        stop();
        chosen();
    }

    /** The pane whose time counts as time tuned in: the one heard when it plays, or else the first that plays; -1 for none. */
    static int totalFrom(boolean[] playing, int heard) {
        if (heard >= 0 && heard < playing.length && playing[heard]) return heard;
        for (int i = 0; i < playing.length; i++) if (playing[i]) return i;
        return -1;
    }
}
