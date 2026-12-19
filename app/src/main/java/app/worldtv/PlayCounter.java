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
    /** How long each stream has played in this visit; -1 once that is counted. */
    private final Map<String, Long> streamMs = new HashMap<>();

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
            stats.add(channel, this.stream, this.streamName, ms, this.total);
            if (ms > 0) watched(stats, ms);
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
    private void watched(Stats stats, long ms) {
        if (!viewed && (visitMs += ms) >= COUNTS_AFTER_MS) {
            viewed = true;
            stats.countView(channel, null);
        }
        if (stream == null) return;
        Long before = streamMs.get(stream);
        if (before != null && before < 0) return; // this stream is counted for this visit
        long played = (before == null ? 0 : before) + ms;
        boolean counted = played >= COUNTS_AFTER_MS;
        if (counted) stats.countView(channel, stream);
        streamMs.put(stream, counted ? -1 : played);
    }

    /**
     * Somebody chose a channel, the same one again too, or another of its streams (they can show different
     * things): what plays from now on is another time it is watched.
     */
    void chosen() {
        visitMs = 0;
        viewed = false;
        streamMs.clear();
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
